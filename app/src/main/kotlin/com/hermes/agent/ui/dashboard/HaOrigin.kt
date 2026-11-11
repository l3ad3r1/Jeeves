package com.hermes.agent.ui.dashboard

import java.net.URI

/**
 * True only when [url] is on exactly the same origin as [baseUrl] (scheme, host and port all
 * equal, with the scheme's default port filled in) and, when [baseUrl] carries a path, [url]'s
 * path is that path or lies beneath it. A plain `startsWith` is not enough: it accepts
 * `http://ha.local.evil.example/` and `http://ha.local:81234/` for a base of `http://ha.local`.
 *
 * Anything that does not parse, has no host, or uses a scheme other than http/https is rejected.
 * Used to decide whether the Home Assistant token may be handed to a page.
 */
internal fun isHaOrigin(baseUrl: String, url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val base = parseOrNull(baseUrl.trim()) ?: return false
    val page = parseOrNull(url.trim()) ?: return false
    val baseScheme = base.scheme?.lowercase() ?: return false
    val pageScheme = page.scheme?.lowercase() ?: return false
    if (baseScheme != "http" && baseScheme != "https") return false
    if (pageScheme != baseScheme) return false
    val baseHost = base.host?.lowercase() ?: return false
    val pageHost = page.host?.lowercase() ?: return false
    if (pageHost != baseHost) return false
    if (effectivePort(page, pageScheme) != effectivePort(base, baseScheme)) return false
    val basePath = base.path.orEmpty().trimEnd('/')
    if (basePath.isEmpty()) return true
    val pagePath = page.path.orEmpty()
    return pagePath == basePath || pagePath.startsWith("$basePath/")
}

private fun parseOrNull(s: String): URI? = try {
    URI(s)
} catch (_: Exception) {
    null
}

private fun effectivePort(uri: URI, scheme: String): Int =
    if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
