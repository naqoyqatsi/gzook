package org.gzook.child.launcher

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import org.gzook.child.R

/**
 * The colors of the home screen: a top panel with the clock, torn off above a bottom panel with the
 * apps. [lockedTop] replaces [top] while the phone is locked. [wallpaper] shows the phone's
 * wallpaper instead of the two panels.
 */
data class LauncherTheme(
    val id: String,
    @param:StringRes val name: Int,
    val top: Color,
    val onTop: Color,
    val bottom: Color,
    val onBottom: Color,
    val accent: Color,
    val lockedTop: Pair<Color, Color>? = null,
    val wallpaper: Boolean = false,
) {
    fun top(locked: Boolean): Pair<Color, Color> = if (locked) lockedTop ?: (top to onTop) else top to onTop
}

private val ink = Color(0xFF1D1A3B)

val themes = listOf(
    LauncherTheme(
        "gzook", R.string.theme_gzook,
        top = Color(0xFFFFCB45), onTop = ink,
        bottom = Color(0xFFEEF0F8), onBottom = ink, accent = Color(0xFF39348A),
        lockedTop = Color(0xFF39348A) to Color.White,
    ),
    LauncherTheme(
        "night", R.string.theme_night,
        top = Color(0xFF39348A), onTop = Color.White,
        bottom = Color(0xFF100E26), onBottom = Color(0xFFEEEDFB), accent = Color(0xFFFFCB45),
    ),
    LauncherTheme(
        "paper", R.string.theme_paper,
        top = Color(0xFFE5652E), onTop = Color(0xFFFFF4E6),
        bottom = Color(0xFFEAD7B7), onBottom = Color(0xFF3A2618), accent = Color(0xFFC24E1C),
    ),
    LauncherTheme(
        "sage", R.string.theme_sage,
        top = Color(0xFF4F6B57), onTop = Color(0xFFF2EFE6),
        bottom = Color(0xFFE8E3D5), onBottom = Color(0xFF26332A), accent = Color(0xFF4F6B57),
    ),
    LauncherTheme(
        "graphite", R.string.theme_graphite,
        top = Color(0xFF232326), onTop = Color(0xFFF4F4F2),
        bottom = Color(0xFFF1F1EE), onBottom = Color(0xFF1B1B1D), accent = Color(0xFF232326),
    ),
    LauncherTheme(
        "wallpaper", R.string.theme_wallpaper,
        top = Color.Transparent, onTop = Color.White,
        bottom = Color(0xFF16151C), onBottom = Color(0xFFF1F0F5), accent = Color(0xFFFFCB45),
        wallpaper = true,
    ),
)

fun theme(id: String?): LauncherTheme = themes.firstOrNull { it.id == id } ?: themes.first()

/** Whether dark text and system bar icons are needed on [color]. */
fun isLight(color: Color): Boolean = 0.299 * color.red + 0.587 * color.green + 0.114 * color.blue > 0.6
