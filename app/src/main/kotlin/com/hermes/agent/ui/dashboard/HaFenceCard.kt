package com.hermes.agent.ui.dashboard

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.agent.data.homeassistant.HaAction
import com.hermes.agent.data.homeassistant.HaChartData
import com.hermes.agent.data.homeassistant.HaFence
import com.hermes.agent.data.homeassistant.HaFenceKind
import com.hermes.agent.data.homeassistant.HaGlyphs
import com.hermes.agent.data.homeassistant.HaGraphKind
import com.hermes.agent.data.homeassistant.HaGraphSpec
import com.hermes.agent.data.homeassistant.HaGraphs
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.data.homeassistant.HaNames
import com.hermes.agent.data.homeassistant.HaRange
import com.hermes.agent.ui.theme.alt.SquircleShapes
import com.hermes.agent.ui.theme.hermesSwitchColors
import com.jeeves.core.theme.GeistMono

/** What the screen hands a fence card: its state and every action, so the card itself holds none. */
internal class HaFenceHost(
    val look: HaLook,
    val reduceMotion: Boolean,
    val busy: Set<String>,
    val expanded: Set<String>,
    val settingsOpen: Set<String>,
    val unavailableOpen: Set<String>,
    val rangeOf: (String) -> HaRange,
    val graphs: Map<String, HaChartState>,
    val reloadKey: Int,
    val onToggleFence: (String) -> Unit,
    val onToggleSettings: (String) -> Unit,
    val onToggleUnavailable: (String) -> Unit,
    val onRange: (String, HaRange) -> Unit,
    val onVisible: (HaFence, HaRange, Boolean) -> Unit,
    val onTap: (HaItem) -> Unit,
    val onDetails: (HaItem) -> Unit,
    val onScrub: () -> Unit,
)

/** The title without its kind prefix, for stripping from row names ("Extension board — Main 1" gives "Main 1"). */
private fun baseTitle(fence: HaFence): String = fence.title.substringAfter(" — ")

private fun HaItem.inFence(fence: HaFence): HaItem = copy(name = HaNames.clean(name, baseTitle(fence)))

/** "2 of 4 on · 80.7 W": the state of the controls and the headline reading, whichever the fence has. */
private fun summary(fence: HaFence): String {
    val parts = ArrayList<String>()
    if (fence.controls.any { it.action == HaAction.TOGGLE }) {
        val t = fence.controls.filter { it.action == HaAction.TOGGLE }
        parts += "${t.count { it.on }} of ${t.size} on"
    }
    val head = fence.sensors.firstOrNull { it.deviceClass == "power" }
        ?: fence.sensors.firstOrNull { it.deviceClass == "signal_strength" }
        ?: fence.sensors.firstOrNull { it.valueText != "—" }
    head?.let { parts += it.valueWithUnit }
    if (fence.unavailable.isNotEmpty() && fence.total > fence.unavailable.size) parts += "${fence.unavailable.size} unavailable"
    return parts.joinToString(" · ")
}

