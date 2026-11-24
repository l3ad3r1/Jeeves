package com.sassybutler.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechChunksTest {
    @Test fun firstClipNeedsOnly15Chars() {
        val (clips, upTo) = SpeechChunks.speakable("Certainly, sir. And the next part is still being", 0, final = false)
        assertEquals(listOf("Certainly, sir."), clips)
        assertEquals(15, upTo)
    }

    @Test fun laterShortSentencesWaitForMore() {
        val text = "Certainly, sir. Yes. It is raining in Hyderabad today, so take an umbrella. "
        val (clips, _) = SpeechChunks.speakable(text, 0, final = false)
        assertEquals(listOf("Certainly, sir.", "Yes. It is raining in Hyderabad today, so take an umbrella."), clips)
    }

    @Test fun unfinishedSentenceIsHeldUntilFinal() {
        val text = "Certainly, sir. The meeting is at"
        val (first, upTo) = SpeechChunks.speakable(text, 0, final = false)
        assertEquals(listOf("Certainly, sir."), first)
        val (rest, end) = SpeechChunks.speakable(text, upTo, final = true)
        assertEquals(listOf("The meeting is at"), rest)
        assertEquals(text.length, end)
    }

    @Test fun decimalPointDoesNotSplit() {
        assertEquals(emptyList<String>(), SpeechChunks.speakable("It costs 3.50 rupees", 0, final = false).first)
    }

    @Test fun lineBreakEndsAClip() {
        assertEquals(listOf("Here is your summary"), SpeechChunks.speakable("Here is your summary\nmore", 0, final = false).first)
    }

    @Test fun splitCoversTheWholeText() {
        val text = "Good morning, sir. Your first meeting is at nine with the design team. After that you are free until lunch."
        assertEquals(text, SpeechChunks.split(text).joinToString(" "))
    }

    @Test fun longSentenceIsCutAtACommaUnderTheLimit() {
        val long = (1..30).joinToString(", ") { "item number $it" } + "."
        val clips = SpeechChunks.split(long)
        assertTrue(clips.size > 1)
        assertTrue(clips.all { it.length <= SpeechChunks.MAX_CLIP })
        assertEquals(long.replace(" ", ""), clips.joinToString("").replace(" ", ""))
    }

    @Test fun blankTextGivesNoClips() {
        assertEquals(emptyList<String>(), SpeechChunks.split("   "))
    }
}
