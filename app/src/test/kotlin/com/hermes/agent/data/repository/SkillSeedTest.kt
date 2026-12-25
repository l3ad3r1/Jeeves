package com.hermes.agent.data.repository

import com.hermes.agent.data.local.dao.SkillDao
import com.hermes.agent.data.local.entity.SkillEntity
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillSeedTest {

    private class FakeSkillDao : SkillDao {
        val rows = linkedMapOf<String, SkillEntity>()
        override fun observeAll() = flowOf(rows.values.toList())
        override suspend fun getAll() = rows.values.toList()
        override suspend fun getByName(name: String) = rows.values.firstOrNull { it.name == name }
        override suspend fun getById(id: String) = rows[id]
        override suspend fun upsert(skill: SkillEntity) { rows[skill.id] = skill }
        override suspend fun recordUse(name: String, ts: Long) {
            val s = getByName(name)!!
            rows[s.id] = s.copy(useCount = s.useCount + 1, lastUsedAt = ts)
        }
        override suspend fun setLifecycle(id: String, state: String) { rows[id] = rows[id]!!.copy(lifecycleState = state) }
        override suspend fun setPinned(id: String, pinned: Boolean) { rows[id] = rows[id]!!.copy(pinned = pinned) }
        override suspend fun delete(id: String) { rows.remove(id) }
        override suspend fun deleteAllBuiltIn() { rows.values.removeAll { it.isBuiltIn } }
    }

    private val dao = FakeSkillDao()
    private val repo = SkillRepositoryImpl(dao, mockk(relaxed = true))

    @Test
    fun `an improved built-in skill survives the next app start`() = runTest {
        repo.seedBuiltIn()
        val original = repo.getByName("research")!!
        repo.upsert(
            name = original.name, description = original.description, content = "# Better", category = original.category,
            tags = original.tags, version = "1.0.1", requiresTools = emptyList(), fallbackForTools = emptyList(),
            revisionNote = "Approved", sourceUrl = null, pinnedCommit = null, installedAt = null, lintStatus = null,
        )
        repo.seedBuiltIn()
        assertEquals("# Better", repo.getByName("research")!!.content)
        assertEquals(1, repo.getAll().count { it.name == "research" })
    }

    @Test
    fun `an untouched built-in is refreshed but keeps its use count and pin`() = runTest {
        repo.seedBuiltIn()
        val shipped = repo.getByName("summarize")!!
        repo.recordUse("summarize")
        dao.setPinned(shipped.id, true)
        dao.setLifecycle(shipped.id, "ARCHIVED")
        dao.upsert(dao.getById(shipped.id)!!.copy(content = "text from an older app version"))
        dao.upsert(dao.getById(shipped.id)!!.copy(id = "builtin-retired", name = "retired"))
        repo.seedBuiltIn()
        val after = repo.getByName("summarize")!!
        assertEquals(shipped.content, after.content)
        assertEquals(1, after.useCount)
        assertTrue(after.pinned)
        assertEquals("ARCHIVED", dao.getById(shipped.id)!!.lifecycleState)
        assertEquals(null, repo.getByName("retired"))
    }
}
