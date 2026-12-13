package org.gzook.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import androidx.browser.customtabs.CustomTabsClient
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toBitmap
import org.gzook.design.GzookColors
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * An app on the home screen or in the list. [suspended] means gzook has locked it for now. A web app
 * has its address in [url] and opens in the browser that [component] names.
 */
data class AppEntry(val label: String, val component: ComponentName, val suspended: Boolean, val icon: ImageBitmap, val url: String? = null) {
    val id: String get() = url?.let { "web:$it" } ?: component.flattenToString()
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
    private val webAppOpener = WebAppOpener(context.applicationContext)

    /**
     * Emits the list now and again whenever an app is installed, removed, changed, locked or opened,
     * gzook's web apps change, or the icon pack changes.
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
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        val watching = try {
            context.contentResolver.registerContentObserver(CHILD_STATE_URI, true, observer)
            true
        } catch (_: SecurityException) {
            false
        }
        awaitClose {
            launcherApps.unregisterCallback(callback)
            if (watching) context.contentResolver.unregisterContentObserver(observer)
        }
    }
        .combine(iconPack) { _, pack -> pack }
        .conflate()
        .map { load(it) }
        .flowOn(Dispatchers.Default)

    /** Opens the app. Returns false if it can't be opened, such as when it was just uninstalled. */
    fun launch(entry: AppEntry): Boolean =
        try {
            if (entry.url != null) {
                webAppOpener.open(entry.url, entry.component.packageName)
            } else {
                launcherApps.startMainActivity(entry.component, user, null, null)
            }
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
            .plus(webApps())
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /** gzook's web apps, which open full screen in the browser. None without a browser. */
    private fun webApps(): List<AppEntry> {
        val apps = readWebApps(context.contentResolver)
        if (apps.isEmpty()) return emptyList()
        val browser = browser() ?: return emptyList()
        val suspended = runCatching { context.packageManager.getApplicationInfo(browser.packageName, 0).flags and ApplicationInfo.FLAG_SUSPENDED != 0 }
            .getOrDefault(false)
        return apps.map { AppEntry(it.name, browser, suspended, letterIcon(it.name).asImageBitmap(), it.url) }
    }

    /**
     * The browser that opens web apps: the one the child chose if it has Custom Tabs, otherwise the
     * first with Custom Tabs, otherwise the one the child chose or the first.
     */
    private fun browser(): ComponentName? {
        val page = Intent(Intent.ACTION_VIEW, Uri.parse("https://gzook.am/")).addCategory(Intent.CATEGORY_BROWSABLE)
        val packages = context.packageManager
        CustomTabsClient.getPackageName(context, null)?.let { name ->
            packages.queryIntentActivities(Intent(page).setPackage(name), 0).firstOrNull()?.activityInfo
                ?.let { return ComponentName(it.packageName, it.name) }
        }
        val chosen = packages.resolveActivity(page, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        // With no default browser, Android names its chooser instead.
        val info = chosen?.takeIf { it.packageName != "android" } ?: packages.queryIntentActivities(page, 0).firstOrNull()?.activityInfo
        return info?.let { ComponentName(it.packageName, it.name) }
    }

    /** A round icon with the first letter of [label], for an app without an icon of its own. */
    private fun letterIcon(label: String): Bitmap {
        val bitmap = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = GzookColors.Night.toArgb()
        canvas.drawCircle(iconPx / 2f, iconPx / 2f, iconPx / 2f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = iconPx * 0.5f
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        val y = iconPx / 2f - (paint.descent() + paint.ascent()) / 2
        canvas.drawText(label.firstOrNull()?.uppercase() ?: "?", iconPx / 2f, y, paint)
        return bitmap
    }
}
