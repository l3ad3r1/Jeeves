package com.hermes.agent.data.repository

import com.hermes.agent.data.local.dao.KanbanTicketDao
import com.hermes.agent.data.local.entity.KanbanTicketEntity
import com.hermes.agent.domain.model.KanbanStatus
import com.hermes.agent.domain.model.KanbanTicket
import com.hermes.agent.domain.model.TicketPriority
import com.hermes.agent.domain.repository.KanbanRepository
import com.hermes.agent.util.IdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class KanbanRepositoryImpl @Inject constructor(
    private val dao: KanbanTicketDao,
) : KanbanRepository {

    override fun observe(): Flow<List<KanbanTicket>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun get(id: String): KanbanTicket? = dao.getById(id)?.toDomain()

    override suspend fun nextTodo(): KanbanTicket? =
        dao.getByStatus(KanbanStatus.TODO.name).firstOrNull()?.toDomain()

    override fun observeTodoCount(): Flow<Int> =
        dao.observeCountByStatus(KanbanStatus.TODO.name)

    override suspend fun create(
        title: String,
        body: String,
        priority: TicketPriority,
        assignee: String?,
        tags: List<String>,
    ): KanbanTicket {
        val now = System.currentTimeMillis()
        val ticket = KanbanTicket(
            id = "t_" + IdGenerator.newId().take(8),
            title = title,
            body = body,
            status = KanbanStatus.TODO,
            assignee = assignee,
            priority = priority,
            tags = tags,
            createdAt = now,
            updatedAt = now,
        )
        dao.upsert(KanbanTicketEntity.fromDomain(ticket))
        return ticket
    }

    override suspend fun moveTo(id: String, status: KanbanStatus) {
        dao.updateStatus(id, status.name, System.currentTimeMillis())
    }

    override suspend fun complete(id: String, result: String?) {
        val now = System.currentTimeMillis()
        dao.complete(id, KanbanStatus.DONE.name, result, now, now)
    }

    override suspend fun delete(id: String) = dao.delete(id)

    /**
     * Deliberately does nothing. This used to insert four developer demo tickets whenever the board
     * was empty, so deleting them all brought them back, and the two TODO ones were then run by the
     * background agent as real prompts. The interface method stays for the shared agent-core.
     */
    override suspend fun seedIfEmpty() = Unit
}
