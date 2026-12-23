package com.hermes.agent.tool

import com.hermes.agent.data.swarm.SwarmApi
import com.hermes.agent.data.swarm.SwarmReply
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwarmToolsTest {

    private class FakeApi(var configured: Boolean = true, var reply: SwarmReply = SwarmReply(200, "{}")) : SwarmApi {
        val calls = mutableListOf<String>()
        override fun configured() = configured
        override suspend fun get(path: String): SwarmReply { calls += "GET $path"; return reply }
        override suspend fun post(path: String, jsonBody: String): SwarmReply { calls += "POST $path $jsonBody"; return reply }
    }

    private fun args(vararg p: Pair<String, String>): Map<String, JsonElement> = p.associate { it.first to JsonPrimitive(it.second) }

    private val statusBody = """
        {"active_runs":["notebin6"],"latest_run":{"name":"notebin6","started":1796918214,"last_event":1796933639,"result":"deploy attempt rc=1",
         "working_now":{"op8":"fix33639"},
         "tasks":[{"id":"t1","owner":"op8","state":"done","attempts":3,"title":"Database layer"},
                  {"id":"t3","owner":"micro2","state":"running","attempts":1,"title":"HTTP server"}],
         "notes":["Deploy attempt 1 failed."]},
         "nodes":"op8  last seen 12-11 01:44","proposals_chars":3921}
    """.trimIndent()

    @Test
    fun `status shows run tasks busy machines and is fenced as data`() = runTest {
        val api = FakeApi(reply = SwarmReply(200, statusBody))
        val r = SwarmStatusTool(api).execute(emptyMap())
        val text = r.output
        assertTrue(text.startsWith(SwarmStatusTool.FENCE_OPEN))
        assertTrue(text.endsWith(SwarmStatusTool.FENCE_CLOSE))
        assertTrue(text.contains("Active run: notebin6"))
        assertTrue(text.contains("Working now: op8 on fix33639"))
        assertTrue(text.contains("t1 [op8] done after 3 attempts: Database layer"))
        assertTrue(text.contains("t3 [micro2] running"))
        assertTrue(text.contains("open swarm proposals"))
        assertEquals(listOf("GET /status"), api.calls)
    }

    @Test
    fun `events needs a valid run name and clamps the limit`() = runTest {
        val api = FakeApi(reply = SwarmReply(200, """{"events":[{"t":1796933639,"text":"Deploy attempt 1 failed."}]}"""))
        val tool = SwarmStatusTool(api)
        assertFalse(tool.execute(args("action" to "events")).success)
        assertFalse(tool.execute(args("action" to "events", "run" to "../etc")).success)
        val ok = tool.execute(mapOf("action" to JsonPrimitive("events"), "run" to JsonPrimitive("notebin6"), "limit" to JsonPrimitive(900)))
        assertTrue(ok.output.contains("Deploy attempt 1 failed."))
        assertEquals("GET /runs/notebin6/events?n=50", api.calls.last())
    }

    @Test
    fun `unconfigured and refused tokens give clear errors`() = runTest {
        assertFalse(SwarmStatusTool(FakeApi(configured = false)).execute(emptyMap()).success)
        val refused = SwarmStatusTool(FakeApi(reply = SwarmReply(401, "{}"))).execute(emptyMap())
        assertFalse(refused.success)
        assertTrue(refused.errorMessage.orEmpty().contains("token was refused"))
    }

    @Test
    fun `control tool asks for confirmation and has no approval route`() {
        val d = SwarmControlTool(FakeApi()).descriptor
        assertTrue(d.requiresConfirmation)
        assertEquals(listOf("start_run", "stop_run", "post_task"), d.parameters.first { it.name == "action" }.enumValues)
    }

    @Test
    fun `start run validates the name then posts name and spec`() = runTest {
        val api = FakeApi(reply = SwarmReply(200, """{"started":true}"""))
        val tool = SwarmControlTool(api)
        assertFalse(tool.execute(args("action" to "start_run", "name" to "Bad Name")).success)
        assertTrue(api.calls.isEmpty())
        val ok = tool.execute(args("action" to "start_run", "name" to "notebin7"))
        assertTrue(ok.success)
        assertEquals("""POST /runs/start {"name":"notebin7","spec":"SPEC.md"}""", api.calls.single())
    }

    @Test
    fun `post task and server errors are passed through`() = runTest {
        val api = FakeApi(reply = SwarmReply(409, """{"error":"a run is already active"}"""))
        val tool = SwarmControlTool(api)
        val r = tool.execute(args("action" to "start_run", "name" to "notebin7"))
        assertFalse(r.success)
        assertTrue(r.errorMessage.orEmpty().contains("a run is already active"))
        api.reply = SwarmReply(200, """{"posted":true}""")
        assertTrue(tool.execute(args("action" to "post_task", "title" to "Review notebin", "to" to "charlie")).success)
        assertTrue(api.calls.last().startsWith("POST /tasks "))
        assertFalse(tool.execute(args("action" to "post_task", "title" to "x")).success)
        assertFalse(tool.execute(args("action" to "approve_lesson")).success)
    }
}
