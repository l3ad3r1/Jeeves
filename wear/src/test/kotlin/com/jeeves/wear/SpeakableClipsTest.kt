package com.jeeves.wear

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakableClipsTest {
    @Test fun firstClipNeedsOnly15Chars() {
        val (clips, upTo) = speakableClips("Certainly, sir. And the next part is still being", 0, final = false)
        assertEquals(listOf("Certainly, sir."), clips)
        assertEquals(15, upTo)
    }

    @Test fun laterShortSentencesWaitForMore() {
        val text = "Certainly, sir. Yes. It is raining in Hyderabad today, so take an umbrella. "
        val (clips, _) = speakableClips(text, 0, final = false)
        assertEquals(listOf("Certainly, sir.", "Yes. It is raining in Hyderabad today, so take an umbrella."), clips)
    }

    @Test fun unfinishedSentenceIsHeldUntilFinal() {
        val text = "Certainly, sir. The meeting is at"
        val (first, upTo) = speakableClips(text, 0, final = false)
        assertEquals(listOf("Certainly, sir."), first)
        val (rest, end) = speakableClips(text, upTo, final = true)
        assertEquals(listOf("The meeting is at"), rest)
        assertEquals(text.length, end)
    }

    @Test fun periodInsideNumberDoesNotSplit() {
        val (clips, _) = speakableClips("It costs 3.50 rupees", 0, final = false)
        assertEquals(emptyList<String>(), clips)
    }

    @Test fun lineBreakEndsAClip() {
        val (clips, _) = speakableClips("Here is your summary\nmore", 0, final = false)
        assertEquals(listOf("Here is your summary"), clips)
    }

    @Test fun fromBeyondTextIsClamped() {
        val (clips, upTo) = speakableClips("short", 99, final = true)
        assertEquals(emptyList<String>(), clips)
        assertEquals(5, upTo)
    }
}
