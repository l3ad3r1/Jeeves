package com.sassybutler.alarm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.StringReader

class KokoroLexiconTest {

    @Test
    fun `the list format is word, tab, phonemes`() {
        val map = KokoroLexicon.parse(StringReader("good\tɡˈʊd\nbad line\n\tx\nhelp\thˈɛlp\n"))
        assertEquals("ɡˈʊd", map["good"])
        assertEquals("hˈɛlp", map["help"])
        assertNull(map["bad line"])
        assertEquals(2, map.size)
    }

    @Test
    fun `a word in the full list is pronounced from it, not spelled out`() {
        val full = PhonemeEncoder { word, _ -> if (word == "zymurgy") "zˈaɪmɜːʤi" else null }
        val plain = PhonemeEncoder()
        val expected = PhonemeEncoder { _, _ -> "zˈaɪmɜːʤi" }.encode("zymurgy", PhonemeEncoder.Dialect.EN_GB)
        assertArrayEquals(expected, full.encode("zymurgy", PhonemeEncoder.Dialect.EN_GB))
        // Without the list the same word comes from the letter rules, which differ.
        assert(!plain.encode("zymurgy", PhonemeEncoder.Dialect.EN_GB).contentEquals(expected))
    }
}
