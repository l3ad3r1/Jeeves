package com.hermes.agent.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelayPairingTest {

    @Test
    fun `a relay pairing code gives its address and token`() {
        val code = RelayPairing.parse("hermesrelay://pair?url=http%3A%2F%2F100.1.2.3%3A8643%2Fv1&token=abc%2B1%2F2%3D")!!
        assertEquals("http://100.1.2.3:8643/v1", code.baseUrl)
        assertEquals("abc+1/2=", code.token)
    }

    @Test
    fun `anything else is refused rather than half applied`() {
        assertNull(RelayPairing.parse("https://example.com/?url=http://x:1/v1&token=t"))
        assertNull(RelayPairing.parse("hermesrelay://pair?url=http%3A%2F%2Fx%3A1%2Fv1"))
        assertNull(RelayPairing.parse("hermesrelay://pair?url=file%3A%2F%2F%2Fsdcard&token=t"))
        assertNull(RelayPairing.parse("hermesrelay://pair?url=javascript%3Aalert(1)&token=t"))
        assertNull(RelayPairing.parse("hermesrelay://pair?url=http%3A%2F%2Fx%3A1%2Fv1&token=two+words"))
        assertNull(RelayPairing.parse("hermesrelay://pair?url=http%3A%2F%2Fx%3A1%2Fv1&token=" + "a".repeat(RelayPairing.MAX_TOKEN + 1)))
        assertNull(RelayPairing.parse("not a uri at all"))
    }
}
