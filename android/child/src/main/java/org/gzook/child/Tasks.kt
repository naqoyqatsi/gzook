package org.gzook.child

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * The child's tasks, which work without a connection. A task the child checks off counts at once;
 * the server hears of it when the phone is online.
 */
class TaskBook(private val context: Context, private val store: Store) {
    private val _list = MutableStateFlow(withMarks(store.tasks ?: EMPTY, store.taskMarks.orEmpty()))
    val list: StateFlow<TaskList> = _list.asStateFlow()

    /** Sends the marks the server hasn't had, then loads today's tasks. */
    suspend fun load(api: Api) {
        sendMarks(api)
        val today = LocalDate.now().toString()
        update(api.tasks(today, today))
    }

    /** Checks or unchecks [task] today. */
    @Synchronized
    fun mark(task: Task, done: Boolean) {
        val mark = TaskDoneParams(task.id, LocalDate.now().toString(), done)
        store.taskMarks = store.taskMarks.orEmpty().filterNot { it.taskId == mark.taskId && it.day == mark.day } + mark
        save(withMarks(_list.value, listOf(mark)))
    }

    /** Sends the marks one by one. One that the server refuses, such as for a deleted task, is dropped. */
    suspend fun sendMarks(api: Api) {
        for (mark in store.taskMarks.orEmpty()) {
            try {
                api.taskDone(mark)
            } catch (e: ApiException) {
                if (e.code == "unauthenticated") throw e
            }
            synchronized(this) { store.taskMarks = store.taskMarks.orEmpty() - mark }
        }
    }

    @Synchronized
    fun update(fresh: TaskList) {
        store.tasks = fresh
        save(withMarks(fresh, store.taskMarks.orEmpty()))
    }

    /** Forgets the tasks, when the phone leaves its family. */
    @Synchronized
    fun clear() {
        store.taskMarks = null
        update(EMPTY)
    }

    /** Shows a notification for each task that starts at [at] and isn't done, and sets the next alarm. */
    fun remind(at: LocalDateTime) {
        for (task in startingAt(_list.value, at)) Notifications.showTaskStart(context, task)
        setAlarm()
    }

    private fun save(list: TaskList) {
        _list.value = list
        setAlarm()
    }

    private fun setAlarm() {
        val next = nextStart(_list.value, LocalDateTime.now())
        if (next == null) Alarms.cancelTaskStart(context) else Alarms.setTaskStart(context, next.atZone(ZoneId.systemDefault()).toInstant())
    }

    companion object {
        val EMPTY = TaskList(emptyList(), emptyList())

        /** [list] with [marks] applied to its done days. */
        fun withMarks(list: TaskList, marks: List<TaskDoneParams>): TaskList {
            if (marks.isEmpty()) return list
            val now = Instant.now().epochSecond
            val days = list.days.filterNot { d -> marks.any { it.taskId == d.taskId && it.day == d.day } } +
                marks.filter { it.done }.map { TaskDay(it.taskId, it.day, now) }
            return list.copy(days = days)
        }

        fun Task.on(day: LocalDate): Boolean = this.day?.let { it == day.toString() } ?: (day.dayOfWeek.value in weekdays.orEmpty())

        fun TaskList.done(task: Task, day: LocalDate): Boolean = days.any { it.taskId == task.id && it.day == day.toString() }

        /** The tasks on [day], those with a start first, by start. */
        fun TaskList.on(day: LocalDate): List<Task> = tasks.filter { it.on(day) }.sortedBy { it.start ?: "99:99" }

        /** How many tasks on [day] aren't done. */
        fun TaskList.left(day: LocalDate): Int = on(day).count { !done(it, day) }

        /** The next start after [now] of a task that isn't done, within a week. */
        fun nextStart(list: TaskList, now: LocalDateTime): LocalDateTime? = (0L..7L).asSequence()
            .map { now.toLocalDate().plusDays(it) }
            .flatMap { day -> list.on(day).filter { !list.done(it, day) }.mapNotNull { t -> t.start?.let { day.atTime(LocalTime.parse(it)) } } }
            .filter { it > now }
            .minOrNull()

        /** The tasks that start at [at] and aren't done. */
        fun startingAt(list: TaskList, at: LocalDateTime): List<Task> {
            val day = at.toLocalDate()
            return list.on(day).filter { it.start == at.toLocalTime().toString().take(5) && !list.done(it, day) }
        }
    }
}

/** Sends the child's marks, for a screen; a phone that is offline sends them later. */
suspend fun sendTaskMarks(context: Context) {
    val app = context.app
    try {
        app.connection.call { app.tasks.sendMarks(it) }
    } catch (_: IOException) {
    }
}
