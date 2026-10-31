package com.hermes.agent.data.work

import com.hermes.agent.domain.model.AgentTask
import com.hermes.agent.domain.model.AgentTaskStatus
import com.hermes.agent.domain.model.CronPresets
import com.hermes.agent.domain.model.KanbanStatus
import com.hermes.agent.domain.model.KanbanTicket
import com.hermes.agent.domain.model.ScheduledTask

/** Where a piece of work lives; decides which existing screen shows its detail. */
enum class WorkKind(val label: String) {
    TICKET("Task"),
    BACKGROUND("Background"),
    ROUTINE("Routine"),
}

/**
 * One state vocabulary for all the work Jeeves does. Each source keeps its own status enum;
 * these are what the Activity tab shows and filters on. Declaration order is display order.
 */
enum class WorkState(val label: String) {
    NEEDS_YOU("Needs you"),
    RUNNING("Running"),
    QUEUED("Queued"),
    SCHEDULED("Scheduled"),
    PAUSED("Paused"),
    FAILED("Failed"),
    DONE("Done"),
    CANCELLED("Cancelled"),
}

/** The Activity tab's filter chips, each a set of [WorkState]s. */
enum class WorkFilter(val label: String, val states: Set<WorkState>) {
    ALL("All", WorkState.entries.toSet()),
    NEEDS_YOU("Needs you", setOf(WorkState.NEEDS_YOU)),
    ACTIVE("In progress", setOf(WorkState.RUNNING, WorkState.QUEUED)),
    SCHEDULED("Routines", setOf(WorkState.SCHEDULED, WorkState.PAUSED)),
    FINISHED("Finished", setOf(WorkState.DONE, WorkState.FAILED, WorkState.CANCELLED)),
}

/**
 * A read model over the three stores that hold work today: Kanban tickets, delegated
 * background tasks and cron routines. Nothing is migrated; [sourceId] is the id in the
 * original store, so a row opens that store's own detail screen.
 */
data class WorkItem(
    val kind: WorkKind,
    val sourceId: String,
    val title: String,
    val detail: String?,
    val state: WorkState,
    /** The most recent moment something happened to this item, for ordering. */
    val updatedAt: Long,
) {
    val key: String get() = "${kind.name}:$sourceId"
}

object WorkItems {

    fun fromTicket(t: KanbanTicket): WorkItem = WorkItem(
        kind = WorkKind.TICKET,
        sourceId = t.id,
        title = t.title,
        // A ticket in REVIEW or BLOCKED is waiting on a person; say why rather than repeat the body.
        detail = when (t.status) {
            KanbanStatus.REVIEW -> "Ready for your review"
            KanbanStatus.BLOCKED -> t.result?.takeIf { it.isNotBlank() }?.let { "Blocked: ${it.oneLine()}" } ?: "Blocked"
            else -> (t.result ?: t.body).oneLine().takeIf { it.isNotBlank() }
        },
        state = when (t.status) {
            KanbanStatus.TODO -> WorkState.QUEUED
            KanbanStatus.IN_PROGRESS -> WorkState.RUNNING
            KanbanStatus.REVIEW, KanbanStatus.BLOCKED -> WorkState.NEEDS_YOU
            KanbanStatus.DONE -> WorkState.DONE
            KanbanStatus.CANCELLED -> WorkState.CANCELLED
        },
        updatedAt = maxOf(t.updatedAt, t.completedAt ?: 0L),
    )

    fun fromAgentTask(t: AgentTask): WorkItem = WorkItem(
        kind = WorkKind.BACKGROUND,
        sourceId = t.id,
        title = t.label,
        detail = (t.result ?: t.prompt).oneLine().takeIf { it.isNotBlank() },
        state = when (t.status) {
            AgentTaskStatus.QUEUED -> WorkState.QUEUED
            AgentTaskStatus.RUNNING -> WorkState.RUNNING
            AgentTaskStatus.COMPLETED -> WorkState.DONE
            AgentTaskStatus.FAILED -> WorkState.FAILED
        },
        updatedAt = maxOf(t.createdAt, t.startedAt ?: 0L, t.completedAt ?: 0L),
    )

    fun fromRoutine(r: ScheduledTask): WorkItem = WorkItem(
        kind = WorkKind.ROUTINE,
        sourceId = r.id,
        title = r.label,
        detail = CronPresets.labelFor(r.cronExpression),
        state = if (r.isEnabled) WorkState.SCHEDULED else WorkState.PAUSED,
        updatedAt = maxOf(r.createdAt, r.lastRunAt ?: 0L),
    )

    /** All work in display order: by state (needs-you first), then newest first. */
    fun merge(
        tickets: List<KanbanTicket>,
        tasks: List<AgentTask>,
        routines: List<ScheduledTask>,
    ): List<WorkItem> =
        (tickets.map(::fromTicket) + tasks.map(::fromAgentTask) + routines.map(::fromRoutine))
            .sortedWith(compareBy<WorkItem> { it.state.ordinal }.thenByDescending { it.updatedAt })

    private fun String.oneLine(): String =
        lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(140)
}
