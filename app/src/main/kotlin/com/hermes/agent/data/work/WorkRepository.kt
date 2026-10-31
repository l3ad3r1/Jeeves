package com.hermes.agent.data.work

import com.hermes.agent.domain.repository.AgentTaskRepository
import com.hermes.agent.domain.repository.CronRepository
import com.hermes.agent.domain.repository.KanbanRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Every piece of work Jeeves knows about, as one list. Combines the existing stores live;
 * writes still go to each store's own repository.
 */
@Singleton
class WorkRepository @Inject constructor(
    private val kanban: KanbanRepository,
    private val tasks: AgentTaskRepository,
    private val cron: CronRepository,
) {
    fun observe(): Flow<List<WorkItem>> =
        combine(kanban.observe(), tasks.observe(), cron.observe()) { t, a, r -> WorkItems.merge(t, a, r) }
}
