package com.khawar.studia

import com.khawar.studia.data.RunState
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
