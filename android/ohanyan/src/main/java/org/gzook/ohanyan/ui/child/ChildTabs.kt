package org.gzook.ohanyan.ui.child

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.gzook.ohanyan.ui.SegmentedTabs
import org.gzook.ohanyan.ui.Str

/** The child's schedule, homework, journal and absences, one tab at a time. */
@Composable
fun ChildTabs(vm: ChildViewModel, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxSize()) {
        SegmentedTabs(
            options = listOf(Str.schedule, Str.homework, Str.journal, Str.absences),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        )
        when (tab) {
            0 -> ScheduleTab(vm)
            1 -> HomeworkTab(vm)
            2 -> JournalTab(vm)
            else -> AbsencesTab(vm)
        }
    }
}
