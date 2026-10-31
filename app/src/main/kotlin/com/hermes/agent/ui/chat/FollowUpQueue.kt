package com.hermes.agent.ui.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** A message the user sent while Jeeves was still replying, waiting its turn. */
data class QueuedMessage(val id: String, val text: String)

/**
 * Messages sent while a reply is still streaming. They used to be dropped: the input bar cleared
 * the text and the view model ignored a send while busy, so the message was simply gone (L-007).
 * Now they wait here in order and go out one per finished turn.
 *
 * Stopping a reply, or a turn that fails, pauses the queue instead of running the next message
 * into the same problem; the user resumes it explicitly. Held in memory only, like the draft.
 */
class FollowUpQueue {
    private val _items = MutableStateFlow<List<QueuedMessage>>(emptyList())
    val items: StateFlow<List<QueuedMessage>> = _items.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    /** Queues [text]; blank text is ignored and returns null. */
    fun add(text: String): QueuedMessage? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val item = QueuedMessage(UUID.randomUUID().toString(), trimmed)
        _items.value = _items.value + item
        return item
    }

    fun remove(id: String) {
        _items.value = _items.value.filterNot { it.id == id }
        if (_items.value.isEmpty()) _paused.value = false
    }

    /** Hold the queue (the user stopped a reply). Nothing to hold means nothing to pause. */
    fun pause() {
        if (_items.value.isNotEmpty()) _paused.value = true
    }

    fun resume() {
        _paused.value = false
    }

    /**
     * A turn just ended. Returns the next message to send, or null when the queue is empty,
     * paused, or the turn [failed] (which pauses it).
     */
    fun onTurnEnded(failed: Boolean): QueuedMessage? {
        if (failed) {
            pause()
            return null
        }
        if (_paused.value) return null
        return takeNext()
    }

    /** Removes and returns the oldest queued message. */
    fun takeNext(): QueuedMessage? {
        val next = _items.value.firstOrNull() ?: return null
        _items.value = _items.value.drop(1)
        if (_items.value.isEmpty()) _paused.value = false
        return next
    }
}
