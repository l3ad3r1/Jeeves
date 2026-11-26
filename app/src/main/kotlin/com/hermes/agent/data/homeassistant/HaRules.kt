package com.hermes.agent.data.homeassistant

/**
 * "Ask before switching off": switching off the socket that powers Home Assistant (or the router,
 * the tailnet box...) cuts off the very thing the dashboard talks to, so such a switch asks first.
 * One rule, used by every path that can send a turn-off (tile tap, detail sheet), so none can skip it.
 */
object HaSafety {
    /**
     * Names that always ask, at the user's request: a switch whose friendly name or entity id has
     * one of these as a whole word (or word sequence) asks before turning off. Whole words, so "pi"
     * means a Raspberry Pi, not "Spider" or "Pipe".
     */
    // "ups": the strip's "Channel 3 UPS" socket is the router hub's UPS outlet under its cloud name
    // (the local integration calls the same outlet "...APC UPS (Legion, router hub)").
    val PROTECTED_WORDS: List<String> = listOf("home assistant", "brains", "router", "interloper", "pi", "ups")

    /** Domains whose turn-off is guarded by [PROTECTED_WORDS]. */
    private val GUARDED_DOMAINS = setOf("switch")

    /** Domains the user may add to the guard per entity from the detail sheet. */
    private val USER_GUARDABLE = setOf("switch", "light", "input_boolean")

    fun isGuardable(entityId: String): Boolean = entityId.substringBefore('.') in USER_GUARDABLE

    /** True when [entityId] / [friendlyName] contains a protected word sequence. */
    fun matchesProtectedWords(entityId: String, friendlyName: String?): Boolean {
        val tokens = tokens(friendlyName.orEmpty()) + "\u0000" + tokens(entityId.substringAfter('.'))
        return PROTECTED_WORDS.any { phrase -> containsSequence(tokens, tokens(phrase)) }
    }

    /**
     * Whether turning [entityId] OFF must be confirmed first: it is a switch matching
     * [PROTECTED_WORDS], or the user marked it in [userAsk].
     */
    fun needsConfirmOff(entityId: String, friendlyName: String?, userAsk: Set<String>): Boolean {
        if (entityId in userAsk) return true
        return entityId.substringBefore('.') in GUARDED_DOMAINS && matchesProtectedWords(entityId, friendlyName)
    }

    private fun tokens(s: String): List<String> =
        s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private fun containsSequence(haystack: List<String>, needle: List<String>): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        for (i in 0..haystack.size - needle.size) {
            if (needle.indices.all { haystack[i + it] == needle[it] }) return true
        }
        return false
    }
}

/** Friendly-name cleanup the way HA's own UI does it: do not repeat the area or device name. */
object HaNames {
    /**
     * Removes a leading [prefixes] entry (the area name, the device name) from [name] when a real
     * name is left: "Main 1 Power" under device "Main 1" becomes "Power". Whole words only
     * ("Main 10" is not stripped by "Main 1"), case-insensitive, never leaves nothing.
     */
    fun clean(name: String, vararg prefixes: String?): String {
        // Each prefix once, in the order given (area, then device): "Backup Backup state" under a
        // device called "Backup" becomes "Backup state", not "state".
        var out = name.trim()
        for (p in prefixes) out = stripPrefix(out, p?.trim()) ?: out
        return out
    }

    private fun stripPrefix(name: String, prefix: String?): String? {
        if (prefix.isNullOrEmpty() || name.length <= prefix.length) return null
        if (!name.startsWith(prefix, ignoreCase = true)) return null
        val next = name[prefix.length]
        if (!(next.isWhitespace() || next == '-' || next == ':' || next == '_')) return null
        val rest = name.substring(prefix.length).trimStart { it.isWhitespace() || it == '-' || it == ':' || it == '_' }.trim()
        if (rest.isEmpty()) return null
        return rest.replaceFirstChar { it.uppercase() }
    }
}
