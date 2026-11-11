package com.hermes.agent.ui.dashboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HaOriginTest {

    @Test
    fun `same origin matches including default ports and host case`() {
        assertTrue(isHaOrigin("http://ha.local:8123", "http://ha.local:8123/lovelace/0"))
        assertTrue(isHaOrigin("http://ha.local:8123", "http://HA.local:8123/"))
        assertTrue(isHaOrigin("http://ha.local", "http://ha.local:80/x"))
        assertTrue(isHaOrigin("https://ha.example.com", "https://ha.example.com:443/"))
        assertTrue(isHaOrigin("https://ha.example.com", "https://ha.example.com"))
    }

    @Test
    fun `suffix hosts and longer ports are rejected`() {
        assertFalse(isHaOrigin("http://ha.local:8123", "http://ha.local:8123.evil.example/"))
        assertFalse(isHaOrigin("http://ha.local:8123", "http://ha.local:81234/"))
        assertFalse(isHaOrigin("http://homeassistant.local", "http://homeassistant.local.evil.example/"))
        assertFalse(isHaOrigin("http://ha.local", "http://ha.local@evil.example/"))
        assertFalse(isHaOrigin("http://ha.local", "http://evil.example/http://ha.local/"))
    }

    @Test
    fun `different scheme or port is rejected`() {
        assertFalse(isHaOrigin("http://ha.local:8123", "https://ha.local:8123/"))
        assertFalse(isHaOrigin("http://ha.local:8123", "http://ha.local/"))
        assertFalse(isHaOrigin("https://ha.example.com", "http://ha.example.com:443/"))
    }

    @Test
    fun `base path must be a prefix on a segment boundary`() {
        assertTrue(isHaOrigin("http://ha.local/ha", "http://ha.local/ha"))
        assertTrue(isHaOrigin("http://ha.local/ha/", "http://ha.local/ha/lovelace"))
        assertFalse(isHaOrigin("http://ha.local/ha", "http://ha.local/hacked"))
        assertFalse(isHaOrigin("http://ha.local/ha", "http://ha.local/"))
    }

    @Test
    fun `junk is rejected`() {
        assertFalse(isHaOrigin("http://ha.local", null))
        assertFalse(isHaOrigin("http://ha.local", ""))
        assertFalse(isHaOrigin("http://ha.local", "about:blank"))
        assertFalse(isHaOrigin("http://ha.local", "javascript:alert(1)"))
        assertFalse(isHaOrigin("", "http://ha.local/"))
        assertFalse(isHaOrigin("not a url", "not a url"))
        assertFalse(isHaOrigin("ftp://ha.local", "ftp://ha.local/"))
    }
}
