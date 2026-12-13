package org.gzook.child

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import java.time.Instant
import java.time.ZoneId

/**
 * Tells the gzook launcher whether the phone is in a family, its mode and until when. Only apps
 * signed with gzook's key may read it. One row: `joined` (0 or 1), `mode` (`locked`, `unlocked` or
 * null before the first rules) and `until` (a Unix time in seconds, or null).
 *
 * [WEB_APPS] lists the web apps for the home screen: the mandatory ones for a child and the optional
 * ones the child added, one row each with `app`, `name` and `url`.
 */
class StateProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sortOrder: String?): Cursor {
        val store = context!!.app.store
        if (uri.path == WEB_APPS.path) {
            return MatrixCursor(arrayOf("app", "name", "url")).apply {
                for (app in appsForPhone(store.catalog.orEmpty(), store.chosenApps).filter { it.web }) {
                    addRow(arrayOf<Any?>(app.app, app.name, app.url))
                }
            }
        }
        val now = Instant.now()
        val timeline = store.rules?.let { Timeline(it, ZoneId.systemDefault()) }
        return MatrixCursor(arrayOf("joined", "mode", "until")).apply {
            addRow(arrayOf<Any?>(
                if (store.identity != null) 1 else 0,
                timeline?.mode(now)?.let { if (it == Mode.LOCKED) "locked" else "unlocked" },
                timeline?.nextChange(now)?.epochSecond,
            ))
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        val URI: Uri = Uri.parse("content://org.gzook.child.state/")
        val WEB_APPS: Uri = Uri.parse("content://org.gzook.child.state/webapps")

        /** Tells readers to read again, of the web apps too. */
        fun changed(context: Context) = context.contentResolver.notifyChange(URI, null)
    }
}
