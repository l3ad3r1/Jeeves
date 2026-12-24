package com.hermes.agent.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * The local API server is for the home network, so it runs only while the phone is on Wi-Fi and
 * its switch is on. Off Wi-Fi it is stopped, which also removes its notification.
 */
fun apiServerWanted(switchOn: Boolean, onWifi: Boolean): Boolean = switchOn && onWifi

/** True when the current default network is Wi-Fi. Needs only ACCESS_NETWORK_STATE. */
fun isOnWifi(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}
