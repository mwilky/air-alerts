package com.mwilky.airalerts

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
}
