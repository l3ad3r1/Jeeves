package com.hermes.agent.ui.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hermes.agent.ui.navigation.ShellHeader
import com.hermes.agent.ui.settings.NavItem
import com.hermes.agent.ui.settings.SettingsGroup

/**
 * Activity tab: all the work Jeeves does for you — the task board, background tasks, routines,
 * PC bots, and the record of what was done. Phase 1 of the rebuild gathers the existing screens
 * here; Phase 2 replaces them with one task list backed by a single task model.
 */
@Composable
fun ActivityScreen(
    onNavigate: (String) -> Unit,
    onOpenProfile: () -> Unit,
) {
    fun nav(route: String): () -> Unit = { onNavigate(route) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShellHeader(title = "Activity", onOpenProfile = onOpenProfile)
        SettingsGroup(
            "Work",
            listOf(
                NavItem(Icons.Outlined.ViewColumn, "Task board", "Tickets Jeeves and your bots are working through", nav("kanban")),
                NavItem(Icons.AutoMirrored.Outlined.Send, "Background tasks", "Work handed off to run on its own, and the results", nav("delegate")),
                NavItem(Icons.Outlined.Schedule, "Routines", "Recurring tasks on a schedule", nav("schedule")),
                NavItem(Icons.Outlined.Computer, "PC bots", "Your desktop agents and their chats", nav("bots")),
            ),
        )
        SettingsGroup(
            "Record",
            listOf(
                NavItem(Icons.Outlined.History, "What Jeeves did", "Every tool run and delegated task, newest first", nav("activity_ledger")),
            ),
        )
    }
}
