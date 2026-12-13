package org.gzook.child.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.key
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.child.R
import org.gzook.child.app
import org.gzook.design.Card
import org.gzook.design.ChoiceRow
import org.gzook.design.ListRow
import org.gzook.design.Note
import org.gzook.design.Screen
import org.gzook.design.Section

/** The home screen's theme and font, such as "Paper · Fredoka". */
@Composable
fun appearanceSummary(): String {
    val home = LocalContext.current.app.home
    val theme by home.theme.collectAsStateWithLifecycle()
    val font by home.font.collectAsStateWithLifecycle()
    return "${stringResource(theme.name)} · ${stringResource(font.label)}"
}

/** How many apps the home screen holds, such as "5 of 8". */
@Composable
fun homeAppsSummary(): String {
    val app = LocalContext.current.app
    val loaded by remember { app.appList.apps() }.collectAsStateWithLifecycle(null)
    val favorites by app.home.favorites.collectAsStateWithLifecycle()
    val count = loaded?.let { list -> favorites.count { id -> list.any { it.id == id } } } ?: favorites.size
    return stringResource(R.string.home_apps_count, count, MAX_FAVORITES)
}

private val clocks = mapOf(TimeFormat.SYSTEM to R.string.clock_system, TimeFormat.H24 to R.string.clock_24, TimeFormat.H12 to R.string.clock_12)

/**
 * The home screen's look: themes and text sizes to swipe through, every font written in itself,
 * and the clock and app icons. Each choice applies at once.
 */
