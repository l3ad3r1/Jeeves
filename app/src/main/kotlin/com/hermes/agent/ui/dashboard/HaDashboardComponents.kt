package com.hermes.agent.ui.dashboard

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermes.agent.data.homeassistant.HaAction
import com.hermes.agent.data.homeassistant.HaHeader
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.ui.theme.alt.SquircleShapes
import com.hermes.agent.ui.theme.alt.ThemeStyle
import com.hermes.agent.ui.theme.alt.contrastInkOn
import com.hermes.agent.ui.theme.alt.tileAccent
import com.jeeves.core.theme.GeistMono

/** How the active theme paints things: the Home screen's tiles use the same rule. */
internal data class HaLook(val style: ThemeStyle, val accentSeed: Color?)

/** Fill and ink for a tile. Classic is monochrome, so "on" is the inverted tile, not a hue. */
@Composable
internal fun haTileColors(on: Boolean, look: HaLook, accentIndex: Int): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    if (!on) return scheme.surfaceContainer to scheme.onSurface
    if (look.style == ThemeStyle.CLASSIC) return scheme.onSurface to scheme.surface
    val fill = tileAccent(look.style, scheme, accentIndex, look.accentSeed)
    return fill to contrastInkOn(fill)
}

/**
 * A control tile: icon, name, state. Tap flips or runs it, long-press opens its details. "On" is
 * the filled tile and "off" the outlined one (so it reads without colour); an unavailable entity is
 * dimmed and ignores taps but can still be long-pressed to see why.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HaTile(
    item: HaItem,
    look: HaLook,
    accentIndex: Int,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val on = item.on && item.available
    val (fill, ink) = haTileColors(on, look, accentIndex)
    val shape = SquircleShapes.large
    Column(
        modifier = modifier
            .alpha(if (item.available) 1f else 0.5f)
            .clip(shape)
            .background(fill)
            .then(if (on) Modifier else Modifier.border(1.dp, scheme.outline.copy(alpha = 0.5f), shape))
            .combinedClickable(
                role = if (item.action == HaAction.TOGGLE) Role.Switch else Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "Details",
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(haIcon(item), contentDescription = null, tint = ink, modifier = Modifier.size(24.dp))
            Spacer(Modifier.weight(1f))
            if (busy) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = ink)
            } else if (item.pinned) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(ink.copy(alpha = 0.6f)))
            }
        }
        Column {
            Text(
                item.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.valueText,
                style = MaterialTheme.typography.bodySmall,
                color = ink.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Compact rows for read-only entities (sensors and the like), cut into slabs the way Settings
 * groups are: big outer corners, small seams.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HaSensorGroup(
    items: List<HaItem>,
    dimmed: Boolean,
    onLongClick: (HaItem) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        items.forEachIndexed { index, item ->
            val big = 24.dp
            val small = 6.dp
            Surface(
                shape = RoundedCornerShape(
                    topStart = if (index == 0) big else small,
                    topEnd = if (index == 0) big else small,
                    bottomStart = if (index == items.lastIndex) big else small,
                    bottomEnd = if (index == items.lastIndex) big else small,
                ),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (dimmed) 0.55f else 1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { onLongClick(item) }, onLongClick = { onLongClick(item) })
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        haIcon(item),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        item.valueWithUnit,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = GeistMono,
                        fontWeight = FontWeight.SemiBold,
                        color = if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The uppercase section label the Home screen uses, with a count and a chevron when it folds. */
@Composable
internal fun HaSectionHeader(
    title: String,
    count: String?,
    expanded: Boolean?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.combinedClickableNoRipple(onClick) else Modifier)
            .padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                count,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        Spacer(Modifier.weight(1f))
        if (expanded != null) {
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableNoRipple(onClick: () -> Unit): Modifier =
    this.combinedClickable(role = Role.Button, onClick = onClick)

/** Greeting, presence, weather and the health strip, in the surface card style of the Home lists. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaHeaderCard(header: HaHeader, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(scheme.surface)
            .border(1.dp, scheme.outline.copy(alpha = 0.25f), MaterialTheme.shapes.large)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    header.greeting + (header.personName?.let { ", $it" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    header.presence?.let { if (it == "Home" || it == "Away") "You're ${it.lowercase()}" else "At $it" }
                        ?: "Your home",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            header.weather?.let { w ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(haWeatherIcon(w.conditionKey), contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(26.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        w.temperature?.let {
                            Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontFamily = GeistMono)
                        }
                        Text(w.condition, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (header.health.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                header.health.forEach { chip ->
                    // `error` is spent only on a real fault, never as decoration.
                    val bg = if (chip.bad) scheme.errorContainer else scheme.surfaceContainerHigh
                    val fg = if (chip.bad) scheme.onErrorContainer else scheme.onSurfaceVariant
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (chip.bad) scheme.error else fg.copy(alpha = 0.5f)))
                        Spacer(Modifier.size(6.dp))
                        Text(
                            (if (chip.bad) "Problem: " else "") + chip.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Placeholder blocks while the first load runs; static under reduced motion. */
@Composable
internal fun HaSkeleton(reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val alpha = if (reduceMotion) {
        0.5f
    } else {
        val t = rememberInfiniteTransition(label = "ha-skeleton")
        val a by t.animateFloat(0.35f, 0.7f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
        a
    }
    val block = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(modifier.fillMaxWidth().alpha(alpha), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(96.dp).clip(MaterialTheme.shapes.large).background(block))
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(2) { Box(Modifier.weight(1f).height(104.dp).clip(SquircleShapes.large).background(block)) }
            }
        }
        repeat(3) { Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(block)) }
    }
}

/**
 * The automations as slab rows with a switch each: tap the row for its sheet (run now, last
 * triggered), flip the switch to enable or disable it. They live in their own section, not among the devices.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HaAutomationGroup(
    items: List<HaItem>,
    onToggle: (HaItem) -> Unit,
    onDetails: (HaItem) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        items.forEachIndexed { index, item ->
            val big = 24.dp
            val small = 6.dp
            Surface(
                shape = RoundedCornerShape(
                    topStart = if (index == 0) big else small,
                    topEnd = if (index == 0) big else small,
                    bottomStart = if (index == items.lastIndex) big else small,
                    bottomEnd = if (index == items.lastIndex) big else small,
                ),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().alpha(if (item.available) 1f else 0.55f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { onDetails(item) }, onLongClick = { onDetails(item) })
                        .padding(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(haIcon(item), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    androidx.compose.material3.Switch(
                        checked = item.on,
                        onCheckedChange = { onToggle(item) },
                        enabled = item.available,
                        colors = com.hermes.agent.ui.theme.hermesSwitchColors(),
                    )
                }
            }
        }
    }
}
