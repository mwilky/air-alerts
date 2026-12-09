package com.mwilky.airalerts

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseTest {
    private val now = 1_763_900_000_000L

    @Test
    fun notPausedWhenAbsent() {
        assertFalse(AlertSettings().isPaused(now))
    }

    @Test
    fun pausedUntilTheMomentItEnds() {
        val settings = AlertSettings(pausedUntil = now + 1)
        assertTrue(settings.isPaused(now))
        assertFalse(settings.isPaused(now + 1))
        assertFalse(settings.isPaused(now + 2))
    }

    @Test
    fun pastPauseNoLongerCounts() {
        assertFalse(AlertSettings(pausedUntil = now - 60_000).isPaused(now))
    }

    @Test
    fun untilResumedNeverRunsOut() {
        val settings = AlertSettings(pausedUntil = PauseLength.UNTIL_RESUMED.untilFrom(now))
        assertTrue(settings.isPaused(now))
        assertTrue(settings.isPaused(Long.MAX_VALUE - 1))
    }

    @Test
    fun lengthsEndAfterTheirTime() {
        assertEquals(now + 60 * 60_000L, PauseLength.ONE_HOUR.untilFrom(now))
        assertEquals(now + 3 * 60 * 60_000L, PauseLength.THREE_HOURS.untilFrom(now))
        assertEquals(PauseLength.UNTIL_RESUMED_MILLIS, PauseLength.UNTIL_RESUMED.untilFrom(now))
    }

    @Test
    fun oneHourPauseEndsAfterAnHour() {
        val settings = AlertSettings(pausedUntil = PauseLength.ONE_HOUR.untilFrom(now))
        assertTrue(settings.isPaused(now + 60 * 60_000L - 1))
        assertFalse(settings.isPaused(now + 60 * 60_000L))
    }

    @Test
    fun activePauseUntilEmitsZeroOnceExpiredOrWhenUnset() = runBlocking {
        assertEquals(listOf(0L), flowOf(0L).activePauseUntil { now }.toList())
        assertEquals(listOf(0L), flowOf(now - 1L).activePauseUntil { now }.toList())
        assertEquals(
            listOf(PauseLength.UNTIL_RESUMED_MILLIS),
            flowOf(PauseLength.UNTIL_RESUMED_MILLIS).activePauseUntil { now }.toList()
        )
        val deadline = now + 20L
        assertEquals(listOf(deadline, 0L), flowOf(deadline).activePauseUntil { now }.toList())
    }
}
