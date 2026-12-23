package com.hermes.agent.tool

import com.hermes.agent.data.swarm.sameOrigin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A saved op8 token is kept only while the address still points at the same server. */
class TokenOriginTest {
    private val saved = "http://op8-server.tail7dc9bd.ts.net:9912"

    @Test
    fun `only the same scheme, host and port keep the token`() {
        assertTrue(sameOrigin(saved, "HTTP://OP8-server.tail7dc9bd.ts.net:9912/api"))
        assertTrue(sameOrigin("https://a.example", "https://a.example:443/"))
        for (other in listOf("http://evil.example:9912", "https://op8-server.tail7dc9bd.ts.net:9912",
            "http://op8-server.tail7dc9bd.ts.net:9911", "http://op8-server.tail7dc9bd.ts.net@evil.example:9912", "not a url")) {
            assertFalse(other, sameOrigin(saved, other))
        }
    }
}
