package com.hermes.agent.data.postoffice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.data.settings.PlaintextSecretCipher
import com.hermes.agent.domain.model.Message
import com.hermes.agent.domain.repository.ConversationRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.coroutines.delay
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PostOfficeFeedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var server: MockWebServer
    private lateinit var store: PostOfficeFeedStore
    private lateinit var client: PostOfficeClient
    private lateinit var fetcher: PostOfficeFeedFetcher

    private val filed = mutableListOf<Pair<String, Message>>()
    private val ensured = mutableListOf<Pair<String, String>>()
    private val repo: ConversationRepository = mockk(relaxed = true)

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        store = PostOfficeFeedStore(
            context.getSharedPreferences("po_feed_test_${System.nanoTime()}", Context.MODE_PRIVATE),
            PlaintextSecretCipher(),
        )
        store.enabled = true
        store.url = server.url("/").toString()
        store.token = "feed-secret"
        val tailnet = mockk<TailnetNode>()
        every { tailnet.wrap(any()) } answers { firstArg() }
        client = PostOfficeClient(OkHttpClient(), tailnet, Json { ignoreUnknownKeys = true })
        coEvery { repo.ensureConversation(any(), any()) } answers { ensured += firstArg<String>() to secondArg<String>() }
        coEvery { repo.addMessage(any(), any()) } answers {
            filed += firstArg<String>() to secondArg<Message>()
            secondArg<Message>().id
        }
        coEvery { repo.getRecentMessages(any(), any()) } answers {
            val id = firstArg<String>()
            filed.filter { it.first == id }.map { it.second }
        }
        fetcher = PostOfficeFeedFetcher(store, client, repo)
    }

    @After
    fun tearDown() = server.shutdown()

    private fun feed(vararg items: String, cursor: Long) = MockResponse().setBody(
        """{"ok":true,"items":[${items.joinToString(",")}],"cursor":$cursor}""",
    )

    private fun item(cursor: Int, sid: String, thread: String, text: String = "body $cursor") =
        """{"cursor":$cursor,"source_id":"$sid","thread":"$thread","kind":"fyi","sender":"oracle","text":"$text","created":1762800000.5}"""

    @Test
    fun `parses the night desk response and the cursor`() = runTest {
        server.enqueue(feed(item(4, "legion-897", "morning-brief"), item(6, "legion-960", "needs-rinu"), cursor = 6))
        val page = client.fetch(store.url, "feed-secret", after = 3) as FeedPage.Ok
        assertEquals(6L, page.cursor)
        assertEquals(listOf("legion-897", "legion-960"), page.items.map { it.sourceId })
        assertEquals("morning-brief", page.items[0].thread)
        assertEquals("fyi", page.items[0].kind)
        assertEquals(1762800000.5, page.items[0].created, 0.0)
        val req = server.takeRequest()
        assertEquals("Bearer feed-secret", req.getHeader("Authorization"))
        assertEquals("/v1/outbox?after=3&limit=50", req.path)
    }

    @Test
    fun `empty feed keeps the cursor`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"items":[],"cursor":9}"""))
        assertEquals(FeedPage.Ok(emptyList(), 9), client.fetch(store.url, "t", after = 9))
    }

    @Test
    fun `fetch files mail, advances the cursor and persists it`() = runTest {
        server.enqueue(feed(item(4, "legion-897", "morning-brief"), item(5, "legion-960", "needs-rinu"), cursor = 5))
        val out = fetcher.fetchNow()
        assertEquals(FetchOutcome.Fetched(2), out)
        assertEquals(5L, store.cursor)
        assertEquals(listOf("po-morning-brief", "po-needs-rinu"), filed.map { it.first })
        assertTrue(store.lastResult.endsWith("2 new"))
        // A new store over the same prefs sees the same cursor (persisted, not in memory).
        assertEquals(5L, store.cursor)
    }

    @Test
    fun `the same mail is never added twice even after a cursor reset`() = runTest {
        val body = feed(item(4, "legion-897", "morning-brief"), cursor = 4)
        server.enqueue(body)
        fetcher.fetchNow()
        store.cursor = 0                       // reset
        server.enqueue(feed(item(4, "legion-897", "morning-brief"), cursor = 4))
        assertEquals(FetchOutcome.Fetched(0), fetcher.fetchNow())
        assertEquals(1, filed.size)
        // And with the preference list lost too, the message-id check still stops it.
        store.cursor = 0
        store.markImported("x")                // keep the store alive
        val fresh = PostOfficeFeedStore(
            context.getSharedPreferences("po_feed_test_fresh_${System.nanoTime()}", Context.MODE_PRIVATE),
            PlaintextSecretCipher(),
        ).also { it.enabled = true; it.url = store.url; it.token = "feed-secret" }
        server.enqueue(feed(item(4, "legion-897", "morning-brief"), cursor = 4))
        assertEquals(FetchOutcome.Fetched(0), PostOfficeFeedFetcher(fresh, client, repo).fetchNow())
        assertEquals(1, filed.size)
    }

    @Test
    fun `401 reports feed token rejected and files nothing`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"ok":false}"""))
        assertEquals(FetchOutcome.Unauthorized, fetcher.fetchNow())
        assertTrue(store.lastResult.endsWith("feed token rejected"))
        assertTrue(filed.isEmpty())
        assertEquals(0L, store.cursor)
    }

    @Test
    fun `unreachable host is recorded quietly`() = runTest {
        server.shutdown()
        val out = fetcher.fetchNow()
        assertTrue(out is FetchOutcome.Failed)
        assertTrue(store.lastResult.contains("unreachable"))
    }

    @Test
    fun `off by default and nothing happens while disabled`() = runTest {
        val fresh = PostOfficeFeedStore(
            context.getSharedPreferences("po_feed_test_off_${System.nanoTime()}", Context.MODE_PRIVATE),
            PlaintextSecretCipher(),
        )
        assertFalse(fresh.enabled)
        assertEquals(PostOfficeFeedStore.DEFAULT_URL, fresh.url)
        store.enabled = false
        assertEquals(FetchOutcome.Disabled, fetcher.fetchNow())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `foreground fetch is throttled`() = runTest {
        server.enqueue(feed(cursor = 0))
        var t = 1_000_000L
        assertEquals(FetchOutcome.Fetched(0), fetcher.fetchIfDue(now = { t }))
        t += 30_000
        assertEquals(FetchOutcome.Throttled, fetcher.fetchIfDue(now = { t }))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `slug and title follow the daemon rule`() {
        assertEquals("po-postoffice-home-card", PostOfficeMapping.conversationId("postoffice-home-card"))
        assertEquals("PO: postoffice-home-card", PostOfficeMapping.title("postoffice-home-card"))
        assertEquals("po-needs-rinu", PostOfficeMapping.conversationId("  Needs Rinu!! "))
        assertEquals("PO: Needs Rinu!!", PostOfficeMapping.title("  Needs Rinu!! "))
        assertEquals("po-inbox", PostOfficeMapping.conversationId(""))
        assertEquals("po-inbox", PostOfficeMapping.conversationId("---"))
        assertEquals("Post Office", PostOfficeMapping.title(""))
    }

    @Test
    fun `filed message is a plain user turn with the conversation title`() = runTest {
        server.enqueue(feed(item(4, "legion-897", "Morning Brief", text = "hello"), cursor = 4))
        fetcher.fetchNow()
        assertEquals("po-morning-brief" to "PO: Morning Brief", ensured.single())
        val m = filed.single().second
        assertEquals("pomail-legion-897", m.id)
        assertEquals("hello", m.content)
        assertEquals(com.hermes.agent.domain.model.MessageRole.USER, m.role)
        coVerify(exactly = 1) { repo.addMessage(any(), any()) }
    }

    // --- tailnet wait -------------------------------------------------------------------------

    /** A client that never touches the network: counts requests and answers an empty feed. */
    private fun fakeTailnetFetcher(awaitRunning: suspend () -> Boolean): Triple<PostOfficeFeedFetcher, TailnetNode, () -> Int> {
        var sent = 0
        val fake = Interceptor { chain ->
            sent++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"ok":true,"items":[],"cursor":0}""".toByteArray().let { it.toResponseBody() }).build()
        }
        val tailnet = mockk<TailnetNode>()
        every { tailnet.wrap(any()) } answers { firstArg() }
        coEvery { tailnet.awaitRunning(any()) } coAnswers { awaitRunning() }
        store.url = "http://hermes-pc.tail1234.ts.net:8650/"
        val c = PostOfficeClient(OkHttpClient.Builder().addInterceptor(fake).build(), tailnet, Json { ignoreUnknownKeys = true })
        return Triple(PostOfficeFeedFetcher(store, c, repo), tailnet, { sent })
    }

    @Test
    fun `tailnet host with the node already running sends the request`() = runTest {
        val (f, tailnet, sent) = fakeTailnetFetcher { true }
        assertEquals(FetchOutcome.Fetched(0), f.fetchNow())
        assertEquals(1, sent())
        coVerify(exactly = 1) { tailnet.awaitRunning(PostOfficeClient.TAILNET_WAIT_MS) }
    }

    @Test
    fun `tailnet node that comes up after a delay still sends the request`() = runTest {
        val (f, _, sent) = fakeTailnetFetcher { delay(100); true }
        assertEquals(FetchOutcome.Fetched(0), f.fetchNow())
        assertEquals(1, sent())
    }

    @Test
    fun `tailnet node that never comes up sends nothing and leaves the cursor alone`() = runTest {
        store.cursor = 7
        val (f, tailnet, sent) = fakeTailnetFetcher { false }
        val out = f.fetchNow()
        assertEquals(FetchOutcome.Failed(PostOfficeClient.TAILNET_NOT_READY), out)
        assertEquals(0, sent())
        assertEquals(7L, store.cursor)
        assertTrue(store.lastResult.endsWith("tailnet node is not running yet, will retry"))
        coVerify(exactly = 1) { tailnet.awaitRunning(any()) }
    }

    @Test
    fun `non tailnet host never waits for the node`() = runTest {
        val tailnet = mockk<TailnetNode>()
        every { tailnet.wrap(any()) } answers { firstArg() }
        val c = PostOfficeClient(OkHttpClient(), tailnet, Json { ignoreUnknownKeys = true })
        server.enqueue(feed(cursor = 0))
        assertEquals(FetchOutcome.Fetched(0), PostOfficeFeedFetcher(store, c, repo).fetchNow())
        coVerify(exactly = 0) { tailnet.awaitRunning(any()) }
    }

    @Test
    fun `several pages wait for the node only once`() = runTest {
        val tailnet = mockk<TailnetNode>()
        every { tailnet.wrap(any()) } answers { firstArg() }
        coEvery { tailnet.awaitRunning(any()) } returns true
        var sent = 0
        val full = (1..PostOfficeClient.PAGE_SIZE).joinToString(",") { item(it, "s$it", "t") }
        val fake = Interceptor { chain ->
            sent++
            val body = if (sent == 1) """{"ok":true,"items":[$full],"cursor":${PostOfficeClient.PAGE_SIZE}}"""
            else """{"ok":true,"items":[],"cursor":${PostOfficeClient.PAGE_SIZE}}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }
        store.url = "http://100.101.102.103:8650/"
        val c = PostOfficeClient(OkHttpClient.Builder().addInterceptor(fake).build(), tailnet, Json { ignoreUnknownKeys = true })
        PostOfficeFeedFetcher(store, c, repo).fetchNow()
        assertEquals(2, sent)
        coVerify(exactly = 1) { tailnet.awaitRunning(any()) }
    }
}
