package com.hermes.agent.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiServerWifiPolicyTest {
    @Test fun `runs on wifi when switched on`() = assertTrue(apiServerWanted(switchOn = true, onWifi = true))
    @Test fun `stops off wifi`() = assertFalse(apiServerWanted(switchOn = true, onWifi = false))
    @Test fun `stays off when switched off`() = assertFalse(apiServerWanted(switchOn = false, onWifi = true))
}
