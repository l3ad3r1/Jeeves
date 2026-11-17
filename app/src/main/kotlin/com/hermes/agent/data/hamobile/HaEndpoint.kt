package com.hermes.agent.data.hamobile

import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.ui.dashboard.haForwardTarget
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/** Where to open a Home Assistant WebSocket, and how to let go of it afterwards. */
class HaEndpointLease internal constructor(
    /** `ws://…/api/websocket`, through a loopback forward when the host is on the tailnet. */
    val wsUrl: String,
    private val token: String,
    private val onRelease: () -> Unit,
) {
    /** The long-lived token. Never log it; it is only for the auth frame. */
    internal fun token(): String = token

    /** Gives back the tailnet forward (if any). Safe to call twice. */
    fun release() = onRelease()

    override fun toString() = "HaEndpointLease(wsUrl=$wsUrl)"
}

/** Why no endpoint could be opened. [fatal]: retrying cannot help until the user changes something. */
data class HaEndpointFailure(val reason: String, val fatal: Boolean)

/**
 * Turns the saved Home Assistant URL + token into a WebSocket address: a plain-HTTP tailnet host is
 * reached through a loopback forward in the embedded node (OkHttp cannot open a WebSocket through
 * the node's HTTP proxy), anything else is used as saved. Shared by the push channel and the native
 * dashboard so both connect the same way; each passes its own `owner`, so the forward they share is
 * closed only when both are done with it (see [TailnetNode.acquireForward]).
 */
@Singleton
class HaEndpoint @Inject constructor(
    private val settings: SettingsRepository,
    private val tailnet: TailnetNode,
) {
    /** True when the saved address is a plain-HTTP tailnet host, i.e. [resolve] goes through the node. */
    suspend fun viaTailnet(): Boolean =
        HaMobileUrls.base(settings.current().homeAssistantUrl)?.let { haForwardTarget(it) } != null

    suspend fun resolve(owner: Any, forwardWaitMs: Long = FORWARD_WAIT_MS): Result<HaEndpointLease> {
        val s = settings.current()
        val base = HaMobileUrls.base(s.homeAssistantUrl)
            ?: return fail("the Home Assistant URL is not set", fatal = true)
        val token = s.homeAssistantToken.trim()
        if (token.isEmpty()) return fail("no Home Assistant access token saved", fatal = true)
        val target = haForwardTarget(base)
        if (target == null) {
            return Result.success(HaEndpointLease(HaMobileUrls.websocket(base), token) {})
        }
        val addr = tailnet.acquireForward(target, owner, forwardWaitMs)
            ?: return fail("tailnet node is not running", fatal = false)
        return Result.success(
            HaEndpointLease(HaMobileUrls.websocketViaForward(addr), token) { tailnet.releaseForward(target, owner) },
        )
    }

    private fun fail(reason: String, fatal: Boolean): Result<HaEndpointLease> =
        Result.failure(HaEndpointException(HaEndpointFailure(reason, fatal)))

    private companion object {
        const val FORWARD_WAIT_MS = 20_000L
    }
}

class HaEndpointException(val failure: HaEndpointFailure) : Exception(failure.reason)

/** The two frames every Home Assistant WebSocket conversation starts with. */
object HaWsFrames {
    fun auth(token: String): String = buildJsonObject {
        put("type", "auth"); put("access_token", token)
    }.toString()
}
