package org.gzook.child

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class InstallerTest {
    private val now = Instant.ofEpochSecond(1_800_000_000)

    @Test
    fun `an automatic check waits an hour`() {
        assertTrue(isCheckDue(null, now))
        assertFalse(isCheckDue(now.epochSecond - 59 * 60, now))
        assertTrue(isCheckDue(now.epochSecond - 60 * 60, now))
        assertTrue("the clock went back", isCheckDue(now.epochSecond + 600, now))
    }

    @Test
    fun `gzook installs itself last`() {
        fun release(app: String) = Release(app, 2, "1.0.1", "", 1, "")
        val order = installOrder(listOf(release("child"), release("launcher"), release("clock")), "org.gzook.child")
        assertEquals(listOf("launcher", "clock", "child"), order.map { it.app })
    }
}
