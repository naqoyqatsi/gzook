package org.gzook.child

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/** The apps on the phone that have an icon, including those that gzook hides, but not gzook's own apps. */
class Apps(private val context: Context) {
    private val packages = context.packageManager

    fun packageNames(): Set<String> =
        launcherActivities().map { it.activityInfo.packageName }.filterNot(::isGzook).toSet()

    fun list(): List<InstalledApp> = launcherActivities()
        .filterNot { isGzook(it.activityInfo.packageName) }
        .distinctBy { it.activityInfo.packageName }
        .map {
            val info = it.activityInfo.applicationInfo
            InstalledApp(
                packageName = info.packageName,
                label = info.loadLabel(packages).toString(),
                version = runCatching { packages.getPackageInfo(info.packageName, HIDDEN_TOO).versionName }.getOrNull().orEmpty(),
                system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        }
        .sortedBy { it.packageName }

    fun label(packageName: String): String = runCatching {
        packages.getApplicationInfo(packageName, HIDDEN_TOO).loadLabel(packages).toString()
    }.getOrDefault(packageName)

    /**
     * Apps that always work: the phone app for emergency calls, the messages app, the camera, the clock
     * for alarms, the contacts, the emergency apps, Settings, the home screen and the keyboards. All but
     * the phone app count only if they came with the phone, so that making another app the default for
     * messages doesn't free it from the rules.
     */
    fun essential(): Set<String> = buildSet {
        add(context.packageName)
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(::add)
        Telephony.Sms.getDefaultSmsPackage(context)?.takeIf(::isSystem)?.let(::add)
        addAll(systemHandlers(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)))
        addAll(systemHandlers(Intent(AlarmClock.ACTION_SHOW_ALARMS)))
        addAll(systemHandlers(Intent(AlarmClock.ACTION_SET_ALARM)))
        addAll(systemHandlers(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)))
        addAll(systemHandlers(Intent(EMERGENCY_ASSISTANCE)))
        EMERGENCY_APPS.filter(::isSystem).forEach(::add)
        packages.resolveActivity(Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_SYSTEM_ONLY)?.let { add(it.activityInfo.packageName) }
        packages.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.let { add(it.activityInfo.packageName) }
        context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.forEach { add(it.packageName) }
    }

    /** The apps that came with the phone and can handle [intent]. */
    private fun systemHandlers(intent: Intent): List<String> =
        packages.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY).map { it.activityInfo.packageName }

    private fun isSystem(packageName: String): Boolean = runCatching {
        packages.getApplicationInfo(packageName, HIDDEN_TOO).flags and ApplicationInfo.FLAG_SYSTEM != 0
    }.getOrDefault(false)

    private fun launcherActivities(): List<ResolveInfo> =
        packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), HIDDEN_TOO)

    private companion object {
        /** Android treats a hidden app as uninstalled with its data kept. */
        const val HIDDEN_TOO = PackageManager.MATCH_UNINSTALLED_PACKAGES

        /** Opens the phone's emergency information; Android keeps the constant out of its public API. */
        const val EMERGENCY_ASSISTANCE = "android.telephony.action.EMERGENCY_ASSISTANCE"

        /** Emergency apps that no standard intent finds: Google's Personal Safety and Samsung's emergency mode. */
        val EMERGENCY_APPS = listOf("com.google.android.apps.safetyhub", "com.sec.android.emergencylauncher")
    }
}
