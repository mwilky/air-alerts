package com.mwilky.airalerts

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mwilky.airalerts.ui.clockTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Quick Settings tile: on while buzzes are paused. A tap pauses for an hour, or resumes.
 * Works from the app's store, so it needs nothing else running.
 */
class PauseTileService : TileService() {
    private val app get() = application as AirAlertsApp

    /** Follows the pause while the tile shows, so a change from the app or a pause running out appears at once. */
    private var watching: Job? = null

    override fun onStartListening() {
        watching?.cancel()
        watching = app.scope.launch {
            app.store.settings.map { it.pausedUntil }.distinctUntilChanged().collectLatest { until ->
                withContext(Dispatchers.Main) { show(until) }
                val left = until - System.currentTimeMillis()
                if (left > 0 && until != PauseLength.UNTIL_RESUMED_MILLIS) {
                    delay(left)
                    withContext(Dispatchers.Main) { show(until) }
                }
            }
        }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
    }

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        app.scope.launch {
            val now = System.currentTimeMillis()
            val paused = app.store.currentSettings().isPaused(now)
            app.store.setPausedUntil(if (paused) 0 else PauseLength.ONE_HOUR.untilFrom(now))
        }
    }

    private fun show(pausedUntil: Long) {
        val tile = qsTile ?: return
        val paused = pausedUntil > System.currentTimeMillis()
        tile.state = if (paused) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        // Without a subtitle Android shows its own On or Off.
        tile.subtitle = when {
            !paused -> null
            pausedUntil == PauseLength.UNTIL_RESUMED_MILLIS -> getString(R.string.tile_pause_until_resumed)
            else -> getString(R.string.tile_pause_until, clockTime(this, pausedUntil))
        }
        tile.updateTile()
    }

    companion object {
        /** Asks Android to refresh the tile after the pause changes in the app. */
        fun refresh(context: Context) =
            requestListeningState(context, ComponentName(context, PauseTileService::class.java))
    }
}
