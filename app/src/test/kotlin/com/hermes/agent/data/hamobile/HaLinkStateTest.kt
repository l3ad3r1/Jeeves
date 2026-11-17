package com.hermes.agent.data.hamobile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.data.presence.ReversingCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaLinkStateTest {

    @Test
    fun `state maps to the notification text`() {
        assertEquals("Connecting...", haLinkText(HaLinkState.Connecting, 0))
        assertEquals("Connected: notifications will arrive", haLinkText(HaLinkState.Connected, 0))
        assertEquals("Reconnecting in 8s", haLinkText(HaLinkState.Reconnecting(10_000), 2_000))
        assertEquals("Reconnecting in 1s", haLinkText(HaLinkState.Reconnecting(2_001), 2_000))
        assertEquals("Reconnecting...", haLinkText(HaLinkState.Reconnecting(1_000), 2_000))
        assertEquals("Stopped: token rejected", haLinkText(HaLinkState.Stopped("token rejected"), 0))
    }

    @Test
    fun `a new process is never connected even if the last one was`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val prefs = context.getSharedPreferences("ha_link_test_${System.nanoTime()}", Context.MODE_PRIVATE)
        val first = HaMobileStore(prefs, ReversingCipher())
        first.saveRegistration("hook")
        first.setLink(HaLinkState.Connected)
        first.recordLinkAlive(1234L)
        // The process dies without cleanup; the next one reads the same prefs.
        val second = HaMobileStore(prefs, ReversingCipher())
        assertEquals(HaLinkState.Stopped(HA_LINK_NOT_RUNNING), second.link.value)
        assertFalse(second.state().channelConnected)
        assertEquals(1234L, second.state().lastLinkAt)
        assertEquals("Stopped: service not running", haLinkText(second.link.value, 0))
    }

    @Test
    fun `a start failure is classified and gets the open Jeeves message`() {
        class ForegroundServiceStartNotAllowedException : IllegalStateException("not allowed")
        val blocked = haStartFailure(ForegroundServiceStartNotAllowedException())
        assertEquals(HaStartFailureKind.BACKGROUND_NOT_ALLOWED, blocked.kind)
        assertEquals("Home Assistant link stopped — open Jeeves to reconnect", blocked.status)
        assertEquals(HaStartFailureKind.BACKGROUND_NOT_ALLOWED, haStartFailure(IllegalStateException("app is in background")).kind)
        assertEquals(HaStartFailureKind.NOT_PERMITTED, haStartFailure(SecurityException("x")).kind)
        assertEquals(HaStartFailureKind.OTHER, haStartFailure(RuntimeException("x")).kind)
    }

    @Test
    fun `the start-failure error is cleared by a successful start but other errors are kept`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = HaMobileStore(context.getSharedPreferences("ha_link_test2_${System.nanoTime()}", Context.MODE_PRIVATE), ReversingCipher())
        store.recordChannelError(HA_LINK_STOPPED_OPEN_JEEVES, 1L)
        store.clearStartFailure()
        assertEquals("", store.state().channelError)
        store.recordChannelError("Home Assistant rejected the access token", 2L)
        store.clearStartFailure()
        assertEquals("Home Assistant rejected the access token", store.state().channelError)
    }

    @Test
    fun `location hint explains Only this time and is absent when fully allowed`() {
        assertNull(haLocationHint(fineGranted = true, backgroundGranted = true))
        assertTrue(haLocationHint(true, false)!!.contains("Allow all the time"))
        assertTrue(haLocationHint(true, false)!!.contains("not Only this time"))
        assertTrue(haLocationHint(false, false)!!.contains("notifications still arrive"))
    }
}
