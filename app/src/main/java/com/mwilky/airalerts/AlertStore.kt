package com.mwilky.airalerts

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mwilky.airalerts.band.BandBattery
import com.mwilky.airalerts.band.BuzzError
import com.mwilky.airalerts.band.BuzzFailure
import com.mwilky.airalerts.band.BuzzPattern
import com.mwilky.airalerts.band.BuzzRun
import com.mwilky.airalerts.band.BuzzStep
import com.mwilky.airalerts.band.StepState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.DayOfWeek
import java.time.ZoneId

/** Each page's switch, its default rows, and its custom rules. See [RuleMatch] for the order. */
data class AlertSettings(
    val calls: Boolean = false,
    val notifications: Boolean = false,
    val callFavourites: Boolean = false,
    val callContacts: Boolean = true,
    val callUnknown: Boolean = true,
    val callerRules: List<ContactRule> = emptyList(),
    val notifFavourites: Boolean = false,
    val notifOthers: Boolean = true,
    val senderRules: List<ContactRule> = emptyList(),
    val appRules: List<AppRule> = emptyList(),
    /** Checked before every other notification rule, in the order they were added. */
    val textRules: List<TextRule> = emptyList(),
    /** The Settings tab. Call and notification rules use their respective defaults unless overridden. */
    val callBuzzPattern: BuzzPattern = BuzzPattern.SINGLE,
    val notifBuzzPattern: BuzzPattern = BuzzPattern.SINGLE,
    val ringSpeed: RingSpeed = RingSpeed.FAST,
    /** At most one notification buzz per chat or app this often; calls are never held back. */
    val cooldown: Cooldown = Cooldown.OFF,
    /** Do Not Disturb starts on: what it silences on the phone doesn't buzz. */
    val dndQuiet: Boolean = true,
    /** Off to start: nothing buzzes while the phone's screen is on and unlocked. */
    val inUseQuiet: Boolean = false,
    val quietHours: Boolean = false,
    val quietStart: Int = 22 * 60,
    val quietEnd: Int = 7 * 60,
    val quietSchedule: QuietHoursSchedule = QuietHoursSchedule(),
    /** Each default row's own Do Not Disturb, in use and quiet hours settings. */
    val callFavouritesWhen: RuleConditions = RuleConditions(),
    val callContactsWhen: RuleConditions = RuleConditions(),
    val callUnknownWhen: RuleConditions = RuleConditions(),
    val notifFavouritesWhen: RuleConditions = RuleConditions(),
    val notifOthersWhen: RuleConditions = RuleConditions(),
    /** Nothing buzzes before this time; 0 when not paused, [PauseLength.UNTIL_RESUMED_MILLIS] until resumed. */
    val pausedUntil: Long = 0
) {
    /** Lazy: a timed pause simply stops counting once its time has passed. */
    fun isPaused(nowMillis: Long): Boolean = pausedUntil > nowMillis

    fun conditionsOf(row: DefaultRow): RuleConditions = when (row) {
        DefaultRow.CALL_FAVOURITES -> callFavouritesWhen
        DefaultRow.CALL_CONTACTS -> callContactsWhen
        DefaultRow.CALL_UNKNOWN -> callUnknownWhen
        DefaultRow.NOTIF_FAVOURITES -> notifFavouritesWhen
        DefaultRow.NOTIF_OTHERS -> notifOthersWhen
    }
}

/** How long a ringing call waits after each buzz before the next. */
enum class RingSpeed(val gapMillis: Long) { FAST(1_000), MEDIUM(1_500), SLOW(2_000) }

/** How long after a buzz the same chat or app stays quiet; [OFF] buzzes for every notification. */
enum class Cooldown(val millis: Long) { OFF(0), ONE_MINUTE(60_000), FIVE_MINUTES(300_000), FIFTEEN_MINUTES(900_000) }

/** How long Pause stops buzzes for; [millis] is null for wall-clock or indefinite pauses. */
enum class PauseLength(val millis: Long?) {
    THIRTY_MINUTES(30 * 60_000L),
    ONE_HOUR(60 * 60_000L),
    THREE_HOURS(3 * 60 * 60_000L),
    UNTIL_MORNING(null),
    UNTIL_RESUMED(null);

