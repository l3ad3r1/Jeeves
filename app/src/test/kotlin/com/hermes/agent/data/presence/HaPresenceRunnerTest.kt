package com.hermes.agent.data.presence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory

/** A Wi-Fi whose home device answers or not at will. */
class FakeHomeNet(var up: Boolean = true) {
    val factory = object : SocketFactory() {
        override fun createSocket(): Socket = object : Socket() {
            override fun connect(endpoint: SocketAddress, timeout: Int) {
                if (!up) throw ConnectException("refused")
            }
        }
        override fun createSocket(host: String?, port: Int): Socket = createSocket()
        override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int): Socket = createSocket()
        override fun createSocket(host: InetAddress?, port: Int): Socket = createSocket()
        override fun createSocket(address: InetAddress?, port: Int, local: InetAddress?, localPort: Int): Socket = createSocket()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaPresenceRunnerTest {

    private val t0 = 1_700_000_000_000L
    private var now = t0
    private lateinit var store: HaPresenceStore
    private lateinit var net: FakeHomeNet
    private lateinit var link: FakeLink
    private lateinit var http: FakeHttp
    private lateinit var runner: HaPresenceRunner
    private val reprobes = mutableListOf<Long>()

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        store = HaPresenceStore(context.getSharedPreferences("ha_run_${System.nanoTime()}", Context.MODE_PRIVATE), ReversingCipher())
        store.enabled = true
        store.homeCheck = "192.0.2.7:8123"
        store.tailnetHost = "homeassistant.example.ts.net"
        store.setWebhook(WebhookKind.ARRIVED, "arrivedId_0001")
        store.setWebhook(WebhookKind.LEFT, "leftId_0002")
        store.checkEntity = "input_boolean.demo"
        net = FakeHomeNet()
        link = FakeLink()
        http = FakeHttp()
        runner = HaPresenceRunner(
            store,
            HaPresenceProbe({ net.factory }),
            HaPresenceReporter(store, link, http) { "tok" },
            { delay -> reprobes += delay },
        )
    }

    private suspend fun run(force: Boolean = false) = runner.run(force) { now }

    @Test
    fun `off does nothing at all`() = runTest {
        store.enabled = false
        assertEquals(PresenceRunResult.Disabled, run())
        assertTrue(http.posts.isEmpty())
        assertEquals(0L, store.lastCheckAt)
        assertEquals(PresenceSnapshot(), store.loadSnapshot())
    }

    @Test
    fun `a missing home check is reported in the result line`() = runTest {
        store.homeCheck = ""
        assertEquals(PresenceRunResult.NotConfigured, run())
        assertTrue(store.lastResult.contains("not configured"))
        assertTrue(http.posts.isEmpty())
    }

    @Test
    fun `first run at home reports arrived once, confirmed, and then stays quiet`() = runTest {
        http.states = listOf(stateBody("on"))
        run()
        assertEquals(1, http.posts.size)
        assertTrue(store.lastResult.endsWith("arrived -> reported, confirmed (entity on)"))
        assertEquals(PresenceState.HOME, store.loadSnapshot().reported)
        assertEquals(PresenceState.HOME, store.state().detected)

        repeat(3) { now += 900_000; run() }
        assertEquals("no duplicate reports", 1, http.posts.size)
        assertEquals(now, store.lastCheckAt)
    }

    @Test
    fun `leaving is held for the debounce window, then reported`() = runTest {
        http.states = listOf(stateBody("on"))
        run()                                   // arrived
        http.states = listOf(stateBody("off"))
        net.up = false
        now += 3_600_000
        run()                                   // first failed probe
        assertEquals(1, http.posts.size)
        assertEquals(listOf(HaPresenceStateMachine.REPROBE_INTERVAL_MS), reprobes)
        assertEquals("still shown as at home until the window passes", PresenceState.HOME, store.loadSnapshot().reported)

        now += HaPresenceStateMachine.REPROBE_INTERVAL_MS; run()
        now += HaPresenceStateMachine.REPROBE_INTERVAL_MS; run()
        assertEquals(1, http.posts.size)
        now += HaPresenceStateMachine.AWAY_DEBOUNCE_MS - 2 * HaPresenceStateMachine.REPROBE_INTERVAL_MS
        run()                                   // window over
        assertEquals(2, http.posts.size)
        assertTrue(http.posts.last().endsWith("/api/webhook/leftId_0002"))
        assertTrue(store.lastResult.endsWith("left -> reported, confirmed (entity off)"))
        assertEquals(PresenceState.AWAY, store.state().detected)
    }

    @Test
    fun `coming back before the window ends reports nothing`() = runTest {
        http.states = listOf(stateBody("on"))
        run()
        net.up = false
        now += 3_600_000; run()
        net.up = true
        now += 30_000; run()
        assertEquals(1, http.posts.size)
        assertEquals(0L, store.loadSnapshot().awaySince)
    }

    @Test
    fun `an unconfirmed report is retried on a later run`() = runTest {
        http.states = listOf(stateBody("off"))  // entity stays off: arrival not confirmed
        run()
        assertTrue(store.lastResult.endsWith("arrived -> reported, NOT confirmed (entity is off)"))
        assertEquals(null, store.loadSnapshot().reported)

        now += 60_000; run()
        assertEquals("too soon to retry", 1, http.posts.size)

        http.states = listOf(stateBody("on"))
        now += HaPresenceStateMachine.FAILURE_RETRY_INTERVAL_MS; run()
        assertEquals(2, http.posts.size)
        assertTrue(store.lastResult.endsWith("arrived -> reported, confirmed (entity on)"))
        now += 900_000; run()
        assertEquals(2, http.posts.size)
    }

    @Test
    fun `a tailnet that is down is recorded as not reported and retried later`() = runTest {
        link.tailnetUp = false
        run()
        assertTrue(store.lastResult, store.lastResult.contains("arrived -> not reported: tailnet node is not running"))
        assertTrue(http.posts.isEmpty())
        link.tailnetUp = true
        now += HaPresenceStateMachine.FAILURE_RETRY_INTERVAL_MS; run()
        assertEquals(1, http.posts.size)
    }

    @Test
    fun `report now sends the current state even if it was already reported`() = runTest {
        run()
        assertEquals(1, http.posts.size)
        now += 1_000
        run(force = true)
        assertEquals(2, http.posts.size)
        net.up = false
        now += 1_000
        run(force = true)
        assertEquals("away is forced out without the debounce", 3, http.posts.size)
        assertTrue(http.posts.last().endsWith("/api/webhook/leftId_0002"))
    }

    @Test
    fun `an unexpected failure is recorded without crashing the run`() = runTest {
        http.failWith = { IllegalStateException("boom") }
        // IllegalStateException is not an IOException: the runner must still survive and record it.
        val result = run()
        assertTrue(result is PresenceRunResult.Checked)
        assertTrue(store.lastResult, store.lastResult.contains("IllegalStateException"))
        assertEquals(null, store.loadSnapshot().reported)
    }
}
