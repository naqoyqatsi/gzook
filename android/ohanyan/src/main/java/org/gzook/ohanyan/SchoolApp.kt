package org.gzook.ohanyan

import android.app.Application
import org.gzook.ohanyan.data.ChildStore
import org.gzook.ohanyan.data.NotificationReads
import org.gzook.ohanyan.data.Repository
import org.gzook.ohanyan.data.ResponseCache
import org.gzook.ohanyan.data.net.RetrofitProvider
import org.gzook.ohanyan.data.settings.SettingsStore

/** Minimal service locator. */
class SchoolApp : Application() {
    lateinit var repository: Repository
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var notificationReads: NotificationReads
        private set

    override fun onCreate() {
        super.onCreate()
        repository = Repository(RetrofitProvider.create(), ChildStore(this), ResponseCache(this))
        settings = SettingsStore(this)
        notificationReads = NotificationReads(this)
    }
}
