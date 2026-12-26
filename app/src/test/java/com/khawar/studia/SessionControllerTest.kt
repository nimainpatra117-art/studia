package com.khawar.studia

import com.khawar.studia.data.Sample
import com.khawar.studia.data.Store
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionControllerTest {
    private fun store(): Store {
        val file = File.createTempFile("studia-test", ".json").apply { delete() }
        return Store(file, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)) {
            Sample.create(1_000_000L, ZoneId.of("UTC"))
        }.also { store ->
            store.update { it.copy(focusLength = 5) }
            store.flush()
        }
    }

    @Test fun pauseResumeAndFinishRecordOnlyActiveTime() {
        val store = store()
        val start = 1_000_000L
        val initialCount = store.value.sessions.size
        val run = SessionController.startFromFocus(store, start)
        assertNotNull(run)
        assertNotNull(SessionController.pause(store, start, start + 60_000L))
        assertNotNull(SessionController.resume(store, start, start + 11 * 60_000L))
        val finished = SessionController.finish(store, start, start + 16 * 60_000L)
        assertNotNull(finished)
        assertEquals(6, finished!!.minutes)
        assertEquals(initialCount + 1, store.value.sessions.size)
        assertNull(store.value.run)
        assertNull(SessionController.finish(store, start, start + 17 * 60_000L))
        assertEquals(initialCount + 1, store.value.sessions.size)
    }

    @Test fun overtimeFinishRecordsActualElapsedMinutes() {
        val store = store()
        val start = 2_000_000L
        val initialCount = store.value.sessions.size
        assertNotNull(SessionController.startFromFocus(store, start))
        val finished = SessionController.finish(store, start, start + 8 * 60_000L)
        assertNotNull(finished)
        assertEquals(8, finished!!.minutes)
        assertEquals(8, store.value.sessions.last().minutes)
        assertEquals(initialCount + 1, store.value.sessions.size)
    }

    @Test fun pausedRunExpiresOnlyAfterTwentyFourHours() {
        val store = store()
        val start = 3_000_000L
        val initialCount = store.value.sessions.size
        assertNotNull(SessionController.startFromFocus(store, start))
        assertNotNull(SessionController.pause(store, start, start + 60_000L))
        assertNull(SessionController.finish(store, start, start + 24L * 60L * 60L * 1000L + 60_000L - 1L, requirePausedExpiry = true))
        assertNotNull(SessionController.finish(store, start, start + 24L * 60L * 60L * 1000L + 60_000L, requirePausedExpiry = true))
        assertNull(store.value.run)
        assertEquals(initialCount + 1, store.value.sessions.size)
    }

    @Test fun discardRequiresTwoHoursOfOvertimeAndDoesNotLog() {
        val store = store()
        val start = 4_000_000L
        val initialCount = store.value.sessions.size
        assertNotNull(SessionController.startFromFocus(store, start))
        val before = store.value.sessions.size
        assertFalse(SessionController.discard(store, start, start + 2L * 60L * 60L * 1000L + 5L * 60L * 1000L - 1L))
        assertTrue(SessionController.discard(store, start, start + 2L * 60L * 60L * 1000L + 5L * 60L * 1000L))
        assertNull(store.value.run)
        assertEquals(initialCount, store.value.sessions.size)
    }
}
