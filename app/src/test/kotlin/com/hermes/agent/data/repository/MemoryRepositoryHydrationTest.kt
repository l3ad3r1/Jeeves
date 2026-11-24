package com.hermes.agent.data.repository

import com.hermes.agent.data.local.dao.MemoryDao
import com.hermes.agent.data.local.entity.MemoryEntity
import com.hermes.agent.data.memory.EmbeddingService
import com.hermes.agent.data.memory.HashingEmbeddingService
import com.hermes.agent.data.memory.InMemoryVectorStore
import com.hermes.agent.util.DispatcherProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryRepositoryHydrationTest {

    private fun row(id: String, content: String) = MemoryEntity(
        id = id, content = content, embedding = null, relevanceScore = 1f,
        createdAt = 0, lastAccessedAt = 0, accessCount = 0,
    )

    @Test
    fun `memories saved before a restart are searchable after it`() = runTest {
        // On the tablet the vector index is in RAM only. After a restart one new
        // conversation summary was indexed and the eight older facts were not, so
        // the user-model build saw one fact and quietly gave up.
        val stored = listOf(
            row("a", "User prefers metric units."),
            row("b", "User's car is a 2019 Honda City."),
            row("c", "User wants short replies."),
        )
        val dao = mockk<MemoryDao>(relaxed = true) {
            every { observeAll() } returns flowOf(stored)
            coEvery { getById(any()) } answers { stored.firstOrNull { it.id == firstArg() } }
        }
        val dispatchers = mockk<DispatcherProvider> { every { io } returns Dispatchers.Unconfined }
        val repo = MemoryRepositoryImpl(dao, HashingEmbeddingService(), InMemoryVectorStore(), dispatchers)

        repo.addMemory("Conversation Summary: talked about scooters.")
        coEvery { dao.getById(any()) } answers {
            (stored + row(firstArg(), "Conversation Summary: talked about scooters.")).firstOrNull { it.id == firstArg() }
        }

        val found = repo.searchMemories("", limit = 200).map { it.content }.toSet()

        assertEquals(4, found.size)
        assertEquals(true, found.containsAll(stored.map { it.content }))
    }

    /** Counts the texts it embeds; [salt] makes it a "different model". */
    private class CountingEmbedder(private val salt: String = "") : EmbeddingService {
        private val inner = HashingEmbeddingService()
        val embedded = mutableListOf<String>()
        override val dimension = inner.dimension
        override suspend fun embed(text: String): FloatArray = inner.embed(salt + text)
        override suspend fun embedAll(texts: List<String>): List<FloatArray> {
            embedded += texts
            return texts.map { embed(it) }
        }
    }

    @Test
    fun `the next launch reuses saved vectors and embeds only new or edited memories`() = runTest {
        val file = java.io.File.createTempFile("memory_vectors", ".bin").apply { delete(); deleteOnExit() }
        val dispatchers = mockk<DispatcherProvider> { every { io } returns Dispatchers.Unconfined }
        fun launch(rows: List<MemoryEntity>, embedder: CountingEmbedder): MemoryRepositoryImpl {
            val dao = mockk<MemoryDao>(relaxed = true) {
                every { observeAll() } returns flowOf(rows)
                coEvery { getById(any()) } answers { rows.firstOrNull { it.id == firstArg() } }
            }
            return MemoryRepositoryImpl(dao, embedder, InMemoryVectorStore(), dispatchers, MemoryVectorCache(file))
        }
        val first = listOf(row("a", "User prefers metric units."), row("b", "User wants short replies."))

        val e1 = CountingEmbedder()
        launch(first, e1).searchMemories("units", limit = 5)
        assertEquals(2, e1.embedded.size)

        // Restart: one memory edited, one added, one unchanged.
        val second = listOf(row("a", "User prefers metric units."), row("b", "User wants long replies."), row("c", "User has a cat."))
        val e2 = CountingEmbedder()
        val found = launch(second, e2).searchMemories("", limit = 10).map { it.id }.toSet()
        assertEquals(listOf("User wants long replies.", "User has a cat."), e2.embedded)
        assertEquals(setOf("a", "b", "c"), found)

        // A different embedding model: nothing is reused.
        val e3 = CountingEmbedder(salt = "other model ")
        launch(second, e3).searchMemories("cat", limit = 5)
        assertEquals(3, e3.embedded.size)
    }
}
