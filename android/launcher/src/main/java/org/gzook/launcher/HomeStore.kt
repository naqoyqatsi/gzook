package org.gzook.launcher

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The child's home screen choices, and how often each app was opened. */
class HomeStore(context: Context) {
    private val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    private val _favorites = MutableStateFlow(prefs.getString(FAVORITES, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty())

    /** Flattened component names, in home screen order. */
    val favorites: StateFlow<List<String>> = _favorites.asStateFlow()

    private val _timeFormat = MutableStateFlow(TimeFormat.entries.firstOrNull { it.name == prefs.getString(TIME_FORMAT, null) } ?: TimeFormat.SYSTEM)
    val timeFormat: StateFlow<TimeFormat> = _timeFormat.asStateFlow()

    private val _theme = MutableStateFlow(theme(prefs.getString(THEME, null)))
    val theme: StateFlow<LauncherTheme> = _theme.asStateFlow()

    private val _showIcons = MutableStateFlow(prefs.getBoolean(SHOW_ICONS, true))
    val showIcons: StateFlow<Boolean> = _showIcons.asStateFlow()

    private val _font = MutableStateFlow(LauncherFont.entries.firstOrNull { it.name == prefs.getString(FONT, null) } ?: LauncherFont.SYSTEM)
    val font: StateFlow<LauncherFont> = _font.asStateFlow()

    private val _textSize = MutableStateFlow(TextSize.entries.firstOrNull { it.name == prefs.getString(TEXT_SIZE, null) } ?: TextSize.NORMAL)
    val textSize: StateFlow<TextSize> = _textSize.asStateFlow()

    private val _iconPack = MutableStateFlow(prefs.getString(ICON_PACK, null))

    /** The package name of the icon pack, or null for the apps' own icons. */
    val iconPack: StateFlow<String?> = _iconPack.asStateFlow()

    private val _mostUsed = MutableStateFlow(prefs.getInt(MOST_USED, 10))

    /** How many of the most used apps the app list shows above the others. */
    val mostUsed: StateFlow<Int> = _mostUsed.asStateFlow()

    private val _launches = MutableStateFlow(
        prefs.getString(LAUNCHES, null).orEmpty().lines().mapNotNull { line ->
            val (id, count) = line.split('\t').takeIf { it.size == 2 } ?: return@mapNotNull null
            count.toIntOrNull()?.let { id to it }
        }.toMap(),
    )

    /** By flattened component name. */
    val launches: StateFlow<Map<String, Int>> = _launches.asStateFlow()

    fun setTheme(theme: LauncherTheme) {
        prefs.edit { putString(THEME, theme.id) }
        _theme.value = theme
    }

    fun setShowIcons(show: Boolean) {
        prefs.edit { putBoolean(SHOW_ICONS, show) }
        _showIcons.value = show
    }

    fun setFont(font: LauncherFont) {
        prefs.edit { putString(FONT, font.name) }
        _font.value = font
    }

    fun setTextSize(size: TextSize) {
        prefs.edit { putString(TEXT_SIZE, size.name) }
        _textSize.value = size
    }

    fun setIconPack(packageName: String?) {
        prefs.edit { putString(ICON_PACK, packageName) }
        _iconPack.value = packageName
    }

    fun setMostUsed(count: Int) {
        prefs.edit { putInt(MOST_USED, count) }
        _mostUsed.value = count
    }

    fun recordLaunch(id: String) {
        val launches = _launches.value + (id to (_launches.value[id] ?: 0) + 1)
        prefs.edit { putString(LAUNCHES, launches.entries.joinToString("\n") { "${it.key}\t${it.value}" }) }
        _launches.value = launches
    }

    fun setFavorites(favorites: List<String>) {
        prefs.edit { putString(FAVORITES, favorites.joinToString("\n")) }
        _favorites.value = favorites
    }

    fun setTimeFormat(format: TimeFormat) {
        prefs.edit { putString(TIME_FORMAT, format.name) }
        _timeFormat.value = format
    }

    private companion object {
        const val FAVORITES = "favorites"
        const val TIME_FORMAT = "time_format"
        const val THEME = "theme"
        const val SHOW_ICONS = "show_icons"
        const val MOST_USED = "most_used"
        const val ICON_PACK = "icon_pack"
        const val FONT = "font"
        const val TEXT_SIZE = "text_size"
        const val LAUNCHES = "launches"
    }
}
