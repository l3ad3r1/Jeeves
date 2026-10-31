package com.hermes.agent.data.work

import com.hermes.agent.domain.model.AgentTask
import com.hermes.agent.domain.model.AgentTaskStatus
import com.hermes.agent.domain.model.KanbanStatus
import com.hermes.agent.domain.model.KanbanTicket
import com.hermes.agent.domain.model.ScheduledTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkItemsTest {

    private fun ticket(id: String, status: KanbanStatus, updated: Long = 0L, result: String? = null) =
        KanbanTicket(id = id, title = "t$id", body = "body $id", status = status, result = result, createdAt = 0L, updatedAt = updated)

    @Test
    fun `every ticket status maps to a work state`() {
        val expected = mapOf(
            KanbanStatus.TODO to WorkState.QUEUED,
            KanbanStatus.IN_PROGRESS to WorkState.RUNNING,
            KanbanStatus.REVIEW to WorkState.NEEDS_YOU,
            KanbanStatus.BLOCKED to WorkState.NEEDS_YOU,
            KanbanStatus.DONE to WorkState.DONE,
            KanbanStatus.CANCELLED to WorkState.CANCELLED,
        )
        KanbanStatus.entries.forEach { s ->
            assertEquals(s.name, expected.getValue(s), WorkItems.fromTicket(ticket("1", s)).state)
        }
    }

    @Test
    fun `a blocked ticket says why`() {
        val item = WorkItems.fromTicket(ticket("1", KanbanStatus.BLOCKED, result = "\n  needs the API key\nmore"))
        assertEquals("Blocked: needs the API key", item.detail)
    }

    @Test
    fun `every background task status maps to a work state`() {
        val expected = mapOf(
            AgentTaskStatus.QUEUED to WorkState.QUEUED,
            AgentTaskStatus.RUNNING to WorkState.RUNNING,
            AgentTaskStatus.COMPLETED to WorkState.DONE,
            AgentTaskStatus.FAILED to WorkState.FAILED,
        )
        AgentTaskStatus.entries.forEach { s ->
            val item = WorkItems.fromAgentTask(AgentTask(id = "a", label = "l", prompt = "p", status = s, createdAt = 0L))
            assertEquals(s.name, expected.getValue(s), item.state)
        }
    }

    @Test
    fun `routines are scheduled or paused and show a readable schedule`() {
        val on = WorkItems.fromRoutine(ScheduledTask(id = "r", label = "Brief", prompt = "p", cronExpression = "0 8 * * *", createdAt = 0L))
        val off = WorkItems.fromRoutine(ScheduledTask(id = "r", label = "Brief", prompt = "p", cronExpression = "0 8 * * *", isEnabled = false, createdAt = 0L))
        assertEquals(WorkState.SCHEDULED, on.state)
        assertEquals(WorkState.PAUSED, off.state)
        assertEquals("Daily at 8 am", on.detail)
    }

    @Test
    fun `merge puts needs-you first, then newest first within a state`() {
        val merged = WorkItems.merge(
            tickets = listOf(
                ticket("done", KanbanStatus.DONE, updated = 900),
                ticket("old-review", KanbanStatus.REVIEW, updated = 100),
                ticket("new-review", KanbanStatus.REVIEW, updated = 200),
            ),
            tasks = listOf(AgentTask(id = "run", label = "run", prompt = "p", status = AgentTaskStatus.RUNNING, createdAt = 500)),
            routines = emptyList(),
        )
        assertEquals(listOf("new-review", "old-review", "run", "done"), merged.map { it.sourceId })
    }

    @Test
    fun `filters partition every state exactly once apart from All`() {
        val partial = WorkFilter.entries.filter { it != WorkFilter.ALL }
        WorkState.entries.forEach { s ->
            assertEquals(s.name, 1, partial.count { s in it.states })
        }
        assertTrue(WorkFilter.ALL.states.containsAll(WorkState.entries))
    }
}
