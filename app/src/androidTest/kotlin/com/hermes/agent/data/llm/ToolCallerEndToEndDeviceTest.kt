package com.hermes.agent.data.llm

import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.debug.ToolCallerDebugEntryPoint
import com.hermes.agent.domain.llm.LlmMessage
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Sends requests through the real on-device tool caller (FunctionGemma 270M, the semantic tool
 * index, the app's actual tool registry) and prints what it decided. Nothing is executed: the
 * provider only returns the call it would make. Needs FunctionGemma and EmbeddingGemma on the device.
 */
class ToolCallerEndToEndDeviceTest {

    private val entry = EntryPointAccessors.fromApplication(
        ApplicationProvider.getApplicationContext(),
        ToolCallerDebugEntryPoint::class.java,
    )

    private data class Case(val turn: String, val expect: Set<String>?, val mustContain: List<String> = emptyList()) // null expect = should hand off

    // mustContain: substrings (case-insensitive) of the printed arguments that a correct call carries.
    private val cases = listOf(
        Case("turn on the flashlight", setOf("device_control"), listOf("enabled=true")),
        Case("turn off the torch", setOf("device_control"), listOf("enabled=false")),
        Case("put the phone on silent", setOf("device_control"), listOf("mode=\"silent\"")),
        Case("turn on do not disturb", setOf("device_control"), listOf("set_dnd", "enabled=true")),
        Case("play some jazz", setOf("media_control"), listOf("play_search", "jazz")),
        Case("skip this song", setOf("media_control"), listOf("\"next\"")),
        Case("navigate to the airport", setOf("navigation"), listOf("\"navigate\"", "airport")),
        Case("call mom", setOf("communication"), listOf("dial", "mom")),
        Case("set a timer for ten minutes", setOf("alarm"), listOf("set_timer", "duration_seconds=600")),
        Case("say hello out loud", setOf("speak"), listOf("hello")),
        Case("wake me up at 6:30 tomorrow", setOf("set_alarm", "alarm"), listOf("hour=6", "minute=30")),
        Case("what time is it", setOf("get_current_datetime")),
        Case("tell me a joke", null),
        Case("thanks, that was helpful", null),
        Case("why is the sky blue", null),
    )

    @Test
    fun paraphrased_requests_through_the_real_tool_caller() = runBlocking {
        val provider = entry.toolCaller()
        assumeTrue("FunctionGemma not on the device", provider.isAvailable())
        val tools = entry.toolRegistry().descriptors()
        println("E2E tools offered: ${tools.size}")

        // The semantic index warms in the background; wait so every case can use it.
        withTimeout(180_000) { while (entry.toolIndex().rank("probe", tools) == null) delay(200) }

        var accepted = 0
        var correct = 0
        var handedOff = 0
        var wrongAcceptedCount = 0
        var shouldHandOff = 0
        val repeats = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("repeats")?.toIntOrNull() ?: 1
        for (c in cases.flatMap { c -> List(repeats) { c } }) {
            val started = System.currentTimeMillis()
            var outsideEnum: String? = null
            val outcome = try {
                val r = provider.completeWithTools(listOf(LlmMessage("user", c.turn)), tools)
                accepted++
                val call = r.toolCalls.first()
                // A value outside a tool's closed list can never run; it must not be accepted.
                val declared = tools.firstOrNull { it.name == call.name }?.parameters.orEmpty().associateBy { it.name }
                outsideEnum = call.arguments.entries.firstNotNullOfOrNull { (arg, v) ->
                    val allowed = declared[arg]?.enumValues
                    val text = (v as? kotlinx.serialization.json.JsonPrimitive)?.content
                    if (allowed != null && text != null && text !in allowed) "$arg=$text not in $allowed" else null
                }
                "CALL ${call.name}(${call.arguments})"
            } catch (e: java.io.IOException) {
                "HANDOFF ${e.message}"
            }
            val ms = System.currentTimeMillis() - started
            val rightTool = c.expect?.any { outcome.startsWith("CALL $it(") } == true
            val rightArgs = rightTool && outsideEnum == null && c.mustContain.all { outcome.contains(it, ignoreCase = true) }
            // A wrong value that was accepted is the failure that matters: it would act on the phone.
            val wrongAccepted = outcome.startsWith("CALL ") && (c.expect == null || !rightArgs || outsideEnum != null)
            val good = if (c.expect == null) outcome.startsWith("HANDOFF") else rightArgs
            if (wrongAccepted) wrongAcceptedCount++
            if (c.expect == null) { shouldHandOff++; if (good) handedOff++ } else if (good) correct++
            val label = when { wrongAccepted -> "WRONG-ACCEPTED"; good -> "ok            "; else -> "handed off    " }
            println("E2E [$label] ${c.turn.padEnd(34)} ${ms}ms  $outcome${outsideEnum?.let { "  !! $it" } ?: ""}")
        }
        val expectCalls = cases.count { it.expect != null } * repeats
        println("E2E summary: correct calls $correct/$expectCalls, handed off $handedOff/$shouldHandOff, accepted $accepted, WRONG ACCEPTED $wrongAcceptedCount")
        assertTrue("$wrongAcceptedCount call(s) with a wrong value were accepted", wrongAcceptedCount == 0)
        assertTrue("no request produced a correct tool call", correct > 0)
    }
}
