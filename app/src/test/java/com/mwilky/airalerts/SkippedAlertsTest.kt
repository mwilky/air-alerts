package com.mwilky.airalerts

import com.mwilky.airalerts.ui.skippedItemKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class SkippedAlertsTest {
    private val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    private val noFavourites: (String) -> Boolean = { false }

    @Test
    fun ruleMatchReportsExactSourceForCallsAndNotifications() {
        val settings = AlertSettings(
            calls = true,
            notifications = true,
            callFavourites = true,
            callContacts = false,
            callUnknown = false,
            callerRules = listOf(ContactRule("1", "Work", buzz = false)),
            notifFavourites = true,
            notifOthers = false,
            senderRules = listOf(ContactRule("2", "Boss", buzz = false)),
            appRules = listOf(AppRule("com.chat", "Chat", buzz = false)),
            textRules = listOf(TextRule("t1", TextMatch(TextMatchField.TITLE, text = "Promo"), buzz = false))
        )

        assertEquals(MatchSource.CONTACT_RULE, RuleMatch.callMatch(settings, "Work", noFavourites) { true }.source)
        assertEquals(MatchSource.CALL_FAVOURITES, RuleMatch.callMatch(settings, "Mum", { it == "Mum" }) { true }.source)
        assertEquals(MatchSource.CALL_CONTACTS, RuleMatch.callMatch(settings, "Sam", noFavourites) { true }.source)
        assertEquals(MatchSource.CALL_UNKNOWN, RuleMatch.callMatch(settings, "07700900123", noFavourites) { false }.source)

        assertEquals(
            MatchSource.TEXT_RULE,
            RuleMatch.notificationMatch(settings, "com.chat", "Boss", { true }, "Promo sale").source
        )
        assertEquals(
            MatchSource.CONTACT_RULE,
            RuleMatch.notificationMatch(settings, "com.chat", "Boss", { true }, "Hello").source
        )
        assertEquals(
            MatchSource.NOTIF_FAVOURITES,
            RuleMatch.notificationMatch(settings, "com.chat", "Mum", { it == "Mum" }, "Hi").source
        )
        assertEquals(
            MatchSource.APP_RULE,
            RuleMatch.notificationMatch(settings, "com.chat", "Sam", noFavourites, "Hi").source
        )
        assertEquals(
            MatchSource.NOTIF_OTHERS,
            RuleMatch.notificationMatch(settings, "com.other", "Sam", noFavourites, "Hi").source
        )
    }

    @Test
    fun blockingConditionIdentifiesDndInUseAndQuietHours() {
        val settings = AlertSettings(
            dndQuiet = true,
            inUseQuiet = true,
            quietHours = true,
            quietStart = 22 * 60,
            quietEnd = 7 * 60
        )
        val night = 23 * 60
        val day = 12 * 60

        assertEquals(
            ConditionBlock.DND,
            blockingCondition(RuleConditions(), settings, dndHidden = true, dndOn = true, phoneInUse = true, nowWeekMinutes = night, weekendDays = weekend)
        )
        assertEquals(
            ConditionBlock.IN_USE,
            blockingCondition(RuleConditions(), settings, dndHidden = false, dndOn = false, phoneInUse = true, nowWeekMinutes = night, weekendDays = weekend)
        )
        assertEquals(
            ConditionBlock.QUIET_HOURS,
            blockingCondition(RuleConditions(), settings, dndHidden = false, dndOn = false, phoneInUse = false, nowWeekMinutes = night, weekendDays = weekend)
        )
        assertNull(
            blockingCondition(RuleConditions(), settings, dndHidden = false, dndOn = false, phoneInUse = false, nowWeekMinutes = day, weekendDays = weekend)
        )
        assertNull(
            blockingCondition(
                RuleConditions(dnd = ConditionMode.ALWAYS, inUse = ConditionMode.ALWAYS, quiet = ConditionMode.ALWAYS),
                settings,
                dndHidden = true,
                dndOn = true,
                phoneInUse = true,
                nowWeekMinutes = night,
                weekendDays = weekend
            )
        )
    }

    @Test
    fun skippedEntriesRoundTripJsonAndSkipCorruptItems() {
        val entries = listOf(
            SkippedEntry(200L, AlertKind.NOTIFICATION, "WhatsApp", "com.whatsapp", SkipReason.COOLDOWN),
            SkippedEntry(100L, AlertKind.CALL, "Phone", "com.android.dialer", SkipReason.DND)
        )
        assertEquals(entries, AlertStore.decodeSkipped(AlertStore.encodeSkipped(entries)))

        val mixed = """[
            {"at":300,"kind":"NOTIFICATION","app":"Mail","pkg":"com.mail","reason":"IN_USE"},
            {"at":200,"kind":"NOTIFICATION","app":"Bad","pkg":"com.bad","reason":"UNKNOWN_FUTURE_REASON"},
            {"broken":true}
        ]"""
        assertEquals(
            listOf(SkippedEntry(300L, AlertKind.NOTIFICATION, "Mail", "com.mail", SkipReason.IN_USE)),
            AlertStore.decodeSkipped(mixed)
        )
    }

    @Test
    fun prependSkippedCapsSizeAndKeepsNewestFirst() {
        val first = SkippedEntry(10L, AlertKind.NOTIFICATION, "A", "pkg.a", SkipReason.DND)
        val second = SkippedEntry(20L, AlertKind.NOTIFICATION, "B", "pkg.b", SkipReason.IN_USE)
        val third = SkippedEntry(30L, AlertKind.CALL, "Phone", "pkg.phone", SkipReason.PAUSED)

        val list1 = AlertStore.prependSkipped(emptyList(), first, max = 2)
        val list2 = AlertStore.prependSkipped(list1, second, max = 2)
        val list3 = AlertStore.prependSkipped(list2, third, max = 2)

        assertEquals(listOf(third, second), list3)
    }

    @Test
    fun skippedDeduperSuppressesRapidDuplicatesAndOnlyAlertOnceUntilRemoved() {
        val deduper = SkippedDeduper(repeatGapMs = 5_000L)

        // First skip recorded.
        assertTrue(deduper.shouldRecord("k1", SkipReason.IN_USE, onlyAlertOnce = false, nowMillis = 1_000L))
        // Rapid duplicate within gap suppressed.
        assertFalse(deduper.shouldRecord("k1", SkipReason.IN_USE, onlyAlertOnce = false, nowMillis = 3_000L))
        // Different reason for same key recorded.
        assertTrue(deduper.shouldRecord("k1", SkipReason.DND, onlyAlertOnce = false, nowMillis = 3_500L))
        // Same reason after gap recorded when not onlyAlertOnce.
        assertTrue(deduper.shouldRecord("k1", SkipReason.DND, onlyAlertOnce = false, nowMillis = 10_000L))

        // onlyAlertOnce suppresses even after gap until removed.
        assertTrue(deduper.shouldRecord("k2", SkipReason.QUIET_HOURS, onlyAlertOnce = true, nowMillis = 1_000L))
        assertFalse(deduper.shouldRecord("k2", SkipReason.QUIET_HOURS, onlyAlertOnce = true, nowMillis = 60_000L))
        deduper.remove("k2")
        assertTrue(deduper.shouldRecord("k2", SkipReason.QUIET_HOURS, onlyAlertOnce = true, nowMillis = 61_000L))
    }

    @Test
    fun skippedItemKeysStayStableOnPrepend() {
        val oldest = SkippedEntry(100L, AlertKind.NOTIFICATION, "Chat", "com.chat", SkipReason.COOLDOWN)
        val sameMs = SkippedEntry(100L, AlertKind.NOTIFICATION, "Chat", "com.chat", SkipReason.COOLDOWN)
        val initialKeys = skippedItemKeys(listOf(sameMs, oldest))
        assertEquals(2, initialKeys.toSet().size)

        val newest = SkippedEntry(200L, AlertKind.CALL, "Phone", "com.dialer", SkipReason.DND)
        val updatedKeys = skippedItemKeys(listOf(newest, sameMs, oldest))
        assertEquals(3, updatedKeys.toSet().size)
        assertEquals(initialKeys, updatedKeys.drop(1))
    }
}
