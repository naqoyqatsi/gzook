package org.gzook.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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

/** A full screen with a title, a back link if [onBack] is set, and scrolling content. */
@Composable
fun Screen(title: String, onBack: (() -> Unit)?, backLabel: String = "Back", content: @Composable ColumnScope.() -> Unit) {
    onBack?.let { BackHandler(onBack = it) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Column(Modifier.padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)) {
                if (onBack != null) TextButton(onClick = onBack) { Text("‹ $backLabel") } else Spacer(Modifier.heightIn(min = 48.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp).semantics { heading() },
                )
            }
            content()
        }
    }
}

/** A small heading above a group of rows. */
@Composable
fun Section(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp)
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

/** One line of a list: a title, an optional second line and something at the end. */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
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
