package com.hermes.agent.data.presence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaPresenceReporterTest {

    private val arrivedId = "arrivedId_0001"
    private val leftId = "leftId_0002"
    private val token = "ha-token-for-test"
    private val host = "homeassistant.example.ts.net"

    private lateinit var store: HaPresenceStore
    private lateinit var link: FakeLink
    private lateinit var http: FakeHttp
    private lateinit var reporter: HaPresenceReporter

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        store = HaPresenceStore(context.getSharedPreferences("ha_rep_${System.nanoTime()}", Context.MODE_PRIVATE), ReversingCipher())
        store.homeCheck = "192.0.2.7:8123"
        store.tailnetHost = host
        store.tailnetPort = 8123
        store.setWebhook(WebhookKind.ARRIVED, arrivedId)
        store.setWebhook(WebhookKind.LEFT, "http://x.example/api/webhook/$leftId")
        store.checkEntity = "input_boolean.demo"
        link = FakeLink()
        http = FakeHttp()
        reporter = HaPresenceReporter(store, link, http) { token }
    }

    @Test
    fun `arrived with the entity on is confirmed`() = runTest {
        http.states = listOf(stateBody("on"))
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.CONFIRMED, r.outcome)
        assertEquals("reported, confirmed (entity on)", r.detail)
        assertTrue(r.outcome.delivered)
        assertEquals(listOf("http://$host:8123/api/webhook/$arrivedId"), http.posts)
        assertEquals("http://$host:8123/api/states/input_boolean.demo", http.gets.single().first)
        assertEquals(token, http.gets.single().second)
        assertEquals(1, link.awaitCalls)
    }

    @Test
    fun `left with the entity off is confirmed and uses the left webhook`() = runTest {
        http.states = listOf(stateBody("off"))
        val r = reporter.report(PresenceState.AWAY)
        assertEquals(ReportOutcome.CONFIRMED, r.outcome)
        assertEquals("reported, confirmed (entity off)", r.detail)
        assertEquals(listOf("http://$host:8123/api/webhook/$leftId"), http.posts)
    }

    @Test
    fun `HTTP 200 with the entity unchanged is not confirmed`() = runTest {
        // The silent failure: Home Assistant answers 200 to a webhook it ignored (local_only).
        http.states = listOf(stateBody("on"))
        val r = reporter.report(PresenceState.AWAY)
        assertEquals(ReportOutcome.NOT_CONFIRMED, r.outcome)
        assertEquals("reported, NOT confirmed (entity is on)", r.detail)
        assertFalse(r.outcome.delivered)
        assertEquals(HaPresenceReporter.READBACK_ATTEMPTS, http.gets.size)
    }

    @Test
    fun `the read-back waits for a slow automation`() = runTest {
        http.states = listOf(stateBody("on"), stateBody("on"), stateBody("off"))
        val r = reporter.report(PresenceState.AWAY)
        assertEquals(ReportOutcome.CONFIRMED, r.outcome)
        assertEquals(3, http.gets.size)
    }

    @Test
    fun `a webhook error status is an error and skips the read-back`() = runTest {
        http.postReply = HttpReply(500, "")
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.HTTP_ERROR, r.outcome)
        assertEquals("webhook answered HTTP 500", r.detail)
        assertTrue(http.gets.isEmpty())
        http.postReply = HttpReply(404, "")
        assertEquals("webhook answered HTTP 404", reporter.report(PresenceState.HOME).detail)
    }

    @Test
    fun `a transport failure is reported by class name only, never by message`() = runTest {
        http.failWith = { url -> SocketTimeoutException("timeout talking to $url") }
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.NETWORK_ERROR, r.outcome)
        assertEquals("unreachable (SocketTimeoutException)", r.detail)
        assertFalse(r.detail.contains(arrivedId))
        assertFalse(r.outcome.delivered)
    }

    @Test
    fun `a failing read-back is not confirmed`() = runTest {
        http.states = listOf(HttpReply(401, ""))
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.NOT_CONFIRMED, r.outcome)
        assertEquals("reported, NOT confirmed (read-back HTTP 401)", r.detail)
    }

    @Test
    fun `unreadable read-back body is not confirmed`() = runTest {
        http.states = listOf(HttpReply(200, "<html>nope</html>"))
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.NOT_CONFIRMED, r.outcome)
        assertTrue(r.detail.contains("NOT confirmed"))
    }

    @Test
    fun `tailnet not running means nothing is sent`() = runTest {
        link.tailnetUp = false
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.TAILNET_DOWN, r.outcome)
        assertTrue(r.detail.contains("tailnet node is not running"))
        assertTrue(http.posts.isEmpty())
        assertFalse(r.outcome.delivered)
    }

    @Test
    fun `no network at all means nothing is sent and the tailnet is not waited for`() = runTest {
        link.online = false
        val r = reporter.report(PresenceState.AWAY)
        assertEquals(ReportOutcome.OFFLINE, r.outcome)
        assertTrue(http.posts.isEmpty())
        assertEquals(0, link.awaitCalls)
    }

    @Test
    fun `without a check entity a 2xx is accepted but marked unverified`() = runTest {
        store.checkEntity = ""
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.ACCEPTED_UNVERIFIED, r.outcome)
        assertEquals("reported (HTTP 200, no check entity set)", r.detail)
        assertTrue(r.outcome.delivered)
        assertTrue(http.gets.isEmpty())
    }

    @Test
    fun `no Home Assistant token means the read-back cannot confirm`() = runTest {
        reporter = HaPresenceReporter(store, link, http) { "  " }
        val r = reporter.report(PresenceState.HOME)
        assertEquals(ReportOutcome.NOT_CONFIRMED, r.outcome)
        assertTrue(r.detail.contains("no Home Assistant token"))
        assertTrue(http.gets.isEmpty())
    }

    @Test
    fun `missing settings are named, and nothing is sent`() = runTest {
        store.clearWebhook(WebhookKind.LEFT)
        assertEquals("the left webhook is not set", reporter.report(PresenceState.AWAY).detail)
        store.tailnetHost = ""
        assertEquals("set the Home Assistant tailnet name", reporter.report(PresenceState.HOME).detail)
        store.tailnetHost = "100.64.0.9"
        // A raw 100.x address would be refused by the app's cleartext policy, so it is refused up front.
        assertEquals(ReportOutcome.NOT_CONFIGURED, reporter.report(PresenceState.HOME).outcome)
        assertTrue(http.posts.isEmpty())
    }

    @Test
    fun `a custom port is used in both URLs`() = runTest {
        store.tailnetPort = 9443
        reporter.report(PresenceState.HOME)
        assertEquals("http://$host:9443/api/webhook/$arrivedId", http.posts.single())
        assertEquals("http://$host:9443/api/states/input_boolean.demo", http.gets.first().first)
    }
}
