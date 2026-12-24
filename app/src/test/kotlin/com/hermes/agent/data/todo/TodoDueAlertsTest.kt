package com.hermes.agent.data.todo

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.data.local.dao.TodoTaskDao
import com.hermes.agent.data.local.entity.TodoTaskEntity
import com.hermes.agent.domain.model.TodoTask
import com.hermes.agent.domain.repository.TodoAlert
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class TodoDueAlertsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val rows = MutableStateFlow(emptyList<TodoTaskEntity>())
    private val dao = mockk<TodoTaskDao> { every { observeAll() } returns rows }
    private var now = at(24, 8)

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** A new instance is what a restarted process has: only the table and the stored mark. */
    private fun alerts() = TodoDueAlerts(context, dao).apply { clock = { now } }
    private fun todo(id: String, due: Long, done: Boolean = false) =
        TodoTaskEntity.fromDomain(TodoTask(id = id, title = id, dueDateMs = due, done = done, createdAt = now, updatedAt = now))
    private fun shown() = notifications.activeNotifications.mapNotNull { it.tag }.toSet()
    private fun nextAlarm() = alarms.scheduledAlarms.also { assertTrue(it.size <= 1) }.firstOrNull()?.triggerAtMs

    @Test
    fun `the next due to-do is armed, shown once, and the one after it armed`() = runTest {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val alerts = alerts()
        rows.value = listOf(todo("late", at(26, 9)), todo("plumber", at(25, 10)))
        assertEquals(TodoAlert.At(at(25, 10)), alerts.arm(at(25, 10)))
        assertEquals(at(25, 10), nextAlarm())
        assertEquals(emptySet<String>(), shown())

        now = at(25, 10)
        alerts.sync()
        assertEquals(setOf("todo:plumber"), shown())
        assertEquals(at(26, 9), nextAlarm())

        notifications.cancelAll()
        alerts.sync()
        assertEquals(emptySet<String>(), shown())
    }

    @Test
    fun `moving, finishing or deleting a to-do moves or removes its alert`() = runTest {
        val alerts = alerts()
        rows.value = listOf(todo("plumber", at(25, 9)))
        alerts.sync()
        rows.value = listOf(todo("plumber", at(25, 10)))
        alerts.sync()
        assertEquals(at(25, 10), nextAlarm())
        now = at(25, 9)
        alerts.sync()
        assertEquals(emptySet<String>(), shown())

        now = at(25, 10)
        alerts.sync()
        assertEquals(setOf("todo:plumber"), shown())
        rows.value = listOf(todo("plumber", at(25, 10), done = true))
        alerts.sync()
        assertEquals(emptySet<String>(), shown())
        assertEquals(null, nextAlarm())

        rows.value = listOf(todo("other", at(26, 9)))
        alerts.sync()
        rows.value = emptyList()
        alerts.sync()
        assertEquals(null, nextAlarm())
    }

    @Test
    fun `after a restart the alarm is set again and a missed to-do is shown late`() = runTest {
        rows.value = listOf(todo("missed", at(25, 9)), todo("next", at(26, 9)))
        alerts().sync()
        now = at(25, 12)
        alerts().sync()
        assertEquals(setOf("todo:missed"), shown())
        assertEquals(at(26, 9), nextAlarm())
    }

    @Test
    fun `old overdue to-dos stay quiet on the first run and a past date is not promised`() = runTest {
        rows.value = listOf(todo("old", at(20, 9)))
        val alerts = alerts()
        alerts.sync()
        assertEquals(TodoAlert.Blocked("that time has already passed"), alerts.arm(at(20, 9)))
        assertEquals(emptySet<String>(), shown())
    }

    @Test
    fun `with notifications off it says so, and shows what was missed once they are on`() = runTest {
        val alerts = alerts()
        rows.value = listOf(todo("plumber", at(25, 10)))
        alerts.sync()
        shadowOf(notifications).setNotificationsEnabled(false)
        assertTrue((alerts.arm(at(25, 10)) as TodoAlert.Blocked).reason.contains("switched off"))
        now = at(25, 10)
        alerts.sync()
        assertEquals(emptySet<String>(), shown())
        shadowOf(notifications).setNotificationsEnabled(true)
        now = at(25, 11)
        alerts.sync()
        assertEquals(setOf("todo:plumber"), shown())
    }

    @Test
    fun `without exact alarms it is still scheduled`() = runTest {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        rows.value = listOf(todo("plumber", at(25, 10)))
        assertEquals(TodoAlert.At(at(25, 10)), alerts().arm(at(25, 10)))
        assertEquals(at(25, 10), nextAlarm())
    }

    @Test
    fun `a date without a time alerts at nine`() = runTest {
        rows.value = listOf(todo("someday", at(25, 0)))
        assertEquals(TodoAlert.At(at(25, 9)), alerts().arm(at(25, 0)))
        assertEquals(at(25, 9), nextAlarm())
    }
}
