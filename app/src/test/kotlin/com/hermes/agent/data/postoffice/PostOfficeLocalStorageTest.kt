package com.hermes.agent.data.postoffice

import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.data.local.HermesDatabase
import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.data.repository.ConversationRepositoryImpl
import com.hermes.agent.data.settings.PlaintextSecretCipher
import com.hermes.agent.domain.repository.ConversationRepository
import com.hermes.agent.util.DispatcherProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Remote-gateway mode regression: mail must land in the phone's Room database through the
 * local repository, and the remote (gateway) repository must never be touched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PostOfficeLocalStorageTest {
    @get:Rule
    val instantExecutorRule = InstantTaskExecutorRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, HermesDatabase::class.java)
        .allowMainThreadQueries().build()
    private val dispatchers = object : DispatcherProvider {
        override val io = Dispatchers.Unconfined
        override val default = Dispatchers.Unconfined
        override val main = Dispatchers.Unconfined
        override val unconfined = Dispatchers.Unconfined
    }
    private val local: ConversationRepository =
        ConversationRepositoryImpl(db.conversationDao(), db.messageDao(), dispatchers)
    private val remote: ConversationRepository = mockk(relaxed = true)
    private val server = MockWebServer().also { it.start() }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun `mail is stored in the real local repository and the remote one is never used`() = runTest {
        val store = PostOfficeFeedStore(
            context.getSharedPreferences("po_local_${System.nanoTime()}", Context.MODE_PRIVATE),
            PlaintextSecretCipher(),
        ).also { it.enabled = true; it.url = server.url("/").toString(); it.token = "t" }
        val tailnet = mockk<TailnetNode>()
        every { tailnet.wrap(any()) } answers { firstArg() }
        val client = PostOfficeClient(OkHttpClient(), tailnet, Json { ignoreUnknownKeys = true })
        server.enqueue(
            MockResponse().setBody(
                """{"ok":true,"items":[{"cursor":1,"source_id":"legion-1","thread":"morning-brief","kind":"fyi","sender":"oracle","text":"hello phone","created":1762800000.5}],"cursor":1}""",
            ),
        )

        // The fetcher only ever sees the repository it is given (the @Named("local") one).
        val outcome = PostOfficeFeedFetcher(store, client, local).fetchNow()

        assertEquals(FetchOutcome.Fetched(1), outcome)
        val threads = local.observeConversations().first()
        assertEquals(listOf("po-morning-brief"), threads.map { it.id })
        assertEquals("PO: morning-brief", threads.single().title)
        val msgs = local.observeMessages("po-morning-brief").first()
        assertEquals(listOf("hello phone"), msgs.map { it.content })
        assertTrue(local.getRecentMessages("po-morning-brief", 10).any { it.id == "pomail-legion-1" })
        // Nothing went near the gateway-backed repository.
        verify(exactly = 0) { remote.observeConversations() }
        io.mockk.confirmVerified(remote)
    }
}
