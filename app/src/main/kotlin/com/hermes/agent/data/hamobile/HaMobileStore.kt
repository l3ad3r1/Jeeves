package com.hermes.agent.data.hamobile

import android.content.Context
import android.content.SharedPreferences
import com.hermes.agent.data.settings.KeystoreSecretCipher
import com.hermes.agent.data.settings.SecretCipher
import com.jeeves.core.settings.JeevesSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What the Settings screen shows. The webhook id is a credential and never appears here. */
data class HaMobileUiState(
    val registered: Boolean,
    val deviceName: String,
    val lastLocationAt: Long,
    val lastLocationAccuracyM: Int,
    val lastNotificationAt: Long,
    /** Why the last location report failed; cleared by the next one that succeeds. */
    val lastError: String,
    val lastErrorAt: Long,
    /** Why the push channel is down; cleared when it next subscribes. */
    val channelError: String,
    val channelErrorAt: Long,
    val channelConnected: Boolean,
    /** The live link state (in memory, reset on every process start). */
    val link: HaLinkState,
    /** When the push socket last subscribed or delivered a message; 0 when never. */
    val lastLinkAt: Long,
    /** Whether the always-on push link runs; see [HaMobileStore.liveLink]. */
    val liveLink: Boolean = false,
)

/**
 * Settings and bookkeeping for the Home Assistant mobile_app device.
 *
 * Lives in the shared Jeeves SharedPreferences file under `ha_mobile_*` keys. The webhook id is a
 * credential (anyone holding it can post a location as this phone), so it is sealed with the app's
 * Keystore cipher and a value that cannot be opened counts as "not registered". Nothing is stored
 * until the user taps Register.
 */
