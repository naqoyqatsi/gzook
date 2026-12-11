package org.gzook.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.design.Card
import org.gzook.design.GzookTheme
import org.gzook.design.ListRow
import org.gzook.design.Note
import org.gzook.design.Screen
import org.gzook.design.Section

/** The home screen's settings: which apps it shows, in which order, and the clock. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { GzookTheme { Settings(onBack = ::finish) } }
    }
}

@Composable
private fun Settings(onBack: () -> Unit) {
    val context = LocalContext.current
    val home = context.launcher.home
    val apps by remember { context.launcher.appList.apps() }.collectAsStateWithLifecycle(emptyList())
    val favorites by home.favorites.collectAsStateWithLifecycle()
    val timeFormat by home.timeFormat.collectAsStateWithLifecycle()
    val theme by home.theme.collectAsStateWithLifecycle()
    val showIcons by home.showIcons.collectAsStateWithLifecycle()
    val mostUsed by home.mostUsed.collectAsStateWithLifecycle()
    val iconPack by home.iconPack.collectAsStateWithLifecycle()
    val font by home.font.collectAsStateWithLifecycle()
    val textSize by home.textSize.collectAsStateWithLifecycle()
    val iconPacks = remember(apps) { context.launcher.appList.iconPacks.installed() }
    Screen(stringResource(R.string.settings), onBack, stringResource(R.string.back)) {
        Section(stringResource(R.string.settings_theme))
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (option in themes) ThemeSwatch(option, option == theme) { home.setTheme(option) }
        }
        Section(stringResource(R.string.settings_look))
        Card {
            ListRow(stringResource(R.string.show_icons), stringResource(R.string.show_icons_body), onClick = { home.setShowIcons(!showIcons) }, trailing = {
                Switch(checked = showIcons, onCheckedChange = home::setShowIcons)
            })
        }
        Section(stringResource(R.string.settings_font))
        Card {
            for (option in LauncherFont.entries) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == font, role = Role.RadioButton) { home.setFont(option) }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Text(stringResource(option.label), fontFamily = option.family, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    RadioButton(selected = option == font, onClick = null)
                }
            }
        }
        Section(stringResource(R.string.settings_text_size))
        Note(stringResource(R.string.settings_text_size_body))
        Card {
            for (option in TextSize.entries) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == textSize, role = Role.RadioButton) { home.setTextSize(option) }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Text(stringResource(option.label), fontFamily = font.family, fontSize = 18.sp * option.scale, modifier = Modifier.weight(1f))
                    RadioButton(selected = option == textSize, onClick = null)
                }
            }
        }
        if (showIcons) {
            Section(stringResource(R.string.settings_icon_pack))
            Note(stringResource(if (iconPacks.isEmpty()) R.string.icon_pack_none_installed else R.string.icon_pack_body))
            Card {
                ListRow(stringResource(R.string.icon_pack_off), onClick = { home.setIconPack(null) }, trailing = {
                    RadioButton(selected = iconPack == null || iconPacks.none { it.packageName == iconPack }, onClick = { home.setIconPack(null) })
                })
                for (pack in iconPacks) {
                    ListRow(pack.label, onClick = { home.setIconPack(pack.packageName) }, trailing = {
                        RadioButton(selected = pack.packageName == iconPack, onClick = { home.setIconPack(pack.packageName) })
                    })
                }
            }
        }
        Section(stringResource(R.string.settings_most_used))
        Note(stringResource(R.string.settings_most_used_body))
        Card {
            for (count in MOST_USED_CHOICES) {
                val name = if (count == 0) stringResource(R.string.most_used_off) else pluralStringResource(R.plurals.most_used_count, count, count)
                ListRow(name, onClick = { home.setMostUsed(count) }, trailing = {
                    RadioButton(selected = count == mostUsed, onClick = { home.setMostUsed(count) })
                })
            }
        }
        Section(stringResource(R.string.settings_apps))
        val shown = favorites.mapNotNull { id -> apps.firstOrNull { it.id == id } }
        if (shown.isEmpty()) Note(stringResource(R.string.settings_apps_empty))
        if (shown.isNotEmpty()) {
            Card {
            for (app in shown) {
                ListRow(app.label, trailing = {
                    Row {
                        val up = stringResource(R.string.move_up, app.label)
                        val down = stringResource(R.string.move_down, app.label)
                        TextButton({ home.setFavorites(moveItem(favorites, app.id, up = true)) }, Modifier.semantics { contentDescription = up }) { Text("↑") }
                        TextButton({ home.setFavorites(moveItem(favorites, app.id, up = false)) }, Modifier.semantics { contentDescription = down }) { Text("↓") }
                        TextButton({ home.setFavorites(favorites - app.id) }) { Text(stringResource(R.string.remove)) }
                    }
                })
            }
            }
        }
        Section(stringResource(R.string.settings_clock))
        Card {
            for ((format, name) in listOf(TimeFormat.SYSTEM to R.string.clock_system, TimeFormat.H24 to R.string.clock_24, TimeFormat.H12 to R.string.clock_12)) {
                ListRow(stringResource(name), onClick = { home.setTimeFormat(format) }, trailing = {
                    RadioButton(selected = format == timeFormat, onClick = { home.setTimeFormat(format) })
                })
            }
        }
        context.packageManager.getLaunchIntentForPackage(GZOOK)?.let { intent ->
            Section(stringResource(R.string.settings_gzook))
            Card {
                ListRow(stringResource(R.string.settings_gzook), stringResource(R.string.settings_gzook_body), onClick = { context.startActivity(intent) })
            }
        }
    }
}

/** A small picture of a theme: its two panels, or a gradient for the wallpaper. */
@Composable
private fun ThemeSwatch(theme: LauncherTheme, selected: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .size(width = 68.dp, height = 112.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else colors.outline, RoundedCornerShape(14.dp)),
        ) {
            if (theme.wallpaper) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF8E9AAF), Color(0xFF2B2D42)))))
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth().background(theme.top)) {
                        Text("12", color = theme.onTop, fontWeight = FontWeight.Black, fontSize = 20.sp, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().background(theme.bottom))
                }
            }
        }
        Text(stringResource(theme.name), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    }
}

private const val GZOOK = "org.gzook.child"
