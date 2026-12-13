package org.gzook.child.launcher

import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.annotation.StringRes
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import org.gzook.child.R

/**
 * The fonts the home screen and the app list can use. All but the system's are bundled under the
 * SIL Open Font License 1.1; FONTS.md lists their authors.
 */
enum class LauncherFont(@param:StringRes val label: Int, val family: FontFamily) {
    SYSTEM(R.string.font_system, FontFamily.Default),
    COMIC_NEUE(R.string.font_comic_neue, FontFamily(Font(R.font.comic_neue), Font(R.font.comic_neue_bold, FontWeight.Bold))),
    FREDOKA(R.string.font_fredoka, variable(R.font.fredoka, 300..700)),
    BALOO(R.string.font_baloo, variable(R.font.baloo_2, 400..800)),
    PATRICK_HAND(R.string.font_patrick_hand, FontFamily(Font(R.font.patrick_hand))),
    CAVEAT(R.string.font_caveat, variable(R.font.caveat, 400..700)),
    INDIE_FLOWER(R.string.font_indie_flower, FontFamily(Font(R.font.indie_flower))),
    BANGERS(R.string.font_bangers, FontFamily(Font(R.font.bangers))),
    PACIFICO(R.string.font_pacifico, FontFamily(Font(R.font.pacifico))),
    LOBSTER(R.string.font_lobster, FontFamily(Font(R.font.lobster))),
    PRESS_START(R.string.font_press_start, FontFamily(Font(R.font.press_start_2p))),
    VT323(R.string.font_vt323, FontFamily(Font(R.font.vt323))),
    DM_SANS(R.string.font_dm_sans, FontFamily(Font(R.font.dm_sans))),
    MANROPE(R.string.font_manrope, FontFamily(Font(R.font.manrope))),
    SPACE_GROTESK(R.string.font_space_grotesk, FontFamily(Font(R.font.space_grotesk))),
    CONDENSED(R.string.font_condensed, FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))),
    SERIF(R.string.font_serif, FontFamily.Serif),
    MONO(R.string.font_mono, FontFamily.Monospace),
}

/**
 * A variable font as one family with a face for each hundred of [weights]. A weight outside the
 * range, such as the clock's Black, gets the nearest face the font has.
 */
@OptIn(ExperimentalTextApi::class)
private fun variable(@FontRes font: Int, weights: IntRange): FontFamily =
    FontFamily((weights step 100).map { w -> Font(font, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) })

/** How large the text on the home screen and in the app list is, as a factor of the normal size. */
enum class TextSize(@param:StringRes val label: Int, val scale: Float) {
    SMALL(R.string.size_small, 0.85f),
    NORMAL(R.string.size_normal, 1f),
    LARGE(R.string.size_large, 1.15f),
    LARGEST(R.string.size_largest, 1.3f),
}
