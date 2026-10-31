package com.hermes.agent.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermes.agent.domain.tool.PendingConfirmation

/**
 * Asks the user to allow or deny one tool call. Shared by the chat and by the app shell, which
 * shows it on any screen so a request from background work is not left to time out unseen.
 * Dismissing counts as Deny.
 */
@Composable
fun ToolApprovalDialog(
    pending: PendingConfirmation,
    onAnswer: (requestId: String, approved: Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onAnswer(pending.id, false) },
        title = { Text("Approve action") },
        text = {
            Column {
                Text("Jeeves wants to run the following tool:")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = pending.call.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = describeArguments(pending),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(pending.id, true) }) { Text("Allow") }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(pending.id, false) }) { Text("Deny") }
        },
    )
}

/** The call's arguments, one `key: value` per line, exactly as the tool will receive them. */
fun describeArguments(pending: PendingConfirmation): String =
    pending.call.arguments.entries.joinToString("\n") { "${it.key}: ${it.value}" }
