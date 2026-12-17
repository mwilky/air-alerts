package com.mwilky.airalerts

import org.json.JSONArray
import org.json.JSONObject

/**
 * A caller, or a message sender, matched by the name the notification shows. [buzz] false keeps it
 * quiet; [conditions] are its own Do Not Disturb, quiet hours and buzz pattern settings.
 */
data class ContactRule(
    val id: String,
    val name: String,
    val buzz: Boolean = true,
    val conditions: RuleConditions = RuleConditions()
)

/** One app's notifications. [buzz] false keeps them quiet. */
data class AppRule(
    val packageName: String,
    val appName: String,
    val buzz: Boolean = true,
    val conditions: RuleConditions = RuleConditions()
)

/** Which part of a notification a [TextMatch] reads: its title, its message, or either. */
enum class TextMatchField(val id: String) {
    TITLE("title"),
    MESSAGE("message"),
    ANY("any");

    companion object {
        fun fromId(id: String?) = entries.find { it.id == id } ?: TITLE
    }
}

enum class TextMatchType(val id: String) {
    CONTAINS("contains"),
    EQUALS("equals");

    companion object {
        fun fromId(id: String?) = entries.find { it.id == id } ?: CONTAINS
    }
}

/**
 * What a [TextRule] looks for: any of the comma-separated words in [text], in a notification's
 * title, message or either, ignoring case, from one app ([packageName]) or any app when that's null.
 */
data class TextMatch(
    val field: TextMatchField = TextMatchField.TITLE,
    val type: TextMatchType = TextMatchType.CONTAINS,
    val text: String = "",
    val packageName: String? = null,
    val appName: String? = null
) {
    /** The words to look for. Blank ones between commas are dropped, so none means no match. */
    val terms: List<String>
        get() = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /**
     * Whether a notification from [pkg] matches. A message can be spread over several extras (the
     * short text, the expanded text, a conversation's newest message), so any one of [messages]
     * matching is enough.
     */
    fun matches(pkg: String, title: String?, messages: List<String>): Boolean {
        val wanted = terms
        if (wanted.isEmpty()) return false
        if (packageName != null && !packageName.equals(pkg, ignoreCase = true)) return false
        val candidates = when (field) {
            TextMatchField.TITLE -> listOfNotNull(title)
            TextMatchField.MESSAGE -> messages
            TextMatchField.ANY -> listOfNotNull(title) + messages
        }
        return candidates.any { candidate ->
            wanted.any { word ->
                when (type) {
                    TextMatchType.CONTAINS -> candidate.contains(word, ignoreCase = true)
                    TextMatchType.EQUALS -> candidate.trim().equals(word, ignoreCase = true)
                }
            }
        }
    }
}

/** Notifications whose title or message matches some text, e.g. a message containing "urgent". [buzz] false keeps them quiet. */
data class TextRule(
    val id: String,
    val match: TextMatch = TextMatch(),
    val buzz: Boolean = true,
    val conditions: RuleConditions = RuleConditions()
)

/** Which rule or default row matched an incoming call or notification. */
enum class MatchSource {
    TEXT_RULE,
    CONTACT_RULE,
    CALL_FAVOURITES,
    CALL_CONTACTS,
    CALL_UNKNOWN,
    NOTIF_FAVOURITES,
    APP_RULE,
    NOTIF_OTHERS
}

/** The rule or default row a call or notification fell to: whether it buzzes, its conditions and which rule matched. */
data class RuleMatchResult(
    val buzz: Boolean,
    val conditions: RuleConditions,
    val source: MatchSource = MatchSource.NOTIF_OTHERS
) {
    /** Its own pattern, else the Settings tab's default for [kind]. */
    fun pattern(settings: AlertSettings, kind: AlertKind) = conditions.pattern ?: when (kind) {
        AlertKind.CALL -> settings.callBuzzPattern
        AlertKind.NOTIFICATION, AlertKind.TEST -> settings.notifBuzzPattern
    }
}

/**
 * Which calls and notifications buzz. Each page's default rows apply when no custom rule matches,
 * in this order: text rule (notifications only), contact rule, then favourites, app rule and the
 * catch-all rows. Whichever matches also supplies the Do Not Disturb and quiet hours settings
 * (see [conditionsBlock]).
 */
internal object RuleMatch {
    /**
     * [isFavourite] and [isSaved] look the caller up in Contacts; [isSaved] is null when the app
     * can't read Contacts.
     */
    fun callMatch(
        settings: AlertSettings,
        caller: String,
        isFavourite: (String) -> Boolean,
        isSaved: (String) -> Boolean?
    ): RuleMatchResult {
        nameMatch(caller, settings.callerRules)?.let {
            return RuleMatchResult(it.buzz, it.conditions, MatchSource.CONTACT_RULE)
        }
        if (settings.callFavourites && caller.isNotBlank() && isFavourite(caller)) {
            return RuleMatchResult(true, settings.callFavouritesWhen, MatchSource.CALL_FAVOURITES)
        }
        val saved = isSaved(caller) ?: !looksLikeNumber(caller)
        return if (saved) {
            RuleMatchResult(settings.callContacts, settings.callContactsWhen, MatchSource.CALL_CONTACTS)
        } else {
            RuleMatchResult(settings.callUnknown, settings.callUnknownWhen, MatchSource.CALL_UNKNOWN)
        }
    }