@Singleton
class HaMobileStore(
    private val prefs: SharedPreferences,
    private val cipher: SecretCipher,
) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(JeevesSettings.prefs(context), KeystoreSecretCipher())

    private val _link = MutableStateFlow<HaLinkState>(HaLinkState.Stopped(HA_LINK_NOT_RUNNING))

    /**
     * What the push link is doing right now. In memory on purpose: a dead process is not connected,
     * so a fresh process always starts at Stopped and only the service moves it on.
     */
    val link: StateFlow<HaLinkState> = _link.asStateFlow()

    fun setLink(value: HaLinkState) { _link.value = value }

    /** The socket delivered something (subscribe or a push): remembered across restarts for the status line. */
    fun recordLinkAlive(at: Long) { prefs.edit().putLong(KEY_LINK_AT, at).apply() }

    /** Drops the "link stopped, open Jeeves" error once the service has started again. */
    fun clearStartFailure() {
        if (prefs.getString(KEY_CH_ERROR, "") == HA_LINK_STOPPED_OPEN_JEEVES) clearChannelError()
    }

    var deviceName: String
        get() = prefs.getString(KEY_NAME, DEFAULT_NAME).orEmpty().ifBlank { DEFAULT_NAME }
        set(value) = prefs.edit().putString(KEY_NAME, normalizeName(value)).apply()

    /** A stable id for this install, sent as `device_id`. */
    val deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    val registered: Boolean get() = webhookId().isNotEmpty()

    /** False when the cipher could not actually seal it (it falls back to plaintext on failure). */
    fun saveRegistration(webhookId: String): Boolean {
        val sealed = cipher.encrypt(webhookId)
        if (sealed == webhookId) return false
        prefs.edit().putString(KEY_WEBHOOK, sealed).putBoolean(KEY_SENSORS, false).putBoolean(KEY_WIFI_SENSORS, false).apply()
        return true
    }

    /** Forget the registration and everything learned from it. HA's device must be deleted by hand. */
    fun clearRegistration() {
        prefs.edit().remove(KEY_WEBHOOK).remove(KEY_SENSORS).remove(KEY_WIFI_SENSORS).remove(KEY_LOC_AT).remove(KEY_LOC_ACC)
            .remove(KEY_NOTIF_AT).remove(KEY_ERROR).remove(KEY_ERROR_AT).remove(KEY_CH_ERROR).remove(KEY_CH_ERROR_AT).remove(KEY_LINK_AT).apply()
        _link.value = HaLinkState.Stopped(HA_LINK_NOT_RUNNING)
    }

    /** The unsealed id, for the client and the push channel only. Empty when none is saved or it cannot be opened. */
    internal fun webhookId(): String =
        prefs.getString(KEY_WEBHOOK, "")?.takeIf { it.isNotEmpty() }?.let(cipher::decrypt).orEmpty()

    /**
     * Keep the push WebSocket open all the time (instant Home Assistant notifications to Jeeves).
     * Off by default, at the user's request: Android 17 always shows a foreground service's
     * notification, so the link costs a permanent status-bar icon. Off, location and the Wi-Fi
     * sensors still report every 15 minutes; HA's notifications to this device are not delivered.
     */
    var liveLink: Boolean
        get() = prefs.getBoolean(KEY_LIVE_LINK, false)
        set(value) = prefs.edit().putBoolean(KEY_LIVE_LINK, value).apply()

    var sensorsRegistered: Boolean
        get() = prefs.getBoolean(KEY_SENSORS, false)
        set(value) = prefs.edit().putBoolean(KEY_SENSORS, value).apply()

    /** Whether the Wi-Fi sensors are known to HA. Separate from the battery flag so an existing registration adds them on its next sync. */
    var wifiSensorsRegistered: Boolean
        get() = prefs.getBoolean(KEY_WIFI_SENSORS, false)
        set(value) = prefs.edit().putBoolean(KEY_WIFI_SENSORS, value).apply()

    fun recordLocation(at: Long, accuracyM: Int) {
        prefs.edit().putLong(KEY_LOC_AT, at).putInt(KEY_LOC_ACC, accuracyM).remove(KEY_ERROR).remove(KEY_ERROR_AT).apply()
    }

    fun recordNotification(at: Long) { prefs.edit().putLong(KEY_NOTIF_AT, at).apply() }

    fun recordLocationError(text: String, at: Long) {
        prefs.edit().putString(KEY_ERROR, text.take(160)).putLong(KEY_ERROR_AT, at).apply()
    }

    fun recordChannelError(text: String, at: Long) {
        prefs.edit().putString(KEY_CH_ERROR, text.take(160)).putLong(KEY_CH_ERROR_AT, at).apply()
    }

    fun clearChannelError() { prefs.edit().remove(KEY_CH_ERROR).remove(KEY_CH_ERROR_AT).apply() }

    fun clearErrors() {
        prefs.edit().remove(KEY_ERROR).remove(KEY_ERROR_AT).remove(KEY_CH_ERROR).remove(KEY_CH_ERROR_AT).apply()
    }

    fun state(link: HaLinkState = _link.value) = HaMobileUiState(
        registered = registered,
        deviceName = deviceName,
        lastLocationAt = prefs.getLong(KEY_LOC_AT, 0L),
        lastLocationAccuracyM = prefs.getInt(KEY_LOC_ACC, 0),
        lastNotificationAt = prefs.getLong(KEY_NOTIF_AT, 0L),
        lastError = prefs.getString(KEY_ERROR, "").orEmpty(),
        lastErrorAt = prefs.getLong(KEY_ERROR_AT, 0L),
        channelError = prefs.getString(KEY_CH_ERROR, "").orEmpty(),
        channelErrorAt = prefs.getLong(KEY_CH_ERROR_AT, 0L),
        channelConnected = link == HaLinkState.Connected,
        link = link,
        lastLinkAt = prefs.getLong(KEY_LINK_AT, 0L),
        liveLink = liveLink,
    )

    fun stateFlow(): Flow<HaMobileUiState> {
        val prefsFlow = callbackFlow {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || key.startsWith("ha_mobile_")) trySend(Unit)
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            trySend(Unit)
            awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        return combine(prefsFlow, _link) { _, l -> state(l) }.conflate()
    }

    companion object {
        const val DEFAULT_NAME = "Jeeves"
        private const val KEY_NAME = "ha_mobile_device_name"
        private const val KEY_DEVICE_ID = "ha_mobile_device_id"
        private const val KEY_WEBHOOK = "ha_mobile_webhook"
        private const val KEY_SENSORS = "ha_mobile_sensors"
        private const val KEY_WIFI_SENSORS = "ha_mobile_wifi_sensors"
        private const val KEY_LOC_AT = "ha_mobile_loc_at"
        private const val KEY_LOC_ACC = "ha_mobile_loc_acc"
        private const val KEY_NOTIF_AT = "ha_mobile_notif_at"
        private const val KEY_ERROR = "ha_mobile_error"
        private const val KEY_ERROR_AT = "ha_mobile_error_at"
        private const val KEY_CH_ERROR = "ha_mobile_ch_error"
        private const val KEY_CH_ERROR_AT = "ha_mobile_ch_error_at"
        private const val KEY_LINK_AT = "ha_mobile_link_at"
        private const val KEY_LIVE_LINK = "ha_mobile_live_link"

        /** Trimmed, single-spaced, at most 40 characters; blank falls back to the default. */
        fun normalizeName(raw: String): String =
            raw.trim().replace(Regex("\\s+"), " ").take(40).ifBlank { DEFAULT_NAME }
    }
}
