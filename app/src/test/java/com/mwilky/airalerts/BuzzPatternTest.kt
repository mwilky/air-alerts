package com.mwilky.airalerts

import com.mwilky.airalerts.band.AirHaptics
import com.mwilky.airalerts.band.BuzzError
import com.mwilky.airalerts.band.BuzzFailure
import com.mwilky.airalerts.band.BuzzPattern
import com.mwilky.airalerts.band.BuzzResult
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuzzPatternTest {
    @Test
    fun eachPatternsWritesLeaveTheWearersStrength() {
        val gentle = AirHaptics.GENTLE
        val single = AirHaptics.writes(BuzzPattern.SINGLE, gentle)
        assertEquals(listOf(0L), single.map { it.afterMillis })
        assertArrayEquals(AirHaptics.buzz(gentle), single[0].body)

        val double = AirHaptics.writes(BuzzPattern.DOUBLE, gentle)
        assertEquals(listOf(0L, AirHaptics.DOUBLE_GAP_MS), double.map { it.afterMillis })
        double.forEach { assertArrayEquals(AirHaptics.buzz(gentle), it.body) }

        // Six changes in one write, ending on the wearer's own strength.
        val long = AirHaptics.writes(BuzzPattern.LONG, gentle).single()
        assertEquals(0L, long.afterMillis)
        assertEquals(6 * AirHaptics.entry(gentle).size, long.body.size)
        assertArrayEquals(AirHaptics.entry(gentle), long.body.copyOfRange(long.body.size - 6, long.body.size))
    }

    @Test
    fun aRulesPatternSurvivesJsonAndOlderRulesFollowTheSettingsTab() {
        val c = RuleConditions(pattern = BuzzPattern.LONG)
        assertEquals(c, RuleConditions.fromJson(c.toJson().toString()))
        assertNull(RuleConditions.fromJson("""{"dnd":"SKIP","quiet":"INHERIT"}""").pattern)
        val rules = listOf(ContactRule("a", "Mum", conditions = c))
        assertEquals(rules, RuleJson.decodeContacts(RuleJson.encodeContacts(rules)))
    }

    @Test
    fun theMatchUsesItsOwnPatternElseTheSettingsTabsDefaultForItsKind() {
        val settings = AlertSettings(callBuzzPattern = BuzzPattern.LONG, notifBuzzPattern = BuzzPattern.DOUBLE)
        assertEquals(BuzzPattern.LONG, RuleMatchResult(true, RuleConditions()).pattern(settings, AlertKind.CALL))
        assertEquals(BuzzPattern.DOUBLE, RuleMatchResult(true, RuleConditions()).pattern(settings, AlertKind.NOTIFICATION))
        assertEquals(BuzzPattern.SINGLE, RuleMatchResult(true, RuleConditions(pattern = BuzzPattern.SINGLE)).pattern(settings, AlertKind.CALL))
        assertEquals(BuzzPattern.LONG, RuleMatchResult(true, RuleConditions(pattern = BuzzPattern.LONG)).pattern(settings, AlertKind.NOTIFICATION))
    }

    @Test
    fun ringingCallsKeepTheirOneSecondGapUntilChanged() {
        assertEquals(com.mwilky.airalerts.band.AirBand.RING_GAP_MS, AlertSettings().ringSpeed.gapMillis)
        assertEquals(listOf(1_000L, 1_500L, 2_000L), RingSpeed.entries.map { it.gapMillis })
    }

    @Test
    fun aSharedBuzzTakesTheRingingCallsPatternElseTheLongest() {
        val single = AlertBuzzer.Trigger(AlertKind.NOTIFICATION, BuzzPattern.SINGLE)
        val long = AlertBuzzer.Trigger(AlertKind.NOTIFICATION, BuzzPattern.LONG)
        val double = AlertBuzzer.Trigger(AlertKind.NOTIFICATION, BuzzPattern.DOUBLE)
        val call = AlertBuzzer.Trigger(AlertKind.CALL, BuzzPattern.SINGLE, ringing = MutableStateFlow(true))
        assertEquals(BuzzPattern.LONG, AlertBuzzer.patternFor(listOf(single, long, double)))
        assertEquals(BuzzPattern.SINGLE, AlertBuzzer.patternFor(listOf(long, call)))
    }

    @Test
    fun activeTriggersDropsCallsThatAlreadyStoppedRinging() {
        val endedCall = AlertBuzzer.Trigger(AlertKind.CALL, BuzzPattern.SINGLE, ringing = MutableStateFlow(false))
        val ringingCall = AlertBuzzer.Trigger(AlertKind.CALL, BuzzPattern.DOUBLE, ringing = MutableStateFlow(true))
        val notif = AlertBuzzer.Trigger(AlertKind.NOTIFICATION, BuzzPattern.LONG)

        assertEquals(emptyList<AlertBuzzer.Trigger>(), AlertBuzzer.activeTriggers(listOf(endedCall)))
        assertEquals(listOf(notif), AlertBuzzer.activeTriggers(listOf(endedCall, notif)))
        assertEquals(listOf(ringingCall, notif), AlertBuzzer.activeTriggers(listOf(endedCall, ringingCall, notif)))
    }

    @Test
    fun secureFailureRetriesOnceForActiveCallsAndNotificationsOnly() {
        val secureMiss = BuzzResult.Missed(BuzzFailure(BuzzError.SECURE))
        val reachMiss = BuzzResult.Missed(BuzzFailure(BuzzError.OUT_OF_REACH))
        val buzzed = BuzzResult.Buzzed(1_200)

        val testTrigger = AlertBuzzer.Trigger(AlertKind.TEST)
        val notif = AlertBuzzer.Trigger(AlertKind.NOTIFICATION)
        val ringingCall = AlertBuzzer.Trigger(AlertKind.CALL, ringing = MutableStateFlow(true))
        val endedCall = AlertBuzzer.Trigger(AlertKind.CALL, ringing = MutableStateFlow(false))

        assertTrue(AlertBuzzer.shouldRetrySecure(secureMiss, listOf(notif)))
        assertTrue(AlertBuzzer.shouldRetrySecure(secureMiss, listOf(ringingCall)))
        assertFalse(AlertBuzzer.shouldRetrySecure(secureMiss, listOf(endedCall)))
        assertFalse(AlertBuzzer.shouldRetrySecure(secureMiss, listOf(testTrigger)))
        assertFalse(AlertBuzzer.shouldRetrySecure(reachMiss, listOf(notif)))
        assertFalse(AlertBuzzer.shouldRetrySecure(buzzed, listOf(notif)))
    }
}
