package com.hermes.agent.data.llm

import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Drives the app's native engine directly (same slot and same calls as [LocalLlmManager]) with
 * the app's exact tool-caller prompts, once per FunctionGemma build, to see whether garbled
 * output depends on the quantisation. Pass `-e models <path>,<path>`; each model is run 3 times per prompt.
 */
class FunctionGemmaQuantDeviceTest {

    @Test
    fun compare_quantisations_with_the_apps_prompts() = runBlocking {
        val paths = InstrumentationRegistry.getArguments().getString("models").orEmpty()
            .split(',').filter { it.isNotBlank() }
        assumeTrue("pass -e models <path>,<path>", paths.isNotEmpty())
        val prompts = InstrumentationRegistry.getInstrumentation().context.assets
            .open("functiongemma_prompts.json").bufferedReader().use { JSONArray(it.readText()) }

        val engine = AiChat.getInferenceEngine(ApplicationProvider.getApplicationContext(), InferenceEngine.Slot.TOOL_CALLER)
        var anyLoaded = false
        for (path in paths) {
            val name = File(path).name
            val loadStart = System.currentTimeMillis()
            engine.loadModel(path)
            anyLoaded = true
            println("QUANT [$name] loaded in ${System.currentTimeMillis() - loadStart} ms")
            var good = 0
            var total = 0
            for (i in 0 until prompts.length()) {
                val p = prompts.getJSONObject(i)
                repeat(3) {
                    engine.setSystemPrompt(p.getString("system"), InferenceEngine.Lane.CHAT)
                    val out = StringBuilder()
                    val started = System.currentTimeMillis()
                    // Same early stop as ToolCallerLlmProvider: the first finished call is the answer.
                    engine.sendUserPrompt(p.getString("conversation"), lane = InferenceEngine.Lane.CHAT)
                        .takeWhile { !out.contains("<end_function_call>") && out.length < 400 }
                        .collect { out.append(it) }
                    val ok = out.toString().trimStart().startsWith("<start_function_call>call:${p.getString("expect")}{")
                    total++
                    if (ok) good++
                    println("QUANT [$name] ${if (ok) "ok " else "BAD"} ${p.getString("turn").padEnd(24)} ${System.currentTimeMillis() - started}ms ${out.toString().replace("\n", " ").take(110)}")
                }
            }
            println("QUANT [$name] SUMMARY well-formed correct calls: $good/$total")
            engine.cleanUp()
        }
        assertTrue("no model could be loaded", anyLoaded)
    }
}
