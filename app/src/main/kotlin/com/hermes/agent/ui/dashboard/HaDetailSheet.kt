package com.hermes.agent.ui.dashboard

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermes.agent.data.homeassistant.HaAction
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.data.homeassistant.HaSafety
import com.hermes.agent.data.homeassistant.HaState
import com.jeeves.core.theme.GeistMono
import com.hermes.agent.ui.theme.hermesSwitchColors
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Everything about one entity: state, when it last changed, every attribute; a light's brightness;
 * and the two local options, "pin to favourites" and "ask before switching off".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HaDetailSheet(
    item: HaItem,
    askBeforeOff: Boolean,
    onDismiss: () -> Unit,
    onSetOn: (Boolean) -> Unit,
    onRun: () -> Unit,
    onBrightness: (Int) -> Unit,
    onPinned: (Boolean) -> Unit,
    onAskBeforeOff: (Boolean) -> Unit,
    onCommand: (com.hermes.agent.data.homeassistant.HaCommand) -> Unit,
    loadTodo: suspend (String) -> List<com.hermes.agent.data.homeassistant.HaTodoItem>?,
    loadSnapshot: suspend (String) -> ByteArray?,
) {
    val state = item.state
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    item.entityId,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = GeistMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.valueWithUnit, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(item.areaName, changedText(state)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when (item.action) {
                    HaAction.TOGGLE -> Switch(
                        checked = item.on,
                        onCheckedChange = onSetOn,
                        enabled = item.available,
                        colors = hermesSwitchColors(),
                    )
                    HaAction.RUN -> Button(onClick = onRun, enabled = item.available) {
                        Text(if (item.domain == "scene") "Activate" else "Run")
                    }
                    HaAction.PRESS, HaAction.DETAIL, HaAction.NONE -> Unit
                }
            }

            HaDomainControls(item, onCommand, loadTodo, loadSnapshot)

            if (item.domain == "light" && item.on && supportsBrightness(state)) {
                val current = ((state.attrNumber("brightness") ?: 255.0) / 255.0 * 100).toFloat().coerceIn(1f, 100f)
                var value by remember(item.entityId, current) { mutableFloatStateOf(current) }
                Column {
                    Text("Brightness ${value.toInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = value,
                        onValueChange = { value = it },
                        onValueChangeFinished = { onBrightness(value.toInt()) },
                        valueRange = 1f..100f,
                    )
                }
            }

            if (item.action != HaAction.NONE) {
                HorizontalDivider()
                OptionRow("Pin to favourites", "Shows it in the list at the top.", item.pinned, true, onPinned)
                if (HaSafety.isGuardable(item.entityId)) {
                    val builtIn = item.domain == "switch" && HaSafety.matchesProtectedWords(item.entityId, state.friendlyName ?: item.name)
                    OptionRow(
                        "Ask before switching off",
                        if (builtIn) "Always on for this one: its name says it keeps something important running." else "Confirm first, in case it powers something you rely on.",
                        askBeforeOff || builtIn,
                        !builtIn,
                        onAskBeforeOff,
                    )
                }
            }

            HorizontalDivider()
            Text("Attributes", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            if (state.attributes.isEmpty()) {
                Text("None", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.attributes.toSortedMap().forEach { (key, value) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(key, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                    Text(
                        value.toString().trim('"').take(240),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = GeistMono,
                        modifier = Modifier.weight(0.6f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun OptionRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, colors = hermesSwitchColors())
    }
}

private fun supportsBrightness(state: HaState): Boolean =
    (state.attributes["supported_color_modes"] as? JsonArray)
        ?.any { (it as? JsonPrimitive)?.contentOrNull.let { mode -> mode != null && mode != "onoff" } } == true

private fun changedText(state: HaState): String? {
    val ms = ((state.lastChanged ?: return null) * 1000).toLong()
    return "changed " + DateUtils.getRelativeTimeSpanString(ms, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
}
