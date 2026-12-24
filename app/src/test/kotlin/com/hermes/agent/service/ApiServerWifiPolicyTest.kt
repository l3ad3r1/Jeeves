package com.hermes.agent.service

import com.hermes.agent.data.hamobile.HaWifiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiServerWifiPolicyTest {
    private val home = setOf("HomeNet")
    private val atHome = HaWifiState.connected("\"HomeNet\"")
    private val elsewhere = HaWifiState.connected("CafeGuest")

    @Test fun `runs on any wifi when no home names are saved`() =
        assertTrue(apiServerWanted(true, elsewhere, emptySet()))

    @Test fun `runs on a saved home network`() = assertTrue(apiServerWanted(true, atHome, home))

    @Test fun `stops on another wifi when home names are saved`() =
        assertFalse(apiServerWanted(true, elsewhere, home))

    @Test fun `an unreadable network name is not home`() =
        assertFalse(apiServerWanted(true, HaWifiState.connected("<unknown ssid>"), home))

    @Test fun `stops on mobile data`() = assertFalse(apiServerWanted(true, HaWifiState.DISCONNECTED, home))

    @Test fun `stays off when switched off`() = assertFalse(apiServerWanted(false, atHome, home))

    @Test fun `parses comma separated names`() =
        assertEquals(setOf("HomeNet", "Flat 5G"), ApiHomeNetworks.parse(" HomeNet , ,Flat 5G"))
}
