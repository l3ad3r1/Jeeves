package com.hermes.agent.ui.dashboard

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hermes.agent.ui.settings.SettingsViewModel
import org.json.JSONObject

/**
 * Home Assistant's own web UI embedded in a WebView: the "Open full Home Assistant" fallback of the
 * native [HaDashboardScreen].
 *
 * The frontend keeps its auth in `localStorage.hassTokens`. We pre-seed that
 * with the long-lived access token from settings so the dashboard opens without
 * a login round-trip. If the token is missing or rejected, HA's own login page
 * shows in the WebView and the user can sign in there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HaWebDashboardScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val baseUrl = settings.homeAssistantUrl.trim().trimEnd('/')
    val token = settings.homeAssistantToken.trim()
    val dashboardPath = settings.homeAssistantDashboardPath.trim('/')

    // A plain-HTTP tailnet URL (http://host.tailnet.ts.net:8123) only resolves inside the
    // embedded node, so the WebView loads it through a loopback forward instead. [loadBase] is
    // the origin actually loaded: the forward's, or the saved URL for everything else.
    val forwardTarget = remember(baseUrl) { haForwardTarget(baseUrl) }
    var loadBase by remember(baseUrl) { mutableStateOf(if (forwardTarget == null) baseUrl else null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember(baseUrl) { mutableStateOf<String?>(null) }
    // Identity of this screen as a user of the shared forward: leaving the screen drops only this
    // claim, so the push socket (and the native dashboard) keep the forward open.
    val forwardOwner = remember { Any() }
    LaunchedEffect(forwardTarget) {
        if (forwardTarget == null) return@LaunchedEffect
        val addr = viewModel.forwardHomeAssistant(forwardTarget, forwardOwner)
        if (addr == null) {
            error = "Couldn't reach Home Assistant over the tailnet — the built-in tailnet node isn't " +
                "connected. Start it in Settings → Connections and sign in, then reopen this screen."
            loading = false
        } else {
            loadBase = "http://$addr"
        }
    }
    DisposableEffect(forwardTarget) {
        onDispose { if (forwardTarget != null) viewModel.releaseHomeAssistantForward(forwardTarget, forwardOwner) }
    }
    var webView: WebView? by remember { mutableStateOf(null) }
    DisposableEffect(Unit) {
        onDispose { webView?.destroy() }
    }

    BackHandler(enabled = webView?.canGoBack() == true) { webView?.goBack() }

    Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text("Home Assistant") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { webView?.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload")
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (baseUrl.isBlank()) {
                Text(
                    "Set the Home Assistant URL in Settings → Connections first.",
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
                return@Box
            }

            val base = loadBase
            if (base == null) {
                if (error == null) {
                    LinearProgressIndicator(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth())
                } else {
                    Text(
                        error.orEmpty(),
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                return@Box
            }
            val target = if (dashboardPath.isEmpty()) "$base/" else "$base/$dashboardPath"

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webView = this
                        with(this.settings) {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            mediaPlaybackRequiresUserGesture = false
                        }
                        webViewClient = object : WebViewClient() {
                            // Only Home Assistant's own pages stay in this WebView, which has
                            // JavaScript and storage on and holds the HA token. Any other link
                            // (docs, integrations' sites, a card's external URL) opens in the browser.
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                val url = request.url
                                if (isHaOrigin(base, url.toString())) return false
                                val scheme = url.scheme?.lowercase()
                                if (scheme == "http" || scheme == "https") {
                                    runCatching {
                                        view.context.startActivity(
                                            android.content.Intent(android.content.Intent.ACTION_VIEW, url)
                                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                                return true
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                loading = true
                                error = null
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                if (token.isNotBlank() && isHaOrigin(base, url)) {
                                    view.evaluateJavascript(seedTokenJs(base, token, target), null)
                                }
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                err: WebResourceError,
                            ) {
                                if (request.isForMainFrame) {
                                    error = if (forwardTarget != null) {
                                        "Couldn't reach Home Assistant at $baseUrl over the tailnet — check " +
                                            "that the server is up and the tailnet node is connected."
                                    } else {
                                        "Couldn't reach $baseUrl — check the URL and that the phone is on the same network."
                                    }
                                    loading = false
                                }
                            }
                        }
                        loadUrl(target)
                    }
                },
            )

            if (loading && error == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
                )
            }
            error?.let {
                Text(
                    it,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * Seeds `localStorage.hassTokens` with the long-lived token, then reloads once
 * (the equality guard stops it looping). Long-lived tokens last ~10 years, so
 * the expiry is set well into the future.
 */
private fun seedTokenJs(hassUrl: String, token: String, target: String): String {
    val tokens = JSONObject().apply {
        put("access_token", token)
        put("token_type", "Bearer")
        put("expires_in", 315_360_000)
        put("hassUrl", hassUrl)
        // The frontend discards saved tokens whose clientId is not "<origin>/" and shows its login page.
        put("clientId", "$hassUrl/")
        put("expires", System.currentTimeMillis() + 315_360_000_000L)
    }.toString()
    return """
        (function () {
          try {
            var want = $tokens;
            // Compare the token and URL only: `expires` is stamped fresh on every call, so
            // comparing the whole object never matched and reloaded the page forever.
            var have = null;
            try { have = JSON.parse(window.localStorage.getItem('hassTokens')); } catch (e) {}
            var stale = !have || have.access_token !== want.access_token ||
              have.hassUrl !== want.hassUrl || have.clientId !== want.clientId;
            // The frontend's own redirect to its login page can win the race against ours, and
            // it clears the saved tokens when the server rejects them. So also go back when we
            // are on the login page, but at most three times per WebView so a bad token ends on
            // the login page instead of looping.
            var onLogin = window.location.pathname.indexOf('/auth/') === 0;
            if (stale || onLogin) {
              var tries = parseInt(window.sessionStorage.getItem('jeevesSeedTries') || '0', 10);
              if (tries >= 3) return;
              window.sessionStorage.setItem('jeevesSeedTries', String(tries + 1));
              if (stale) window.localStorage.setItem('hassTokens', JSON.stringify(want));
              window.location.replace(${JSONObject.quote(target)});
            }
          } catch (e) {}
        })();
    """.trimIndent()
}
