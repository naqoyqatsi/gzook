package org.gzook.child

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class RuleChangesTest {
    private val now = Instant.ofEpochSecond(1_000)
    private val old = Rules("d", 1, emptyList(), mapOf("a" to AppMode.BLOCKED), null)

    @Test
    fun `each part is compared`() {
        val bonus = Override(Mode.UNLOCKED, 2_000)
        val new = old.copy(
            version = 2,
            schedule = listOf(Window(listOf(1), "21:00", "07:00")),
            appModes = mapOf("b" to AppMode.ALLOWED),
            override = bonus,
        )
        assertEquals(
            listOf(RuleChange.NewOverride(bonus), RuleChange.NewSchedule, RuleChange.NewAppMode("a", null), RuleChange.NewAppMode("b", AppMode.ALLOWED)),
            ruleChanges(old, new, now),
        )
    }

    @Test
    fun `clearing an override is a change only while it runs`() {
        assertEquals(listOf(RuleChange.OverrideCleared), ruleChanges(old.copy(override = Override(Mode.LOCKED, 2_000)), old, now))
        assertEquals(emptyList<RuleChange>(), ruleChanges(old.copy(override = Override(Mode.LOCKED, 999)), old, now))
    }
}
