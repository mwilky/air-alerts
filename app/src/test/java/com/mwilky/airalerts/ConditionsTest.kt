package com.mwilky.airalerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class ConditionModeTest {

    @Test
    fun inheritBlocksOnlyWhenGlobalAndActive() {
        assertTrue(ConditionMode.INHERIT.blockedBy(globalEnabled = true, active = true))
        assertFalse(ConditionMode.INHERIT.blockedBy(globalEnabled = true, active = false))
        assertFalse(ConditionMode.INHERIT.blockedBy(globalEnabled = false, active = true))
    }

    @Test
    fun alwaysNeverBlocks() {
        assertFalse(ConditionMode.ALWAYS.blockedBy(globalEnabled = true, active = true))
        assertFalse(ConditionMode.ALWAYS.blockedBy(globalEnabled = false, active = false))
    }

    @Test
    fun skipBlocksWheneverActive() {
        assertTrue(ConditionMode.SKIP.blockedBy(globalEnabled = false, active = true))
        assertFalse(ConditionMode.SKIP.blockedBy(globalEnabled = true, active = false))
    }
}

class WeeklyQuietHoursTest {

    private fun at(day: DayOfWeek, hour: Int, minute: Int = 0) = day.ordinal * 24 * 60 + hour * 60 + minute

    private val main = QuietWindow(22 * 60, 7 * 60)
    private val weekend = QuietWindow(23 * 60 + 30, 9 * 60)
    private val satSun = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

    @Test
    fun everyDayMatchesTheSingleWindow() {
        val week = QuietHoursSchedule().week(main, satSun)
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.MONDAY, 23), week))
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.TUESDAY, 6, 59), week))
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.TUESDAY, 7), week))
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.WEDNESDAY, 21, 59), week))
    }

    @Test
    fun anOvernightWindowBelongsToTheDayItStarts() {
        val week = QuietHoursSchedule(QuietHoursRepeat.WEEKDAYS_WEEKENDS, weekend).week(main, satSun)
        // Friday is a weekday: quiet from 22:00, until 07:00 on Saturday.
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.FRIDAY, 22), week))
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.SATURDAY, 6, 30), week))
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.SATURDAY, 8), week))
        // Saturday night starts later and runs to 09:00 on Sunday.
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.SATURDAY, 23), week))
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.SUNDAY, 8, 59), week))
        // Sunday's runs into Monday morning, across the end of the week.
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.MONDAY, 8), week))
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.MONDAY, 9), week))
    }

    @Test
    fun aDaySwitchedOffIsNeverQuietButYesterdaysStillEnds() {
        val schedule = QuietHoursSchedule(
            QuietHoursRepeat.EACH_DAY,
            days = mapOf(DayOfWeek.WEDNESDAY to QuietWindow(22 * 60, 7 * 60, enabled = false))
        )
        val week = schedule.week(main, satSun)
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.WEDNESDAY, 6), week))
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.WEDNESDAY, 23), week))
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.THURSDAY, 6), week))
    }

    @Test
    fun daytimeWindowsStayWithinTheirDay() {
        val week = QuietHoursSchedule(QuietHoursRepeat.EACH_DAY, days = mapOf(DayOfWeek.MONDAY to QuietWindow(9 * 60, 17 * 60)))
            .week(QuietWindow(0, 0), satSun)
        assertTrue(isInWeeklyQuietHours(at(DayOfWeek.MONDAY, 12), week))
        assertFalse(isInWeeklyQuietHours(at(DayOfWeek.TUESDAY, 12), week))
    }

    @Test
    fun eachDayStartsFromWhatWeekdaysAndWeekendsGave() {
        val schedule = QuietHoursSchedule(QuietHoursRepeat.EACH_DAY, weekend)
        assertEquals(main, schedule.windowFor(DayOfWeek.FRIDAY, main, satSun))
        assertEquals(weekend, schedule.windowFor(DayOfWeek.SUNDAY, main, satSun))
        // A locale whose weekend is Friday and Saturday.
        assertEquals(weekend, schedule.windowFor(DayOfWeek.FRIDAY, main, setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)))
    }

    @Test
    fun otherModesKeepTheirTimesWhileUnused() {
        val custom = mapOf(DayOfWeek.MONDAY to QuietWindow(21 * 60, 6 * 60))
        val schedule = QuietHoursSchedule(QuietHoursRepeat.EVERY_DAY, weekend, custom)
        assertEquals(List(7) { main }, schedule.week(main, satSun))
        assertEquals(custom.getValue(DayOfWeek.MONDAY), schedule.copy(repeat = QuietHoursRepeat.EACH_DAY).week(main, satSun)[0])
    }

    @Test
    fun scheduleRoundTripsThroughJson() {
        val schedule = QuietHoursSchedule(
            QuietHoursRepeat.EACH_DAY,
            weekend,
            mapOf(DayOfWeek.MONDAY to QuietWindow(21 * 60, 6 * 60), DayOfWeek.SUNDAY to QuietWindow(0, 0, enabled = false))
        )
        assertEquals(schedule, QuietHoursSchedule.fromJson(schedule.toJson().toString()))
        assertEquals(QuietHoursSchedule(), QuietHoursSchedule.fromJson(null))
        assertEquals(QuietHoursSchedule(), QuietHoursSchedule.fromJson("not json"))
    }

    @Test
    fun aRuleWithItsOwnWindowIgnoresTheWeek() {
        val week = List(7) { QuietWindow(0, 0, enabled = false) }
        assertTrue(quietHoursBlocked(ConditionMode.SKIP, false, week, 22 * 60, 7 * 60, at(DayOfWeek.SATURDAY, 23)))
        assertFalse(quietHoursBlocked(ConditionMode.INHERIT, true, week, null, null, at(DayOfWeek.SATURDAY, 23)))
        assertTrue(quietHoursBlocked(ConditionMode.SKIP, false, List(7) { main }, null, null, at(DayOfWeek.SATURDAY, 23)))
    }
}

