package com.hermes.agent.data.presence

import com.hermes.agent.data.settings.SecretCipher
import java.io.IOException

/** A cipher that visibly changes what it seals, so a test can tell sealed from plain. */
class ReversingCipher : SecretCipher {
    override fun encrypt(plaintext: String) = "sealed:" + plaintext.reversed()
    override fun decrypt(stored: String) = stored.removePrefix("sealed:").reversed()
}

/** Fake tailnet/connectivity: a flag each, and a record of how it was asked. */
class FakeLink(var online: Boolean = true, var tailnetUp: Boolean = true) : HaPresenceLink {
    var awaitCalls = 0
    override fun online() = online
    override suspend fun awaitTailnet(timeoutMs: Long): Boolean {
        awaitCalls++
        return tailnetUp
    }
}

/**
 * Fake HTTP. [postReply] answers the webhook; [states] are the successive answers to the entity
 * read-back (the last one repeats). [failWith] makes every call throw, with a message that
 * deliberately contains whatever the caller put in the URL, to prove nothing echoes it.
 */
class FakeHttp(
    var postReply: HttpReply = HttpReply(200, ""),
    var states: List<HttpReply> = listOf(HttpReply(200, """{"state":"on"}""")),
    var failWith: ((url: String) -> Throwable)? = null,
) : HaPresenceHttp {
    val posts = mutableListOf<String>()
    val gets = mutableListOf<Pair<String, String?>>()

    override suspend fun postEmpty(url: String): HttpReply {
        posts += url
        failWith?.let { throw it(url) }
        return postReply
    }

    override suspend fun get(url: String, bearer: String?): HttpReply {
        gets += url to bearer
        failWith?.let { throw it(url) }
        return states[minOf(gets.size - 1, states.size - 1)]
    }
}

fun stateBody(state: String) = HttpReply(200, """{"entity_id":"input_boolean.demo","state":"$state","attributes":{}}""")
