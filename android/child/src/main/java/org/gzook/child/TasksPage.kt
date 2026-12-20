package org.gzook.child

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.gzook.child.TaskBook.Companion.done
import org.gzook.child.TaskBook.Companion.left
import org.gzook.child.TaskBook.Companion.on
import org.gzook.design.Card
import org.gzook.design.Lead
import org.gzook.design.ListRow
import org.gzook.design.Note
import org.gzook.design.Screen
import org.gzook.design.Section
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Today's tasks, which the child checks off when they are done, and tomorrow's, to see what comes. */
@Composable
fun TasksPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val list by app.tasks.list.collectAsStateWithLifecycle()
    val today by produceState(LocalDate.now()) {
        while (true) {
            delay(60_000)
            value = LocalDate.now()
        }
    }
    val scope = rememberCoroutineScope()
    val todays = list.on(today)
    val left = list.left(today)
    Screen(stringResource(R.string.tasks), onBack, stringResource(R.string.back)) {
        Lead(
            when {
                todays.isEmpty() -> stringResource(R.string.tasks_none)
                left == 0 -> stringResource(R.string.tasks_all_done)
                else -> pluralStringResource(R.plurals.tasks_left, left, left)
            },
        )
        if (todays.isNotEmpty()) {
            Card {
                for (task in todays) {
                    val done = list.done(task, today)
                    fun toggle() {
                        app.tasks.mark(task, !done)
                        scope.launch { sendTaskMarks(context) }
                    }
                    ListRow(
                        task.title,
                        taskTime(context, task),
                        onClick = ::toggle,
                        leading = { Checkbox(checked = done, onCheckedChange = { toggle() }) },
                    )
                }
            }
        }
        val tomorrow = list.on(today.plusDays(1))
        if (tomorrow.isNotEmpty()) {
            Section(stringResource(R.string.tasks_tomorrow))
            Card {
                for (task in tomorrow) ListRow(task.title, taskTime(context, task))
            }
        }
        Note(stringResource(R.string.tasks_note))
    }
}

/** When a task should be done, such as "by 17:00", or null if it has no deadline. */
fun taskTime(context: Context, task: Task): String? {
    val due = task.due?.let(LocalTime::parse) ?: return null
    val format = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a")
    return context.getString(R.string.task_due, due.format(format))
}
