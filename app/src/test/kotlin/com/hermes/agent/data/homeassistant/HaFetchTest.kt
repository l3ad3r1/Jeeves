package com.hermes.agent.data.homeassistant

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

/** The history, statistics and to-do questions as they go over the socket, against a scripted fake Home Assistant. */
class HaFetchTest {
    private lateinit var server: MockWebServer
    private val received = CopyOnWriteArrayList<JsonObject>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun script(answer: (JsonObject) -> String) {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"auth_required"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val f = Json.parseToJsonElement(text).jsonObject
                        received += f
                        if (f["type"]?.jsonPrimitive?.content == "auth") webSocket.send("""{"type":"auth_ok"}""")
                        else webSocket.send("""{"id":${f["id"]},"type":"result","success":true,"result":${answer(f)}}""")
                    }
                },
            ),
        )
    }

    private fun <T> run(block: suspend (HaSession) -> T): T = runBlocking {
        withTimeout(10_000) {
            val s = HaSession.open(OkHttpClient(), "ws://${server.hostName}:${server.port}/api/websocket", "tok")
            try { block(s) } finally { s.close() }
        }
    }

    private val ist = ZoneId.of("Asia/Kolkata")
    private val now = Instant.parse("2026-11-17T10:40:00Z").toEpochMilli()

    @Test
    fun `a graph plan goes out as read-only history and statistics frames and comes back as a chart`() {
        script { f ->
            when (f["type"]!!.jsonPrimitive.content) {
                "history/history_during_period" ->
                    """{"sensor.p":[{"s":"70.4","lu":1794865736.573},{"s":"unavailable","lu":1794866000.0},{"s":"60.2","lu":1794866015.4}]}"""
                else -> """{"sensor.e":[{"start":1794884100000,"end":1794884400000,"change":0.043},{"start":1794884400000,"end":1794884700000,"change":null}]}"""
            }
        }
        val power = HaGraphSpec("power", "Power", "W", HaGraphKind.LINE, HaGraphSource.HISTORY, listOf(HaGraphEntity("sensor.p", "Power", true)), true)
        val energy = HaGraphSpec("energy", "Energy", "kWh", HaGraphKind.BARS, HaGraphSource.STATS_CHANGE, listOf(HaGraphEntity("sensor.e", "Energy", true)))
        val steps = HaGraphs.plan(power, HaRange.H6, now, ist) + HaGraphs.plan(energy, HaRange.H24, now, ist)
        val result = run { it.fetch(steps) }

        val history = received.first { it["type"]?.jsonPrimitive?.content == "history/history_during_period" }
        assertEquals("true", history["minimal_response"]!!.jsonPrimitive.content)
        assertEquals("true", history["no_attributes"]!!.jsonPrimitive.content)
        assertEquals("false", history["significant_changes_only"]!!.jsonPrimitive.content)
        assertEquals(listOf("sensor.p"), history["entity_ids"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(Instant.ofEpochMilli(now - 6 * HOUR_MS).toString(), history["start_time"]!!.jsonPrimitive.content)

        val stats = received.first { it["type"]?.jsonPrimitive?.content == "recorder/statistics_during_period" }
        assertEquals("5minute", stats["period"]!!.jsonPrimitive.content)
        assertEquals(listOf("change"), stats["types"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("sensor.e"), stats["statistic_ids"]!!.jsonArray.map { it.jsonPrimitive.content })

        // Nothing but history and recorder reads went out: no service call.
        assertTrue(received.drop(1).all { it["type"]!!.jsonPrimitive.content in setOf("history/history_during_period", "recorder/statistics_during_period") })

        assertEquals(3, result.history.getValue("sensor.p").size)
        assertTrue(result.history.getValue("sensor.p")[1].isGap)
        val chart = HaGraphs.assemble(energy, HaRange.H24, now, ist, result)
        assertFalse(chart.isEmpty)
        assertEquals(0.043, chart.today!!, 1e-9)
    }

    @Test
    fun `a to-do list is read with the read command`() {
        script { """{"items":[{"summary":"Milk","uid":"1","status":"needs_action"},{"summary":"Eggs","uid":"2","status":"completed","due":"2026-11-18"},{"uid":"3"}]}""" }
        val items = run { it.todoItems("todo.shopping_list") }
        assertEquals(listOf("Milk", "Eggs"), items.map { it.summary })
        assertEquals(listOf(false, true), items.map { it.done })
        assertEquals("2026-11-18", items[1].due)
        assertEquals("todo/item/list", received.last()["type"]!!.jsonPrimitive.content)
        assertEquals("todo.shopping_list", received.last()["entity_id"]!!.jsonPrimitive.content)
    }
}
