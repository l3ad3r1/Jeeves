package com.hermes.agent.data.chat

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import com.jeeves.core.util.runCatchingCancellable

/**
 * How a reply was made, for its Info sheet: the model, roughly how much was sent and returned,
 * and how long it took. Token counts are estimates (about four characters a token), like the
 * context meter, so they are shown with a "~".
 */
@Serializable
data class MessageInfo(
    val model: String = "",
    val onDevice: Boolean = false,
    val contextTokens: Int = 0,
    val replyTokens: Int = 0,
    val elapsedMillis: Long = 0L,
    val finishedAt: Long = 0L,
) {
    /** Reply tokens per second over the whole turn, tools included; null when not measurable. */
    val tokensPerSecond: Double?
        get() = if (elapsedMillis <= 0 || replyTokens <= 0) null else replyTokens * 1000.0 / elapsedMillis

    /** The sheet's rows as label to value, leaving out what is unknown. */
    fun rows(): List<Pair<String, String>> = buildList {
        add("Model" to (model.ifBlank { "Unknown" } + if (onDevice) " (on this phone)" else ""))
        if (contextTokens > 0) add("Sent" to "~${formatCount(contextTokens)} tokens")
        if (replyTokens > 0) add("Reply" to "~${formatCount(replyTokens)} tokens")
        if (elapsedMillis > 0) add("Time" to formatDuration(elapsedMillis))
        tokensPerSecond?.let { add("Speed" to "~%.1f tokens/s".format(it)) }
    }

    companion object {
        fun formatCount(n: Int): String = when {
            n < 1_000 -> n.toString()
            n < 10_000 -> "%.1fK".format(n / 1000.0)
            else -> "${n / 1000}K"
        }

        fun formatDuration(ms: Long): String = when {
            ms < 1_000 -> "$ms ms"
            ms < 60_000 -> "%.1f s".format(ms / 1000.0)
            else -> "${ms / 60_000} min ${(ms % 60_000) / 1000} s"
        }
    }
}

/** One small file per reply, beside [ReasoningStore]'s; a missing file means "no info". */
@Singleton
class MessageInfoStore @Inject constructor(@ApplicationContext private val context: Context) {

    private val dir get() = File(context.filesDir, "message_info")
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun save(messageId: String, info: MessageInfo) = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            dir.mkdirs()
            val target = file(messageId)
            val tmp = File(dir, "${target.name}.tmp")
            tmp.writeText(json.encodeToString(MessageInfo.serializer(), info))
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    suspend fun load(messageId: String): MessageInfo? = withContext(Dispatchers.IO) {
        val f = file(messageId)
        if (!f.isFile) null else runCatching { json.decodeFromString(MessageInfo.serializer(), f.readText()) }.getOrNull()
    }

    private fun file(messageId: String) = File(dir, messageId.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".json")
}
