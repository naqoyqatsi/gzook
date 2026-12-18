package org.gzook.child

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.Log

/** Finds the apps that can do each [DefaultRole], and makes the parents' choices the phone's defaults. */
class DefaultApps(private val context: Context) {
    private val packages = context.packageManager

    /** The packages that can do [role]. [systemOnly] keeps those that came with the phone. */
    fun candidates(role: DefaultRole, systemOnly: Boolean = false): Set<String> {
        val flags = if (systemOnly) PackageManager.MATCH_SYSTEM_ONLY else 0
        return when (role) {
            DefaultRole.PHONE -> packages.queryIntentActivities(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")), flags)
                .map { it.activityInfo.packageName }
            DefaultRole.MESSAGES -> packages.queryBroadcastReceivers(Intent(Telephony.Sms.Intents.SMS_DELIVER_ACTION), flags)
                .map { it.activityInfo.packageName }
            else -> intents(role).flatMap { packages.queryIntentActivities(it, flags) }.map { it.activityInfo.packageName }
        }.toSet()
    }

    /** The phone's current default for [role], or null if Android would ask which app to use. */
    fun current(role: DefaultRole): String? = when (role) {
        DefaultRole.PHONE -> context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        DefaultRole.MESSAGES -> Telephony.Sms.getDefaultSmsPackage(context)
        // Without a default, Android's chooser answers, which is no candidate.
        else -> packages.resolveActivity(intents(role).first(), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it in candidates(role) }
    }

    /**
     * The apps that always work: for each job the app the parents chose, otherwise the phone's own.
     * The phone's own messages app, camera, clock and contacts count only if they came with the
     * phone. The current phone app always counts, because calls ring through it.
     */
    fun essential(chosen: Map<DefaultRole, String>): Set<String> = buildSet {
        current(DefaultRole.PHONE)?.let(::add)
        for (role in DefaultRole.entries) {
            val choice = chosen[role]
            when {
                choice != null -> add(choice)
                role == DefaultRole.MESSAGES -> current(role)?.takeIf(::isSystem)?.let(::add)
                role != DefaultRole.PHONE -> addAll(candidates(role, systemOnly = true))
            }
        }
    }

    /**
     * Makes [chosen] the phone's defaults. A job without a choice keeps the phone's own default.
     * Android only lets a Device Owner set the phone app from Android 14 and the messages app
     * from Android 10.
     */
    fun enforce(policy: DevicePolicyManager, admin: ComponentName, chosen: Map<DefaultRole, String>) {
        // Clearing a package takes away all of its preferences, so all of them are set again below.
        for (name in preferable() + chosen.values - context.packageName) policy.clearPackagePersistentPreferredActivities(admin, name)
        for (role in PREFERRED) {
            val choice = chosen[role] ?: continue
            for (intent in intents(role)) {
                val activity = packages.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    .firstOrNull { it.activityInfo.packageName == choice }?.activityInfo ?: continue
                val filter = IntentFilter(intent.action).apply {
                    intent.categories?.forEach(::addCategory)
                    addCategory(Intent.CATEGORY_DEFAULT)
                }
                policy.addPersistentPreferredActivity(admin, filter, ComponentName(activity.packageName, activity.name))
            }
        }
        chosen[DefaultRole.MESSAGES]?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && it != current(DefaultRole.MESSAGES) }?.let {
            runCatching { policy.setDefaultSmsApplication(admin, it) }.onFailure { e -> Log.w(TAG, "Could not make $it the messages app", e) }
        }
        chosen[DefaultRole.PHONE]?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && it != current(DefaultRole.PHONE) }?.let {
            runCatching { policy.setDefaultDialerApplication(it) }.onFailure { e -> Log.w(TAG, "Could not make $it the phone app", e) }
        }
    }

    /** Forgets the camera, clock and contacts that [enforce] chose. */
    fun release(policy: DevicePolicyManager, admin: ComponentName) {
        for (name in preferable() - context.packageName) policy.clearPackagePersistentPreferredActivities(admin, name)
    }

    private fun preferable(): Set<String> = PREFERRED.flatMap { candidates(it) }.toSet()

    private fun isSystem(packageName: String): Boolean = runCatching {
        packages.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    }.getOrDefault(false)

    private companion object {
        const val TAG = "gzook.defaults"

        /** The jobs that Android chooses an app for by intent, not by role. */
        val PREFERRED = listOf(DefaultRole.CAMERA, DefaultRole.CLOCK, DefaultRole.CONTACTS)

        /** The intents that open an app for one of [PREFERRED], the one that finds the default first. */
        fun intents(role: DefaultRole): List<Intent> = when (role) {
            DefaultRole.CAMERA -> listOf(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), Intent(MediaStore.ACTION_IMAGE_CAPTURE))
            DefaultRole.CLOCK -> listOf(Intent(AlarmClock.ACTION_SHOW_ALARMS), Intent(AlarmClock.ACTION_SET_ALARM))
            DefaultRole.CONTACTS -> listOf(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS))
            DefaultRole.PHONE, DefaultRole.MESSAGES -> emptyList()
        }
    }
}
