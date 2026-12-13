package com.hermes.agent.data.agent

import android.content.Context
import com.hermes.agent.data.llm.ProfileCloudProviderFactory
import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.domain.llm.LlmProvider
import com.hermes.agent.domain.llm.LlmResponse
import com.hermes.agent.domain.llm.LlmStreamChunk
import com.hermes.agent.domain.llm.LlmToolResponse
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.domain.tool.ToolDescriptor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How fast each provider really answers: a running average of model-round times per provider name,
 * kept across restarts. Measured on the tablet: the op8 relay took 15-108 s a round, NVIDIA NIM 2-3 s,
 * while the router ranks by static profile scores and cannot know that.
 */
@Singleton
class ProviderLatency @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("provider_latency", Context.MODE_PRIVATE)

    /** Average round time in ms for [providerName], or null if it has never answered. */
    fun averageMs(providerName: String): Long? =
        prefs.getLong(providerName, -1L).takeIf { it >= 0 }

    fun record(providerName: String, ms: Long) {
        if (providerName.isBlank() || ms <= 0) return
        val old = averageMs(providerName)
        // Exponential average: recent rounds count most, one outlier does not decide it.
        val updated = if (old == null) ms else ((old * 2 + ms) / 3)
        prefs.edit().putLong(providerName, updated).apply()
    }
}

/**
 * For a voice turn: a configured cloud profile that has proven clearly faster than the provider the
 * router picked, tried first, with the router's pick as the fallback. Null keeps the router's pick.
 */
@Singleton
class VoiceProviderChooser @Inject constructor(
    private val settings: SettingsRepository,
    private val factory: ProfileCloudProviderFactory,
    private val latency: ProviderLatency,
) {
    /**
     * A configured profile proven quick in absolute terms (at most [FAST_ENOUGH_MS] a round), so a
     * voice turn can skip the router's pick (~1.2 s on the tablet, only to be overridden here).
     * [routed] is asked only if that profile fails. Null: route as usual and use [choose].
     */
    suspend fun fastEnough(routed: suspend () -> LlmProvider): LlmProvider? {
        val fastest = settings.current().cloudProviderProfiles
            .filter { it.enabled && it.hasCredentials }
            .mapNotNull { p -> latency.averageMs(p.name)?.let { p to it } }
            .minByOrNull { it.second }
            ?.takeIf { it.second <= FAST_ENOUGH_MS }
            ?: return null
        JeevesTiming.log("voice turn: ${fastest.first.name} (~${fastest.second} ms a round), router pick skipped")
        return PreferredProvider(factory.create(fastest.first), routed)
    }

    suspend fun choose(routed: LlmProvider): LlmProvider? {
        val routedMs = latency.averageMs(routed.name) ?: return null
        val usable = settings.current().cloudProviderProfiles
            .filter { it.enabled && it.hasCredentials && it.name != routed.name }
        val fastest = usable
            .mapNotNull { p -> latency.averageMs(p.name)?.let { p to it } }
            .minByOrNull { it.second }
        if (fastest != null && fastest.second <= routedMs * FASTER_BY) {
            JeevesTiming.log("voice turn: ${fastest.first.name} (~${fastest.second} ms a round) over ${routed.name} (~$routedMs ms)")
            return PreferredProvider(factory.create(fastest.first)) { routed }
        }
        // The routed provider has proven slow and another one has never been timed: try it once, so
        // a faster provider can be found at all (otherwise only the routed one ever gets measured).
        if (routedMs >= SLOW_MS) {
            val untried = usable.firstOrNull { latency.averageMs(it.name) == null } ?: return null
            JeevesTiming.log("voice turn: trying untimed ${untried.name}, ${routed.name} averages ~$routedMs ms")
            return PreferredProvider(factory.create(untried)) { routed }
        }
        return null
    }

    companion object {
        /** Only switch for a clear win: at least 40% faster. */
        const val FASTER_BY = 0.6

        /** A routed provider this slow (ms a round) makes a voice turn try an untimed one. */
        const val SLOW_MS = 10_000L

        /** A profile this quick (ms a round) is taken for a voice turn without asking the router. */
        const val FAST_ENOUGH_MS = 8_000L
    }
}

/**
 * A voice turn that offers tools: the on-device tool caller first, then [rest] (whatever voice would
 * otherwise use). The voice choice above replaces the router's chain, and that chain was the only
 * place the tool caller was put in front, so spoken device commands never reached it, though a warm
 * call (0.3-0.8 s on the S24U) is the quickest answer a spoken turn can get. The tool caller either
 * returns a call or abstains in a fraction of a second; an abstain falls through to [rest] unchanged.
 * It never answers chat ([complete], [stream]), and after its call has run it abstains, so the next
 * round (the spoken reply) is [rest]'s.
 */
