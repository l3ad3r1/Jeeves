package com.hermes.agent.tool

import com.hermes.agent.domain.tool.DataEgress
import org.junit.Assert.assertTrue
import org.junit.Test

/** These tools return the owner's own data, so reading them must restrict what a turn may send out. */
class LifeToolsEgressTest {
    @Test
    fun `life tools count as private reads`() {
        for (name in listOf("agenda", "morning_brief", "home_status", "life_memory")) {
            assertTrue("$name is missing from DataEgress.PRIVATE_READS in the agent-core checkout", DataEgress.readsPrivate(name, emptyMap()))
        }
    }
}
