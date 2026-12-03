package com.hermes.agent.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatAutoScrollTest {

    @Test
    fun `initial load jumps to bottom even when not near bottom`() {
        val action = nextAutoScrollAction(
            hasScrolledInitial = false,
            stickToBottom = true,
            searchOpen = false,
            itemCount = 25,
            isNearBottom = false,
            reduceMotion = false,
        )
        assertEquals(AutoScrollAction.JUMP, action)
    }

    @Test
    fun `after initial scroll, reading older messages is not yanked`() {
        val action = nextAutoScrollAction(
            hasScrolledInitial = true,
            stickToBottom = true,
            searchOpen = false,
            itemCount = 26,
            isNearBottom = false,
            reduceMotion = false,
        )
        assertEquals(AutoScrollAction.NONE, action)
    }

    @Test
    fun `after initial scroll, near bottom animates when stickToBottom is enabled`() {
        val action = nextAutoScrollAction(
            hasScrolledInitial = true,
            stickToBottom = true,
            searchOpen = false,
            itemCount = 26,
            isNearBottom = true,
            reduceMotion = false,
        )
        assertEquals(AutoScrollAction.ANIMATE, action)
    }

    @Test
    fun `searching suppresses auto scroll even on initial load`() {
        val action = nextAutoScrollAction(
            hasScrolledInitial = false,
            stickToBottom = true,
            searchOpen = true,
            itemCount = 25,
            isNearBottom = false,
            reduceMotion = false,
        )
        assertEquals(AutoScrollAction.NONE, action)
    }

    @Test
    fun `empty list never scrolls`() {
        val action = nextAutoScrollAction(
            hasScrolledInitial = false,
            stickToBottom = true,
            searchOpen = false,
            itemCount = 0,
            isNearBottom = false,
            reduceMotion = false,
        )
        assertEquals(AutoScrollAction.NONE, action)
    }
}
