package com.hermes.agent.data.presence

/** A `host:port` the user typed, validated. */
data class HostPort(val host: String, val port: Int) {
    override fun toString(): String = "$host:$port"
}

/**
 * Parsing for the free-text Home Assistant presence settings. Pure, so it is unit-tested without a
 * device. Nothing in here knows any real address, name or id: those come from the user.
 */
object HaPresenceInput {
    const val DEFAULT_HA_PORT = 8123
    private const val WEBHOOK_SEGMENT = "/api/webhook/"
    private const val MAX_ID_LENGTH = 128
    private val ID = Regex("^[A-Za-z0-9_-]+$")
    private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?$")
    private val ENTITY = Regex("^[a-z_][a-z0-9_]*\\.[a-z0-9_]+$")

    /**
     * The webhook id from either a full URL (`http://<anything>/api/webhook/<id>`, with optional
     * trailing slash, query or fragment) or the bare id. Null for anything else, so the caller can
     * refuse it. The result is the only thing that is ever stored.
     */
    fun extractWebhookId(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val candidate = when {
            text.contains(WEBHOOK_SEGMENT) ->
                text.substringAfter(WEBHOOK_SEGMENT).substringBefore('/').substringBefore('?').substringBefore('#')
            text.contains('/') || text.contains(':') || text.contains('?') || text.contains('#') -> return null
            else -> text
        }
        return candidate.takeIf { it.length <= MAX_ID_LENGTH && ID.matches(it) }
    }

    /** `host:port`, tolerant of a pasted scheme or trailing path. Null if unusable (a port is required). */
    fun parseHostPort(raw: String?): HostPort? {
        val text = raw?.trim().orEmpty().substringAfter("://").substringBefore('/').substringBefore('?')
        if (!text.contains(':')) return null
        val host = text.substringBeforeLast(':')
        val port = text.substringAfterLast(':').toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return host.takeIf { HOST.matches(it) }?.let { HostPort(it.lowercase(), port) }
    }

    /** The MagicDNS host the tailnet proxy can reach, with any pasted scheme, port or path removed. */
    fun normalizeHost(raw: String?): String {
        val text = raw?.trim().orEmpty().substringAfter("://").substringBefore('/').substringBefore(':')
        return text.trimEnd('.').lowercase().takeIf { HOST.matches(it) }.orEmpty()
    }

    fun normalizePort(raw: String?): Int? = raw?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }

    /** `http://<host>:<port>/api/webhook/<id>`. */
    fun webhookUrl(host: String, port: Int, id: String): String = "http://$host:$port$WEBHOOK_SEGMENT$id"

    fun stateUrl(host: String, port: Int, entityId: String): String = "http://$host:$port/api/states/$entityId"

    /** An entity id such as `input_boolean.example`; blank is allowed (no read-back). Null if malformed. */
    fun normalizeEntity(raw: String?): String? {
        val text = raw?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return ""
        return text.takeIf { ENTITY.matches(it) }
    }
}
