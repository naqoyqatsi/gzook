package org.gzook.child

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.design.Card
import org.gzook.design.ListRow
import org.gzook.design.Note
import org.gzook.design.Screen
import org.gzook.design.Section

/** Everyone in the family and their devices, parents first. */
@Composable
fun FamilyPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val family by context.app.family.family.collectAsStateWithLifecycle()
    val me = context.app.store.identity?.deviceId?.let { id -> family?.devices?.firstOrNull { it.id == id }?.memberId }
    Screen(family?.name ?: stringResource(R.string.family), onBack, stringResource(R.string.app_name)) {
        val f = family
        if (f == null) {
            Note(stringResource(R.string.family_waiting))
            return@Screen
        }
        for ((title, children) in listOf(R.string.family_parents to false, R.string.family_children to true)) {
            val members = f.members.filter { (it.role == "child") == children }.sortedBy { it.name.lowercase() }
            if (members.isEmpty()) continue
            Section(stringResource(title))
            Card {
                for (m in members) {
                    val devices = f.devices.filter { it.memberId == m.id }.joinToString(", ") { it.name }
                    ListRow(
                        if (m.id == me) stringResource(R.string.family_you, m.name) else m.name,
                        devices.ifEmpty { stringResource(R.string.family_no_devices) },
                    )
                }
            }
        }
    }
}
