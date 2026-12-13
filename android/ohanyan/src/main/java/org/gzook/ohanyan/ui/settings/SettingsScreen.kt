package org.gzook.ohanyan.ui.settings

import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.gzook.ohanyan.BuildConfig
import org.gzook.ohanyan.SchoolApp
import org.gzook.ohanyan.data.model.Child
import org.gzook.ohanyan.data.settings.AppTheme
import org.gzook.ohanyan.ui.Panel
import org.gzook.ohanyan.ui.Str
import org.gzook.ohanyan.ui.theme.colorScheme

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = (app as SchoolApp).settings
    val children = (app as SchoolApp).repository.children
    val theme = settings.theme
    val startChild = settings.startChild
    fun setStartChild(childId: String?) = settings.setStartChild(childId)
    fun setTheme(theme: AppTheme) = settings.setTheme(theme)
}

private fun AppTheme.label() = when (this) {
    AppTheme.System -> Str.themeSystem
    AppTheme.Light -> Str.themeLight
    AppTheme.Dark -> Str.themeDark
    AppTheme.Solarized -> Str.themeSolarized
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val theme by vm.theme.collectAsStateWithLifecycle()
    val children by vm.children.collectAsStateWithLifecycle()
    val startChild by vm.startChild.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Str.settings) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Str.back)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The student app always opens on the student's own tabs.
            if (children.isNotEmpty() && !BuildConfig.STUDENT) {
                StartScreenPicker(
                    children = children,
                    current = children.find { it.id == startChild },
                    onSelect = { vm.setStartChild(it?.id) },
                )
                Spacer(Modifier.height(12.dp))
            }
            OptionGroup(
                title = Str.theme,
                options = AppTheme.entries,
                current = theme,
                label = { it.label() },
                onSelect = vm::setTheme,
                leading = { ThemeSwatch(it) },
            )
        }
    }
}

/** Dropdown of the screen the app opens on: the children list (null) or one child. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartScreenPicker(children: List<Child>, current: Child?, onSelect: (Child?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Text(
        Str.mainScreen,
        style = MaterialTheme.typography.labelLarge,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
    )
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = current?.fullName ?: Str.childrenList,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            shape = MaterialTheme.shapes.large,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainerLow,
                unfocusedContainerColor = colors.surfaceContainerLow,
                unfocusedBorderColor = colors.outlineVariant,
            ),
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (listOf<Child?>(null) + children).forEach { child ->
                DropdownMenuItem(
                    text = { Text(child?.fullName ?: Str.childrenList) },
                    onClick = {
                        expanded = false
                        onSelect(child)
                    },
                    trailingIcon = if (child?.id == current?.id) {
                        { Icon(Icons.Filled.Check, null, tint = colors.primary) }
                    } else null,
                )
            }
        }
    }
}

/** A titled panel of mutually exclusive choices; the current one carries a check mark. */
@Composable
private fun <T> OptionGroup(
    title: String,
    options: List<T>,
    current: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    leading: (@Composable (T) -> Unit)? = null,
) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
    )
    Panel(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(option) }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) {
                    leading(option)
                    Spacer(Modifier.width(14.dp))
                }
                Text(label(option), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                if (option == current) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/** The theme's background with a dot of its accent color. */
@Composable
private fun ThemeSwatch(theme: AppTheme) {
    val colors = theme.colorScheme()
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(colors.background)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(colors.primary))
    }
}
