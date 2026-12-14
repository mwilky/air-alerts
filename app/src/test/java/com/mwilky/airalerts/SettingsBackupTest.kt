package com.mwilky.airalerts

import com.mwilky.airalerts.band.BuzzPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek

class SettingsBackupTest {

    @Test
    fun roundTripsAllSettingsAndRules() {
        val original = AlertSettings(
            calls = true,
            notifications = true,
            callFavourites = false,
            callContacts = false,
            callUnknown = true,
            callerRules = listOf(
                ContactRule(
                    id = "c1",
                    name = "Mum",
                    buzz = true,
                    conditions = RuleConditions(
                        dnd = ConditionMode.ALWAYS,
                        inUse = ConditionMode.ALWAYS,
                        quiet = ConditionMode.ALWAYS,
                        pattern = BuzzPattern.LONG
                    )
                ),
                ContactRule(id = "c2", name = "Work", buzz = false)
            ),
            notifFavourites = false,
            notifOthers = true,
            senderRules = listOf(
                ContactRule(
                    id = "s1",
                    name = "Alex",
                    buzz = true,
                    conditions = RuleConditions(cooldown = Cooldown.OFF, pattern = BuzzPattern.DOUBLE)
                )
            ),
            appRules = listOf(
                AppRule(
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    buzz = true,
                    conditions = RuleConditions(
                        quiet = ConditionMode.SKIP,
                        quietStart = 21 * 60 + 30,
                        quietEnd = 7 * 60 + 15,
                        cooldown = Cooldown.FIVE_MINUTES
                    )
                ),
                AppRule(packageName = "com.insta", appName = "Instagram", buzz = false)
            ),
            textRules = listOf(
                TextRule(
                    id = "t1",
                    match = TextMatch(
                        field = TextMatchField.TITLE,
                        type = TextMatchType.CONTAINS,
                        text = "Promotion, Sale",
                        packageName = "com.google.android.gm",
                        appName = "Gmail"
                    ),
                    buzz = false
                ),
                TextRule(
                    id = "t2",
                    match = TextMatch(
                        field = TextMatchField.ANY,
                        type = TextMatchType.EQUALS,
                        text = "Urgent"
                    ),
                    buzz = true,
                    conditions = RuleConditions(dnd = ConditionMode.ALWAYS, pattern = BuzzPattern.LONG)
                )
            ),
            callBuzzPattern = BuzzPattern.LONG,
            notifBuzzPattern = BuzzPattern.DOUBLE,
            ringSpeed = RingSpeed.SLOW,
            cooldown = Cooldown.FIFTEEN_MINUTES,
            dndQuiet = false,
            inUseQuiet = true,
            quietHours = true,
            quietStart = 23 * 60 + 15,
            quietEnd = 6 * 60 + 45,
            quietSchedule = QuietHoursSchedule(
                repeat = QuietHoursRepeat.EACH_DAY,
                weekend = QuietWindow(23 * 60 + 45, 9 * 60),
                days = mapOf(
                    DayOfWeek.MONDAY to QuietWindow(22 * 60, 7 * 60, enabled = true),
                    DayOfWeek.FRIDAY to QuietWindow(22 * 60, 7 * 60, enabled = false)
                )
            ),
            callFavouritesWhen = RuleConditions(dnd = ConditionMode.ALWAYS, pattern = BuzzPattern.LONG),
            callContactsWhen = RuleConditions(inUse = ConditionMode.SKIP),
            callUnknownWhen = RuleConditions(quiet = ConditionMode.SKIP, quietStart = 20 * 60, quietEnd = 8 * 60),
            notifFavouritesWhen = RuleConditions(cooldown = Cooldown.ONE_MINUTE),
            notifOthersWhen = RuleConditions(dnd = ConditionMode.SKIP, pattern = BuzzPattern.SINGLE)
        )

        val json = SettingsBackup.encode(original)
        val decoded = SettingsBackup.decode(json)

        assertEquals(original, decoded)
    }

    @Test
    fun excludesTransientPausedUntil() {
        val settings = AlertSettings(calls = true, pausedUntil = 1_900_000_000_000L)
        val decoded = SettingsBackup.decode(SettingsBackup.encode(settings))

        assertNotNull(decoded)
        assertEquals(0L, decoded!!.pausedUntil)
        assertEquals(settings.copy(pausedUntil = 0L), decoded)
    }

    @Test
    fun rejectsMalformedOrUnsupportedBackups() {
        assertNull(SettingsBackup.decode(""))
        assertNull(SettingsBackup.decode("not json"))
        assertNull(SettingsBackup.decode("{}"))
        assertNull(SettingsBackup.decode("""{"format":"other","version":1,"settings":{}}"""))
        assertNull(SettingsBackup.decode("""{"format":"air-alerts-backup","version":2,"settings":{}}"""))
        assertNull(SettingsBackup.decode("""{"format":"air-alerts-backup","version":0,"settings":{}}"""))
        assertNull(SettingsBackup.decode("""{"format":"air-alerts-backup","version":1}"""))
    }

    @Test
    fun fallsBackToDefaultsForMissingOrUnknownFieldsAndNormalisesMinutes() {
        val minimal = """
            {
              "format": "air-alerts-backup",
              "version": 1,
              "settings": {
                "callBuzzPattern": "UNKNOWN_PATTERN",
                "notifBuzzPattern": "INVALID",
                "ringSpeed": "HYPER",
                "cooldown": "FOREVER",
                "quietStart": 1500,
                "quietEnd": -30
              }
            }
        """.trimIndent()

        val decoded = SettingsBackup.decode(minimal)
        val defaults = AlertSettings()

        assertNotNull(decoded)
        assertEquals(defaults.callBuzzPattern, decoded!!.callBuzzPattern)
        assertEquals(defaults.notifBuzzPattern, decoded.notifBuzzPattern)
        assertEquals(defaults.ringSpeed, decoded.ringSpeed)
        assertEquals(defaults.cooldown, decoded.cooldown)
        assertEquals(60, decoded.quietStart)
        assertEquals(23 * 60 + 30, decoded.quietEnd)
    }
}
