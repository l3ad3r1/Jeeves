package com.hermes.agent.data.swarm

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Whether two addresses are the same server: scheme, host and port. A saved token belongs to the server it was entered
 * for, so changing to any other one (or to something that is not a URL) must drop it.
 */
internal fun sameOrigin(a: String, b: String): Boolean {
    val x = a.toHttpUrlOrNull() ?: return a == b
    val y = b.toHttpUrlOrNull() ?: return false
    return x.scheme == y.scheme && x.host == y.host && x.port == y.port
}