@Composable
fun AppearancePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val home = context.app.home
    val loaded by remember { context.app.appList.apps() }.collectAsStateWithLifecycle(emptyList())
    val theme by home.theme.collectAsStateWithLifecycle()
    val timeFormat by home.timeFormat.collectAsStateWithLifecycle()
    val showIcons by home.showIcons.collectAsStateWithLifecycle()
    val iconPack by home.iconPack.collectAsStateWithLifecycle()
    val font by home.font.collectAsStateWithLifecycle()
    val textSize by home.textSize.collectAsStateWithLifecycle()
    val iconPacks = remember(loaded) { context.app.appList.iconPacks.installed() }
    Screen(stringResource(R.string.appearance), onBack, stringResource(R.string.back)) {
        Section(stringResource(R.string.appearance_theme))
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (option in themes) ThemeSwatch(option, option == theme) { home.setTheme(option) }
        }
        Section(stringResource(R.string.settings_text_size))
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            for (size in TextSize.entries) {
                SizeChoice(size, font.family, size == textSize) { home.setTextSize(size) }
            }
        }
        Section(stringResource(R.string.settings_font))
        Card {
            for (option in LauncherFont.entries) {
                FontRow(option, option == font) { home.setFont(option) }
            }
        }
        Section(stringResource(R.string.appearance_more))
        Card {
            ChoiceRow(stringResource(R.string.settings_clock), stringResource(clocks.getValue(timeFormat)), clocks.keys.toList(), timeFormat, home::setTimeFormat) {
                Text(stringResource(clocks.getValue(it)), style = MaterialTheme.typography.bodyLarge)
            }
            ListRow(stringResource(R.string.show_icons), onClick = { home.setShowIcons(!showIcons) }, trailing = {
                Switch(checked = showIcons, onCheckedChange = home::setShowIcons)
            })
            if (showIcons) {
                if (iconPacks.isEmpty()) {
                    ListRow(stringResource(R.string.settings_icon_pack), stringResource(R.string.icon_pack_none_installed))
                } else {
                    val current = iconPacks.firstOrNull { it.packageName == iconPack }
                    val packs = listOf(null) + iconPacks
                    ChoiceRow(
                        stringResource(R.string.settings_icon_pack),
                        current?.label ?: stringResource(R.string.icon_pack_off),
                        packs, current, { home.setIconPack(it?.packageName) },
                    ) { Text(it?.label ?: stringResource(R.string.icon_pack_off), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
}

/** A text size as "Aa" in that size, with its name below. */
@Composable
private fun SizeChoice(size: TextSize, family: FontFamily, selected: Boolean, onSelect: () -> Unit) {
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
                .size(width = 76.dp, height = 68.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) colors.primaryContainer else colors.surface)
                .border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else colors.outline, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("Aa", fontFamily = family, fontSize = 22.sp * size.scale, color = colors.onSurface)
        }
        Text(stringResource(size.label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    }
}

/** A font, its name written in it, checked when chosen. */
@Composable
private fun FontRow(font: LauncherFont, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(font.label), fontFamily = font.family, fontSize = 22.sp, modifier = Modifier.weight(1f))
        if (selected) Icon(MenuIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** The apps on the home screen, to reorder or take off. */
@Composable
fun HomeAppsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val home = context.app.home
    val loaded by remember { context.app.appList.apps() }.collectAsStateWithLifecycle(emptyList())
    val names by home.names.collectAsStateWithLifecycle()
    val apps = remember(loaded, names) { withNames(loaded, names, { it.id }, { it.label }) { app, name -> app.copy(label = name) } }
    val favorites by home.favorites.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.settings_apps), onBack, stringResource(R.string.back)) {
        val shown = favorites.mapNotNull { id -> apps.firstOrNull { it.id == id } }
        if (shown.isNotEmpty()) {
            HomeApps(
                shown,
                onOrder = { order -> home.setFavorites(order.map { it.id } + (favorites - shown.map { it.id }.toSet())) },
                onRemove = { app -> home.setFavorites(favorites - app.id) },
            )
        }
        Note(stringResource(R.string.settings_apps_empty))
    }
}

private val HOME_APP_ROW = 64.dp

/**
 * The home screen's apps in their order. An app dragged by its handle moves through the list, and
 * the order is saved when it is dropped; the trash button takes an app off the home screen.
 */
@Composable
private fun HomeApps(apps: List<AppEntry>, onOrder: (List<AppEntry>) -> Unit, onRemove: (AppEntry) -> Unit) {
    var order by remember(apps) { mutableStateOf(apps) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val saveOrder by rememberUpdatedState(onOrder)
    val haptics = LocalHapticFeedback.current
    val rowHeight = with(LocalDensity.current) { HOME_APP_ROW.toPx() }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Card {
        for (app in order) {
            key(app.id) {
                val moving = app.id == dragged
                val lift by animateDpAsState(if (moving) 8.dp else 0.dp, label = "lift")
                val up = stringResource(R.string.move_up, app.label)
                val down = stringResource(R.string.move_down, app.label)
                Row(
                    Modifier
                        .zIndex(if (moving) 1f else 0f)
                        .graphicsLayer { translationY = if (moving) offset else 0f }
                        .shadow(lift, RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .fillMaxWidth()
                        .height(HOME_APP_ROW)
                        .padding(start = 20.dp, end = 4.dp)
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(up) { saveOrder(moveItem(order, app, up = true)); true },
                                CustomAccessibilityAction(down) { saveOrder(moveItem(order, app, up = false)); true },
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(app.icon, contentDescription = null, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(
                        app.label,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton({ onRemove(app) }) {
                        Icon(MenuIcons.Delete, stringResource(R.string.remove_app, app.label), tint = muted)
                    }
                    Icon(
                        MenuIcons.DragHandle,
                        contentDescription = null,
                        tint = muted,
                        modifier = Modifier
                            .size(48.dp)
                            .pointerInput(app.id) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        dragged = app.id
                                        offset = 0f
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragEnd = {
                                        dragged = null
                                        offset = 0f
                                        saveOrder(order)
                                    },
                                    onDragCancel = {
                                        dragged = null
                                        offset = 0f
                                        order = apps
                                    },
                                ) { change, amount ->
                                    change.consume()
                                    offset += amount
                                    // Past half a row, the app trades places with its neighbor, and the
                                    // offset shifts by a row so it stays under the finger.
                                    val at = order.indexOfFirst { it.id == app.id }
                                    if (offset > rowHeight / 2 && at < order.lastIndex) {
                                        order = order.toMutableList().apply { add(at + 1, removeAt(at)) }
                                        offset -= rowHeight
                                    } else if (offset < -rowHeight / 2 && at > 0) {
                                        order = order.toMutableList().apply { add(at - 1, removeAt(at)) }
                                        offset += rowHeight
                                    }
                                }
                            }
                            .padding(12.dp),
                    )
                }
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
