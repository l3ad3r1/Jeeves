package com.hermes.agent.ui.settings

import com.hermes.agent.data.remote.TailnetNode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HaTestClientTest {
    private fun tailnet(running: Boolean) = mockk<TailnetNode>().also {
        every { it.wrap(any()) } answers { firstArg() }
        coEvery { it.awaitRunning(any()) } returns running
    }

    @Test
    fun `tailnet host waits for the node and routes through it`() = runTest {
        val t = tailnet(true)
        val r = homeAssistantTestClient("http://op8-server.tail7dc9bd.ts.net:8123", t)
        assertNotNull(r.client)
        assertEquals(5_000, r.client!!.connectTimeoutMillis)
        coVerify(exactly = 1) { t.awaitRunning(HA_TEST_TAILNET_WAIT_MS) }
        coVerify(exactly = 1) { t.wrap(any()) }
    }

    @Test
    fun `tailnet host with the node down returns the clear message and no client`() = runTest {
        val r = homeAssistantTestClient("http://100.101.102.103:8123", tailnet(false))
        assertNull(r.client)
        assertEquals(HA_TEST_TAILNET_NOT_RUNNING, r.error)
    }

    @Test
    fun `other hosts never touch the node`() = runTest {
        val t = mockk<TailnetNode>()
        val r = homeAssistantTestClient("http://homeassistant.local:8123", t)
        assertNotNull(r.client)
        assertEquals(5_000, r.client!!.readTimeoutMillis)
        coVerify(exactly = 0) { t.awaitRunning(any()) }
        coVerify(exactly = 0) { t.wrap(any<OkHttpClient>()) }
    }
}
