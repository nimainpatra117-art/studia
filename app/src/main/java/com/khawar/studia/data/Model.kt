package com.khawar.studia.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class Status { TODO, DOING, DONE }

@Serializable
data class Topic(
    val id: String,
    val title: String,
    val status: Status = Status.TODO,
    val estHours: Int = 0,
    val symbol: String? = null,
)

@Serializable
data class Subject(
    val id: String,
    val name: String,
    /** Exam date as ISO yyyy-MM-dd, or null when there is no exam. */
    val exam: String? = null,
    val targetHours: Int = 0,
    val created: Long = 0,
    val topics: List<Topic> = emptyList(),
    val color: String? = null,
    val symbol: String? = null,
)

@Serializable
data class StudyInterval(val start: Long, val end: Long)

@Serializable
data class Session(
    val id: String,
    val subjectId: String,
    val topicId: String?,
    val start: Long,
    val minutes: Int,
    /** Exact active intervals; empty on older save files, which use start + minutes. */
    val intervals: List<StudyInterval> = emptyList(),
)

/** Trim active intervals to the whole-minute duration recorded by a session. */
fun trimIntervalsToMinutes(intervals: List<StudyInterval>, minutes: Int): List<StudyInterval> {
    var millisLeft = minutes.coerceAtLeast(0) * 60_000L
    return intervals.mapNotNull { interval ->
        val length = minOf((interval.end - interval.start).coerceAtLeast(0L), millisLeft)
        millisLeft -= length
        if (length > 0L) StudyInterval(interval.start, interval.start + length) else null
    }
}

/** True when a proposed manual entry overlaps any other saved session's active time. */
fun manualSessionOverlaps(
    proposed: List<StudyInterval>,
    existing: List<Session>,
    excludingId: String? = null,
): Boolean {
    return proposed.any { candidate ->
        existing.asSequence().filter { it.id != excludingId }.any { session ->
            val intervals = session.intervals.ifEmpty {
                listOf(StudyInterval(session.start, session.start + session.minutes * 60_000L))
            }
            intervals.any { saved ->
                candidate.start < saved.end && saved.start < candidate.end
            }
        }
    }
}

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val haptics: Boolean = true,
    val sound: Boolean = false,
    val goalMinutes: Int = 180,
    val defaultLength: Int = 50,
)

/** A standalone one-off task. Its optional timer is deliberately separate from study analytics. */
@Serializable
data class CustomTask(
    val id: String,
    val title: String,
    val created: Long = System.currentTimeMillis(),
    val completed: Boolean = false,
    val completedAt: Long? = null,
    val trackedMillis: Long = 0,
    val timerStartedAt: Long? = null,
) {
    fun elapsedMillis(now: Long = System.currentTimeMillis()): Long =
        trackedMillis + (timerStartedAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
}

/** A focus session in progress. Stored, so it survives the app being closed. */
@Serializable
data class RunState(
    val start: Long,
    val minutes: Int,
    val extra: Int = 0,
    val subjectId: String,
    val topicId: String?,
    val pausedAt: Long? = null,
    val pausedMillis: Long = 0,
    /** Active time accumulated before the current running segment. */
    val intervals: List<StudyInterval> = emptyList(),
    /** Start of the current active segment; defaults preserve old save-file compatibility. */
    val activeStart: Long = start,
    /** True for an open-ended stopwatch session rather than a countdown. */
    val stopwatch: Boolean = false,
) {
    fun elapsedMillis(now: Long): Long {
        val effectiveNow = pausedAt ?: now
        return (effectiveNow - start - pausedMillis).coerceAtLeast(0)
    }

    fun remainingMillis(now: Long): Long {
        if (stopwatch) return Long.MAX_VALUE
        return ((minutes + extra) * 60_000L - elapsedMillis(now)).coerceAtLeast(0)
    }

    val endsAt: Long
        get() = start + (minutes + extra) * 60_000L +
            pausedMillis + (pausedAt?.let { System.currentTimeMillis() - it } ?: 0L)
}

@Serializable
data class AppData(
    /** Identifies a Studia save file, so unrelated JSON is never mistaken for one. */
    val app: String = DataFile.APP_ID,
    val subjects: List<Subject> = emptyList(),
    val sessions: List<Session> = emptyList(),
    val settings: Settings = Settings(),
    val run: RunState? = null,
    val sample: Boolean = false,
    val focusSubjectId: String? = null,
    val focusTopicId: String? = null,
    val focusLength: Int = 50,
    /** Standalone one-off tasks, kept separate from subject/chapter analytics. */
    val customTasks: List<CustomTask> = emptyList(),
    /** When this data was last changed, on any device. Newest copy wins when syncing. */
    val savedAt: Long = 0,
) {
    fun subject(id: String?): Subject? = subjects.find { it.id == id }

    fun topic(id: String?): Pair<Subject, Topic>? {
        if (id == null) return null
        for (s in subjects) s.topics.find { it.id == id }?.let { return s to it }
        return null
    }

    fun mapTopic(id: String, f: (Topic) -> Topic): AppData = copy(
        subjects = subjects.map { s ->
            if (s.topics.none { it.id == id }) s else s.copy(topics = s.topics.map { if (it.id == id) f(it) else it })
        }
    )
}

fun newId(): String = UUID.randomUUID().toString().substring(0, 8)
