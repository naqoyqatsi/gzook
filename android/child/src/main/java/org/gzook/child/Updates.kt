package org.gzook.child

import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/** News that gzook installed or updated an app. [time] is a Unix time in seconds. */
@Serializable
data class Update(val time: Long, val title: String, val text: String)

/**
 * The updates of the last hour, newest first, for the notification that lists them. They are
 * stored, because gzook starts again after updating itself.
 */
class UpdateLog(private val store: Store) {
    @Synchronized
    fun add(title: String, text: String, now: Instant = Instant.now()): List<Update> {
        val updates = recent(listOf(Update(now.epochSecond, title, text)) + store.updates.orEmpty(), now)
        store.updates = updates
        return updates
    }

    companion object {
        val RECENT: Duration = Duration.ofHours(1)

        /** [list] without updates older than [RECENT], newest first. */
        fun recent(list: List<Update>, now: Instant): List<Update> {
            val oldest = now.minus(RECENT).epochSecond
            return list.filter { it.time >= oldest }.sortedByDescending { it.time }
        }
    }
}
