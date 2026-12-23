package com.mwilky.airalerts

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mwilky.airalerts.ui.clockTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Quick Settings tile: lit while buzzes are paused. A tap resumes straight away when paused,
 * or opens [PauseActivity] so you can choose how long to pause. Long-pressing opens Air Alerts.
 */
class PauseTileService : TileService() {
    private val app get() = application as AirAlertsApp

    /** Follows the pause while the tile shows, so a change from the app or a pause running out appears at once. */
    private var watching: Job? = null

    override fun onStartListening() {
        watching?.cancel()
        watching = app.scope.launch {
            app.store.activePauseUntil.collect { until ->
                withContext(Dispatchers.Main) { show(until) }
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
        // Decided from what the tile shows so the sheet opens synchronously inside the user's tap.
        if (qsTile?.state == Tile.STATE_ACTIVE) {
            app.scope.launch {
                app.store.setPausedUntil(0)
            }
        } else if (isLocked) {
            unlockAndRun(::openSheet)
        } else {
            openSheet()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openSheet() {
        val intent = PauseActivity.intent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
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
        fun refresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, PauseTileService::class.java))
            }
        }
    }
}
