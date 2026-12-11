package org.gzook.child

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Checks for updates from adb, like the button does: `am broadcast -n org.gzook.child/.UpdateReceiver`. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.app.installer.check(manual = true)
    }
}
