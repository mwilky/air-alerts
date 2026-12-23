package com.mwilky.airalerts

import com.mwilky.airalerts.band.BuzzPattern
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

// The Settings tab's conditions: Do Not Disturb, the phone being in use and quiet hours, which every
// rule follows unless it says otherwise. All pure Kotlin apart from the locale's weekend, so the JVM tests cover it.

private const val DAY_MINUTES = 24 * 60
private const val WEEK_MINUTES = 7 * DAY_MINUTES

/** A rule's override for a condition: follow the Settings tab, always buzz, or always stay quiet. */
enum class ConditionMode {
    INHERIT, ALWAYS, SKIP;

    fun blockedBy(globalEnabled: Boolean, active: Boolean): Boolean = when (this) {
        ALWAYS -> false
        SKIP -> active
        INHERIT -> globalEnabled && active
    }

    companion object {
        fun fromName(name: String?): ConditionMode = entries.firstOrNull { it.name == name } ?: INHERIT
    }
}

/**
 * A rule's or default row's own Do Not Disturb, in use, quiet hours, buzz pattern and cooldown
 * settings. [quietStart] and [quietEnd] (minutes from midnight) are its own quiet window, used only
 * with [quiet] set to SKIP; without one it uses the Settings tab's times. A null [pattern] or
 * [cooldown] follows the Settings tab's.
 */
data class RuleConditions(
    val dnd: ConditionMode = ConditionMode.INHERIT,
    val quiet: ConditionMode = ConditionMode.INHERIT,
    val quietStart: Int? = null,
    val quietEnd: Int? = null,
    val pattern: BuzzPattern? = null,
    val inUse: ConditionMode = ConditionMode.INHERIT,
    val cooldown: Cooldown? = null
) {
    /** Whether no condition currently overrides the Settings tab (ignoring any remembered custom quiet times). */
    val isDefault get() = dnd == ConditionMode.INHERIT && inUse == ConditionMode.INHERIT && quiet == ConditionMode.INHERIT &&
        pattern == null && cooldown == null

    fun toJson(): JSONObject = JSONObject().apply {
        put("dnd", dnd.name)
        put("inUse", inUse.name)
        put("quiet", quiet.name)
        quietStart?.let { put("quietStart", it) }
        quietEnd?.let { put("quietEnd", it) }
        pattern?.let { put("pattern", it.name) }
        cooldown?.let { put("cooldown", it.name) }
    }

    companion object {
        /** Missing or unreadable parts fall back to following the Conditions tab. */
        fun fromJson(json: JSONObject?): RuleConditions {
            if (json == null) return RuleConditions()
            return RuleConditions(
                dnd = ConditionMode.fromName(json.optString("dnd")),
                quiet = ConditionMode.fromName(json.optString("quiet")),
                quietStart = if (json.has("quietStart")) json.optInt("quietStart") else null,
                quietEnd = if (json.has("quietEnd")) json.optInt("quietEnd") else null,
                pattern = BuzzPattern.entries.firstOrNull { it.name == json.optString("pattern") },
                inUse = ConditionMode.fromName(json.optString("inUse")),
                cooldown = Cooldown.entries.firstOrNull { it.name == json.optString("cooldown") }
            )
        }

        fun fromJson(raw: String?): RuleConditions =
            if (raw.isNullOrBlank()) RuleConditions() else runCatching { fromJson(JSONObject(raw)) }.getOrDefault(RuleConditions())
    }
}

/** Minutes from midnight. If [startMinutes] > [endMinutes], the window crosses midnight. */
internal fun isInQuietHoursWindow(nowMinutes: Int, startMinutes: Int, endMinutes: Int): Boolean {
    val now = nowMinutes.mod(DAY_MINUTES)
    val start = startMinutes.mod(DAY_MINUTES)
    val end = endMinutes.mod(DAY_MINUTES)
    return if (start == end) {
        false
    } else if (start < end) {
        now in start until end
    } else {
        now >= start || now < end
    }
}

/**
 * Minutes from Monday 00:00, local time. A single window only looks at the time of day in it, so
 * this serves both those and the weekly ones.
 */
