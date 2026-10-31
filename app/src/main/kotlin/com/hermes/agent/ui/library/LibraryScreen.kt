package com.hermes.agent.ui.library

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Stars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.hermes.agent.domain.agent.AgentFeature
import com.hermes.agent.ui.navigation.ShellHeader
import com.hermes.agent.ui.settings.NavItem
import com.hermes.agent.ui.settings.SettingsGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** The feature-module route of Notes (Jotter), as registered by `JotterFeature`. */
private const val NOTES_ROUTE = "jotter_notes"

@HiltViewModel
class LibraryViewModel @Inject constructor(
    // No default value: with every parameter defaulted Kotlin also emits a no-arg constructor,
    // and Hilt rejects a view model with two.
    features: Set<@JvmSuppressWildcards AgentFeature>,
) : ViewModel() {
    /** The Notes activity, or null when the Notes module is not in this build. */
    val notesActivity: String? = features.flatMap { it.entries() }
        .firstOrNull { it.route == NOTES_ROUTE }
        ?.targetActivityClassName
}

/**
 * Library tab: everything Jeeves keeps for you — notes, chats, documents, and what it has learned.
 * Phase 1 of the rebuild gathers these in one place; one search across them comes later.
 */
@Composable
fun LibraryScreen(
    onNavigate: (String) -> Unit,
    onOpenProfile: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    fun nav(route: String): () -> Unit = { onNavigate(route) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShellHeader(title = "Library", onOpenProfile = onOpenProfile)
        SettingsGroup(
            "Yours",
            buildList {
                viewModel.notesActivity?.let { className ->
                    add(NavItem(Icons.Outlined.EditNote, "Notes", "Your notes, synced to GitHub Gist") {
                        launchFeatureActivity(context, className)
                    })
                }
                add(NavItem(Icons.Outlined.Chat, "Chats", "Every conversation, including side chats", nav("conversations")))
                add(NavItem(Icons.AutoMirrored.Outlined.LibraryBooks, "Documents", "Files and artifacts Jeeves can read and cite", nav("documents")))
            },
        )
        SettingsGroup(
            "What Jeeves knows",
            listOf(
                NavItem(Icons.Outlined.Psychology, "Memory", "Facts Jeeves remembers about you — view, edit, forget", nav("memory")),
                NavItem(Icons.Outlined.AutoAwesome, "Learning", "Your profile, learned habits, auto-created skills", nav("learning")),
                NavItem(Icons.Outlined.Stars, "Skills & tools", "What Jeeves can do, and how", nav("skills")),
            ),
        )
    }
}

/** Opens a bundled feature module's activity inside Jeeves, as the Today tiles do. */
internal fun launchFeatureActivity(context: Context, className: String) {
    val intent = Intent().setClassName(context.packageName, className).apply {
        putExtra("EXTRA_EMBEDDED", true)
        addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
    if (context.packageManager.resolveActivity(intent, 0) != null) {
        context.startActivity(intent)
    }
}
