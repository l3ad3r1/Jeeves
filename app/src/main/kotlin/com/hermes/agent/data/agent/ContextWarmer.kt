package com.hermes.agent.data.agent

import com.hermes.agent.data.memory.UserModelService
import com.hermes.agent.domain.repository.MemoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the turn's context lookups (memory search, RAG, user model, skill match) once, in the
 * background, as a voice chat starts: the first one after launch took 13 s on the tablet (models and
 * indexes loading on first use) against 0.7 s afterwards, and the first spoken question paid it.
 */
@Singleton
class ContextWarmer @Inject constructor(
    private val memoryRepository: MemoryRepository,
    private val ragPipeline: com.hermes.agent.domain.rag.RagPipeline,
    private val userModelService: UserModelService,
    private val skillMatcher: SkillMatcher,
    private val toolRegistry: com.hermes.agent.domain.tool.ToolRegistry,
    private val toolIndex: com.hermes.agent.data.llm.ToolEmbeddingIndex,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val warmed = java.util.concurrent.atomic.AtomicBoolean(false)

    fun warm() {
        if (!warmed.compareAndSet(false, true)) return
        scope.launch {
            val started = System.currentTimeMillis()
            suspend fun timed(name: String, block: suspend () -> Unit): String {
                val t = System.currentTimeMillis()
                runCatching { block() }
                return "$name ${JeevesTiming.since(t)} ms"
            }
            val parts = listOf(
                async { timed("memory") { memoryRepository.searchMemories(QUERY, limit = 1) } },
                async { timed("rag") { ragPipeline.buildContext(QUERY, maxChars = 200) } },
                async { timed("user model") { userModelService.currentModel() } },
                async { timed("skills") { skillMatcher.findRelevantSkill(QUERY) } },
            ).awaitAll()
            JeevesTiming.log("context warm-up: ${JeevesTiming.since(started)} ms (${parts.joinToString()})")
            // After the lookups, so the search model is loaded once and they are not slowed by this.
            // Otherwise the first turn indexed the tools while the tool caller was running.
            runCatching { toolIndex.warmUp(toolRegistry.descriptors(), File(context.filesDir, "tool_index.tsv")) }
        }
    }

    private companion object {
        const val QUERY = "what is on my schedule today"
    }
}