internal fun currentMinutesOfWeek(nowMillis: Long = System.currentTimeMillis()): Int {
    val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())
    return (now.dayOfWeek.value - 1) * DAY_MINUTES + now.hour * 60 + now.minute
}

/**
 * One day's quiet window, in minutes from midnight. It belongs to the day it starts on, so
 * Friday's 22:00 to 07:00 runs into Saturday morning, as Android's own bedtime schedules do.
 */
data class QuietWindow(val startMinutes: Int, val endMinutes: Int, val enabled: Boolean = true) {
    internal val start: Int get() = startMinutes.mod(DAY_MINUTES)
    internal val end: Int get() = endMinutes.mod(DAY_MINUTES)

    /** Switched off, or starting when it ends: no quiet time that day. */
    val isEmpty: Boolean get() = !enabled || start == end
}

/** How the Conditions tab's quiet hours vary through the week. */
enum class QuietHoursRepeat(val id: String) {
    EVERY_DAY("every_day"),
    WEEKDAYS_WEEKENDS("weekdays_weekends"),
    EACH_DAY("each_day");

    companion object {
        fun fromId(id: String?) = entries.find { it.id == id } ?: EVERY_DAY
    }
}

/**
 * The quiet hours beyond their switch and main window, which is every day's window, or the
 * weekdays' with [repeat] set to WEEKDAYS_WEEKENDS. Each mode keeps its own times while another is
 * chosen, so switching back finds them as they were. A null [weekend] follows the main window, and
 * a day missing from [days] follows what WEEKDAYS_WEEKENDS would give it.
 */
data class QuietHoursSchedule(
    val repeat: QuietHoursRepeat = QuietHoursRepeat.EVERY_DAY,
    val weekend: QuietWindow? = null,
    val days: Map<DayOfWeek, QuietWindow> = emptyMap()
) {
    fun windowFor(day: DayOfWeek, main: QuietWindow, weekendDays: Set<DayOfWeek>): QuietWindow {
        val weekly = if (day in weekendDays) weekend ?: main else main
        return when (repeat) {
            QuietHoursRepeat.EVERY_DAY -> main
            QuietHoursRepeat.WEEKDAYS_WEEKENDS -> weekly
            QuietHoursRepeat.EACH_DAY -> days[day] ?: weekly
        }
    }

    /** Each day's window, Monday first. */
    fun week(main: QuietWindow, weekendDays: Set<DayOfWeek>): List<QuietWindow> =
        DayOfWeek.entries.map { windowFor(it, main, weekendDays) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("repeat", repeat.id)
        weekend?.let { put("weekend", it.toJson()) }
        put("days", JSONObject().apply { days.forEach { (day, window) -> put(day.name, window.toJson()) } })
    }

    companion object {
        fun fromJson(raw: String?): QuietHoursSchedule {
            if (raw.isNullOrBlank()) return QuietHoursSchedule()
            return try {
                val json = JSONObject(raw)
                val days = json.optJSONObject("days")
                QuietHoursSchedule(
                    repeat = QuietHoursRepeat.fromId(json.optString("repeat")),
                    weekend = json.optJSONObject("weekend")?.toQuietWindow(),
                    days = DayOfWeek.entries
                        .mapNotNull { day -> days?.optJSONObject(day.name)?.let { day to it.toQuietWindow() } }
                        .toMap()
                )
            } catch (_: Exception) {
                QuietHoursSchedule()
            }
        }
    }
}

private fun QuietWindow.toJson(): JSONObject = JSONObject().apply {
    put("start", startMinutes)
    put("end", endMinutes)
    put("enabled", enabled)
}

private fun JSONObject.toQuietWindow() = QuietWindow(getInt("start"), getInt("end"), optBoolean("enabled", true))

/** The days the user's locale counts as the weekend: Saturday and Sunday in most, not all. */
internal fun localeWeekendDays(locale: Locale = Locale.getDefault()): Set<DayOfWeek> {
    val week = android.icu.util.Calendar.getInstance(locale).weekData
    // ICU counts from Sunday = 1, java.time from Monday = 1.
    fun dayOf(icuDay: Int) = DayOfWeek.SUNDAY.plus((icuDay - 1).toLong())
    val days = mutableSetOf<DayOfWeek>()
    var day = dayOf(week.weekendOnset)
    while (days.add(day) && day != dayOf(week.weekendCease)) day = day.plus(1)
    return days
}

