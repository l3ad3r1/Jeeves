package com.hermes.agent.service

import android.content.Context
import android.content.SharedPreferences
import com.hermes.agent.data.hamobile.HaWifiState

/**
 * The local API server is for the home network: it runs only while its switch is on and the phone
 * is on Wi-Fi. When home Wi-Fi names are saved ([ApiHomeNetworks]) it runs only on those; an
 * unreadable network name then counts as "not home". With none saved, any Wi-Fi counts.
 * Off Wi-Fi it is stopped, which also removes its notification.
 */
fun apiServerWanted(switchOn: Boolean, wifi: HaWifiState, homeSsids: Set<String>): Boolean {
    if (!switchOn || !wifi.connected) return false
    return homeSsids.isEmpty() || wifi.ssid in homeSsids
}

/** The saved home Wi-Fi names, kept in a small preferences file of their own. */
object ApiHomeNetworks {
    private const val FILE = "jeeves_api_home"
    const val KEY = "ssids"

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun raw(context: Context): String = prefs(context).getString(KEY, "").orEmpty()

    fun save(context: Context, text: String) {
        prefs(context).edit().putString(KEY, text).apply()
    }

    fun get(context: Context): Set<String> = parse(raw(context))

    /** Comma-separated names, trimmed, blanks dropped. Names are matched exactly (case counts). */
    fun parse(text: String): Set<String> =
        text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}
