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

/** A web app that gzook puts on the home screen. */
data class WebApp(val app: String, val name: String, val url: String)

private const val TAG = "gzook.launcher"
val CHILD_STATE_URI: Uri = Uri.parse("content://org.gzook.child.state/")
private val WEB_APPS: Uri = Uri.parse("content://org.gzook.child.state/webapps")

/** Emits gzook's state now and whenever it changes. Null if gzook isn't installed or won't answer. */
fun childState(resolver: ContentResolver): Flow<ChildState?> = callbackFlow {
    trySend(Unit)
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            trySend(Unit)
        }
    }
    val watching = try {
        resolver.registerContentObserver(CHILD_STATE_URI, false, observer)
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

/** The web apps gzook puts on the home screen. Empty if gzook isn't installed or won't answer. */
fun readWebApps(resolver: ContentResolver): List<WebApp> = try {
    resolver.query(WEB_APPS, null, null, null, null)?.use { rows ->
        // A gzook without web apps answers with its state row.
        if (rows.getColumnIndex("url") < 0) return@use null
        buildList<WebApp> {
            while (rows.moveToNext()) add(WebApp(rows.getString(0), rows.getString(1), rows.getString(2)))
        }
    }.orEmpty()
} catch (e: SecurityException) {
    Log.w(TAG, "Can't read gzook's web apps: ${e.message}")
    emptyList()
}

fun readChildState(resolver: ContentResolver): ChildState? = try {
    resolver.query(CHILD_STATE_URI, null, null, null, null)?.use { row ->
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
