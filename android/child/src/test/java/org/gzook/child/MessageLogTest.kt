package org.gzook.child

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class MessageLogTest {
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private fun message(secondsAgo: Long) = Message(now.epochSecond - secondsAgo, "t$secondsAgo", "")

    @Test
    fun `newest first, and nothing older than 7 days`() {
        val week = 7 * 24 * 3600L
        val kept = MessageLog.keep(listOf(message(60), message(week + 1), message(5), message(week)), now)
        assertEquals(listOf(message(5), message(60), message(week)), kept)
    }

    @Test
    fun `at most 200`() {
        val kept = MessageLog.keep((0L until 250).map(::message), now)
        assertEquals(MessageLog.MAX, kept.size)
        assertEquals(message(0), kept.first())
    }
}
