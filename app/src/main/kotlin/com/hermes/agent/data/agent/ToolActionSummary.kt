package com.hermes.agent.data.agent

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * One line saying what a tool call was asked to do ("open · https://example.com", "ls -la /sdcard"),
 * recorded in the activity ledger ahead of the result so every browser, shell and app step leaves a
 * readable receipt. Ledger details can feed evolution examples, so anything that looks like a secret
 * or like free text the user may have dictated is shown as hidden, never as its value.
 */
object ToolActionSummary {

    /** Arguments worth showing, in the order they read best. */
    private val PRIORITY = listOf(
        "action", "url", "command", "package", "package_name", "app", "path", "query", "ref", "target",
        "entity_id", "domain", "service", "label", "title", "name",
    )

    /** Argument names whose values are never written down. */
    private val SECRET = Regex("text|password|passcode|pin|token|secret|key|otp|code|body|content|message", RegexOption.IGNORE_CASE)

    private const val MAX_VALUE = 80
    private const val MAX_LINE = 200

    fun of(arguments: Map<String, JsonElement>): String {
        val parts = buildList {
            for (k in PRIORITY) arguments[k]?.let { add(render(k, it)) }
            arguments.keys.filter { it !in PRIORITY && SECRET.containsMatchIn(it) }.sorted()
                .forEach { add("$it hidden") }
        }.filter { it.isNotBlank() }
        return parts.joinToString(" · ").take(MAX_LINE)
    }

    private fun render(key: String, value: JsonElement): String {
        if (SECRET.matches(key)) return "$key hidden"
        val text = ((value as? JsonPrimitive)?.content ?: value.toString())
            .replace(Regex("\\s+"), " ").trim()
        return if (text.length > MAX_VALUE) text.take(MAX_VALUE - 1) + "…" else text
    }

    /** The ledger detail: what was asked, then what came back. */
    fun ledgerDetail(arguments: Map<String, JsonElement>, result: String, maxResult: Int = 500): String {
        val asked = of(arguments)
        return if (asked.isEmpty()) result.take(maxResult) else "asked: $asked\n${result.take(maxResult)}"
    }
}