    fun untilFrom(
        nowMillis: Long,
        morningMinutes: Int = DEFAULT_MORNING_MINUTES,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long = when (this) {
        UNTIL_MORNING -> nextTimeOfDayMillis(nowMillis, morningMinutes, zone)
        UNTIL_RESUMED -> UNTIL_RESUMED_MILLIS
        else -> nowMillis + millis!!
    }

    companion object {
        const val UNTIL_RESUMED_MILLIS = Long.MAX_VALUE
        private const val DEFAULT_MORNING_MINUTES = 7 * 60

        fun fromName(name: String?): PauseLength = entries.firstOrNull { it.name == name } ?: ONE_HOUR
    }
}

/** The fixed rows on the Calls and Notifications pages, each with its own conditions. */
enum class DefaultRow(internal val key: String) {
    CALL_FAVOURITES("call_favourites_when"),
    CALL_CONTACTS("call_contacts_when"),
    CALL_UNKNOWN("call_unknown_when"),
    NOTIF_FAVOURITES("notif_favourites_when"),
    NOTIF_OTHERS("notif_others_when")
}

enum class AlertKind { TEST, CALL, NOTIFICATION }

/** Why an incoming call or audible notification didn't buzz the band. */
enum class SkipReason {
    PAUSED,
    CALLS_OFF,
    NOTIFICATIONS_OFF,
    TEXT_RULE,
    CONTACT_RULE,
    APP_RULE,
    CALL_CONTACTS_OFF,
    CALL_UNKNOWN_OFF,
    NOTIF_OTHERS_OFF,
    DND,
    IN_USE,
    QUIET_HOURS,
    COOLDOWN,
    TRIAL_ENDED;

    /** Whether an app rule's own condition overrides can let future alerts buzz despite this reason. */
    val overridableByCondition: Boolean
        get() = this == DND || this == IN_USE || this == QUIET_HOURS || this == COOLDOWN

