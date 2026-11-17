package com.hermes.agent.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardLeasesTest {
    private val target = "ha.example.ts.net:8123"

    @Test
    fun `the forward stops only when the last owner lets go`() {
        val leases = ForwardLeases()
        val push = Any()
        val screen = Any()
        leases.acquire(target, push)
        leases.acquire(target, screen)

        // The screen leaving must not close the forward under the push socket.
        assertFalse(leases.release(target, screen))
        assertEquals(1, leases.ownerCount(target))
        assertTrue(leases.release(target, push))
        assertEquals(0, leases.ownerCount(target))
    }

    @Test
    fun `an owner that asks again many times is still one owner`() {
        val leases = ForwardLeases()
        val push = Any()
        repeat(5) { leases.acquire(target, push) } // the push loop re-requests on every attempt
        assertEquals(1, leases.ownerCount(target))
        assertTrue(leases.release(target, push))
    }

    @Test
    fun `releasing something never acquired changes nothing`() {
        val leases = ForwardLeases()
        val push = Any()
        leases.acquire(target, push)
        // A screen whose forward request failed still runs its dispose; that must not drop the push claim.
        assertFalse(leases.release(target, Any()))
        assertEquals(1, leases.ownerCount(target))
        assertFalse(leases.release("other.ts.net:80", push))
    }

    @Test
    fun `releasing twice does not report the last owner twice`() {
        val leases = ForwardLeases()
        val a = Any()
        leases.acquire(target, a)
        assertTrue(leases.release(target, a))
        assertFalse(leases.release(target, a))
    }

    @Test
    fun `owners are told apart by identity, not equality`() {
        val leases = ForwardLeases()
        val a = String(charArrayOf('x'))
        val b = String(charArrayOf('x'))
        leases.acquire(target, a)
        leases.acquire(target, b)
        assertEquals(2, leases.ownerCount(target))
    }

    @Test
    fun `clearing forgets everyone when the node stops`() {
        val leases = ForwardLeases()
        val a = Any()
        leases.acquire(target, a)
        leases.clear()
        assertEquals(0, leases.ownerCount(target))
        assertFalse(leases.release(target, a))
    }
}
