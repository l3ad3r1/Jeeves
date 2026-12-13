package com.hermes.agent.data.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HaRulesTest {
    // ---- ask before switching off ----

    @Test
    fun `the socket that powers Home Assistant asks, by friendly name`() {
        assertTrue(HaSafety.needsConfirmOff("switch.strip_socket_2", "Channel 2 Home Assistant Brains", emptySet()))
    }

    @Test
    fun `each protected word asks`() {
        assertTrue(HaSafety.needsConfirmOff("switch.s1", "Brains", emptySet()))
        assertTrue(HaSafety.needsConfirmOff("switch.s2", "Main Router", emptySet()))
        assertTrue(HaSafety.needsConfirmOff("switch.s3", "Interloper power", emptySet()))
        assertTrue(HaSafety.needsConfirmOff("switch.s4", "Raspberry Pi", emptySet()))
        assertTrue(HaSafety.needsConfirmOff("switch.s5", "Home Assistant", emptySet()))
        // The router hub's UPS outlet under its cloud name.
        assertTrue(HaSafety.needsConfirmOff("switch.wipro_smart_extension_socket_3", "Channel 3 UPS", emptySet()))
    }

    @Test
    fun `ups is a whole word, not part of one`() {
        assertFalse(HaSafety.needsConfirmOff("switch.x", "Upstairs lamp", emptySet()))
        assertFalse(HaSafety.needsConfirmOff("switch.x", "Cups warmer", emptySet()))
    }

    @Test
    fun `an entity id alone can trigger it`() {
        assertTrue(HaSafety.needsConfirmOff("switch.home_assistant_power", "Socket", emptySet()))
        assertTrue(HaSafety.needsConfirmOff("switch.upstairs_router", null, emptySet()))
    }

    @Test
    fun `matching is on whole words, case-insensitive`() {
        assertTrue(HaSafety.needsConfirmOff("switch.x", "PI", emptySet()))
        assertTrue(HaSafety.needsConfirmOff("switch.x", "home-assistant box", emptySet()))
        // "pi" must not fire inside other words, nor the phrase across two unrelated names.
        assertFalse(HaSafety.needsConfirmOff("switch.x", "Spider lamp", emptySet()))
        assertFalse(HaSafety.needsConfirmOff("switch.x", "Pipe heater", emptySet()))
        assertFalse(HaSafety.needsConfirmOff("switch.x", "Projector", emptySet()))
        assertFalse(HaSafety.needsConfirmOff("switch.x", "Smart Extension Socket", emptySet()))
        assertFalse(HaSafety.needsConfirmOff("switch.x", "Home lamp", emptySet()))
        assertFalse(HaSafety.matchesProtectedWords("switch.home_fan", "Assistant fan"))
    }

    @Test
    fun `the built-in words guard switches only`() {
        assertFalse(HaSafety.needsConfirmOff("light.router_glow", "Router glow", emptySet()))
        assertFalse(HaSafety.needsConfirmOff("script.router_reboot", "Router reboot", emptySet()))
    }

    @Test
    fun `the user can add any switch, light or input_boolean`() {
        val ask = setOf("switch.fridge", "light.hall", "input_boolean.guest_mode")
        assertTrue(HaSafety.needsConfirmOff("switch.fridge", "Fridge", ask))
        assertTrue(HaSafety.needsConfirmOff("light.hall", "Hall", ask))
        assertTrue(HaSafety.needsConfirmOff("input_boolean.guest_mode", "Guest mode", ask))
        assertFalse(HaSafety.needsConfirmOff("switch.heater", "Heater", ask))
    }

    @Test
    fun `only some domains can be added by the user`() {
        assertTrue(HaSafety.isGuardable("switch.a"))
        assertTrue(HaSafety.isGuardable("light.a"))
        assertTrue(HaSafety.isGuardable("input_boolean.a"))
        assertFalse(HaSafety.isGuardable("script.a"))
        assertFalse(HaSafety.isGuardable("sensor.a"))
    }

    // ---- name cleanup ----

    @Test
    fun `the device name is not repeated`() {
        assertEquals("Power", HaNames.clean("Main 1 Power", "Den", "Main 1"))
    }

    @Test
    fun `the area name is not repeated`() {
        assertEquals("Lamp", HaNames.clean("Den Lamp", "Den", null))
        assertEquals("Lamp", HaNames.clean("den - lamp", "Den", null))
    }

    @Test
    fun `area then device are both stripped when both lead the name`() {
        assertEquals("Power", HaNames.clean("Den Meter Power", "Den", "Meter"))
    }

    @Test
    fun `a prefix is stripped once, not repeatedly`() {
        assertEquals("Backup Manager state", HaNames.clean("Backup Backup Manager state", null, "Backup"))
    }

    @Test
    fun `a name that is only the prefix is kept`() {
        assertEquals("Den", HaNames.clean("Den", "Den", null))
        assertEquals("Meter", HaNames.clean("Meter", null, "Meter"))
    }

    @Test
    fun `whole words only`() {
        assertEquals("Main 10 Power", HaNames.clean("Main 10 Power", null, "Main 1"))
        assertEquals("Denim lamp", HaNames.clean("Denim lamp", "Den", null))
    }

    @Test
    fun `prefixes in the middle are left alone`() {
        assertEquals("Hall Den lamp", HaNames.clean("Hall Den lamp", "Den", null))
    }

    @Test
    fun `nothing to strip changes nothing`() {
        assertEquals("Projector", HaNames.clean("Projector", "Den", "Strip"))
        assertEquals("Projector", HaNames.clean("  Projector ", null, null))
    }
}
