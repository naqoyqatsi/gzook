package org.gzook.child

import android.app.Notification
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import java.time.Instant

object Notifications {
    const val PLAN_ID = 1
    private const val CHANGES_ID = 2
    private const val UPDATES = "updates"
    const val LISTEN_ID = 4
    private const val LISTENED_ID = 5
    private const val LISTENING = "listening"
    private const val UPDATES_ID = 3
    private const val ANSWERS = "answers"
    private const val TASKS = "tasks"
    private const val TASK_ID = 6
    const val PLAN = "plan"
    const val CHANGES = "changes"

    fun createChannels(context: Context) = manager(context).createNotificationChannels(
        listOf(
            NotificationChannel(PLAN, context.getString(R.string.channel_plan), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CHANGES, context.getString(R.string.channel_changes), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(UPDATES, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(LISTENING, context.getString(R.string.channel_listening), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(ANSWERS, context.getString(R.string.channel_answers), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(TASKS, context.getString(R.string.channel_tasks), NotificationManager.IMPORTANCE_DEFAULT),
        ),
    )

    /** The notification that always shows the phone's mode. */
    fun plan(context: Context, plan: Plan?): Notification =
        NotificationCompat.Builder(context, PLAN)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(planText(context, plan) ?: context.getString(R.string.app_name))
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(openApp(context))
            .build()

    /** The phone's mode and until when, or null before the first rules. */
    fun planText(context: Context, plan: Plan?): String? {
        val until = plan?.until?.let { time(context, it) }
        return when (plan?.mode) {
            null -> null
            Mode.UNLOCKED -> until?.let { context.getString(R.string.plan_unlocked_until, it) } ?: context.getString(R.string.plan_unlocked)
            Mode.LOCKED -> until?.let { context.getString(R.string.plan_locked_until, it) } ?: context.getString(R.string.plan_locked)
        }
    }

    /** Channels by id, for the Preferences screen. */
    val channels = listOf(
        PLAN to R.string.channel_plan,
        CHANGES to R.string.channel_changes,
        ANSWERS to R.string.channel_answers,
        TASKS to R.string.channel_tasks,
        UPDATES to R.string.channel_updates,
    )

    /** Shows who listens for as long as it lasts. It can't be swiped away. */
    fun listening(context: Context, by: String): Notification =
        NotificationCompat.Builder(context, LISTENING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.listening_title, by))
            .setContentText(context.getString(R.string.listening_text, by))
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(openApp(context))
            .build()

    /**
     * Tells the child that gzook installed or updated [app]. One notification lists the updates of
     * the last hour: Android removes gzook's notifications when
     * gzook updates itself, so it shows them again when it starts.
     */
    fun showUpdated(context: Context, app: String, version: String, updating: Boolean) {
        val title = context.getString(if (updating) R.string.updated_title else R.string.installed_title, app)
        val updates = context.app.updates.add(title, context.getString(R.string.updated_version, version))
        val style = NotificationCompat.InboxStyle()
        updates.forEach { style.addLine("${it.title}. ${it.text}") }
        manager(context).notify(
            UPDATES_ID,
            NotificationCompat.Builder(context, UPDATES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openApp(context))
                .setContentTitle(title)
                .setContentText(updates.drop(1).joinToString(", ") { it.title }.ifEmpty { context.getString(R.string.updated_version, version) })
                .setStyle(style)
                .build(),
        )
    }

    fun showPlan(context: Context, plan: Plan?) = manager(context).notify(PLAN_ID, plan(context, plan))

    fun showChanges(context: Context, changes: List<RuleChange>, apps: Apps) {
        if (changes.isEmpty()) return
        val text = changes.joinToString("\n") { describe(context, it, apps) }
        val title = context.getString(R.string.changes_title)
        manager(context).notify(
            CHANGES_ID,
            NotificationCompat.Builder(context, CHANGES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openApp(context))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .build(),
        )
    }

    /** Tells the child how a parent answered, or that a request expired. */
    fun showAnswer(context: Context, ask: Ask) {
        val title = answerTitle(context, ask)
        val text = listOfNotNull(asked(context, ask), ask.reply?.let { context.getString(R.string.ask_reply, it) }).joinToString("\n")
        manager(context).notify(
            "answer:${ask.id}",
            ANSWER_ID,
            NotificationCompat.Builder(context, ANSWERS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openApp(context, MainActivity.ASK))
                .setAutoCancel(true)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .build(),
        )
    }

    /** Tells the child once that [task] starts now. */
    fun showTaskStart(context: Context, task: Task) {
        val text = task.minutes?.let { context.getString(R.string.task_start_takes, duration(context, it)) }
            ?: context.getString(R.string.task_start_text)
        manager(context).notify(
            "task:${task.id}",
            TASK_ID,
            NotificationCompat.Builder(context, TASKS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openApp(context, MainActivity.TASKS))
                .setAutoCancel(true)
                .setContentTitle(context.getString(R.string.task_start_title, task.title))
                .setContentText(text)
                .build(),
        )
    }

    /** A length such as "1 h 30 min". */
    fun duration(context: Context, minutes: Int): String = listOfNotNull(
        (minutes / 60).takeIf { it > 0 }?.let { context.getString(R.string.duration_hours, it) },
        (minutes % 60).takeIf { it > 0 }?.let { context.getString(R.string.duration_minutes, it) },
    ).joinToString(" ")

    fun answerTitle(context: Context, ask: Ask): String {
        val by = ask.answeredByName ?: context.getString(R.string.ask_a_parent)
        return when (ask.status) {
            AskStatus.APPROVED -> context.getString(R.string.ask_yes_title, by)
            AskStatus.DECLINED -> context.getString(R.string.ask_no_title, by)
            AskStatus.EXPIRED -> context.getString(R.string.ask_expired_title)
            AskStatus.CANCELLED -> context.getString(R.string.ask_cancelled)
            AskStatus.OPEN -> context.getString(R.string.ask_open)
        }
    }

    /** What the child asked for, such as "30 min bonus time". */
    fun asked(context: Context, ask: Ask): String = when (ask.kind) {
        AskKind.TIME -> context.getString(R.string.ask_time_minutes, ask.minutes ?: 0)
        AskKind.APP -> context.getString(R.string.ask_app_named, ask.label ?: ask.packageName.orEmpty())
        AskKind.OTHER -> ask.text.orEmpty()
    }

    /** Tells the child that [by] listened to the phone, and from when to when. */
    fun showListened(context: Context, by: String, from: String, to: String) {
        val text = context.getString(R.string.listened_text, from, to)
        manager(context).notify(
            LISTENED_ID,
            NotificationCompat.Builder(context, LISTENING)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openApp(context))
                .setAutoCancel(true)
                .setContentTitle(context.getString(R.string.listened_title, by))
                .setContentText(text)
                .build(),
        )
    }

    /** Tells the child that gzook no longer manages the phone. */
    fun showLeft(context: Context, removed: Boolean) {
        val text = context.getString(if (removed) R.string.left_removed else R.string.left_not_joined)
        val title = context.getString(if (removed) R.string.left_removed_title else R.string.left_not_joined_title)
        manager(context).notify(
            CHANGES_ID,
            NotificationCompat.Builder(context, CHANGES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openApp(context))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .build(),
        )
    }

    private fun describe(context: Context, change: RuleChange, apps: Apps): String = when (change) {
        RuleChange.NewSchedule -> context.getString(R.string.change_schedule)
        RuleChange.OverrideCleared -> context.getString(R.string.change_override_cleared)
        is RuleChange.NewOverride -> context.getString(
            if (change.override.mode == Mode.UNLOCKED) R.string.change_bonus else R.string.change_break,
            time(context, Instant.ofEpochSecond(change.override.until)),
        )
        is RuleChange.NewAppMode -> context.getString(
            when (change.mode) {
                AppMode.ALLOWED -> R.string.change_app_allowed
                AppMode.BLOCKED -> R.string.change_app_blocked
                null -> R.string.change_app_follow
            },
            apps.label(change.packageName),
        )
    }

    /** The time of day, with the weekday if it isn't today. */
    private fun time(context: Context, at: Instant): String {
        val ms = at.toEpochMilli()
        val day = if (DateUtils.isToday(ms)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY
        return DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_TIME or day)
    }

    private const val ANSWER_ID = 5

    /** Opens the hub, or [page] in it. */
    private fun openApp(context: Context, page: String? = null) = PendingIntent.getActivity(
        context,
        when (page) { null -> 0; MainActivity.ASK -> 1; else -> 2 },
        Intent(context, MainActivity::class.java).apply { if (page != null) putExtra(MainActivity.PAGE, page) },
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
}
