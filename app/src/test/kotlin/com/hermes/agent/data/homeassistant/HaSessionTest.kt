package com.hermes.agent.data.homeassistant

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Talks to a scripted fake Home Assistant on localhost: auth, commands, events, failures. */
class HaSessionTest {
    private lateinit var server: MockWebServer
    private val client = OkHttpClient()
    private val received = CopyOnWriteArrayList<JsonObject>()
    private var serverSocket: WebSocket? = null

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url() = "ws://${server.hostName}:${server.port}/api/websocket"

    /** [onCommand] answers a command frame; return null to stay silent. */
    private fun script(token: String = "tok", onCommand: (WebSocket, JsonObject) -> Unit = { _, _ -> }) {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        serverSocket = webSocket
                        webSocket.send("""{"type":"auth_required","ha_version":"2026.1"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val frame = Json.parseToJsonElement(text).jsonObject
                        received += frame
                        if (frame["type"]?.jsonPrimitive?.content == "auth") {
                            if (frame["access_token"]?.jsonPrimitive?.content == token) webSocket.send("""{"type":"auth_ok"}""")
                            else webSocket.send("""{"type":"auth_invalid","message":"Invalid access token"}""")
                        } else onCommand(webSocket, frame)
                    }
                },
            ),
        )
    }

    private fun reply(ws: WebSocket, frame: JsonObject, result: String = "null") =
        ws.send("""{"id":${frame["id"]},"type":"result","success":true,"result":$result}""")

    private fun refuse(ws: WebSocket, frame: JsonObject, code: String, message: String) =
        ws.send("""{"id":${frame["id"]},"type":"result","success":false,"error":{"code":"$code","message":"$message"}}""")

    private fun <T> run(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    @Test
    fun `authenticates with the token and answers requests`() {
        script { ws, f -> reply(ws, f, """[{"area_id":"den"}]""") }
        run {
            val s = HaSession.open(client, url(), "tok")
            val result = s.request("config/area_registry/list")
            assertEquals("den", result!!.jsonArray[0].jsonObject["area_id"]!!.jsonPrimitive.content)
            // The auth frame carried the token; the command carried a fresh id.
            assertEquals("tok", received[0]["access_token"]!!.jsonPrimitive.content)
            assertEquals("config/area_registry/list", received[1]["type"]!!.jsonPrimitive.content)
            s.close()
        }
    }

    @Test
    fun `parallel requests reach Home Assistant with rising ids`() {
        // HA closes the request with id_reuse when an id is not higher than the last one it saw;
        // the dashboard and the watch fetch the four registries at once.
        script { ws, f -> reply(ws, f, "[]") }
        run {
            val s = HaSession.open(client, url(), "tok")
            kotlinx.coroutines.coroutineScope {
                (1..40).map { i -> this.async(kotlinx.coroutines.Dispatchers.Default) { s.request("ping/$i") } }
                    .forEach { it.await() }
            }
            val ids = received.drop(1).map { it["id"]!!.jsonPrimitive.content.toInt() }
            assertEquals(40, ids.size)
            assertEquals("ids must arrive in increasing order", ids.sorted(), ids)
            s.close()
        }
    }

    @Test
    fun `a refused token is an auth error, not a retryable one`() {
        script(token = "right")
        try {
            run { HaSession.open(client, url(), "wrong") }
            fail("expected HaAuthException")
        } catch (e: HaAuthException) {
            assertFalse(e.message!!.contains("wrong"))
        }
    }

    @Test
    fun `an unreachable server is a connection error`() {
        val dead = "ws://127.0.0.1:1/api/websocket"
        try {
            run { HaSession.open(client, dead, "tok", authTimeoutMs = 3_000) }
            fail("expected HaConnectionException")
        } catch (e: HaConnectionException) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun `call_service is framed with domain, service and target`() {
        script { ws, f -> reply(ws, f) }
        run {
            val s = HaSession.open(client, url(), "tok")
            s.callService("switch", "turn_off", "switch.den_fan")
            val frame = received.last()
            assertEquals("call_service", frame["type"]!!.jsonPrimitive.content)
            assertEquals("switch", frame["domain"]!!.jsonPrimitive.content)
            assertEquals("turn_off", frame["service"]!!.jsonPrimitive.content)
            assertEquals("switch.den_fan", frame["target"]!!.jsonObject["entity_id"]!!.jsonPrimitive.content)
            // No service data unless asked for.
            assertNull(frame["service_data"])
            s.close()
        }
    }

    @Test
    fun `service data rides along when given`() {
        script { ws, f -> reply(ws, f) }
        run {
            val s = HaSession.open(client, url(), "tok")
            s.callService("light", "turn_on", "light.den", buildJsonObject { put("brightness_pct", 40) })
            assertEquals(40, received.last()["service_data"]!!.jsonObject["brightness_pct"]!!.jsonPrimitive.content.toInt())
            s.close()
        }
    }

    @Test
    fun `a refused command carries HA's code and message`() {
        script { ws, f -> refuse(ws, f, "service_not_found", "Service switch.nope not found") }
        run {
            val s = HaSession.open(client, url(), "tok")
            try {
                s.callService("switch", "nope", "switch.a")
                fail("expected HaCommandException")
            } catch (e: HaCommandException) {
                assertEquals("service_not_found", e.code)
                assertTrue(e.message!!.contains("not found"))
            }
            s.close()
        }
    }

    @Test
    fun `subscribe delivers events in order, including one right behind the confirmation`() {
        script { ws, f ->
            reply(ws, f)
            ws.send("""{"id":${f["id"]},"type":"event","event":{"a":{"switch.a":{"s":"on","a":{},"c":"x","lc":1.0}}}}""")
            ws.send("""{"id":${f["id"]},"type":"event","event":{"c":{"switch.a":{"+":{"s":"off","lc":2.0}}}}}""")
        }
        run {
            val s = HaSession.open(client, url(), "tok")
            val events = s.subscribe("subscribe_entities")
            var states = emptyMap<String, HaState>()
            states = HaStateReducer.apply(states, events.receive())
            assertEquals("on", states.getValue("switch.a").state)
            states = HaStateReducer.apply(states, events.receive())
            assertEquals("off", states.getValue("switch.a").state)
            s.close()
        }
    }

    @Test
    fun `losing the server ends pending requests and closes subscriptions`() {
        script { ws, f -> if (f["type"]!!.jsonPrimitive.content == "subscribe_entities") reply(ws, f) /* the ping below is never answered */ }
        run {
            val s = HaSession.open(client, url(), "tok")
            val events = s.subscribe("subscribe_entities")
            kotlinx.coroutines.coroutineScope {
                val pending = async(kotlinx.coroutines.Dispatchers.Default) {
                    runCatching { s.request("never_answered", timeoutMs = 8_000) }.exceptionOrNull()
                }
                kotlinx.coroutines.delay(300)
                serverSocket!!.close(1001, "going away")
                assertTrue(pending.await() is HaConnectionException)
            }
            assertTrue(events.receiveCatching().isClosed)
            assertFalse(s.isOpen)
            s.close()
        }
    }

    @Test
    fun `a request on a closed session fails fast`() {
        script { ws, f -> reply(ws, f) }
        run {
            val s = HaSession.open(client, url(), "tok")
            s.close()
            try {
                s.request("ping")
                fail("expected HaConnectionException")
            } catch (e: HaConnectionException) {
                assertTrue(true)
            }
        }
    }
}
