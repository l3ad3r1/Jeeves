package com.hermes.agent.plugin.tasker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.hermes.agent.data.voice.VoiceOutputEvent
import com.hermes.agent.data.voice.VoiceOutputManager
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.Orchestrator
import com.hermes.agent.domain.agent.OrchestratorEvent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class TaskerPluginReceiver : BroadcastReceiver() {

    @Inject
    lateinit var orchestrator: Orchestrator

    @Inject
    lateinit var voiceOutputManager: VoiceOutputManager

    @Inject
    lateinit var hostAuthority: TaskerHostAuthority

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TaskerBundleHelper.ACTION_FIRE_SETTING) return

        val config = TaskerBundleHelper.fromIntent(intent)

        // A broadcast carries no sender identity, so the token minted during
        // configuration is the only evidence that this fire came from a host the
        // user approved. No token, no run — this receiver drives the agent, and
        // before this check any installed app could have fired it.
        val host = hostAuthority.hostForToken(config.hostToken)
        if (host == null) {
            Timber.w(
                "TaskerPluginReceiver: refused a fire with %s host token",
                if (config.hostToken.isBlank()) "no" else "an unrecognised",
            )
            return
        }

        if (config.promptTemplate.isBlank()) {
            Timber.w("TaskerPluginReceiver: %s sent an empty prompt template", host)
            return
        }

        Timber.i("TaskerPluginReceiver: running a task for approved host %s", host)

        val pendingResult = runCatching { goAsync() }.getOrNull()

        scope.launch {
            var spokenReply: String? = null
            try {
                val (finalResponse, exitCode) = executeTask(config)

                val resultExtras = Bundle().apply {
                    putString(TaskerBundleHelper.VAR_HERMES_RESULT, finalResponse)
                    putInt(TaskerBundleHelper.VAR_HERMES_EXIT_CODE, exitCode)
                }
                pendingResult?.setResultExtras(resultExtras)
                if (config.speakResponse && exitCode == 0 && finalResponse.isNotBlank()) {
                    spokenReply = finalResponse
                }
            } catch (t: Throwable) {
                Timber.e(t, "TaskerPluginReceiver: Error executing task")
                val resultExtras = Bundle().apply {
                    putString(TaskerBundleHelper.VAR_HERMES_RESULT, "Error: ${t.message}")
                    putInt(TaskerBundleHelper.VAR_HERMES_EXIT_CODE, 1)
                }
                pendingResult?.setResultExtras(resultExtras)
            } finally {
                pendingResult?.finish()
            }
            // After finish(): the host already has its result, and speaking does not count
            // against the broadcast's time limit.
            spokenReply?.let { speakReply(it) }
        }
    }

    suspend fun executeTask(config: TaskerBundleHelper.TaskerConfig): Pair<String, Int> {
        val conversationId = UUID.randomUUID().toString()
        val budgetSeconds = runBudgetSeconds(config.timeoutSeconds)
        val timeoutMs = budgetSeconds * 1000L

        var finalResponse = ""
        var exitCode = 0

        val outcome = withTimeoutOrNull(timeoutMs) {
            val flow = orchestrator.run(
                conversationId = conversationId,
                userMessage = config.promptTemplate,
                recentMessages = emptyList(),
                origin = ExecutionOrigin.BACKGROUND,
            )

            flow.collect { event ->
                when (event) {
                    is OrchestratorEvent.ReplyComplete -> {
                        finalResponse = event.finalText
                        exitCode = 0
                    }
                    is OrchestratorEvent.Failed -> {
                        finalResponse = event.message
                        exitCode = 1
                    }
                    else -> {}
                }
            }
        }

        if (outcome == null) {
            finalResponse = "Execution timed out after ${budgetSeconds}s"
            exitCode = 2
        }

        return Pair(finalResponse, exitCode)
    }

    /**
     * Speaks [text] to the end. [VoiceOutputManager.speak] returns a cold flow, so it has
     * to be collected; the old call dropped it and Tasker replies were never spoken.
     */
    suspend fun speakReply(text: String) {
        withTimeoutOrNull(SPEAK_TIMEOUT_MS) {
            voiceOutputManager.speak(text)
                .first { it is VoiceOutputEvent.Done || it is VoiceOutputEvent.Error }
        } ?: Timber.w("TaskerPluginReceiver: reply was still speaking after %d ms", SPEAK_TIMEOUT_MS)
    }

    companion object {
        /**
         * The whole fire runs inside [goAsync], and Android stops waiting on a background
         * broadcast after about 60 s. The agent run is held well under that so the host
         * still gets a result (a timeout, at worst) instead of the receiver being killed.
         */
        const val MAX_RUN_SECONDS = 45

        private const val SPEAK_TIMEOUT_MS = 120_000L

        fun runBudgetSeconds(requested: Int): Int = requested.coerceIn(1, MAX_RUN_SECONDS)
    }
}
