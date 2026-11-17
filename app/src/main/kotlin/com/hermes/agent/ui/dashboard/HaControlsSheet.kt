package com.hermes.agent.ui.dashboard

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.hermes.agent.data.homeassistant.HaAlarm
import com.hermes.agent.data.homeassistant.HaClimate
import com.hermes.agent.data.homeassistant.HaCommand
import com.hermes.agent.data.homeassistant.HaCommands
import com.hermes.agent.data.homeassistant.HaCover
import com.hermes.agent.data.homeassistant.HaDashboard
import com.hermes.agent.data.homeassistant.HaFan
import com.hermes.agent.data.homeassistant.HaFeatures
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.data.homeassistant.HaMedia
import com.hermes.agent.data.homeassistant.HaNumber
import com.hermes.agent.data.homeassistant.HaTodoItem
import com.hermes.agent.ui.theme.hermesSwitchColors
import com.jeeves.core.theme.GeistMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The per-domain controls in the long-press sheet: automation (run now), climate, fan, media
 * player, cover, lock, alarm panel, select, number, camera and to-do list. All of them read what
 * the entity says it supports (`supported_features`, option lists, min/max) so a device added later
 * works without code; every action is a [HaCommand] sent through the view model's one path.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaDomainControls(
    item: HaItem,
    onCommand: (HaCommand) -> Unit,
    loadTodo: suspend (String) -> List<HaTodoItem>?,
    loadSnapshot: suspend (String) -> ByteArray?,
) {
    if (!item.available) return
    val id = item.entityId
    val state = item.state
    when (item.domain) {
        "automation" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onCommand(HaCommands.trigger(id)) }, modifier = Modifier.fillMaxWidth()) { Text("Run now") }
            val last = state.attr("last_triggered")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
            Text(
                last?.let { "Last ran " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) } ?: "Has not run yet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        "button", "input_button" -> Button(onClick = { onCommand(HaCommands.press(id)) }, modifier = Modifier.fillMaxWidth()) { Text("Press") }
        "climate" -> {
            val m = HaClimate.parse(state)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (m.canTarget || m.target != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Target", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                m.target?.let { HaDashboard.number(it) + "°" } ?: "—",
                                style = MaterialTheme.typography.headlineMedium,
                                fontFamily = GeistMono,
                                fontWeight = FontWeight.SemiBold,
                            )
                            m.current?.let { Text("Now ${HaDashboard.number(it)}°", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        if (m.canTarget) {
                            IconButton(onClick = { HaClimate.stepped(m, -1)?.let { onCommand(HaCommands.climateTemperature(id, it)) } }) {
                                Icon(Icons.Outlined.Remove, contentDescription = "Lower target")
                            }
                            IconButton(onClick = { HaClimate.stepped(m, 1)?.let { onCommand(HaCommands.climateTemperature(id, it)) } }) {
                                Icon(Icons.Outlined.Add, contentDescription = "Raise target")
                            }
                        }
                    }
                }
                if (m.hvacModes.isNotEmpty()) {
                    Text("Mode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        m.hvacModes.forEach { mode ->
                            FilterChip(selected = mode == m.hvacMode, onClick = { onCommand(HaCommands.climateMode(id, mode)) }, label = { Text(HaDashboard.humanize(mode)) })
                        }
                    }
                }
                if (m.canFanMode) {
                    Text("Fan", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        m.fanModes.forEach { mode ->
                            FilterChip(selected = mode == m.fanMode, onClick = { onCommand(HaCommands.climateFanMode(id, mode)) }, label = { Text(HaDashboard.humanize(mode)) })
                        }
                    }
                }
            }
        }
        "fan" -> {
            val m = HaFan.parse(state)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (m.canSpeed) {
                    var value by remember(id, m.percentage) { mutableFloatStateOf((m.percentage ?: 0).toFloat()) }
                    Text("Speed ${value.roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = value,
                        onValueChange = { value = it },
                        onValueChangeFinished = { onCommand(HaCommands.fanSpeed(id, value.roundToInt())) },
                        valueRange = 0f..100f,
                    )
                }
                if (m.canOscillate) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Oscillate", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Switch(
                            checked = m.oscillating == true,
                            onCheckedChange = { onCommand(HaCommands.fanOscillate(id, it)) },
                            colors = hermesSwitchColors(),
                        )
                    }
                }
            }
        }
        "media_player" -> {
            val m = HaMedia.parse(state)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (m.title != null || m.artist != null) {
                    Text(m.title.orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    m.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (m.canPrevious) IconButton(onClick = { onCommand(HaCommands.mediaTransport(id, "media_previous_track")) }) {
                        Icon(Icons.Outlined.SkipPrevious, contentDescription = "Previous")
                    }
                    if (m.canPause || m.canPlay) IconButton(onClick = { onCommand(HaCommands.mediaTransport(id, HaMedia.playPauseService(m))) }) {
                        Icon(if (m.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (m.playing) "Pause" else "Play")
                    }
                    if (m.canStop) IconButton(onClick = { onCommand(HaCommands.mediaTransport(id, "media_stop")) }) {
                        Icon(Icons.Outlined.Stop, contentDescription = "Stop")
                    }
                    if (m.canNext) IconButton(onClick = { onCommand(HaCommands.mediaTransport(id, "media_next_track")) }) {
                        Icon(Icons.Outlined.SkipNext, contentDescription = "Next")
                    }
                }
                if (m.canVolumeSet) {
                    var value by remember(id, m.volume) { mutableFloatStateOf((m.volume ?: 0.0).toFloat()) }
                    Text("Volume ${(value * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = value,
                        onValueChange = { value = it },
                        onValueChangeFinished = { onCommand(HaCommands.mediaVolume(id, value.toDouble())) },
                    )
                } else if (m.canVolumeStep) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Volume", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onCommand(HaCommands.mediaTransport(id, "volume_down")) }) { Icon(Icons.Outlined.Remove, contentDescription = "Volume down") }
                        IconButton(onClick = { onCommand(HaCommands.mediaTransport(id, "volume_up")) }) { Icon(Icons.Outlined.Add, contentDescription = "Volume up") }
                    }
                }
                if (m.canSource) {
                    HaDropdown("Source", m.source, m.sources) { onCommand(HaCommands.mediaSource(id, it)) }
                }
                if (m.canTurnOn || m.canTurnOff) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (m.canTurnOn) OutlinedButton(onClick = { onCommand(HaCommands.mediaTransport(id, "turn_on")) }) { Text("Turn on") }
                        if (m.canTurnOff) OutlinedButton(onClick = { onCommand(HaCommands.mediaTransport(id, "turn_off")) }) { Text("Turn off") }
                    }
                }
            }
        }
        "cover" -> {
            val m = HaCover.parse(state)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (m.canOpen) Button(onClick = { onCommand(HaCommands.cover(id, "open_cover")) }, modifier = Modifier.weight(1f)) { Text("Open") }
                    if (m.canStop) OutlinedButton(onClick = { onCommand(HaCommands.cover(id, "stop_cover")) }, modifier = Modifier.weight(1f)) { Text("Stop") }
                    if (m.canClose) Button(onClick = { onCommand(HaCommands.cover(id, "close_cover")) }, modifier = Modifier.weight(1f)) { Text("Close") }
                }
                if (m.canPosition) {
                    var value by remember(id, m.position) { mutableFloatStateOf((m.position ?: 0).toFloat()) }
                    Text("Position ${value.roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = value,
                        onValueChange = { value = it },
                        onValueChangeFinished = { onCommand(HaCommands.coverPosition(id, value.roundToInt())) },
                        valueRange = 0f..100f,
                    )
                }
            }
        }
        "lock" -> {
            val locked = state.state == "locked"
            Button(onClick = { onCommand(HaCommands.lock(id, lock = !locked)) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (locked) "Unlock" else "Lock")
            }
        }
        "alarm_control_panel" -> {
            val m = HaAlarm.parse(state)
            var code by remember(id) { mutableStateOf("") }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (m.needsCode) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("Code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (m.state != "disarmed") {
                    Button(onClick = { onCommand(HaCommands.alarmDisarm(id, code)) }, modifier = Modifier.fillMaxWidth()) { Text("Disarm") }
                }
                if (m.state == "disarmed") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        m.armModes.forEach { mode ->
                            OutlinedButton(onClick = { onCommand(HaCommands.alarmArm(id, mode, code)) }) { Text("Arm ${mode.label.lowercase()}") }
                        }
                    }
                }
            }
        }
        "select", "input_select" -> HaDropdown("Option", state.state, HaFeatures.strings(state, "options")) { onCommand(HaCommands.select(id, it)) }
        "number", "input_number" -> {
            val m = HaNumber.parse(state)
            var value by remember(id, m.value) { mutableFloatStateOf((m.value ?: m.min).toFloat()) }
            val steps = (((m.max - m.min) / m.step).toInt() - 1).coerceIn(0, 1000)
            Column {
                Text(
                    HaDashboard.number(value.toDouble()) + (m.unit?.let { " $it" } ?: ""),
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(
                    value = value,
                    onValueChange = { value = it },
                    onValueChangeFinished = { onCommand(HaCommands.number(id, value.toDouble())) },
                    valueRange = m.min.toFloat()..m.max.toFloat(),
                    steps = steps,
                )
            }
        }
        "camera" -> HaCameraPreview(id, loadSnapshot)
        "todo" -> HaTodoList(id, loadTodo)
    }
}

