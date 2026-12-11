package org.gzook.launcher

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Most apps the home screen holds. */
const val MAX_FAVORITES = 8

/** Letter shown in the app list index for [label]: its first letter, or `#` if it doesn't start with one. */
fun letterOf(label: String): String {
    val first = label.trimStart().firstOrNull() ?: return "#"
    return if (first.isLetter()) first.uppercase() else "#"
}

data class IndexEntry(val letter: String, val position: Int)

/** Each distinct letter in [items] (already sorted) with the position of its first item. */
fun <T> indexLetters(items: List<T>, label: (T) -> String): List<IndexEntry> {
    val entries = mutableListOf<IndexEntry>()
    val seen = mutableSetOf<String>()
    items.forEachIndexed { position, item ->
        val letter = letterOf(label(item))
        if (seen.add(letter)) entries += IndexEntry(letter, position)
    }
    return entries
}

/** Items whose label contains [query], ignoring case; labels that start with it come first. */
fun <T> filterApps(items: List<T>, query: String, label: (T) -> String): List<T> {
    val q = query.trim()
    if (q.isEmpty()) return items
    val matches = items.filter { label(it).contains(q, ignoreCase = true) }
    return matches.sortedBy { !label(it).startsWith(q, ignoreCase = true) }
}

/** Moves [item] one place up or down; unchanged at the edges or if [item] isn't in [list]. */
fun <T> moveItem(list: List<T>, item: T, up: Boolean): List<T> {
    val from = list.indexOf(item)
    val to = if (up) from - 1 else from + 1
    if (from < 0 || to !in list.indices) return list
    return list.toMutableList().apply { add(to, removeAt(from)) }
}

/** Appends [id] unless it is already there or the list is full. */
fun addFavorite(list: List<String>, id: String, max: Int = MAX_FAVORITES): List<String> =
    if (id in list || list.size >= max) list else list + id

/** Whether [id] can't be added because [list] already holds [max] other apps. */
fun isFavoritesFull(list: List<String>, id: String, max: Int = MAX_FAVORITES): Boolean =
    id !in list && list.size >= max

/** The [limit] apps opened most often, most first. Apps never opened aren't included. */
fun <T> mostUsed(items: List<T>, launches: Map<String, Int>, limit: Int, id: (T) -> String): List<T> =
    items.filter { (launches[id(it)] ?: 0) > 0 }
        .sortedByDescending { launches[id(it)] }
        .take(limit)

/** Choices for how many most used apps the app list shows; 0 turns the section off. */
val MOST_USED_CHOICES = listOf(0, 5, 10, 15, 20)

enum class TimeFormat { SYSTEM, H24, H12 }

/** [marker] is the am/pm marker in 12-hour time, shown smaller after the minutes. */
data class ClockText(val hours: String, val minutes: String, val marker: String?, val weekday: String, val date: String)

/** Formats the home screen clock; [systemIs24Hour] is the phone's own 24-hour setting. */
fun formatClock(now: LocalDateTime, format: TimeFormat, systemIs24Hour: Boolean, locale: Locale): ClockText {
    val is24 = when (format) {
        TimeFormat.SYSTEM -> systemIs24Hour
        TimeFormat.H24 -> true
        TimeFormat.H12 -> false
    }
    fun format(pattern: String) = now.format(DateTimeFormatter.ofPattern(pattern, locale))
    return ClockText(
        hours = format(if (is24) "HH" else "h"),
        minutes = format("mm"),
        marker = if (is24) null else format("a").lowercase(locale),
        weekday = format("EEEE"),
        date = format("d MMMM"),
    )
}
