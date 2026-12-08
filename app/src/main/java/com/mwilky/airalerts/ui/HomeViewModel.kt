package com.mwilky.airalerts.ui

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mwilky.airalerts.ActivityEntry
import com.mwilky.airalerts.AirAlertsApp
import com.mwilky.airalerts.AlertBuzzer
import com.mwilky.airalerts.AlertKind
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.AppRule
import com.mwilky.airalerts.ContactRule
import com.mwilky.airalerts.Cooldown
import com.mwilky.airalerts.DefaultRow
import com.mwilky.airalerts.Licensing
import com.mwilky.airalerts.PauseLength
import com.mwilky.airalerts.PauseTileService
import com.mwilky.airalerts.QuietHoursRepeat
import com.mwilky.airalerts.QuietWindow
import com.mwilky.airalerts.RingSpeed
import com.mwilky.airalerts.RuleConditions
import com.mwilky.airalerts.TextRule
import java.time.DayOfWeek
import com.mwilky.airalerts.band.BandBattery
import com.mwilky.airalerts.band.BuzzPattern
import com.mwilky.airalerts.band.BuzzRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

data class HomeUiState(
    val settings: AlertSettings = AlertSettings(),
    val busy: Boolean = false,
    val lastRun: BuzzRun? = null,
    val activity: List<ActivityEntry> = emptyList(),
    val battery: BandBattery? = null,
    val checkingBattery: Boolean = false,
    /** The free trial or unlock; null in previews that don't show it. */
    val licence: Licensing.Status? = null,
    /** Whether [AlertSettings.pausedUntil] is still ahead; turns false by itself when a timed pause runs out. */
    val paused: Boolean = false
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AirAlertsApp

    /** True while paused, and false again the moment a timed pause runs out. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val paused = app.store.settings.map { it.pausedUntil }.distinctUntilChanged().transformLatest { until ->
        val left = until - System.currentTimeMillis()
        emit(left > 0)
        if (left > 0 && until != PauseLength.UNTIL_RESUMED_MILLIS) {
            delay(left)
            emit(false)
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        app.store.settings,
        app.band.busy,
        app.band.lastRun,
        app.store.lastRun,
        app.store.activity
    ) { settings, busy, liveRun, savedRun, activity ->
        // The live run until the app restarts, then the one saved when it finished.
        HomeUiState(settings, busy, liveRun ?: savedRun, activity)
    }.combine(app.store.battery) { state, battery ->
        state.copy(battery = battery)
    }.combine(app.band.checkingBattery) { state, checking ->
        state.copy(checkingBattery = checking)
    }.combine(app.licensing.status) { state, licence ->
        state.copy(licence = licence)
    }.combine(paused) { state, paused ->
        state.copy(paused = paused)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** On the app's scope, so leaving the screen doesn't cut the band session short. */
    fun checkBattery() {
        app.scope.launch {
            app.band.checkBattery()
            app.band.battery.value?.let { app.store.setBattery(it) }
        }
    }

    /** Buzzes with the Settings tab's pattern. */
    fun testBuzz() {
        viewModelScope.launch { tryPattern(app.store.currentSettings().buzzPattern) }
    }

    fun tryPattern(pattern: BuzzPattern) = app.buzzer.request(AlertBuzzer.Trigger(AlertKind.TEST, pattern))

    fun pause(length: PauseLength) = setPausedUntil(length.untilFrom(System.currentTimeMillis()))
    fun resume() = setPausedUntil(0)

    private fun setPausedUntil(millis: Long) = viewModelScope.launch {
        app.store.setPausedUntil(millis)
        PauseTileService.refresh(app)
    }

    fun buy(activity: Activity) = app.licensing.purchase(activity)

    fun setCalls(value: Boolean) = viewModelScope.launch { app.store.setCalls(value) }
    fun setNotifications(value: Boolean) = viewModelScope.launch { app.store.setNotifications(value) }
    fun setCallFavourites(value: Boolean) = viewModelScope.launch { app.store.setCallFavourites(value) }
    fun setCallContacts(value: Boolean) = viewModelScope.launch { app.store.setCallContacts(value) }
    fun setCallUnknown(value: Boolean) = viewModelScope.launch { app.store.setCallUnknown(value) }
    fun setNotifFavourites(value: Boolean) = viewModelScope.launch { app.store.setNotifFavourites(value) }
    fun setNotifOthers(value: Boolean) = viewModelScope.launch { app.store.setNotifOthers(value) }

    fun setRowConditions(row: DefaultRow, conditions: RuleConditions) = viewModelScope.launch { app.store.setRowConditions(row, conditions) }
    fun setBuzzPattern(pattern: BuzzPattern) = viewModelScope.launch { app.store.setBuzzPattern(pattern) }
    fun setRingSpeed(speed: RingSpeed) = viewModelScope.launch { app.store.setRingSpeed(speed) }
    fun setCooldown(cooldown: Cooldown) = viewModelScope.launch { app.store.setCooldown(cooldown) }
    fun setDndQuiet(value: Boolean) = viewModelScope.launch { app.store.setDndQuiet(value) }
    fun setInUseQuiet(value: Boolean) = viewModelScope.launch { app.store.setInUseQuiet(value) }
    fun setQuietHours(value: Boolean) = viewModelScope.launch { app.store.setQuietHours(value) }
    fun setQuietWindow(start: Int, end: Int) = viewModelScope.launch { app.store.setQuietWindow(start, end) }
    fun setQuietRepeat(repeat: QuietHoursRepeat) = viewModelScope.launch { app.store.setQuietRepeat(repeat) }
    fun setQuietWeekend(start: Int, end: Int) = viewModelScope.launch { app.store.setQuietWeekend(start, end) }
    fun setQuietDay(day: DayOfWeek, window: QuietWindow) = viewModelScope.launch { app.store.setQuietDay(day, window) }

    fun saveCallerRule(rule: ContactRule) = viewModelScope.launch { app.store.saveCallerRule(rule) }
    fun deleteCallerRule(rule: ContactRule) = viewModelScope.launch { app.store.deleteCallerRule(rule.id) }
    fun saveSenderRule(rule: ContactRule) = viewModelScope.launch { app.store.saveSenderRule(rule) }
    fun deleteSenderRule(rule: ContactRule) = viewModelScope.launch { app.store.deleteSenderRule(rule.id) }
    fun saveAppRule(rule: AppRule) = viewModelScope.launch { app.store.saveAppRule(rule) }
    fun deleteAppRule(rule: AppRule) = viewModelScope.launch { app.store.deleteAppRule(rule.packageName) }
    fun saveTextRule(rule: TextRule) = viewModelScope.launch { app.store.saveTextRule(rule) }
    fun deleteTextRule(id: String) = viewModelScope.launch { app.store.deleteTextRule(id) }
}
