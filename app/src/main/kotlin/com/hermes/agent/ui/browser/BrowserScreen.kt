package com.hermes.agent.ui.browser

import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hermes.agent.data.tools.browser.BrowserSessionMonitor
import com.hermes.agent.data.tools.browser.BrowserSessionState
import com.hermes.agent.ui.components.SlimTopBar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class BrowserViewModel @Inject constructor(
    private val monitor: BrowserSessionMonitor,
) : ViewModel() {
    val state: StateFlow<BrowserSessionState?> = monitor.state
    val view: StateFlow<Any?> = monitor.view

    fun takeControl() = monitor.takeControl()
    fun handBack() = monitor.handBack()
}

/**
 * The agent's own browser, live. While Jeeves drives, touches are blocked so the two of you do
 * not fight over the page; Take control gives it to you (sign in, pass a check, steer) and Jeeves
 * waits, without reading the page, until you hand it back. Leaving the screen hands it back.
 */
@Composable
fun BrowserScreen(
    onBack: () -> Unit,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val view by viewModel.view.collectAsStateWithLifecycle()
    val inControl = state?.userInControl == true

    // Leaving with the browser in hand would leave Jeeves waiting for a hand-back that never comes.
    DisposableEffect(Unit) { onDispose { viewModel.handBack() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        SlimTopBar(
            titleContent = {
                Column {
                    Text(
                        state?.title?.ifBlank { null } ?: "Browser",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state?.url?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Navigate back") }
            },
        )

        val webView = view as? WebView
        if (state == null || webView == null) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(40.dp))
                Text(
                    "Jeeves has no page open. Ask it to look something up and you can watch here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            return@Column
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx -> FrameLayout(ctx) },
                update = { container ->
                    if (container.getChildAt(0) !== webView) {
                        container.removeAllViews()
                        (webView.parent as? ViewGroup)?.removeView(webView)
                        container.addView(
                            webView,
                            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                    }
                },
                // Only detach: the engine owns the WebView and destroys it when the session closes.
                onRelease = { container -> container.removeAllViews() },
                modifier = Modifier.fillMaxSize(),
            )
            if (!inControl) {
                // Watching only: swallow touches so they cannot race the agent's clicks.
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        },
                )
            }
        }

        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (inControl) "You're in control. Jeeves is waiting and not reading the page."
                    else "Jeeves is browsing. Take control to sign in or steer.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                if (inControl) {
                    Button(onClick = viewModel::handBack) { Text("Hand back") }
                } else {
                    OutlinedButton(onClick = viewModel::takeControl) { Text("Take control") }
                }
            }
        }
    }
}

/** A one-line "Jeeves is browsing" strip for Talk and Activity; nothing when no session is open. */
@Composable
fun BrowserSessionChip(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val host = runCatching { android.net.Uri.parse(s.url).host }.getOrNull()?.removePrefix("www.").orEmpty()
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        color = if (s.userInControl) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (s.userInControl) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                when {
                    s.userInControl -> "You have the browser" + if (host.isNotEmpty()) " · $host" else ""
                    host.isNotEmpty() -> "Browsing $host"
                    else -> "Browser open"
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("Watch", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}
