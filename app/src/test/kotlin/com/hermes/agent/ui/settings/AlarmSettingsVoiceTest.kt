package com.hermes.agent.ui.settings

import com.jeeves.core.settings.VoiceCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmSettingsVoiceTest {

    @Test
    fun `default voice matches the TTS engine default`() {
        assertEquals(com.sassybutler.alarm.TtsEngine.DEFAULT_VOICE, AlarmSettings().voiceName)
        assertEquals(VoiceCatalog.DEFAULT_VOICE, com.sassybutler.alarm.TtsEngine.DEFAULT_VOICE)
    }

    @Test
    fun `without the voice pack the bundled voice is what is shown`() {
        val s = AlarmSettings(voiceName = "bm_george", voicePackInstalled = false)
        assertEquals(VoiceCatalog.BUNDLED_VOICE, s.effectiveVoice)
        assertEquals("🇬🇧 Daniel — British male (George needs the voice pack)", s.voiceLabel)
    }

    @Test
    fun `with the voice pack the chosen voice is shown as is`() {
        val s = AlarmSettings(voiceName = "bm_george", voicePackInstalled = true)
        assertEquals("bm_george", s.effectiveVoice)
        assertEquals("🇬🇧 George — British male", s.voiceLabel)
    }

    @Test
    fun `the bundled voice never needs the pack`() {
        val s = AlarmSettings(voiceName = VoiceCatalog.BUNDLED_VOICE, voicePackInstalled = false)
        assertEquals("🇬🇧 Daniel — British male", s.voiceLabel)
    }
}
