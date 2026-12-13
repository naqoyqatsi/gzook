package org.gzook.ohanyan.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.gzook.ohanyan.data.settings.AppTheme

/*
 * Light and Dark: one ink-blue accent on warm neutral greys. Solarized: Ethan
 * Schoonover's light palette (base3 paper, base02 ink, blue accent). Cards sit
 * on surfaceContainerLow with a hairline outlineVariant border, no elevation.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF1F3A57),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1E8F0),
    onPrimaryContainer = Color(0xFF14273B),
    secondary = Color(0xFF55606C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9ECEF),
    onSecondaryContainer = Color(0xFF1B2027),
    background = Color(0xFFF6F6F3),
    onBackground = Color(0xFF15181C),
    surface = Color(0xFFF6F6F3),
    onSurface = Color(0xFF15181C),
    surfaceVariant = Color(0xFFECECE8),
    onSurfaceVariant = Color(0xFF666B72),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF0F0EC),
    surfaceContainerHigh = Color(0xFFEAEAE5),
    surfaceContainerHighest = Color(0xFFE3E3DE),
    outline = Color(0xFFB6B9BD),
    outlineVariant = Color(0xFFE4E4DF),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB3C7DE),
    onPrimary = Color(0xFF102336),
    primaryContainer = Color(0xFF26394E),
    onPrimaryContainer = Color(0xFFDCE6F1),
    secondary = Color(0xFFB9C1CA),
    onSecondary = Color(0xFF20262D),
    secondaryContainer = Color(0xFF2A3037),
    onSecondaryContainer = Color(0xFFDDE2E8),
    background = Color(0xFF101214),
    onBackground = Color(0xFFE5E6E8),
    surface = Color(0xFF101214),
    onSurface = Color(0xFFE5E6E8),
    surfaceVariant = Color(0xFF22262A),
    onSurfaceVariant = Color(0xFF9BA1A8),
    surfaceContainerLowest = Color(0xFF2B3035),
    surfaceContainerLow = Color(0xFF171A1D),
    surfaceContainer = Color(0xFF1B1E22),
    surfaceContainerHigh = Color(0xFF212529),
    surfaceContainerHighest = Color(0xFF2A2E33),
    outline = Color(0xFF4B5056),
    outlineVariant = Color(0xFF262A2F),
    error = Color(0xFFF2B8B5),
)

private val SolarizedColors = lightColorScheme(
    // Solarized blue #268BD2 darkened so white text on it stays legible.
    primary = Color(0xFF1F6FA8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE9F2),
    onPrimaryContainer = Color(0xFF0E3A5A),
    secondary = Color(0xFF2AA198),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3EEE6),
    onSecondaryContainer = Color(0xFF073642),
    background = Color(0xFFFDF6E3),
    onBackground = Color(0xFF073642),
    surface = Color(0xFFFDF6E3),
    onSurface = Color(0xFF073642),
    surfaceVariant = Color(0xFFEEE8D5),
    onSurfaceVariant = Color(0xFF586E75),
    surfaceContainerLowest = Color(0xFFFFFBEF),
    surfaceContainerLow = Color(0xFFFFFBEF),
    surfaceContainer = Color(0xFFF5EFDC),
    surfaceContainerHigh = Color(0xFFEEE8D5),
    surfaceContainerHighest = Color(0xFFE6DFC8),
    outline = Color(0xFF93A1A1),
    outlineVariant = Color(0xFFE6DFC8),
    error = Color(0xFFDC322F),
)

private val Base = Typography()

private val AppTypography = Typography(
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 28.sp),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = Base.bodyLarge.copy(letterSpacing = 0.sp),
    bodyMedium = Base.bodyMedium.copy(letterSpacing = 0.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    labelMedium = Base.labelMedium.copy(letterSpacing = 0.2.sp),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

/** Whether [theme] renders dark, resolving [AppTheme.System] from the device setting. */
@Composable
fun AppTheme.isDark(): Boolean = when (this) {
    AppTheme.System -> isSystemInDarkTheme()
    AppTheme.Dark -> true
    AppTheme.Light, AppTheme.Solarized -> false
}

/** Colors of [theme]; System follows the device's dark mode. */
@Composable
fun AppTheme.colorScheme(): ColorScheme = when (this) {
    AppTheme.System -> if (isSystemInDarkTheme()) DarkColors else LightColors
    AppTheme.Light -> LightColors
    AppTheme.Dark -> DarkColors
    AppTheme.Solarized -> SolarizedColors
}

@Composable
fun OhanyanTheme(
    theme: AppTheme = AppTheme.System,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = theme.colorScheme(),
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
