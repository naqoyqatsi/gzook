package org.gzook.child

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.time.Duration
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
        // A list this version can't read keeps the old one, so that the connection goes on and an update can arrive.
        val list = try {
            api.tasks(today, today)
        } catch (e: SerializationException) {
            Log.w(TAG, "Can't read the tasks", e)
            return
        }
        update(list)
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

    /** Shows a notification for each task that is due soon after [at] and isn't done, and sets the next alarm. */
    fun remind(at: LocalDateTime) {
        for (task in dueSoon(_list.value, at)) Notifications.showTaskDue(context, task)
        setAlarm()
    }

    private fun save(list: TaskList) {
        _list.value = list
        setAlarm()
    }

    /**
     * Sets the alarm for the next reminder. Android forgets alarms when the phone restarts, and an
     * alarm keeps its instant when the time zone changes, so this also runs at those times.
     */
    fun setAlarm() {
        val next = nextReminder(_list.value, LocalDateTime.now())
        if (next == null) Alarms.cancelTaskReminder(context) else Alarms.setTaskReminder(context, next.atZone(ZoneId.systemDefault()).toInstant())
    }

    companion object {
        private const val TAG = "gzook.tasks"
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

        /** How long before a task's deadline the child is reminded. */
        val REMIND_BEFORE: Duration = Duration.ofMinutes(30)

        /** The tasks on [day], those with a deadline first, by deadline. */
        fun TaskList.on(day: LocalDate): List<Task> = tasks.filter { it.on(day) }.sortedBy { it.due ?: "99:99" }

        /** How many tasks on [day] aren't done. */
        fun TaskList.left(day: LocalDate): Int = on(day).count { !done(it, day) }

        /** When the child is reminded of [task] on [day], or null if it has no deadline. */
        private fun reminder(task: Task, day: LocalDate): LocalDateTime? =
            task.due?.let { day.atTime(LocalTime.parse(it)).minus(REMIND_BEFORE) }

        /** The next reminder after [now] for a task that isn't done, within a week. */
        fun nextReminder(list: TaskList, now: LocalDateTime): LocalDateTime? = (0L..7L).asSequence()
            .map { now.toLocalDate().plusDays(it) }
            .flatMap { day -> list.on(day).filter { !list.done(it, day) }.mapNotNull { reminder(it, day) } }
            .filter { it > now }
            .minOrNull()

        /** The tasks whose reminder is at [at] and that aren't done. A reminder before midnight is for the next day's task. */
        fun dueSoon(list: TaskList, at: LocalDateTime): List<Task> {
            val minute = at.withSecond(0).withNano(0)
            return listOf(minute.toLocalDate(), minute.toLocalDate().plusDays(1)).flatMap { day ->
                list.on(day).filter { reminder(it, day) == minute && !list.done(it, day) }
            }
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
