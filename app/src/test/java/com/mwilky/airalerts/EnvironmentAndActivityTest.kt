package com.mwilky.airalerts

import com.mwilky.airalerts.ui.activityItemKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentAndActivityTest {
    @Test
    fun canBuzzRequiresNearbyBluetoothAndConfirmedPairing() {
        assertTrue(Environment(nearbyAllowed = true, bluetoothOn = true, bandPaired = true).canBuzz)
        assertFalse(Environment(nearbyAllowed = false, bluetoothOn = true, bandPaired = null).canBuzz)
        assertFalse(Environment(nearbyAllowed = true, bluetoothOn = true, bandPaired = null).canBuzz)
        assertFalse(Environment(nearbyAllowed = true, bluetoothOn = true, bandPaired = false).canBuzz)
        assertFalse(Environment(nearbyAllowed = true, bluetoothOn = false, bandPaired = true).canBuzz)
    }

    @Test
    fun prependActivityKeepsLatestBatchEntriesFirstAndCapsSize() {
        val older = listOf(ActivityEntry(atMillis = 10, kind = AlertKind.TEST, tookMillis = 100))
        val batch = listOf(
            ActivityEntry(atMillis = 20, kind = AlertKind.NOTIFICATION, appName = "A", tookMillis = 120),
            ActivityEntry(atMillis = 30, kind = AlertKind.NOTIFICATION, appName = "B", tookMillis = 130)
        )
        val merged = AlertStore.prependActivity(older, batch, max = 3)
        assertEquals(listOf(30L, 20L, 10L), merged.map { it.atMillis })

        val capped = AlertStore.prependActivity(older, batch, max = 2)
        assertEquals(listOf(30L, 20L), capped.map { it.atMillis })
    }

    @Test
    fun activityItemKeysStayStableWhenNewEntriesPrependAndHandleDuplicateTimestamps() {
        val oldest = ActivityEntry(atMillis = 100, kind = AlertKind.NOTIFICATION, appName = "Chat", tookMillis = 500)
        val sameMs = ActivityEntry(atMillis = 100, kind = AlertKind.NOTIFICATION, appName = "Chat", tookMillis = 600)
        val initialKeys = activityItemKeys(listOf(sameMs, oldest))
        assertEquals(2, initialKeys.toSet().size)

        val newest = ActivityEntry(atMillis = 200, kind = AlertKind.TEST, tookMillis = 400)
        val updatedKeys = activityItemKeys(listOf(newest, sameMs, oldest))
        assertEquals(3, updatedKeys.toSet().size)
        // Existing items keep their exact keys after a newer item is prepended.
        assertEquals(initialKeys, updatedKeys.drop(1))
    }

    @Test
    fun reorderTextRulesMovesByDeltaAndIgnoresOutOfBounds() {
        val a = TextRule("a", TextMatch(text = "one"))
        val b = TextRule("b", TextMatch(text = "two"))
        val c = TextRule("c", TextMatch(text = "three"))
        val rules = listOf(a, b, c)

        assertEquals(listOf(b, a, c), AlertStore.reorderTextRules(rules, "b", -1))
        assertEquals(listOf(a, c, b), AlertStore.reorderTextRules(rules, "b", +1))
        assertEquals(rules, AlertStore.reorderTextRules(rules, "a", -1))
        assertEquals(rules, AlertStore.reorderTextRules(rules, "c", +1))
        assertEquals(rules, AlertStore.reorderTextRules(rules, "missing", -1))
        assertEquals(rules, AlertStore.reorderTextRules(rules, "b", 0))
    }

    @Test
    fun recentNotifiedAppsMergesBuzzedAndSkippedNewestFirstAndDeduplicates() {
        val activity = listOf(
            ActivityEntry(atMillis = 300, kind = AlertKind.NOTIFICATION, appName = "WhatsApp", tookMillis = 1_000, packageName = "com.whatsapp"),
            ActivityEntry(atMillis = 250, kind = AlertKind.CALL, appName = "Phone", tookMillis = 1_000, packageName = "com.dialer"),
            ActivityEntry(atMillis = 200, kind = AlertKind.TEST, tookMillis = 1_000),
            ActivityEntry(atMillis = 100, kind = AlertKind.NOTIFICATION, appName = "Legacy", tookMillis = 1_000, packageName = null)
        )
        val skipped = listOf(
            SkippedEntry(atMillis = 400, kind = AlertKind.NOTIFICATION, appName = "Gmail", packageName = "com.google.android.gm", reason = SkipReason.IN_USE),
            SkippedEntry(atMillis = 280, kind = AlertKind.NOTIFICATION, appName = "WhatsApp", packageName = "COM.WHATSAPP", reason = SkipReason.COOLDOWN),
            SkippedEntry(atMillis = 150, kind = AlertKind.NOTIFICATION, appName = "Slack", packageName = "com.Slack", reason = SkipReason.DND),
            SkippedEntry(atMillis = 350, kind = AlertKind.CALL, appName = "Phone", packageName = "com.dialer", reason = SkipReason.DND)
        )

        val recent = AlertStore.recentNotifiedApps(activity, skipped, max = 10)
        assertEquals(
            listOf(
                RecentApp("com.google.android.gm", "Gmail"),
                RecentApp("com.whatsapp", "WhatsApp"),
                RecentApp("com.Slack", "Slack")
            ),
            recent
        )
        assertEquals(2, AlertStore.recentNotifiedApps(activity, skipped, max = 2).size)
    }
}
