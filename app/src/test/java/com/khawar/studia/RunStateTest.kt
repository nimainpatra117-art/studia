package com.khawar.studia

import com.khawar.studia.data.RunState
import com.khawar.studia.data.CustomTask
import com.khawar.studia.data.StudyInterval
import com.khawar.studia.data.trimIntervalsToMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RunStateTest {
    @Test
    fun stopwatchCountsElapsedTimeAndHasNoCountdown() {
        val run = RunState(
            start = 1_000L,
            minutes = 0,
            subjectId = "subject",
            topicId = null,
            stopwatch = true,
        )

        assertEquals(120_000L, run.elapsedMillis(121_000L))
        assertEquals(Long.MAX_VALUE, run.remainingMillis(121_000L))
    }

    @Test
    fun stopwatchExcludesPausedTime() {
        val paused = RunState(
            start = 1_000L,
            minutes = 0,
            subjectId = "subject",
            topicId = null,
            pausedAt = 61_000L,
            stopwatch = true,
        )

        assertEquals(60_000L, paused.elapsedMillis(121_000L))
    }

    @Test
    fun stopwatchCompletionTrimsIntervalsToLoggedWholeMinutes() {
        val intervals = listOf(
            StudyInterval(1_000L, 91_000L),
            StudyInterval(181_000L, 301_000L),
        )
        val trimmed = trimIntervalsToMinutes(intervals, 3)
        assertEquals(2, trimmed.size)
        assertEquals(90_000L, trimmed[0].end - trimmed[0].start)
        assertEquals(90_000L, trimmed[1].end - trimmed[1].start)
        assertEquals(180_000L, trimmed.sumOf { it.end - it.start })
    }

    @Test
    fun customTaskTimerAccumulatesOnlyActiveTime() {
        val task = CustomTask("t", "Read", created = 1_000L, trackedMillis = 30_000L, timerStartedAt = 61_000L)
        assertEquals(90_000L, task.elapsedMillis(121_000L))
        assertEquals(30_000L, task.elapsedMillis(50_000L))
    }

    @Test
    fun existingRunsRemainCountdownsByDefault() {
        val run = RunState(
            start = 1_000L,
            minutes = 25,
            subjectId = "subject",
            topicId = null,
        )

        assertFalse(run.stopwatch)
        assertEquals(1_500_000L, run.remainingMillis(1_000L))
    }
}
