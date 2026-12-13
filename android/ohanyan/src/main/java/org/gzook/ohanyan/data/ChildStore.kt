package org.gzook.ohanyan.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.gzook.ohanyan.data.model.Child

/**
 * The parent's children, or the signed-in student's own account as the one
 * child, persisted as one Keystore-encrypted JSON blob.
 * A blob that can no longer be decrypted (e.g. the key was wiped) reads as an
 * empty list.
 */
class ChildStore(context: Context) {
    private val prefs = context.getSharedPreferences("children", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private val _children = MutableStateFlow(read())
    val children: StateFlow<List<Child>> = _children.asStateFlow()

    suspend fun update(transform: (List<Child>) -> List<Child>) = mutex.withLock {
        val next = transform(_children.value)
        withContext(Dispatchers.IO) {
            prefs.edit().putString(KEY, Crypto.encrypt(json.encodeToString(next))).commit()
        }
        _children.value = next
    }

    private fun read(): List<Child> {
        val blob = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<Child>>(Crypto.decrypt(blob)) }
            .getOrDefault(emptyList())
    }

    private companion object {
        const val KEY = "children"
    }
}
