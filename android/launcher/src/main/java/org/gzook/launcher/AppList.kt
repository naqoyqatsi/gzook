package org.gzook.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.net.Uri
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

/**
 * An app on the home screen or in the list. [suspended] means gzook has locked it for now.
 * A [shortcut] is a pinned shortcut of the app [component] belongs to, such as a web app Chrome
 * added to the home screen; it is locked when that app is. [removable] means the child can
 * uninstall the app or remove the shortcut: system apps and the gzook apps can't be.
 */
data class AppEntry(
    val label: String,
    val component: ComponentName,
    val suspended: Boolean,
    val icon: ImageBitmap,
    val shortcut: String? = null,
    val removable: Boolean = false,
) {
    val id: String get() = shortcut?.let { "shortcut:${component.packageName}/$it" } ?: component.flattenToString()
}

/**
 * The apps with an icon and the pinned shortcuts, as a home screen shows them. Apps that gzook
 * blocks are hidden by Android, and so are their shortcuts.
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
     * a shortcut is pinned or changed, or the icon pack changes.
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
            override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) { trySend(Unit) }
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
            if (entry.shortcut != null) {
                launcherApps.startShortcut(entry.component.packageName, entry.shortcut, null, null, user)
            } else {
                launcherApps.startMainActivity(entry.component, user, null, null)
            }
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }

    /**
     * Asks Android to uninstall the app, which shows its own confirmation, or removes the shortcut
     * at once. Returns false if that can't be done.
     */
    fun uninstall(entry: AppEntry): Boolean {
        val packageName = entry.component.packageName
        if (entry.shortcut == null) {
            return try {
                context.startActivity(
                    Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
        val others = pinnedShortcuts().filter { it.`package` == packageName && it.id != entry.shortcut }.map { it.id }
        return try {
            launcherApps.pinShortcuts(packageName, others, user)
            true
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun load(iconPack: String?): List<AppEntry> {
        val collator = Collator.getInstance()
        val pack = iconPack?.let(iconPacks::icons)
        val activities = launcherApps.getActivityList(null, user)
            .filter { it.applicationInfo.packageName != context.packageName }
        val suspended = activities
            .filter { it.applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED != 0 }
            .map { it.applicationInfo.packageName }
            .toSet()
        val apps = activities.map {
            AppEntry(
                it.label.toString(),
                it.componentName,
                it.applicationInfo.packageName in suspended,
                (pack?.icon(it.componentName, it.getIcon(density), density, iconPx) ?: it.getIcon(density).toBitmap(iconPx, iconPx)).asImageBitmap(),
                removable = it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 && !it.applicationInfo.packageName.startsWith(GZOOK_PREFIX),
            )
        }
        val shortcuts = pinnedShortcuts().mapNotNull { shortcut ->
            val activity = shortcut.activity ?: return@mapNotNull null
            val icon = launcherApps.getShortcutIconDrawable(shortcut, density) ?: return@mapNotNull null
            AppEntry(
                (shortcut.shortLabel ?: shortcut.longLabel ?: return@mapNotNull null).toString(),
                activity,
                shortcut.`package` in suspended,
                icon.toBitmap(iconPx, iconPx).asImageBitmap(),
                shortcut.id,
                removable = true,
            )
        }
        return (apps + shortcuts).sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /**
     * The enabled shortcuts pinned to this launcher. Only the default home screen may read them, so
     * there are none while gzook launcher isn't it.
     */
    private fun pinnedShortcuts(): List<ShortcutInfo> {
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        return try {
            launcherApps.getShortcuts(query, user).orEmpty().filter { it.isEnabled }
        } catch (_: IllegalStateException) {
            emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}

private const val GZOOK_PREFIX = "org.gzook."