    companion object {
        fun fromQuietMatch(source: MatchSource): SkipReason = when (source) {
            MatchSource.TEXT_RULE -> TEXT_RULE
            MatchSource.CONTACT_RULE -> CONTACT_RULE
            MatchSource.APP_RULE -> APP_RULE
            MatchSource.CALL_CONTACTS -> CALL_CONTACTS_OFF
            MatchSource.CALL_UNKNOWN -> CALL_UNKNOWN_OFF
            MatchSource.NOTIF_OTHERS,
            MatchSource.CALL_FAVOURITES,
            MatchSource.NOTIF_FAVOURITES -> NOTIF_OTHERS_OFF
        }

        fun fromCondition(block: ConditionBlock): SkipReason = when (block) {
            ConditionBlock.DND -> DND
            ConditionBlock.IN_USE -> IN_USE
            ConditionBlock.QUIET_HOURS -> QUIET_HOURS
        }
    }
}

/** One call or notification held back before reaching the band. Stores no message content. */
data class SkippedEntry(
    val atMillis: Long,
    val kind: AlertKind,
    val appName: String,
    val packageName: String,
    val reason: SkipReason
)

/** One buzz or miss. [tookMillis] runs from the alert arriving to the band confirming the buzz. */
data class ActivityEntry(
    val atMillis: Long,
    val kind: AlertKind,
    val appName: String? = null,
    val tookMillis: Long? = null,
    val error: BuzzError? = null,
    val detail: String? = null,
    val packageName: String? = null
) {
    val buzzed get() = tookMillis != null
}

/** An app recently seen in notifications (buzzed or skipped), for quick picking in the App Picker. */
data class RecentApp(val packageName: String, val appName: String)

private val Context.dataStore by preferencesDataStore("alerts")

/** Settings, the recent activity list, the steps of the last buzz and the band's battery, kept across restarts. */
class AlertStore(private val context: Context) {
    private val data: Flow<Preferences> = context.dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    val settings: Flow<AlertSettings> = data
        .distinctUntilChanged { old, new ->
            old.asMap().filterKeys { it !in NON_SETTINGS_KEYS } == new.asMap().filterKeys { it !in NON_SETTINGS_KEYS }
        }
        .map { p ->
            // Before the Calls and Notifications pages one switch covered both, with a row each.
            val wasOn = p[ENABLED] ?: false
            val legacyPattern = BuzzPattern.entries.firstOrNull { it.name == p[BUZZ_PATTERN] } ?: BuzzPattern.SINGLE
            AlertSettings(
                calls = p[CALLS_ON] ?: (wasOn && (p[CALLS] ?: true)),
                notifications = p[NOTIFICATIONS_ON] ?: (wasOn && (p[NOTIFICATIONS] ?: true)),
                callFavourites = p[CALL_FAVOURITES] ?: false,
                callContacts = p[CALL_CONTACTS] ?: true,
                callUnknown = p[CALL_UNKNOWN] ?: true,
                callerRules = RuleJson.decodeContacts(p[CALLER_RULES]),
                notifFavourites = p[NOTIF_FAVOURITES] ?: false,
                notifOthers = p[NOTIF_OTHERS] ?: true,
                senderRules = RuleJson.decodeContacts(p[SENDER_RULES]),
                appRules = RuleJson.decodeApps(p[APP_RULES]),
                textRules = RuleJson.decodeTexts(p[TEXT_RULES]),
                callBuzzPattern = BuzzPattern.entries.firstOrNull { it.name == p[CALL_BUZZ_PATTERN] } ?: legacyPattern,
                notifBuzzPattern = BuzzPattern.entries.firstOrNull { it.name == p[NOTIF_BUZZ_PATTERN] } ?: legacyPattern,
                ringSpeed = RingSpeed.entries.firstOrNull { it.name == p[RING_SPEED] } ?: RingSpeed.FAST,
                cooldown = Cooldown.entries.firstOrNull { it.name == p[COOLDOWN] } ?: Cooldown.OFF,
                dndQuiet = p[DND_QUIET] ?: true,
                inUseQuiet = p[IN_USE_QUIET] ?: false,
                quietHours = p[QUIET_HOURS] ?: false,
                quietStart = p[QUIET_START] ?: 22 * 60,
                quietEnd = p[QUIET_END] ?: 7 * 60,
                quietSchedule = QuietHoursSchedule.fromJson(p[QUIET_SCHEDULE]),
                callFavouritesWhen = conditions(p, DefaultRow.CALL_FAVOURITES),
                callContactsWhen = conditions(p, DefaultRow.CALL_CONTACTS),
                callUnknownWhen = conditions(p, DefaultRow.CALL_UNKNOWN),
                notifFavouritesWhen = conditions(p, DefaultRow.NOTIF_FAVOURITES),
                notifOthersWhen = conditions(p, DefaultRow.NOTIF_OTHERS),
                pausedUntil = p[PAUSED_UNTIL] ?: 0
            )
        }

    /** Active pause deadline, emitting 0 the moment a timed pause runs out. */
    val activePauseUntil: Flow<Long> = data.map { it[PAUSED_UNTIL] ?: 0L }.activePauseUntil()

    /** The last duration picked in the Pause sheet, offered again next time. */
    val lastPauseLength: Flow<PauseLength> = data.map { PauseLength.fromName(it[LAST_PAUSE_LENGTH]) }.distinctUntilChanged()

    private fun conditions(p: Preferences, row: DefaultRow) = RuleConditions.fromJson(p[stringPreferencesKey(row.key)])

    val activity: Flow<List<ActivityEntry>> = data.map { it[ACTIVITY] }.distinctUntilChanged().map(::decode)

    val skipped: Flow<List<SkippedEntry>> = data.map { it[SKIPPED] }.distinctUntilChanged().map(::decodeSkipped)

    val lastRun: Flow<BuzzRun?> = data.map { it[LAST_RUN] }.distinctUntilChanged().map(::decodeRun)

    val battery: Flow<BandBattery?> = data.map { it[BATTERY] }.distinctUntilChanged().map { json ->
        json?.let {
            runCatching {
                val o = JSONObject(it)
                BandBattery(percent = o.getInt("percent"), charging = o.getBoolean("charging"), atMillis = o.getLong("at"))
            }.getOrNull()
        }
    }

