package com.hermes.agent.data.presence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HaPresenceInputTest {

    // Synthetic ids and names only; nothing here is a real webhook, host or tailnet.
    private val id = "AbC_123-xyz"

    @Test
    fun `a full URL yields its id`() {
        assertEquals(id, HaPresenceInput.extractWebhookId("http://anything.example/api/webhook/$id"))
        assertEquals(id, HaPresenceInput.extractWebhookId("https://ha.example.ts.net:8123/api/webhook/$id"))
        assertEquals(id, HaPresenceInput.extractWebhookId("http://192.0.2.7:8123/api/webhook/$id"))
    }

    @Test
    fun `a trailing slash, query or fragment is dropped`() {
        assertEquals(id, HaPresenceInput.extractWebhookId("http://h.example/api/webhook/$id/"))
        assertEquals(id, HaPresenceInput.extractWebhookId("http://h.example/api/webhook/$id?x=1"))
        assertEquals(id, HaPresenceInput.extractWebhookId("http://h.example/api/webhook/$id#frag"))
    }

    @Test
    fun `a bare id is accepted as is`() {
        assertEquals(id, HaPresenceInput.extractWebhookId(id))
    }

    @Test
    fun `surrounding whitespace is trimmed`() {
        assertEquals(id, HaPresenceInput.extractWebhookId("  $id \n"))
        assertEquals(id, HaPresenceInput.extractWebhookId("\thttp://h.example/api/webhook/$id/  "))
    }

    @Test
    fun `junk is refused`() {
        assertNull(HaPresenceInput.extractWebhookId(null))
        assertNull(HaPresenceInput.extractWebhookId(""))
        assertNull(HaPresenceInput.extractWebhookId("   "))
        assertNull(HaPresenceInput.extractWebhookId("http://h.example/api/webhook/"))
        assertNull(HaPresenceInput.extractWebhookId("http://h.example/api/webhook//"))
        assertNull(HaPresenceInput.extractWebhookId("http://h.example/somewhere/else"))
        assertNull(HaPresenceInput.extractWebhookId("two words"))
        assertNull(HaPresenceInput.extractWebhookId("id with space/api/webhook/$id"))
        assertNull(HaPresenceInput.extractWebhookId("a/b"))
        assertNull(HaPresenceInput.extractWebhookId("bad!chars"))
        assertNull(HaPresenceInput.extractWebhookId("x".repeat(129)))
    }

    @Test
    fun `the webhook URL is built from the tailnet name, port and id`() {
        assertEquals(
            "http://homeassistant.example.ts.net:8123/api/webhook/$id",
            HaPresenceInput.webhookUrl("homeassistant.example.ts.net", 8123, id),
        )
        assertEquals(
            "http://ha.example.ts.net:9000/api/states/input_boolean.demo",
            HaPresenceInput.stateUrl("ha.example.ts.net", 9000, "input_boolean.demo"),
        )
    }

    @Test
    fun `host and port parsing`() {
        assertEquals(HostPort("192.0.2.7", 8123), HaPresenceInput.parseHostPort("192.0.2.7:8123"))
        assertEquals(HostPort("192.0.2.7", 8123), HaPresenceInput.parseHostPort(" http://192.0.2.7:8123/ "))
        assertEquals(HostPort("ha.example", 80), HaPresenceInput.parseHostPort("HA.example:80"))
        assertNull(HaPresenceInput.parseHostPort("192.0.2.7"))
        assertNull(HaPresenceInput.parseHostPort("192.0.2.7:0"))
        assertNull(HaPresenceInput.parseHostPort("192.0.2.7:70000"))
        assertNull(HaPresenceInput.parseHostPort("192.0.2.7:abc"))
        assertNull(HaPresenceInput.parseHostPort("bad host:80"))
        assertNull(HaPresenceInput.parseHostPort(""))
        assertNull(HaPresenceInput.parseHostPort(null))
    }

    @Test
    fun `tailnet name, port and entity normalisation`() {
        assertEquals("ha.example.ts.net", HaPresenceInput.normalizeHost("  http://HA.example.ts.net:8123/x "))
        assertEquals("ha.example.ts.net", HaPresenceInput.normalizeHost("ha.example.ts.net."))
        assertEquals("", HaPresenceInput.normalizeHost("not a host"))
        assertEquals(8123, HaPresenceInput.normalizePort(" 8123 "))
        assertNull(HaPresenceInput.normalizePort("0"))
        assertNull(HaPresenceInput.normalizePort("x"))
        assertEquals("input_boolean.demo", HaPresenceInput.normalizeEntity(" Input_Boolean.Demo "))
        assertEquals("", HaPresenceInput.normalizeEntity("  "))
        assertNull(HaPresenceInput.normalizeEntity("nodot"))
        assertNull(HaPresenceInput.normalizeEntity("a b.c"))
    }
}
