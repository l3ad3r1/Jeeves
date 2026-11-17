package com.hermes.agent.ui.dashboard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.data.homeassistant.HaArea
import com.hermes.agent.data.homeassistant.HaCommandException
import com.hermes.agent.data.homeassistant.HaConnectionException
import com.hermes.agent.data.homeassistant.HaDashboardPrefs
import com.hermes.agent.data.homeassistant.HaDashboardRepository
import com.hermes.agent.data.homeassistant.HaFeed
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.data.homeassistant.HaRegEntity
import com.hermes.agent.data.homeassistant.HaRegistry
import com.hermes.agent.data.homeassistant.HaState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tap, optimistic update, rollback and the ask-before-off rule, against a fake Home Assistant feed. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaDashboardViewModelTest {
    private val feed = MutableSharedFlow<HaFeed>(replay = 1)
    private val repo = mockk<HaDashboardRepository>()
    private lateinit var prefs: HaDashboardPrefs
    private lateinit var vm: HaDashboardViewModel
    private val jobs = mutableListOf<Job>()
    private val messages = mutableListOf<String>()

    private val registry = HaRegistry(listOf(HaArea("den", "Den")), listOf(HaRegEntity("switch.fan", areaId = "den")))

    private fun sw(id: String, state: String, name: String) =
        HaState(id, state, mapOf("friendly_name" to JsonPrimitive(name)))

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        every { repo.feed() } returns feed
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = HaDashboardPrefs(context.getSharedPreferences("ha_dash_test_${System.nanoTime()}", Context.MODE_PRIVATE))
        vm = HaDashboardViewModel(repo, prefs)
    }

    @After
    fun tearDown() {
        jobs.forEach { it.cancel() }
        Dispatchers.resetMain()
    }

    private suspend fun await(what: String, cond: () -> Boolean) {
        withTimeout(10_000) { while (!cond()) delay(20) }
    }

    private fun live(vararg s: HaState) = HaFeed.Live(registry, s.associateBy { it.entityId })

    /** Starts collecting like the screen does, shows the feed and returns the tile for [id]. */
    private suspend fun open(vararg s: HaState): suspend (String) -> HaItem {
        jobs += kotlinx.coroutines.GlobalScope.launch(Dispatchers.Unconfined) { vm.state.collect { } }
        jobs += kotlinx.coroutines.GlobalScope.launch(Dispatchers.Unconfined) { vm.messages.collect { messages += it } }
        feed.emit(live(*s))
        await("content") { vm.state.value is HaScreenState.Content }
        return { id -> item(id)!! }
    }

    private fun item(id: String): HaItem? {
        val c = vm.state.value as? HaScreenState.Content ?: return null
        return (c.model.favourites + c.model.sections.flatMap { it.controls + it.sensors + it.unavailable })
            .firstOrNull { it.entityId == id }
    }

    @Test
    fun `a tap flips the tile at once and keeps it when HA confirms`() = runBlocking {
        val tile = open(sw("switch.fan", "off", "Fan"))
        var seenDuringCall: Boolean? = null
        coEvery { repo.callService("switch", "turn_on", "switch.fan", any()) } coAnswers {
            await("optimistic") { item("switch.fan")?.on == true }
            seenDuringCall = item("switch.fan")?.on
            feed.emit(live(sw("switch.fan", "on", "Fan")))
        }
        vm.onTap(tile("switch.fan"))
        await("confirmed") { seenDuringCall == true }
        await("settled") { item("switch.fan")?.on == true }
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `a refused command rolls the tile back and says why`() = runBlocking {
        val tile = open(sw("switch.fan", "off", "Fan"))
        var flipped = false
        coEvery { repo.callService("switch", "turn_on", "switch.fan", any()) } coAnswers {
            await("optimistic") { item("switch.fan")?.on == true }
            flipped = true
            throw HaCommandException("unauthorized", "Unauthorized")
        }
        vm.onTap(tile("switch.fan"))
        await("message") { messages.isNotEmpty() }
        assertTrue("the tile showed the new state while the call was out", flipped)
        await("rolled back") { item("switch.fan")?.on == false }
        assertTrue(messages.single().contains("Couldn't switch Fan on"))
        assertTrue(messages.single().contains("Unauthorized"))
    }

    @Test
    fun `a lost connection rolls back and tells the user to reconnect`() = runBlocking {
        val tile = open(sw("switch.fan", "off", "Fan"))
        coEvery { repo.callService(any(), any(), any(), any()) } throws HaConnectionException("not connected")
        vm.onTap(tile("switch.fan"))
        await("message") { messages.isNotEmpty() }
        await("rolled back") { item("switch.fan")?.on == false }
        assertTrue(messages.single().contains("Pull down to reconnect"))
    }

    @Test
    fun `an unavailable tile ignores taps`() = runBlocking {
        val tile = open(sw("switch.fan", "unavailable", "Fan"))
        vm.onTap(tile("switch.fan"))
        coVerify(exactly = 0) { repo.callService(any(), any(), any(), any()) }
    }

    @Test
    fun `the socket that powers Home Assistant asks before it is switched off`() = runBlocking {
        val tile = open(sw("switch.socket_2", "on", "Channel 2 Home Assistant Brains"))
        vm.onTap(tile("switch.socket_2"))
        assertEquals("switch.socket_2", vm.confirm.value?.entityId)
        coVerify(exactly = 0) { repo.callService(any(), any(), any(), any()) }

        coEvery { repo.callService("switch", "turn_off", "switch.socket_2", any()) } coAnswers {
            feed.emit(live(sw("switch.socket_2", "off", "Channel 2 Home Assistant Brains")))
        }
        vm.confirmOff()
        assertNull(vm.confirm.value)
        await("sent") { item("switch.socket_2")?.on == false }
        coVerify(exactly = 1) { repo.callService("switch", "turn_off", "switch.socket_2", any()) }
    }

    @Test
    fun `cancelling the question sends nothing`() = runBlocking {
        val tile = open(sw("switch.socket_2", "on", "Home Assistant Brains"))
        vm.onTap(tile("switch.socket_2"))
        vm.cancelConfirm()
        assertNull(vm.confirm.value)
        coVerify(exactly = 0) { repo.callService(any(), any(), any(), any()) }
        assertTrue(item("switch.socket_2")!!.on)
    }

    @Test
    fun `the detail sheet's switch goes through the same question`() = runBlocking {
        open(sw("switch.router_plug", "on", "Router"))
        vm.setOn("switch.router_plug", "Router", turnOn = false)
        assertNotNull(vm.confirm.value)
        coVerify(exactly = 0) { repo.callService(any(), any(), any(), any()) }
    }

    @Test
    fun `switching a protected socket ON never asks`() = runBlocking {
        open(sw("switch.socket_2", "off", "Home Assistant Brains"))
        coEvery { repo.callService("switch", "turn_on", "switch.socket_2", any()) } coAnswers {
            feed.emit(live(sw("switch.socket_2", "on", "Home Assistant Brains")))
        }
        vm.setOn("switch.socket_2", "Home Assistant Brains", turnOn = true)
        assertNull(vm.confirm.value)
        await("on") { item("switch.socket_2")?.on == true }
    }

    @Test
    fun `an ordinary switch turns off without a question until the user adds it`() = runBlocking {
        val tile = open(sw("switch.fan", "on", "Fan"))
        coEvery { repo.callService("switch", "turn_off", "switch.fan", any()) } coAnswers {
            feed.emit(live(sw("switch.fan", "off", "Fan")))
        }
        vm.onTap(tile("switch.fan"))
        assertNull(vm.confirm.value)
        await("off") { item("switch.fan")?.on == false }

        feed.emit(live(sw("switch.fan", "on", "Fan")))
        await("on again") { item("switch.fan")?.on == true }
        vm.setAskBeforeOff("switch.fan", true)
        vm.onTap(item("switch.fan")!!)
        assertEquals("switch.fan", vm.confirm.value?.entityId)
        assertTrue("switch.fan" in prefs.askBeforeOff.value)
    }

    @Test
    fun `running a script sends turn_on and does not pretend to know the outcome`() = runBlocking {
        val tile = open(HaState("script.movie", "off", mapOf("friendly_name" to JsonPrimitive("Movie"))))
        coEvery { repo.callService("script", "turn_on", "script.movie", any()) } returns Unit
        vm.onTap(tile("script.movie"))
        await("message") { messages.isNotEmpty() }
        assertEquals("Started Movie", messages.single())
        assertFalse("script.movie" in vm.busy.value)
    }

    // ---- the newer domains share the same path ----

    private fun plain(id: String, state: String, name: String, vararg attrs: Pair<String, kotlinx.serialization.json.JsonElement>) =
        HaState(id, state, mapOf("friendly_name" to JsonPrimitive(name)) + attrs)

    @Test
    fun `pressing a button sends press and says so`() = runBlocking {
        val tile = open(plain("button.doorbell", "unknown", "Doorbell"))
        coEvery { repo.callService("button", "press", "button.doorbell", any()) } returns Unit
        vm.onTap(tile("button.doorbell"))
        await("message") { messages.isNotEmpty() }
        assertEquals("Pressed Doorbell", messages.single())
        assertNull(vm.confirm.value)
    }

    @Test
    fun `a button with a protected name asks first`() = runBlocking {
        val tile = open(plain("button.restart_router", "unknown", "Restart router"))
        vm.onTap(tile("button.restart_router"))
        assertEquals("button.restart_router", vm.confirm.value?.entityId)
        coVerify(exactly = 0) { repo.callService(any(), any(), any(), any()) }
        coEvery { repo.callService("button", "press", "button.restart_router", any()) } returns Unit
        vm.confirmOff()
        await("sent") { messages.isEmpty() && vm.confirm.value == null }
        coVerify(timeout = 5_000, exactly = 1) { repo.callService("button", "press", "button.restart_router", any()) }
    }

    @Test
    fun `a lock asks, and the yes sends the unlock`() = runBlocking {
        open(plain("lock.front", "locked", "Front door"))
        vm.command(com.hermes.agent.data.homeassistant.HaCommands.lock("lock.front", lock = false), "Front door")
        assertEquals("Unlock Front door?", vm.confirm.value?.title)
        coVerify(exactly = 0) { repo.callService(any(), any(), any(), any()) }
        coEvery { repo.callService("lock", "unlock", "lock.front", any()) } coAnswers {
            feed.emit(live(plain("lock.front", "unlocked", "Front door")))
        }
        vm.confirmOff()
        await("unlocked") { item("lock.front")?.on == false }
        coVerify(exactly = 1) { repo.callService("lock", "unlock", "lock.front", any()) }
    }

    private fun aircon(target: Double) = plain(
        "climate.ac", "cool", "Bedroom AC",
        "supported_features" to JsonPrimitive(1),
        "temperature" to JsonPrimitive(target),
        "current_temperature" to JsonPrimitive(27.0),
    )

    @Test
    fun `a new target temperature shows at once and settles when HA follows`() = runBlocking {
        open(aircon(24.0))
        var shown: Double? = null
        coEvery { repo.callService("climate", "set_temperature", "climate.ac", any()) } coAnswers {
            await("optimistic") { item("climate.ac")?.state?.attrNumber("temperature") == 22.0 }
            shown = item("climate.ac")?.state?.attrNumber("temperature")
            feed.emit(live(aircon(22.0)))
        }
        vm.command(com.hermes.agent.data.homeassistant.HaCommands.climateTemperature("climate.ac", 22.0), "Bedroom AC")
        await("shown") { shown == 22.0 }
        await("settled") { item("climate.ac")?.state?.attrNumber("temperature") == 22.0 && vm.state.value is HaScreenState.Content }
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `a refused target temperature rolls back and says why`() = runBlocking {
        open(aircon(24.0))
        coEvery { repo.callService("climate", "set_temperature", "climate.ac", any()) } coAnswers {
            await("optimistic") { item("climate.ac")?.state?.attrNumber("temperature") == 22.0 }
            throw HaCommandException("not_allowed", "Out of range")
        }
        vm.command(com.hermes.agent.data.homeassistant.HaCommands.climateTemperature("climate.ac", 22.0), "Bedroom AC")
        await("message") { messages.isNotEmpty() }
        await("rolled back") { item("climate.ac")?.state?.attrNumber("temperature") == 24.0 }
        assertTrue(messages.single().contains("Couldn't set the temperature of Bedroom AC"))
        assertTrue(messages.single().contains("Out of range"))
    }

    @Test
    fun `an automation can be run now`() = runBlocking {
        open(plain("automation.nightly", "on", "Nightly"))
        coEvery { repo.callService("automation", "trigger", "automation.nightly", any()) } returns Unit
        vm.command(com.hermes.agent.data.homeassistant.HaCommands.trigger("automation.nightly"), "Nightly", "Started Nightly")
        await("message") { messages.isNotEmpty() }
        assertEquals("Started Nightly", messages.single())
    }
}