    /**
     * Whether first-run setup is done. Anyone who'd already set the app up before onboarding
     * existed counts as done.
     */
    val onboarded: Flow<Boolean> = data.map { p ->
        p[ONBOARDED] ?: (p[ENABLED] != null || p[CALLS_ON] != null || p[NOTIFICATIONS_ON] != null)
    }.distinctUntilChanged()

    /** Ends onboarding. Calls and notifications stay off until they're switched on at Home. */
    suspend fun completeOnboarding() = context.dataStore.edit { it[ONBOARDED] = true }

    /** When the free trial began: the first time the app was opened. */
    val trialStartMillis: Flow<Long?> = data.map { it[TRIAL_START] }.distinctUntilChanged()

    /** Whether Google Play last said the unlock was bought. */
    val purchased: Flow<Boolean> = data.map { it[PURCHASED] ?: false }.distinctUntilChanged()

    suspend fun startTrialIfNeeded() = context.dataStore.edit {
        if (it[TRIAL_START] == null) it[TRIAL_START] = System.currentTimeMillis()
    }

    suspend fun setPurchased(value: Boolean) = context.dataStore.edit { it[PURCHASED] = value }

    suspend fun currentSettings() = settings.first()

    suspend fun exportSettingsJson(): String = SettingsBackup.encode(currentSettings())

    /** Atomically replaces all user settings and rules from a validated [AlertSettings] backup. */
    suspend fun replaceSettings(imported: AlertSettings) = context.dataStore.edit { p ->
        p[CALLS_ON] = imported.calls
        p[NOTIFICATIONS_ON] = imported.notifications
        p[CALL_FAVOURITES] = imported.callFavourites
        p[CALL_CONTACTS] = imported.callContacts
        p[CALL_UNKNOWN] = imported.callUnknown
        p[CALLER_RULES] = RuleJson.encodeContacts(imported.callerRules)
        p[NOTIF_FAVOURITES] = imported.notifFavourites
        p[NOTIF_OTHERS] = imported.notifOthers
        p[SENDER_RULES] = RuleJson.encodeContacts(imported.senderRules)
        p[APP_RULES] = RuleJson.encodeApps(imported.appRules)
        p[TEXT_RULES] = RuleJson.encodeTexts(imported.textRules)
        p[CALL_BUZZ_PATTERN] = imported.callBuzzPattern.name
        p[NOTIF_BUZZ_PATTERN] = imported.notifBuzzPattern.name
        p[RING_SPEED] = imported.ringSpeed.name
        p[COOLDOWN] = imported.cooldown.name
        p[DND_QUIET] = imported.dndQuiet
        p[IN_USE_QUIET] = imported.inUseQuiet
        p[QUIET_HOURS] = imported.quietHours
        p[QUIET_START] = imported.quietStart
        p[QUIET_END] = imported.quietEnd
        p[QUIET_SCHEDULE] = imported.quietSchedule.toJson().toString()
        DefaultRow.entries.forEach { row ->
            p[stringPreferencesKey(row.key)] = imported.conditionsOf(row).toJson().toString()
        }
    }

    suspend fun setCalls(value: Boolean) = context.dataStore.edit { it[CALLS_ON] = value }
    suspend fun setNotifications(value: Boolean) = context.dataStore.edit { it[NOTIFICATIONS_ON] = value }
    suspend fun setCallFavourites(value: Boolean) = context.dataStore.edit { it[CALL_FAVOURITES] = value }
    suspend fun setCallContacts(value: Boolean) = context.dataStore.edit { it[CALL_CONTACTS] = value }
    suspend fun setCallUnknown(value: Boolean) = context.dataStore.edit { it[CALL_UNKNOWN] = value }
    suspend fun setNotifFavourites(value: Boolean) = context.dataStore.edit { it[NOTIF_FAVOURITES] = value }
    suspend fun setNotifOthers(value: Boolean) = context.dataStore.edit { it[NOTIF_OTHERS] = value }

