package com.hermes.agent.work

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import com.hermes.agent.data.presence.HaPresenceStore
import com.hermes.agent.receiver.HaPresenceEvent
import com.hermes.agent.receiver.HaPresenceReceiver
import com.hermes.agent.receiver.dispatchHaPresenceEvent
import com.hermes.agent.receiver.haPresenceEventFor
import com.jeeves.core.settings.JeevesSettings
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaPresenceSchedulerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val workManager: WorkManager = mockk(relaxed = true)
    private lateinit var store: HaPresenceStore
    private lateinit var scheduler: HaPresenceScheduler

    @Before
    fun setUp() {
        JeevesSettings.prefs(context).edit().clear().commit()
        store = HaPresenceStore(context)
        scheduler = HaPresenceScheduler(context, workManager, store)
    }

    @Test
    fun `off by default, apply schedules nothing and only cancels`() {
        scheduler.apply()
        verify(exactly = 0) { workManager.enqueueUniquePeriodicWork(any(), any(), any<PeriodicWorkRequest>()) }
        verify(exactly = 0) { workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>()) }
    }

    @Test
    fun `switching on registers the callback and the 15 minute safety net`() {
        val request = slot<PeriodicWorkRequest>()
        scheduler.updateSchedule(true)
        verify { workManager.enqueueUniquePeriodicWork(HaPresenceWorker.UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, capture(request)) }
        assertEquals(15L * 60_000, request.captured.workSpec.intervalDuration)
    }

    @Test
    fun `switching off cancels every job`() {
        scheduler.updateSchedule(true)
        scheduler.updateSchedule(false)
        verify { workManager.cancelUniqueWork(HaPresenceWorker.UNIQUE_PERIODIC) }
        verify { workManager.cancelUniqueWork(HaPresenceWorker.UNIQUE_CHECK) }
        verify { workManager.cancelUniqueWork(HaPresenceWorker.UNIQUE_REPROBE) }
    }

    @Test
    fun `a check is an expedited unique job that replaces the previous one`() {
        val request = slot<OneTimeWorkRequest>()
        scheduler.enqueueCheck(force = true)
        verify { workManager.enqueueUniqueWork(HaPresenceWorker.UNIQUE_CHECK, ExistingWorkPolicy.REPLACE, capture(request)) }
        assertTrue(request.captured.workSpec.expedited)
        assertEquals(0L, request.captured.workSpec.initialDelay)
        assertTrue(request.captured.workSpec.input.getBoolean(HaPresenceWorker.KEY_FORCE, false))
    }

    @Test
    fun `the re-probe is a delayed, ordinary unique job (expedited work cannot be delayed)`() {
        val request = slot<OneTimeWorkRequest>()
        scheduler.scheduleReprobe(90_000)
        verify { workManager.enqueueUniqueWork(HaPresenceWorker.UNIQUE_REPROBE, ExistingWorkPolicy.REPLACE, capture(request)) }
        assertEquals(90_000L, request.captured.workSpec.initialDelay)
        assertFalse(request.captured.workSpec.expedited)
    }

    @Test
    fun `registering and unregistering the callback never throws`() {
        scheduler.registerNetworkCallback()
        scheduler.registerNetworkCallback()
        scheduler.unregisterNetworkCallback()
        scheduler.unregisterNetworkCallback()
    }

    @Test
    fun `broadcast actions map to events and anything else is ignored`() {
        assertEquals(HaPresenceEvent.NETWORK_CHANGED, haPresenceEventFor(HaPresenceReceiver.ACTION_NETWORK))
        assertEquals(HaPresenceEvent.REARM, haPresenceEventFor(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(HaPresenceEvent.REARM, haPresenceEventFor(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertNull(haPresenceEventFor("android.intent.action.LOCKED_BOOT_COMPLETED"))
        assertNull(haPresenceEventFor(Intent.ACTION_AIRPLANE_MODE_CHANGED))
        assertNull(haPresenceEventFor(null))
    }
}

/** The receiver's decisions, against a scheduler over a mock WorkManager (a real one hits Robolectric's SQLite threading limits). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaPresenceReceiverTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val workManager: WorkManager = mockk(relaxed = true)
    private lateinit var store: HaPresenceStore
    private lateinit var scheduler: HaPresenceScheduler

    @Before
    fun setUp() {
        JeevesSettings.prefs(context).edit().clear().commit()
        store = HaPresenceStore(context)
        scheduler = HaPresenceScheduler(context, workManager, store)
    }

    private fun noWorkEnqueued() {
        verify(exactly = 0) { workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>()) }
        verify(exactly = 0) { workManager.enqueueUniquePeriodicWork(any(), any(), any<PeriodicWorkRequest>()) }
    }

    @Test
    fun `with the feature off a network event enqueues nothing and drops the registration`() {
        dispatchHaPresenceEvent(HaPresenceEvent.NETWORK_CHANGED, store, scheduler)
        noWorkEnqueued()
        verify { workManager.cancelUniqueWork(HaPresenceWorker.UNIQUE_PERIODIC) }
    }

    @Test
    fun `with the feature off boot and update do not start it`() {
        dispatchHaPresenceEvent(HaPresenceEvent.REARM, store, scheduler)
        noWorkEnqueued()
    }

    @Test
    fun `with the feature on a network event enqueues one check`() {
        store.enabled = true
        dispatchHaPresenceEvent(HaPresenceEvent.NETWORK_CHANGED, store, scheduler)
        verify(exactly = 1) { workManager.enqueueUniqueWork(HaPresenceWorker.UNIQUE_CHECK, ExistingWorkPolicy.REPLACE, any<OneTimeWorkRequest>()) }
        verify(exactly = 0) { workManager.enqueueUniquePeriodicWork(any(), any(), any<PeriodicWorkRequest>()) }
    }

    @Test
    fun `with the feature on boot re-arms the safety net and checks`() {
        store.enabled = true
        dispatchHaPresenceEvent(HaPresenceEvent.REARM, store, scheduler)
        verify(exactly = 1) { workManager.enqueueUniquePeriodicWork(HaPresenceWorker.UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, any<PeriodicWorkRequest>()) }
        verify(exactly = 1) { workManager.enqueueUniqueWork(HaPresenceWorker.UNIQUE_CHECK, ExistingWorkPolicy.REPLACE, any<OneTimeWorkRequest>()) }
    }

    @Test
    fun `the receiver survives a missing WorkManager and an unrelated action`() {
        store.enabled = true
        // WorkManager is not initialised in this JVM: onReceive must swallow that, not crash the process.
        HaPresenceReceiver().onReceive(context, Intent(HaPresenceReceiver.ACTION_NETWORK))
        HaPresenceReceiver().onReceive(context, Intent("android.intent.action.LOCKED_BOOT_COMPLETED"))
        HaPresenceReceiver().onReceive(context, Intent())
    }
}
