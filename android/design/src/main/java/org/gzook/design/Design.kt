package org.gzook.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** gzook's colors, as on gzook.am: yellow for open time, blue for locked time. */
object GzookColors {
    val Day = Color(0xFFFFCB45)
    val DayPale = Color(0xFFFFEAA8)
    val Night = Color(0xFF39348A)
    val NightPale = Color(0xFF6F69CF)
    val Ink = Color(0xFF1D1A3B)
}

private val light = lightColorScheme(
    primary = GzookColors.Night, onPrimary = Color.White,
    secondary = GzookColors.Day, onSecondary = GzookColors.Ink,
    background = Color(0xFFEEF0F8), onBackground = GzookColors.Ink,
    surface = Color.White, onSurface = GzookColors.Ink,
    surfaceVariant = Color(0xFFE0DFF7), onSurfaceVariant = Color(0xFF5D5A80),
    outline = Color(0xFFE0E1EE),
)

private val dark = darkColorScheme(
    primary = Color(0xFFB4AFF7), onPrimary = Color(0xFF1A1745),
    secondary = Color(0xFFF4BE38), onSecondary = GzookColors.Ink,
    background = Color(0xFF100E26), onBackground = Color(0xFFEEEDFB),
    surface = Color(0xFF1D1A3F), onSurface = Color(0xFFEEEDFB),
    surfaceVariant = Color(0xFF312D68), onSurfaceVariant = Color(0xFFAEABD3),
    outline = Color(0xFF2F2B5C),
)

private val type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
    )
}

/** gzook's colors, light or dark as the system is. */
@Composable
fun GzookTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, typography = type, content = content)
}

/** Back, as on Android's own top bars. */
private val ArrowBack: ImageVector = ImageVector.Builder("ArrowBack", 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(20f, 11f)
        horizontalLineTo(7.83f)
        lineToRelative(5.59f, -5.59f)
        lineTo(12f, 4f)
        lineToRelative(-8f, 8f)
        lineToRelative(8f, 8f)
        lineToRelative(1.41f, -1.41f)
        lineTo(7.83f, 13f)
        horizontalLineTo(20f)
        close()
    }
}.build()

/**
 * A full screen with a large title that shrinks into the top bar as the content scrolls, a back
 * arrow if [onBack] is set, [actions] at the end of the bar, and scrolling content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
    title: String,
    onBack: (() -> Unit)?,
    backLabel: String = "Back",
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    onBack?.let { BackHandler(onBack = it) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val background = MaterialTheme.colorScheme.background
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        containerColor = background,
        topBar = {
            LargeTopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(ArrowBack, contentDescription = backLabel) }
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background, scrolledContainerColor = MaterialTheme.colorScheme.surface),
                scrollBehavior = scroll,
            )
        },
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .consumeWindowInsets(inner)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            content = content,
        )
    }
}

/** A heading above a group of rows, as in Android's settings. */
@Composable
fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp)
            .semantics { heading() },
    )
}

/** Rows on a raised card, like the cards on gzook.am. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 4.dp),
        content = content,
    )
}

/** A large colored panel: gzook's yellow while the phone is open, blue while it is locked. */
@Composable
fun ModePanel(title: String, body: String?, locked: Boolean?, modifier: Modifier = Modifier) {
    val (background, text) = when (locked) {
        false -> GzookColors.Day to GzookColors.Ink
        true -> GzookColors.Night to Color.White
        null -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(background)
            .padding(horizontal = 20.dp, vertical = 22.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), color = text)
        body?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = text.copy(alpha = 0.8f), modifier = Modifier.padding(top = 6.dp)) }
    }
}

/** One line of a list: something at the start, a title, an optional second line and something at the end. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick ?: {})
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let {
            Box { it() }
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.let {
            Spacer(Modifier.width(12.dp))
            Box { it() }
        }
    }
}

/**
 * A row that shows a setting's [value] and opens a dialog to choose another of [options], like
 * Android's list preferences. [option] draws a choice in the dialog, so it can show what it looks like.
 */
@Composable
fun <T> ChoiceRow(
    title: String,
    value: String,
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    option: @Composable (T) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    ListRow(title, value, onClick = { open = true })
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (o in options) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(selected = o == selected, role = Role.RadioButton) {
                                    onSelect(o)
                                    open = false
                                },
                        ) {
                            RadioButton(selected = o == selected, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
                            Box(Modifier.padding(start = 8.dp)) { option(o) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Text in a list that isn't a row, such as an explanation. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

/** A large statement at the top of a screen, such as the phone's mode. */
@Composable
fun Lead(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Normal),
        modifier = modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}
