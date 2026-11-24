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
 * Voice turns therefore get only the tools a spoken request plausibly needs.
 */
object VoiceTurn : AbstractCoroutineContextElement(VoiceTurn.Key) {
    /** Separate from the object: passing the object itself as its key reads it before it exists. */
    object Key : CoroutineContext.Key<VoiceTurn>

    /** Capabilities a spoken request can need: live facts, quick actions, the user's own data. */
    internal val ALLOWED = setOf(
        "time", "web", "calculator", "user_memory", "home_assistant", "device_alarm", "notes",
        "notes_and_reminders", "todo", "scheduler", "navigation", "phone", "contacts", "media",
        "device_control", "clarify",
    )

    /**
     * Never in a voice turn, even if a tool also has an allowed capability. "voice" is the speak
     * tool: Talk mode already speaks the reply, so calling it would say things twice.
     */
    internal val EXCLUDED = setOf(
        "voice", "files", "mcp", "shell", "termux", "kanban", "delegate", "media_generation",
        "documents", "bookmarks", "skills", "skills_hub", "usage_insights", "camera",
        "notifications_read", "notifications_post", "standing_orders", "presence", "desktop_bots",
        "appearance", "conversation_search", "tool_search", "mood", "vision", "creative",
    )

    /** The subset of [tools] offered in a voice turn. */
    fun narrow(tools: List<ToolDescriptor>): List<ToolDescriptor> = tools.filter { d ->
        val tags = d.capabilities + d.category + d.name
        tags.none { it in EXCLUDED } && tags.any { it in ALLOWED }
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
            "or search past chats before answering."
}
