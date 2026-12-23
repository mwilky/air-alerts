package com.mwilky.airalerts

import com.mwilky.airalerts.band.BandBattery
import com.mwilky.airalerts.ui.isBatteryLow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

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
        assertEquals(now + 30 * 60_000L, PauseLength.THIRTY_MINUTES.untilFrom(now))
        assertEquals(now + 60 * 60_000L, PauseLength.ONE_HOUR.untilFrom(now))
        assertEquals(now + 3 * 60 * 60_000L, PauseLength.THREE_HOURS.untilFrom(now))
        assertEquals(PauseLength.UNTIL_RESUMED_MILLIS, PauseLength.UNTIL_RESUMED.untilFrom(now))
    }

    @Test
    fun untilMorningPicksLaterTodayOrTomorrow() {
        val zone = ZoneOffset.UTC
        val lateNight = LocalDateTime.of(2026, 12, 23, 22, 30).toInstant(zone).toEpochMilli()
        val expectedTomorrow = LocalDateTime.of(2026, 12, 24, 7, 0).toInstant(zone).toEpochMilli()
        assertEquals(expectedTomorrow, PauseLength.UNTIL_MORNING.untilFrom(lateNight, 7 * 60, zone))

        val earlyMorning = LocalDateTime.of(2026, 12, 24, 2, 15).toInstant(zone).toEpochMilli()
        assertEquals(expectedTomorrow, PauseLength.UNTIL_MORNING.untilFrom(earlyMorning, 7 * 60, zone))

        val customEnd = LocalDateTime.of(2026, 12, 24, 8, 30).toInstant(zone).toEpochMilli()
        assertEquals(customEnd, PauseLength.UNTIL_MORNING.untilFrom(lateNight, 8 * 60 + 30, zone))
    }

    @Test
    fun nextQuietEndMinutesFindsEarliestFinishingWindow() {
        val weekday = QuietWindow(22 * 60, 7 * 60)
        val weekend = QuietWindow(23 * 60, 9 * 60)
        val week = listOf(weekday, weekday, weekday, weekday, weekday, weekend, weekend)

        // Friday 23:00 -> Friday's overnight window ends Saturday 07:00
        val friNight = 4 * 24 * 60 + 23 * 60
        assertEquals(7 * 60, nextQuietEndMinutes(week, friNight))

        // Saturday 02:00 -> Friday's overnight window is still running until 07:00
        val satEarly = 5 * 24 * 60 + 2 * 60
        assertEquals(7 * 60, nextQuietEndMinutes(week, satEarly))

        // Saturday 12:00 -> Saturday night's weekend window ends Sunday 09:00
        val satNoon = 5 * 24 * 60 + 12 * 60
        assertEquals(9 * 60, nextQuietEndMinutes(week, satNoon))

        // Empty week returns null and pauseMorningMinutes falls back to 07:00
        val off = List(7) { QuietWindow(22 * 60, 7 * 60, enabled = false) }
        assertNull(nextQuietEndMinutes(off, satNoon))
        assertEquals(7 * 60, pauseMorningMinutes(quietHoursEnabled = true, quietHoursWeek = off, nowWeekMinutes = satNoon))
        assertEquals(7 * 60, pauseMorningMinutes(quietHoursEnabled = false, quietHoursWeek = week, nowWeekMinutes = satNoon))
        assertEquals(9 * 60, pauseMorningMinutes(quietHoursEnabled = true, quietHoursWeek = week, nowWeekMinutes = satNoon))
    }

    @Test
    fun isBatteryLowFlagsSubTwentyOnlyWhenNotCharging() {
        assertFalse(isBatteryLow(null))
        assertTrue(isBatteryLow(BandBattery(percent = 19, charging = false, atMillis = now)))
        assertFalse(isBatteryLow(BandBattery(percent = 20, charging = false, atMillis = now)))
        assertFalse(isBatteryLow(BandBattery(percent = 10, charging = true, atMillis = now)))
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
