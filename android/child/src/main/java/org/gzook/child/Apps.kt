package org.gzook.child

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

/** The apps on the phone that have an icon, including those that gzook hides, but not gzook's own apps. */
class Apps(private val context: Context) {
    private val packages = context.packageManager
    val defaults = DefaultApps(context)

    fun packageNames(): Set<String> =
        launcherActivities().map { it.activityInfo.packageName }.filterNot(::isGzook).toSet()

    /** The apps, with the jobs each can do and those it is the phone's default for. */
    fun list(): List<InstalledApp> {
        val candidates = DefaultRole.entries.associateWith { defaults.candidates(it) }
        val current = DefaultRole.entries.associateWith { defaults.current(it) }
        return launcherActivities()
            .filterNot { isGzook(it.activityInfo.packageName) }
            .distinctBy { it.activityInfo.packageName }
            .map {
                val info = it.activityInfo.applicationInfo
                InstalledApp(
                    packageName = info.packageName,
                    label = info.loadLabel(packages).toString(),
                    version = runCatching { packages.getPackageInfo(info.packageName, HIDDEN_TOO).versionName }.getOrNull().orEmpty(),
                    system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    roles = DefaultRole.entries.filter { role -> info.packageName in candidates.getValue(role) },
                    defaultFor = DefaultRole.entries.filter { role -> current[role] == info.packageName },
                )
            }
            .sortedBy { it.packageName }
    }

    fun label(packageName: String): String = runCatching {
        packages.getApplicationInfo(packageName, HIDDEN_TOO).loadLabel(packages).toString()
    }.getOrDefault(packageName)

    /**
     * Apps that always work: gzook, the apps for each job in [DefaultApps.essential], the emergency
     * apps, Settings, the home screen and the keyboards.
     */
    fun essential(): Set<String> = buildSet {
        add(context.packageName)
        addAll(defaults.essential(context.app.store.rules?.defaultApps.orEmpty()))
        packages.queryIntentActivities(Intent(EMERGENCY_ASSISTANCE), PackageManager.MATCH_SYSTEM_ONLY).forEach { add(it.activityInfo.packageName) }
        EMERGENCY_APPS.filter(::isSystem).forEach(::add)
        packages.resolveActivity(Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_SYSTEM_ONLY)?.let { add(it.activityInfo.packageName) }
        packages.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.let { add(it.activityInfo.packageName) }
        context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.forEach { add(it.packageName) }
    }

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
