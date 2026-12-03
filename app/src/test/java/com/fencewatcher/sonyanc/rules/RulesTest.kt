package com.fencewatcher.sonyanc.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class RulesTest {

    private fun time(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute)
        }.timeInMillis

    @Test
    fun `overnight window belongs to the start day`() {
        val condition = Condition(
            type = ConditionType.TIME_WINDOW,
            days = setOf(1), // Monday
            startMinute = 22 * 60,
            endMinute = 6 * 60,
        )
        fun met(at: Long) = RuleEngine.conditionsMet(listOf(condition), RuleContext(now = at))

        // 2026-12-07 is a Monday.
        assertTrue(met(time(2026, 12, 7, 23, 0)))
        assertTrue(met(time(2026, 12, 8, 5, 0)))   // Tuesday morning after Monday
        assertFalse(met(time(2026, 12, 8, 7, 0)))
        assertFalse(met(time(2026, 12, 7, 12, 0)))
        assertFalse(met(time(2026, 12, 6, 23, 0))) // Sunday night
    }

    @Test
    fun `unknown wear does not satisfy a wear condition`() {
        val rule = Rule(
            "test",
            Trigger.HEADPHONES_ON,
            listOf(Action(ActionType.SET_MODE, RuleMode.NC)),
            listOf(Condition(type = ConditionType.WORN, worn = true)),
        )
        assertNull(RuleEngine.firstMatch(listOf(rule), Trigger.HEADPHONES_ON, RuleContext(worn = null)))
        assertEquals(
            rule,
            RuleEngine.firstMatch(listOf(rule), Trigger.HEADPHONES_ON, RuleContext(worn = true)),
        )
    }

    @Test
    fun `first enabled match wins`() {
        val ambient = Rule("a", Trigger.PLAYBACK_START, listOf(Action(ActionType.SET_MODE, RuleMode.AMBIENT)))
        val nc = Rule("n", Trigger.PLAYBACK_START, listOf(Action(ActionType.SET_MODE, RuleMode.NC)))
        val disabled = nc.copy(id = "d", enabled = false)
        assertEquals(
            ambient,
            RuleEngine.firstMatch(listOf(ambient, nc), Trigger.PLAYBACK_START, RuleContext()),
        )
        assertEquals(
            nc,
            RuleEngine.firstMatch(listOf(disabled, nc), Trigger.PLAYBACK_START, RuleContext()),
        )
    }
}
