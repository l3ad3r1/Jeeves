package com.hermes.agent.data.presence

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import javax.net.SocketFactory

class HaPresenceProbeTest {

    private val loopback = HostPort("127.0.0.1", 0)

    @Test
    fun `an open port is up`() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val probe = HaPresenceProbe({ SocketFactory.getDefault() })
            assertEquals(ProbeResult.Up, probe.check(loopback.copy(port = server.localPort)))
        }
    }

    @Test
    fun `a closed port is down`() = runBlocking {
        val closedPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val result = HaPresenceProbe({ SocketFactory.getDefault() }).check(loopback.copy(port = closedPort))
        assertTrue("expected Down, got $result", result is ProbeResult.Down)
    }

    @Test
    fun `no Wi-Fi network means down without opening a socket`() = runBlocking {
        var created = 0
        val probe = HaPresenceProbe({ null.also { created++ } })
        assertEquals(ProbeResult.Down("no Wi-Fi"), probe.check(loopback.copy(port = 1)))
        assertEquals(1, created)
    }

    @Test
    fun `the connect timeout is the short one and a timeout is down`() = runBlocking {
        val seenTimeouts = mutableListOf<Int>()
        val factory = object : SocketFactory() {
            override fun createSocket(): Socket = object : Socket() {
                override fun connect(endpoint: SocketAddress, timeout: Int) {
                    seenTimeouts += timeout
                    throw SocketTimeoutException("connect timed out")
                }
            }
            override fun createSocket(host: String?, port: Int): Socket = createSocket()
            override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int): Socket = createSocket()
            override fun createSocket(host: InetAddress?, port: Int): Socket = createSocket()
            override fun createSocket(address: InetAddress?, port: Int, local: InetAddress?, localPort: Int): Socket = createSocket()
        }
        val result = HaPresenceProbe({ factory }).check(HostPort("192.0.2.1", 8123))
        assertEquals(ProbeResult.Down("SocketTimeoutException"), result)
        assertEquals(listOf(HaPresenceProbe.TIMEOUT_MS), seenTimeouts)
        assertEquals(1_500, HaPresenceProbe.TIMEOUT_MS)
    }

    @Test
    fun `an unresolvable host is down not a crash`() = runBlocking {
        val result = HaPresenceProbe({ SocketFactory.getDefault() }).check(HostPort("no-such-host.invalid", 80))
        assertTrue(result is ProbeResult.Down)
    }

    @Test
    fun `the probe target is the address passed in`() = runBlocking {
        var target: InetSocketAddress? = null
        val factory = object : SocketFactory() {
            override fun createSocket(): Socket = object : Socket() {
                override fun connect(endpoint: SocketAddress, timeout: Int) { target = endpoint as InetSocketAddress }
            }
            override fun createSocket(host: String?, port: Int): Socket = createSocket()
            override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int): Socket = createSocket()
            override fun createSocket(host: InetAddress?, port: Int): Socket = createSocket()
            override fun createSocket(address: InetAddress?, port: Int, local: InetAddress?, localPort: Int): Socket = createSocket()
        }
        assertEquals(ProbeResult.Up, HaPresenceProbe({ factory }).check(HostPort("192.0.2.9", 4242)))
        assertEquals(4242, target?.port)
        assertEquals("192.0.2.9", target?.address?.hostAddress)
    }
}
