package com.hermes.agent.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTextTest {

    @Test
    fun `short text is returned whole on one line`() {
        assertEquals("call the dentist", LibraryText.snippet("call\nthe   dentist", "dentist"))
    }

    @Test
    fun `long text is cut around the first match with ellipses`() {
        val text = "a".repeat(300) + " dentist appointment on Tuesday " + "b".repeat(300)
        val s = LibraryText.snippet(text, "DENTIST", width = 60)
        assertTrue(s, s.contains("dentist"))
        assertTrue(s.startsWith("…") && s.endsWith("…"))
        assertTrue(s.length <= 62)
    }

    @Test
    fun `no match falls back to the start`() {
        val s = LibraryText.snippet("x".repeat(200), "zzz", width = 50)
        assertTrue(s.startsWith("x") && s.endsWith("…"))
    }

    @Test
    fun `fts query strips syntax and makes prefix terms`() {
        assertEquals("don* t* half*", LibraryText.ftsQuery("don't \"half"))
        assertEquals("café*", LibraryText.ftsQuery("Café"))
        assertNull(LibraryText.ftsQuery("\"*-()"))
    }
}
