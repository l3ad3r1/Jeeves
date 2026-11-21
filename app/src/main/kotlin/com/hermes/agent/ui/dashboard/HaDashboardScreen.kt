package com.hermes.agent.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hermes.agent.data.homeassistant.HaAction
import com.hermes.agent.data.homeassistant.HaDashboardModel
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.ui.chat.ChatDisplay
import com.hermes.agent.ui.components.DestructiveActionDialog
import com.jeeves.core.settings.JeevesSettings
import com.hermes.agent.ui.theme.alt.ThemeStyle
import androidx.compose.ui.graphics.Color

/**
 * The home, natively: Jeeves-styled tiles and rows over Home Assistant's own WebSocket instead of
 * its web page. The web UI stays one tap away ([onOpenWeb]). The socket is open only while this
 * screen is visible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HaDashboardScreen(
    onBack: () -> Unit,
    onOpenWeb: () -> Unit,
    viewModel: HaDashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val showAll by viewModel.showAllEntities.collectAsStateWithLifecycle()
    val collapsed by viewModel.collapsedSections.collectAsStateWithLifecycle()
    val unavailableOpen by viewModel.openUnavailable.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val confirm by viewModel.confirm.collectAsStateWithLifecycle()
    val detailId by viewModel.detailId.collectAsStateWithLifecycle()
    val askOff by viewModel.askBeforeOff.collectAsStateWithLifecycle()
    val expanded by viewModel.expandedFences.collectAsStateWithLifecycle()
    val settingsOpen by viewModel.settingsOpen.collectAsStateWithLifecycle()
    val automationsOpen by viewModel.automationsOpen.collectAsStateWithLifecycle()
    val selectedPlace by viewModel.selectedPlace.collectAsStateWithLifecycle()
    val graphs by viewModel.graphs.collectAsStateWithLifecycle()
    val ranges by viewModel.ranges.collectAsStateWithLifecycle()
    val epoch by viewModel.graphEpoch.collectAsStateWithLifecycle()
    val hapticsOn = ChatDisplay.state(ChatDisplay.Pref.HAPTICS)
    val reduceMotion = ChatDisplay.state(ChatDisplay.Pref.REDUCE_MOTION)
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val styleKey by JeevesSettings.themeStyleFlow(context)
        .collectAsStateWithLifecycle(initialValue = JeevesSettings.THEME_STYLE_CLASSIC)
    val accentArgb by JeevesSettings.themeAccentColorFlow(context)
        .collectAsStateWithLifecycle(initialValue = JeevesSettings.themeAccentColor(context))
    val look = HaLook(ThemeStyle.fromStorageKey(styleKey), accentArgb?.let { Color(it) })

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    fun buzz(type: HapticFeedbackType) {
        if (hapticsOn) haptic.performHapticFeedback(type)
    }

    val content = state as? com.hermes.agent.ui.dashboard.HaScreenState.Content
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HaTopBar(
                subtitle = when (val s = state) {
                    is HaScreenState.Content -> when {
                        !s.connected -> "Reconnecting…"
                        else -> "Connected"
                    }
                    is HaScreenState.Loading -> s.text
                    is HaScreenState.Failed -> "Not connected"
                },
                showAll = showAll,
                onBack = onBack,
                onRefresh = viewModel::refresh,
                onToggleShowAll = { viewModel.setShowAll(!showAll) },
                onOpenWeb = onOpenWeb,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                is HaScreenState.Loading -> Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                    HaSkeleton(reduceMotion)
                    Spacer(Modifier.size(16.dp))
                    Text(s.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is HaScreenState.Failed -> HaFailure(s.message, s.canRetry, viewModel::refresh, onOpenWeb)
                is HaScreenState.Content -> PullToRefreshBox(
                    isRefreshing = s.refreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    HaContent(
                        model = s.model,
                        look = look,
                        reduceMotion = reduceMotion,
                        showAll = showAll,
                        collapsed = collapsed,
                        unavailableOpen = unavailableOpen,
                        busy = busy,
                        expanded = expanded,
                        settingsOpen = settingsOpen,
                        automationsOpen = automationsOpen,
                        selectedPlace = selectedPlace,
                        onSelectPlace = viewModel::selectPlace,
                        graphs = graphs,
                        rangeOf = { ranges[it] ?: com.hermes.agent.data.homeassistant.HaRange.H24 },
                        reloadKey = epoch * 2 + (if (s.connected) 1 else 0),
                        connected = s.connected,
                        onToggleFence = viewModel::toggleFence,
                        onToggleSettings = viewModel::toggleSettings,
                        onToggleAutomations = viewModel::toggleAutomations,
                        onRange = viewModel::setRange,
                        onLoadGraphs = viewModel::loadGraphs,
                        onScrub = { buzz(HapticFeedbackType.TextHandleMove) },
                        onTap = { item ->
                            buzz(HapticFeedbackType.TextHandleMove)
                            viewModel.onTap(item)
                        },
                        onDetails = { item ->
                            buzz(HapticFeedbackType.LongPress)
                            viewModel.openDetail(item.entityId)
                        },
                        onToggleSection = viewModel::toggleSection,
                        onToggleUnavailable = viewModel::toggleUnavailable,
                        onShowAll = { viewModel.setShowAll(!showAll) },
                        onOpenWeb = onOpenWeb,
                    )
                }
            }
        }
    }

    // The sheet reads the live item, so a switch flipped from it updates in place.
    val detail = detailId?.let { id -> content?.model?.let { findItem(it, id) } }
    // The entity vanished (removed in HA) while its sheet was open.
    val orphan = detailId != null && content != null && detail == null
    LaunchedEffect(orphan) { if (orphan) viewModel.closeDetail() }
    if (detail != null) {
        HaDetailSheet(
            item = detail,
            askBeforeOff = detail.entityId in askOff,
            onDismiss = viewModel::closeDetail,
            onSetOn = { on ->
                buzz(HapticFeedbackType.TextHandleMove)
                viewModel.setOn(detail.entityId, detail.name, on)
            },
            onRun = { viewModel.onTap(detail) },
            onBrightness = { viewModel.setBrightness(detail.entityId, detail.name, it) },
            onPinned = { viewModel.setPinned(detail.entityId, it) },
            onAskBeforeOff = { viewModel.setAskBeforeOff(detail.entityId, it) },
            onCommand = { cmd ->
                buzz(HapticFeedbackType.TextHandleMove)
                viewModel.command(cmd, detail.name)
            },
            loadTodo = viewModel::todoItems,
            loadSnapshot = viewModel::cameraSnapshot,
        )
    }

    confirm?.let { c ->
        DestructiveActionDialog(
            title = c.title ?: "Switch off ${c.name}?",
            message = c.message
                ?: "This may cut power to something the house or this dashboard depends on, such as Home Assistant itself or the network. Switch it off anyway?",
            confirmLabel = c.confirmLabel ?: "Switch off",
            onConfirm = viewModel::confirmOff,
            onDismiss = viewModel::cancelConfirm,
        )
    }
}

private fun findItem(model: HaDashboardModel, entityId: String): HaItem? =
    model.favourites.firstOrNull { it.entityId == entityId }
        ?: model.automations.firstOrNull { it.entityId == entityId }
        ?: model.sections.firstNotNullOfOrNull { sec ->
            (sec.controls + sec.sensors + sec.unavailable).firstOrNull { it.entityId == entityId }
        }

/** Tile columns for the available width, as on Home. */
private fun columnsFor(width: Dp): Int = when {
    width < 500.dp -> 2
    width < 840.dp -> 3
    else -> 4
}

