package com.khawar.studia.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

/**
 * Reading save files safely. Anything that could replace the user's data goes
 * through [read], which only accepts files that really are Studia data and whose
 * contents make sense, so a stray JSON file can't silently become an empty database.
 */
object DataFile {
    const val APP_ID = "studia"

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    sealed interface Result {
        data class Ok(val data: AppData) : Result
        data class Bad(val reason: String) : Result
    }

    fun read(text: String): Result {
        val obj = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return Result.Bad("That file isn’t a Studia save file.")
        val tagged = runCatching { obj["app"]?.jsonPrimitive?.contentOrNull }.getOrNull() == APP_ID
        val legacy = "subjects" in obj && "sessions" in obj && "settings" in obj
        if (!tagged && !legacy) return Result.Bad("That file isn’t a Studia save file.")
        val data = runCatching { json.decodeFromJsonElement(AppData.serializer(), obj) }.getOrNull()
            ?: return Result.Bad("That Studia file is damaged and can’t be read.")
        validate(data)?.let { return Result.Bad(it) }
        return Result.Ok(data)
    }

    fun validate(d: AppData): String? {
        val subjectIds = d.subjects.map { it.id }
        val topicIds = d.subjects.flatMap { s -> s.topics.map { it.id } }
        val taskIds = d.customTasks.map { it.id }
        if (subjectIds.size != subjectIds.toSet().size || topicIds.size != topicIds.toSet().size)
            return "That file has duplicate subjects or topics."
        if (taskIds.size != taskIds.toSet().size) return "That file has duplicate custom tasks."
        for (task in d.customTasks) {
            if (task.title.isBlank() || task.trackedMillis < 0 || task.created <= 0 ||
                (task.timerStartedAt != null && task.timerStartedAt < task.created))
                return "That file has an invalid custom task."
        }
        for (s in d.subjects) {
            if (s.name.isBlank()) return "That file has a subject without a name."
            if (s.exam != null && runCatching { LocalDate.parse(s.exam) }.isFailure)
                return "That file has an invalid exam date (“${s.exam}”)."
            if (s.targetHours < 0) return "That file has a negative target for ${s.name}."
        }
        val subjects = subjectIds.toSet()
        val topicsBySubject = d.subjects.associate { s -> s.id to s.topics.map { it.id }.toSet() }
        for (x in d.sessions) {
            if (x.minutes !in 1..MAX_SESSION_MINUTES || x.start <= 0)
                return "That file has a study session with an impossible length or time."
            if (x.intervals.isNotEmpty()) {
                if (x.intervals.any { it.start <= 0 || it.end <= it.start } ||
                    x.intervals.zipWithNext().any { (first, next) -> next.start < first.end })
                    return "That file has invalid or overlapping study intervals."
                val recordedMillis = x.intervals.sumOf { it.end - it.start }
                val expectedMillis = x.minutes * 60_000L
                if (kotlin.math.abs(recordedMillis - expectedMillis) >= 60_000L)
                    return "That file has study intervals that do not match the recorded duration."
            }
            if (x.subjectId !in subjects) return "That file has study sessions for a subject that doesn’t exist."
            if (x.topicId != null && x.topicId !in topicsBySubject.getValue(x.subjectId))
                return "That file has study sessions for a topic that doesn’t exist."
        }
        d.run?.let { r ->
            if (r.subjectId !in subjects || (!r.stopwatch && r.minutes !in 1..MAX_SESSION_MINUTES) ||
                (r.stopwatch && r.minutes != 0) || r.extra < 0)
                return "That file has a broken running session."
        }
        return null
    }

    const val MAX_SESSION_MINUTES = 7 * 24 * 60
}
