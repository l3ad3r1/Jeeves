package com.hermes.agent.data.agent

import android.content.Context
import com.hermes.agent.domain.agent.AgentFeature
import com.hermes.agent.domain.repository.MemoryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts habits and routines from modular [AgentFeature] contributors (e.g. Daybook alarms, Jotter notes)
 * and feeds them into the RAG memory pipeline.
 */
@Singleton
class HabitExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val features: Set<@JvmSuppressWildcards AgentFeature> = emptySet(),
) {
    suspend fun extractAndStoreHabits() {
        try {
            // This runs on every nightly consolidation. Without this sweep,
            // a near-identical "Habit insight" memory accumulates per night
            // and pollutes vector search within weeks. Habit insights are a
            // rolling snapshot, not history: replace, don't append.
            //
            // Build the new snapshot first and swap it in only if there is one: deleting the old
            // notes before knowing there is anything to replace them left none whenever no feature
            // reported (a revoked permission, a feature that threw).
            val previous = memoryRepository.observeMemories().first()
                .filter { it.content.startsWith(HABIT_PREFIX) }
            val fresh = features.mapNotNull { feature ->
                val insight = try {
                    feature.habitInsight(context)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag("HabitExtractor").w(e, "habitInsight failed for %s", feature.id)
                    null
                }
                insight?.let { feature.id to "$HABIT_PREFIX $it" }
            }
            if (fresh.isEmpty()) return

            for ((featureId, habit) in fresh) {
                memoryRepository.addMemory(habit)
                Timber.tag("HabitExtractor").i("Extracted feature habit from %s: %s", featureId, habit)
            }
            previous.forEach { memoryRepository.deleteMemory(it.id) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("HabitExtractor").w(e, "Failed to extract habits")
        }
    }

    companion object {
        private const val HABIT_PREFIX = "Habit insight:"
    }
}
