package com.hermes.agent.data.postoffice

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

/** What the Settings screen shows. */
data class PostOfficeFeedState(
    val enabled: Boolean,
    val url: String,
    val hasToken: Boolean,
    val lastResult: String,
    val lastResultAt: Long,
)

/**
 * Settings and bookkeeping for the Post Office mail pull.
 *
 * Lives in the same SharedPreferences file as the rest of the Jeeves settings
 * ([JeevesSettings.PREFS]) under `po_feed_*` keys. The feed token is a credential, so it is
 * sealed with the same [SecretCipher] (Android Keystore AES-GCM) the app's other API keys use.
 * The whole feature defaults to OFF.
 */
@Singleton
class PostOfficeFeedStore(
    private val prefs: SharedPreferences,
    private val cipher: SecretCipher,
) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(JeevesSettings.prefs(context), KeystoreSecretCipher())

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var url: String
        get() = prefs.getString(KEY_URL, DEFAULT_URL).orEmpty().ifBlank { DEFAULT_URL }
        set(value) = prefs.edit().putString(KEY_URL, value.trim().trimEnd('/')).apply()

    var token: String
        get() = prefs.getString(KEY_TOKEN, "")?.takeIf { it.isNotEmpty() }?.let(cipher::decrypt).orEmpty()
        set(value) = prefs.edit().putString(KEY_TOKEN, cipher.encrypt(value.trim())).apply()

    var cursor: Long
        get() = prefs.getLong(KEY_CURSOR, 0L)
        set(value) = prefs.edit().putLong(KEY_CURSOR, value).apply()

    /** Wall-clock time of the last attempt (success or not), for throttling. */
    var lastAttemptAt: Long
        get() = prefs.getLong(KEY_LAST_ATTEMPT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_ATTEMPT, value).apply()

    val lastResult: String get() = prefs.getString(KEY_LAST_RESULT, "").orEmpty()
    val lastResultAt: Long get() = prefs.getLong(KEY_LAST_RESULT_AT, 0L)

    fun recordResult(text: String, at: Long) {
        prefs.edit().putString(KEY_LAST_RESULT, text).putLong(KEY_LAST_RESULT_AT, at).apply()
    }

    /**
     * Feed ids already filed, oldest first, newest last. Kept so a reset cursor re-reads the
     * outbox without re-adding mail; the message id check in the fetcher is the second guard.
     */
    fun importedIds(): List<String> =
        prefs.getString(KEY_IMPORTED, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    fun markImported(sourceId: String) {
        val ids = importedIds().filter { it != sourceId } + sourceId
        prefs.edit().putString(KEY_IMPORTED, ids.takeLast(MAX_IMPORTED).joinToString("\n")).apply()
    }

    fun state(): PostOfficeFeedState = PostOfficeFeedState(
        enabled = enabled,
        url = url,
        hasToken = token.isNotEmpty(),
        lastResult = lastResult,
        lastResultAt = lastResultAt,
    )

    fun stateFlow(): Flow<PostOfficeFeedState> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("po_feed_")) trySend(state())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(state())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    companion object {
        const val DEFAULT_URL = "http://hermes-micro.tail7dc9bd.ts.net:8644"
        const val MAX_IMPORTED = 2000
        private const val KEY_ENABLED = "po_feed_enabled"
        private const val KEY_URL = "po_feed_url"
        private const val KEY_TOKEN = "po_feed_token"
        private const val KEY_CURSOR = "po_feed_cursor"
        private const val KEY_LAST_ATTEMPT = "po_feed_last_attempt"
        private const val KEY_LAST_RESULT = "po_feed_last_result"
        private const val KEY_LAST_RESULT_AT = "po_feed_last_result_at"
        private const val KEY_IMPORTED = "po_feed_imported_ids"
    }
}
