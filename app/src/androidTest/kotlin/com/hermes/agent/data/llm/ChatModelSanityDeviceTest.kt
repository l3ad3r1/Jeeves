package com.hermes.agent.data.llm

import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Regression guard for the BOS-token change in the native prompt path: the chat models must still
 * answer a plain question coherently. Pass `-e models <path>,<path>`.
 */
class ChatModelSanityDeviceTest {

    @Test
    fun chat_models_still_answer_plainly() = runBlocking {
        val paths = InstrumentationRegistry.getArguments().getString("models").orEmpty()
            .split(',').filter { it.isNotBlank() }
        assumeTrue("pass -e models <path>,<path>", paths.isNotEmpty())
        val engine = AiChat.getInferenceEngine(ApplicationProvider.getApplicationContext(), InferenceEngine.Slot.CHAT)
        for (path in paths) {
            engine.loadModel(path)
            engine.setSystemPrompt("You are a helpful assistant. Answer briefly.", InferenceEngine.Lane.CHAT)
            val out = StringBuilder()
            engine.sendUserPrompt("What is the capital of France? Answer in one word.", predictLength = 24, lane = InferenceEngine.Lane.CHAT)
                .collect { out.append(it) }
            println("CHATSANITY [${File(path).name}] -> ${out.toString().replace("\n", " ").take(120)}")
            assertTrue("[${File(path).name}] did not answer Paris: $out", out.contains("Paris", ignoreCase = true))
            engine.cleanUp()
        }
    }
}
