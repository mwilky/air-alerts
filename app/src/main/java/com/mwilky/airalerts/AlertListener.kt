package com.mwilky.airalerts

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.os.Parcelable
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Sees calls and notifications as they arrive and asks [AlertBuzzer] for a buzz. Android keeps a
 * notification listener running, so no foreground service is needed.
 */
class AlertListener : NotificationListenerService() {
    private val app get() = application as AirAlertsApp

    /** Guards [buzzedCalls] and [ringingCalls] across Binder callback threads. */
    private val callLock = Any()

    /** Calls start one buzz each, not another for every update while they ring. */
    private val buzzedCalls = mutableSetOf<String>()

    /** True while each incoming call rings; the buzz repeats until it turns false. */
    private val ringingCalls = mutableMapOf<String, MutableStateFlow<Boolean>>()

    /** Last buzz per notification key, so an update re-posting it doesn't buzz again. */
    private val recent = RecentNotificationTracker(REPEAT_GAP_MS)

    /** Last buzz per chat or app, for the cooldown. Checked on the app's scope, so it locks itself. */
    private val cooldowns = CooldownTracker()

    /** Deduplicates repeated skipped-log entries for rapid notification updates. */
    private val skippedDeduper = SkippedDeduper(REPEAT_GAP_MS)

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (sbn.packageName == packageName) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // A call we buzzed for still counts once answered: Android 12's Phone app drops the call
        // category from the notification then, and that update is what ends the ringing.
        val isCall = n.category == Notification.CATEGORY_CALL || synchronized(callLock) { sbn.key in buzzedCalls }
        val ranking = Ranking().also { rankingMap.getRanking(sbn.key, it) }
        // What Do Not Disturb hides, and whether it's on at all; the matching rule decides.
        val dndHidden = !ranking.matchesInterruptionFilter()
        val dndOn = currentInterruptionFilter.let { it != INTERRUPTION_FILTER_ALL && it != INTERRUPTION_FILTER_UNKNOWN }
        // In use: the screen is on and unlocked as the notification arrives.
        val phoneInUse = getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked

