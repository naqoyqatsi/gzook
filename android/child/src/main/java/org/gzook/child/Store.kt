package org.gzook.child

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** This phone's place in a family. */
@Serializable
data class Identity(val server: String, val deviceId: String)

/** What the phone remembers. Writes are on disk when they return. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("gzook", Context.MODE_PRIVATE)

    init {
        // The "messages" key is unused; this deletes what it holds.
        if (prefs.contains("messages")) prefs.edit(commit = true) { remove("messages") }
    }

    var identity: Identity?
        get() = read("identity")
        set(value) = write("identity", value)

    /** The rules the phone follows, also without a connection. */
    var rules: Rules?
        get() = read("rules")
        set(value) = write("rules", value)

    /** The setup code to join with. */
    var setupLink: String?
        get() = prefs.getString("setup_link", null)
        set(value) = prefs.edit(commit = true) { putString("setup_link", value) }

    /** The app list that the server has. */
    var reportedApps: List<InstalledApp>?
        get() = read("reported_apps")
        set(value) = write("reported_apps", value)

    /** What gzook told the child, newest first. */
    var updates: List<Update>?
        get() = read("updates")
        set(value) = write("updates", value)

    /** Who is in the family. */
    var family: Family?
        get() = read("family")
        set(value) = write("family", value)

    /** The child's requests as the server last gave them. */
    var asks: List<Ask>?
        get() = read("asks")
        set(value) = write("asks", value)

    /** The child's tasks, and those done today, as the server last gave them. */
    var tasks: TaskList?
        get() = read("tasks")
        set(value) = write("tasks", value)

    /** Tasks the child checked or unchecked that the server hasn't heard of yet. */
    var taskMarks: List<TaskDoneParams>?
        get() = read("task_marks")
        set(value) = write("task_marks", value)

    /** When the last check for updates succeeded, as a Unix time in seconds. */
    var lastUpdateCheck: Long?
        get() = read("last_update_check")
        set(value) = write("last_update_check", value)

    /** The apps gzook offered at the last check. */
    var catalog: List<CatalogApp>?
        get() = read("catalog")
        set(value) = write("catalog", value)

    /** The optional apps the child added to the phone. */
    var chosenApps: Set<String>
        get() = read("chosen_apps") ?: emptySet()
        set(value) = write("chosen_apps", value)

    /** The version code gzook last ran as. */
    var lastVersion: Long?
        get() = read("last_version")
        set(value) = write("last_version", value)

    private inline fun <reified T> read(key: String): T? =
        prefs.getString(key, null)?.let { json.decodeFromString<T>(it) }

    private inline fun <reified T> write(key: String, value: T?) =
        prefs.edit(commit = true) { putString(key, value?.let { json.encodeToString(it) }) }
}
