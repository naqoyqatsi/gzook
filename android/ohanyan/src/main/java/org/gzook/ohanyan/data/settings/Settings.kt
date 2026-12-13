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

/**
 * App preferences. The theme defaults to following the system, and the app
 * opens on the children list unless a child is chosen.
 */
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

    /** ID of the child whose screen the app opens on, or null for the children list. */
    private val _startChild = MutableStateFlow(prefs.getString(KEY_START_CHILD, null))
    val startChild: StateFlow<String?> = _startChild.asStateFlow()

    fun setStartChild(childId: String?) {
        prefs.edit().apply {
            if (childId == null) remove(KEY_START_CHILD) else putString(KEY_START_CHILD, childId)
        }.apply()
        _startChild.value = childId
    }

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_START_CHILD = "start_child"
    }
}
