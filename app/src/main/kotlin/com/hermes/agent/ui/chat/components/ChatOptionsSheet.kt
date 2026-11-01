package com.hermes.agent.ui.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hermes.agent.data.chat.ChatOptions
import com.hermes.agent.domain.model.StandingInstructions

/**
 * One chat's own settings: its instructions, how inventive replies are, how long they may get and
 * how much of the conversation goes with each message. "Default" follows the app-wide behaviour.
 * Nothing changes until Save.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatOptionsSheet(
    current: ChatOptions,
    onSave: (ChatOptions) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(current) { mutableStateOf(current) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Options for this chat", style = MaterialTheme.typography.titleLarge)

            OutlinedTextField(
                value = draft.instructions,
                onValueChange = { draft = draft.copy(instructions = it.take(StandingInstructions.MAX_LENGTH)) },
                label = { Text("Instructions for this chat") },
                placeholder = { Text("e.g. Reply in Spanish. Keep answers short.") },
                supportingText = { Text("Added to Jeeves' standing instructions, for this chat only.") },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )

            ChoiceGroup(
                title = "Temperature",
                note = "How inventive replies are. Cloud models only; the model on this phone uses its own setting.",
                options = listOf<Pair<Double?, String>>(null to "Default") +
                    ChatOptions.TEMPERATURES.map { (t, name) -> t to "$name ($t)" },
                selected = draft.temperature,
                onSelect = { draft = draft.copy(temperature = it) },
            )

            ChoiceGroup(
                title = "Longest reply",
                note = "A cap on reply length, in tokens (about ¾ of a word each). Cloud models only.",
                options = listOf<Pair<Int?, String>>(null to "No cap") +
                    ChatOptions.REPLY_LENGTHS.map { it to it.toString() },
                selected = draft.maxReplyTokens,
                onSelect = { draft = draft.copy(maxReplyTokens = it) },
            )

            ChoiceGroup(
                title = "History sent with each message",
                note = "Recent turns are sent word for word up to this size; older ones go as a short summary. " +
                    "More remembers better but costs more and is slower.",
                options = listOf<Pair<Int?, String>>(null to "Default (${ChatOptions.DEFAULT_HISTORY_BUDGET / 1000}K)") +
                    ChatOptions.HISTORY_BUDGETS.filter { it != ChatOptions.DEFAULT_HISTORY_BUDGET }
                        .map { it to "${it / 1000}K" },
                selected = draft.historyBudgetTokens,
                onSelect = { draft = draft.copy(historyBudgetTokens = it) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = { draft = ChatOptions() },
                    enabled = !draft.isDefault,
                ) { Text("Reset to defaults") }
                Button(
                    onClick = { onSave(draft) },
                    enabled = draft != current,
                ) { Text("Save") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceGroup(
    title: String,
    note: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) ->
                FilterChip(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    label = { Text(label) },
                )
            }
        }
    }
}
