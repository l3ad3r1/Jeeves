package com.hermes.agent.data.life

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LifeTokenRoutingTest {
    @Test fun `only listing pending and deciding need the admin token`() {
        assertTrue(lifeNeedsAdmin("GET", "/memory/pending"))
        for (p in listOf("/memory/approve", "/memory/reject", "/memory/delete")) assertTrue(p, lifeNeedsAdmin("POST", p))
        for ((m, p) in listOf("GET" to "/memory", "POST" to "/memory/propose", "POST" to "/route", "GET" to "/memory/pending/count"))
            assertFalse("$m $p", lifeNeedsAdmin(m, p))
    }

    @Test fun `everyday calls use the agent token and never the admin one when both are saved`() {
        assertEquals("AGENT", lifeTokenFor("GET", "/memory/pending/count", admin = "ADMIN", agent = "AGENT"))
        assertEquals("AGENT", lifeTokenFor("POST", "/memory/propose", admin = "ADMIN", agent = "AGENT"))
        assertEquals("ADMIN", lifeTokenFor("POST", "/memory/approve", admin = "ADMIN", agent = "AGENT"))
        assertEquals("ADMIN", lifeTokenFor("GET", "/memory/pending", admin = "ADMIN", agent = "AGENT"))
    }

    @Test fun `an older setup with only the admin token keeps working`() {
        assertEquals("ADMIN", lifeTokenFor("GET", "/memory", admin = "ADMIN", agent = ""))
    }

    @Test fun `an admin-only call without an admin token is not sent with the agent token`() {
        assertNull(lifeTokenFor("POST", "/memory/approve", admin = "", agent = "AGENT"))
        assertNull(lifeTokenFor("GET", "/memory", admin = "", agent = ""))
    }
}