        var ringing: MutableStateFlow<Boolean>? = null
        val onlyAlertOnce = n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
        val kind = if (isCall) {
            val type = callType(n)
            Log.d(TAG, "call ${sbn.packageName} type $type")
            val skip = synchronized(callLock) {
                if (sbn.key in buzzedCalls) {
                    // The same call updated: answered (ongoing) or being screened ends the ringing.
                    if (type != Notification.CallStyle.CALL_TYPE_INCOMING) ringingCalls[sbn.key]?.value = false
                    true
                } else if (type == Notification.CallStyle.CALL_TYPE_ONGOING || type == Notification.CallStyle.CALL_TYPE_SCREENING) {
                    // A call you make, or one already answered or being screened, doesn't buzz.
                    true
                } else {
                    buzzedCalls += sbn.key
                    // Apps that don't say the call's type get the old single buzz.
                    if (type == Notification.CallStyle.CALL_TYPE_INCOMING) {
                        ringing = MutableStateFlow(true).also { ringingCalls[sbn.key] = it }
                    }
                    false
                }
            }
            if (skip) return
            AlertKind.CALL
        } else {
            if (sbn.isOngoing || ranking.importance < NotificationManager.IMPORTANCE_DEFAULT) return
            if (recent.isSuppressed(sbn.key, onlyAlertOnce, System.currentTimeMillis())) return
            AlertKind.NOTIFICATION
        }
        val appName = appLabel(sbn.packageName)
        // The caller or sender as the notification shows them: the saved name for a contact.
        val person = senderName(n)
        val title = if (isCall) null else title(n)
        val messages = if (isCall) emptyList() else messages(n)
        val chatKey = if (isCall) null else cooldownKey(
            packageName = sbn.packageName,
            isConversation = ranking.isConversation ||
                n.extras?.getString(Notification.EXTRA_TEMPLATE) == Notification.MessagingStyle::class.java.name,
            shortcutId = n.shortcutId,
            conversationTitle = n.extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            sender = title
        )
        app.scope.launch(Dispatchers.IO) {
            val settings = app.store.currentSettings()
            val now = System.currentTimeMillis()
            suspend fun logSkip(reason: SkipReason) {
                if (kind == AlertKind.NOTIFICATION && !skippedDeduper.shouldRecord(sbn.key, reason, onlyAlertOnce, now)) return
                app.store.recordSkipped(
                    SkippedEntry(
                        atMillis = now,
                        kind = kind,
                        appName = appName,
                        packageName = sbn.packageName,
                        reason = reason
                    )
                )
            }
            if (settings.isPaused(now)) {
                logSkip(SkipReason.PAUSED)
                return@launch
            }
            if (kind == AlertKind.CALL && !settings.calls) {
                logSkip(SkipReason.CALLS_OFF)
                return@launch
            }
            if (kind == AlertKind.NOTIFICATION && !settings.notifications) {
                logSkip(SkipReason.NOTIFICATIONS_OFF)
                return@launch
            }
            val contact = lazy(LazyThreadSafetyMode.NONE) { Contacts.lookup(this@AlertListener, person) }
            val isFavourite = { _: String -> contact.value.favourite }
            val match = when (kind) {
                AlertKind.CALL -> RuleMatch.callMatch(settings, person, isFavourite) { contact.value.saved }
                else -> RuleMatch.notificationMatch(settings, sbn.packageName, person, isFavourite, title, messages)
            }
            if (!match.buzz) {
                logSkip(SkipReason.fromQuietMatch(match.source))
                return@launch
            }
            val blockedBy = blockingCondition(
                match.conditions,
                settings,
                dndHidden,
                dndOn,
                phoneInUse,
                currentMinutesOfWeek(now),
                localeWeekendDays()
            )
            if (blockedBy != null) {
                logSkip(SkipReason.fromCondition(blockedBy))
                return@launch
            }
            if (kind == AlertKind.CALL && ringing?.value == false) return@launch
            // Check recent before cooldown so suppressed duplicates don't extend cooldown; record
            // recent only after cooldown passes so held-back notifications don't block later updates.
            if (kind == AlertKind.NOTIFICATION && recent.isSuppressed(sbn.key, onlyAlertOnce, now)) return@launch
            if (!Licensing.entitled(app.store)) {
                logSkip(SkipReason.TRIAL_ENDED)
                return@launch
            }
            if (chatKey != null && !cooldowns.tryBuzz(chatKey, match.conditions.cooldown ?: settings.cooldown, now)) {
                logSkip(SkipReason.COOLDOWN)
                return@launch
            }
            if (kind == AlertKind.NOTIFICATION && !recent.tryRecord(sbn.key, onlyAlertOnce, now)) return@launch
            app.buzzer.request(AlertBuzzer.Trigger(kind, match.pattern(settings, kind), appName, sbn.postTime, ringing, sbn.packageName))
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(callLock) {
            buzzedCalls.remove(sbn.key)
            ringingCalls.remove(sbn.key)?.value = false
        }
        recent.remove(sbn.key)
        skippedDeduper.remove(sbn.key)
    }

    override fun onListenerDisconnected() {
        // We'd no longer hear the call end, so stop any buzzing now and clear stale keys.
        synchronized(callLock) {
            ringingCalls.values.forEach { it.value = false }
            ringingCalls.clear()
            buzzedCalls.clear()
        }
        recent.clear()
        skippedDeduper.clear()
    }

