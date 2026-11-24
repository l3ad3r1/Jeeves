package com.hermes.agent.data.agent

import com.hermes.agent.domain.tool.ToolDescriptor
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Marks a turn the user is having by voice (Talk mode): `withContext(VoiceTurn) { ... }` around the
 * turn, read as `coroutineContext[VoiceTurn.Key]` by [OrchestratorImpl] when it picks each step's tools. Same pattern as
 * `GenerationOverrides`.
 *
 * A spoken question waits in silence while the model works, and every tool on offer is both
 * prompt to send and a reason to take another step first: with all 34 conversational tools a
 * simple question took three tool steps (~2 min on the op8 relay) before Jeeves said anything.
 * Voice turns therefore drop the heavy and unrelated tools ([EXCLUDED]) and keep the rest.
 *
 * A block list, not an allow list: an allow list silently dropped any tool it did not name. It
 * dropped `calendar`, so "what's on my calendar today?" went to the Productivity agent, whose prompt
 * says to use calendar(...), without the calendar tool: the model answered with its plan ("The user
 * wants to know what's on their schedule today. The calendar tool will help them with that.").
 */
object VoiceTurn : AbstractCoroutineContextElement(VoiceTurn.Key) {
    /** Separate from the object: passing the object itself as its key reads it before it exists. */
    object Key : CoroutineContext.Key<VoiceTurn>

    /**
     * Never in a voice turn: heavy or unrelated to a spoken request. "voice" is the speak tool:
     * Talk mode already speaks the reply, so calling it would say things twice. Reading
     * notifications stays ("any new messages?"); posting them does not.
     */
    internal val EXCLUDED = setOf(
        "voice", "files", "mcp", "shell", "termux", "kanban", "delegate", "media_generation",
        "documents", "bookmarks", "skills", "skills_hub", "usage_insights", "camera",
        "notifications_post", "standing_orders", "presence", "desktop_bots",
        "appearance", "conversation_search", "mood", "vision", "creative",
    )

    /** The subset of [tools] offered in a voice turn. */
    fun narrow(tools: List<ToolDescriptor>): List<ToolDescriptor> = tools.filter { d ->
        val tags = d.capabilities + d.category + d.name
        tags.none { it in EXCLUDED }
    }

    /**
     * Added to a voice turn's per-turn context (not the cached system prompt, so the on-device
     * model's prompt prefix is reused across voice and typed turns, and not the user's message,
     * so it stays out of the chat history). It overrides the role's "call a tool whenever one
     * fits" and "save personal info immediately", which cost a voice reply extra tool steps.
     */
    const val CONTEXT_BLOCK =
        "\n\n## This turn is spoken\n" +
            "The user is talking to you by voice and will hear your reply read aloud. Answer " +
            "directly in 1 to 3 short sentences, with no lists, tables, markdown or code. Use a " +
            "tool only when the request needs live information or an action; don't save memories " +
            "or search past chats before answering. When you need a tool, you may open with one short, " +
            "natural line to the user, like \"Let me check your calendar.\", in the same reply as the " +
            "tool call; never answer with only a description of what you will do."
}
