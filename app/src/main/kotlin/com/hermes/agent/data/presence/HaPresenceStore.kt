package com.hermes.agent.data.presence

import android.content.Context
import android.content.SharedPreferences
import com.hermes.agent.data.settings.KeystoreSecretCipher
import com.hermes.agent.data.settings.SecretCipher
import com.jeeves.core.settings.JeevesSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the Settings screen shows. The webhook ids are credentials: only whether one is saved is
 * ever exposed, so no flow, log line or `toString` of this class can carry one.
 */
data class HaPresenceUiState(
    val enabled: Boolean,
    val homeCheck: String,
    val tailnetHost: String,
    val tailnetPort: Int,
    val hasArrivedWebhook: Boolean,
    val hasLeftWebhook: Boolean,
    val checkEntity: String,
    val detected: PresenceState?,
    val lastResult: String,
    val lastResultAt: Long,
    val lastCheckAt: Long,
)

/** The settings a run needs, with the secrets unsealed. Never put one of these in a log or a flow. */
class HaPresenceConfig(
    val probe: HostPort,
    val tailnetHost: String,
    val tailnetPort: Int,
    val checkEntity: String,
)

enum class WebhookKind { ARRIVED, LEFT }

enum class WebhookSave { SAVED, INVALID, NOT_SEALED }

/**
 * Settings and bookkeeping for the Home Assistant presence reporter.
 *
 * Lives in the shared Jeeves SharedPreferences file under `ha_presence_*` keys. The two webhook
 * ids are credentials (anyone holding one can fire the automation), so they are sealed with the
 * same [SecretCipher] (Android Keystore AES-GCM) as the app's other secrets, and only the id is
 * kept, never the URL the user pasted. The whole feature defaults to OFF and stores nothing else
 * until the user turns it on.
 */
