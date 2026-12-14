package com.mwilky.airalerts

import com.mwilky.airalerts.band.BuzzPattern
import org.json.JSONArray
import org.json.JSONObject

/**
 * Portable JSON backup of [AlertSettings] (rules, switches, buzz patterns, cooldown and
 * conditions). Deliberately excludes transient device state ([AlertSettings.pausedUntil], activity
 * history, battery) and licensing state.
 */
internal object SettingsBackup {
    const val FORMAT = "air-alerts-backup"
    const val VERSION = 1
    const val FILE_NAME = "air-alerts-backup.json"
    private const val DAY_MINUTES = 24 * 60

    fun encode(settings: AlertSettings): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("settings", JSONObject().apply {
            put("calls", settings.calls)
            put("notifications", settings.notifications)
            put("callFavourites", settings.callFavourites)
            put("callContacts", settings.callContacts)
            put("callUnknown", settings.callUnknown)
            put("callerRules", JSONArray(RuleJson.encodeContacts(settings.callerRules)))
            put("notifFavourites", settings.notifFavourites)
            put("notifOthers", settings.notifOthers)
            put("senderRules", JSONArray(RuleJson.encodeContacts(settings.senderRules)))
            put("appRules", JSONArray(RuleJson.encodeApps(settings.appRules)))
            put("textRules", JSONArray(RuleJson.encodeTexts(settings.textRules)))
            put("callBuzzPattern", settings.callBuzzPattern.name)
            put("notifBuzzPattern", settings.notifBuzzPattern.name)
            put("ringSpeed", settings.ringSpeed.name)
            put("cooldown", settings.cooldown.name)
            put("dndQuiet", settings.dndQuiet)
            put("inUseQuiet", settings.inUseQuiet)
            put("quietHours", settings.quietHours)
            put("quietStart", settings.quietStart)
            put("quietEnd", settings.quietEnd)
            put("quietSchedule", settings.quietSchedule.toJson())
            put("rowConditions", JSONObject().apply {
                DefaultRow.entries.forEach { row ->
                    val c = settings.conditionsOf(row)
                    if (c != RuleConditions()) put(row.key, c.toJson())
                }
            })
        })
    }.toString(2)

    /** Parses a backup JSON string, or returns null if it isn't a valid supported Air Alerts backup. */
    fun decode(raw: String): AlertSettings? = runCatching {
        val root = JSONObject(raw)
        if (root.optString("format") != FORMAT) return null
        if (root.optInt("version", -1) != VERSION) return null
        val s = root.optJSONObject("settings") ?: return null
        val defaults = AlertSettings()
        val rowConditions = s.optJSONObject("rowConditions")
        fun row(r: DefaultRow) = RuleConditions.fromJson(rowConditions?.optJSONObject(r.key))
        AlertSettings(
            calls = s.optBoolean("calls", defaults.calls),
            notifications = s.optBoolean("notifications", defaults.notifications),
            callFavourites = s.optBoolean("callFavourites", defaults.callFavourites),
            callContacts = s.optBoolean("callContacts", defaults.callContacts),
            callUnknown = s.optBoolean("callUnknown", defaults.callUnknown),
            callerRules = RuleJson.decodeContacts(s.optJSONArray("callerRules")?.toString()),
            notifFavourites = s.optBoolean("notifFavourites", defaults.notifFavourites),
            notifOthers = s.optBoolean("notifOthers", defaults.notifOthers),
            senderRules = RuleJson.decodeContacts(s.optJSONArray("senderRules")?.toString()),
            appRules = RuleJson.decodeApps(s.optJSONArray("appRules")?.toString()),
            textRules = RuleJson.decodeTexts(s.optJSONArray("textRules")?.toString()),
            callBuzzPattern = BuzzPattern.entries.firstOrNull { it.name == s.optString("callBuzzPattern") }
                ?: defaults.callBuzzPattern,
            notifBuzzPattern = BuzzPattern.entries.firstOrNull { it.name == s.optString("notifBuzzPattern") }
                ?: defaults.notifBuzzPattern,
            ringSpeed = RingSpeed.entries.firstOrNull { it.name == s.optString("ringSpeed") }
                ?: defaults.ringSpeed,
            cooldown = Cooldown.entries.firstOrNull { it.name == s.optString("cooldown") }
                ?: defaults.cooldown,
            dndQuiet = s.optBoolean("dndQuiet", defaults.dndQuiet),
            inUseQuiet = s.optBoolean("inUseQuiet", defaults.inUseQuiet),
            quietHours = s.optBoolean("quietHours", defaults.quietHours),
            quietStart = s.optInt("quietStart", defaults.quietStart).mod(DAY_MINUTES),
            quietEnd = s.optInt("quietEnd", defaults.quietEnd).mod(DAY_MINUTES),
            quietSchedule = QuietHoursSchedule.fromJson(s.optJSONObject("quietSchedule")?.toString()),
            callFavouritesWhen = row(DefaultRow.CALL_FAVOURITES),
            callContactsWhen = row(DefaultRow.CALL_CONTACTS),
            callUnknownWhen = row(DefaultRow.CALL_UNKNOWN),
            notifFavouritesWhen = row(DefaultRow.NOTIF_FAVOURITES),
            notifOthersWhen = row(DefaultRow.NOTIF_OTHERS)
        )
    }.getOrNull()
}
