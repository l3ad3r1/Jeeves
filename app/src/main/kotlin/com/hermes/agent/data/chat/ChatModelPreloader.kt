package com.hermes.agent.data.chat

import com.hermes.agent.data.llm.LlmRouter
import com.hermes.agent.data.llm.LocalLlmManager
import com.hermes.agent.data.llm.RoutingContext
import com.hermes.agent.data.llm.RoutingDecision
import com.hermes.agent.domain.llm.LlmMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts loading the on-device chat model as a chat opens, so the first reply does not also wait
 * for it (about 6 s on the S24 Ultra). Only when the phone would be the one answering: with a
 * cloud model available, loading it would only cost memory.
 */
@Singleton
class ChatModelPreloader @Inject constructor(
    private val router: LlmRouter,
    private val localLlm: LocalLlmManager,
) {
    internal var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    /** Returns at once. The load carries on if the chat is closed: stopping it half way helps nobody. */
    @Synchronized
    fun preload() {
        if (running?.isActive == true) return
        running = scope.launch {
            runCatching {
                val decision = router.route(listOf(LlmMessage("user", "hi")), RoutingContext())
                if ((decision as? RoutingDecision.Ready)?.provider?.isOnDevice != true) return@runCatching
                val started = System.currentTimeMillis()
                if (localLlm.preloadChatModel()) {
                    Timber.tag("Preload").i("chat model ready after %d ms", System.currentTimeMillis() - started)
                }
            }.onFailure { Timber.tag("Preload").w(it, "chat model not preloaded") }
        }
    }
}
