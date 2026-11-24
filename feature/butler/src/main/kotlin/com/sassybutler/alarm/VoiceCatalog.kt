package com.sassybutler.alarm

import android.content.Context

/**
 * The Butler's view of the voice list, which lives in core settings
 * ([com.jeeves.core.settings.VoiceCatalog]) so the app's settings and the Butler show the same voices.
 * Every voice is a KittenTTS 2 voice named "kitten_<family>:<key>", e.g. "kitten_pico:otis".
 */
object VoiceCatalog {

    data class Voice(val name: String, val label: String)

    private val core = com.jeeves.core.settings.VoiceCatalog

    const val DEFAULT_VOICE = com.jeeves.core.settings.VoiceCatalog.DEFAULT_VOICE
    const val KITTEN_PREFIX = "kitten_"

    val VOICES: List<Voice> = core.VOICES.map { Voice(it.name, it.label) }

    /** The saved voice, or the default when the saved one no longer exists (an old Kokoro name). */
    fun selected(context: Context): String = core.selected(context)

    fun select(context: Context, voiceName: String) = core.select(context, voiceName)

    fun indexOf(voiceName: String): Int = core.indexOf(voiceName)

    /** "kitten_pico:otis" → ("pico", "otis"); null for anything else. */
    fun kitten(voiceName: String): Pair<String, String>? {
        if (!voiceName.startsWith(KITTEN_PREFIX)) return null
        val family = voiceName.substringAfter(KITTEN_PREFIX).substringBefore(':')
        val key = voiceName.substringAfter(':', "")
        return if (family.isNotBlank() && key.isNotBlank()) family to key else null
    }

    /** [kitten] of [voiceName], falling back to the default voice's. */
    fun kittenOrDefault(voiceName: String): Pair<String, String> = kitten(voiceName) ?: kitten(DEFAULT_VOICE)!!
}
