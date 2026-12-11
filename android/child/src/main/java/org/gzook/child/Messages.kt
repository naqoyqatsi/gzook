package org.gzook.child

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/** Something gzook told the child. [time] is a Unix time in seconds. */
@Serializable
data class Message(val time: Long, val title: String, val text: String)

/** The messages of the last 7 days, newest first, for the Messages screen. */
class MessageLog(private val store: Store) {
    private val _messages = MutableStateFlow(keep(store.messages.orEmpty(), Instant.now()))
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    @Synchronized
    fun add(title: String, text: String) {
        val now = Instant.now()
        save(keep(listOf(Message(now.epochSecond, title, text)) + _messages.value, now))
    }

    @Synchronized
    fun clear() = save(emptyList())

    private fun save(list: List<Message>) {
        store.messages = list
        _messages.value = list
    }

    companion object {
        val KEPT: Duration = Duration.ofDays(7)
        const val MAX = 200

        /** [list] without messages older than [KEPT], newest first and at most [MAX]. */
        fun keep(list: List<Message>, now: Instant): List<Message> {
            val oldest = now.minus(KEPT).epochSecond
            return list.filter { it.time >= oldest }.sortedByDescending { it.time }.take(MAX)
        }
    }
}
