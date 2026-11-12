package com.hermes.agent.data.presence

import com.hermes.agent.data.remote.TailnetNode
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OkHttpHaPresenceHttpTest {

    private lateinit var server: MockWebServer
    private lateinit var tailnet: TailnetNode
    private lateinit var http: OkHttpHaPresenceHttp
    private var wrapped = 0

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        tailnet = mockk()
        every { tailnet.wrap(any()) } answers { wrapped++; firstArg() }
        http = OkHttpHaPresenceHttp(tailnet)
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `the webhook is a POST with an empty body, through the tailnet wrapper`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val reply = http.postEmpty(server.url("/api/webhook/synthetic-id").toString())
        assertEquals(200, reply.code)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/webhook/synthetic-id", req.path)
        assertEquals(0L, req.bodySize)
        assertNull(req.getHeader("Authorization"))
        assertEquals(1, wrapped)
    }

    @Test
    fun `the read-back sends the bearer token`() = runTest {
        server.enqueue(MockResponse().setBody("""{"state":"on"}"""))
        val reply = http.get(server.url("/api/states/input_boolean.demo").toString(), "tok")
        assertEquals("""{"state":"on"}""", reply.body)
        assertEquals("Bearer tok", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `redirects are not followed, so the id and token cannot be sent elsewhere`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/elsewhere").toString()))
        val reply = http.postEmpty(server.url("/api/webhook/synthetic-id").toString())
        assertEquals(302, reply.code)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a bad URL fails without echoing it`() = runTest {
        try {
            http.postEmpty("not a url with synthetic-id")
            org.junit.Assert.fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("invalid request", e.message)
        }
    }

    @Test
    fun `the client has no interceptors of its own, in particular no logger`() {
        val field = OkHttpHaPresenceHttp::class.java.getDeclaredField("base").apply { isAccessible = true }
        val client = field.get(http) as OkHttpClient
        assertTrue(client.interceptors.isEmpty())
        assertTrue(client.networkInterceptors.isEmpty())
        assertEquals(false, client.followRedirects)
    }
}