    /**
     * The call's [Notification.CallStyle] type. Android 14 and later say it outright. Before that,
     * a ringing call opens full screen (Android 12's Phone app does, with Answer and Decline), while
     * one in progress or being made only stays in the shade. Seen on the Android 12 emulator.
     */
    private fun callType(n: Notification): Int {
        val extras = n.extras
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return extras?.getInt(Notification.EXTRA_CALL_TYPE, Notification.CallStyle.CALL_TYPE_UNKNOWN)
                ?: Notification.CallStyle.CALL_TYPE_UNKNOWN
        }
        return when {
            n.fullScreenIntent != null || extras?.containsKey(Notification.EXTRA_ANSWER_INTENT) == true ->
                Notification.CallStyle.CALL_TYPE_INCOMING
            n.flags and Notification.FLAG_ONGOING_EVENT != 0 || extras?.containsKey(Notification.EXTRA_HANG_UP_INTENT) == true ->
                Notification.CallStyle.CALL_TYPE_ONGOING
            else -> Notification.CallStyle.CALL_TYPE_UNKNOWN
        }
    }

    /** The first named person, else the title, else the conversation's title. */
    private fun senderName(n: Notification): String {
        val extras = n.extras ?: return ""
        @Suppress("DEPRECATION")
        val people: List<Person>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java)
        } else {
            extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST)
        }
        people
            ?.firstOrNull { !it.name.isNullOrBlank() }?.name?.toString()?.let { return it }
        extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        return extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
    }

    /** The title text rules read: the bold first line, else the conversation's title. */
    private fun title(n: Notification): String? {
        val extras = n.extras ?: return null
        return extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.takeIf { it.isNotBlank() }
    }

    /**
     * Every place an app may have put the message: the collapsed text, the expanded text, an
     * inbox's lines and a conversation's newest message. A text rule matches if any of them does.
     */
    private fun messages(n: Notification): List<String> {
        val extras = n.extras ?: return emptyList()
        @Suppress("DEPRECATION")
        val conversation: Array<Parcelable>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
        } else {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        }
        return buildList {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.let { add(it.toString()) }
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { add(it.toString()) }
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it.toString()) }
            conversation
                ?.let { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
                ?.lastOrNull()?.text?.let { add(it.toString()) }
        }.filter { it.isNotBlank() }.distinct()
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    companion object {
        private const val TAG = "AirAlerts"
        private const val REPEAT_GAP_MS = 5_000L

        fun hasAccess(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(ComponentName(context, AlertListener::class.java))
    }
}

/**
 * Tracks when each notification key last actually buzzed, so rapid updates or
 * [Notification.FLAG_ONLY_ALERT_ONCE] re-posts don't buzz again. Held-back notifications aren't
 * recorded, so a later update that matches still buzzes. Safe to call from any thread.
 */
internal class RecentNotificationTracker(
    private val repeatGapMs: Long = 5_000L,
    private val maxKeys: Int = 200
) {
    private val lastBuzz = LinkedHashMap<String, Long>()

    @Synchronized
    fun isSuppressed(key: String, onlyAlertOnce: Boolean, nowMillis: Long): Boolean {
        val last = lastBuzz[key] ?: return false
        return onlyAlertOnce || nowMillis - last < repeatGapMs
    }

    /** Records [key] as buzzed if not already suppressed; returns false if suppressed. */
    @Synchronized
    fun tryRecord(key: String, onlyAlertOnce: Boolean, nowMillis: Long): Boolean {
        if (isSuppressed(key, onlyAlertOnce, nowMillis)) return false
        lastBuzz.remove(key)
        lastBuzz[key] = nowMillis
        if (lastBuzz.size > maxKeys) lastBuzz.keys.take(lastBuzz.size - maxKeys / 2).forEach(lastBuzz::remove)
        return true
    }

    @Synchronized
    fun remove(key: String) {
        lastBuzz.remove(key)
    }

    @Synchronized
    fun clear() = lastBuzz.clear()
}

/**
 * Prevents repeated updates of the same skipped notification from spamming the Skipped log.
 * Suppresses an identical `(key, reason)` while [onlyAlertOnce] is set or within [repeatGapMs].
 */
internal class SkippedDeduper(
    private val repeatGapMs: Long = 5_000L,
    private val maxKeys: Int = 200
) {
    private val lastSkip = LinkedHashMap<String, Pair<SkipReason, Long>>()

    @Synchronized
    fun shouldRecord(key: String, reason: SkipReason, onlyAlertOnce: Boolean, nowMillis: Long): Boolean {
        val prev = lastSkip[key]
        if (prev != null && prev.first == reason && (onlyAlertOnce || nowMillis - prev.second < repeatGapMs)) {
            return false
        }
        lastSkip.remove(key)
        lastSkip[key] = reason to nowMillis
        if (lastSkip.size > maxKeys) lastSkip.keys.take(lastSkip.size - maxKeys / 2).forEach(lastSkip::remove)
        return true
    }

    @Synchronized
    fun remove(key: String) {
        lastSkip.remove(key)
    }

    @Synchronized
    fun clear() = lastSkip.clear()
}
