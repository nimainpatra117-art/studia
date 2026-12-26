package com.khawar.studia

import com.khawar.studia.data.AppData
import com.khawar.studia.data.DataFile
import com.khawar.studia.data.RunState
import com.khawar.studia.data.Session
import com.khawar.studia.data.Status
import com.khawar.studia.data.Store
import com.khawar.studia.data.StudyInterval
import com.khawar.studia.data.newId
import com.khawar.studia.data.trimIntervalsToMinutes

data class FinishedRun(
    val run: RunState,
    val actualMillis: Long,
    val minutes: Int,
    val session: Session?,
)

/**
 * The only place that mutates a live run outside ordinary Store updates.
 * All callers use the same process-wide Store, so notification/widget actions
 * cannot create a second, disk-only version of the session.
 */
object SessionController {
    private val lock = Any()

    fun startFromFocus(store: Store, now: Long = System.currentTimeMillis(), stopwatch: Boolean = false): RunState? =
        synchronized(lock) {
            val current = store.value
            if (current.run != null) return@synchronized null
            val subject = current.subject(current.focusSubjectId) ?: current.subjects.firstOrNull()
                ?: return@synchronized null
            val topic = subject.topics.firstOrNull {
                it.id == current.focusTopicId && it.status != Status.DONE
            }
            val run = RunState(now, if (stopwatch) 0 else current.focusLength, 0, subject.id, topic?.id, stopwatch = stopwatch, activeStart = now)
            store.update { data ->
                if (data.run == null) data.copy(run = run) else data
            }
            if (store.value.run?.start != run.start) return@synchronized null
            store.flush()
            run
        }

    fun pause(store: Store, runStart: Long, now: Long = System.currentTimeMillis()): RunState? =
        synchronized(lock) {
            store.update { data ->
                val run = data.run ?: return@update data
                if (run.start != runStart || run.pausedAt != null) return@update data
                val intervals = if (now > run.activeStart) run.intervals + StudyInterval(run.activeStart, now) else run.intervals
                data.copy(run = run.copy(pausedAt = now, intervals = intervals))
            }
            val updated = store.value.run?.takeIf { it.start == runStart && it.pausedAt != null }
            if (updated != null) store.flush()
            updated
        }

    fun resume(store: Store, runStart: Long, now: Long = System.currentTimeMillis()): RunState? =
        synchronized(lock) {
            store.update { data ->
                val run = data.run ?: return@update data
                val pausedAt = run.pausedAt ?: return@update data
                if (run.start != runStart) return@update data
                data.copy(run = run.copy(
                    pausedAt = null,
                    pausedMillis = run.pausedMillis + (now - pausedAt).coerceAtLeast(0L),
                    activeStart = now,
                ))
            }
            val updated = store.value.run?.takeIf { it.start == runStart && it.pausedAt == null }
            if (updated != null) store.flush()
            updated
        }

    /**
     * Finish once, atomically against the shared Store. Passing null for
     * expectedStart means "finish whichever run is active" (task removal).
     */
    fun finish(
        store: Store,
        expectedStart: Long? = null,
        now: Long = System.currentTimeMillis(),
        requirePausedExpiry: Boolean = false,
    ): FinishedRun? = synchronized(lock) {
        var result: FinishedRun? = null
        store.update { data ->
            result = null
            val run = data.run ?: return@update data
            if (expectedStart != null && run.start != expectedStart) return@update data
            if (requirePausedExpiry &&
                (run.pausedAt == null || now - run.pausedAt < 24L * 60L * 60L * 1000L)
            ) return@update data

            val actualMillis = run.elapsedMillis(now)
            val minutes = (actualMillis / 60_000L)
                .coerceAtMost(DataFile.MAX_SESSION_MINUTES.toLong()).toInt()
            val intervals = if (run.pausedAt != null) run.intervals else
                run.intervals + StudyInterval(run.activeStart, now.coerceAtLeast(run.activeStart))
            val session = if (minutes > 0 && data.subject(run.subjectId) != null) {
                Session(newId(), run.subjectId, run.topicId, run.start, minutes, trimIntervalsToMinutes(intervals, minutes))
            } else null

            val subjects = if (session != null && run.topicId != null) {
                data.subjects.map { subject ->
                    if (subject.id != run.subjectId) subject else subject.copy(
                        topics = subject.topics.map { topic ->
                            if (topic.id == run.topicId && topic.status == Status.TODO) topic.copy(status = Status.DOING)
                            else topic
                        }
                    )
                }
            } else data.subjects

            result = FinishedRun(run, actualMillis, minutes, session)
            data.copy(
                run = null,
                sessions = if (session == null) data.sessions else data.sessions + session,
                subjects = subjects,
            )
        }
        if (result != null) store.flush()
        result
    }
    /** Discard is deliberately unavailable until two hours of recorded overtime. */
    fun discard(store: Store, expectedStart: Long, now: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        var discarded = false
        store.update { data ->
            val run = data.run ?: return@update data
            if (run.start != expectedStart || run.stopwatch || run.pausedAt != null) return@update data
            val planned = (run.minutes + run.extra) * 60_000L
            if (run.elapsedMillis(now) - planned < 2L * 60L * 60L * 1000L) return@update data
            discarded = true
            data.copy(run = null)
        }
        if (discarded) store.flush()
        discarded
    }

}