/**
 * Whether [nowWeekMinutes] (see [currentMinutesOfWeek]) falls in one of [week]'s windows, Monday
 * first: today's from its start, or the end of yesterday's that runs past midnight.
 */
internal fun isInWeeklyQuietHours(nowWeekMinutes: Int, week: List<QuietWindow>): Boolean {
    if (week.size != 7) return false
    val now = nowWeekMinutes.mod(WEEK_MINUTES)
    val day = now / DAY_MINUTES
    val minute = now % DAY_MINUTES
    val today = week[day]
    val yesterday = week[(day + 6) % 7]
    val inToday = !today.isEmpty && minute >= today.start && (today.start > today.end || minute < today.end)
    val inYesterdays = !yesterday.isEmpty && yesterday.start > yesterday.end && minute < yesterday.end
    return inToday || inYesterdays
}

/**
 * The time of day the next of [week]'s windows to finish after [nowWeekMinutes] ends, which is
 * when quiet hours hand back to buzzes. Null when every day is empty.
 */
internal fun nextQuietEndMinutes(week: List<QuietWindow>, nowWeekMinutes: Int): Int? {
    if (week.size != 7) return null
    val now = nowWeekMinutes.mod(WEEK_MINUTES)
    val today = now / DAY_MINUTES
    var earliestEndsAt: Int? = null
    var earliestEndMinute: Int? = null
    // Start from yesterday, whose overnight window may still be running.
    for (offset in -1..7) {
        val window = week[(today + offset).mod(7)].takeUnless { it.isEmpty } ?: continue
        val endsAt = (today + offset) * DAY_MINUTES + window.end + if (window.start > window.end) DAY_MINUTES else 0
        if (endsAt > now && (earliestEndsAt == null || endsAt < earliestEndsAt)) {
            earliestEndsAt = endsAt
            earliestEndMinute = window.end
        }
    }
    return earliestEndMinute
}

/**
 * "Morning" is when quiet hours next end, so a pause until morning hands over to the same schedule,
 * or 07:00 for anyone without quiet hours.
 */
internal fun pauseMorningMinutes(
    quietHoursEnabled: Boolean,
    quietHoursWeek: List<QuietWindow>,
    nowWeekMinutes: Int
): Int = (if (quietHoursEnabled) nextQuietEndMinutes(quietHoursWeek, nowWeekMinutes) else null) ?: DEFAULT_MORNING_MINUTES

/** The next time the clock reads [minutesOfDay] after [nowMillis]: later today, or else tomorrow. */
internal fun nextTimeOfDayMillis(
    nowMillis: Long,
    minutesOfDay: Int,
    zone: ZoneId = ZoneId.systemDefault()
): Long {
    val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val minutes = minutesOfDay.mod(DAY_MINUTES)
    val today = now.toLocalDate().atTime(minutes / 60, minutes % 60).atZone(zone)
    val next = if (today.isAfter(now)) today else today.plusDays(1)
    return next.toInstant().toEpochMilli()
}

private const val DEFAULT_MORNING_MINUTES = 7 * 60

/**
 * [globalWeek] is the Conditions tab's windows, Monday first; [nowMinutes] is minutes of the week.
 * A rule that stays quiet with its own window uses that one every day.
 */
internal fun quietHoursBlocked(
    mode: ConditionMode,
    globalEnabled: Boolean,
    globalWeek: List<QuietWindow>,
    overrideStart: Int?,
    overrideEnd: Int?,
    nowMinutes: Int
): Boolean {
    val inQuietHours = if (mode == ConditionMode.SKIP && overrideStart != null && overrideEnd != null) {
        isInQuietHoursWindow(nowMinutes, overrideStart, overrideEnd)
    } else {
        isInWeeklyQuietHours(nowMinutes, globalWeek)
    }
    return mode.blockedBy(globalEnabled, inQuietHours)
}