    /** [title] and [messages] are what text rules read; the first text rule that matches wins. */
    fun notificationMatch(
        settings: AlertSettings,
        packageName: String,
        sender: String,
        isFavourite: (String) -> Boolean,
        title: String? = null,
        messages: List<String> = emptyList()
    ): RuleMatchResult {
        settings.textRules.firstOrNull { it.match.matches(packageName, title, messages) }
            ?.let { return RuleMatchResult(it.buzz, it.conditions, MatchSource.TEXT_RULE) }
        nameMatch(sender, settings.senderRules)?.let {
            return RuleMatchResult(it.buzz, it.conditions, MatchSource.CONTACT_RULE)
        }
        if (settings.notifFavourites && sender.isNotBlank() && isFavourite(sender)) {
            return RuleMatchResult(true, settings.notifFavouritesWhen, MatchSource.NOTIF_FAVOURITES)
        }
        settings.appRules.firstOrNull { it.packageName.equals(packageName, ignoreCase = true) }
            ?.let { return RuleMatchResult(it.buzz, it.conditions, MatchSource.APP_RULE) }
        return RuleMatchResult(settings.notifOthers, settings.notifOthersWhen, MatchSource.NOTIF_OTHERS)
    }

    fun callBuzzes(settings: AlertSettings, caller: String, isFavourite: (String) -> Boolean, isSaved: (String) -> Boolean?) =
        callMatch(settings, caller, isFavourite, isSaved).buzz

    fun notificationBuzzes(settings: AlertSettings, packageName: String, sender: String, isFavourite: (String) -> Boolean) =
        notificationMatch(settings, packageName, sender, isFavourite).buzz

    /**
     * Without Contacts access, a caller the dialer shows as a number (or nothing) is taken as
     * unknown: it shows the saved name for everyone in Contacts.
     */
    fun looksLikeNumber(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isEmpty() || trimmed.all { it.isDigit() || it in "+-() ." }
    }

    private fun nameMatch(incoming: String, rules: List<ContactRule>): ContactRule? {
        if (incoming.isBlank()) return null
        return rules.firstOrNull { contactNamesMatch(it.name, incoming) }
    }

    /**
     * Exact display-name match. Blank names never match, and a short name must
     * not match as part of a longer one ("Ann" vs "Joanne").
     */
    fun contactNamesMatch(ruleName: String, incomingName: String): Boolean {
        val rule = ruleName.trim()
        val incoming = incomingName.trim()
        if (rule.isEmpty() || incoming.isEmpty()) return false
        return rule.equals(incoming, ignoreCase = true)
    }
}

internal object RuleJson {
    fun encodeContacts(rules: List<ContactRule>): String = JSONArray().apply {
        rules.forEach {
            put(JSONObject().put("id", it.id).put("name", it.name).put("buzz", it.buzz).putConditions(it.conditions))
        }
    }.toString()

    fun decodeContacts(json: String?): List<ContactRule> = decode(json) { o ->
        ContactRule(
            id = o.getString("id"),
            name = o.getString("name"),
            buzz = o.optBoolean("buzz", true),
            conditions = RuleConditions.fromJson(o.optJSONObject("when"))
        )
    }

    fun encodeApps(rules: List<AppRule>): String = JSONArray().apply {
        rules.forEach {
            put(JSONObject().put("package", it.packageName).put("name", it.appName).put("buzz", it.buzz).putConditions(it.conditions))
        }
    }.toString()

    fun decodeApps(json: String?): List<AppRule> = decode(json) { o ->
        AppRule(
            packageName = o.getString("package"),
            appName = o.getString("name"),
            buzz = o.optBoolean("buzz", true),
            conditions = RuleConditions.fromJson(o.optJSONObject("when"))
        )
    }

    fun encodeTexts(rules: List<TextRule>): String = JSONArray().apply {
        rules.forEach {
            put(encodeText(it))
        }
    }.toString()

    fun decodeTexts(json: String?): List<TextRule> = decode(json, ::decodeText)

    fun encodeText(rule: TextRule): JSONObject = JSONObject()
        .put("id", rule.id)
        .put("field", rule.match.field.id)
        .put("matchType", rule.match.type.id)
        .put("text", rule.match.text)
        .apply {
            rule.match.packageName?.let { put("package", it) }
            rule.match.appName?.let { put("appName", it) }
        }
        .put("buzz", rule.buzz)
        .putConditions(rule.conditions)

    fun decodeText(o: JSONObject): TextRule = TextRule(
        id = o.getString("id"),
        match = TextMatch(
            field = TextMatchField.fromId(o.optString("field")),
            type = TextMatchType.fromId(o.optString("matchType")),
            text = o.optString("text"),
            packageName = o.optString("package").takeIf { it.isNotBlank() },
            appName = o.optString("appName").takeIf { it.isNotBlank() }
        ),
        buzz = o.optBoolean("buzz", true),
        conditions = RuleConditions.fromJson(o.optJSONObject("when"))
    )

    /** Only a rule that overrides the Settings tab stores its conditions. */
    private fun JSONObject.putConditions(conditions: RuleConditions): JSONObject =
        if (conditions == RuleConditions()) this else put("when", conditions.toJson())

    /** Skips entries it can't read rather than dropping the whole list. */
    private fun <T> decode(json: String?, read: (JSONObject) -> T): List<T> {
        if (json.isNullOrEmpty()) return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i -> runCatching { read(array.getJSONObject(i)) }.getOrNull() }
    }
}
