package com.mwilky.airalerts.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mwilky.airalerts.ActivityEntry
import com.mwilky.airalerts.AirAlertsApp
import com.mwilky.airalerts.AlertBuzzer
import com.mwilky.airalerts.AlertKind
import com.mwilky.airalerts.AlertSettings
import com.mwilky.airalerts.AlertStore
import com.mwilky.airalerts.DefaultRow
import com.mwilky.airalerts.Environment
import com.mwilky.airalerts.Licensing
import com.mwilky.airalerts.PauseLength
import com.mwilky.airalerts.PauseTileService
import com.mwilky.airalerts.RecentApp
import com.mwilky.airalerts.RuleConditions
import com.mwilky.airalerts.SkippedEntry
import com.mwilky.airalerts.band.BandBattery
import com.mwilky.airalerts.band.BuzzPattern
import com.mwilky.airalerts.band.BuzzRun
import com.mwilky.airalerts.currentMinutesOfWeek
import com.mwilky.airalerts.localeWeekendDays
import com.mwilky.airalerts.pauseMorningMinutes
import com.mwilky.airalerts.quietWeek
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val settings: AlertSettings = AlertSettings(),
    val busy: Boolean = false,
    val latestActivity: ActivityEntry? = null,
    val battery: BandBattery? = null,
    val checkingBattery: Boolean = false,
    /** The free trial or unlock; null in previews that don't show it. */
    val licence: Licensing.Status? = null,
    /** Whether [AlertSettings.pausedUntil] is still ahead; turns false by itself when a timed pause runs out. */
    val paused: Boolean = false,
    val lastPauseLength: PauseLength = PauseLength.ONE_HOUR,
    val environment: Environment = Environment(),
    val recentApps: List<RecentApp> = emptyList()
)

data class ConditionsUiState(
    val settings: AlertSettings = AlertSettings(),
    val busy: Boolean = false,
    val entitled: Boolean = true,
    val environment: Environment = Environment()
)

data class BuzzesUiState(
    val busy: Boolean = false,
    val lastRun: BuzzRun? = null,
    val activity: List<ActivityEntry> = emptyList(),
    val skipped: List<SkippedEntry> = emptyList(),
    val settings: AlertSettings = AlertSettings(),
    val paused: Boolean = false,
    val entitled: Boolean = true,
    val environment: Environment = Environment()
)

data class OnboardingUiState(
    val busy: Boolean = false,
    val lastRun: BuzzRun? = null,
    val licence: Licensing.Status? = null,
    val environment: Environment = Environment()
)

private data class BandSummary(
    val busy: Boolean,
    val latestActivity: ActivityEntry?,
    val battery: BandBattery?,
    val checkingBattery: Boolean,
    val recentApps: List<RecentApp>
)

private data class ActivityLists(
    val activity: List<ActivityEntry>,
    val skipped: List<SkippedEntry>,
    val settings: AlertSettings,
    val paused: Boolean
)

