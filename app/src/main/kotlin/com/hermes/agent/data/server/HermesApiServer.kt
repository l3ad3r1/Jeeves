package com.hermes.agent.data.server

import com.hermes.agent.domain.llm.LlmMessage

import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.Orchestrator
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.model.Message
import com.hermes.agent.domain.model.MessageRole
import com.hermes.agent.domain.repository.ChatRepository
import com.hermes.agent.domain.repository.ConversationRepository
import com.hermes.agent.util.IdGenerator
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.UUID

/**
 * Embedded OpenAI-compatible HTTP server — the Android port of
 * hermes-agent's `gateway/platforms/api_server.py`.
 *
 * Exposes the on-device agent so any OpenAI-compatible frontend (Open
 * WebUI, LobeChat, a script, another app on the phone) can use Hermes as a
 * backend:
 *   - `GET  /health`              → liveness
 *   - `GET  /v1/models`           → advertises the `hermes-agent` model
 *   - `POST /v1/chat/completions` → runs the agent (streaming + non-streaming)
 *
 * Requests are **stateless** (the Chat Completions contract): the messages
 * array IS the conversation. Each call runs the full [Orchestrator] (routing,
 * tools, skills, memory) under an ephemeral conversation id, so nothing is
 * written to the user's chat history.
 *
 * The one exception is the non-standard `hermes_persist_conversation` body
 * field: when a caller sets it (the post office courier does), that turn is
 * persisted to a real conversation via [chatRepository] so the exchange shows
 * up in the app's chat list. [chatRepository]/[conversationRepository] are
 * nullable so plain-transport tests can construct the server without them.
 *
 * Auth: the service requires a non-blank API key before it starts, and every
 * protected request must present `Authorization: Bearer <key>`.
 * Transport/thread model is NanoHTTPD's
 * (one worker thread per request); suspend agent calls are bridged with
 * [runBlocking] for the non-streaming path and a piped stream + a coroutine
 * on [scope] for SSE.
 */
