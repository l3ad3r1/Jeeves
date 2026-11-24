package com.hermes.agent.data.agent

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Lets a voice turn hear the agent think: [AgentLoopRunner] calls [onStep] at each tool step, before
 * the tools run, with the text the model wrote alongside its tool calls, its reasoning for the step,
 * and the tools it is calling. Talk mode installs it with `withContext(VoiceNarration { ... })` and
 * picks what (if anything) to say aloud (see `SpokenThought`). Same pattern as [VoiceTurn].
 *
 * The callback must return quickly: it runs inside the agent loop.
 */
class VoiceNarration(
    val onStep: (content: String, reasoning: String, tools: List<String>) -> Unit,
) : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<VoiceNarration>
}
