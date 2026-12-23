package com.hermes.agent.ui.activity

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hermes.agent.data.work.WorkFilter
import com.hermes.agent.data.work.WorkItem
import com.hermes.agent.data.work.WorkKind
import com.hermes.agent.data.work.WorkState
import com.hermes.agent.domain.tool.DataEgress
import com.hermes.agent.domain.tool.PendingConfirmation
import com.hermes.agent.ui.components.describeArguments
import com.hermes.agent.ui.navigation.ShellHeader
import com.hermes.agent.ui.navigation.TopLevelDestination
import com.hermes.agent.ui.settings.NavItem
import com.hermes.agent.ui.settings.SettingsGroup

/**
 * Activity tab: every piece of work Jeeves is doing or has done — tickets, background tasks and
 * routines — as one list with one set of states, the tool call waiting for your OK at the top,
 * and the full management screens below.
 */
@Composable
fun ActivityScreen(
    onNavigate: (String) -> Unit,
    onOpenProfile: () -> Unit,
    viewModel: ActivityViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val counts by viewModel.counts.collectAsStateWithLifecycle()
    val pending by viewModel.pendingApproval.collectAsStateWithLifecycle()
    fun nav(route: String): () -> Unit = { onNavigate(route) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { ShellHeader(title = "Activity", onOpenProfile = onOpenProfile) }
        item { com.hermes.agent.ui.browser.BrowserSessionChip(onOpen = { onNavigate("browser") }) }
        pending?.let { p ->
            item(key = "approval:${p.id}") { ApprovalCard(p, viewModel::answer) }
        }
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WorkFilter.entries.forEach { f ->
                    FilterChip(
                        selected = f == filter,
                        onClick = { viewModel.setFilter(f) },
                        label = { Text("${f.label} ${counts[f] ?: 0}") },
                    )
                }
            }
        }
        if (items.isEmpty()) {
            item {
                Text(
                    text = emptyText(filter),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp),
                )
            }
        }
        items(items, key = { it.key }) { item ->
            WorkRow(item, onClick = { onNavigate(detailRoute(item)) })
        }
        item {
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsGroup(
                    "Manage",
                    listOf(
                        NavItem(Icons.Outlined.ViewColumn, "Task board", "Add, move and review tickets", nav("kanban")),
                        NavItem(Icons.AutoMirrored.Outlined.Send, "Background tasks", "Hand Jeeves a task to run on its own", nav("delegate")),
                        NavItem(Icons.Outlined.Schedule, "Routines", "Recurring tasks, here and on your PC", nav("schedule")),
                        NavItem(Icons.Outlined.Computer, "PC bots", "Your desktop agents and their chats", nav("bots")),
                        NavItem(Icons.Outlined.History, "What Jeeves did", "Every tool run, newest first", nav("activity_ledger")),
                    ),
                )
            }
        }
    }
}

/** Each kind opens the screen that already knows how to show and edit it. */
private fun detailRoute(item: WorkItem): String = when (item.kind) {
    WorkKind.TICKET -> TopLevelDestination.ticketRoute(item.sourceId)
    WorkKind.BACKGROUND -> TopLevelDestination.DELEGATE.route
    WorkKind.ROUTINE -> TopLevelDestination.SCHEDULE.route
}

private fun emptyText(filter: WorkFilter): String = when (filter) {
    WorkFilter.ALL -> "Nothing yet. Ask Jeeves to do something in Talk, or add a task below."
    WorkFilter.NEEDS_YOU -> "Nothing is waiting on you."
    WorkFilter.ACTIVE -> "Nothing is running right now."
    WorkFilter.SCHEDULED -> "No routines yet."
    WorkFilter.FINISHED -> "Nothing finished yet."
}

@Composable
private fun ApprovalCard(pending: PendingConfirmation, onAnswer: (String, Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Needs your OK", style = MaterialTheme.typography.labelLarge)
            Text(pending.call.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            // A memory decision is never cut short: the user has to see the whole fact before allowing it.
            val lines = if (DataEgress.target(pending.call).first == "life_memory_decide") Int.MAX_VALUE else 6
            Text(describeArguments(pending), style = MaterialTheme.typography.bodySmall, maxLines = lines, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                Button(onClick = { onAnswer(pending.id, true) }) { Text("Allow") }
                OutlinedButton(onClick = { onAnswer(pending.id, false) }) { Text("Deny") }
            }
        }
    }
}

@Composable
private fun WorkRow(item: WorkItem, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(kindIcon(item.kind), contentDescription = item.kind.label, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                item.detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            StatePill(item.state)
        }
    }
}

private fun kindIcon(kind: WorkKind): ImageVector = when (kind) {
    WorkKind.TICKET -> Icons.Outlined.ViewColumn
    WorkKind.BACKGROUND -> Icons.AutoMirrored.Outlined.Send
    WorkKind.ROUTINE -> Icons.Outlined.Schedule
}

@Composable
private fun StatePill(state: WorkState) {
    val scheme = MaterialTheme.colorScheme
    // Container/content pairs from the scheme's own roles, so contrast holds in every theme (L-028).
    val (bg: Color, fg: Color) = when (state) {
        WorkState.NEEDS_YOU -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        WorkState.RUNNING -> scheme.primaryContainer to scheme.onPrimaryContainer
        WorkState.FAILED -> scheme.errorContainer to scheme.onErrorContainer
        else -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(50), color = bg, contentColor = fg) {
        Text(
            state.label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
