package com.hermes.agent.ui.settings
import com.hermes.agent.domain.settings.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Markunread
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jeeves.core.settings.JeevesSettings
import com.hermes.agent.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigate: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun nav(route: String): () -> Unit = { onNavigate(route) }
    val labEnabled by JeevesSettings.labEnabledFlow(context)
        .collectAsStateWithLifecycle(initialValue = JeevesSettings.labEnabled(context))

    Scaffold(
        modifier = Modifier.imePadding(),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.statusBarsPadding().padding(top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            // Memory, learning, documents and skills moved to the Library tab; routines,
            // delegated work and the activity ledger moved to the Activity tab.
            SettingsGroup(
                "You & Jeeves",
                listOf(
                    NavItem(Icons.Outlined.AccountCircle, "Assistant", "Providers, local model, voice, standing instructions", nav("settings_assistant")),
                    NavItem(Icons.Outlined.Forum, "Chat", "Stick to bottom, thinking, tool details, haptics, motion", nav("settings_chat")),
                    NavItem(Icons.Outlined.ColorLens, "Appearance", "Theme, dark mode, and accent colour", nav("settings_appearance")),
                    NavItem(Icons.Outlined.Face, "Assistant face", "Body shape, colour, and resting expression", nav("settings_bot_face")),
                    NavItem(Icons.Outlined.Notifications, "Proactive", "Digest, nudges, quiet hours, ping budget", nav("settings_proactive")),
                    NavItem(Icons.Outlined.Alarm, "Daybook", "Wake-ups, weather & calendar", nav("settings_alarms")),
                ),
            )

            SettingsGroup(
                "Connections",
                listOf(
                    NavItem(Icons.Outlined.SettingsEthernet, "Connections", "Home Assistant, remote shell, MCP servers, API server", nav("settings_connections")),
                    NavItem(Icons.Outlined.Link, "Messaging", "Telegram, Discord, Signal, WhatsApp gateways", nav("connect")),
                    NavItem(Icons.Outlined.Computer, "PC bots", "Your desktop agents and their chats", nav("bots")),
                    NavItem(Icons.Outlined.Markunread, "Post Office", "Mail between Jeeves and your other agents", nav("post_office")),
                ),
            )

            SettingsGroup(
                "Device & security",
                listOf(
                    NavItem(Icons.Outlined.Accessibility, "App control", "Accessibility Service — lets the agent drive other apps") {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    NavItem(Icons.Outlined.Build, "Advanced", "Backup, updates, self-evolution, self-repair", nav("settings_advanced")),
                    NavItem(Icons.Outlined.Info, "About, permissions & security", "Version, app permissions, companion apps, security audit", nav("settings_about")),
                ),
            )

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    ToggleRow(
                        title = "Lab",
                        subtitle = "Show developer and experimental tools: feature evolution, refinement, " +
                            "modules, plugins, A/B experiments, usage and logs.",
                        checked = labEnabled,
                        onCheckedChange = { JeevesSettings.setLabEnabled(context, it) },
                    )
                }
            }
            if (labEnabled) {
                SettingsGroup(
                    "Lab",
                    listOf(
                        NavItem(Icons.Outlined.AutoAwesome, "Feature evolution", "Improvements proposed from usage, built and reviewed by your bots", nav("evolution")),
                        NavItem(Icons.Outlined.Science, "Refine skills", "Improve a skill from how it was actually used", nav("refine_skills")),
                        NavItem(Icons.Outlined.Description, "Agent operating notes", "Learned guidance layered on each agent's prompt", nav("refine_prompts")),
                        NavItem(Icons.Outlined.Extension, "Modules", "Download verified modules from the shared repository", nav("settings_modules")),
                        NavItem(Icons.Outlined.Widgets, "Plugins", "Manage installed script and community plugins", nav("plugins")),
                        NavItem(Icons.Outlined.Insights, "Usage & cost", "Tokens, estimated spend, tool-call counts", nav("usage_insights")),
                        NavItem(Icons.Outlined.Science, "A/B experiment", "Compare two models on the same prompt", nav("experiment")),
                        NavItem(Icons.Outlined.Article, "Logs", "View, copy, or share app logs for troubleshooting", nav("logs")),
                    ),
                )
            }
        }
    }
}
