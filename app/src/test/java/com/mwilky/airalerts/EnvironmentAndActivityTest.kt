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
}