@Composable
private fun HaContent(
    model: HaDashboardModel,
    look: HaLook,
    reduceMotion: Boolean,
    showAll: Boolean,
    collapsed: Set<String>,
    unavailableOpen: Set<String>,
    busy: Set<String>,
    expanded: Set<String>,
    settingsOpen: Set<String>,
    automationsOpen: Boolean,
    selectedPlace: String?,
    onSelectPlace: (String, Boolean) -> Unit,
    graphs: Map<String, HaChartState>,
    rangeOf: (String) -> com.hermes.agent.data.homeassistant.HaRange,
    reloadKey: Int,
    connected: Boolean,
    onToggleFence: (String) -> Unit,
    onToggleSettings: (String) -> Unit,
    onToggleAutomations: () -> Unit,
    onRange: (String, com.hermes.agent.data.homeassistant.HaRange) -> Unit,
    onLoadGraphs: (com.hermes.agent.data.homeassistant.HaFence, com.hermes.agent.data.homeassistant.HaRange, Boolean) -> Unit,
    onScrub: () -> Unit,
    onTap: (HaItem) -> Unit,
    onDetails: (HaItem) -> Unit,
    onToggleSection: (String) -> Unit,
    onToggleUnavailable: (String) -> Unit,
    onShowAll: () -> Unit,
    onOpenWeb: () -> Unit,
) {
    val host = HaFenceHost(
        look = look,
        reduceMotion = reduceMotion,
        busy = busy,
        expanded = expanded,
        settingsOpen = settingsOpen,
        unavailableOpen = unavailableOpen,
        rangeOf = rangeOf,
        graphs = graphs,
        reloadKey = reloadKey,
        onToggleFence = onToggleFence,
        onToggleSettings = onToggleSettings,
        onToggleUnavailable = onToggleUnavailable,
        onRange = onRange,
        // A graph is only asked for while connected; reconnecting changes reloadKey and asks again.
        onVisible = { fence, range, primaryOnly -> if (connected) onLoadGraphs(fence, range, primaryOnly) },
        onTap = onTap,
        onDetails = onDetails,
        onScrub = onScrub,
    )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = columnsFor(maxWidth - 36.dp)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { HaHeaderCard(model.header, motion(reduceMotion)) }

            // One place at a time: where the person is, unless they picked another.
            val place = model.places.firstOrNull { it.id == selectedPlace }
                ?: model.places.firstOrNull { it.here }
                ?: model.places.firstOrNull()
            if (model.places.size > 1 && place != null) {
                item(key = "places") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().then(motion(reduceMotion)),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(model.places, key = { it.id }) { p ->
                            FilterChip(
                                selected = p.id == place.id,
                                onClick = { onSelectPlace(p.id, p.here) },
                                label = { Text(if (p.here) "${p.name} · here" else p.name) },
                            )
                        }
                    }
                }
            }
            val favourites = if (model.favouritesPinned || place == null) model.favourites else place.favourites
            val shown = place?.sectionIds?.toSet()

            if (favourites.isNotEmpty()) {
                item(key = "fav-h") {
                    HaSectionHeader(if (model.favouritesPinned) "Favourites" else "Quick controls", null, null)
                }
                tileRows("fav", favourites, columns, look, busy, reduceMotion, onTap, onDetails)
            }

            model.sections.filter { shown == null || it.id in shown }.forEach { sec ->
                val open = sec.id !in collapsed
                item(key = "h-${sec.id}") {
                    HaSectionHeader(
                        title = sec.title,
                        count = if (sec.controls.isNotEmpty()) "${sec.onCount}/${sec.controls.size} on" else null,
                        expanded = open,
                        modifier = motion(reduceMotion),
                        onClick = { onToggleSection(sec.id) },
                    )
                }
                if (open) {
                    sec.fences.forEach { fence ->
                        item(key = "f-${fence.id}") { HaFenceCard(fence, host, motion(reduceMotion)) }
                    }
                }
            }

            if (model.automations.isNotEmpty()) {
                item(key = "h-automations") {
                    HaSectionHeader(
                        title = "Automations",
                        count = "${model.automations.count { it.on }}/${model.automations.size} on",
                        expanded = automationsOpen,
                        modifier = motion(reduceMotion),
                        onClick = onToggleAutomations,
                    )
                }
                if (automationsOpen) {
                    item(key = "automations") {
                        HaAutomationGroup(model.automations, onToggle = onTap, onDetails = onDetails)
                    }
                }
            }

            item(key = "footer") {
                Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.hiddenCount > 0 || showAll) {
                        OutlinedButton(onClick = onShowAll, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showAll) "Hide diagnostic and hidden entities" else "Show all (${model.hiddenCount} hidden)")
                        }
                    }
                    OutlinedButton(onClick = onOpenWeb, modifier = Modifier.fillMaxWidth()) {
                        Text("Open full Home Assistant")
                    }
                }
            }
        }
    }
}

