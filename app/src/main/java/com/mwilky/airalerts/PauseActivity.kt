package com.mwilky.airalerts

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.mwilky.airalerts.ui.AirAlertsTheme
import com.mwilky.airalerts.ui.PauseSheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A translucent window holding only [PauseSheet], so the Quick Settings tile opens cleanly over the shade. */
class PauseActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }

        val app = application as AirAlertsApp
        setContent {
            AirAlertsTheme {
                var loaded by remember { mutableStateOf<Pair<PauseLength, Int>?>(null) }
                LaunchedEffect(Unit) {
                    val settings = app.store.currentSettings()
                    val lastLength = app.store.lastPauseLength.first()
                    val now = System.currentTimeMillis()
                    val morning = pauseMorningMinutes(
                        settings.quietHours,
                        settings.quietWeek(localeWeekendDays()),
                        currentMinutesOfWeek(now)
                    )
                    loaded = lastLength to morning
                }
                loaded?.let { (initialLength, morningMinutes) ->
                    PauseSheet(
                        initialLength = initialLength,
                        morningMinutes = morningMinutes,
                        onPause = { length ->
                            lifecycleScope.launch {
                                val now = System.currentTimeMillis()
                                app.store.setLastPauseLength(length)
                                app.store.setPausedUntil(length.untilFrom(now, morningMinutes))
                                PauseTileService.refresh(app)
                            }
                        },
                        onDismiss = ::finish
                    )
                }
            }
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, PauseActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
