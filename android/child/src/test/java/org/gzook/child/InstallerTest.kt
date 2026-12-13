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

    @Test
    fun `the phone gets the mandatory apps for a child and the chosen optional ones`() {
        fun app(id: String, audience: String, install: String?, kind: String = "web") =
            CatalogApp(id, id, "", audience, install, kind, "https://$id.example/")
        val apps = listOf(
            app("launcher", "child", "mandatory", "android"),
            app("parent", "parent", null),
            app("ohanyan-student", "child", "optional"),
            app("clock", "both", "optional"),
            app("notes", "both", "mandatory"),
        )
        assertEquals(listOf("launcher", "notes"), appsForPhone(apps, emptySet()).map { it.app })
        assertEquals(listOf("launcher", "ohanyan-student", "notes"), appsForPhone(apps, setOf("ohanyan-student", "parent")).map { it.app })
    }

    @Test
    fun `only an Android app has a release`() {
        val android = CatalogApp("launcher", "gzook launcher", "", "child", "mandatory", "android", "u", 5, "1.0.4", "ab", 10)
        assertEquals(Release("launcher", 5, "1.0.4", "ab", 10, "u"), android.release)
        assertEquals(null, android.copy(kind = "web").release)
    }
}
