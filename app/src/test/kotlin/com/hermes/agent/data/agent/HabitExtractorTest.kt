package com.hermes.agent.data.agent

import android.content.Context
import com.hermes.agent.domain.agent.AgentFeature
import com.hermes.agent.domain.model.Memory
import com.hermes.agent.domain.repository.MemoryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

class HabitExtractorTest {

    private val context = mockk<Context>(relaxed = true)
    private val memory = mockk<MemoryRepository>(relaxed = true)

    private fun oldHabit() = Memory(id = "old", content = "Habit insight: walks at 7am", createdAt = 0, lastAccessedAt = 0)

    private fun feature(insight: String?, boom: Boolean = false) = mockk<AgentFeature> {
        every { id } returns "f"
        if (boom) coEvery { habitInsight(any()) } throws IllegalStateException("permission revoked")
        else coEvery { habitInsight(any()) } returns insight
    }

    @Test
    fun `old habits are kept when no feature reports anything`() = runTest {
        coEvery { memory.observeMemories() } returns flowOf(listOf(oldHabit()))

        HabitExtractor(context, memory, setOf(feature(null))).extractAndStoreHabits()

        coVerify(exactly = 0) { memory.deleteMemory(any()) }
        coVerify(exactly = 0) { memory.addMemory(any()) }
    }

    @Test
    fun `old habits are kept when a feature throws`() = runTest {
        coEvery { memory.observeMemories() } returns flowOf(listOf(oldHabit()))

        HabitExtractor(context, memory, setOf(feature(null, boom = true))).extractAndStoreHabits()

        coVerify(exactly = 0) { memory.deleteMemory(any()) }
    }

    @Test
    fun `new habits are saved before the old ones are deleted`() = runTest {
        coEvery { memory.observeMemories() } returns flowOf(listOf(oldHabit()))

        HabitExtractor(context, memory, setOf(feature("walks at 8am"))).extractAndStoreHabits()

        io.mockk.coVerifyOrder {
            memory.addMemory("Habit insight: walks at 8am")
            memory.deleteMemory("old")
        }
    }
}
