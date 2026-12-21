package com.mwilky.airalerts

import com.mwilky.airalerts.band.AirBand
import com.mwilky.airalerts.band.BuzzError
import com.mwilky.airalerts.band.BuzzPattern
import com.mwilky.airalerts.band.BuzzResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Buzzes the band for each alert, one buzz at a time. Alerts that arrive while a buzz is under way
 * share the next one, so a burst of messages costs two buzzes, not one each. A ringing call keeps
 * buzzing until it stops ringing; alerts that arrive meanwhile share one buzz after it. Once the
 * free trial is over and the app isn't unlocked, nothing buzzes. A shared buzz takes the ringing
 * call's pattern, else the longest one asked for.
 */
class AlertBuzzer(scope: CoroutineScope, private val band: AirBand, private val store: AlertStore) {
    /** [ringing], for an incoming call, stays true while it rings. */
    data class Trigger(
        val kind: AlertKind,
        val pattern: BuzzPattern = BuzzPattern.SINGLE,
        val appName: String? = null,
        val atMillis: Long = System.currentTimeMillis(),
        val ringing: StateFlow<Boolean>? = null,
        val packageName: String? = null
    )

    private val requests = Channel<Trigger>(Channel.UNLIMITED)

    init {
        scope.launch {
            while (true) {
                val raw = mutableListOf(requests.receive())
                while (true) raw += requests.tryReceive().getOrNull() ?: break
                var batch = activeTriggers(raw)
                if (batch.isEmpty() || !Licensing.entitled(store)) continue
                var startedAt = System.currentTimeMillis()
                val ringing = batch.firstNotNullOfOrNull { it.ringing }
                val ringGap = if (ringing != null) store.currentSettings().ringSpeed.gapMillis else AirBand.RING_GAP_MS
                var result = band.buzz(patternFor(batch), ringing, ringGap)
                if (shouldRetrySecure(result, batch)) {
                    if (ringing != null) {
                        withTimeoutOrNull(SECURE_RETRY_DELAY_MS) { ringing.first { !it } }
                    } else {
                        delay(SECURE_RETRY_DELAY_MS)
                    }
                    while (true) raw += requests.tryReceive().getOrNull() ?: break
                    val retryBatch = activeTriggers(raw)
                    if (retryBatch.isNotEmpty() && Licensing.entitled(store)) {
                        batch = retryBatch
                        startedAt = System.currentTimeMillis()
                        val retryRinging = batch.firstNotNullOfOrNull { it.ringing }
                        val retryGap = if (retryRinging != null) store.currentSettings().ringSpeed.gapMillis else AirBand.RING_GAP_MS
                        result = band.buzz(patternFor(batch), retryRinging, retryGap)
                    }
                }
                val entries = batch.map { trigger ->
                    when (result) {
                        is BuzzResult.Buzzed -> ActivityEntry(
                            atMillis = trigger.atMillis,
                            kind = trigger.kind,
                            appName = trigger.appName,
                            tookMillis = startedAt - trigger.atMillis + result.millis,
                            packageName = trigger.packageName
                        )
                        is BuzzResult.Missed -> ActivityEntry(
                            atMillis = trigger.atMillis,
                            kind = trigger.kind,
                            appName = trigger.appName,
                            error = result.failure.error,
                            detail = result.failure.detail,
                            packageName = trigger.packageName
                        )
                    }
                }
                store.recordBuzz(band.lastRun.value, band.battery.value, entries)
            }
        }
    }

    fun request(trigger: Trigger) {
        requests.trySend(trigger)
    }

    companion object {
        private const val SECURE_RETRY_DELAY_MS = 1_500L

        /** Drops calls that stopped ringing while waiting in the queue; other triggers stay. */
        internal fun activeTriggers(batch: List<Trigger>): List<Trigger> =
            batch.filterNot { it.ringing?.value == false }

        /**
         * Live calls and notifications retry once after a short backoff when Google Health races
         * for the secure channel; test buzzes don't, so the user sees the raw attempt.
         */
        internal fun shouldRetrySecure(result: BuzzResult, batch: List<Trigger>): Boolean =
            result is BuzzResult.Missed &&
                result.failure.error == BuzzError.SECURE &&
                activeTriggers(batch).any { it.kind != AlertKind.TEST }

        /** Single, then double, then long: [BuzzPattern]'s order. */
        internal fun patternFor(batch: List<Trigger>): BuzzPattern =
            batch.firstOrNull { it.ringing != null }?.pattern ?: batch.maxOf { it.pattern }
    }
}
