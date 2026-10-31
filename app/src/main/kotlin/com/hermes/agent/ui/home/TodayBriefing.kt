package com.hermes.agent.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.hermes.agent.data.today.Idea
import com.hermes.agent.data.today.WatchSummary
import com.hermes.agent.domain.model.CronPresets
import java.text.DateFormat
import java.util.Date

/**
 * The briefing at the top of Today: the day at a glance, what needs you, ideas from things you
 * said you would do, and your watches. Every line comes from real data; a source with nothing
 * to say is left out rather than padded.
 */
@Composable
fun TodayBriefing(
    onOpenActivity: () -> Unit,
    onOpenAlarms: (() -> Unit)?,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val day by viewModel.day.collectAsStateWithLifecycle()
    val work by viewModel.work.collectAsStateWithLifecycle()
    val ideas by viewModel.ideas.collectAsStateWithLifecycle()
    val watches by viewModel.watches.collectAsStateWithLifecycle()
    var showAddWatch by remember { mutableStateOf(false) }

    // Alarms, calendar and weather are read from the device, so re-read them each time Today shows.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refresh() }
    }

    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BriefingCard {
            day.nextAlarm?.let { alarm ->
                BriefingLine(
                    icon = Icons.Outlined.Alarm,
                    text = "Next alarm ${relativeDay(alarm.atMillis)} ${timeFormat.format(Date(alarm.atMillis))}" +
                        alarm.label.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                    onClick = onOpenAlarms,
                )
            } ?: BriefingLine(Icons.Outlined.Alarm, "No alarm set", onClick = onOpenAlarms)
            day.weather?.let { BriefingLine(Icons.Outlined.WbSunny, it) }
            when {
                !day.calendarAllowed -> Unit // Calendar access is offered in onboarding/Daybook, not nagged here.
                day.events.isEmpty() -> BriefingLine(Icons.Outlined.Event, "Nothing on your calendar today")
                else -> day.events.take(4).forEach { e ->
                    BriefingLine(
                        Icons.Outlined.Event,
                        if (e.allDay) "${e.title} · all day" else "${timeFormat.format(Date(e.startMillis))}  ${e.title}",
                    )
                }
            }
            val workLine = when {
                work.needsYou > 0 && work.running > 0 -> "${work.needsYou} waiting on you · ${work.running} running"
                work.needsYou > 0 -> "${work.needsYou} waiting on you"
                work.running > 0 -> "${work.running} running"
                else -> "Nothing waiting on you"
            }
            BriefingLine(Icons.Outlined.TaskAlt, workLine, onClick = onOpenActivity, emphasis = work.needsYou > 0)
        }

        if (ideas.isNotEmpty()) {
            SectionTitle("Ideas")
            ideas.forEach { idea ->
                IdeaCard(idea, onAccept = { viewModel.ideaToTask(idea) }, onDismiss = { viewModel.dismissIdea(idea) })
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Watches", Modifier.weight(1f))
            TextButton(onClick = { showAddWatch = true }) { Text("Watch something") }
        }
        if (watches.isEmpty()) {
            Text(
                "Ask Jeeves to keep an eye on a page or topic and tell you only when it changes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else {
            watches.forEach { w ->
                WatchCard(w, timeFormat, onToggle = { viewModel.toggleWatch(w.id) }, onDelete = { viewModel.deleteWatch(w.id) })
            }
        }
    }

    if (showAddWatch) {
        AddWatchDialog(
            onDismiss = { showAddWatch = false },
            onAdd = { what, condition, cron ->
                viewModel.addWatch(what, condition, cron)
                showAddWatch = false
            },
        )
    }
}

@Composable
private fun BriefingCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) { content() }
    }
}

@Composable
private fun BriefingLine(icon: ImageVector, text: String, onClick: (() -> Unit)? = null, emphasis: Boolean = false) {
    val row = @Composable {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (emphasis) FontWeight.Bold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (onClick != null) Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainer) { row() } else row()
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
private fun IdeaCard(idea: Idea, onAccept: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.Lightbulb, contentDescription = null, modifier = Modifier.size(20.dp).padding(top = 2.dp))
            Column(Modifier.weight(1f)) {
                Text(idea.evidence.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Something you said you would do · noted ${relativeDay(idea.notedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onAccept, modifier = Modifier.padding(top = 2.dp)) { Text("Add to tasks") }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = "Dismiss idea", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun WatchCard(w: WatchSummary, timeFormat: DateFormat, onToggle: () -> Unit, onDelete: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(w.what, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "Alert when ${w.condition}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    w.lastCheckedAt?.let { "Checked ${relativeDay(it)} ${timeFormat.format(Date(it))}: ${w.lastFinding.orEmpty()}" }
                        ?: "Not checked yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(checked = w.enabled, onCheckedChange = { onToggle() })
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Close, contentDescription = "Delete watch", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun AddWatchDialog(onDismiss: () -> Unit, onAdd: (what: String, condition: String, cron: String) -> Unit) {
    var what by remember { mutableStateOf("") }
    var condition by remember { mutableStateOf("") }
    var cron by remember { mutableStateOf(CronPresets.DAILY_MORNING) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Watch something") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(what, { what = it }, label = { Text("What to watch") }, placeholder = { Text("A web page or a topic") }, singleLine = true)
                OutlinedTextField(condition, { condition = it }, label = { Text("Tell me when") }, placeholder = { Text("the price drops below 50") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = cron == CronPresets.HOURLY, onClick = { cron = CronPresets.HOURLY }, label = { Text("Hourly") })
                    FilterChip(selected = cron == CronPresets.DAILY_MORNING, onClick = { cron = CronPresets.DAILY_MORNING }, label = { Text("Daily") })
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Each check is one agent run on your configured model.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(what, condition, cron) }, enabled = what.isNotBlank() && condition.isNotBlank()) { Text("Watch") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "today", "tomorrow", "yesterday", or a short date. */
private fun relativeDay(millis: Long): String {
    val cal = java.util.Calendar.getInstance()
    val todayStart = (cal.clone() as java.util.Calendar).apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val day = 24L * 60 * 60 * 1000
    return when {
        millis >= todayStart + 2 * day -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
        millis >= todayStart + day -> "tomorrow"
        millis >= todayStart -> "today"
        millis >= todayStart - day -> "yesterday"
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
    }
}
