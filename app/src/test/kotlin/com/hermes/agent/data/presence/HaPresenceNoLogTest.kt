package com.hermes.agent.data.presence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber
import java.io.File
import java.io.IOException

/**
 * No code path logs the webhook id. Two angles: run every failure path with a log tree planted and
 * grep everything it saw, and scan the feature's sources for log calls that could carry a URL.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaPresenceNoLogTest {

    private val arrivedId = "ArrivedSecretIdZ9"
    private val leftId = "LeftSecretIdY8"
    private val logged = mutableListOf<String>()
    private val tree = object : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            logged += "$tag|$message|${t?.let { it.javaClass.name + ":" + it.message + ":" + it.stackTraceToString() }}"
        }
    }

    private lateinit var store: HaPresenceStore
    private val reprobes = mutableListOf<Long>()
    private var now = 1_700_000_000_000L

    @Before
    fun setUp() {
        Timber.plant(tree)
        val context: Context = ApplicationProvider.getApplicationContext()
        store = HaPresenceStore(context.getSharedPreferences("ha_nolog_${System.nanoTime()}", Context.MODE_PRIVATE), ReversingCipher())
        store.enabled = true
        store.homeCheck = "192.0.2.7:8123"
        store.tailnetHost = "homeassistant.example.ts.net"
        store.setWebhook(WebhookKind.ARRIVED, "http://x.example/api/webhook/$arrivedId")
        store.setWebhook(WebhookKind.LEFT, leftId)
        store.checkEntity = "input_boolean.demo"
    }

    @After
    fun tearDown() = Timber.uprootAll()

    private fun runnerWith(http: FakeHttp, net: FakeHomeNet, link: FakeLink = FakeLink()) = HaPresenceRunner(
        store, HaPresenceProbe({ net.factory }), HaPresenceReporter(store, link, http) { "tok" }, { reprobes += it },
    )

    @Test
    fun `no failure path writes the id to a log, a result line or the state`() = runTest {
        val scenarios = listOf(
            FakeHttp(failWith = { url -> IOException("connect failed for $url") }),
            FakeHttp(failWith = { url -> IllegalStateException("bad state for $url") }),
            FakeHttp(postReply = HttpReply(500, "error mentioning $arrivedId and $leftId")),
            FakeHttp(states = listOf(HttpReply(200, "state of $leftId"))),
            FakeHttp(),
        )
        for (http in scenarios) {
            for (up in listOf(true, false)) {
                val net = FakeHomeNet(up)
                val runner = runnerWith(http, net)
                store.clearSnapshot()
                runner.run(force = true) { now }
                now += 1_000
            }
        }
        // Tailnet down and offline paths too.
        runnerWith(FakeHttp(), FakeHomeNet(true), FakeLink(tailnetUp = false)).run(force = true) { now }
        runnerWith(FakeHttp(), FakeHomeNet(true), FakeLink(online = false)).run(force = true) { now }

        val everything = logged + store.lastResult + store.state().toString() + store.loadSnapshot().toString()
        for (id in listOf(arrivedId, leftId, arrivedId.reversed(), leftId.reversed())) {
            assertTrue("a log, result or state mentioned a webhook id", everything.none { it.contains(id) })
        }
        assertTrue(store.lastResult.isNotBlank())
    }

    @Test
    fun `the unexpected-failure log line names the exception class and nothing else`() = runTest {
        val http = FakeHttp(failWith = { url -> IllegalStateException("secret in $url") })
        runnerWith(http, FakeHomeNet(true)).run(force = true) { now }
        val lines = logged.filter { it.contains("report failed") }
        assertEquals(1, lines.size)
        assertTrue(lines.single().startsWith("HaPresence|report failed: IllegalStateException|null"))
    }

    // ---- static scan ----

    private fun source(path: String): String {
        val file = listOf(File(path), File("app/$path")).firstOrNull { it.exists() }
        assertTrue("source not found: $path (cwd ${File(".").absolutePath})", file != null)
        return file!!.readText()
    }

    private val featureSources = listOf(
        "src/main/kotlin/com/hermes/agent/data/presence/HaPresenceInput.kt",
        "src/main/kotlin/com/hermes/agent/data/presence/HaPresenceProbe.kt",
        "src/main/kotlin/com/hermes/agent/data/presence/HaPresenceReporter.kt",
        "src/main/kotlin/com/hermes/agent/data/presence/HaPresenceRunner.kt",
        "src/main/kotlin/com/hermes/agent/data/presence/HaPresenceStateMachine.kt",
        "src/main/kotlin/com/hermes/agent/data/presence/HaPresenceStore.kt",
        "src/main/kotlin/com/hermes/agent/work/HaPresenceWorker.kt",
        "src/main/kotlin/com/hermes/agent/receiver/HaPresenceReceiver.kt",
        "src/main/kotlin/com/hermes/agent/ui/settings/HaPresenceSection.kt",
        "src/main/kotlin/com/hermes/agent/ui/settings/HaPresenceViewModel.kt",
    )

    @Test
    fun `log calls in the feature never carry a URL, a message or a throwable`() {
        val logCall = Regex("""(Timber\.|\bLog\.|println|printStackTrace)""")
        val risky = Regex("""(?i)(url|webhook|\.message|localizedMessage|\$\{?(e|it|t)\}?[^.\w]|\.w\(\s*(it|e|t)\s*[,)]|\.e\(\s*(it|e|t)\s*[,)])""")
        val offenders = featureSources.flatMap { path ->
            source(path).lines().withIndex()
                .filter { (_, line) -> logCall.containsMatchIn(line) && !line.trimStart().startsWith("*") && !line.trimStart().startsWith("//") }
                .filter { (_, line) -> risky.containsMatchIn(line) }
                .map { (i, line) -> "$path:${i + 1}: ${line.trim()}" }
        }
        assertTrue("risky log calls:\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }

    @Test
    fun `the feature has at least the log calls this scan is guarding`() {
        val count = featureSources.sumOf { path -> source(path).lines().count { it.contains("Timber.") } }
        assertTrue("expected some Timber calls, found $count", count >= 4)
    }

    @Test
    fun `the webhook client has no logging interceptor and is not the shared client`() {
        val reporterSource = source("src/main/kotlin/com/hermes/agent/data/presence/HaPresenceReporter.kt")
        assertFalse(reporterSource.contains("HttpLoggingInterceptor"))
        assertFalse(reporterSource.contains("addInterceptor"))
        assertTrue(reporterSource.contains("followRedirects(false)"))
    }
}