    suspend fun setCallBuzzPattern(pattern: BuzzPattern) = context.dataStore.edit { it[CALL_BUZZ_PATTERN] = pattern.name }
    suspend fun setNotifBuzzPattern(pattern: BuzzPattern) = context.dataStore.edit { it[NOTIF_BUZZ_PATTERN] = pattern.name }
    suspend fun setRingSpeed(speed: RingSpeed) = context.dataStore.edit { it[RING_SPEED] = speed.name }
    suspend fun setCooldown(cooldown: Cooldown) = context.dataStore.edit { it[COOLDOWN] = cooldown.name }
    suspend fun setDndQuiet(value: Boolean) = context.dataStore.edit { it[DND_QUIET] = value }
    suspend fun setInUseQuiet(value: Boolean) = context.dataStore.edit { it[IN_USE_QUIET] = value }
    suspend fun setQuietHours(value: Boolean) = context.dataStore.edit { it[QUIET_HOURS] = value }

    /** Every day's window, or the weekdays' when weekends differ. */
    suspend fun setQuietWindow(start: Int, end: Int) = context.dataStore.edit {
        it[QUIET_START] = start
        it[QUIET_END] = end
    }

    suspend fun setQuietRepeat(repeat: QuietHoursRepeat) = editSchedule { it.copy(repeat = repeat) }
    suspend fun setQuietWeekend(start: Int, end: Int) = editSchedule { it.copy(weekend = QuietWindow(start, end)) }
    suspend fun setQuietDay(day: DayOfWeek, window: QuietWindow) = editSchedule { it.copy(days = it.days + (day to window)) }

    /** 0 resumes. */
    suspend fun setPausedUntil(millis: Long) = context.dataStore.edit {
        if (millis > 0) it[PAUSED_UNTIL] = millis else it.remove(PAUSED_UNTIL)
    }

    suspend fun setLastPauseLength(length: PauseLength) = context.dataStore.edit {
        it[LAST_PAUSE_LENGTH] = length.name
    }

    suspend fun updateRowConditions(row: DefaultRow, change: (RuleConditions) -> RuleConditions) =
        context.dataStore.edit { p ->
            val key = stringPreferencesKey(row.key)
            p[key] = change(RuleConditions.fromJson(p[key])).toJson().toString()
        }

    suspend fun updateCallerConditions(id: String, change: (RuleConditions) -> RuleConditions) =
        editContacts(CALLER_RULES) { rules -> rules.map { if (it.id == id) it.copy(conditions = change(it.conditions)) else it } }

    suspend fun updateSenderConditions(id: String, change: (RuleConditions) -> RuleConditions) =
        editContacts(SENDER_RULES) { rules -> rules.map { if (it.id == id) it.copy(conditions = change(it.conditions)) else it } }

    suspend fun updateAppConditions(packageName: String, change: (RuleConditions) -> RuleConditions) =
        context.dataStore.edit { p ->
            val updated = RuleJson.decodeApps(p[APP_RULES]).map {
                if (it.packageName == packageName) it.copy(conditions = change(it.conditions)) else it
            }
            p[APP_RULES] = RuleJson.encodeApps(updated)
        }

    private suspend fun editSchedule(change: (QuietHoursSchedule) -> QuietHoursSchedule) = context.dataStore.edit { p ->
        p[QUIET_SCHEDULE] = change(QuietHoursSchedule.fromJson(p[QUIET_SCHEDULE])).toJson().toString()
    }

    /** Replaces the rule with the same id or name (one rule per contact), else adds it. */
    suspend fun saveCallerRule(rule: ContactRule) = editContacts(CALLER_RULES) { upsert(it, rule) }
    suspend fun deleteCallerRule(id: String) = editContacts(CALLER_RULES) { rules -> rules.filterNot { it.id == id } }
    suspend fun saveSenderRule(rule: ContactRule) = editContacts(SENDER_RULES) { upsert(it, rule) }
    suspend fun deleteSenderRule(id: String) = editContacts(SENDER_RULES) { rules -> rules.filterNot { it.id == id } }

    suspend fun saveAppRule(rule: AppRule) = context.dataStore.edit { p ->
        val rules = RuleJson.decodeApps(p[APP_RULES])
        val i = rules.indexOfFirst { it.packageName == rule.packageName }
        p[APP_RULES] = RuleJson.encodeApps(if (i >= 0) rules.toMutableList().also { it[i] = rule } else rules + rule)
    }

    suspend fun deleteAppRule(packageName: String) = context.dataStore.edit { p ->
        p[APP_RULES] = RuleJson.encodeApps(RuleJson.decodeApps(p[APP_RULES]).filterNot { it.packageName == packageName })
    }

