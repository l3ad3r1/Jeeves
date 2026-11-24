package com.jeeves.core.settings

import android.content.Context

/**
 * The voices Jeeves speaks with: KittenTTS 2 Pico (English), on-device. The one list for the host
 * app's settings and the Butler (its VoiceCatalog delegates here).
 *
 * Kokoro was replaced by Kitten Pico on 2026-11-24 (about 5x faster on the S24U, 10 MB instead of
 * 92 MB). A saved Kokoro voice name ("bm_george", "af_heart", ...) is no longer in [VOICES] and
 * reads as [DEFAULT_VOICE].
 */
object VoiceCatalog {

    data class Voice(val name: String, val label: String)

    /** Otis: low and steady, closest to the old Daniel. */
    const val DEFAULT_VOICE = "kitten_pico:otis"

    val VOICES: List<Voice> = listOf(
        Voice("kitten_pico:otis",    "Otis — male, low and steady"),
        Voice("kitten_pico:frank",   "Frank — male, gravelly"),
        Voice("kitten_pico:eleanor", "Eleanor — female, measured"),
        Voice("kitten_pico:edith",   "Edith — female, soft"),
    )

    /** The saved voice if it still exists, else [DEFAULT_VOICE]. */
    fun selected(context: Context): String =
        JeevesSettings.voiceName(context, DEFAULT_VOICE).takeIf { saved -> VOICES.any { it.name == saved } }
            ?: DEFAULT_VOICE

    fun select(context: Context, voiceName: String) {
        JeevesSettings.setVoiceName(context, voiceName)
    }

    fun indexOf(voiceName: String): Int =
        VOICES.indexOfFirst { it.name == voiceName }.coerceAtLeast(0)
}
