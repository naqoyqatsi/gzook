package org.gzook.child

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps gzook running and connected, and shows the phone's mode in a notification. */
class ConnectionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        ServiceCompat.startForeground(
            this, Notifications.PLAN_ID, Notifications.plan(this, app.enforcer.plan.value),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        Alarms.setSync(this)
        scope.launch {
            app.connection.run()
            stopSelf()
        }
        scope.launch { app.enforcer.plan.collect { Notifications.showPlan(this@ConnectionService, it) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        /** Starts the service if the phone is in a family or about to join one. Safe to call repeatedly. */
        fun start(context: Context) {
            val store = context.app.store
            if (store.identity == null && store.setupLink == null) return
            ContextCompat.startForegroundService(context, Intent(context, ConnectionService::class.java))
        }
    }
}
