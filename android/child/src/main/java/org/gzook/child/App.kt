package org.gzook.child

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class App : Application() {
    val store by lazy { Store(this) }
    val apps by lazy { Apps(this) }
    val enforcer by lazy { Enforcer(this, store, apps) }
    val installer by lazy { Installer(this) }
    val messages by lazy { MessageLog(store) }
    val connection by lazy { Connection(this, store, apps, enforcer, installer) }
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        watchApps()
        worker.execute {
            Restrictions.apply(this)
            enforcer.apply()
            ConnectionService.start(this)
        }
    }

    /** Runs [task] on the thread that applies the rules. */
    fun background(task: () -> Unit) = worker.execute(task)

    /** Joins a family with a setup code, such as the one from the setup wizard. */
    fun join(link: String?) {
        if (link == null || SetupCode.parse(link) == null) return
        store.setupLink = link
        ConnectionService.start(this)
        connection.sync()
    }

    /** Applies the rules to new apps, locks in new gzook apps and tells the parents about the apps. */
    private fun watchApps() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                worker.execute {
                    Restrictions.apply(this@App)
                    enforcer.apply()
                    if (apps.list() != store.reportedApps) connection.sync()
                }
            }
        }
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, receiver, changes, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}

val Context.app: App get() = applicationContext as App
