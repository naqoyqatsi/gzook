package org.gzook.child

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Joins a family from adb: `am broadcast -n org.gzook.child/.JoinReceiver -e link <setup code>`. */
class JoinReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.app.join(intent.getStringExtra("link"))
    }
}
