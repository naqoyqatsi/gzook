package org.gzook.child

import java.time.Instant

/** A difference between two versions of the rules that the child is told about. */
sealed interface RuleChange {
    data object NewSchedule : RuleChange
    data class NewOverride(val override: Override) : RuleChange
    data object OverrideCleared : RuleChange

    /** [mode] is null if the app follows the schedule now. */
    data class NewAppMode(val packageName: String, val mode: AppMode?) : RuleChange
}

/** What changed from [old] to [new], as seen at [now]. An override that has ended counts as none. */
fun ruleChanges(old: Rules, new: Rules, now: Instant): List<RuleChange> = buildList {
    fun Rules.active() = override?.takeIf { now < Instant.ofEpochSecond(it.until) }
    val override = new.active()
    if (override != old.active()) add(if (override == null) RuleChange.OverrideCleared else RuleChange.NewOverride(override))
    if (new.schedule != old.schedule) add(RuleChange.NewSchedule)
    for (name in (old.appModes.keys + new.appModes.keys).sorted()) {
        if (new.appModes[name] != old.appModes[name]) add(RuleChange.NewAppMode(name, new.appModes[name]))
    }
}
