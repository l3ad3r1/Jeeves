package com.hermes.agent.data.todo

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.hermes.agent.MainActivity
import com.hermes.agent.R
import com.hermes.agent.data.local.dao.TodoTaskDao
import com.hermes.agent.data.local.entity.TodoTaskEntity
import com.hermes.agent.data.tools.ToolTime
import com.hermes.agent.domain.repository.TodoAlert
import com.hermes.agent.domain.repository.TodoAlerts
import com.hermes.agent.receiver.TodoDueReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A notification when a to-do is due.
 *
 * Only one alarm is ever set, for the next due to-do. [sync] shows whatever came due since it last
 * ran and sets the alarm again from the table, so it is safe to call at any time: it runs on every
 * change to the to-dos (whoever made it), when the alarm fires, and after a restart or an update,
 * which both drop alarms. What came due while the phone was off is therefore shown late, not lost.
 */
@Singleton
class TodoDueAlerts @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: TodoTaskDao,
) : TodoAlerts {

    private val mutex = Mutex()
    private val prefs by lazy { context.getSharedPreferences("todo_alerts", Context.MODE_PRIVATE) }
    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    /** Replaced in tests. */
    internal var clock: () -> Long = System::currentTimeMillis

    /** Follows the to-dos for as long as the app runs. */
    suspend fun follow() = dao.observeAll().collect { sync() }

    override suspend fun arm(dueMs: Long): TodoAlert {
        val problem = sync()
        val at = alertAt(dueMs)
        return when {
            problem != null -> TodoAlert.Blocked(problem)
            at <= clock() -> TodoAlert.Blocked("that time has already passed")
            else -> TodoAlert.At(at)
        }
    }

    /** Returns why notifications cannot appear, or null when they can. */
    suspend fun sync(): String? = mutex.withLock {
        val now = clock()
        val open = dao.observeAll().first().filter { !it.done && it.dueDateMs != null }
        val problem = blockedBy()
        val since = prefs.getLong(LAST_SYNC, now).coerceIn(now - MAX_LATE_MS, now)
        if (problem == null) {
            withdrawStale(open, now)
            open.filter { isNewlyDue(it, since, now) }.forEach(::show)
        }
        // While blocked the mark stays, so to-dos missed meanwhile appear once it is allowed again.
        if (problem == null || !prefs.contains(LAST_SYNC)) prefs.edit().putLong(LAST_SYNC, now).apply()
        val armed = runCatching { setAlarm(open.map { alertAt(it.dueDateMs!!) }.filter { it > now }.minOrNull()) }
            .onFailure { Timber.tag(TAG).w(it, "could not set the alarm") }
        problem ?: if (armed.isFailure) "Android refused to schedule it" else null
    }

    private fun blockedBy(): String? {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "To-do reminders", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "When a to-do you gave a date is due" },
        )
        return when {
            !notifications.areNotificationsEnabled() -> "notifications are switched off for this app in Android settings"
            notifications.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE ->
                "\"To-do reminders\" notifications are switched off for this app in Android settings"
            else -> null
        }
    }

    private fun setAlarm(at: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val fire = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, TodoDueReceiver::class.java).setAction(TodoDueReceiver.ACTION_DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        when {
            at == null -> alarms.cancel(fire)
            // Both variants also fire while the phone is dozing; without the permission it may be minutes late.
            Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() ->
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
        }
    }

    private fun show(task: TodoTaskEntity) {
        val text = task.body.ifBlank { "Due ${ToolTime.words(task.dueDateMs!!)}" }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        notifications.notify(
            TAG_PREFIX + task.id,
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_jeeves)
                .setContentTitle(task.title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Takes down the notification of a to-do that was since finished, deleted or moved to later. */
    private fun withdrawStale(open: List<TodoTaskEntity>, now: Long) {
        val due = open.filter { alertAt(it.dueDateMs!!) <= now }.map { TAG_PREFIX + it.id }.toSet()
        notifications.activeNotifications.mapNotNull { it.tag }
            .filter { it.startsWith(TAG_PREFIX) && it !in due }
            .forEach { notifications.cancel(it, NOTIFICATION_ID) }
    }

    companion object {
        const val CHANNEL_ID = "jeeves_todo_due"
        private const val TAG = "TodoDue"
        private const val TAG_PREFIX = "todo:"
        private const val NOTIFICATION_ID = 7301
        private const val LAST_SYNC = "last_sync"
        private const val MAX_LATE_MS = 7 * 24 * 60 * 60 * 1000L
        private const val EDIT_SLACK_MS = 60_000L

        /** A date without a time is stored as midnight; nobody wants to be woken for it. */
        internal fun alertAt(dueMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
            val due = Instant.ofEpochMilli(dueMs).atZone(zone)
            return if (due.toLocalTime() == LocalTime.MIDNIGHT) due.with(LocalTime.of(9, 0)).toInstant().toEpochMilli() else dueMs
        }

        /** Came due in ([since], [now]], and was not written down with a time already past. */
        internal fun isNewlyDue(task: TodoTaskEntity, since: Long, now: Long): Boolean {
            val at = alertAt(task.dueDateMs ?: return false)
            return at > since && at <= now && at >= task.updatedAt - EDIT_SLACK_MS
        }
    }
}