/** The Conditions tab's quiet hours for each day, Monday first. */
internal fun AlertSettings.quietWeek(weekendDays: Set<DayOfWeek>): List<QuietWindow> =
    quietSchedule.week(QuietWindow(quietStart, quietEnd), weekendDays)

/** Which Settings condition held a buzz back. */
enum class ConditionBlock { DND, IN_USE, QUIET_HOURS }

/**
 * Which condition keeps a buzz from going out right now, or null if none block it.
 *
 * Following the Conditions tab, Do Not Disturb silences what it hides on the phone ([dndHidden]),
 * so calls and people it lets through still buzz. A rule set to stay quiet in Do Not Disturb does
 * so whenever it's on at all ([dndOn]), whatever it lets through. [phoneInUse] is the screen being
 * on and unlocked.
 */
internal fun blockingCondition(
    conditions: RuleConditions,
    settings: AlertSettings,
    dndHidden: Boolean,
    dndOn: Boolean,
    phoneInUse: Boolean,
    nowWeekMinutes: Int,
    weekendDays: Set<DayOfWeek>
): ConditionBlock? {
    val dndActive = if (conditions.dnd == ConditionMode.SKIP) dndOn else dndHidden
    if (conditions.dnd.blockedBy(settings.dndQuiet, dndActive)) return ConditionBlock.DND
    if (conditions.inUse.blockedBy(settings.inUseQuiet, phoneInUse)) return ConditionBlock.IN_USE
    if (quietHoursBlocked(
            conditions.quiet,
            settings.quietHours,
            settings.quietWeek(weekendDays),
            conditions.quietStart,
            conditions.quietEnd,
            nowWeekMinutes
        )
    ) return ConditionBlock.QUIET_HOURS
    return null
}

/** Whether [conditions] keep a buzz from going out right now. */
internal fun conditionsBlock(
    conditions: RuleConditions,
    settings: AlertSettings,
    dndHidden: Boolean,
    dndOn: Boolean,
    phoneInUse: Boolean,
    nowWeekMinutes: Int,
    weekendDays: Set<DayOfWeek>
): Boolean = blockingCondition(conditions, settings, dndHidden, dndOn, phoneInUse, nowWeekMinutes, weekendDays) != null

/**
 * Whose buzzes a cooldown counts together: one chat, or the whole app for notifications that
 * aren't conversations. A conversation is known by its shortcut, else its title, else (a one-to-one
 * chat without a title) its sender; with none of those it counts with the rest of the app.
 */
internal fun cooldownKey(
    packageName: String,
    isConversation: Boolean,
    shortcutId: String?,
    conversationTitle: String?,
    sender: String?
): String {
    if (!isConversation) return packageName
    val chat = shortcutId?.takeIf { it.isNotBlank() }?.let { "shortcut:$it" }
        ?: conversationTitle?.takeIf { it.isNotBlank() }?.let { "title:$it" }
        ?: sender?.takeIf { it.isNotBlank() }?.let { "sender:$it" }
        ?: return packageName
    return "$packageName/$chat"
}

/**
 * When each chat or app last buzzed, so a cooldown can hold back the next one. Kept in memory only:
 * after the process restarts the next notification simply buzzes. Safe to call from any thread.
 */
internal class CooldownTracker(private val maxKeys: Int = 200) {
    private val lastBuzz = LinkedHashMap<String, Long>()

    /**
     * Whether [key] may buzz now under [cooldown], noting the time if so. Only call it for a buzz
     * that's going out, so one held back by a condition or the cooldown itself doesn't restart it.
     */
    @Synchronized
    fun tryBuzz(key: String, cooldown: Cooldown, nowMillis: Long): Boolean {
        val last = lastBuzz[key]
        if (cooldown != Cooldown.OFF && last != null && nowMillis - last < cooldown.millis) return false
        // Re-inserted, so the oldest entries are the first to go.
        lastBuzz.remove(key)
        lastBuzz[key] = nowMillis
        if (lastBuzz.size > maxKeys) lastBuzz.keys.take(lastBuzz.size - maxKeys / 2).forEach(lastBuzz::remove)
        return true
    }
}
