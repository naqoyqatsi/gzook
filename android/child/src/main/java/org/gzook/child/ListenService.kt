package org.gzook.child

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Shows who is listening, and keeps the microphone allowed while gzook isn't on screen. */
class ListenService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val by = intent?.getStringExtra(EXTRA_BY).orEmpty()
        val shown = try {
            ServiceCompat.startForeground(
                this, Notifications.LISTEN_ID, Notifications.listening(this, by),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
            true
        } catch (e: RuntimeException) {
            // Android refuses a microphone service in some states, such as before the first unlock.
            Log.w("gzook.listening", "Could not show the listening notification", e)
            false
        }
        app.listening.shown(shown)
        if (!shown) stopSelf()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_BY = "by"

        fun start(context: Context, by: String) =
            ContextCompat.startForegroundService(context, Intent(context, ListenService::class.java).putExtra(EXTRA_BY, by))

        fun stop(context: Context) = context.stopService(Intent(context, ListenService::class.java))
    }
}
