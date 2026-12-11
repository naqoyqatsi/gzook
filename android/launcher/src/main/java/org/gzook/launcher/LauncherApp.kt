package org.gzook.launcher

import android.app.Application
import android.content.Context

class LauncherApp : Application() {
    val home by lazy { HomeStore(this) }
    val appList by lazy { AppList(this, home.iconPack) }
}

val Context.launcher: LauncherApp get() = applicationContext as LauncherApp
