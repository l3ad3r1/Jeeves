package com.hermes.agent.data.chat

import android.content.Context
import com.hermes.agent.domain.llm.GenerationOverrides
import com.hermes.agent.domain.model.StandingInstructions
import com.jeeves.core.settings.JeevesSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One conversation's own settings, each falling back to the app default when unset: extra
 * instructions for this chat, how inventive the replies are, how long a reply may get, and how
 * much of the conversation is sent with each turn.
 */
@Serializable
data class ChatOptions(
    val instructions: String = "",
    val temperature: Double? = null,
    val maxReplyTokens: Int? = null,
    val historyBudgetTokens: Int? = null,
) {
    val isDefault: Boolean get() = this == ChatOptions()

    /** Temperature and reply length for the cloud request, or null when both follow the defaults. */
    fun generationOverrides(): GenerationOverrides? = GenerationOverrides.of(temperature, maxReplyTokens)

    /** Screened like the standing instructions: context only, it grants nothing. */
    fun promptBlock(): String {
        val screened = StandingInstructions.screen(instructions)
        if (screened.isEmpty) return ""
        return "\n\n## Instructions for this conversation\n" +
            "The user set these for this chat only. They take precedence over the standing instructions.\n\n" +
            screened.content + "\n"
    }

    companion object {
        /** The default history budget; matches ContextWindowPlanner.DEFAULT_BUDGET_TOKENS. */
        const val DEFAULT_HISTORY_BUDGET = 6_000

        val HISTORY_BUDGETS = listOf(2_000, 4_000, 6_000, 16_000, 32_000, 64_000)
        val REPLY_LENGTHS = listOf(256, 512, 1_024, 2_048, 4_096, 8_192)

        /** Named temperature steps, so nobody has to know what 0.7 means. */
        val TEMPERATURES = listOf(0.2 to "Precise", 0.7 to "Balanced", 1.1 to "Creative")
    }
}

/** Per-conversation [ChatOptions], kept in the app's settings file keyed by conversation id. */
@Singleton
class ChatOptionsStore @Inject constructor(@ApplicationContext private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs get() = JeevesSettings.prefs(context)

    fun get(conversationId: String): ChatOptions = decode(prefs.getString(key(conversationId), null))

    private fun decode(raw: String?): ChatOptions =
        raw?.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString(ChatOptions.serializer(), it) }.getOrNull() }
            ?: ChatOptions()

    fun set(conversationId: String, options: ChatOptions) {
        val edit = prefs.edit()
        if (options.isDefault) edit.remove(key(conversationId))
        else edit.putString(key(conversationId), json.encodeToString(ChatOptions.serializer(), options))
        edit.apply()
    }

    fun clear(conversationId: String) = prefs.edit().remove(key(conversationId)).apply()

    fun observe(conversationId: String): Flow<ChatOptions> =
        JeevesSettings.stringFlow(context, key(conversationId), "").map { decode(it) }.distinctUntilChanged()

    private fun key(conversationId: String) = "chat_options:$conversationId"
}