@Singleton
class HaPresenceStore(
    private val prefs: SharedPreferences,
    private val cipher: SecretCipher,
) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(JeevesSettings.prefs(context), KeystoreSecretCipher())

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    /** `host:port` of a device that answers only on the home network. Blank until the user sets it. */
    var homeCheck: String
        get() = prefs.getString(KEY_PROBE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PROBE, value.trim()).apply()

    var tailnetHost: String
        get() = prefs.getString(KEY_HOST, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_HOST, HaPresenceInput.normalizeHost(value)).apply()

    var tailnetPort: Int
        get() = prefs.getInt(KEY_PORT, HaPresenceInput.DEFAULT_HA_PORT)
        set(value) = prefs.edit().putInt(KEY_PORT, value).apply()

    var checkEntity: String
        get() = prefs.getString(KEY_ENTITY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_ENTITY, value.trim().lowercase()).apply()

    /**
     * Saves the webhook from a pasted URL or bare id. Only the extracted id is sealed and kept.
     * Nothing is stored when the input holds no usable id, or when the cipher could not actually
     * seal it (the Keystore cipher falls back to plaintext on failure, which is fine for a theme
     * name and not for a credential that fires an automation).
     */
    fun setWebhook(kind: WebhookKind, input: String): WebhookSave {
        val id = HaPresenceInput.extractWebhookId(input) ?: return WebhookSave.INVALID
        val sealed = cipher.encrypt(id)
        if (sealed == id) return WebhookSave.NOT_SEALED
        prefs.edit().putString(keyFor(kind), sealed).apply()
        return WebhookSave.SAVED
    }

    fun clearWebhook(kind: WebhookKind) {
        prefs.edit().remove(keyFor(kind)).apply()
    }

    fun hasWebhook(kind: WebhookKind): Boolean = prefs.getString(keyFor(kind), "").orEmpty().isNotEmpty()

    /** The unsealed id, for the reporter only. Empty when none is saved. */
    internal fun webhookId(kind: WebhookKind): String =
        prefs.getString(keyFor(kind), "")?.takeIf { it.isNotEmpty() }?.let(cipher::decrypt).orEmpty()

    /** The validated settings a run needs, or null when the probe address is missing or malformed. */
    fun config(): HaPresenceConfig? {
        val probe = HaPresenceInput.parseHostPort(homeCheck) ?: return null
        return HaPresenceConfig(probe, tailnetHost, tailnetPort, checkEntity)
    }

    fun loadSnapshot(): PresenceSnapshot = PresenceSnapshot(
        observed = stateOf(prefs.getString(KEY_OBSERVED, "")),
        reported = stateOf(prefs.getString(KEY_REPORTED, "")),
        awaySince = prefs.getLong(KEY_AWAY_SINCE, 0L),
        lastAttemptAt = prefs.getLong(KEY_ATTEMPT_AT, 0L),
        lastAttemptOk = prefs.getBoolean(KEY_ATTEMPT_OK, true),
    )

    fun saveSnapshot(s: PresenceSnapshot) {
        prefs.edit()
            .putString(KEY_OBSERVED, s.observed?.name.orEmpty())
            .putString(KEY_REPORTED, s.reported?.name.orEmpty())
            .putLong(KEY_AWAY_SINCE, s.awaySince)
            .putLong(KEY_ATTEMPT_AT, s.lastAttemptAt)
            .putBoolean(KEY_ATTEMPT_OK, s.lastAttemptOk)
            .apply()
    }

    /** Forgets what was detected and reported, e.g. when the feature is switched off. */
    fun clearSnapshot() {
        prefs.edit().remove(KEY_OBSERVED).remove(KEY_REPORTED).remove(KEY_AWAY_SINCE)
            .remove(KEY_ATTEMPT_AT).remove(KEY_ATTEMPT_OK).apply()
    }

    val lastResult: String get() = prefs.getString(KEY_LAST_RESULT, "").orEmpty()
    val lastResultAt: Long get() = prefs.getLong(KEY_LAST_RESULT_AT, 0L)

    fun recordResult(text: String, at: Long) {
        prefs.edit().putString(KEY_LAST_RESULT, text).putLong(KEY_LAST_RESULT_AT, at).apply()
    }

    var lastCheckAt: Long
        get() = prefs.getLong(KEY_LAST_CHECK_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECK_AT, value).apply()

    fun state(): HaPresenceUiState = HaPresenceUiState(
        enabled = enabled,
        homeCheck = homeCheck,
        tailnetHost = tailnetHost,
        tailnetPort = tailnetPort,
        hasArrivedWebhook = hasWebhook(WebhookKind.ARRIVED),
        hasLeftWebhook = hasWebhook(WebhookKind.LEFT),
        checkEntity = checkEntity,
        detected = loadSnapshot().observed,
        lastResult = lastResult,
        lastResultAt = lastResultAt,
        lastCheckAt = lastCheckAt,
    )

    fun stateFlow(): Flow<HaPresenceUiState> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("ha_presence_")) trySend(state())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(state())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    private fun stateOf(name: String?): PresenceState? = PresenceState.entries.firstOrNull { it.name == name }

    private fun keyFor(kind: WebhookKind) = if (kind == WebhookKind.ARRIVED) KEY_ARRIVED else KEY_LEFT

    companion object {
        private const val KEY_ENABLED = "ha_presence_enabled"
        private const val KEY_PROBE = "ha_presence_probe"
        private const val KEY_HOST = "ha_presence_host"
        private const val KEY_PORT = "ha_presence_port"
        private const val KEY_ENTITY = "ha_presence_entity"
        private const val KEY_ARRIVED = "ha_presence_hook_arrived"
        private const val KEY_LEFT = "ha_presence_hook_left"
        private const val KEY_OBSERVED = "ha_presence_observed"
        private const val KEY_REPORTED = "ha_presence_reported"
        private const val KEY_AWAY_SINCE = "ha_presence_away_since"
        private const val KEY_ATTEMPT_AT = "ha_presence_attempt_at"
        private const val KEY_ATTEMPT_OK = "ha_presence_attempt_ok"
        private const val KEY_LAST_RESULT = "ha_presence_last_result"
        private const val KEY_LAST_RESULT_AT = "ha_presence_last_result_at"
        private const val KEY_LAST_CHECK_AT = "ha_presence_last_check_at"
    }
}
