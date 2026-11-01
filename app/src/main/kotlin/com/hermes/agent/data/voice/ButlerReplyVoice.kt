package com.hermes.agent.data.voice

import com.sassybutler.alarm.ButlerSpeech
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Jeeves speaks its replies (Chats, Talk, voice chat) with the Butler's own on-device voice, the
 * one the alarms use, instead of the phone's speech engine. The voice is the one picked in the
 * Butler's voice settings (George, British male, by default). If the Butler model cannot load,
 * [VoiceOutputManager] falls back to the phone's voice.
 */
@Singleton
class ButlerReplyVoice @Inject constructor(
    private val butler: ButlerSpeech,
) : VoiceOutputManager.Speaker {

    override suspend fun speak(text: String): Boolean =
        // Stopped counts as spoken: falling back would say again what the user just silenced.
        butler.speak(text) != ButlerSpeech.SpeakResult.UNAVAILABLE

    override fun stop() = butler.stop()
}
