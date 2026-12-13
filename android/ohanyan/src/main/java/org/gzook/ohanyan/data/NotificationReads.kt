package org.gzook.ohanyan.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which notifications the parent or the student has opened on this device, by
 * [org.gzook.ohanyan.data.model.ChildNotification.key].
 * A bare content key also counts, for every child's copy of that notice.
 * The portal's own read flag belongs to the child's account, so it is not used.
 */
class NotificationReads(context: Context) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    private val _read = MutableStateFlow(load())
    val read: StateFlow<Set<String>> = _read.asStateFlow()

    /** False until the first list of notifications has been seen. */
    val seeded: Boolean get() = prefs.contains(KEY)

    fun markRead(keys: Collection<String>) {
        if (keys.isEmpty() && seeded) return
        val next = LinkedHashSet(_read.value).apply { addAll(keys) }
        // Oldest keys go first: they belong to notifications long gone from the portal.
        val kept = next.toList().takeLast(LIMIT)
        prefs.edit().putString(KEY, kept.joinToString(",")).apply()
        _read.value = LinkedHashSet(kept)
    }

    /** Forgets every read mark, as before the first list was seen. */
    fun clear() {
        prefs.edit().remove(KEY).apply()
        _read.value = emptySet()
    }

    private fun load(): Set<String> =
        prefs.getString(KEY, null)?.split(',')?.filterTo(LinkedHashSet()) { it.isNotEmpty() } ?: emptySet()

    private companion object {
        const val KEY = "read"
        const val LIMIT = 500
    }
}