internal class ToolCallerFirst(
    private val toolCaller: LlmProvider,
    private val rest: LlmProvider,
) : LlmProvider {
    @Volatile private var used: LlmProvider? = null
    override val name: String get() = (used ?: toolCaller).name
    override val isOnDevice: Boolean get() = (used ?: toolCaller).isOnDevice
    override val model: String get() = (used ?: toolCaller).model

    /** The tool caller's call, or null when it abstained or failed (cancellation still propagates). */
    private suspend fun tryToolCaller(messages: List<LlmMessage>, tools: List<ToolDescriptor>): LlmToolResponse? = try {
        toolCaller.completeWithTools(messages, tools).also { used = toolCaller }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    override suspend fun complete(messages: List<LlmMessage>): LlmResponse {
        used = rest
        return rest.complete(messages)
    }

    override fun stream(messages: List<LlmMessage>): Flow<LlmStreamChunk> {
        used = rest
        return rest.stream(messages)
    }

    override suspend fun completeWithTools(messages: List<LlmMessage>, tools: List<ToolDescriptor>): LlmToolResponse =
        tryToolCaller(messages, tools) ?: run {
            used = rest
            rest.completeWithTools(messages, tools)
        }

    override fun streamWithTools(messages: List<LlmMessage>, tools: List<ToolDescriptor>): Flow<LlmStreamChunk> = flow {
        val call = tryToolCaller(messages, tools)
        if (call != null && call.toolCalls.isNotEmpty()) {
            call.toolCalls.forEach { emit(LlmStreamChunk.ToolCallDelta(it)) }
            emit(LlmStreamChunk.Done)
        } else {
            used = rest
            emitAll(rest.streamWithTools(messages, tools))
        }
    }

    override suspend fun isAvailable(): Boolean = rest.isAvailable()
}

/** [first], and the [fallback] (resolved only when needed) if [first] fails outright (not cancelled). */
internal class PreferredProvider(
    private val first: LlmProvider,
    private val fallback: suspend () -> LlmProvider,
) : LlmProvider {
    constructor(first: LlmProvider, fallback: LlmProvider) : this(first, { fallback })

    @Volatile private var used: LlmProvider? = null
    override val name: String get() = (used ?: first).name
    override val isOnDevice: Boolean get() = (used ?: first).isOnDevice
    override val model: String get() = (used ?: first).model

    private suspend fun <T> attempt(block: suspend (LlmProvider) -> T): T = try {
        block(first)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val other = fallback()
        JeevesTiming.log("voice provider ${first.name} failed (${e.message}); falling back to ${other.name}")
        used = other
        block(other)
    }

    override suspend fun complete(messages: List<LlmMessage>): LlmResponse = attempt { it.complete(messages) }
    override suspend fun completeWithTools(messages: List<LlmMessage>, tools: List<ToolDescriptor>): LlmToolResponse =
        attempt { it.completeWithTools(messages, tools) }
    override fun stream(messages: List<LlmMessage>): Flow<LlmStreamChunk> = first.stream(messages)
    override fun streamWithTools(messages: List<LlmMessage>, tools: List<ToolDescriptor>): Flow<LlmStreamChunk> =
        first.streamWithTools(messages, tools)
    override suspend fun isAvailable(): Boolean = first.isAvailable() || fallback().isAvailable()
}

/**
 * A voice chat is running: background model calls (after-turn learning, summaries) wait until it ends,
 * so on a provider that takes one request at a time (the op8 relay) they never queue ahead of the
 * user's next question.
 *
 * Counted, not a flag: Talk mode and the voice bench can each hold it, and with one shared flag the
 * first to finish released the hold while the other still ran (seen on the S24U: learning calls ran
 * mid-bench once a voice chat closed). Each holder [open]s its own [Hold] and closes that; closing
 * twice is harmless.
 */
object VoiceSession {
    private val holds = java.util.concurrent.atomic.AtomicInteger(0)

    val active: Boolean get() = holds.get() > 0

    class Hold internal constructor() : AutoCloseable {
        private val open = java.util.concurrent.atomic.AtomicBoolean(true)
        override fun close() {
            if (open.compareAndSet(true, false)) holds.decrementAndGet()
        }
    }

    fun open(): Hold {
        holds.incrementAndGet()
        return Hold()
    }

    /** Suspends while a voice chat runs, at most [maxWaitMs], then returns. */
    suspend fun awaitIdle(maxWaitMs: Long = 10 * 60_000L) {
        var waited = 0L
        while (active && waited < maxWaitMs) {
            delay(1_000)
            waited += 1_000
        }
    }
}
