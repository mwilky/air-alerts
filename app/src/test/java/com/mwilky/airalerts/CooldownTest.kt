package com.mwilky.airalerts

import com.mwilky.airalerts.band.BuzzPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CooldownKeyTest {

    @Test
    fun aConversationIsKnownByItsShortcutFirst() {
        val key = cooldownKey("chat.app", true, "thread-42", "Family", "Mum")
        assertEquals(key, cooldownKey("chat.app", true, "thread-42", "Renamed", "Dad"))
        assertNotEquals(key, cooldownKey("chat.app", true, "thread-43", "Family", "Mum"))
        assertNotEquals(key, cooldownKey("chat.app", false, "thread-42", "Family", "Mum"))
    }

    @Test
    fun withoutAShortcutTheConversationTitleThenTheSenderDecide() {
        assertEquals(cooldownKey("chat.app", true, null, "Family", "Mum"), cooldownKey("chat.app", true, "", "Family", "Dad"))
        assertNotEquals(cooldownKey("chat.app", true, null, "Family", "Mum"), cooldownKey("chat.app", true, null, "Work", "Mum"))
        assertNotEquals(cooldownKey("chat.app", true, null, null, "Mum"), cooldownKey("chat.app", true, null, null, "Dad"))
        // Different apps never share a chat, even with the same names.
        assertNotEquals(cooldownKey("chat.app", true, null, "Family", null), cooldownKey("other.app", true, null, "Family", null))
    }

    @Test
    fun otherNotificationsCountWithTheirApp() {
        assertEquals("mail.app", cooldownKey("mail.app", false, "inbox", "Inbox", "Boss"))
        // A conversation with nothing to tell it apart falls back to its app.
        assertEquals("chat.app", cooldownKey("chat.app", true, null, " ", null))
    }
}

class CooldownTrackerTest {
    private val now = 1_763_900_000_000L

    @Test
    fun offAlwaysBuzzes() {
        val tracker = CooldownTracker()
        assertTrue(tracker.tryBuzz("a", Cooldown.OFF, now))
        assertTrue(tracker.tryBuzz("a", Cooldown.OFF, now))
    }

    @Test
    fun holdsBackUntilTheCooldownHasPassed() {
        val tracker = CooldownTracker()
        assertTrue(tracker.tryBuzz("a", Cooldown.ONE_MINUTE, now))
        assertFalse(tracker.tryBuzz("a", Cooldown.ONE_MINUTE, now + 59_999))
        // Held back buzzes don't restart it.
        assertTrue(tracker.tryBuzz("a", Cooldown.ONE_MINUTE, now + 60_000))
        assertFalse(tracker.tryBuzz("a", Cooldown.FIVE_MINUTES, now + 60_000 + 299_999))
        assertTrue(tracker.tryBuzz("a", Cooldown.FIVE_MINUTES, now + 60_000 + 300_000))
    }

    @Test
    fun eachChatHasItsOwnCooldown() {
        val tracker = CooldownTracker()
        assertTrue(tracker.tryBuzz("a", Cooldown.FIFTEEN_MINUTES, now))
        assertTrue(tracker.tryBuzz("b", Cooldown.FIFTEEN_MINUTES, now + 1))
        assertFalse(tracker.tryBuzz("a", Cooldown.FIFTEEN_MINUTES, now + 2))
        assertFalse(tracker.tryBuzz("b", Cooldown.FIFTEEN_MINUTES, now + 3))
    }

    @Test
    fun forgetsTheOldestChatsPastItsLimit() {
        val tracker = CooldownTracker(maxKeys = 4)
        (0..4).forEach { assertTrue(tracker.tryBuzz("k$it", Cooldown.FIFTEEN_MINUTES, now)) }
        assertTrue(tracker.tryBuzz("k0", Cooldown.FIFTEEN_MINUTES, now + 1))
        assertFalse(tracker.tryBuzz("k4", Cooldown.FIFTEEN_MINUTES, now + 1))
    }

    @Test
    fun aRulesOwnCooldownWinsOverTheSettingsTab() {
        val settings = AlertSettings(cooldown = Cooldown.FIFTEEN_MINUTES)
        fun effective(c: RuleConditions) = c.cooldown ?: settings.cooldown
        assertEquals(Cooldown.FIFTEEN_MINUTES, effective(RuleConditions()))
        assertEquals(Cooldown.OFF, effective(RuleConditions(cooldown = Cooldown.OFF)))

        val tracker = CooldownTracker()
        assertTrue(tracker.tryBuzz("a", effective(RuleConditions()), now))
        assertFalse(tracker.tryBuzz("a", effective(RuleConditions()), now + 60_000))
        assertTrue(tracker.tryBuzz("a", effective(RuleConditions(cooldown = Cooldown.OFF)), now + 60_000))
        assertTrue(tracker.tryBuzz("b", effective(RuleConditions(cooldown = Cooldown.ONE_MINUTE)), now))
        assertTrue(tracker.tryBuzz("b", effective(RuleConditions(cooldown = Cooldown.ONE_MINUTE)), now + 60_000))
    }

    @Test
    fun theSettingsTabStartsWithNoCooldown() {
        assertEquals(Cooldown.OFF, AlertSettings().cooldown)
    }
}

class CooldownJsonTest {

    @Test
    fun aRulesCooldownSurvivesJson() {
        Cooldown.entries.forEach { cooldown ->
            val c = RuleConditions(cooldown = cooldown)
            assertFalse(c.isDefault)
            assertEquals(c, RuleConditions.fromJson(c.toJson().toString()))
        }
        val all = RuleConditions(ConditionMode.SKIP, ConditionMode.SKIP, 21 * 60, 6 * 60, inUse = ConditionMode.ALWAYS, cooldown = Cooldown.FIVE_MINUTES)
        assertEquals(all, RuleConditions.fromJson(all.toJson().toString()))
    }

    @Test
    fun followingTheSettingsTabStoresNoCooldown() {
        assertFalse(RuleConditions().toJson().has("cooldown"))
        assertTrue(RuleConditions().isDefault)
        // Saved before cooldowns existed: it follows the Settings tab.
        val old = RuleConditions.fromJson("""{"dnd":"SKIP","inUse":"INHERIT","quiet":"INHERIT","pattern":"LONG"}""")
        assertEquals(null, old.cooldown)
        assertEquals(RuleConditions(dnd = ConditionMode.SKIP, pattern = BuzzPattern.LONG), old)
        assertEquals(null, RuleConditions.fromJson("""{"cooldown":"NOT_A_COOLDOWN"}""").cooldown)
    }
}
