package com.hermes.agent.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hermes.agent.ui.postoffice.PostOfficeFeedViewModel
import com.hermes.agent.ui.theme.hermesFieldColors

/** "Fetch Post Office mail": pull mail from the night desk feed. Off by default. */
@Composable
fun PostOfficeFeedSection(viewModel: PostOfficeFeedViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ToggleRow(
                title = "Fetch Post Office mail",
                subtitle = "Pull mail held on the night desk every 15 minutes, when the app opens and " +
                    "when the Post Office screen opens. Files it into PO: threads; no model runs.",
                checked = state.enabled,
                onCheckedChange = viewModel::setEnabled,
            )
            HorizontalDivider()

            var url by remember(state.url) { mutableStateOf(state.url) }
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Feed URL") },
                supportingText = { Text("Use the .ts.net name, not a raw IP (cleartext is only allowed for named hosts).") },
                singleLine = true,
                colors = hermesFieldColors(),
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && url != state.url) viewModel.setUrl(url) },
            )

            var token by remember { mutableStateOf("") }
            var visible by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("Feed token") },
                placeholder = { Text(if (state.hasToken) "Saved (type to replace)" else "Read-only feed token") },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { RevealToggle(visible) { visible = !visible } },
                singleLine = true,
                colors = hermesFieldColors(),
                modifier = Modifier.fillMaxWidth().onFocusChanged {
                    if (!it.isFocused && token.isNotBlank()) {
                        viewModel.setToken(token)
                        token = ""
                    }
                },
            )

            OutlinedButton(
                onClick = {
                    if (url != state.url) viewModel.setUrl(url)
                    if (token.isNotBlank()) { viewModel.setToken(token); token = "" }
                    viewModel.fetchNow()
                },
                enabled = state.enabled,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Fetch now") }

            Text(
                text = "Last result: " + state.lastResult.ifBlank { "none yet" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
