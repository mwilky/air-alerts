package com.mwilky.airalerts

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.mwilky.airalerts.band.AirBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the phone allows right now; refreshed on resume, Bluetooth changes and permission results. */
data class Environment(
    val nearbyAllowed: Boolean = true,
    /** False once Android stops showing the Nearby devices prompt. */
    val canAskNearby: Boolean = true,
    val bluetoothOn: Boolean = true,
    /** Null until Nearby devices is allowed and pairing can be checked. */
    val bandPaired: Boolean? = true,
    val notificationAccess: Boolean = true,
    val contactsAccess: Boolean = true,
    /** Whether Android lets Air Alerts run without battery optimisation restrictions. */
    val batteryUnrestricted: Boolean = true
) {
    val canBuzz get() = nearbyAllowed && bluetoothOn && bandPaired == true
}

/**
 * Shared reactive view of Bluetooth, pairing and permission state. Registers one
 * [BluetoothAdapter.ACTION_STATE_CHANGED] receiver while any UI is subscribed rather than one per
 * screen.
 */
class EnvironmentMonitor(
    private val context: Context,
    private val band: AirBand,
    scope: CoroutineScope
) {
    private val refreshRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    val state: StateFlow<Environment> = callbackFlow {
        val emitNow = { trySend(snapshot()); Unit }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = emitNow()
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        emitNow()
        val job = launch { refreshRequests.collect { emitNow() } }
        awaitClose {
            job.cancel()
            context.unregisterReceiver(receiver)
        }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.WhileSubscribed(5_000), snapshot())

    fun refresh() {
        refreshRequests.tryEmit(Unit)
    }

    private fun snapshot(): Environment {
        val allowed = band.hasPermission()
        return Environment(
            nearbyAllowed = allowed,
            bluetoothOn = band.bluetoothOn(),
            bandPaired = if (allowed) band.pairedBand() != null else null,
            notificationAccess = AlertListener.hasAccess(context),
            contactsAccess = Contacts.hasAccess(context),
            batteryUnrestricted = context.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        )
    }
}
