package com.hermes.agent.data.library

import com.hermes.agent.data.repository.SessionRepository
import com.hermes.agent.domain.rag.RagPipeline
import com.hermes.agent.domain.repository.MemoryRepository
import com.l3ad3r1.octojotter.data.repository.NoteRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

enum class LibraryKind(val label: String) { NOTE("Notes"), CHAT("Chats"), DOCUMENT("Documents"), MEMORY("Memory") }

/** One search result. [id] is the source's own id (a note's is its Room int id as text). */
data class LibraryHit(val kind: LibraryKind, val id: String, val title: String, val snippet: String)

/**
 * One search over everything Jeeves keeps: notes, chats, documents and memories. Each source is
 * searched its own way and a failing source is left out rather than failing the whole search.
 *
 * Notes come from the prompt-safe query, so locked and encrypted notes never appear outside Notes.
 */
@Singleton
class LibrarySearch @Inject constructor(
    private val notes: NoteRepository,
    private val sessions: SessionRepository,
    private val rag: RagPipeline,
    private val memories: MemoryRepository,
) {
    suspend fun search(query: String, perKind: Int = 5): List<LibraryHit> {
        val q = query.trim()
        if (q.length < MIN_QUERY) return emptyList()
        return coroutineScope {
            val noteHits = async {
                safely("notes") {
                    notes.searchPromptSafeNotes(q).first().take(perKind).map {
                        LibraryHit(LibraryKind.NOTE, it.id.toString(), it.displayTitle.ifBlank { "Untitled note" }, LibraryText.snippet(it.content, q))
                    }
                }
            }
            val chatHits = async {
                safely("chats") {
                    val fts = LibraryText.ftsQuery(q) ?: return@safely emptyList()
                    sessions.searchByQuery(fts, limit = perKind).map {
                        LibraryHit(LibraryKind.CHAT, it.id, it.title.ifBlank { "Conversation" }, it.lastMessagePreview.orEmpty().take(140))
                    }
                }
            }
            val docHits = async {
                safely("documents") {
                    rag.observeDocuments().first()
                        .filter { LibraryText.matches(it.title, q) || LibraryText.matches(it.content, q) }
                        .take(perKind)
                        .map { LibraryHit(LibraryKind.DOCUMENT, it.id, it.title, LibraryText.snippet(it.content, q)) }
                }
            }
            val memoryHits = async {
                safely("memory") {
                    memories.observeMemories().first()
                        .filter { LibraryText.matches(it.content, q) }
                        .sortedByDescending { it.createdAt }
                        .take(perKind)
                        .map { LibraryHit(LibraryKind.MEMORY, it.id, LibraryText.snippet(it.content, q), "") }
                }
            }
            noteHits.await() + chatHits.await() + docHits.await() + memoryHits.await()
        }
    }

    private suspend fun safely(source: String, block: suspend () -> List<LibraryHit>): List<LibraryHit> =
        runCatching { block() }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Timber.tag("LibrarySearch").w(it, "%s search failed", source) }
            .getOrDefault(emptyList())

    companion object {
        const val MIN_QUERY = 2
    }
}

/** Pure text helpers for [LibrarySearch], kept apart so they can be tested without Android. */
object LibraryText {

    fun matches(text: String, query: String): Boolean = text.contains(query.trim(), ignoreCase = true)

    /**
     * About [width] characters of [text] around the first match of [query], on one line, with an
     * ellipsis where it was cut. Falls back to the start of the text when there is no match.
     */
    fun snippet(text: String, query: String, width: Int = 120): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        if (flat.length <= width) return flat
        val at = flat.indexOf(query.trim(), ignoreCase = true).takeIf { it >= 0 } ?: 0
        val start = (at - width / 3).coerceIn(0, flat.length - width)
        val end = start + width
        return buildString {
            if (start > 0) append("…")
            append(flat.substring(start, end).trim())
            if (end < flat.length) append("…")
        }
    }

    /**
     * A safe FTS4 query from free text: word characters only, each as a prefix term, so input
     * like `don't` or `"half` cannot make MATCH throw. Null when nothing searchable is left.
     */
    fun ftsQuery(text: String): String? =
        Regex("[\\p{L}\\p{N}]+").findAll(text).map { it.value.lowercase() }.filter { it.isNotEmpty() }
            .take(8).joinToString(" ") { "$it*" }.ifEmpty { null }
}