/** Items glide into place when the list changes, unless the user asked for reduced motion. */
private fun LazyItemScope.motion(reduceMotion: Boolean): Modifier =
    if (reduceMotion) Modifier else Modifier.animateItem()

private fun LazyListScope.tileRows(
    keyPrefix: String,
    items: List<HaItem>,
    columns: Int,
    look: HaLook,
    busy: Set<String>,
    reduceMotion: Boolean,
    onTap: (HaItem) -> Unit,
    onDetails: (HaItem) -> Unit,
) {
    items.chunked(columns).forEachIndexed { rowIndex, row ->
        item(key = "$keyPrefix-r${row.first().entityId}") {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).then(motion(reduceMotion)),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEachIndexed { col, item ->
                    HaTile(
                        item = item,
                        look = look,
                        accentIndex = rowIndex * columns + col,
                        busy = item.entityId in busy,
                        modifier = Modifier.weight(1f).fillMaxHeight().defaultMinSize(minHeight = 104.dp),
                        onClick = { onTap(item) },
                        onLongClick = { onDetails(item) },
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun HaFailure(message: String, canRetry: Boolean, onRetry: () -> Unit, onOpenWeb: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Can't reach Home Assistant",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(20.dp))
        if (canRetry) Button(onClick = onRetry) { Text("Retry") }
        OutlinedButton(onClick = onOpenWeb) { Text("Open full Home Assistant") }
    }
}

/** The two floating pills of the chat top bar: where you are on the left, actions on the right. */
@Composable
private fun HaTopBar(
    subtitle: String,
    showAll: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleShowAll: () -> Unit,
    onOpenWeb: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(36.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.size(4.dp))
                Column {
                    Text("Home", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.size(10.dp))
        Surface(shape = RoundedCornerShape(36.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRefresh, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (showAll) "Hide diagnostic and hidden" else "Show all entities") },
                            onClick = { menu = false; onToggleShowAll() },
                        )
                        DropdownMenuItem(
                            text = { Text("Open full Home Assistant") },
                            onClick = { menu = false; onOpenWeb() },
                        )
                    }
                }
            }
        }
    }
}
