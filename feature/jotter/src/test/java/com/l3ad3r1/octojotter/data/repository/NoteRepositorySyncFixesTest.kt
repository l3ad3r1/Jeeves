package com.l3ad3r1.octojotter.data.repository

import com.l3ad3r1.octojotter.data.local.NoteDao
import com.l3ad3r1.octojotter.data.local.NoteEntity
import com.l3ad3r1.octojotter.data.remote.DeleteContentRequest
import com.l3ad3r1.octojotter.data.remote.GistFile
import com.l3ad3r1.octojotter.data.remote.GistResponse
import com.l3ad3r1.octojotter.data.remote.GithubApiService
import com.l3ad3r1.octojotter.data.remote.RepoContentResponse
import com.l3ad3r1.octojotter.data.remote.TokenManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

/** One test per notes-sync audit fix (5 to 8). */
class NoteRepositorySyncFixesTest {
    private val dao = mockk<NoteDao>(relaxed = true)
    private val github = mockk<GithubApiService>()
    private val tokenManager = mockk<TokenManager>()
    private val repository = NoteRepository(dao, github, tokenManager)

    init {
        every { tokenManager.getToken() } returns "token"
    }

    private fun gist(id: String) = GistResponse(id = id, description = null, updatedAt = null, files = emptyMap())
    private fun error(code: Int) = Response.error<GistResponse>(code, "{}".toResponseBody("application/json".toMediaType()))

    @Test
    fun `an empty note is skipped and a failure does not stop the notes after it`() = runTest {
        val empty = NoteEntity(id = 1, title = "empty", content = "  ", needsSync = true)
        val refused = NoteEntity(id = 2, title = "refused", content = "a", needsSync = true)
        val later = NoteEntity(id = 3, title = "later", content = "b", needsSync = true)
        coEvery { dao.getNotesToSync() } returns listOf(empty, refused, later)
        coEvery { github.createGist(any(), match { it.files.values.single().content == "a" }) } returns error(422)
        coEvery { github.createGist(any(), match { it.files.values.single().content == "b" }) } returns Response.success(gist("g3"))

        val result = repository.pushToGithub()

        assertTrue("the failure is still reported", result.isFailure)
        coVerify(exactly = 0) { github.createGist(any(), match { it.files.values.single().content.isBlank() }) }
        coVerify(exactly = 1) { github.createGist(any(), match { it.files.values.single().content == "b" }) }
    }

    @Test
    fun `a gist that has not changed since last time is not downloaded again`() = runTest {
        val local = NoteEntity(id = 4, gistId = "g", title = "n", content = "x", remoteUpdatedAt = "2026-12-01T00:00:00Z")
        val file = GistFile(filename = "n.md", type = "text/markdown", language = null, rawUrl = null, size = 1, content = null)
        coEvery { github.getGists(any()) } returns Response.success(
            listOf(GistResponse("g", null, "2026-12-01T00:00:00Z", mapOf("n.md" to file)))
        )
        coEvery { dao.getNoteByGistId("g") } returns local

        assertTrue(repository.pullFromGithub().isSuccess)

        coVerify(exactly = 0) { github.getGist(any(), any()) }
        coVerify(exactly = 0) { dao.update(any()) }
    }

    @Test
    fun `deleting a file that changed on GitHub fetches its new version and tries again`() = runTest {
        val note = NoteEntity(id = 5, title = "n", content = "x", repository = "me/vault", path = "n.md", sha = "old")
        coEvery { github.deleteRepoFile(any(), "me", "vault", any(), DeleteContentRequest("Delete n via Octo-Jotter", "old")) } returns
            Response.error(409, "{}".toResponseBody("application/json".toMediaType()))
        coEvery { github.getRepoFileContent(any(), "me", "vault", any(), any()) } returns
            Response.success(RepoContentResponse(name = "n.md", path = "n.md", sha = "new", content = null, encoding = null))
        coEvery { github.deleteRepoFile(any(), "me", "vault", any(), DeleteContentRequest("Delete n via Octo-Jotter", "new")) } returns
            Response.success(Unit)

        assertTrue(repository.deleteNoteFromRepository(note).isSuccess)

        coVerify(exactly = 1) { github.deleteRepoFile(any(), "me", "vault", any(), match { it.sha == "new" }) }
    }
}
