package com.hermes.agent.data.memory

import android.os.Environment
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.sqrt

/**
 * On-device checks of the real EmbeddingGemma 2 model (ONNX Runtime + the Gemma
 * tokenizer) against vectors the desktop ONNX Runtime produced for the same text.
 * Needs the model in `AI Models/embeddings/embeddinggemma-2` and all-files access.
 */
class EmbeddingGemmaDeviceTest {

    private lateinit var ref: JSONObject
    private lateinit var service: EmbeddingGemmaService

    @Before
    fun setUp() {
        val dir = File(Environment.getExternalStorageDirectory(), EmbeddingGemmaService.DIR)
        assumeTrue("model files missing in $dir", File(dir, EmbeddingGemmaService.MODEL).exists())
        ref = InstrumentationRegistry.getInstrumentation().context.assets
            .open("embeddinggemma_ref.json").bufferedReader().use { JSONObject(it.readText()) }
        service = EmbeddingGemmaService(MiniLmEmbeddingService(HashingEmbeddingService()))
        assertTrue("service must pick the model, not the fallback", service.isReady())
    }

    private fun vec(a: JSONArray) = FloatArray(a.length()) { a.getDouble(it).toFloat() }
    private fun dot(a: FloatArray, b: FloatArray) = a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()
    private fun norm(a: FloatArray) = sqrt(a.sumOf { (it * it).toDouble() }).toFloat()

    @Test
    fun vectors_match_the_desktop_reference() = runBlocking {
        val docs = ref.getJSONArray("docs")
        val docVecs = ref.getJSONArray("docVecs")
        for (i in 0 until docs.length()) {
            val got = service.embed(docs.getString(i))
            val want = vec(docVecs.getJSONArray(i))
            assertEquals(256, got.size)
            assertTrue("doc $i cosine ${dot(got, want)} vs desktop", dot(got, want) > 0.999f)
        }
        val queries = ref.getJSONArray("queries")
        val queryVecs = ref.getJSONArray("queryVecs")
        for (i in 0 until queries.length()) {
            val got = service.embedQuery(queries.getString(i))
            assertTrue("query $i cosine ${dot(got, vec(queryVecs.getJSONArray(i)))}", dot(got, vec(queryVecs.getJSONArray(i))) > 0.999f)
        }
    }

    @Test
    fun search_ranks_the_right_memory_first() = runBlocking {
        val docs = ref.getJSONArray("docs")
        val corpus = (0 until docs.length()).map { service.embed(docs.getString(it)) }
        val queries = ref.getJSONArray("queries")
        val expected = ref.getJSONArray("expected")
        for (i in 0 until queries.length()) {
            val q = service.embedQuery(queries.getString(i))
            val scores = corpus.map { dot(q, it) }
            val top = scores.indices.maxByOrNull { scores[it] }!!
            assertEquals("query '${queries.getString(i)}' scores=$scores", expected.getInt(i), top)
        }
    }

    @Test
    fun output_is_normalised_deterministic_and_handles_edge_input() = runBlocking {
        val inputs = listOf(
            "", " ", "hello", "café 日本語 😀 emoji\nnew line\ttab",
            "word ".repeat(3000), // far past the 512-token cap
        )
        for (text in inputs) {
            val a = service.embed(text)
            val b = service.embed(text)
            assertEquals(256, a.size)
            assertEquals("norm for '${text.take(20)}'", 1f, norm(a), 1e-3f)
            assertTrue("deterministic for '${text.take(20)}'", dot(a, b) > 0.9999f)
        }
        // A query and a document of the same text must differ (different prefixes).
        assertTrue(dot(service.embed("hello"), service.embedQuery("hello")) < 0.9999f)
    }

    @Test
    fun parallel_calls_are_safe() = runBlocking {
        val docs = ref.getJSONArray("docs")
        val results = (0 until 24).map { i -> async { service.embed(docs.getString(i % docs.length())) } }.awaitAll()
        val docVecs = ref.getJSONArray("docVecs")
        results.forEachIndexed { i, got ->
            assertTrue("parallel result $i", dot(got, vec(docVecs.getJSONArray(i % docs.length()))) > 0.999f)
        }
    }

    @Test
    fun minilm_still_works_on_the_upgraded_runtime() = runBlocking {
        val minilm = MiniLmEmbeddingService(HashingEmbeddingService())
        assumeTrue("MiniLM files not on device", minilm.isReady())
        val a = minilm.embed("The boiler room vent is blocked")
        val b = minilm.embed("A blocked air vent in the boiler room")
        val c = minilm.embed("My favourite pasta recipe uses garlic")
        assertEquals(384, a.size)
        assertEquals(1f, norm(a), 1e-3f)
        assertTrue("related ${dot(a, b)} should beat unrelated ${dot(a, c)}", dot(a, b) > dot(a, c))
    }
}
