package com.hermes.agent.data.agent

import com.hermes.agent.domain.tool.ToolDescriptor

/**
 * Smaller tool schemas for a turn. Every tool is still offered and callable directly (so approvals
 * and the background rules see the real tool name, unlike the tool_search bridge), but only the
 * tools that look relevant to the user's message keep their full description. The rest are sent
 * with their first sentence and short parameter notes.
 *
 * Measured on the S24 Ultra: "what is 17 times 3" went out at ~26K characters through the relay,
 * most of it 31 full tool descriptions.
 */
object ToolSchemaDiet {

    /** A trimmed tool keeps at most this much description. */
    const val SHORT_DESCRIPTION = 140
    const val SHORT_PARAMETER = 60

    private val STOP = setOf(
        "the", "and", "for", "you", "your", "with", "that", "this", "what", "when", "where", "how",
        "can", "are", "was", "will", "into", "from", "about", "please", "jeeves", "one", "short",
        "sentence", "tell", "give", "make", "some", "just", "have", "has", "not", "but", "all",
    )

    /** Words worth matching: lower case, 3+ letters, not filler. */
    fun terms(text: String): Set<String> =
        text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in STOP }.toSet()

    /** True when the message names the tool or a word from its name or capabilities. */
    fun isRelevant(tool: ToolDescriptor, messageTerms: Set<String>): Boolean {
        if (messageTerms.isEmpty()) return false
        val own = terms(tool.name.replace('_', ' ')) + tool.capabilities.flatMap { terms(it.replace('_', ' ')) } +
            terms(tool.category)
        return own.any { word -> messageTerms.any { it == word || (it.length >= 4 && word.startsWith(it)) || (word.length >= 4 && it.startsWith(word)) } }
    }

    fun forTurn(tools: List<ToolDescriptor>, userMessage: String): List<ToolDescriptor> {
        val messageTerms = terms(userMessage)
        return tools.map { tool -> if (isRelevant(tool, messageTerms)) tool else trimmed(tool) }
    }

    fun trimmed(tool: ToolDescriptor): ToolDescriptor = tool.copy(
        description = shorten(firstSentence(tool.description), SHORT_DESCRIPTION),
        parameters = tool.parameters.map { it.copy(description = shorten(firstSentence(it.description), SHORT_PARAMETER)) },
    )

    internal fun firstSentence(text: String): String {
        val t = text.trim().replace(Regex("\\s+"), " ")
        val end = Regex("(?<=[.!?])\\s").find(t)?.range?.first ?: return t
        return t.substring(0, end).trim()
    }

    private fun shorten(text: String, max: Int): String =
        if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
}