    /** Replaces the rule with the same id, else adds it at the end; the list's order is match order. */
    suspend fun saveTextRule(rule: TextRule) = context.dataStore.edit { p ->
        val rules = RuleJson.decodeTexts(p[TEXT_RULES])
        val i = rules.indexOfFirst { it.id == rule.id }
        p[TEXT_RULES] = RuleJson.encodeTexts(if (i >= 0) rules.toMutableList().also { it[i] = rule } else rules + rule)
    }

    suspend fun deleteTextRule(id: String) = context.dataStore.edit { p ->
        p[TEXT_RULES] = RuleJson.encodeTexts(RuleJson.decodeTexts(p[TEXT_RULES]).filterNot { it.id == id })
    }

    /** Moves the text rule with [id] by [delta] positions (-1 up, +1 down); saved order is match order. */
    suspend fun moveTextRule(id: String, delta: Int) = context.dataStore.edit { p ->
        val updated = reorderTextRules(RuleJson.decodeTexts(p[TEXT_RULES]), id, delta)
        p[TEXT_RULES] = RuleJson.encodeTexts(updated)
    }

    private suspend fun editContacts(key: Preferences.Key<String>, change: (List<ContactRule>) -> List<ContactRule>) =
        context.dataStore.edit { p -> p[key] = RuleJson.encodeContacts(change(RuleJson.decodeContacts(p[key]))) }

    private fun upsert(rules: List<ContactRule>, rule: ContactRule): List<ContactRule> {
        val i = rules.indexOfFirst { it.id == rule.id || it.name.trim().equals(rule.name.trim(), ignoreCase = true) }
        return if (i >= 0) rules.toMutableList().also { it[i] = rule.copy(id = rules[i].id) } else rules + rule
    }

    /** Persists a buzz attempt's steps, battery reading and activity entries in one atomic commit. */
    suspend fun recordBuzz(run: BuzzRun?, battery: BandBattery?, entries: List<ActivityEntry>) = context.dataStore.edit { p ->
        run?.let { p[LAST_RUN] = encodeRun(it) }
        battery?.let { p[BATTERY] = encodeBattery(it) }
        if (entries.isNotEmpty()) {
            p[ACTIVITY] = encode(prependActivity(decode(p[ACTIVITY]), entries))
        }
    }

    suspend fun recordSkipped(entry: SkippedEntry) = context.dataStore.edit { p ->
        p[SKIPPED] = encodeSkipped(prependSkipped(decodeSkipped(p[SKIPPED]), entry))
    }

    suspend fun clearSkipped() = context.dataStore.edit { it.remove(SKIPPED) }

    suspend fun setBattery(battery: BandBattery) = context.dataStore.edit {
        it[BATTERY] = encodeBattery(battery)
    }

    private fun encodeBattery(battery: BandBattery): String = JSONObject()
        .put("percent", battery.percent)
        .put("charging", battery.charging)
        .put("at", battery.atMillis)
        .toString()

    private fun encodeRun(run: BuzzRun): String = JSONObject().apply {
        put("at", run.startedAtMillis)
        put("steps", JSONObject().apply {
            run.steps.forEach { (step, state) ->
                put(step.name, JSONObject().apply {
                    when (state) {
                        StepState.Waiting, StepState.Running -> put("state", "waiting")
                        is StepState.Done -> {
                            put("state", "done")
                            put("ms", state.millis)
                        }
                        is StepState.Failed -> {
                            put("state", "failed")
                            put("error", state.failure.error.name)
                            state.failure.detail?.let { put("detail", it) }
                        }
                    }
                })
            }
        })
    }.toString()

    private fun decodeRun(json: String?): BuzzRun? {
        if (json.isNullOrEmpty()) return null
        return runCatching {
            val o = JSONObject(json)
            val steps = o.getJSONObject("steps")
            BuzzRun(
                startedAtMillis = o.getLong("at"),
                steps = BuzzStep.entries.associateWith { step ->
                    val s = steps.optJSONObject(step.name)
                    when (s?.optString("state")) {
                        "done" -> StepState.Done(s.getLong("ms"))
                        "failed" -> StepState.Failed(
                            BuzzFailure(
                                error = BuzzError.entries.firstOrNull { it.name == s.optString("error") } ?: BuzzError.UNEXPECTED,
                                detail = s.optString("detail").ifEmpty { null }
                            )
                        )
                        else -> StepState.Waiting
                    }
                }
            )
        }.getOrNull()
    }

