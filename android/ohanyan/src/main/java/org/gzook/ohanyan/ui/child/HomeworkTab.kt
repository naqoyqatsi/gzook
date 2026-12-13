package org.gzook.ohanyan.ui.child

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.ohanyan.data.model.TaskDto
import org.gzook.ohanyan.ui.DayCell
import org.gzook.ohanyan.ui.ErrorBox
import org.gzook.ohanyan.ui.HtmlText
import org.gzook.ohanyan.ui.LoadingBox
import org.gzook.ohanyan.ui.MessageBox
import org.gzook.ohanyan.ui.OfflineBanner
import org.gzook.ohanyan.ui.Panel
import org.gzook.ohanyan.ui.Str
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.shareText
import org.gzook.ohanyan.ui.subject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkTab(vm: ChildViewModel) {
    val date by vm.date.collectAsStateWithLifecycle()
    val state by vm.homework.collectAsStateWithLifecycle()
    val refreshing by vm.homeworkRefreshing.collectAsStateWithLifecycle()
    val child by vm.child.collectAsStateWithLifecycle()
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        val tasks = (state as? UiState.Success)?.data.orEmpty()
        DateHeader(
            date,
            vm.today,
            onToday = { vm.selectDate(vm.today) },
            onPick = { pickerOpen = true },
            canShare = tasks.isNotEmpty(),
            onShare = {
                val text = homeworkText(child?.fullName.orEmpty(), date, vm.today, tasks)
                shareText(context, text, Str.shareTitle)
            },
        )
        WeekStrip(date, vm.today, onSelect = vm::selectDate)
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.loadHomework(refresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (val s = state) {
                    UiState.Loading -> item { LoadingBox(Modifier.padding(top = 48.dp)) }
                    is UiState.Error -> item { ErrorBox(Str.message(s.error), onRetry = { vm.loadHomework(refresh = true) }) }
                    is UiState.Success -> {
                        s.offlineSince?.let { item { OfflineBanner(it) } }
                        if (s.data.isEmpty()) item { MessageBox(Icons.Outlined.CheckCircle, Str.noHomework) }
                        else items(s.data, key = { it.id }) { HomeworkCard(it) }
                    }
                }
            }
        }
    }

    if (pickerOpen) LocalizedDatePicker(date, onSelect = vm::selectDate, onDismiss = { pickerOpen = false })
}

/** Material date picker in Armenian, whatever the system language. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalizedDatePicker(date: LocalDate, onSelect: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val base = LocalConfiguration.current
    val config = remember(base) {
        Configuration(base).apply { setLocale(Locale.forLanguageTag("hy")) }
    }
    CompositionLocalProvider(LocalConfiguration provides config) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let {
                        onSelect(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    onDismiss()
                }) { Text(Str.choose) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(Str.cancel) }
            },
        ) {
            val picked = pickerState.selectedDateMillis
                ?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
            // Material's own title and headline come from system-locale resources; these are always Armenian.
            DatePicker(
                pickerState,
                title = {
                    Text(
                        Str.pickDate,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                    )
                },
                headline = {
                    Text(
                        picked?.let { "${Str.weekday(it)}, ${Str.dayMonth(it, LocalDate.now())}" }.orEmpty(),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp),
                    )
                },
                showModeToggle = false,
            )
        }
    }
}

@Composable
private fun DateHeader(
    date: LocalDate,
    today: LocalDate,
    onToday: () -> Unit,
    onPick: () -> Unit,
    canShare: Boolean,
    onShare: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).clickable(onClick = onPick)) {
            Text(
                if (date == today) "${Str.weekday(date)} · ${Str.today}" else Str.weekday(date),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(Str.dayMonth(date, today), style = MaterialTheme.typography.titleLarge)
        }
        if (date != today) {
            TextButton(onClick = onToday) { Text(Str.today) }
        }
        IconButton(onClick = onPick) {
            Icon(Icons.Outlined.DateRange, contentDescription = Str.pickDate)
        }
        IconButton(onClick = onShare, enabled = canShare) {
            Icon(Icons.Outlined.Share, contentDescription = Str.share)
        }
    }
}

@Composable
private fun WeekStrip(date: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit) {
    val monday = date.with(DayOfWeek.MONDAY)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onSelect(date.minusWeeks(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = Str.prevWeek)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (offset in 0..6) {
                val day = monday.plusDays(offset.toLong())
                DayCell(
                    label = Str.weekdayShort[offset],
                    number = day.dayOfMonth.toString(),
                    selected = day == date,
                    isToday = day == today,
                    onClick = { onSelect(day) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        IconButton(onClick = { onSelect(date.plusWeeks(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = Str.nextWeek)
        }
    }
}

@Composable
private fun HomeworkCard(task: TaskDto) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(subject(task.title), style = MaterialTheme.typography.titleMedium)
            if (task.description.isNotBlank()) {
                HtmlText(task.description, Modifier.fillMaxWidth())
            }
        }
    }
}

private val BlankLines = Regex("""\n\s*\n+""")

/**
 * Plain-text digest of one day's homework for messengers:
 * a "child — weekday, date" header, then each subject with its description.
 */
private fun homeworkText(
    childName: String,
    date: LocalDate,
    today: LocalDate,
    tasks: List<TaskDto>,
): String = buildString {
    append(childName.ifBlank { Str.homework })
    append(" — ").append(Str.weekday(date)).append(", ").append(Str.dayMonth(date, today))
    append('\n')
    tasks.forEach { task ->
        append('\n').append(subject(task.title)).append('\n')
        val description = HtmlCompat.fromHtml(task.description, HtmlCompat.FROM_HTML_MODE_COMPACT)
            .toString()
            .replace('\u00a0', ' ')
            .replace(BlankLines, "\n")
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()
        if (description.isNotEmpty()) append(description).append('\n')
    }
}.trimEnd()
