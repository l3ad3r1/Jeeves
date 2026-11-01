package com.hermes.agent.ui.chat

import com.hermes.agent.ui.chat.components.BrainLight
import org.junit.Assert.assertEquals
import org.junit.Test

class EffortBrainTest {

    @Test
    fun `each reasoning level lights the brain a step further`() {
        assertEquals(BrainLight.OFF, BrainLight.forEffort("minimal"))
        assertEquals(BrainLight.HALF, BrainLight.forEffort("low"))
        assertEquals(BrainLight.OUTLINE, BrainLight.forEffort("medium"))
        assertEquals(BrainLight.FULL, BrainLight.forEffort("High"))
        // An unknown or legacy value shows the default level rather than nothing.
        assertEquals(BrainLight.OUTLINE, BrainLight.forEffort("xhigh-unknown"))
    }
}