class HermesApiServer(
    hostname: String,
    port: Int,
    private val apiKey: String,
    private val orchestrator: Orchestrator,
    private val scope: CoroutineScope,
    private val chatRepository: ChatRepository? = null,
    private val conversationRepository: ConversationRepository? = null,
    private val keepAliveMs: Long = KEEP_ALIVE_MS,
) : NanoHTTPD(hostname, port) {

    override fun serve(session: IHTTPSession): Response {
        return try {
            when {
                session.method == Method.GET && session.uri == "/health" ->
                    json(Response.Status.OK, """{"status":"ok"}""")

                session.method == Method.GET && session.uri == "/v1/models" -> requireAuth(session) {
                    json(Response.Status.OK, ApiCompletion.modelsResponse())
                }

                session.method == Method.POST && session.uri == "/v1/chat/completions" ->
                    requireAuth(session) { handleCompletion(session) }

                session.uri in KNOWN_PATHS -> json(
                    Response.Status.METHOD_NOT_ALLOWED,
                    ApiCompletion.errorResponse("method ${session.method} not allowed on ${session.uri}", "invalid_request_error"),
                ).closingConnection()

                else -> json(
                    Response.Status.NOT_FOUND,
                    ApiCompletion.errorResponse("no such endpoint: ${session.method} ${session.uri}", "not_found"),
                )
            }
        } catch (t: Throwable) {
            Timber.tag("ApiServer").e(t, "unhandled error serving %s", session.uri)
            json(
                Response.Status.INTERNAL_ERROR,
                ApiCompletion.errorResponse(t.message ?: "internal error", "server_error"),
            )
        }
    }

    private inline fun requireAuth(session: IHTTPSession, block: () -> Response): Response {
        val auth = session.headers["authorization"]
        return if (ApiCompletion.isAuthorized(apiKey, auth)) {
            block()
        } else {
            json(
                Response.Status.UNAUTHORIZED,
                ApiCompletion.errorResponse("missing or invalid Authorization bearer token", "authentication_error"),
            ).closingConnection()
        }
    }

    private fun handleCompletion(session: IHTTPSession): Response {
        val declaredLength = session.headers["content-length"]?.trim()?.toLongOrNull() ?: 0L
        if (declaredLength > MAX_BODY_BYTES) {
            return json(
                Response.Status.PAYLOAD_TOO_LARGE,
                ApiCompletion.errorResponse("request body is larger than $MAX_BODY_BYTES bytes"),
            ).closingConnection()
        }
        val body = readBody(session)
        val request = ApiCompletion.parseRequest(body)
            ?: return json(
                Response.Status.BAD_REQUEST,
                ApiCompletion.errorResponse("request must include a non-empty 'messages' array"),
            )
        val userMessage = request.lastUserMessage
            ?: return json(
                Response.Status.BAD_REQUEST,
                ApiCompletion.errorResponse("no user message found in 'messages'"),
            )

        val id = "chatcmpl-" + UUID.randomUUID().toString().replace("-", "").take(24)
        val promptTokens = ApiCompletion.estimateTokens(body)

        val persistId = request.persistConversationId
        if (persistId != null && chatRepository != null) {
            return persistedResponse(
                id,
                persistId,
                request.persistConversationTitle,
                userMessage,
                promptTokens,
                request.deliverOnly,
            )
        }

        val conversationId = "api-" + UUID.randomUUID()
        val prior = request.priorContext()

        return if (request.stream) {
            streamingResponse(id, conversationId, userMessage, prior)
        } else {
            nonStreamingResponse(id, conversationId, userMessage, prior, promptTokens)
        }
    }

    private fun nonStreamingResponse(
        id: String,
        conversationId: String,
        userMessage: String,
        prior: List<com.hermes.agent.domain.llm.LlmMessage>,
        promptTokens: Int,
    ): Response = runBlocking {
        val reply = StringBuilder()
        var failure: String? = null
        orchestrator.run(conversationId, userMessage, prior, ExecutionOrigin.BACKGROUND).collect { event ->
            when (event) {
                is OrchestratorEvent.ReplyToken -> reply.append(event.text)
                is OrchestratorEvent.ReplyComplete -> {
                    reply.setLength(0)
                    reply.append(event.finalText)
                }
                is OrchestratorEvent.Failed -> failure = event.message
                else -> { /* ignore plan/tool events for the API surface */ }
            }
        }
        if (failure != null) {
            json(
                Response.Status.INTERNAL_ERROR,
                ApiCompletion.errorResponse(failure ?: "agent failed", "server_error"),
            )
        } else {
            val text = reply.toString()
            json(
                Response.Status.OK,
                ApiCompletion.completionResponse(id, text, promptTokens, ApiCompletion.estimateTokens(text)),
            )
        }
    }

    /**
     * Persisted (non-streaming) path for `hermes_persist_conversation` callers.
     * Routes through [ChatRepository.sendMessageOrchestrated], which writes the
     * user turn and the assistant reply into [conversationId] the same way the
     * chat UI does — so the exchange appears in the app's conversation list.
     *
     * When [deliverOnly] is set, the incoming turn is filed and the call returns
     * without running the agent — the post office courier uses this to drop
     * `fyi`/`note` mail into the app with no inference.
     */
    private fun persistedResponse(
        id: String,
        conversationId: String,
        conversationTitle: String?,
        userMessage: String,
        promptTokens: Int,
        deliverOnly: Boolean,
    ): Response = runBlocking {
        val repo = chatRepository ?: return@runBlocking json(
            Response.Status.INTERNAL_ERROR,
            ApiCompletion.errorResponse("persistence not available", "server_error"),
        )
        // Set the title on first use; ensureConversation leaves an existing row
        // (and its title) untouched, so later turns just append.
        conversationRepository?.ensureConversation(conversationId, conversationTitle ?: "Post Office")

        if (deliverOnly) {
            val convRepo = conversationRepository ?: return@runBlocking json(
                Response.Status.INTERNAL_ERROR,
                ApiCompletion.errorResponse("deliver-only needs conversation persistence", "server_error"),
            )
            convRepo.addMessage(
                conversationId,
                Message(
                    id = IdGenerator.newId(),
                    conversationId = conversationId,
                    role = MessageRole.USER,
                    content = userMessage,
                    timestamp = System.currentTimeMillis(),
                    tokens = ApiCompletion.estimateTokens(userMessage),
                    isOnDevice = true,
                ),
            )
            return@runBlocking json(
                Response.Status.OK,
                ApiCompletion.completionResponse(id, "", promptTokens, 0),
            )
        }

        val reply = StringBuilder()
        var failure: String? = null
        repo.sendMessageOrchestrated(conversationId, userMessage, ExecutionOrigin.BACKGROUND).collect { event ->
            when (event) {
                is OrchestratorEvent.ReplyToken -> reply.append(event.text)
                is OrchestratorEvent.ReplyComplete -> {
                    reply.setLength(0)
                    reply.append(event.finalText)
                }
                is OrchestratorEvent.Failed -> failure = event.message
                else -> { /* plan/tool events are not part of the API surface */ }
            }
        }
        if (failure != null) {
            json(
                Response.Status.INTERNAL_ERROR,
                ApiCompletion.errorResponse(failure ?: "agent failed", "server_error"),
            )
        } else {
            val text = reply.toString()
            json(
                Response.Status.OK,
                ApiCompletion.completionResponse(id, text, promptTokens, ApiCompletion.estimateTokens(text)),
            )
        }
    }

    private fun streamingResponse(
        id: String,
        conversationId: String,
        userMessage: String,
        prior: List<com.hermes.agent.domain.llm.LlmMessage>,
    ): Response {
        val pipeIn = PipedInputStream(64 * 1024)
        val pipeOut = PipedOutputStream(pipeIn)

        // One writer at a time: the keep-alive below shares the pipe with the answer.
        val writeLock = Any()
        fun emit(text: String) = synchronized(writeLock) {
            pipeOut.write(text.toByteArray())
            pipeOut.flush()
        }

        scope.launch {
            // A comment line every 15 s while the agent works. Without text for about a minute the
            // connection breaks, and a slow answer (or a wait for approval) takes longer than that.
            val keepAlive = launch {
                while (true) {
                    delay(keepAliveMs)
                    runCatching { emit(KEEP_ALIVE_LINE) }.onFailure { return@launch }
                }
            }
            try {
                emit(ApiCompletion.streamRoleChunk(id))
                orchestrator.run(conversationId, userMessage, prior, ExecutionOrigin.BACKGROUND).collect { event ->
                    when (event) {
                        is OrchestratorEvent.ReplyToken -> emit(ApiCompletion.streamChunk(id, event.text))
                        is OrchestratorEvent.Failed -> emit(ApiCompletion.streamChunk(id, "\n[error] ${event.message}"))
                        else -> { /* ignore non-text events */ }
                    }
                }
                emit(ApiCompletion.streamDone(id))
            } catch (t: Throwable) {
                Timber.tag("ApiServer").w(t, "streaming collect failed")
            } finally {
                keepAlive.cancel()
                runCatching { pipeOut.close() }
            }
        }

        return newChunkedResponse(Response.Status.OK, "text/event-stream", pipeIn).apply {
            addHeader("Cache-Control", "no-cache")
            addHeader("Connection", "keep-alive")
        }
    }

    private fun readBody(session: IHTTPSession): String {
        val map = HashMap<String, String>()
        session.parseBody(map)
        // For application/json, NanoHTTPD stores the raw body under "postData".
        return map["postData"] ?: ""
    }

    // No CORS header: every endpoint but /health needs a bearer token, which makes browsers send
    // an OPTIONS preflight this server never answered, so `Access-Control-Allow-Origin: *` helped
    // no client. It only let any web page read /health off a LAN-bound server.
    private fun json(status: Response.Status, body: String): Response =
        newFixedLengthResponse(status, "application/json", body)

    /**
     * For refusals sent without reading the request body: NanoHTTPD would otherwise keep the
     * connection alive and parse the unread body bytes as the next request (a spurious 400).
     */
    private fun Response.closingConnection(): Response = apply { closeConnection(true) }

    private companion object {
        val KNOWN_PATHS = setOf("/health", "/v1/models", "/v1/chat/completions")

        /** Chat requests carry the conversation inline; 4 MiB is far above any real one. */
        const val MAX_BODY_BYTES = 4L * 1024 * 1024

        const val KEEP_ALIVE_MS = 15_000L
        /** An SSE comment: clients ignore it, and it keeps the connection from timing out. */
        const val KEEP_ALIVE_LINE = ": ping\n\n"
    }
}