private data class PauseUiSummary(
    val paused: Boolean,
    val lastLength: PauseLength
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AirAlertsApp

    private val entitled = app.licensing.status.map { it.entitled }.distinctUntilChanged()
    private val paused = app.store.activePauseUntil.map { it > 0L }.distinctUntilChanged()
    private val latestActivity = app.store.activity.map { it.firstOrNull() }.distinctUntilChanged()
    private val recentApps = combine(app.store.activity, app.store.skipped, AlertStore::recentNotifiedApps)
        .distinctUntilChanged()
    // The live run until the app restarts, then the one saved when it finished.
    private val currentRun = combine(app.band.lastRun, app.store.lastRun) { live, saved -> live ?: saved }
        .distinctUntilChanged()

    val onboarded: StateFlow<Boolean?> = app.store.onboarded
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val homeState: StateFlow<HomeUiState> = combine(
        app.store.settings,
        combine(app.band.busy, latestActivity, app.store.battery, app.band.checkingBattery, recentApps, ::BandSummary),
        app.licensing.status,
        combine(paused, app.store.lastPauseLength, ::PauseUiSummary),
        app.environment.state
    ) { settings, band, licence, pauseInfo, environment ->
        HomeUiState(
            settings = settings,
            busy = band.busy,
            latestActivity = band.latestActivity,
            battery = band.battery,
            checkingBattery = band.checkingBattery,
            licence = licence,
            paused = pauseInfo.paused,
            lastPauseLength = pauseInfo.lastLength,
            environment = environment,
            recentApps = band.recentApps
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    val conditionsState: StateFlow<ConditionsUiState> = combine(
        app.store.settings,
        app.band.busy,
        entitled,
        app.environment.state,
        ::ConditionsUiState
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConditionsUiState())

    val buzzesState: StateFlow<BuzzesUiState> = combine(
        app.band.busy,
        currentRun,
        combine(app.store.activity, app.store.skipped, app.store.settings, paused, ::ActivityLists),
        entitled,
        app.environment.state
    ) { busy, run, lists, isEntitled, environment ->
        BuzzesUiState(
            busy = busy,
            lastRun = run,
            activity = lists.activity,
            skipped = lists.skipped,
            settings = lists.settings,
            paused = lists.paused,
            entitled = isEntitled,
            environment = environment
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BuzzesUiState())

    val onboardingState: StateFlow<OnboardingUiState> = combine(
        app.band.busy,
        currentRun,
        app.licensing.status,
        app.environment.state,
        ::OnboardingUiState
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OnboardingUiState())

    fun completeOnboarding() = viewModelScope.launch { app.store.completeOnboarding() }

    fun refreshEnvironment() = app.environment.refresh()

    /** On the app's scope, so leaving the screen doesn't cut the band session short. */
    fun checkBattery() {
        app.scope.launch {
            val before = app.band.battery.value
            app.band.checkBattery()
            val after = app.band.battery.value
            if (after != null && after != before) app.store.setBattery(after)
        }
    }

    /** Buzzes with the Settings tab's default notification pattern. */
    fun testBuzz() {
        viewModelScope.launch { tryPattern(app.store.currentSettings().notifBuzzPattern) }
    }

    private fun tryPattern(pattern: BuzzPattern) = app.buzzer.request(AlertBuzzer.Trigger(AlertKind.TEST, pattern))

    fun pause(length: PauseLength) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val settings = app.store.currentSettings()
        val morning = pauseMorningMinutes(
            settings.quietHours,
            settings.quietWeek(localeWeekendDays()),
            currentMinutesOfWeek(now)
        )
        app.store.setLastPauseLength(length)
        app.store.setPausedUntil(length.untilFrom(now, morning))
        PauseTileService.refresh(app)
    }

    fun resume() = setPausedUntil(0)

    private fun setPausedUntil(millis: Long) = viewModelScope.launch {
        app.store.setPausedUntil(millis)
        PauseTileService.refresh(app)
    }

    fun updateRowConditions(row: DefaultRow, change: (RuleConditions) -> RuleConditions) =
        viewModelScope.launch { app.store.updateRowConditions(row, change) }

    fun updateCallerConditions(id: String, change: (RuleConditions) -> RuleConditions) =
        viewModelScope.launch { app.store.updateCallerConditions(id, change) }

    fun updateSenderConditions(id: String, change: (RuleConditions) -> RuleConditions) =
        viewModelScope.launch { app.store.updateSenderConditions(id, change) }

    fun updateAppConditions(packageName: String, change: (RuleConditions) -> RuleConditions) =
        viewModelScope.launch { app.store.updateAppConditions(packageName, change) }

    fun deleteTextRule(id: String) = viewModelScope.launch { app.store.deleteTextRule(id) }

    fun clearSkipped() = viewModelScope.launch { app.store.clearSkipped() }

    suspend fun exportBackupJson(): String = app.store.exportSettingsJson()

    suspend fun restoreBackup(settings: AlertSettings) = app.store.replaceSettings(settings)

    fun onHomeAction(action: HomeAction) {
        viewModelScope.launch {
            when (action) {
                is HomeAction.ToggleCalls -> app.store.setCalls(action.on)
                is HomeAction.ToggleCallFavourites -> app.store.setCallFavourites(action.on)
                is HomeAction.ToggleCallContacts -> app.store.setCallContacts(action.on)
                is HomeAction.ToggleCallUnknown -> app.store.setCallUnknown(action.on)
                is HomeAction.SaveCallerRule -> app.store.saveCallerRule(action.rule)
                is HomeAction.DeleteCallerRule -> app.store.deleteCallerRule(action.rule.id)
                is HomeAction.ToggleNotifications -> app.store.setNotifications(action.on)
                is HomeAction.ToggleNotifFavourites -> app.store.setNotifFavourites(action.on)
                is HomeAction.ToggleNotifOthers -> app.store.setNotifOthers(action.on)
                is HomeAction.SaveSenderRule -> app.store.saveSenderRule(action.rule)
                is HomeAction.DeleteSenderRule -> app.store.deleteSenderRule(action.rule.id)
                is HomeAction.SaveAppRule -> app.store.saveAppRule(action.rule)
                is HomeAction.DeleteAppRule -> app.store.deleteAppRule(action.rule.packageName)
                is HomeAction.SaveTextRule -> app.store.saveTextRule(action.rule)
                is HomeAction.DeleteTextRule -> app.store.deleteTextRule(action.rule.id)
                is HomeAction.MoveTextRule -> app.store.moveTextRule(action.id, action.delta)
                HomeAction.AddCaller,
                HomeAction.AddSender,
                HomeAction.AddApp,
                HomeAction.AddText,
                is HomeAction.EditRow,
                is HomeAction.EditCaller,
                is HomeAction.EditSender,
                is HomeAction.EditApp,
                is HomeAction.EditText -> Unit
            }
        }
    }

    fun onConditionsAction(action: ConditionsAction) {
        if (action is ConditionsAction.TryPattern) {
            tryPattern(action.pattern)
            return
        }
        viewModelScope.launch {
            when (action) {
                is ConditionsAction.ChangeCallPattern -> app.store.setCallBuzzPattern(action.pattern)
                is ConditionsAction.ChangeNotifPattern -> app.store.setNotifBuzzPattern(action.pattern)
                is ConditionsAction.ChangeRingSpeed -> app.store.setRingSpeed(action.speed)
                is ConditionsAction.ChangeCooldown -> app.store.setCooldown(action.cooldown)
                is ConditionsAction.ToggleDnd -> app.store.setDndQuiet(action.on)
                is ConditionsAction.ToggleInUse -> app.store.setInUseQuiet(action.on)
                is ConditionsAction.ToggleQuietHours -> app.store.setQuietHours(action.on)
                is ConditionsAction.ChangeWindow -> app.store.setQuietWindow(action.start, action.end)
                is ConditionsAction.ChangeRepeat -> app.store.setQuietRepeat(action.repeat)
                is ConditionsAction.ChangeWeekend -> app.store.setQuietWeekend(action.start, action.end)
                is ConditionsAction.ChangeDay -> app.store.setQuietDay(action.day, action.window)
                is ConditionsAction.TryPattern -> Unit
            }
        }
    }
}
