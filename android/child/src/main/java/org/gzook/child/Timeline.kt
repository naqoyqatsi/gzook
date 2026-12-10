package org.gzook.child

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Computes when the phone is locked, from its rules and its time zone. */
class Timeline(private val rules: Rules, private val zone: ZoneId) {

    fun mode(at: Instant): Mode = activeOverride(at)?.mode ?: scheduleMode(at)

    /** When the current mode ends, or null if it never does. */
    fun nextChange(at: Instant): Instant? {
        val mode = mode(at)
        val override = activeOverride(at)
        val from = if (override == null) at else Instant.ofEpochSecond(override.until)
        if (scheduleMode(from) != mode) return from
        return stretches(from, WEEK_DAYS)
            .flatMap { listOf(it.start, it.end) }
            .filter { it > from }
            .sorted()
            .firstOrNull { scheduleMode(it) != mode }
    }

    fun activeOverride(at: Instant): Override? = rules.override?.takeIf { at < Instant.ofEpochSecond(it.until) }

    private fun scheduleMode(at: Instant): Mode =
        if (stretches(at, 0).any { at >= it.start && at < it.end }) Mode.LOCKED else Mode.UNLOCKED

    private class Stretch(val start: Instant, val end: Instant)

    /** The locked stretches that start between the day before [from] and [days] days after it. */
    private fun stretches(from: Instant, days: Long): List<Stretch> {
        val today = from.atZone(zone).toLocalDate()
        return (-1..days).flatMap { offset ->
            val day = today.plusDays(offset)
            rules.schedule.filter { day.dayOfWeek.value in it.weekdays }.map { stretch(it, day) }
        }
    }

    /** A window whose end isn't later than its start ends on the next day. */
    private fun stretch(window: Window, day: LocalDate): Stretch {
        val from = LocalTime.parse(window.from)
        val to = LocalTime.parse(window.to)
        val lastDay = if (to > from) day else day.plusDays(1)
        return Stretch(day.atTime(from).atZone(zone).toInstant(), lastDay.atTime(to).atZone(zone).toInstant())
    }

    private companion object {
        /** A week, and one more day for a window that passes midnight. */
        const val WEEK_DAYS = 8L
    }
}
