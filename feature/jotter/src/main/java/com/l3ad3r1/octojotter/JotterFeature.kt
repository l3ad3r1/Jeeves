package com.l3ad3r1.octojotter

import android.app.Application
import android.content.Context
import com.hermes.agent.domain.agent.AgentFeature
import com.hermes.agent.domain.agent.BackupContribution
import com.hermes.agent.domain.agent.NavEntry
import com.hermes.agent.domain.agent.RagDocument
import com.hermes.agent.domain.tool.Tool
import com.l3ad3r1.octojotter.data.local.ThemePreferences
import com.l3ad3r1.octojotter.data.repository.NoteRepository
import com.l3ad3r1.octojotter.tools.CreateNoteTool
import com.l3ad3r1.octojotter.tools.SearchNotesTool
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JotterFeature @Inject constructor(
    private val createNoteTool: CreateNoteTool,
    private val searchNotesTool: SearchNotesTool,
    private val noteRepository: NoteRepository,
) : AgentFeature {
    override val id: String = "jotter"
    override val name: String = "Octo Jotter"

    override fun tools(): List<Tool> = listOf(createNoteTool, searchNotesTool)

    override fun promptFragment(): String =
        "You can manage notes using create_note and search_notes."

    override fun backupContributions(): List<BackupContribution> = listOf(
        BackupContribution("jotter_notes", "Notes and notebook entries")
    )

    override fun entries(): List<NavEntry> = listOf(
        NavEntry(
            route = "jotter_notes",
            label = "AI Notes",
            subtitle = "Capture & summarize",
            targetActivityClassName = "com.l3ad3r1.octojotter.MainActivity",
            intentAction = "com.hermes.agent.action.NEW_NOTE",
        )
    )

    override suspend fun habitInsight(context: Context): String? {
        return try {
            val since = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
            val recentNotes = withContext(Dispatchers.IO) {
                noteRepository.getPromptSafeRecentNotes(since)
            }
            if (recentNotes.isEmpty()) return null

            val tagCounts = recentNotes.flatMap { it.tags }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(3)

            if (tagCounts.isEmpty()) return null
            val formattedTags = tagCounts.joinToString(", ") { "${it.key} (${it.value} notes)" }
            "Over the past week, the user has been writing notes about $formattedTags."
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override fun observeRagDocuments(): Flow<List<RagDocument>> =
        noteRepository.allNotes.map { notes ->
            notes.filter { !it.locked && !it.encrypted }.map { note ->
                RagDocument(
                    id = "note_${note.id}",
                    title = note.title,
                    sourceUri = "note://${note.id}",
                    mimeType = "text/markdown",
                    content = note.content,
                    createdAt = note.lastModifiedLocally,
                )
            }
        }

    override fun onAppCreate(app: Application, scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            runCatching { ThemePreferences(app).migrateLegacyTheme() }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class JotterFeatureModule {
    @Binds
    @IntoSet
    abstract fun bindJotterFeature(feature: JotterFeature): AgentFeature
}
