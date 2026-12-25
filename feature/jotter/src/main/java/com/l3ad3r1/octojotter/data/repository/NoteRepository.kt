package com.l3ad3r1.octojotter.data.repository

import com.l3ad3r1.octojotter.data.local.NoteDao
import com.l3ad3r1.octojotter.data.local.NoteEntity
import com.l3ad3r1.octojotter.data.local.DraftEntity
import com.l3ad3r1.octojotter.data.local.TagEntity
import com.l3ad3r1.octojotter.data.local.NoteTagCrossRef
import com.l3ad3r1.octojotter.data.local.NoteWithTags
import com.l3ad3r1.octojotter.data.remote.GithubApiService
import com.l3ad3r1.octojotter.data.remote.GistFileRequest
import com.l3ad3r1.octojotter.data.remote.GistRequest
import com.l3ad3r1.octojotter.data.remote.PutContentRequest
import com.l3ad3r1.octojotter.data.remote.DeleteContentRequest
import com.l3ad3r1.octojotter.data.remote.TokenManager
import android.util.Base64
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest

private const val MAX_REPO_PAGES = 20
private const val CONFLICT_STATE = "CONFLICT"

data class NoteRevision(
    val id: String,
    val label: String,
    val committedAt: String?,
    val summary: String?
)

class NoteRepository(
    private val noteDao: NoteDao,
    private val githubApiService: GithubApiService,
    private val tokenManager: TokenManager
) {
    val allNotes: Flow<List<NoteEntity>> = noteDao.getAllNotesFlow()
    val trashNotes: Flow<List<NoteEntity>> = noteDao.getTrashNotesFlow()
    val allTagsFlow: Flow<List<TagEntity>> = noteDao.getAllTagsFlow()
    val trashCount: Flow<Int> = noteDao.getTrashCountFlow()
    val pendingSyncCount: Flow<Int> = noteDao.getPendingSyncCountFlow()
    val conflictCount: Flow<Int> = noteDao.getConflictCountFlow()
    val conflictedNotes: Flow<List<NoteEntity>> = noteDao.getConflictedNotesFlow()

    fun searchNotes(query: String): Flow<List<NoteEntity>> {
        return noteDao.searchNotesFlow("%$query%")
    }

    /**
     * Search notes that may safely leave the local Notes UI and enter an
     * agent prompt, ambient surface, or network-backed tool result.
     */
    fun searchPromptSafeNotes(query: String): Flow<List<NoteEntity>> {
        return noteDao.searchPromptSafeNotesFlow("%$query%")
    }

    fun getNotesFilteredAndSorted(query: String, sortBy: String): Flow<List<NoteEntity>> {
        val searchPattern = "%$query%"
        return noteDao.getNotesFilteredAndSorted(searchPattern, sortBy)
    }

    fun getNoteByIdFlow(id: Int): Flow<NoteEntity?> {
        return noteDao.getNoteByIdFlow(id)
    }

    suspend fun getNoteById(id: Int): NoteEntity? {
        return noteDao.getNoteById(id)
    }

    suspend fun getRecentNotes(sinceMillis: Long): List<NoteEntity> {
        return noteDao.getRecentNotes(sinceMillis)
    }

    /** Recent notes safe for prompts, speech, notifications, and network flows. */
    suspend fun getPromptSafeRecentNotes(sinceMillis: Long): List<NoteEntity> {
        return noteDao.getPromptSafeRecentNotes(sinceMillis)
    }

    suspend fun insertNote(note: NoteEntity): Long {
        val id = noteDao.insert(note)
        scanAndExtractTags(id.toInt(), note.content)
        return id
    }

    suspend fun updateNote(note: NoteEntity) {
        noteDao.update(note)
        scanAndExtractTags(note.id, note.content)
    }

    fun getNotesByTag(tagName: String): Flow<List<NoteEntity>> {
        return noteDao.getNotesByTag(tagName)
    }

    fun getBacklinks(targetTitle: String, currentNoteId: Int): Flow<List<NoteEntity>> {
        return noteDao.getBacklinks(targetTitle, currentNoteId)
    }

    suspend fun getNoteByTitle(title: String): NoteEntity? {
        return noteDao.getNoteByTitle(title)
    }

    private suspend fun scanAndExtractTags(noteId: Int, content: String) {
        val regex = Regex("(?<=\\s|^)#([a-zA-Z0-9_-]+)")
        val tags = regex.findAll(content).map { it.groupValues[1] }.toList()
        noteDao.updateTagsForNote(noteId, tags)
    }

    suspend fun deleteNote(note: NoteEntity) {
        noteDao.delete(note)
    }

    suspend fun moveNoteToTrash(note: NoteEntity) {
        noteDao.moveToTrash(id = note.id, deletedAt = System.currentTimeMillis())
    }

    suspend fun restoreNoteFromTrash(note: NoteEntity) {
        noteDao.restoreFromTrash(note.id)
    }

    suspend fun emptyTrash() {
        noteDao.emptyTrash()
    }

    /**
     * Deletes remote copies for notes that have already been emptied from the
     * local trash.  The rows remain as tombstones until this succeeds so a
     * pull cannot resurrect a note whose remote deletion was delayed.
     */
    suspend fun syncPendingRemoteDeletes(): Result<Unit> {
        val tombstones = noteDao.getPendingRemoteDeletes()
        // One tombstone that keeps failing must not hold back the others.
        var failure: Result<Unit>? = null
        for (note in tombstones) {
            val deletion = deleteRemoteNote(note)
            if (deletion.isFailure) {
                if (failure == null) failure = deletion
                continue
            }
            noteDao.delete(note)
        }
        return failure ?: Result.success(Unit)
    }

    suspend fun setNoteLocked(note: NoteEntity, locked: Boolean) {
        noteDao.setLocked(note.id, locked)
    }

    suspend fun resolveConflictKeepLocal(note: NoteEntity) {
        val remote = note.conflictedRemoteContent ?: return
        noteDao.update(
            note.copy(
                needsSync = true,
                conflictState = null,
                conflictedRemoteContent = null,
                conflictedRemoteModifiedAt = null,
                // The remote revision becomes the base for the pending local
                // upload. A following pull can then recognise this as a
                // local-only change instead of recreating the same conflict.
                lastSyncedContentHash = hashContent(remote),
                lastModifiedLocally = System.currentTimeMillis()
            )
        )
    }

    suspend fun resolveConflictUseRemote(note: NoteEntity) {
        val remote = note.conflictedRemoteContent ?: return
        noteDao.update(
            note.copy(
                content = remote,
                needsSync = false,
                conflictState = null,
                conflictedRemoteContent = null,
                conflictedRemoteModifiedAt = null,
                lastSyncedContentHash = hashContent(remote),
                lastModifiedLocally = System.currentTimeMillis()
            )
        )
        scanAndExtractTags(note.id, remote)
    }

    suspend fun resolveConflictSaveBoth(note: NoteEntity): Long {
        val remote = note.conflictedRemoteContent ?: ""
        val copyId = noteDao.insert(
            note.copy(
                id = 0,
                gistId = null,
                repository = null,
                path = null,
                sha = null,
                title = "${note.title.ifBlank { "Untitled" }} (remote copy)",
                content = remote,
                needsSync = true,
                conflictState = null,
                conflictedRemoteContent = null,
                conflictedRemoteModifiedAt = null,
                lastModifiedLocally = System.currentTimeMillis()
            )
        )
        resolveConflictKeepLocal(note)
        scanAndExtractTags(copyId.toInt(), remote)
        return copyId
    }

    suspend fun getDraftByNoteId(noteId: Int): DraftEntity? {
        return noteDao.getDraftByNoteId(noteId)
    }

    suspend fun insertDraft(draft: DraftEntity) {
        noteDao.insertDraft(draft)
    }

    suspend fun deleteDraftByNoteId(noteId: Int) {
        noteDao.deleteDraftByNoteId(noteId)
    }

    suspend fun getAllNotes(): List<NoteEntity> {
        return noteDao.getAllNotes()
    }

    suspend fun getAllDrafts(): List<DraftEntity> {
        return noteDao.getAllDrafts()
    }

    suspend fun deleteNoteAndGist(note: NoteEntity): Result<Unit> {
        val deletion = deleteRemoteNote(note)
        if (deletion.isSuccess) noteDao.delete(note)
        return deletion
    }

    suspend fun deleteNoteById(id: Int) {
        noteDao.deleteById(id)
    }

    suspend fun getNoteHistory(note: NoteEntity): Result<List<NoteRevision>> {
        val token = tokenManager.getToken()
            ?: return Result.failure(Exception("No GitHub token saved. Please add one in Settings."))
        val formattedToken = "Bearer $token"
        return try {
            if (!note.repository.isNullOrBlank() && !note.path.isNullOrBlank()) {
                val (owner, repo) = parseRepoPath(note.repository).getOrElse { return Result.failure(it) }
                val response = githubApiService.getRepoCommitsForPath(
                    formattedToken,
                    owner,
                    repo,
                    note.path
                )
                if (!response.isSuccessful) {
                    return Result.failure(IOException("Failed to load history (${response.code()})"))
                }
                Result.success(
                    response.body().orEmpty().map { commit ->
                        NoteRevision(
                            id = commit.sha,
                            label = commit.sha.take(7),
                            committedAt = commit.commit?.author?.date,
                            summary = commit.commit?.message
                        )
                    }
                )
            } else {
                val gistId = note.gistId
                    ?: return Result.failure(Exception("This note has not been synced yet."))
                val response = githubApiService.getGist(formattedToken, gistId)
                if (!response.isSuccessful) {
                    return Result.failure(IOException("Failed to load history (${response.code()})"))
                }
                Result.success(
                    response.body()?.history.orEmpty().mapNotNull { entry ->
                        val version = entry.version ?: return@mapNotNull null
                        NoteRevision(
                            id = version,
                            label = version.take(7),
                            committedAt = entry.committedAt,
                            summary = entry.changeStatus?.let {
                                "+${it.additions ?: 0} -${it.deletions ?: 0}"
                            }
                        )
                    }
                )
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getRevisionContent(note: NoteEntity, revisionId: String): Result<String> {
        val token = tokenManager.getToken()
            ?: return Result.failure(Exception("No GitHub token saved. Please add one in Settings."))
        val formattedToken = "Bearer $token"
        return try {
            if (!note.repository.isNullOrBlank() && !note.path.isNullOrBlank()) {
                val (owner, repo) = parseRepoPath(note.repository).getOrElse { return Result.failure(it) }
                val response = githubApiService.getRepoFileContent(
                    formattedToken,
                    owner,
                    repo,
                    encodeRepoPath(note.path),
                    revisionId
                )
                if (!response.isSuccessful) {
                    return Result.failure(IOException("Failed to load revision (${response.code()})"))
                }
                val encoded = response.body()?.content
                    ?: return Result.failure(IOException("Revision has no content."))
                Result.success(decodeBase64Text(encoded))
            } else {
                val gistId = note.gistId
                    ?: return Result.failure(Exception("This note has not been synced yet."))
                val response = githubApiService.getGistRevision(formattedToken, gistId, revisionId)
                if (!response.isSuccessful) {
                    return Result.failure(IOException("Failed to load revision (${response.code()})"))
                }
                val file = response.body()?.files?.values?.firstOrNull {
                    it.filename?.endsWith(".md", ignoreCase = true) == true
                }
                Result.success(file?.content.orEmpty())
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreRevision(note: NoteEntity, revisionId: String): Result<Unit> {
        return getRevisionContent(note, revisionId).mapCatching { content ->
            val updated = note.copy(
                content = content,
                needsSync = true,
                conflictState = null,
                conflictedRemoteContent = null,
                conflictedRemoteModifiedAt = null,
                lastModifiedLocally = System.currentTimeMillis()
            )
            updateNote(updated)
        }
    }

    // ---------------------------------------------------------------------
    // Repository (folder-based) two-way sync — GitHub Contents/Git Data API
    // ---------------------------------------------------------------------

    // Split "owner/repo" into a validated pair, or fail with a friendly message.
    private fun parseRepoPath(repoPath: String): Result<Pair<String, String>> {
        val parts = repoPath.trim().trim('/').split("/")
        val owner = parts.getOrNull(0)?.takeIf { it.isNotBlank() }
        val repo = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
        return if (owner != null && repo != null && parts.size == 2) {
            Result.success(owner to repo)
        } else {
            Result.failure(Exception("Invalid repository. Use the format owner/repo."))
        }
    }

    // Percent-encode each path segment while preserving "/" separators, so
    // paths with spaces or unicode (e.g. "01 - Projects/Idea — draft.md") work.
    private fun encodeRepoPath(path: String): String =
        path.split("/").joinToString("/") { segment ->
            java.net.URLEncoder.encode(segment, "UTF-8")
                .replace("+", "%20")
                .replace("%2F", "/")
        }

    private fun hashContent(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private suspend fun markConflict(
        note: NoteEntity,
        remoteContent: String,
        remoteModifiedAt: Long = System.currentTimeMillis(),
        remoteSha: String? = null
    ) {
        noteDao.update(
            note.copy(
                sha = remoteSha ?: note.sha,
                conflictState = CONFLICT_STATE,
                conflictedRemoteContent = remoteContent,
                conflictedRemoteModifiedAt = remoteModifiedAt,
                needsSync = false
            )
        )
    }

    private fun NoteEntity.hasProtectedContent(): Boolean = locked || encrypted

    private fun NoteEntity.hasLocalChanges(): Boolean =
        needsSync || lastSyncedContentHash == null || hashContent(content) != lastSyncedContentHash

    private fun remoteChangedSinceLastSync(note: NoteEntity, remoteContent: String): Boolean =
        note.lastSyncedContentHash == null || note.lastSyncedContentHash != hashContent(remoteContent)

    /**
     * Decides a pull without treating an ordinary local edit as a conflict.
     * A conflict is only possible when both sides changed since the recorded
     * common content hash. Existing conflicts and deletion tombstones are
     * intentionally immutable until the user or remote delete resolves them.
     */
    private fun shouldKeepLocalOnPull(note: NoteEntity, remoteContent: String): Boolean =
        note.pendingRemoteDelete || note.deletedAt != null || note.conflictState == CONFLICT_STATE ||
            note.hasProtectedContent() ||
            (note.hasLocalChanges() && !remoteChangedSinceLastSync(note, remoteContent))

    private fun isTrueConflict(note: NoteEntity, remoteContent: String): Boolean =
        note.hasLocalChanges() && remoteChangedSinceLastSync(note, remoteContent) && note.content != remoteContent

    private fun decodeBase64Text(encoded: String): String =
        String(Base64.decode(encoded.replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)

    /** List "owner/repo" for every repository the token can access, across all pages. */
    suspend fun listAccessibleRepositories(): Result<List<String>> {
        val token = tokenManager.getToken()
            ?: return Result.failure(Exception("No GitHub token saved. Please add one in Settings."))
        val formattedToken = "Bearer $token"
        return try {
            val names = mutableListOf<String>()
            var page = 1
            while (page <= MAX_REPO_PAGES) {
                val response = githubApiService.getUserRepos(formattedToken, page = page)
                if (!response.isSuccessful) {
                    if (page == 1) {
                        val hint = if (response.code() == 403) "token needs `repo` scope" else response.message()
                        return Result.failure(IOException("Couldn't list repositories (${response.code()}): $hint"))
                    }
                    break  // partial results are still useful
                }
                val batch = response.body().orEmpty()
                names += batch.map { it.fullName }
                if (batch.size < 100) break  // last page
                page++
            }
            // Don't HIDE repos behind a vault-name filter — that made the picker
            // silently empty whenever the vault repo wasn't visible to the token
            // (e.g. a private repo with a gist-only PAT) or was named slightly
            // differently. Instead, float vault-looking repos to the top and
            // keep everything else selectable below.
            val sorted = names.distinct().sortedWith(
                compareByDescending<String> { looksLikeVault(it) }.thenBy { it.lowercase() }
            )
            Result.success(sorted)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Heuristic used only for picker ORDERING, never for hiding entries. */
    private fun looksLikeVault(fullName: String): Boolean {
        val normalized = fullName.replace(Regex("[-_]"), " ").lowercase()
        return "second brain" in normalized || "vault" in normalized || "notes" in normalized
    }

    /**
     * Pull every Markdown file from [repoPath] into the local DB. Notes are
     * matched by (repository, path); locally-dirty notes (needsSync) are left
     * untouched so unsynced edits are never clobbered by a pull.
     */
    suspend fun pullFromRepository(repoPath: String): Result<Unit> = syncLock.withLock { pullFromRepositoryUnlocked(repoPath) }

    private suspend fun pullFromRepositoryUnlocked(repoPath: String): Result<Unit> {
        val token = tokenManager.getToken()
            ?: return Result.failure(Exception("No GitHub token saved. Please add one in Settings."))
        val formattedToken = "Bearer $token"
        val (owner, repo) = parseRepoPath(repoPath).getOrElse { return Result.failure(it) }

        return try {
            // Default branch varies (main vs master); try main, then master.
            var response = githubApiService.getGitTree(formattedToken, owner, repo, "main")
            if (!response.isSuccessful) {
                response = githubApiService.getGitTree(formattedToken, owner, repo, "master")
            }
            if (!response.isSuccessful) {
                val code = response.code()
                val hint = when (code) {
                    401 -> "Unauthorized — check your token."
                    403 -> "Forbidden — the token needs `repo` scope for private repos."
                    404 -> "Repository or branch not found."
                    else -> response.message()
                }
                return Result.failure(IOException("Failed to fetch repository tree ($code): $hint"))
            }

            val entries = response.body()?.tree ?: emptyList()
            val mdEntries = entries.filter { it.type == "blob" && it.path.endsWith(".md", ignoreCase = true) }

            for (entry in mdEntries) {
                val existing = noteDao.getNoteByRepoAndPath(repoPath, entry.path)
                // Same blob as last time: nothing to download, nothing to rewrite.
                if (existing != null && existing.sha == entry.sha) continue
                val blobResponse = githubApiService.getGitBlob(formattedToken, owner, repo, entry.sha)
                if (!blobResponse.isSuccessful) continue
                val encoded = blobResponse.body()?.content ?: continue
                val decoded = decodeBase64Text(encoded)
                // Title mirrors the app's PARA folder convention (path "/" -> "__").
                val title = entry.path.removeSuffix(".md").replace("/", "__")

                if (existing == null) {
                    insertNote(
                        NoteEntity(
                            title = title,
                            content = decoded,
                            repository = repoPath,
                            path = entry.path,
                            sha = entry.sha,
                            needsSync = false,
                            lastSyncedContentHash = hashContent(decoded),
                            lastModifiedLocally = System.currentTimeMillis()
                        )
                    )
                } else if (shouldKeepLocalOnPull(existing, decoded)) {
                    continue
                } else if (isTrueConflict(existing, decoded)) {
                    markConflict(existing, decoded, remoteSha = entry.sha)
                } else {
                    updateNote(
                        existing.copy(
                            content = decoded,
                            sha = entry.sha,
                            needsSync = false,
                            conflictState = null,
                            conflictedRemoteContent = null,
                            conflictedRemoteModifiedAt = null,
                            lastSyncedContentHash = hashContent(decoded),
                            lastModifiedLocally = System.currentTimeMillis()
                        )
                    )
                }
            }
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Push all locally-dirty notes belonging to [repoPath] back to the repo,
     * creating or updating each file (conflict-safe via the stored blob sha).
     */
    suspend fun pushToRepository(repoPath: String): Result<Unit> = syncLock.withLock { pushToRepositoryUnlocked(repoPath) }

    private suspend fun pushToRepositoryUnlocked(repoPath: String): Result<Unit> {
        val token = tokenManager.getToken()
            ?: return Result.failure(Exception("No GitHub token saved. Please add one in Settings."))
        val formattedToken = "Bearer $token"
        val (owner, repo) = parseRepoPath(repoPath).getOrElse { return Result.failure(it) }

        return try {
            val notesToSync = noteDao.getNotesToSyncForRepository(repoPath)
            // A conflict on one note is recorded and the rest still upload.
            var failure: Exception? = null
            for (note in notesToSync) {
                // Defend in depth: the DAO filters protected rows, but sync
                // policy must be enforced immediately before network I/O too.
                if (note.hasProtectedContent() || note.conflictState == CONFLICT_STATE) continue
                if (note.content.isBlank()) continue
                // Derive a file path from the title's PARA convention if unset.
                val rawPath = note.path ?: (note.title.replace("__", "/").ifBlank { "Untitled" } + ".md")
                val encodedPath = encodeRepoPath(rawPath)
                val base64Content = Base64.encodeToString(note.content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

                suspend fun put(sha: String?) = githubApiService.createOrUpdateFile(
                    formattedToken, owner, repo, encodedPath,
                    PutContentRequest(
                        message = "Update ${note.title} via Octo-Jotter",
                        content = base64Content,
                        sha = sha
                    )
                )

                val response = put(note.sha)
                if (response.code() == 409 || response.code() == 422) {
                    val remote = githubApiService.getRepoFileContent(
                        formattedToken, owner, repo, encodedPath, null
                    )
                    val remoteBody = remote.body()
                    val remoteContent = remoteBody?.content?.let { decodeBase64Text(it) }
                    if (remoteContent != null) {
                        markConflict(note, remoteContent, remoteSha = remoteBody.sha)
                    }
                    if (failure == null) failure = IOException("Conflict detected for ${note.title}. Resolve it in Sync Health.")
                    continue
                }

                if (response.isSuccessful) {
                    val newSha = response.body()?.content?.sha
                    noteDao.getNoteById(note.id)?.let { latestNote ->
                        noteDao.update(
                            latestNote.copy(
                                path = rawPath,
                                sha = newSha,
                                needsSync = latestNote.content != note.content,
                                conflictState = null,
                                conflictedRemoteContent = null,
                                conflictedRemoteModifiedAt = null,
                                lastSyncedContentHash = hashContent(note.content)
                            )
                        )
                    }
                } else {
                    if (failure == null) failure = IOException("Failed to upload ${note.title} (${response.code()})")
                    continue
                }
            }
            failure?.let { Result.failure(it) } ?: Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Delete a repo-backed note's file from GitHub. */
    suspend fun deleteNoteFromRepository(note: NoteEntity): Result<Unit> {
        val repoPath = note.repository
        val path = note.path
        val sha = note.sha
        if (repoPath.isNullOrEmpty() || path.isNullOrEmpty() || sha.isNullOrEmpty()) {
            return Result.success(Unit)  // never synced remotely; nothing to delete
        }
        val token = tokenManager.getToken()
            ?: return Result.failure(Exception("No GitHub token saved. Remote deletion is pending."))
        val formattedToken = "Bearer $token"
        val (owner, repo) = parseRepoPath(repoPath).getOrElse { return Result.success(Unit) }

        return try {
            val encodedPath = encodeRepoPath(path)
            suspend fun delete(withSha: String) = githubApiService.deleteRepoFile(
                formattedToken, owner, repo, encodedPath,
                DeleteContentRequest(message = "Delete ${note.title} via Octo-Jotter", sha = withSha)
            )
            var response = delete(sha)
            if (response.code() == 409 || response.code() == 422) {
                // The file changed on GitHub since we last saw it: take its current version and try again.
                val current = githubApiService.getRepoFileContent(formattedToken, owner, repo, encodedPath, null)
                if (current.code() == 404) return Result.success(Unit)
                val currentSha = current.body()?.sha
                if (currentSha != null) response = delete(currentSha)
            }
            if (response.isSuccessful || response.code() == 404) {
                Result.success(Unit)
            } else {
                Result.failure(IOException("Failed to delete file from repo (${response.code()})"))
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun deleteRemoteNote(note: NoteEntity): Result<Unit> {
        if (!note.repository.isNullOrEmpty()) return deleteNoteFromRepository(note)
        val gistId = note.gistId ?: return Result.success(Unit)
        val token = tokenManager.getToken()
            ?: return Result.failure(Exception("No GitHub token saved. Remote deletion is pending."))
        return try {
            val response = githubApiService.deleteGist("Bearer $token", gistId)
            if (response.isSuccessful || response.code() == 404) {
                Result.success(Unit)
            } else {
                Result.failure(IOException("Failed to delete Gist: ${response.code()} ${response.message()}"))
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pullFromGithub(): Result<Unit> = syncLock.withLock { pullFromGithubUnlocked() }

    private suspend fun pullFromGithubUnlocked(): Result<Unit> {
        val token = tokenManager.getToken() ?: return Result.failure(Exception("No GitHub token saved. Please add one in Settings."))
        val formattedToken = "Bearer $token"

        return try {
            val response = githubApiService.getGists(formattedToken)
            if (!response.isSuccessful) {
                return Result.failure(IOException("GitHub API Error: ${response.code()} ${response.message()}"))
            }

            val gists = response.body() ?: emptyList()
            for (gist in gists) {
                val mdFileEntry = gist.files?.values?.firstOrNull { file ->
                    file.filename?.endsWith(".md", ignoreCase = true) == true
                }

                if (mdFileEntry != null) {
                    // Same version as last time: nothing to download, nothing to rewrite.
                    if (noteDao.getNoteByGistId(gist.id)?.remoteUpdatedAt.let { it != null && it == gist.updatedAt }) continue
                    val fullGistResponse = githubApiService.getGist(formattedToken, gist.id)
                    if (fullGistResponse.isSuccessful) {
                        val fullGist = fullGistResponse.body()
                        val fullMdFile = fullGist?.files?.get(mdFileEntry.filename)
                        val content = fullMdFile?.content ?: ""
                        val title = mdFileEntry.filename?.removeSuffix(".md") ?: "Untitled"

                        val existingNote = noteDao.getNoteByGistId(gist.id)
                        if (existingNote == null) {
                            insertNote(
                                NoteEntity(
                                    gistId = gist.id,
                                    title = title,
                                    content = content,
                                    remoteUpdatedAt = fullGist?.updatedAt ?: gist.updatedAt,
                                    lastSyncedContentHash = hashContent(content),
                                    lastModifiedLocally = System.currentTimeMillis(),
                                    needsSync = false
                                )
                            )
                        } else if (shouldKeepLocalOnPull(existingNote, content)) {
                            continue
                        } else if (isTrueConflict(existingNote, content)) {
                            markConflict(existingNote, content)
                        } else {
                            updateNote(
                                existingNote.copy(
                                    title = title,
                                    content = content,
                                    remoteUpdatedAt = fullGist?.updatedAt ?: gist.updatedAt,
                                    lastSyncedContentHash = hashContent(content),
                                    conflictState = null,
                                    conflictedRemoteContent = null,
                                    conflictedRemoteModifiedAt = null,
                                    lastModifiedLocally = System.currentTimeMillis(),
                                    needsSync = false
                                )
                            )
                        }
                    }
                }
            }
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pushToGithub(): Result<Unit> = syncLock.withLock { pushToGithubUnlocked() }

    private suspend fun pushToGithubUnlocked(): Result<Unit> {
        val token = tokenManager.getToken() ?: return Result.failure(Exception("No GitHub token saved. Please add one in Settings."))
        val formattedToken = "Bearer $token"

        return try {
            val notesToSync = noteDao.getNotesToSync()
            // GitHub refuses a gist without text; one failing note must not stop the ones after it.
            var failure: Exception? = null
            for (note in notesToSync) {
                if (note.content.isBlank()) continue
                // Do not let a lock set after an edit race an already queued
                // synchronization into sending protected content off-device.
                if (note.hasProtectedContent() || note.conflictState == CONFLICT_STATE) continue
                val filename = "${note.title.ifBlank { "Untitled" }}.md"
                val fileRequest = GistFileRequest(content = note.content)
                val filesMap = mapOf(filename to fileRequest)
                val gistRequest = GistRequest(
                    description = "Gist Note: ${note.title}",
                    public = false,
                    files = filesMap
                )

                if (note.gistId.isNullOrEmpty()) {
                    val response = createGistAndRemember(formattedToken, note, gistRequest)
                    if (!response.isSuccessful) {
                        if (failure == null) failure = IOException("Failed to create Gist: ${response.code()} ${response.message()}")
                        continue
                    }
                } else {
                    var gistRequestToUse = gistRequest
                    val existingGistResponse = githubApiService.getGist(formattedToken, note.gistId)
                    if (existingGistResponse.isSuccessful) {
                        val existingGist = existingGistResponse.body()
                        val oldFilename = existingGist?.files?.keys?.firstOrNull { it.endsWith(".md", ignoreCase = true) }
                        if (oldFilename != null && oldFilename != filename) {
                            gistRequestToUse = GistRequest(
                                description = gistRequest.description,
                                public = gistRequest.public,
                                files = mapOf(oldFilename to GistFileRequest(content = note.content, filename = filename))
                            )
                        }
                    }

                    val response = githubApiService.updateGist(formattedToken, note.gistId, gistRequestToUse)
                    if (response.isSuccessful) {
                        noteDao.getNoteById(note.id)?.let { latestNote ->
                            noteDao.update(
                                latestNote.copy(
                                    needsSync = latestNote.content != note.content,
                                    remoteUpdatedAt = response.body()?.updatedAt,
                                    lastSyncedContentHash = hashContent(note.content)
                                )
                            )
                        }
                    } else if (response.code() == 404) {
                        createGistAndRemember(formattedToken, note, gistRequest)
                    } else {
                        if (failure == null) failure = IOException("Failed to update Gist: ${response.code()} ${response.message()}")
                        continue
                    }
                }
            }
            failure?.let { Result.failure(it) } ?: Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Creates the gist and saves its id as one step that a cancelled sync cannot split. If the app
     * forgot the id, the next sync would create the same note a second time.
     */
    private suspend fun createGistAndRemember(
        formattedToken: String,
        note: NoteEntity,
        request: GistRequest,
    ) = withContext(NonCancellable) {
        val response = githubApiService.createGist(formattedToken, request)
        response.body()?.takeIf { response.isSuccessful }?.let { createdGist ->
            noteDao.getNoteById(note.id)?.let { latestNote ->
                noteDao.update(
                    latestNote.copy(
                        gistId = createdGist.id,
                        needsSync = latestNote.content != note.content,
                        remoteUpdatedAt = createdGist.updatedAt,
                        lastSyncedContentHash = hashContent(note.content)
                    )
                )
            }
        }
        response
    }

    private companion object {
        /** One sync at a time for the whole app: a second one would upload the same new note again. */
        val syncLock = Mutex()
    }
}
