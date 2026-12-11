package org.gzook.launcher

import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

/** The fonts the home screen and the app list can use. DM Sans, Manrope and Space Grotesk are bundled (SIL OFL 1.1). */
enum class LauncherFont(@param:StringRes val label: Int, val family: FontFamily) {
    SYSTEM(R.string.font_system, FontFamily.Default),
    DM_SANS(R.string.font_dm_sans, FontFamily(Font(R.font.dm_sans))),
    MANROPE(R.string.font_manrope, FontFamily(Font(R.font.manrope))),
    SPACE_GROTESK(R.string.font_space_grotesk, FontFamily(Font(R.font.space_grotesk))),
    CONDENSED(R.string.font_condensed, FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))),
    SERIF(R.string.font_serif, FontFamily.Serif),
    MONO(R.string.font_mono, FontFamily.Monospace),
}

/** How large the text on the home screen and in the app list is, as a factor of the normal size. */
enum class TextSize(@param:StringRes val label: Int, val scale: Float) {
    SMALL(R.string.size_small, 0.85f),
    NORMAL(R.string.size_normal, 1f),
    LARGE(R.string.size_large, 1.15f),
    LARGEST(R.string.size_largest, 1.3f),
}
