package org.gzook.child

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import org.gzook.child.launcher.ChildState

/** The phone's mode and when it ends, or null if it never does. */
data class Plan(val mode: Mode, val until: Instant?)

/**
 * Makes Android follow the rules: blocked apps are hidden, and apps that follow the schedule are
 * suspended while the phone is locked. Only works as Device Owner.
 */
class Enforcer(private val context: Context, private val store: Store, private val apps: Apps) {
    private val policy = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = AdminReceiver.component(context)
    private val _plan = MutableStateFlow<Plan?>(null)

    /** Null until the phone has rules. */
    val plan: StateFlow<Plan?> = _plan.asStateFlow()

    /** Compares every app with the rules, corrects what differs and sets an alarm for the next change. */
    @Synchronized
    fun apply() {
        val rules = store.rules ?: return
        val now = Instant.now()
        val timeline = Timeline(rules, ZoneId.systemDefault())
        val plan = Plan(timeline.mode(now), timeline.nextChange(now))
        if (policy.isDeviceOwnerApp(context.packageName)) {
            // Essential apps are given back too, since an app can become essential while it is locked.
            val all = apps.packageNames()
            val managed = all - apps.essential()
            val blocked = managed.filter { rules.appModes[it] == AppMode.BLOCKED }.toSet()
            hide(all, blocked)
            suspend(all - blocked, if (plan.mode == Mode.LOCKED) managed - rules.appModes.keys else emptySet())
            Restrictions.allowDeveloperOptions(context, rules.developer)
            apps.defaults.enforce(policy, admin, rules.defaultApps)
        } else {
            Log.w(TAG, "Not Device Owner, so the rules have no effect")
        }
        plan.until?.let { Alarms.setModeChange(context, it) } ?: Alarms.cancelModeChange(context)
        _plan.value = plan
        ChildState.changed()
    }

    /** Forgets the rules and gives all apps back. */
    @Synchronized
    fun release() {
        store.rules = null
        if (policy.isDeviceOwnerApp(context.packageName)) {
            val names = apps.packageNames()
            hide(names, emptySet())
            suspend(names, emptySet())
            apps.defaults.release(policy, admin)
        }
        Alarms.cancelModeChange(context)
        _plan.value = null
        ChildState.changed()
    }

    private fun hide(managed: Set<String>, hidden: Set<String>) {
        for (name in managed) {
            val hide = name in hidden
            if (policy.isApplicationHidden(admin, name) == hide) continue
            if (!policy.setApplicationHidden(admin, name, hide)) Log.w(TAG, "Android refused to ${if (hide) "hide" else "show"} $name")
        }
    }

    private fun suspend(managed: Set<String>, suspended: Set<String>) {
        val now = managed.filter { runCatching { policy.isPackageSuspended(admin, it) }.getOrDefault(false) }.toSet()
        setSuspended(now - suspended, false)
        setSuspended(suspended - now, true)
    }

    private fun setSuspended(names: Set<String>, suspended: Boolean) {
        if (names.isEmpty()) return
        val refused = policy.setPackagesSuspended(admin, names.toTypedArray(), suspended)
        if (refused.isNotEmpty()) Log.w(TAG, "Android refused to ${if (suspended) "suspend" else "resume"} ${refused.toList()}")
    }

    private companion object {
        const val TAG = "gzook.enforcer"
    }
}
