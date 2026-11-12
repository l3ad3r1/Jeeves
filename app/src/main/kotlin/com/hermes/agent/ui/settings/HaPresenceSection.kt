package com.hermes.agent.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hermes.agent.data.presence.PresenceState
import com.hermes.agent.data.presence.WebhookKind
import com.hermes.agent.data.presence.WebhookSave
import com.hermes.agent.ui.theme.hermesFieldColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Labels shown in the Home Assistant presence section; one place so the UI and the docs agree. */
internal object HaPresenceText {
    const val HEADER = "Home Assistant presence"
    const val TOGGLE_TITLE = "Tell Home Assistant when I arrive or leave"
    const val TOGGLE_SUBTITLE = "Detects whether your phone is on the home network and calls two Home Assistant " +
        "webhooks over the tailnet when that changes, from any network. Off by default."
    const val HOME_CHECK = "Home network check"
    const val HOME_CHECK_HINT = "host:port of something that only answers at home, e.g. 192.168.8.183:8123"
    const val TAILNET_NAME = "Home Assistant tailnet name"
    const val TAILNET_NAME_HINT = "homeassistant.<tailnet>.ts.net (a name, not a 100.x address)"
    const val TAILNET_PORT = "Port"
    const val ARRIVED = "Arrived webhook"
    const val LEFT = "Left webhook"
    const val WEBHOOK_HINT = "Webhook URL or id"
    const val WEBHOOK_SAVED = "Saved (type to replace)"
    const val WEBHOOK_REJECTED = "No webhook id found, nothing saved"
    const val WEBHOOK_NOT_SEALED = "Could not encrypt it on this device, nothing saved"
    const val ENTITY = "Check entity (optional)"
    const val ENTITY_HINT = "input_boolean.example: read back after each report"
    const val CHECK_NOW = "Check now"
    const val REPORT_NOW = "Report current state"
}

private fun PresenceState?.label() = when (this) {
    PresenceState.HOME -> "At home"
    PresenceState.AWAY -> "Away"
    null -> "Unknown"
}

private fun clock(at: Long) = SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(at))

/** "Home Assistant presence": reports arriving and leaving to two Home Assistant webhooks. Off by default. */
@Composable
fun HaPresenceSection(viewModel: HaPresenceViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ToggleRow(
                title = HaPresenceText.TOGGLE_TITLE,
                subtitle = HaPresenceText.TOGGLE_SUBTITLE,
                checked = state.enabled,
                onCheckedChange = viewModel::setEnabled,
            )
            HorizontalDivider()

            var homeCheck by remember(state.homeCheck) { mutableStateOf(state.homeCheck) }
            var homeCheckError by remember { mutableStateOf<String?>(null) }
            OutlinedTextField(
                value = homeCheck,
                onValueChange = { homeCheck = it },
                label = { Text(HaPresenceText.HOME_CHECK) },
                placeholder = { Text("192.168.8.183:8123") },
                supportingText = { Text(homeCheckError ?: HaPresenceText.HOME_CHECK_HINT) },
                isError = homeCheckError != null,
                singleLine = true,
                colors = hermesFieldColors(),
                modifier = Modifier.fillMaxWidth().onFocusChanged {
                    if (!it.isFocused && homeCheck != state.homeCheck) homeCheckError = viewModel.setHomeCheck(homeCheck)
                },
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                var host by remember(state.tailnetHost) { mutableStateOf(state.tailnetHost) }
                var hostError by remember { mutableStateOf<String?>(null) }
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(HaPresenceText.TAILNET_NAME) },
                    placeholder = { Text("homeassistant.<tailnet>.ts.net") },
                    supportingText = { Text(hostError ?: HaPresenceText.TAILNET_NAME_HINT) },
                    isError = hostError != null,
                    singleLine = true,
                    colors = hermesFieldColors(),
                    modifier = Modifier.weight(1f).onFocusChanged {
                        if (!it.isFocused && host != state.tailnetHost) hostError = viewModel.setTailnetHost(host)
                    },
                )
                var port by remember(state.tailnetPort) { mutableStateOf(state.tailnetPort.toString()) }
                var portError by remember { mutableStateOf<String?>(null) }
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it },
                    label = { Text(HaPresenceText.TAILNET_PORT) },
                    supportingText = { portError?.let { Text(it) } },
                    isError = portError != null,
                    singleLine = true,
                    colors = hermesFieldColors(),
                    modifier = Modifier.width(96.dp).onFocusChanged {
                        if (!it.isFocused && port != state.tailnetPort.toString()) portError = viewModel.setTailnetPort(port)
                    },
                )
            }

            WebhookField(
                label = HaPresenceText.ARRIVED,
                saved = state.hasArrivedWebhook,
                onSave = { viewModel.setWebhook(WebhookKind.ARRIVED, it) },
            )
            WebhookField(
                label = HaPresenceText.LEFT,
                saved = state.hasLeftWebhook,
                onSave = { viewModel.setWebhook(WebhookKind.LEFT, it) },
            )

            var entity by remember(state.checkEntity) { mutableStateOf(state.checkEntity) }
            var entityError by remember { mutableStateOf<String?>(null) }
            OutlinedTextField(
                value = entity,
                onValueChange = { entity = it },
                label = { Text(HaPresenceText.ENTITY) },
                supportingText = { Text(entityError ?: HaPresenceText.ENTITY_HINT) },
                isError = entityError != null,
                singleLine = true,
                colors = hermesFieldColors(),
                modifier = Modifier.fillMaxWidth().onFocusChanged {
                    if (!it.isFocused && entity != state.checkEntity) entityError = viewModel.setCheckEntity(entity)
                },
            )

            OutlinedButton(
                onClick = viewModel::checkNow,
                enabled = state.enabled,
                modifier = Modifier.fillMaxWidth(),
            ) { ButtonLabel(HaPresenceText.CHECK_NOW) }
            OutlinedButton(
                onClick = viewModel::reportNow,
                enabled = state.enabled,
                modifier = Modifier.fillMaxWidth(),
            ) { ButtonLabel(HaPresenceText.REPORT_NOW) }

            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                text = "Detected: " + state.detected.label() +
                    if (state.lastCheckAt > 0) " (checked ${clock(state.lastCheckAt)})" else "",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
            Text(
                text = "Last result: " + state.lastResult.ifBlank { "none yet" },
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        }
    }
}

/** A secret field: the pasted URL or id is reduced to its id on save and never shown again. */
@Composable
private fun WebhookField(label: String, saved: Boolean, onSave: (String) -> WebhookSave) {
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<WebhookSave?>(null) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; result = null },
        label = { Text(label) },
        placeholder = { Text(if (saved) HaPresenceText.WEBHOOK_SAVED else HaPresenceText.WEBHOOK_HINT) },
        supportingText = {
            Text(
                when (result) {
                    WebhookSave.INVALID -> HaPresenceText.WEBHOOK_REJECTED
                    WebhookSave.NOT_SEALED -> HaPresenceText.WEBHOOK_NOT_SEALED
                    else -> if (saved) "Saved" else "Not set"
                },
            )
        },
        isError = result == WebhookSave.INVALID || result == WebhookSave.NOT_SEALED,
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        colors = hermesFieldColors(),
        modifier = Modifier.fillMaxWidth().onFocusChanged {
            if (!it.isFocused && text.isNotBlank()) {
                result = onSave(text)
                text = ""
            }
        },
    )
}
