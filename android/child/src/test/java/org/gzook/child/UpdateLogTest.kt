package org.gzook.child

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class UpdateLogTest {
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private fun update(secondsAgo: Long) = Update(now.epochSecond - secondsAgo, "t$secondsAgo", "")

    @Test
    fun `newest first, and nothing older than an hour`() {
        val recent = UpdateLog.recent(listOf(update(60), update(3601), update(5), update(3600)), now)
        assertEquals(listOf(update(5), update(60), update(3600)), recent)
    }
}
