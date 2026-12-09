package com.mwilky.airalerts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentNotificationTrackerTest {
    private val now = 1_763_900_000_000L

    @Test
    fun suppressesRapidUpdatesUntilGapPasses() {
        val tracker = RecentNotificationTracker(repeatGapMs = 5_000L)
        assertFalse(tracker.isSuppressed("k1", onlyAlertOnce = false, nowMillis = now))
        assertTrue(tracker.tryRecord("k1", onlyAlertOnce = false, nowMillis = now))
        assertTrue(tracker.isSuppressed("k1", onlyAlertOnce = false, nowMillis = now + 4_999L))
        assertFalse(tracker.tryRecord("k1", onlyAlertOnce = false, nowMillis = now + 4_999L))
        assertFalse(tracker.isSuppressed("k1", onlyAlertOnce = false, nowMillis = now + 5_000L))
        assertTrue(tracker.tryRecord("k1", onlyAlertOnce = false, nowMillis = now + 5_000L))
    }

    @Test
    fun onlyAlertOnceSuppressesUntilRemovedOrCleared() {
        val tracker = RecentNotificationTracker(repeatGapMs = 5_000L)
        assertTrue(tracker.tryRecord("k1", onlyAlertOnce = true, nowMillis = now))
        assertTrue(tracker.isSuppressed("k1", onlyAlertOnce = true, nowMillis = now + 60_000L))
        tracker.remove("k1")
        assertFalse(tracker.isSuppressed("k1", onlyAlertOnce = true, nowMillis = now + 60_000L))
        assertTrue(tracker.tryRecord("k1", onlyAlertOnce = true, nowMillis = now + 60_000L))
        tracker.clear()
        assertFalse(tracker.isSuppressed("k1", onlyAlertOnce = true, nowMillis = now + 60_000L))
    }

    @Test
    fun evictsOldestEntriesPastMaxKeys() {
        val tracker = RecentNotificationTracker(repeatGapMs = 60_000L, maxKeys = 4)
        (0..4).forEach { assertTrue(tracker.tryRecord("k$it", onlyAlertOnce = false, nowMillis = now + it)) }
        assertFalse(tracker.isSuppressed("k0", onlyAlertOnce = false, nowMillis = now + 10))
        assertTrue(tracker.isSuppressed("k4", onlyAlertOnce = false, nowMillis = now + 10))
    }
}
