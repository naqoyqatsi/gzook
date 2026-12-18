package org.gzook.child

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Alarms that also go off while the phone sleeps. */
object Alarms {
    private val SYNC_INTERVAL = Duration.ofMinutes(15)

    /** Wakes gzook when the phone locks or opens. */
    fun setModeChange(context: Context, at: Instant) {
        val alarms = alarms(context)
        val intent = intent(context, WakeReceiver.MODE_CHANGE)
        // An alarm that is a little early would find the old mode.
        val ms = at.toEpochMilli() + 1
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, intent)
        }
    }

    fun cancelModeChange(context: Context) = alarms(context).cancel(intent(context, WakeReceiver.MODE_CHANGE))

    /** Wakes gzook when a task starts, to remind the child. A few minutes late is fine. */
    fun setTaskStart(context: Context, at: Instant) {
        val intent = PendingIntent.getBroadcast(
            context, 0,
            Intent(WakeReceiver.TASK_START, null, context, WakeReceiver::class.java).putExtra(WakeReceiver.AT, at.epochSecond),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
    }

    fun cancelTaskStart(context: Context) = alarms(context).cancel(intent(context, WakeReceiver.TASK_START))

    /** Wakes gzook to check for changes, in case the WebSocket is dead. */
    fun setSync(context: Context) = alarms(context).setAndAllowWhileIdle(
        AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + SYNC_INTERVAL.toMillis(), intent(context, WakeReceiver.SYNC),
    )

    fun cancelSync(context: Context) = alarms(context).cancel(intent(context, WakeReceiver.SYNC))

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun intent(context: Context, action: String) = PendingIntent.getBroadcast(
        context, 0, Intent(action, null, context, WakeReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Runs for alarms, and after a restart, an update of gzook or a change of the clock. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        if (intent.action == SYNC && app.store.identity != null) Alarms.setSync(app)
        if (intent.action == TASK_START) {
            val at = Instant.ofEpochSecond(intent.getLongExtra(AT, 0))
            app.tasks.remind(LocalDateTime.ofInstant(at, ZoneId.systemDefault()))
            return
        }
        val pending = goAsync()
        Thread {
            try {
                app.enforcer.apply()
                ConnectionService.start(app)
                if (intent.action != MODE_CHANGE) app.connection.sync()
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val MODE_CHANGE = "org.gzook.child.MODE_CHANGE"
        const val SYNC = "org.gzook.child.SYNC"
        const val TASK_START = "org.gzook.child.TASK_START"

        /** The extra with the start of a task, as a Unix time in seconds. */
        const val AT = "at"
    }
}
