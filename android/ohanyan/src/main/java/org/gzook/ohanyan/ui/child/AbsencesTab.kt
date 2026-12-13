package org.gzook.ohanyan.ui.child

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.ohanyan.data.model.SubjectAbsence
import org.gzook.ohanyan.ui.ErrorBox
import org.gzook.ohanyan.ui.LoadingBox
import org.gzook.ohanyan.ui.MessageBox
import org.gzook.ohanyan.ui.OfflineBanner
import org.gzook.ohanyan.ui.Panel
import org.gzook.ohanyan.ui.Str
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.subject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AbsencesTab(vm: ChildViewModel) {
    val state by vm.absences.collectAsStateWithLifecycle()
    val refreshing by vm.absencesRefreshing.collectAsStateWithLifecycle()
    val semesters by vm.semesters.collectAsStateWithLifecycle()
    val selected by vm.semesterId.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        if (semesters.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                semesters.forEach { semester ->
                    FilterChip(
                        selected = semester.id == selected,
                        onClick = { vm.selectSemester(semester.id) },
                        label = { Text(Str.semester(semester.title)) },
                    )
                }
            }
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.loadAbsences(refresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val s = state) {
                    UiState.Loading -> item { LoadingBox(Modifier.padding(top = 48.dp)) }
                    is UiState.Error -> item { ErrorBox(Str.message(s.error), onRetry = { vm.loadAbsences() }) }
                    is UiState.Success -> {
                        s.offlineSince?.let { item { OfflineBanner(it) } }
                        if (s.data.total <= 0 && s.data.subjects.isEmpty()) {
                            item { MessageBox(Icons.Outlined.CheckCircle, Str.noAbsences) }
                        } else {
                            item { TotalRow(s.data.total) }
                            items(s.data.subjects) { SubjectRow(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TotalRow(total: Int) {
    Panel(Modifier.fillMaxWidth(), highlighted = true) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                Str.absencesTotal,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            Text(
                total.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun SubjectRow(item: SubjectAbsence) {
    Panel(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                subject(item.subject),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Text(
                item.count.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}
