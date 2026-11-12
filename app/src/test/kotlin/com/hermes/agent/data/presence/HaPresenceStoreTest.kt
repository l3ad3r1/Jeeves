package com.hermes.agent.data.presence

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaPresenceStoreTest {

    private val id = "Secret_Id-0123"
    private lateinit var prefs: SharedPreferences
    private lateinit var store: HaPresenceStore

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences("ha_presence_test_${System.nanoTime()}", Context.MODE_PRIVATE)
        store = HaPresenceStore(prefs, ReversingCipher())
    }

    @Test
    fun `everything defaults to off and empty, and nothing is stored`() {
        assertFalse(store.enabled)
        assertEquals("", store.homeCheck)
        assertEquals("", store.tailnetHost)
        assertEquals(8123, store.tailnetPort)
        assertEquals("", store.checkEntity)
        assertFalse(store.hasWebhook(WebhookKind.ARRIVED))
        assertFalse(store.hasWebhook(WebhookKind.LEFT))
        assertNull(store.config())
        assertEquals(PresenceSnapshot(), store.loadSnapshot())
        assertTrue(prefs.all.isEmpty())
        val state = store.state()
        assertFalse(state.enabled)
        assertNull(state.detected)
        assertEquals("", state.lastResult)
    }

    @Test
    fun `a pasted URL stores only the sealed id`() {
        assertEquals(WebhookSave.SAVED, store.setWebhook(WebhookKind.ARRIVED, "http://anything.example/api/webhook/$id/"))
        val raw = prefs.getString("ha_presence_hook_arrived", null)
        assertEquals("sealed:" + id.reversed(), raw)
        assertNotEquals(id, raw)
        assertTrue(prefs.all.values.none { it.toString().contains("anything.example") })
        assertEquals(id, store.webhookId(WebhookKind.ARRIVED))
        assertTrue(store.hasWebhook(WebhookKind.ARRIVED))
        assertFalse(store.hasWebhook(WebhookKind.LEFT))
    }

    @Test
    fun `a bare id is accepted and junk is refused without storing anything`() {
        assertEquals(WebhookSave.SAVED, store.setWebhook(WebhookKind.LEFT, "  $id  "))
        assertEquals(id, store.webhookId(WebhookKind.LEFT))
        assertEquals(WebhookSave.INVALID, store.setWebhook(WebhookKind.ARRIVED, "http://anything.example/not-a-webhook"))
        assertFalse(store.hasWebhook(WebhookKind.ARRIVED))
        // A refused paste does not wipe an id that was already saved.
        assertEquals(WebhookSave.INVALID, store.setWebhook(WebhookKind.LEFT, "two words"))
        assertEquals(id, store.webhookId(WebhookKind.LEFT))
    }

    @Test
    fun `the id is not readable from the UI state, its text or the state flow`() = runBlocking {
        store.setWebhook(WebhookKind.ARRIVED, id)
        store.setWebhook(WebhookKind.LEFT, "http://h.example/api/webhook/$id")
        val state = store.state()
        assertTrue(state.hasArrivedWebhook)
        assertTrue(state.hasLeftWebhook)
        assertFalse(state.toString().contains(id))
        val flowState = store.stateFlow().first()
        assertTrue(flowState.hasArrivedWebhook && flowState.hasLeftWebhook)
        assertFalse(flowState.toString().contains(id))
        assertFalse(flowState.toString().contains(id.reversed()))
        // The result line and the config summary never hold it either.
        store.recordResult("09:41 left -> reported, confirmed (entity off)", 1L)
        assertFalse(store.lastResult.contains(id))
    }

    @Test
    fun `a cipher that cannot seal is refused rather than storing the id in the clear`() {
        val plain = HaPresenceStore(prefs, com.hermes.agent.data.settings.PlaintextSecretCipher())
        assertEquals(WebhookSave.NOT_SEALED, plain.setWebhook(WebhookKind.ARRIVED, id))
        assertFalse(plain.hasWebhook(WebhookKind.ARRIVED))
        assertTrue(prefs.all.values.none { it.toString().contains(id) })
    }

    @Test
    fun `clearing a webhook removes it`() {
        store.setWebhook(WebhookKind.ARRIVED, id)
        store.clearWebhook(WebhookKind.ARRIVED)
        assertFalse(store.hasWebhook(WebhookKind.ARRIVED))
        assertEquals("", store.webhookId(WebhookKind.ARRIVED))
    }

    @Test
    fun `config needs a valid home check and carries the rest`() {
        store.homeCheck = "not valid"
        assertNull(store.config())
        store.homeCheck = " 192.0.2.7:8123 "
        store.tailnetHost = "HTTP://Ha.Example.ts.net:8123/"
        store.tailnetPort = 9000
        store.checkEntity = " Input_Boolean.Demo "
        val config = store.config()!!
        assertEquals(HostPort("192.0.2.7", 8123), config.probe)
        assertEquals("ha.example.ts.net", config.tailnetHost)
        assertEquals(9000, config.tailnetPort)
        assertEquals("input_boolean.demo", config.checkEntity)
    }

    @Test
    fun `the snapshot round-trips and clears`() {
        val s = PresenceSnapshot(PresenceState.AWAY, PresenceState.HOME, awaySince = 5L, lastAttemptAt = 9L, lastAttemptOk = false)
        store.saveSnapshot(s)
        assertEquals(s, store.loadSnapshot())
        assertEquals(PresenceState.AWAY, store.state().detected)
        store.clearSnapshot()
        assertEquals(PresenceSnapshot(), store.loadSnapshot())
    }

    @Test
    fun `the state flow follows changes`() = runBlocking {
        store.enabled = true
        store.recordResult("09:41 arrived -> reported, confirmed (entity on)", 7L)
        val s = store.stateFlow().first()
        assertTrue(s.enabled)
        assertEquals(7L, s.lastResultAt)
        assertEquals("09:41 arrived -> reported, confirmed (entity on)", s.lastResult)
    }
}