class ConditionsBlockTest {
    private val satSun = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    private val night = DayOfWeek.MONDAY.ordinal * 24 * 60 + 23 * 60
    private val noon = DayOfWeek.MONDAY.ordinal * 24 * 60 + 12 * 60
    private val settings = AlertSettings(quietHours = true)

    private fun blocks(
        c: RuleConditions,
        s: AlertSettings = settings,
        hidden: Boolean = false,
        on: Boolean = false,
        inUse: Boolean = false,
        now: Int = noon
    ) = conditionsBlock(c, s, hidden, on, inUse, now, satSun)

    @Test
    fun followingTheTabDndSilencesOnlyWhatItHides() {
        assertTrue(blocks(RuleConditions(), hidden = true, on = true))
        // A starred caller Do Not Disturb lets through still buzzes.
        assertFalse(blocks(RuleConditions(), hidden = false, on = true))
        assertFalse(blocks(RuleConditions(), s = settings.copy(dndQuiet = false), hidden = true, on = true))
    }

    @Test
    fun aRuleCanBuzzThroughOrStayQuietInDnd() {
        assertFalse(blocks(RuleConditions(dnd = ConditionMode.ALWAYS), hidden = true, on = true))
        // Staying quiet applies whenever Do Not Disturb is on, even for what it lets through.
        assertTrue(blocks(RuleConditions(dnd = ConditionMode.SKIP), s = settings.copy(dndQuiet = false), hidden = false, on = true))
        assertFalse(blocks(RuleConditions(dnd = ConditionMode.SKIP), hidden = false, on = false))
    }

    @Test
    fun inUseIsOffByDefaultAndFollowsTheTab() {
        // Off unless switched on, so nothing changes for anyone who had the app before.
        assertFalse(blocks(RuleConditions(), inUse = true))
        val on = settings.copy(inUseQuiet = true)
        assertTrue(blocks(RuleConditions(), s = on, inUse = true))
        assertFalse(blocks(RuleConditions(), s = on, inUse = false))
    }

    @Test
    fun aRuleCanBuzzThroughOrStayQuietWhileInUse() {
        assertFalse(blocks(RuleConditions(inUse = ConditionMode.ALWAYS), s = settings.copy(inUseQuiet = true), inUse = true))
        assertTrue(blocks(RuleConditions(inUse = ConditionMode.SKIP), inUse = true))
        assertFalse(blocks(RuleConditions(inUse = ConditionMode.SKIP), inUse = false))
    }

    @Test
    fun quietHoursFollowTheTabUnlessTheRuleSaysOtherwise() {
        assertTrue(blocks(RuleConditions(), now = night))
        assertFalse(blocks(RuleConditions(), now = noon))
        assertFalse(blocks(RuleConditions(quiet = ConditionMode.ALWAYS), now = night))
        assertTrue(blocks(RuleConditions(quiet = ConditionMode.SKIP, quietStart = 9 * 60, quietEnd = 17 * 60), s = settings.copy(quietHours = false), now = noon))
    }

    @Test
    fun conditionsSurviveJsonAndOnlyOverridesAreStored() {
        val c = RuleConditions(ConditionMode.SKIP, ConditionMode.SKIP, 21 * 60, 6 * 60)
        assertEquals(c, RuleConditions.fromJson(c.toJson().toString()))
        assertEquals(RuleConditions(), RuleConditions.fromJson("not json"))
        val inUse = RuleConditions(inUse = ConditionMode.SKIP)
        assertEquals(inUse, RuleConditions.fromJson(inUse.toJson().toString()))
        assertFalse(inUse.isDefault)
        // Saved before the in use setting existed: it follows the Settings tab.
        assertEquals(c, RuleConditions.fromJson("""{"dnd":"SKIP","quiet":"SKIP","quietStart":1260,"quietEnd":360}"""))
        val rules = listOf(ContactRule("a", "Mum", conditions = c), ContactRule("b", "Work"))
        assertEquals(rules, RuleJson.decodeContacts(RuleJson.encodeContacts(rules)))
        assertFalse(RuleJson.encodeContacts(listOf(ContactRule("b", "Work"))).contains("when"))
    }

    @Test
    fun theMatchingRowSuppliesTheConditions() {
        val fav = RuleConditions(dnd = ConditionMode.ALWAYS)
        val s = settings.copy(callFavourites = true, callFavouritesWhen = fav)
        assertEquals(fav, RuleMatch.callMatch(s, "Alex", { true }) { true }.conditions)
        assertEquals(RuleConditions(), RuleMatch.callMatch(s, "Sam", { false }) { true }.conditions)
    }
}