/**
 * A fenced card: a bordered group with a header (icon, title, summary, sparkline), its controls as
 * compact toggles, its readings, and, when opened, graphs, a Settings row and the unavailable ones.
 * A fence whose members are all unavailable is one dim row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaFenceCard(fence: HaFence, host: HaFenceHost, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val open = fence.id in host.expanded
    val range = host.rangeOf(fence.id)
    val specs = remember(fence) { HaGraphs.specsFor(fence) }
    val primary = specs.firstOrNull { it.primary } ?: specs.firstOrNull()

    if (fence.allUnavailable) {
        val unOpen = fence.id in host.unavailableOpen
        Column(modifier.fillMaxWidth().alpha(0.55f)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(scheme.surfaceContainer)
                    .clickable(role = Role.Button) { host.onToggleUnavailable(fence.id) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(haFenceIcon(fence), contentDescription = null, modifier = Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                Text(fence.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Unavailable (${fence.unavailable.size})", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            if (unOpen) {
                Spacer(Modifier.height(6.dp))
                HaSensorGroup(fence.unavailable.map { it.inFence(fence) }, dimmed = true, onLongClick = host.onDetails)
            }
        }
        return
    }

    // Only what is on screen asks Home Assistant for anything: the header's graph while closed, all of them once open.
    LaunchedEffect(fence.id, range, open, specs.isNotEmpty(), host.reloadKey) {
        if (specs.isNotEmpty()) host.onVisible(fence, range, !open)
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surface)
            .border(1.dp, scheme.outline.copy(alpha = 0.25f), shape),
    ) {
        // header
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (open) "Collapse ${fence.title}" else "Expand ${fence.title}") { host.onToggleFence(fence.id) }
                .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(36.dp).clip(SquircleShapes.medium).background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(haFenceIcon(fence), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(fence.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = summary(fence)
                if (sub.isNotEmpty()) {
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (primary != null) {
                val chart = host.graphs[graphKey(fence.id, primary.id, range)]?.data
                val line = chart?.series?.firstOrNull()?.points
                if (!line.isNullOrEmpty()) HaSparkline(line, Modifier.width(64.dp).height(26.dp))
            }
            Icon(
                if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = scheme.outline,
                modifier = Modifier.size(20.dp),
            )
        }

        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (fence.controls.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fence.controls.forEachIndexed { index, item ->
                        HaPill(item.inFence(fence), host.look, index, item.entityId in host.busy, { host.onTap(item) }, { host.onDetails(item) })
                    }
                }
            }
            if (fence.sensors.isNotEmpty()) {
                if (open) {
                    HaSensorGroup(fence.sensors.map { it.inFence(fence) }, dimmed = false, onLongClick = host.onDetails)
                } else {
                    HaStatStrip(headlines(fence).map { it.inFence(fence) }, host.onDetails)
                }
            }
            if (open) {
                if (specs.isNotEmpty()) HaGraphPanel(fence, specs, range, host)
                if (fence.settings.isNotEmpty()) {
                    HaSettingsRow(fence, fence.id in host.settingsOpen, host)
                }
                if (fence.unavailable.isNotEmpty()) {
                    val unOpen = fence.id in host.unavailableOpen
                    TextButton(onClick = { host.onToggleUnavailable(fence.id) }) {
                        Text("Unavailable (${fence.unavailable.size})", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    }
                    if (unOpen) HaSensorGroup(fence.unavailable.map { it.inFence(fence) }, dimmed = true, onLongClick = host.onDetails)
                }
            }
        }
    }
}

/**
 * The readings a closed fence shows: for a router its uplink, signal, clients and load; for a server
 * its processor, memory and temperature; otherwise the first four. Whatever is missing is filled in
 * from the rest, so a strip never has holes.
 */
internal fun headlines(fence: HaFence): List<HaItem> {
    val wanted: List<Set<String>> = when (fence.kind) {
        HaFenceKind.ROUTER -> listOf(setOf("uplink"), setOf("signal"), setOf("clients"), setOf("load"))
        HaFenceKind.SERVER -> listOf(setOf("processor", "use"), setOf("memory", "usage"), setOf("temperature"), setOf("oracle"))
        else -> emptyList()
    }
    val picked = ArrayList<HaItem>()
    for (w in wanted) {
        fence.sensors.firstOrNull { it !in picked && HaGlyphs.words(it.state.friendlyName ?: it.name).containsAll(w) }?.let { picked += it }
    }
    for (s in fence.sensors) if (picked.size < 4 && s !in picked) picked += s
    return picked.take(4)
}

