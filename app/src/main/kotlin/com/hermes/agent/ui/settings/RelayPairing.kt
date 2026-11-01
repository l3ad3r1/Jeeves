package com.hermes.agent.ui.settings

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.net.URI
import java.net.URLDecoder

/**
 * The QR code the relay's pairing page shows (hermes-compute-relay `/pair`):
 * `hermesrelay://pair?url=<base url>&token=<token>`. Scanning it fills the relay's address and
 * token, so nobody has to copy or type the token.
 */
object RelayPairing {

    data class Code(val baseUrl: String, val token: String)

    const val MAX_TOKEN = 256

    /**
     * The address and token in [raw], or null when it is not a relay pairing code. The address
     * must be plain http(s) with a host; the token must be one printable word. A code from
     * anywhere else is refused rather than half-applied.
     */
    fun parse(raw: String): Code? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("hermesrelay", ignoreCase = true) || uri.host != "pair") return null
        val params = (uri.rawQuery ?: return null).split('&').mapNotNull { part ->
            val (k, v) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            runCatching { URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8") }.getOrNull()
        }.toMap()
        val url = params["url"]?.trim().orEmpty()
        val token = params["token"]?.trim().orEmpty()
        val target = runCatching { URI(url) }.getOrNull() ?: return null
        if (target.scheme !in setOf("http", "https") || target.host.isNullOrBlank()) return null
        if (token.isEmpty() || token.length > MAX_TOKEN || token.any { it.isWhitespace() || it.isISOControl() }) return null
        return Code(url, token)
    }

    /**
     * Opens Google's code scanner (Play services' own camera screen; the app needs no camera
     * permission). [onCode] gets a valid code and [onError] a message to show; nothing happens when the
     * user backs out.
     */
    fun scan(context: Context, onCode: (Code) -> Unit, onError: (String) -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        runCatching {
            GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { barcode ->
                    val code = barcode.rawValue?.let(::parse)
                    if (code != null) onCode(code)
                    else onError("That isn't a Hermes Relay pairing code. Open http://127.0.0.1:8643/pair on your PC.")
                }
                .addOnFailureListener {
                    onError("The scanner couldn't start (${it.message ?: "Play services unavailable"}). Type the address and token instead.")
                }
        }.onFailure {
            onError("The scanner isn't available on this phone. Type the address and token instead.")
        }
    }
}
