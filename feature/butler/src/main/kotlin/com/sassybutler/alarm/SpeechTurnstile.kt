package com.sassybutler.alarm

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lets one utterance play at a time, in the order they were asked for.
 *
 * Callers that arrive while another is playing wait their turn (the [Mutex] is fair), so the
 * sentence chunks of a streaming reply play one after another instead of on top of each other.
 * [interrupt] ends the one playing and also voids everyone still waiting: without that, pressing
 * stop would only skip to the next queued chunk.
 */
internal class SpeechTurnstile {
    private val lock = Mutex()
    private val generation = AtomicInteger(0)

    /** Runs [block] once it is this caller's turn, or returns [interrupted] if [interrupt] came first. */
    suspend fun <T> take(interrupted: T, block: suspend () -> T): T {
        // Taken before waiting: an interrupt that lands while queued voids this call.
        val mine = generation.get()
        return lock.withLock {
            if (generation.get() != mine) interrupted else block()
        }
    }

    /** Void every call that has not started yet. The caller stops the one playing. */
    fun interrupt() {
        generation.incrementAndGet()
    }
}
