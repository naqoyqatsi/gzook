package org.gzook.ohanyan.ui.child

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.LocalContext
import org.gzook.ohanyan.ui.shareText
import org.gzook.ohanyan.data.model.ScheduleGrid
import org.gzook.ohanyan.ui.DayCell
import org.gzook.ohanyan.ui.ErrorBox
import org.gzook.ohanyan.ui.LoadingBox
import org.gzook.ohanyan.ui.MessageBox
import org.gzook.ohanyan.ui.OfflineBanner
import org.gzook.ohanyan.ui.Panel
import org.gzook.ohanyan.ui.Str
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.subject
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private data class Lesson(val number: Int, val subject: String?) {
    /** Bell times: the first lesson starts at 9:00, lessons last 40 minutes with 5-minute breaks. */
    val start: LocalTime get() = FirstBell.plusMinutes((number - 1) * (LessonMinutes + BreakMinutes))
    val end: LocalTime get() = start.plusMinutes(LessonMinutes)
    val times: String get() = "${start.format(BellFormat)}–${end.format(BellFormat)}"

    /** Whether the lesson is in progress at [time]; breaks belong to no lesson. */
    fun isOn(time: LocalTime): Boolean = !time.isBefore(start) && time.isBefore(end)
}

/** The current time, updated on each minute boundary. */
@Composable
private fun rememberNow(): LocalDateTime {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            value = LocalDateTime.now()
        }
    }
    return now
}

private val FirstBell = LocalTime.of(9, 0)
private const val LessonMinutes = 40L
private const val BreakMinutes = 5L
private val BellFormat = DateTimeFormatter.ofPattern("HH:mm")

/** Lessons of one weekday column; free periods after the last lesson are dropped. */
private fun ScheduleGrid.lessonsFor(dayKey: String): List<Lesson> =
    rows.mapIndexed { index, row ->
        val number = Regex("\\d+").find(row.period.title)?.value?.toIntOrNull() ?: (index + 1)
        Lesson(number, row.cellsByDay[dayKey]?.title)
    }.dropLastWhile { it.subject == null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleTab(vm: ChildViewModel) {
    val state by vm.schedule.collectAsStateWithLifecycle()
    val refreshing by vm.scheduleRefreshing.collectAsStateWithLifecycle()
    val day by vm.scheduleDay.collectAsStateWithLifecycle()
    val child by vm.child.collectAsStateWithLifecycle()
    val now = rememberNow()
    val todayIndex = now.dayOfWeek.value
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        val grid = (state as? UiState.Success)?.data
        val lessons = grid?.days?.getOrNull(day - 1)?.first?.let { grid.lessonsFor(it) }.orEmpty()
        if (grid != null && grid.days.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                grid.days.forEachIndexed { index, (_, header) ->
                    val n = index + 1
                    DayCell(
                        label = Str.weekdayShort.getOrElse(index) { header.title.take(3) },
                        number = null,
                        selected = n == day,
                        isToday = n == todayIndex,
                        onClick = { vm.selectScheduleDay(n) },
                        modifier = Modifier.weight(1f),
                    )
                }
                IconButton(
                    onClick = {
                        val weekday = Str.weekdayFull.getOrElse(day - 1) { "" }
                        val text = scheduleText(child?.fullName.orEmpty(), weekday, lessons)
                        shareText(context, text, Str.shareSchedule)
                    },
                    enabled = lessons.isNotEmpty(),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = Str.shareSchedule)
                }
            }
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.loadSchedule(refresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val s = state) {
                    UiState.Loading -> item { LoadingBox(Modifier.padding(top = 48.dp)) }
                    is UiState.Error -> item { ErrorBox(Str.message(s.error), onRetry = { vm.loadSchedule() }) }
                    is UiState.Success -> {
                        s.offlineSince?.let { item { OfflineBanner(it) } }
                        if (lessons.isEmpty()) {
                            item {
                                MessageBox(
                                    Icons.Outlined.DateRange,
                                    if (s.data.rows.isEmpty()) Str.emptySchedule else Str.noLessons,
                                )
                            }
                        } else {
                            val isToday = day == todayIndex
                            items(lessons) { LessonRow(it, current = isToday && it.isOn(now.toLocalTime())) }
                        }
                    }
                }
            }
        }
    }
}

/** Plain-text list of one day's lessons for messengers: a "child — weekday" header, then numbered lessons with bell times. */
private fun scheduleText(
    childName: String,
    weekday: String,
    lessons: List<Lesson>,
): String = buildString {
    append(childName.ifBlank { Str.schedule }).append(" — ").append(weekday).append('\n')
    lessons.forEach { lesson ->
        append('\n').append(lesson.number).append(". ").append(lesson.times).append("  ")
        append(lesson.subject?.let { subject(it) } ?: Str.freePeriod)
    }
}

@Composable
private fun LessonRow(lesson: Lesson, current: Boolean) {
    val free = lesson.subject == null
    val colors = MaterialTheme.colorScheme
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                lesson.number.toString(),
                modifier = Modifier.width(30.dp),
                style = MaterialTheme.typography.titleMedium,
                color = if (free && !current) colors.outline else colors.primary,
            )
            Text(
                lesson.subject?.let { subject(it) } ?: Str.freePeriod,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (free) FontWeight.Normal else FontWeight.Medium,
                color = when {
                    current -> colors.onPrimaryContainer
                    free -> colors.onSurfaceVariant
                    else -> colors.onSurface
                },
                modifier = Modifier.weight(1f),
            )
            Text(
                lesson.times,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (current) FontWeight.SemiBold else null,
                color = if (current) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
    // A free period is drawn without a card unless it is the one in progress.
    if (free && !current) content() else Panel(Modifier.fillMaxWidth(), highlighted = current) { content() }
}
