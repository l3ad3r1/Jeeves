package com.hermes.agent.ui.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.hermes.agent.data.agent.ContextWarmer
import com.hermes.agent.data.agent.VoiceNarration
import com.hermes.agent.data.agent.VoiceSession
import com.hermes.agent.data.agent.VoiceTurn
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.model.VoiceTurnContext
import com.hermes.agent.domain.repository.ChatRepository
import com.hermes.agent.domain.repository.ConversationRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Voice-turn latency benchmark, run over adb (the manifest requires the sender to hold DUMP, which
 * only the shell and the system have, so no app can trigger it):
 *
 *   adb shell am broadcast -n com.jeeves.app/com.hermes.agent.ui.voice.VoiceBenchReceiver \
 *       -a com.jeeves.app.VOICE_BENCH --es questions "What time is it?|What's the weather in Hyderabad?" --ei runs 2
 *
 * Each question runs as a Talk-mode turn would (VoiceTurn toolset and instruction, spoken-thought
 * hook, voice session held so background calls wait, context warm-up) but from text, with no
 * microphone or speaker, each in a fresh conversation deleted afterwards. Logged under tag VoiceBench: one
 * RESULT line per turn (first thought, first reply text, total, tools, reply) and a DONE line;
 * the orchestrator's JeevesTiming lines show where the time went.
 */
@AndroidEntryPoint
class VoiceBenchReceiver : BroadcastReceiver() {

    @Inject lateinit var chatRepository: ChatRepository
    @Inject lateinit var conversationRepository: ConversationRepository
    @Inject lateinit var contextWarmer: ContextWarmer

    override fun onReceive(context: Context, intent: Intent) {
        val questions = (intent.getStringExtra("questions") ?: DEFAULT_QUESTIONS)
            .split('|').map { it.trim() }.filter { it.isNotEmpty() }
        val runs = intent.getIntExtra("runs", 1).coerceIn(1, 10)
        // Turns take far longer than a broadcast may stay open (the system would call it an ANR):
        // the broadcast ends now and the bench runs on in the app process.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                run(questions, runs)
            } catch (t: Throwable) {
                Log.e(TAG, "bench failed", t)
            } finally {
                VoiceSession.active = false
                Log.i(TAG, "DONE")
            }
        }
    }

    private suspend fun run(questions: List<String>, runs: Int) {
        VoiceSession.active = true
        contextWarmer.warm()
        Log.i(TAG, "START ${questions.size} questions x $runs runs")
        val totals = mutableListOf<Long>()
        repeat(runs) { r ->
            for (q in questions) {
                // A fresh conversation per question: in a shared one the model answered repeats from
                // its earlier replies (a stale time included) without calling a tool.
                val conversationId = "voice-bench-${java.util.UUID.randomUUID()}"
                conversationRepository.ensureConversation(conversationId, "Voice bench")
                val result = try {
                    turn(conversationId, q)
                } finally {
                    runCatching { conversationRepository.deleteConversation(conversationId) }
                }
                totals += result.totalMs
                Log.i(
                    TAG,
                    "RESULT run=${r + 1} q=\"$q\" total=${result.totalMs}ms firstThought=${result.firstThoughtMs ?: "-"}ms " +
                        "firstText=${result.firstTextMs ?: "-"}ms tools=${result.tools} failed=${result.failed} " +
                        "reply=\"${result.reply.take(120).replace('\n', ' ')}\"",
                )
                delay(PAUSE_MS)
            }
        }
        if (totals.isNotEmpty()) {
            val sorted = totals.sorted()
            Log.i(TAG, "SUMMARY turns=${totals.size} median=${sorted[sorted.size / 2]}ms min=${sorted.first()}ms max=${sorted.last()}ms")
        }
    }

    private class Result(
        val totalMs: Long,
        val firstThoughtMs: Long?,
        val firstTextMs: Long?,
        val tools: List<String>,
        val failed: Boolean,
        val reply: String,
    )

    private suspend fun turn(conversationId: String, question: String): Result {
        val start = System.currentTimeMillis()
        var firstThought: Long? = null
        var firstText: Long? = null
        val tools = mutableListOf<String>()
        var failed = false
        val reply = StringBuilder()
        val narration = VoiceNarration { _, _, _ ->
            if (firstThought == null) firstThought = System.currentTimeMillis() - start
        }
        val contextBlock = VoiceTurnContext.formatContextBlock(VoiceTurnContext(interruptedAt = null, mode = "talk"))
        val prompt = if (contextBlock != null) "$contextBlock\n$question" else question
        withTimeoutOrNull(TURN_TIMEOUT_MS) {
            withContext(VoiceTurn + narration) {
                chatRepository.sendMessageOrchestrated(
                    conversationId = conversationId,
                    content = prompt,
                    origin = ExecutionOrigin.INTERACTIVE,
                ).collect { event ->
                    when (event) {
                        is OrchestratorEvent.ToolCallRequested -> tools += event.call.name
                        is OrchestratorEvent.ReplyToken -> {
                            if (firstText == null && event.text.isNotBlank()) firstText = System.currentTimeMillis() - start
                            reply.append(event.text)
                        }
                        is OrchestratorEvent.ReplyComplete -> {
                            if (firstText == null) firstText = System.currentTimeMillis() - start
                            if (event.finalText.isNotBlank()) { reply.clear(); reply.append(event.finalText) }
                        }
                        is OrchestratorEvent.Failed -> { failed = true; reply.append("[failed: ${event.message}]") }
                        else -> Unit
                    }
                }
            }
        } ?: run { failed = true; reply.append("[timed out]") }
        return Result(System.currentTimeMillis() - start, firstThought, firstText, tools, failed, reply.toString())
    }

    private companion object {
        const val TAG = "VoiceBench"
        const val DEFAULT_QUESTIONS = "What time is it?|What's the weather in Hyderabad?|What's on my calendar today?"
        const val PAUSE_MS = 2_000L
        const val TURN_TIMEOUT_MS = 240_000L
    }
}
