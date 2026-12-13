package org.gzook.child.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconPacksTest {
    @Test
    fun components() {
        assertEquals("com.android.chrome/com.google.android.apps.chrome.Main", parseComponent("ComponentInfo{com.android.chrome/com.google.android.apps.chrome.Main}"))
        assertEquals("org.example/org.example.Main", parseComponent("ComponentInfo{org.example/.Main}"))
        assertEquals("org.example/org.example.Main", parseComponent(" ComponentInfo{org.example/org.example.Main} "))
        assertNull(parseComponent("ComponentInfo{org.example}"))
        assertNull(parseComponent("ComponentInfo{/.Main}"))
        assertNull(parseComponent("ComponentInfo{org.example/}"))
        assertNull(parseComponent(":BROWSER"))
    }
}
