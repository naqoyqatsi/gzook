package org.gzook.child

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/** Something gzook told the child. [time] is a Unix time in seconds. [update] marks news of an installed app. */
@Serializable
data class Message(val time: Long, val title: String, val text: String, val update: Boolean = false)

/** The messages of the last 7 days, newest first, for the Messages screen. */
class MessageLog(private val store: Store) {
    private val _messages = MutableStateFlow(keep(store.messages.orEmpty(), Instant.now()))
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    @Synchronized
    fun add(title: String, text: String, update: Boolean = false) {
        val now = Instant.now()
        save(keep(listOf(Message(now.epochSecond, title, text, update)) + _messages.value, now))
    }

    /** News of installed apps from the last hour, newest first. */
    fun recentUpdates(now: Instant = Instant.now()): List<Message> =
        _messages.value.filter { it.update && it.time >= now.minus(RECENT).epochSecond }

    @Synchronized
    fun clear() = save(emptyList())

    private fun save(list: List<Message>) {
        store.messages = list
        _messages.value = list
    }

    companion object {
        val KEPT: Duration = Duration.ofDays(7)
        private val RECENT: Duration = Duration.ofHours(1)
        const val MAX = 200

        /** [list] without messages older than [KEPT], newest first and at most [MAX]. */
        fun keep(list: List<Message>, now: Instant): List<Message> {
            val oldest = now.minus(KEPT).epochSecond
            return list.filter { it.time >= oldest }.sortedByDescending { it.time }.take(MAX)
        }
    }
}
