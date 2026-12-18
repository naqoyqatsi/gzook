package org.gzook.child

import org.gzook.child.TaskBook.Companion.done
import org.gzook.child.TaskBook.Companion.left
import org.gzook.child.TaskBook.Companion.dueSoon
import org.gzook.child.TaskBook.Companion.on
import org.gzook.child.TaskBook.Companion.nextReminder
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
    private fun task(id: String, weekdays: List<Int>? = null, day: String? = null, due: String? = null) =
        Task(id, "c", id, weekdays, day, due, "p", 0)

    private val homework = task("homework", weekdays = listOf(1, 3), due = "17:00")
    private val room = task("room", day = "2026-12-14")
    private val walk = task("walk", weekdays = listOf(2), due = "08:30")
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
    fun `the next reminder is 30 minutes before the deadline of a task that isn't done`() {
        assertEquals(monday.atTime(16, 30), nextReminder(list, monday.atTime(9, 0)))
        assertEquals(monday.plusDays(1).atTime(8, 0), nextReminder(list, monday.atTime(16, 30)))
        val done = list.copy(days = list.days + TaskDay("homework", "2026-12-14", 1))
        assertEquals(monday.plusDays(1).atTime(8, 0), nextReminder(done, monday.atTime(9, 0)))
        assertNull(nextReminder(TaskList(listOf(room), emptyList()), monday.atTime(9, 0)))
    }

    @Test
    fun `a reminder is for the tasks due 30 minutes later that aren't done`() {
        assertEquals(listOf(homework), dueSoon(list, monday.atTime(16, 30, 12)))
        assertEquals(emptyList<Task>(), dueSoon(list, monday.atTime(16, 31)))
        val done = list.copy(days = list.days + TaskDay("homework", "2026-12-14", 1))
        assertEquals(emptyList<Task>(), dueSoon(done, monday.atTime(16, 30)))
    }

    @Test
    fun `a reminder before midnight is for the next day's task`() {
        val early = task("early", weekdays = listOf(2), due = "00:15")
        val night = TaskList(listOf(early), emptyList())
        assertEquals(monday.atTime(23, 45), nextReminder(night, monday.atTime(9, 0)))
        assertEquals(listOf(early), dueSoon(night, monday.atTime(23, 45)))
    }

    @Test
    fun `a task from an older server, with a start and a duration, has no deadline`() {
        val old = json.decodeFromString<Task>(
            """{"task_id":"t","member_id":"c","title":"Read","weekdays":[1],"day":null,"start":"16:00","minutes":60,"created_by":"p","created_at":0}""",
        )
        assertNull(old.due)
    }
}
