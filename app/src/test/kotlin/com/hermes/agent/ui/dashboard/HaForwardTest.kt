package com.hermes.agent.ui.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HaForwardTest {

    @Test
    fun `plain-http tailnet urls are forwarded to host and port`() {
        assertEquals("op8-server.tail7dc9bd.ts.net:8123", haForwardTarget("http://op8-server.tail7dc9bd.ts.net:8123"))
        assertEquals("op8-server.tail7dc9bd.ts.net:8123", haForwardTarget(" http://OP8-Server.tail7dc9bd.ts.net:8123/ "))
        assertEquals("100.101.102.103:8123", haForwardTarget("http://100.101.102.103:8123/lovelace/0"))
        assertEquals("ha.tail1.ts.net:80", haForwardTarget("http://ha.tail1.ts.net"))
    }

    @Test
    fun `everything else is loaded directly`() {
        assertNull(haForwardTarget("https://ha.tail1.ts.net")) // loopback would break the certificate
        assertNull(haForwardTarget("http://homeassistant.local:8123"))
        assertNull(haForwardTarget("http://192.168.1.5:8123"))
        assertNull(haForwardTarget("http://100.200.1.1:8123")) // outside 100.64.0.0/10
        assertNull(haForwardTarget("http://evil.example/.ts.net"))
        assertNull(haForwardTarget("http://ha.ts.net.evil.example:8123"))
        assertNull(haForwardTarget(""))
        assertNull(haForwardTarget("not a url"))
    }

    @Test
    fun `loopback origin keeps path query and fragment`() {
        assertEquals("http://127.0.0.1:4242/", withLoopbackOrigin("http://ha.tail1.ts.net:8123", "127.0.0.1:4242"))
        assertEquals("http://127.0.0.1:4242/", withLoopbackOrigin("http://ha.tail1.ts.net:8123/", "127.0.0.1:4242"))
        assertEquals(
            "http://127.0.0.1:4242/lovelace/0?x=1#f",
            withLoopbackOrigin("http://ha.tail1.ts.net:8123/lovelace/0?x=1#f", "127.0.0.1:4242"),
        )
    }

    @Test
    fun `token is only handed to the loopback origin that was loaded`() {
        val loaded = "http://127.0.0.1:4242"
        assertEquals(true, isHaOrigin(loaded, "http://127.0.0.1:4242/lovelace/0"))
        assertEquals(false, isHaOrigin(loaded, "http://ha.tail1.ts.net:8123/"))
        assertEquals(false, isHaOrigin(loaded, "http://127.0.0.1:4243/"))
    }
}
