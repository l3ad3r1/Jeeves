package com.hermes.agent.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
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
import com.hermes.agent.ui.swarm.SwarmControlViewModel
import com.hermes.agent.ui.theme.hermesFieldColors

/** Lets Jeeves see and control the Hermes swarm on op8 over the tailnet. Actions still ask for confirmation. */
@Composable
fun SwarmControlSection(viewModel: SwarmControlViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Lets Jeeves check the swarm and, after you confirm, start or stop a run or post a task. " +
                    "It can never approve swarm rules or proposals.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var url by remember(state.url) { mutableStateOf(state.url) }
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Control URL") },
                supportingText = { Text("Use the .ts.net name. A different server removes the saved token.") },
                singleLine = true,
                colors = hermesFieldColors(),
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && url != state.url) viewModel.setUrl(url) },
            )
            var token by remember { mutableStateOf("") }
            var visible by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("Swarm token") },
                placeholder = { Text(if (state.hasToken) "Saved (type to replace)" else "Control token from op8") },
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
                    viewModel.test()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Test connection") }
            if (state.testResult.isNotBlank()) {
                Text(state.testResult, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
