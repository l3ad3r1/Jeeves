package com.hermes.agent.data.homeassistant

import android.content.Context
import android.content.SharedPreferences
import com.jeeves.core.settings.JeevesSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the user chose on the native dashboard, kept on this phone only: which entities are pinned
 * as favourites and which ask before switching off. Entity ids only, in the shared Jeeves prefs.
 */
@Singleton
class HaDashboardPrefs(private val prefs: SharedPreferences) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(JeevesSettings.prefs(context))

    private val _pinned = MutableStateFlow(read(KEY_PINNED))
    private val _askOff = MutableStateFlow(read(KEY_ASK_OFF))

    val pinned: StateFlow<Set<String>> = _pinned.asStateFlow()

    /** Entities the user added to "ask before switching off" (the built-in rule is separate). */
    val askBeforeOff: StateFlow<Set<String>> = _askOff.asStateFlow()

    fun setPinned(entityId: String, value: Boolean) = update(KEY_PINNED, _pinned, entityId, value)

    fun setAskBeforeOff(entityId: String, value: Boolean) = update(KEY_ASK_OFF, _askOff, entityId, value)

    private fun read(key: String): Set<String> = prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()

    @Synchronized
    private fun update(key: String, flow: MutableStateFlow<Set<String>>, entityId: String, value: Boolean) {
        val next = if (value) flow.value + entityId else flow.value - entityId
        if (next == flow.value) return
        prefs.edit().putStringSet(key, next).apply()
        flow.value = next
    }

    private companion object {
        const val KEY_PINNED = "ha_dash_pinned"
        const val KEY_ASK_OFF = "ha_dash_ask_off"
    }
}
