package com.sassybutler.alarm.tools

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sassybutler.alarm.Alarm
import com.sassybutler.alarm.AlarmScheduler
import com.sassybutler.alarm.AlarmStore
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeleteAlarmToolTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private val tool = DeleteAlarmTool(context, scheduler)

    private fun args(vararg pairs: Pair<String, JsonElement>): Map<String, JsonElement> = pairs.toMap()

    private fun store(id: Int, label: String, hour: Int = 6, minute: Int = 55) =
        AlarmStore.upsert(context, Alarm(id = id, hour = hour, minute = minute, label = label, enabled = true, days = emptySet()))

    @Before
    fun clearAlarms() {
        AlarmStore.all(context).forEach { AlarmStore.delete(context, it.id) }
    }

    @Test
    fun `deletes the alarm with that label and cancels its fire`() = runTest {
        store(1, "Relay test")
        store(2, "Standup", hour = 9, minute = 30)

        val result = tool.execute(args("label" to JsonPrimitive("relay TEST")))

        assertTrue(result.errorMessage ?: "", result.success)
        assertTrue(result.output, result.output.contains("06:55"))
        assertEquals(listOf(2), AlarmStore.all(context).map { it.id })
        verify { scheduler.cancel(1, 6, 55) }
    }

    @Test
    fun `several alarms with one label are not guessed between`() = runTest {
        store(1, "Gym")
        store(2, "Gym", hour = 18, minute = 0)

        val ambiguous = tool.execute(args("label" to JsonPrimitive("Gym")))
        assertFalse(ambiguous.success)
        assertTrue(ambiguous.errorMessage.orEmpty(), ambiguous.errorMessage.orEmpty().contains("id 2"))
        assertEquals(2, AlarmStore.all(context).size)

        assertTrue(tool.execute(args("id" to JsonPrimitive(2))).success)
        assertEquals(listOf(1), AlarmStore.all(context).map { it.id })
    }

    @Test
    fun `an unknown alarm deletes nothing and lists what there is`() = runTest {
        store(1, "Standup")

        val result = tool.execute(args("label" to JsonPrimitive("Dentist")))

        assertFalse(result.success)
        assertTrue(result.errorMessage.orEmpty(), result.errorMessage.orEmpty().contains("Standup"))
        assertEquals(1, AlarmStore.all(context).size)
    }

    @Test
    fun `deleting asks the user first`() {
        assertTrue(tool.descriptor.requiresConfirmation)
    }
}
