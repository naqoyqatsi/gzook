package org.gzook.launcher

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant

/** What gzook says about the phone. [locked] is null before the first rules, [until] if the mode never ends. */
data class ChildState(val joined: Boolean, val locked: Boolean?, val until: Instant?)

private const val TAG = "gzook.launcher"
private val URI: Uri = Uri.parse("content://org.gzook.child.state/")

/** Emits gzook's state now and whenever it changes. Null if gzook isn't installed or won't answer. */
fun childState(resolver: ContentResolver): Flow<ChildState?> = callbackFlow {
    trySend(Unit)
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            trySend(Unit)
        }
    }
    val watching = try {
        resolver.registerContentObserver(URI, false, observer)
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "Can't watch gzook: ${e.message}")
        false
    }
    awaitClose { if (watching) resolver.unregisterContentObserver(observer) }
}
    .conflate()
    .map { readChildState(resolver) }
    .flowOn(Dispatchers.IO)

fun readChildState(resolver: ContentResolver): ChildState? = try {
    resolver.query(URI, null, null, null, null)?.use { row ->
        if (!row.moveToFirst()) return@use null
        ChildState(
            joined = row.getInt(0) == 1,
            locked = if (row.isNull(1)) null else row.getString(1) == "locked",
            until = if (row.isNull(2)) null else Instant.ofEpochSecond(row.getLong(2)),
        )
    }
} catch (e: SecurityException) {
    Log.w(TAG, "Can't read gzook: ${e.message}")
    null
}
