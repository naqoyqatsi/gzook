package org.gzook.child

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.util.Log
import org.gzook.child.launcher.HomeActivity

/** The Device Owner settings that keep the child from getting around the rules or replacing gzook and its home screen. */
object Restrictions {
    private const val TAG = "gzook.restrictions"

    /** The launcher before it became part of gzook. [Installer.removeOldLauncher] uninstalls it. */
    const val OLD_LAUNCHER = "org.gzook.launcher"

    private val restrictions = buildList {
        add(UserManager.DISALLOW_FACTORY_RESET)
        add(UserManager.DISALLOW_SAFE_BOOT)
        add(UserManager.DISALLOW_ADD_USER)
        add(UserManager.DISALLOW_USER_SWITCH)
        // Before Android 11 it is the only way to keep the gzook apps from being force stopped or cleared.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) add(UserManager.DISALLOW_APPS_CONTROL)
        add(UserManager.DISALLOW_CONFIG_DATE_TIME)
        add(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)
        add(UserManager.DISALLOW_AIRPLANE_MODE)
        add(UserManager.DISALLOW_CONFIG_VPN)
        add(UserManager.DISALLOW_NETWORK_RESET)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
        // The parents choose the default apps.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) add(UserManager.DISALLOW_CONFIG_DEFAULT_APPS)
    }

    /**
     * Restrictions that stay off, so the child can install apps from outside the Play Store and
     * uninstall apps from the home screen. Each [apply] lifts them.
     */
    private val lifted = buildList {
        add(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) add(UserManager.DISALLOW_APPS_CONTROL)
    }

    /**
     * Lets the child turn on developer options and USB debugging, or takes them away, which also
     * turns them off. Debug builds always allow them, because they are installed and tested over adb.
     */
    fun allowDeveloperOptions(context: Context, allowed: Boolean) {
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        if (!policy.isDeviceOwnerApp(context.packageName)) return
        val admin = AdminReceiver.component(context)
        runCatching {
            if (allowed || BuildConfig.DEBUG) {
                policy.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES)
            } else {
                policy.addUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES)
            }
        }.onFailure { Log.w(TAG, "Could not change developer options", it) }
    }

    /** Safe to call repeatedly. Does nothing unless gzook is Device Owner. */
    fun apply(context: Context) {
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        if (!policy.isDeviceOwnerApp(context.packageName)) return
        val admin = AdminReceiver.component(context)
        for (restriction in restrictions) {
            runCatching { policy.addUserRestriction(admin, restriction) }
                .onFailure { Log.w(TAG, "Could not set $restriction", it) }
        }
        for (restriction in lifted) {
            runCatching { policy.clearUserRestriction(admin, restriction) }
                .onFailure { Log.w(TAG, "Could not lift $restriction", it) }
        }
        allowDeveloperOptions(context, context.app.store.rules?.developer == true)
        val others = otherApps(context)
        for (name in others) policy.setUninstallBlocked(admin, name, true)
        // gzook's home screen can't be replaced.
        policy.addPersistentPreferredActivity(admin, homeFilter(), ComponentName(context, HomeActivity::class.java))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            policy.setAutoTimeEnabled(admin, true)
            // Takes away "Force stop" and "Clear storage" for the gzook apps.
            policy.setUserControlDisabledPackages(admin, listOf(context.packageName) + others)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            policy.setPermissionGrantState(
                admin, context.packageName, Manifest.permission.POST_NOTIFICATIONS, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
            )
        }
        // For scanning a parent's code to connect the phone again, and for listening.
        for (permission in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) {
            policy.setPermissionGrantState(admin, context.packageName, permission, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
        }
    }

    /** The other gzook apps on the phone that are signed with gzook's key, except [OLD_LAUNCHER]. */
    private fun otherApps(context: Context): List<String> {
        val packages = context.packageManager
        return packages.getInstalledPackages(0)
            .map { it.packageName }
            .filter { isGzook(it) && it != context.packageName && it != OLD_LAUNCHER && packages.checkSignatures(context.packageName, it) == PackageManager.SIGNATURE_MATCH }
    }

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME)
        addCategory(Intent.CATEGORY_DEFAULT)
    }

    /** Undoes [apply] and gives up Device Owner, so the phone is an ordinary phone again. */
    @Suppress("DEPRECATION")
    fun release(context: Context) {
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        if (!policy.isDeviceOwnerApp(context.packageName)) return
        val admin = AdminReceiver.component(context)
        for (restriction in restrictions) {
            runCatching { policy.clearUserRestriction(admin, restriction) }
                .onFailure { Log.w(TAG, "Could not lift $restriction", it) }
        }
        runCatching { policy.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES) }
        policy.clearPackagePersistentPreferredActivities(admin, context.packageName)
        for (name in otherApps(context)) policy.setUninstallBlocked(admin, name, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) policy.setUserControlDisabledPackages(admin, emptyList())
        policy.clearDeviceOwnerApp(context.packageName)
    }
}
