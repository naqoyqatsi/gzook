package org.gzook.child.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.util.Locale

class IndexTest {
    @Test
    fun letters() {
        assertEquals("C", letterOf("chrome"))
        assertEquals("Я", letterOf("яндекс"))
        assertEquals("#", letterOf("2048"))
        assertEquals("#", letterOf(""))
        assertEquals("A", letterOf("  Assistant"))
    }

    @Test
    fun indexPositions() {
        val apps = listOf("2048", "Assistant", "Calculator", "Calendar", "Camera", "Zoom")
        assertEquals(
            listOf(IndexEntry("#", 0), IndexEntry("A", 1), IndexEntry("C", 2), IndexEntry("Z", 5)),
            indexLetters(apps) { it },
        )
    }

    @Test
    fun filterPutsPrefixMatchesFirst() {
        val apps = listOf("Calendar", "Google Calendar", "Camera", "Chrome")
        assertEquals(listOf("Calendar", "Google Calendar"), filterApps(apps, "calen") { it })
        assertEquals(listOf("Chrome"), filterApps(apps, " chr ") { it })
        assertEquals(apps, filterApps(apps, "") { it })
        assertEquals(emptyList<String>(), filterApps(apps, "xyz") { it })
    }

    @Test
    fun moveItemAtEdges() {
        val list = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), moveItem(list, "b", up = true))
        assertEquals(listOf("a", "c", "b"), moveItem(list, "b", up = false))
        assertEquals(list, moveItem(list, "a", up = true))
        assertEquals(list, moveItem(list, "c", up = false))
        assertEquals(list, moveItem(list, "x", up = true))
    }

    @Test
    fun favoritesAreCappedAndUnique() {
        val full = (1..8).map { "app$it" }
        assertEquals(full, addFavorite(full, "app9"))
        assertEquals(listOf("a"), addFavorite(listOf("a"), "a"))
        assertEquals(listOf("a", "b"), addFavorite(listOf("a"), "b"))
        assertEquals(true, isFavoritesFull(full, "app9"))
        assertEquals(false, isFavoritesFull(full, "app3"))
    }

    @Test
    fun clockFormats() {
        val now = LocalDateTime.of(2026, 10, 1, 14, 5, 9)
        val h24 = ClockText("14", "05", null, "Thursday", "1 October")
        val h12 = ClockText("2", "05", "pm", "Thursday", "1 October")
        assertEquals(h24, formatClock(now, TimeFormat.SYSTEM, true, Locale.UK))
        assertEquals(h12, formatClock(now, TimeFormat.SYSTEM, false, Locale.UK))
        assertEquals(h24, formatClock(now, TimeFormat.H24, false, Locale.UK))
        assertEquals(h12, formatClock(now, TimeFormat.H12, true, Locale.UK))
    }

    @Test
    fun namesReplaceLabelsAndSortAgain() {
        val apps = listOf("a" to "Calendar", "b" to "Camera", "c" to "Zoom")
        val renamed = withNames(apps, mapOf("c" to "Alpha"), { it.first }, { it.second }) { app, name -> app.first to name }
        assertEquals(listOf("c" to "Alpha", "a" to "Calendar", "b" to "Camera"), renamed)
        assertEquals(apps, withNames(apps, emptyMap(), { it.first }, { it.second }) { app, name -> app.first to name })
    }

    @Test
    fun toggleAddsAtTheEndAndRemoves() {
        assertEquals(listOf("a", "b", "c"), toggle(listOf("a", "b"), "c"))
        assertEquals(listOf("a", "c"), toggle(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("x"), toggle(emptyList(), "x"))
    }
}
