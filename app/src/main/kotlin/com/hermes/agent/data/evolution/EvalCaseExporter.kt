package com.hermes.agent.data.evolution

import com.hermes.agent.data.plugin.evolution.EvalCase
import com.hermes.agent.data.plugin.evolution.EvalCaseBuilder
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import com.jeeves.core.util.runCatchingCancellable

/**
 * Sends evaluation cases mined from recent use to the evolution lab on the user's PC
 * (`POST <relay>/v1/eval-cases`). See docs/archive/EVAL-DRIVEN-EVOLUTION-PLAN.md, phase 1.
 *
 * Every case is built through [AppEvidenceSanitizer]; [EvolutionLabClient] only ever talks to a
 * relay on the user's own tailnet. The relay de-duplicates by case id, so re-sending a window
 * is harmless.
 */
@Singleton
class EvalCaseExporter @Inject constructor(
    private val usage: RoomEvolutionStore,
    private val lab: EvolutionLabClient,
) {
    sealed interface Outcome {
        data class Sent(val built: Int, val stored: Int, val skipped: Int) : Outcome
        data object NothingToSend : Outcome
        data class NoRelay(val reason: String) : Outcome
        data class Failed(val message: String) : Outcome
    }

    private val builder = EvalCaseBuilder(AppEvidenceSanitizer, app = APP)

    suspend fun export(): Outcome {
        val cases = runCatchingCancellable { builder.build(usage.load(WINDOW_MS)) }
            .getOrElse { return Outcome.Failed("Could not read usage history: ${it.message}") }
        if (cases.isEmpty()) return Outcome.NothingToSend

        val relay = lab.findRelay() ?: return Outcome.NoRelay(NO_RELAY)
        val body = buildJsonObject {
            put("cases", JSON.encodeToJsonElement(ListSerializer(EvalCase.serializer()), cases))
        }
        return runCatchingCancellable {
            val reply = lab.post(relay, "eval-cases", body).jsonObject
            Outcome.Sent(cases.size, reply.int("stored"), reply.int("skipped"))
        }.getOrElse { Outcome.Failed(it.message ?: "Network error") }
            .also { Timber.tag(TAG).i("eval export: %s", it) }
    }

    private fun JsonObject.int(key: String): Int = this[key]?.jsonPrimitive?.intOrNull ?: 0

    companion object {
        private const val TAG = "EvalExport"
        const val APP = "Jeeves"
        const val NO_RELAY = "No Hermes relay on your tailnet answered. Add the relay as a provider (Settings → Assistant)."

        /** Cases are rebuilt from this much history each time; the relay keeps only new ones. */
        const val WINDOW_MS = 30L * 24 * 60 * 60 * 1000

        private val JSON = Json { encodeDefaults = true }
    }
}
