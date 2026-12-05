package com.hermes.agent.data.hamobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads the phone's Wi-Fi from a callback of its own on `TRANSPORT_WIFI`, not from the default
 * network: with Tailscale's VPN as the default network the default network's transport info is not
 * a [WifiInfo]. On API 31+ the SSID is only un-redacted for a callback registered with
 * `FLAG_INCLUDE_LOCATION_INFO`, and it needs the location permission the app already holds; without
 * it the SSID is reported as "unknown" while the connected flag stays right.
 */
@Singleton
class HaWifiMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val lock = Any()
    private var callback: ConnectivityManager.NetworkCallback? = null
    private val networks = HashMap<Network, String?>()
    @Volatile private var startedAt = 0L

    /** Begins watching (idempotent). */
    fun start() = synchronized(lock) {
        if (callback != null) return@synchronized
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@synchronized
        val cb = if (Build.VERSION.SDK_INT >= 31) callback31() else callbackLegacy()
        startedAt = System.currentTimeMillis()
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        runCatching { cm.registerNetworkCallback(request, cb) }
            .onSuccess { callback = cb }
            .onFailure { Timber.tag(TAG).w("wifi callback not registered: ${it.javaClass.simpleName}") }
    }

    fun stop() = synchronized(lock) {
        callback?.let { cb -> runCatching { context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        callback = null
        networks.clear()
    }

    /**
     * The current Wi-Fi. A callback only speaks when there is a network, so right after [start] the
     * absence of one is only believed after [waitMs]; later calls answer at once.
     */
    suspend fun current(waitMs: Long = SETTLE_MS): HaWifiState {
        start()
        while (true) {
            synchronized(lock) {
                if (networks.isEmpty()) null
                else HaWifiState.connected(networks.values.firstOrNull { HaWifiState.normalizeSsid(it) != null } ?: networks.values.first())
            }?.let { return it }
            if (callback == null || System.currentTimeMillis() - startedAt >= waitMs) return HaWifiState.DISCONNECTED
            delay(STEP_MS)
        }
    }

    @androidx.annotation.RequiresApi(31) // NetworkCallback(int flags) is API 31; the caller checks SDK_INT
    private fun callback31() = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = record(network, caps)
        override fun onLost(network: Network) = lost(network)
    }

    private fun callbackLegacy() = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = record(network, caps)
        override fun onLost(network: Network) = lost(network)
    }

    private fun record(network: Network, caps: NetworkCapabilities) {
        val ssid = (caps.transportInfo as? WifiInfo)?.ssid
        // Capabilities also change with every signal-strength tick: only a new network or a new SSID is news.
        val changed = synchronized(lock) {
            val had = networks.containsKey(network)
            val old = networks.put(network, ssid)
            !had || old != ssid
        }
        if (changed) listener?.invoke()
    }

    private fun lost(network: Network) {
        val had = synchronized(lock) { networks.containsKey(network).also { networks.remove(network) } }
        if (had) listener?.invoke()
    }

    /** Called after every change; the service uses it to push an update. Set before [start]. */
    @Volatile var listener: (() -> Unit)? = null

    private companion object {
        const val TAG = "HaMobile"
        const val STEP_MS = 100L
        const val SETTLE_MS = 2_500L
    }
}
