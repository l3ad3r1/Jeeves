package com.hermes.agent.data.postoffice

import com.hermes.agent.domain.model.Message
import com.hermes.agent.domain.model.MessageRole
import com.hermes.agent.domain.repository.ConversationRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

sealed interface FetchOutcome {
    data object Disabled : FetchOutcome
    data object NotConfigured : FetchOutcome
    data object Throttled : FetchOutcome
    data class Fetched(val newMail: Int) : FetchOutcome
    data object Unauthorized : FetchOutcome
    data class Failed(val message: String) : FetchOutcome
}

/**
 * Pulls the night desk feed and files each mail as a plain message in its `po-<thread>`
 * conversation. No model runs: this is the same "deliver only" write the push path does in
 * HermesApiServer.persistedResponse.
 *
 * Mail always lives in the phone's own Room database: [conversations] is the `@Named("local")`
 * repository, because the unqualified binding becomes the PC-gateway repository (reads the
 * gateway, drops writes) when "Use remote gateway" is on.
 *
 * A mail is never filed twice: it is skipped if its feed id was already imported, or if its
 * message id already exists in the conversation, so a reset cursor or cleared preferences
 * cannot duplicate mail.
 */
@Singleton
class PostOfficeFeedFetcher @Inject constructor(
    private val store: PostOfficeFeedStore,
    private val client: PostOfficeClient,
    @Named("local") private val conversations: ConversationRepository,
) {
    private val lock = Mutex()

    /** Fetch now (the "Fetch now" button, the worker). Ignores the throttle. */
    suspend fun fetchNow(now: () -> Long = System::currentTimeMillis): FetchOutcome = run(now, force = true)

    /** Fetch only if the last attempt was more than [minIntervalMs] ago (foreground, screen open). */
    suspend fun fetchIfDue(
        minIntervalMs: Long = THROTTLE_MS,
        now: () -> Long = System::currentTimeMillis,
    ): FetchOutcome = run(now, force = false, minIntervalMs = minIntervalMs)

    private suspend fun run(now: () -> Long, force: Boolean, minIntervalMs: Long = 0L): FetchOutcome {
        if (!store.enabled) return FetchOutcome.Disabled
        return lock.withLock {
            if (!force && now() - store.lastAttemptAt < minIntervalMs) return@withLock FetchOutcome.Throttled
            val token = store.token
            if (token.isEmpty() || store.url.isBlank()) {
                store.recordResult("not configured: set the feed token", now())
                return@withLock FetchOutcome.NotConfigured
            }
            store.lastAttemptAt = now()
            val outcome = pull(token)
            store.recordResult(describe(outcome, now()), now())
            outcome
        }
    }

    private suspend fun pull(token: String): FetchOutcome {
        // Once per run, not per page: only the first request can race the node's cold start.
        client.awaitTailnet(store.url)?.let { return FetchOutcome.Failed(it) }
        var total = 0
        repeat(MAX_PAGES) {
            when (val page = client.fetch(store.url, token, store.cursor)) {
                is FeedPage.Unauthorized -> return FetchOutcome.Unauthorized
                is FeedPage.Failure -> return FetchOutcome.Failed(page.message)
                is FeedPage.Ok -> {
                    for (item in page.items) {
                        try {
                            if (file(item)) total++
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            // The cursor stays before this item, so the next fetch retries it.
                            Timber.tag(TAG).w(e, "could not file feed item")
                            return FetchOutcome.Failed("could not store mail")
                        }
                        store.cursor = item.cursor
                    }
                    if (page.cursor > store.cursor) store.cursor = page.cursor
                    if (page.items.size < PostOfficeClient.PAGE_SIZE) return FetchOutcome.Fetched(total)
                }
            }
        }
        return FetchOutcome.Fetched(total)
    }

    /** Files [item]; returns false if it was already there. */
    private suspend fun file(item: FeedItem): Boolean {
        if (item.sourceId in store.importedIds()) return false
        val conversationId = PostOfficeMapping.conversationId(item.thread)
        val messageId = PostOfficeMapping.messageId(item.sourceId)
        val already = conversations.getRecentMessages(conversationId, DEDUP_WINDOW).any { it.id == messageId }
        if (already) {
            store.markImported(item.sourceId)
            return false
        }
        conversations.ensureConversation(conversationId, PostOfficeMapping.title(item.thread))
        conversations.addMessage(
            conversationId,
            Message(
                id = messageId,
                conversationId = conversationId,
                role = MessageRole.USER,
                content = item.text,
                timestamp = if (item.created > 0) (item.created * 1000).toLong() else System.currentTimeMillis(),
                tokens = (item.text.length / 4).coerceAtLeast(1),
                isOnDevice = true,
            ),
        )
        store.markImported(item.sourceId)
        return true
    }

    private fun describe(outcome: FetchOutcome, at: Long): String {
        val time = SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(at))
        return when (outcome) {
            is FetchOutcome.Fetched ->
                if (outcome.newMail == 0) "$time: up to date" else "$time: ${outcome.newMail} new"
            FetchOutcome.Unauthorized -> "$time: feed token rejected"
            is FetchOutcome.Failed -> "$time: ${outcome.message}"
            else -> time
        }
    }

    companion object {
        private const val TAG = "PostOfficeFeed"
        const val THROTTLE_MS = 2 * 60 * 1000L
        private const val MAX_PAGES = 10
        private const val DEDUP_WINDOW = 500
    }
}
