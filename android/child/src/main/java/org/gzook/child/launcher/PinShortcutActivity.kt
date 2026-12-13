package org.gzook.child.launcher

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Bundle

/**
 * Accepts a shortcut an app asks to pin, such as a web app the child installs from Chrome. The app
 * has already asked the child, so it is pinned without asking again and shows in the app list.
 */
class PinShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = getSystemService(LauncherApps::class.java).getPinItemRequest(intent)
        if (request != null && request.isValid && request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            request.accept()
        }
        finish()
    }
}
