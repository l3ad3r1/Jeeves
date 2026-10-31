package com.hermes.agent.data.llm

import android.os.Environment
import androidx.test.platform.app.InstrumentationRegistry
import com.hermes.agent.data.memory.EmbeddingGemmaService
import com.hermes.agent.data.memory.HashingEmbeddingService
import com.hermes.agent.data.memory.MiniLmEmbeddingService
import com.hermes.agent.domain.tool.ToolDescriptor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Runs the semantic tool index on the phone with the app's real tool definitions (60) and 30
 * paraphrased requests + 8 ordinary-chat lines, and checks it reproduces the desktop numbers
 * that [ACCEPT_SCORE] was chosen from. Needs the EmbeddingGemma files on the device.
 */
class ToolSemanticIndexDeviceTest {

    /** Mirrors the internal SEMANTIC_ACCEPT_SCORE in :core:llm. */
    private val ACCEPT_SCORE = 0.70


    @Test
    fun meaning_ranking_beats_word_matching_on_real_tools() = runBlocking {
        val dir = File(Environment.getExternalStorageDirectory(), EmbeddingGemmaService.DIR)
        assumeTrue("model files missing", File(dir, EmbeddingGemmaService.MODEL).exists())
        val ref = InstrumentationRegistry.getInstrumentation().context.assets
            .open("tool_routing_ref.json").bufferedReader().use { JSONObject(it.readText()) }

        val tools = ref.getJSONArray("tools").let { a ->
            (0 until a.length()).map {
                ToolDescriptor(a.getJSONObject(it).getString("name"), a.getJSONObject(it).getString("description"), emptyList())
            }
        }
        val service = EmbeddingGemmaService(MiniLmEmbeddingService(HashingEmbeddingService()))
        val index = ToolEmbeddingIndex(service)

        val warmStart = System.currentTimeMillis()
        assertTrue(service.isGemmaBacked)
        // The first call only starts the background indexing; poll until the vectors exist.
        withTimeout(120_000) { while (index.rank("probe", tools) == null) delay(100) }
        println("TOOLINDEX warm-up of ${tools.size} tools: ${System.currentTimeMillis() - warmStart} ms")

        var correct = 0
        var wrong = 0
        var top3 = 0
        val positives = ref.getJSONArray("positives")
        for (i in 0 until positives.length()) {
            val p = positives.getJSONObject(i)
            val accept = p.getJSONArray("accept").let { a -> (0 until a.length()).map(a::getString).toSet() }
            val ranked = index.rank(p.getString("turn"), tools)!!
            val best = ranked.first()
            if (ranked.take(3).any { it.first.name in accept }) top3++
            if (best.second >= ACCEPT_SCORE) {
                if (best.first.name in accept) correct++ else wrong++
            }
        }
        var chatAccepted = 0
        val negatives = ref.getJSONArray("negatives")
        for (i in 0 until negatives.length()) {
            if (index.rank(negatives.getString(i), tools)!!.first().second >= ACCEPT_SCORE) chatAccepted++
        }
        println("TOOLINDEX accepted correct=$correct wrong=$wrong top3=$top3/30 chatAccepted=$chatAccepted/${negatives.length()}")

        // Desktop run at the same threshold: 22 correct, 3 wrong, 1 of 8 chat lines, 28/30 in the top three.
        assertTrue("correct picks $correct (desktop 22)", correct >= 20)
        assertTrue("wrong picks $wrong (desktop 3)", wrong <= 5)
        assertTrue("top-3 hits $top3 (desktop 28)", top3 >= 26)
        assertTrue("chat accepted $chatAccepted (desktop 1)", chatAccepted <= 2)
    }
}
