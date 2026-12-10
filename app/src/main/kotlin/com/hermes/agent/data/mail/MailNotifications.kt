package com.hermes.agent.data.mail

import android.content.Context
import android.content.SharedPreferences
import com.hermes.agent.data.proactive.ThirdPartySanitizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** One new-mail notification, already scrubbed by [ThirdPartySanitizer]. */
@Serializable
data class MailNotification(
    val source: String,
    val sender: String,
    val subject: String,
    val preview: String,
    val timestamp: Long,
)

/**
 * Turns a notification from a mail app into a [MailNotification].
 *
 * Samsung Email's content provider is signature-protected, so a normal app cannot read it; the
 * notification it posts for each new message (sender as title, subject as text, a few body lines as
 * big text) is the supported way to see new mail. Anything that is not a mail app, a group summary
 * or an empty notification yields null.
 */
object MailNotificationParser {
    /** Mail apps whose notifications are read. Everything else is ignored. */
    val MAIL_PACKAGES: Map<String, String> = mapOf(
        "com.samsung.android.email.provider" to "Samsung Email",
        "com.google.android.gm" to "Gmail",
        "com.microsoft.office.outlook" to "Outlook",
    )

    fun parse(
        packageName: String?,
        title: String?,
        text: String?,
        bigText: String?,
        timestamp: Long,
        isGroupSummary: Boolean = false,
        isOngoing: Boolean = false,
    ): MailNotification? {
        val source = MAIL_PACKAGES[packageName] ?: return null
        if (isGroupSummary || isOngoing) return null
        val sender = ThirdPartySanitizer.sanitize(title, maxChars = 80)
        val subject = ThirdPartySanitizer.sanitize(text, maxChars = 160)
        if (sender.isBlank() && subject.isBlank()) return null
        val big = ThirdPartySanitizer.sanitize(bigText, maxChars = 300)
        val preview = if (big == subject) "" else big
        return MailNotification(source, sender, subject, preview, timestamp)
    }
}

/**
 * Bounded, opt-in store of recent new-mail notifications. Off by default and cleared when switched
 * off. Text is untrusted: it is shown to the agent only through a tool that fences it as data.
 */
@Singleton
class MailNotificationStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var captureEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    @Synchronized
    fun add(entry: MailNotification) {
        val current = load()
        if (current.any { it.source == entry.source && it.sender == entry.sender && it.subject == entry.subject && it.timestamp == entry.timestamp }) return
        val next = (current + entry).takeLast(MAX_ENTRIES)
        prefs.edit().putString(KEY_ENTRIES, json.encodeToString(next)).apply()
    }

    /** Newest first, at most [limit], not older than [sinceMillis]. */
    fun recent(sinceMillis: Long = 0, limit: Int = 20): List<MailNotification> =
        load().filter { it.timestamp >= sinceMillis }.sortedByDescending { it.timestamp }.take(limit)

    fun count(): Int = load().size

    @Synchronized
    fun clear() {
        prefs.edit().remove(KEY_ENTRIES).apply()
    }

    private fun load(): List<MailNotification> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<MailNotification>>(raw) }
            .onFailure { Timber.tag("MailNotif").w(it, "corrupt mail store, resetting") }
            .getOrElse {
                clear()
                emptyList()
            }
    }

    companion object {
        const val PREFS = "mail_notifications"
        const val KEY_ENABLED = "capture_enabled"
        const val KEY_ENTRIES = "entries"
        const val MAX_ENTRIES = 200
    }
}
