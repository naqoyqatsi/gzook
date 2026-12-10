package org.gzook.child

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.util.Log

/** The Device Owner settings that keep the child from getting around the rules. */
object Restrictions {
    private const val TAG = "gzook.restrictions"

    private val restrictions = buildList {
        add(UserManager.DISALLOW_FACTORY_RESET)
        add(UserManager.DISALLOW_SAFE_BOOT)
        add(UserManager.DISALLOW_ADD_USER)
        add(UserManager.DISALLOW_USER_SWITCH)
        add(UserManager.DISALLOW_APPS_CONTROL)
        add(UserManager.DISALLOW_CONFIG_DATE_TIME)
        add(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)
        add(UserManager.DISALLOW_AIRPLANE_MODE)
        add(UserManager.DISALLOW_CONFIG_VPN)
        add(UserManager.DISALLOW_NETWORK_RESET)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
        // Debug builds are installed and tested over adb.
        if (!BuildConfig.DEBUG) {
            add(UserManager.DISALLOW_DEBUGGING_FEATURES)
            add(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY
                else UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            )
        }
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            policy.setAutoTimeEnabled(admin, true)
            // Takes away "Force stop" and "Clear storage" for gzook.
            policy.setUserControlDisabledPackages(admin, listOf(context.packageName))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            policy.setPermissionGrantState(
                admin, context.packageName, Manifest.permission.POST_NOTIFICATIONS, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
            )
        }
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) policy.setUserControlDisabledPackages(admin, emptyList())
        policy.clearDeviceOwnerApp(context.packageName)
    }
}