/** A labelled drop-down: the button shows the current choice, the menu lists the rest. */
@Composable
private fun HaDropdown(label: String, current: String?, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(current ?: "Choose…", maxLines = 1, modifier = Modifier.weight(1f))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onPick(o) })
                }
            }
        }
    }
}

/** A snapshot from `/api/camera_proxy`, re-fetched every 10 seconds, and only while the sheet is on screen and the app is in front. */
@Composable
private fun HaCameraPreview(entityId: String, load: suspend (String) -> ByteArray?) {
    var image by remember(entityId) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var failed by remember(entityId) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(entityId) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val bytes = load(entityId)
                val bmp = bytes?.let { withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                if (bmp != null) { image = bmp.asImageBitmap(); failed = false } else failed = true
                delay(SNAPSHOT_INTERVAL_MS)
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp)).background(scheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val img = image
        if (img != null) {
            Image(img, contentDescription = "Camera snapshot", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(200.dp))
        } else {
            Text(if (failed) "No picture from the camera" else "Loading…", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
    Text("Refreshes every 10 seconds while open", style = MaterialTheme.typography.labelSmall, color = scheme.outline)
}

private const val SNAPSHOT_INTERVAL_MS = 10_000L

/** A to-do list's lines, read-only. */
@Composable
private fun HaTodoList(entityId: String, load: suspend (String) -> List<HaTodoItem>?) {
    var items by remember(entityId) { mutableStateOf<List<HaTodoItem>?>(null) }
    var failed by remember(entityId) { mutableStateOf(false) }
    LaunchedEffect(entityId) {
        val r = load(entityId)
        if (r == null) failed = true else items = r
    }
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val list = items
        when {
            failed -> Text("Couldn't load the list.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            list == null -> Text("Loading…", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            list.isEmpty() -> Text("Nothing on the list.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            else -> list.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        if (t.done) Icons.Outlined.Check else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = if (t.done) "Done" else "To do",
                        tint = scheme.outline,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(t.summary, style = MaterialTheme.typography.bodyMedium, color = if (t.done) scheme.outline else scheme.onSurface)
                }
            }
        }
    }
}
