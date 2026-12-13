package org.gzook.ohanyan.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppTheme(val code: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
    Solarized("solarized"),
}

/** App preferences: the theme, which defaults to following the system. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(
        AppTheme.entries.find { it.code == prefs.getString(KEY_THEME, null) } ?: AppTheme.System
    )
    val theme: StateFlow<AppTheme> = _theme.asStateFlow()

    fun setTheme(theme: AppTheme) {
        prefs.edit().putString(KEY_THEME, theme.code).apply()
        _theme.value = theme
    }

    private companion object {
        const val KEY_THEME = "theme"
    }
}
