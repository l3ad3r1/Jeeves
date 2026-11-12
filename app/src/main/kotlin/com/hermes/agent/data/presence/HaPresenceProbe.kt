package com.hermes.agent.data.presence

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.SocketFactory

sealed interface ProbeResult {
    data object Up : ProbeResult

    /** [reason] is a short fixed phrase or an exception class name, never an address. */
    data class Down(val reason: String) : ProbeResult
}

/**
 * Is the home-network device answering? A plain TCP connect with a short timeout, made on the
 * phone's Wi-Fi network itself (never the VPN or mobile data, never the embedded tailnet), so it
 * needs neither the location permission nor any cleartext configuration. A phone with no Wi-Fi
 * connection is "down" without any socket being opened.
 *
 * [socketFactory] returns the factory of the Wi-Fi network, or null when there is none; tests
 * pass a loopback factory.
 */
@Singleton
class HaPresenceProbe(
    private val socketFactory: () -> SocketFactory?,
    private val timeoutMs: Int = TIMEOUT_MS,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(wifiSocketFactory(context))

    suspend fun check(target: HostPort): ProbeResult = withContext(Dispatchers.IO) {
        val factory = socketFactory() ?: return@withContext ProbeResult.Down("no Wi-Fi")
        try {
            factory.createSocket().use { it.connect(InetSocketAddress(target.host, target.port), timeoutMs) }
            ProbeResult.Up
        } catch (e: java.io.IOException) {
            ProbeResult.Down(e.javaClass.simpleName)
        } catch (e: RuntimeException) {
            ProbeResult.Down(e.javaClass.simpleName)
        }
    }

    companion object {
        const val TIMEOUT_MS = 1_500

        @Suppress("DEPRECATION")
        private fun wifiSocketFactory(context: Context): () -> SocketFactory? = {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            cm?.allNetworks?.firstOrNull { network ->
                val caps = cm.getNetworkCapabilities(network)
                caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }?.socketFactory
        }
    }
}
