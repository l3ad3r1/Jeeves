package com.hermes.agent.ui.dashboard

import com.hermes.agent.data.remote.TailnetNode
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

/**
 * "host:port" to forward through the embedded tailnet node when [baseUrl] is a plain-HTTP URL
 * on a tailnet host (a `*.ts.net` name or a 100.64.0.0/10 address), else null. A `.ts.net` name
 * only resolves inside the node, so the WebView cannot load it directly. HTTPS is left alone: a
 * loopback origin would not match the certificate.
 */
internal fun haForwardTarget(baseUrl: String): String? {
    val uri = parseOrNull(baseUrl.trim()) ?: return null
    if (uri.scheme?.lowercase() != "http") return null
    val host = uri.host?.takeIf { TailnetNode.isTailnetHost(it) } ?: return null
    return "${host.trimEnd('.').lowercase()}:${effectivePort(uri, "http")}"
}

/**
 * Replaces the scheme and authority of [url] with [loopbackAddr] ("127.0.0.1:port"), keeping the
 * path, query and fragment, so the dashboard is loaded through a node forward.
 */
internal fun withLoopbackOrigin(url: String, loopbackAddr: String): String {
    val uri = parseOrNull(url.trim()) ?: return "http://$loopbackAddr/"
    val rest = buildString {
        append(uri.rawPath.orEmpty())
        uri.rawQuery?.let { append('?').append(it) }
        uri.rawFragment?.let { append('#').append(it) }
    }
    return "http://$loopbackAddr${rest.ifEmpty { "/" }}"
}