/** A compact toggle: icon and name, filled when on. Tap flips, long-press opens the sheet. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HaPill(
    item: HaItem,
    look: HaLook,
    accentIndex: Int,
    busy: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val on = item.on && item.available
    val (fill, ink) = haTileColors(on, look, accentIndex)
    val shape = SquircleShapes.medium
    Row(
        Modifier
            .height(44.dp)
            .clip(shape)
            .background(fill)
            .then(if (on) Modifier else Modifier.border(1.dp, scheme.outline.copy(alpha = 0.5f), shape))
            .combinedClickable(
                role = if (item.action == HaAction.TOGGLE) Role.Switch else Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "Details",
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(haIcon(item), contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        Column(Modifier.padding(vertical = 4.dp)) {
            Text(item.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.action != HaAction.TOGGLE) {
                Text(item.valueText, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = ink)
    }
}

/** The first few readings as a strip of small figures, for a closed fence. */
@Composable
private fun HaStatStrip(items: List<HaItem>, onDetails: (HaItem) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainer).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { item ->
            Column(Modifier.weight(1f).clickable { onDetails(item) }) {
                Text(item.valueWithUnit, style = MaterialTheme.typography.labelLarge, fontFamily = GeistMono, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.name, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A device's configuration (child lock, power-on behaviour, indicator) folded away. */
@Composable
private fun HaSettingsRow(fence: HaFence, open: Boolean, host: HaFenceHost) {
    val scheme = MaterialTheme.colorScheme
    Column {
        HorizontalDivider(color = scheme.outline.copy(alpha = 0.2f))
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { host.onToggleSettings(fence.id) }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Settings", style = MaterialTheme.typography.labelLarge, color = scheme.primary, modifier = Modifier.weight(1f))
            Text("${fence.settings.size}", style = MaterialTheme.typography.labelMedium, color = scheme.outline)
            Icon(
                if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (open) "Hide settings" else "Show settings",
                tint = scheme.outline,
                modifier = Modifier.size(20.dp),
            )
        }
        if (open) {
            fence.settings.forEach { item ->
                val shown = item.inFence(fence)
                Row(
                    Modifier.fillMaxWidth().combinedClickableDetails { host.onDetails(item) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(haIcon(item), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(20.dp))
                    Text(shown.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (item.action == HaAction.TOGGLE) {
                        Switch(checked = item.on, onCheckedChange = { host.onTap(item) }, colors = hermesSwitchColors())
                    } else {
                        Text(item.valueText, style = MaterialTheme.typography.bodyMedium, fontFamily = GeistMono, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableDetails(onDetails: () -> Unit): Modifier =
    this.combinedClickable(onClick = onDetails, onLongClick = onDetails)

/** The graphs of an open fence: a 6 h / 24 h / 7 d switch, then each chart with its summary. */
@Composable
private fun HaGraphPanel(fence: HaFence, specs: List<HaGraphSpec>, range: HaRange, host: HaFenceHost) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HaRange.entries.forEach { r ->
                FilterChip(
                    selected = r == range,
                    onClick = { host.onRange(fence.id, r) },
                    label = { Text(r.label, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
        val colors = haChartColors()
        specs.forEach { spec ->
            val state = host.graphs[graphKey(fence.id, spec.id, range)]
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(spec.title, style = MaterialTheme.typography.labelLarge, color = scheme.primary, modifier = Modifier.weight(1f))
                    state?.data?.let { d -> Text(graphSummary(d), style = MaterialTheme.typography.labelSmall, fontFamily = GeistMono, color = scheme.onSurfaceVariant) }
                }
                val data = state?.data
                when {
                    data != null && !data.isEmpty -> {
                        HaChart(data, colors, host.reduceMotion, onScrubStart = host.onScrub)
                        HaLegend(data.series, colors)
                    }
                    state?.loading == true -> Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    state?.error != null -> Text(state.error + " — pull down to retry.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    data != null -> Text("No data in this range.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** "min 55 · max 63 · now 60", or for energy "today 0.37 kWh". */
private fun graphSummary(d: HaChartData): String {
    if (d.kind == HaGraphKind.BARS) {
        return d.today?.let { "today ${chartNumber(it)} ${d.unit}" } ?: ""
    }
    val values = d.series.flatMap { it.points }.filter { !it.isGap }.map { it.v }
    if (values.isEmpty()) return ""
    val last = d.series.firstOrNull()?.points?.lastOrNull { !it.isGap }?.v
    return "min ${chartNumber(values.min())} · max ${chartNumber(values.max())}" + (last?.let { " · now ${chartNumber(it)}" } ?: "")
}
