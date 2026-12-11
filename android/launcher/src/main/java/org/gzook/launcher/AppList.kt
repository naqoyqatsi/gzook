package org.gzook.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** An app on the home screen or in the list. [suspended] means gzook has locked it for now. */
data class AppEntry(val label: String, val component: ComponentName, val suspended: Boolean, val icon: ImageBitmap) {
    val id: String get() = component.flattenToString()
}

/**
 * The apps with an icon, as a home screen shows them. Apps that gzook blocks are hidden by Android.
 * Icons come from the icon pack [iconPack] names, or from the apps themselves when it is null.
 */
class AppList(private val context: Context, private val iconPack: Flow<String?>) {
    val iconPacks = IconPacks(context)
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val user: UserHandle = Process.myUserHandle()
    private val density = context.resources.displayMetrics.densityDpi
    private val iconPx = (40 * context.resources.displayMetrics.density).toInt()

    /**
     * Emits the list now and again whenever an app is installed, removed, changed, locked or opened,
     * or the icon pack changes.
     */
    fun apps(): Flow<List<AppEntry>> = callbackFlow {
        trySend(Unit)
        fun changed(vararg packageNames: String) {
            packageNames.forEach(iconPacks::forget)
            trySend(Unit)
        }
        val callback = object : LauncherApps.Callback() {
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = changed(*packageNames)
            override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = changed(*packageNames)
            override fun onPackagesSuspended(packageNames: Array<String>, user: UserHandle) { trySend(Unit) }
            override fun onPackagesUnsuspended(packageNames: Array<String>, user: UserHandle) { trySend(Unit) }
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        awaitClose { launcherApps.unregisterCallback(callback) }
    }
        .combine(iconPack) { _, pack -> pack }
        .conflate()
        .map { load(it) }
        .flowOn(Dispatchers.Default)

    /** Opens the app. Returns false if it can't be opened, such as when it was just uninstalled. */
    fun launch(entry: AppEntry): Boolean =
        try {
            launcherApps.startMainActivity(entry.component, user, null, null)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }

    private fun load(iconPack: String?): List<AppEntry> {
        val collator = Collator.getInstance()
        val pack = iconPack?.let(iconPacks::icons)
        return launcherApps.getActivityList(null, user)
            .filter { it.applicationInfo.packageName != context.packageName }
            .map {
                AppEntry(
                    it.label.toString(),
                    it.componentName,
                    it.applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED != 0,
                    (pack?.icon(it.componentName, it.getIcon(density), density, iconPx) ?: it.getIcon(density).toBitmap(iconPx, iconPx)).asImageBitmap(),
                )
            }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }
}