    private fun encode(entries: List<ActivityEntry>): String = JSONArray().apply {
        entries.forEach { e ->
            put(JSONObject().apply {
                put("at", e.atMillis)
                put("kind", e.kind.name)
                e.appName?.let { put("app", it) }
                e.packageName?.let { put("pkg", it) }
                e.tookMillis?.let { put("took", it) }
                e.error?.let { put("error", it.name) }
                e.detail?.let { put("detail", it) }
            })
        }
    }.toString()

    private fun decode(json: String?): List<ActivityEntry> {
        if (json.isNullOrEmpty()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                ActivityEntry(
                    atMillis = o.getLong("at"),
                    kind = AlertKind.valueOf(o.getString("kind")),
                    appName = o.optString("app").ifEmpty { null },
                    tookMillis = if (o.has("took")) o.getLong("took") else null,
                    error = o.optString("error").ifEmpty { null }?.let { name ->
                        BuzzError.entries.firstOrNull { it.name == name }
                    },
                    detail = o.optString("detail").ifEmpty { null },
                    packageName = o.optString("pkg").ifEmpty { null }
                )
            }
        }.getOrDefault(emptyList())
    }

    internal companion object {
        private val ENABLED = booleanPreferencesKey("enabled")
        private val CALLS = booleanPreferencesKey("calls")
        private val NOTIFICATIONS = booleanPreferencesKey("notifications")
        private val ONBOARDED = booleanPreferencesKey("onboarded")
        private val CALLS_ON = booleanPreferencesKey("calls_on")
        private val NOTIFICATIONS_ON = booleanPreferencesKey("notifications_on")
        private val CALL_FAVOURITES = booleanPreferencesKey("call_favourites")
        private val CALL_CONTACTS = booleanPreferencesKey("call_contacts")
        private val CALL_UNKNOWN = booleanPreferencesKey("call_unknown")
        private val CALLER_RULES = stringPreferencesKey("caller_rules")
        private val NOTIF_FAVOURITES = booleanPreferencesKey("notif_favourites")
        private val NOTIF_OTHERS = booleanPreferencesKey("notif_others")
        private val SENDER_RULES = stringPreferencesKey("sender_rules")
        private val APP_RULES = stringPreferencesKey("app_rules")
        private val TEXT_RULES = stringPreferencesKey("text_rules")
        private val BUZZ_PATTERN = stringPreferencesKey("buzz_pattern")
        private val CALL_BUZZ_PATTERN = stringPreferencesKey("call_buzz_pattern")
        private val NOTIF_BUZZ_PATTERN = stringPreferencesKey("notif_buzz_pattern")
        private val RING_SPEED = stringPreferencesKey("ring_speed")
        private val COOLDOWN = stringPreferencesKey("cooldown")
        private val DND_QUIET = booleanPreferencesKey("dnd_quiet")
        private val IN_USE_QUIET = booleanPreferencesKey("in_use_quiet")
        private val QUIET_HOURS = booleanPreferencesKey("quiet_hours")
        private val QUIET_START = intPreferencesKey("quiet_start")
        private val QUIET_END = intPreferencesKey("quiet_end")
        private val QUIET_SCHEDULE = stringPreferencesKey("quiet_schedule")
        private val ACTIVITY = stringPreferencesKey("activity")
        private val SKIPPED = stringPreferencesKey("skipped")
        private val LAST_RUN = stringPreferencesKey("last_run")
        private val BATTERY = stringPreferencesKey("battery")
        private val TRIAL_START = longPreferencesKey("trial_start")
        private val PURCHASED = booleanPreferencesKey("purchased")
        private val PAUSED_UNTIL = longPreferencesKey("paused_until")
        private val LAST_PAUSE_LENGTH = stringPreferencesKey("last_pause_length")
        private val NON_SETTINGS_KEYS: Set<Preferences.Key<*>> = setOf(
            ACTIVITY, SKIPPED, LAST_RUN, BATTERY, ONBOARDED, TRIAL_START, PURCHASED, LAST_PAUSE_LENGTH
        )
        private const val MAX_ACTIVITY = 30
        private const val MAX_SKIPPED = 30

        /** Prepends [added] (in arrival order) onto newest-first [existing], capped at [max]. */
        internal fun prependActivity(
            existing: List<ActivityEntry>,
            added: List<ActivityEntry>,
            max: Int = MAX_ACTIVITY
        ): List<ActivityEntry> = (added.asReversed() + existing).take(max)

        /** Prepends [entry] onto newest-first [existing], capped at [max]. */
        internal fun prependSkipped(
            existing: List<SkippedEntry>,
            entry: SkippedEntry,
            max: Int = MAX_SKIPPED
        ): List<SkippedEntry> = (listOf(entry) + existing).take(max)

        /** Moves the text rule with [id] by [delta] slots (-1 up, +1 down), ignoring out-of-range moves. */
        internal fun reorderTextRules(rules: List<TextRule>, id: String, delta: Int): List<TextRule> {
            val from = rules.indexOfFirst { it.id == id }
            val to = from + delta
            if (from < 0 || to !in rules.indices || from == to) return rules
            return rules.toMutableList().apply {
                val moved = removeAt(from)
                add(to, moved)
            }
        }

        /**
         * Distinct notification apps seen most recently across [activity] and [skipped], newest
         * first, capped at [max]. Used to pin recent apps at the top of the App Picker.
         */
        internal fun recentNotifiedApps(
            activity: List<ActivityEntry>,
            skipped: List<SkippedEntry>,
            max: Int = 10
        ): List<RecentApp> {
            val combined = buildList {
                activity.forEach { e ->
                    if (e.kind == AlertKind.NOTIFICATION && !e.packageName.isNullOrBlank() && !e.appName.isNullOrBlank()) {
                        add(Triple(e.atMillis, e.packageName, e.appName))
                    }
                }
                skipped.forEach { e ->
                    if (e.kind == AlertKind.NOTIFICATION && e.packageName.isNotBlank() && e.appName.isNotBlank()) {
                        add(Triple(e.atMillis, e.packageName, e.appName))
                    }
                }
            }.sortedByDescending { it.first }
            val seen = HashSet<String>()
            val result = ArrayList<RecentApp>()
            for ((_, pkg, name) in combined) {
                if (seen.add(pkg.lowercase())) {
                    result += RecentApp(pkg, name)
                    if (result.size >= max) break
                }
            }
            return result
        }

        internal fun encodeSkipped(entries: List<SkippedEntry>): String = JSONArray().apply {
            entries.forEach { e ->
                put(JSONObject().apply {
                    put("at", e.atMillis)
                    put("kind", e.kind.name)
                    put("app", e.appName)
                    put("pkg", e.packageName)
                    put("reason", e.reason.name)
                })
            }
        }.toString()

        internal fun decodeSkipped(json: String?): List<SkippedEntry> {
            if (json.isNullOrEmpty()) return emptyList()
            val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                runCatching {
                    val o = array.getJSONObject(i)
                    val reason = SkipReason.entries.firstOrNull { it.name == o.getString("reason") } ?: return@mapNotNull null
                    SkippedEntry(
                        atMillis = o.getLong("at"),
                        kind = AlertKind.valueOf(o.getString("kind")),
                        appName = o.optString("app"),
                        packageName = o.optString("pkg"),
                        reason = reason
                    )
                }.getOrNull()
            }
        }
    }
}

/**
 * Emits the active pause deadline (or 0 when not paused) and emits 0 the moment a timed pause runs
 * out. Shared by the UI and the Quick Settings tile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<Long>.activePauseUntil(now: () -> Long = System::currentTimeMillis): Flow<Long> =
    distinctUntilChanged().transformLatest { until ->
        val left = until - now()
        if (left <= 0) {
            emit(0L)
        } else {
            emit(until)
            if (until != PauseLength.UNTIL_RESUMED_MILLIS) {
                delay(left)
                emit(0L)
            }
        }
    }
