package com.hermes.agent.ui.library

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stars
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.library.LibraryHit
import com.hermes.agent.data.library.LibraryKind
import com.hermes.agent.data.library.LibrarySearch
import com.hermes.agent.domain.agent.AgentFeature
import com.hermes.agent.ui.navigation.ShellHeader
import com.hermes.agent.ui.settings.NavItem
import com.hermes.agent.ui.settings.SettingsGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The feature-module route of Notes (Jotter), as registered by `JotterFeature`. */
private const val NOTES_ROUTE = "jotter_notes"

@HiltViewModel
class LibraryViewModel @Inject constructor(
    // No default value: with every parameter defaulted Kotlin also emits a no-arg constructor,
    // and Hilt rejects a view model with two.
    features: Set<@JvmSuppressWildcards AgentFeature>,
    private val librarySearch: LibrarySearch,
) : ViewModel() {
    /** The Notes activity, or null when the Notes module is not in this build. */
    val notesActivity: String? = features.flatMap { it.entries() }
        .firstOrNull { it.route == NOTES_ROUTE }
        ?.targetActivityClassName

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Null while there is no search; an empty list is a search that found nothing. */
    @OptIn(kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val results: StateFlow<List<LibraryHit>?> = _query
        .debounce(250)
        .mapLatest { q -> if (q.trim().length < LibrarySearch.MIN_QUERY) null else librarySearch.search(q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setQuery(q: String) {
        _query.value = q
    }
}

/**
 * Library tab: everything Jeeves keeps for you — notes, chats, documents, and what it has learned —
 * with one search across all of them.
 */
@Composable
fun LibraryScreen(
    onNavigate: (String) -> Unit,
    onOpenProfile: () -> Unit,
    onOpenChat: (conversationId: String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    fun nav(route: String): () -> Unit = { onNavigate(route) }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShellHeader(title = "Library", onOpenProfile = onOpenProfile)
        OutlinedTextField(
            value = query,
            onValueChange = viewModel::setQuery,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search notes, chats, documents, memory") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { viewModel.setQuery("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                    }
                }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
        )

        val hits = results
        if (hits != null) {
            SearchResults(
                hits = hits,
                onOpen = { hit ->
                    when (hit.kind) {
                        LibraryKind.NOTE -> viewModel.notesActivity?.let { className ->
                            launchFeatureActivity(context, className) {
                                putExtra(NOTES_OPEN_NOTE_EXTRA, hit.id.toIntOrNull() ?: -1)
                            }
                        }
                        LibraryKind.CHAT -> onOpenChat(hit.id)
                        LibraryKind.DOCUMENT -> onNavigate("documents")
                        LibraryKind.MEMORY -> onNavigate("memory")
                    }
                },
            )
        } else {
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
                    add(NavItem(Icons.Outlined.Folder, "Files", "The folder Jeeves reads and writes: open, share, add", nav("files")))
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
}

@Composable
private fun SearchResults(hits: List<LibraryHit>, onOpen: (LibraryHit) -> Unit) {
    if (hits.isEmpty()) {
        Text(
            "Nothing found. Locked and encrypted notes are only searched inside Notes.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        hits.groupBy { it.kind }.forEach { (kind, group) ->
            Text(
                kind.label.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            )
            group.forEach { hit ->
                Surface(
                    onClick = { onOpen(hit) },
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(hit.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (hit.snippet.isNotBlank()) {
                            Text(
                                hit.snippet,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Notes' "open this note" extra. */
private const val NOTES_OPEN_NOTE_EXTRA = com.l3ad3r1.octojotter.MainActivity.EXTRA_OPEN_NOTE_ID

/** Opens a bundled feature module's activity inside Jeeves, as the Today tiles do. */
internal fun launchFeatureActivity(context: Context, className: String, extras: Intent.() -> Unit = {}) {
    val intent = Intent().setClassName(context.packageName, className).apply {
        putExtra("EXTRA_EMBEDDED", true)
        addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        extras()
    }
    if (context.packageManager.resolveActivity(intent, 0) != null) {
        context.startActivity(intent)
    }
}
