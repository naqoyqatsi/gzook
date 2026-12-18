package org.gzook.child

import org.gzook.child.TaskBook.Companion.done
import org.gzook.child.TaskBook.Companion.left
import org.gzook.child.TaskBook.Companion.nextStart
import org.gzook.child.TaskBook.Companion.on
import org.gzook.child.TaskBook.Companion.startingAt
import org.gzook.child.TaskBook.Companion.withMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TaskBookTest {
    // A Monday.
    private val monday = LocalDate.of(2026, 12, 14)
    private fun task(id: String, weekdays: List<Int>? = null, day: String? = null, start: String? = null) =
        Task(id, "c", id, weekdays, day, start, null, "p", 0)

    private val homework = task("homework", weekdays = listOf(1, 3), start = "16:00")
    private val room = task("room", day = "2026-12-14")
    private val walk = task("walk", weekdays = listOf(2), start = "08:00")
    private val list = TaskList(listOf(room, homework, walk), listOf(TaskDay("room", "2026-12-14", 1)))

    @Test
    fun `a task is on its day or its weekdays`() {
        assertTrue(room.on(monday))
        assertFalse(room.on(monday.plusDays(7)))
        assertTrue(homework.on(monday))
        assertFalse(homework.on(monday.plusDays(1)))
        assertEquals(listOf(homework, room), list.on(monday))
        assertEquals(1, list.left(monday))
    }

    @Test
    fun `marks count before the server has them`() {
        val marked = withMarks(list, listOf(TaskDoneParams("homework", "2026-12-14", true), TaskDoneParams("room", "2026-12-14", false)))
        assertTrue(marked.done(homework, monday))
        assertFalse(marked.done(room, monday))
        assertEquals(list, withMarks(list, emptyList()))
    }

    @Test
    fun `the next reminder is the next start of a task that isn't done`() {
        assertEquals(monday.atTime(16, 0), nextStart(list, monday.atTime(9, 0)))
        assertEquals(monday.plusDays(1).atTime(8, 0), nextStart(list, monday.atTime(16, 0)))
        val done = list.copy(days = list.days + TaskDay("homework", "2026-12-14", 1))
        assertEquals(monday.plusDays(1).atTime(8, 0), nextStart(done, monday.atTime(9, 0)))
        assertNull(nextStart(TaskList(listOf(room), emptyList()), monday.atTime(9, 0)))
    }

    @Test
    fun `a reminder is for the tasks that start then and aren't done`() {
        assertEquals(listOf(homework), startingAt(list, LocalDateTime.of(monday, java.time.LocalTime.of(16, 0))))
        assertEquals(emptyList<Task>(), startingAt(list, monday.atTime(16, 1)))
        val done = list.copy(days = list.days + TaskDay("homework", "2026-12-14", 1))
        assertEquals(emptyList<Task>(), startingAt(done, monday.atTime(16, 0)))
    }
}
