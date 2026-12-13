package com.hermes.agent.data.chat

import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.data.llm.LlmRouter
import com.hermes.agent.data.llm.RoutingDecision
import com.hermes.agent.domain.model.Message
import javax.inject.Inject
import javax.inject.Singleton
import com.jeeves.core.util.runCatchingCancellable

/**
 * "Regenerate title": asks the model for a short name for a chat. The automatic title is only the
 * first line of the first message, which for "hey" or a pasted link names nothing.
 *
 * Only the chat's own opening turns are sent, to the same model the chat already uses.
 */
@Singleton
class ChatTitler @Inject constructor(private val router: LlmRouter) {

    /** A title for [messages], or a failure saying why (no model, empty reply). */
    suspend fun suggest(messages: List<Message>): Result<String> = runCatchingCancellable {
        val excerpt = excerpt(messages)
        require(excerpt.isNotBlank()) { "There is nothing in this chat to name yet." }
        val prompt = listOf(
            LlmMessage(
                role = "system",
                content = "Name this conversation in 2 to 6 words. Reply with the title only: " +
                    "no quotes, no punctuation at the end, no explanation.",
            ),
            LlmMessage(role = "user", content = excerpt),
        )
        val provider = when (val decision = router.route(prompt)) {
            is RoutingDecision.Ready -> decision.provider
            is RoutingDecision.Unavailable -> error(decision.reason)
        }
        clean(provider.complete(prompt).content) ?: error("The model did not suggest a title.")
    }

    companion object {
        const val MAX_LENGTH = 60

        /** The first few turns, each cut short: enough to name the chat, not the whole history. */
        fun excerpt(messages: List<Message>): String =
            messages.take(6).joinToString("\n") { "${it.role.wireName}: ${it.content.take(400)}" }

        /** First line, without "Title:", quotes or a trailing full stop; null when nothing is left. */
        fun clean(raw: String): String? {
            val line = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
            val t = line
                .removePrefix("Title:").removePrefix("title:").trim()
                .trim('"', '\'', '“', '”', '*', '#', ' ')
                .trimEnd('.', '!')
                .trim()
            if (t.isEmpty()) return null
            return if (t.length > MAX_LENGTH) t.take(MAX_LENGTH - 1).trimEnd() + "…" else t
        }
    }
}
