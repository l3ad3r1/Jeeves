package com.hermes.agent.data.remote

/**
 * Who is using each loopback forward the embedded tailnet node has opened.
 *
 * The node keeps one listener per "host:port" target and hands the same address to every caller,
 * so a screen that "released" the forward used to close it under the push socket (and the other way
 * round). Each user now registers as an owner; the forward is stopped only when the last owner
 * lets go. Owners are keyed by identity, not counted, because the push loop re-requests its forward
 * on every attempt and must not pile up references it can never drop.
 */
class ForwardLeases {
    private val owners = HashMap<String, MutableSet<Any>>()

    /** Registers [owner] for [target]; asking again for the same owner changes nothing. */
    @Synchronized
    fun acquire(target: String, owner: Any) {
        owners.getOrPut(target) { java.util.Collections.newSetFromMap(java.util.IdentityHashMap()) }.add(owner)
    }

    /**
     * Drops [owner]'s claim on [target]. True when that was the last claim, i.e. the caller should
     * now stop the forward. False when others still use it or [owner] never held it.
     */
    @Synchronized
    fun release(target: String, owner: Any): Boolean {
        val set = owners[target] ?: return false
        if (!set.remove(owner)) return false
        if (set.isNotEmpty()) return false
        owners.remove(target)
        return true
    }

    @Synchronized
    fun ownerCount(target: String): Int = owners[target]?.size ?: 0

    /** Forgets every claim: the node stopped, so every forward went with it. */
    @Synchronized
    fun clear() = owners.clear()
}
