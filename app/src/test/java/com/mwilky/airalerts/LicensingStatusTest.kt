package com.mwilky.airalerts

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Trial arithmetic on [Licensing.Status]: days left, the moment it ends, and that a purchase or a
 * trial that hasn't started always lets buzzes through.
 */
class LicensingStatusTest {
    private val day = 24 * 60 * 60 * 1000L
    private val start = 1_700_000_000_000L

    private fun status(now: Long, purchased: Boolean = false, trialStart: Long? = start) =
        Licensing.Status(purchased = purchased, trialStartMillis = trialStart, now = now, priceText = null)

    @Test
    fun freshTrialHasThirtyDaysLeft() {
        val s = status(now = start)
        assertEquals(30, Licensing.TRIAL_DAYS)
        assertEquals(30, s.trialDaysLeft)
        assertFalse(s.trialExpired)
        assertTrue(s.entitled)
    }

    @Test
    fun partialLastDayStillReadsAsOneDay() {
        val s = status(now = start + Licensing.TRIAL_DAYS * day - 1)
        assertEquals(1, s.trialDaysLeft)
        assertTrue(s.entitled)
    }

    @Test
    fun trialEndsExactlyAfterThirtyDays() {
        val s = status(now = start + Licensing.TRIAL_DAYS * day)
        assertEquals(0, s.trialDaysLeft)
        assertTrue(s.trialExpired)
        assertFalse(s.entitled)
    }

    @Test
    fun purchaseUnlocksAfterTheTrial() {
        val s = status(now = start + 90 * day, purchased = true)
        assertTrue(s.trialExpired)
        assertTrue(s.entitled)
    }

    @Test
    fun trialNotStartedYetBuzzes() {
        val s = status(now = start, trialStart = null)
        assertEquals(Licensing.TRIAL_DAYS, s.trialDaysLeft)
        assertFalse(s.trialExpired)
        assertTrue(s.entitled)
    }

    @Test
    fun clockSetBeforeTheStartNeverShowsMoreThanThirtyDays() {
        assertEquals(Licensing.TRIAL_DAYS, status(now = start - 5 * day).trialDaysLeft)
    }

    @Test
    fun statusFlowStopsTickingWhenPurchasedOrExpiredOrUnstarted() = runBlocking {
        val purchased = Licensing.statusFlow(
            purchased = flowOf(true),
            trialStartMillis = flowOf(start),
            priceText = flowOf("£2.99"),
            now = { start },
            tickMillis = 10L
        ).toList()
        assertEquals(1, purchased.size)
        assertTrue(purchased.single().entitled)

        val expired = Licensing.statusFlow(
            purchased = flowOf(false),
            trialStartMillis = flowOf(start),
            priceText = flowOf(null),
            now = { start + Licensing.TRIAL_DAYS * day },
            tickMillis = 10L
        ).toList()
        assertEquals(1, expired.size)
        assertTrue(expired.single().trialExpired)

        val unstarted = Licensing.statusFlow(
            purchased = flowOf(false),
            trialStartMillis = flowOf(null),
            priceText = flowOf(null),
            now = { start },
            tickMillis = 10L
        ).toList()
        assertEquals(1, unstarted.size)
        assertTrue(unstarted.single().entitled)
    }

    @Test
    fun statusFlowTicksUntilTrialExpiresThenStops() = runBlocking {
        val end = start + Licensing.TRIAL_DAYS * day
        val times = ArrayDeque(listOf(end - 5L, end))
        val emissions = Licensing.statusFlow(
            purchased = flowOf(false),
            trialStartMillis = flowOf(start),
            priceText = flowOf(null),
            now = { times.removeFirst() },
            tickMillis = 10L
        ).toList()
        assertEquals(2, emissions.size)
        assertFalse(emissions[0].trialExpired)
        assertTrue(emissions[1].trialExpired)
    }

    @Test
    fun statusFlowPropagatesPendingPurchaseState() = runBlocking {
        val emissions = Licensing.statusFlow(
            purchased = flowOf(false),
            trialStartMillis = flowOf(start),
            priceText = flowOf("£2.99"),
            pending = flowOf(true),
            now = { start + Licensing.TRIAL_DAYS * day },
            tickMillis = 10L
        ).toList()
        assertEquals(1, emissions.size)
        assertTrue(emissions.single().pending)
        assertFalse(emissions.single().purchased)
    }
}
