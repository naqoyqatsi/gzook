package org.gzook.ohanyan.ui.child

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.ohanyan.data.model.JournalMark
import org.gzook.ohanyan.data.model.JournalSubject
import org.gzook.ohanyan.ui.ErrorBox
import org.gzook.ohanyan.ui.LoadingBox
import org.gzook.ohanyan.ui.MessageBox
import org.gzook.ohanyan.ui.OfflineBanner
import org.gzook.ohanyan.ui.Panel
import org.gzook.ohanyan.ui.Str
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.subject
import java.time.LocalDate
import java.time.MonthDay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalTab(vm: ChildViewModel) {
    val state by vm.journal.collectAsStateWithLifecycle()
    val refreshing by vm.journalRefreshing.collectAsStateWithLifecycle()
    val months by vm.journalMonths.collectAsStateWithLifecycle()
    val selected by vm.monthId.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        if (months.isNotEmpty()) {
            val listState = rememberLazyListState()
            // The list runs August to June, so the current month may start off screen.
            LaunchedEffect(months, selected) {
                val index = months.indexOfFirst { it.id == selected }
                if (index > 0) listState.animateScrollToItem(index - 1)
            }
            LazyRow(
                Modifier.fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(months, key = { it.id }) { month ->
                    FilterChip(
                        selected = month.id == selected,
                        onClick = { vm.selectMonth(month.id) },
                        label = { Text(Str.month(month.id, month.title)) },
                    )
                }
            }
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.loadJournal(refresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val s = state) {
                    UiState.Loading -> item { LoadingBox(Modifier.padding(top = 48.dp)) }
                    is UiState.Error -> item { ErrorBox(Str.message(s.error), onRetry = { vm.loadJournal() }) }
                    is UiState.Success -> {
                        s.offlineSince?.let { item { OfflineBanner(it) } }
                        if (s.data.isEmpty()) {
                            item { MessageBox(Icons.Outlined.DateRange, Str.noJournal) }
                        } else {
                            items(s.data) { SubjectMarks(it, vm.today) }
                            if (s.data.any { row -> row.marks.any { it.isAbsence } }) {
                                item {
                                    Text(
                                        Str.absentMark,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubjectMarks(row: JournalSubject, today: LocalDate) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                subject(row.subject),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                row.marks.forEach { MarkCell(it, today) }
            }
        }
    }
}

/**
 * Weekday and day of month over the mark: absences in the error colour, grades
 * in primary with their kind beside them, smaller.
 */
@Composable
private fun MarkCell(mark: JournalMark, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val date = schoolYearDate(mark.day, today)
    Column(
        Modifier
            .widthIn(min = 56.dp)
            .background(colors.surfaceContainerHigh, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "${Str.weekdayShort[date.dayOfWeek.value - 1]} ${mark.day.dayOfMonth}",
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (mark.isAbsence) mark.mark else mark.grade,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (mark.isAbsence) colors.error else colors.primary,
                maxLines = 1,
            )
            mark.kind?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                )
            }
        }
    }
}

/**
 * The journal's dates carry no year. The school year starts in August, so
 * August to December belong to the year it starts and the rest to the next.
 */
private fun schoolYearDate(day: MonthDay, today: LocalDate): LocalDate {
    val start = if (today.monthValue >= 8) today.year else today.year - 1
    return day.atYear(if (day.monthValue >= 8) start else start + 1)
}
