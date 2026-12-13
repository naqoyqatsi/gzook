package org.gzook.ohanyan.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File

/** A value read from the device cache, with the time it was fetched (epoch millis). */
data class Cached<out T>(val data: T, val savedAt: Long)

@Serializable
private data class Entry(val savedAt: Long, val data: JsonElement)

/**
 * Last successful API responses, one Keystore-encrypted file per child and key
 * under filesDir/cache/<childId>/. An entry that cannot be read or decrypted
 * counts as missing.
 */
class ResponseCache(context: Context) {
    private val root = File(context.filesDir, "cache")
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun read(childId: String, key: String): Cached<JsonElement>? = withContext(Dispatchers.IO) {
        val file = file(childId, key)
        if (!file.exists()) return@withContext null
        runCatching { json.decodeFromString<Entry>(Crypto.decrypt(file.readText())) }
            .map { Cached(it.data, it.savedAt) }
            .getOrNull()
    }

    suspend fun write(childId: String, key: String, data: JsonElement) = withContext(Dispatchers.IO) {
        val file = file(childId, key)
        file.parentFile?.mkdirs()
        val encrypted = Crypto.encrypt(json.encodeToString(Entry(System.currentTimeMillis(), data)))
        // Write to a sibling and rename, so a crash mid-write leaves the previous entry intact.
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(encrypted)
        tmp.renameTo(file)
    }

    suspend fun clear(childId: String) = withContext(Dispatchers.IO) {
        File(root, childId).deleteRecursively()
    }

    private fun file(childId: String, key: String) = File(File(root, childId), "$key.json")
}
