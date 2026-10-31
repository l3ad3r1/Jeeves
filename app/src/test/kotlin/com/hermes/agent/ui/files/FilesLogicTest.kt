package com.hermes.agent.ui.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FilesLogicTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `folders first then names, hidden files left out`() {
        val root = tmp.newFolder("ws")
        File(root, "b.txt").writeText("b")
        File(root, "A.pdf").writeText("a")
        File(root, "zdir").mkdir()
        File(root, ".secret").writeText("x")
        assertEquals(listOf("zdir", "A.pdf", "b.txt"), FilesLogic.list(root).map { it.name })
    }

    @Test
    fun `navigation never leaves the workspace`() {
        val root = tmp.newFolder("ws")
        val sub = File(root, "sub").apply { mkdir() }
        assertTrue(FilesLogic.isInside(root, sub))
        assertTrue(FilesLogic.isInside(root, root))
        assertFalse(FilesLogic.isInside(root, root.parentFile!!))
        assertFalse(FilesLogic.isInside(root, File(sub, "../..")))
    }

    @Test
    fun `picked names cannot escape the folder and clashes are numbered`() {
        val root = tmp.newFolder("ws")
        assertEquals("evil.sh", FilesLogic.safeName("../../evil.sh"))
        assertEquals("passwd", FilesLogic.safeName("/etc/passwd"))
        assertEquals("imported", FilesLogic.safeName("..."))
        File(root, "form.pdf").writeText("1")
        File(root, "form (2).pdf").writeText("2")
        assertEquals("form (3).pdf", FilesLogic.freeName(root, "form.pdf").name)
        assertEquals("notes", FilesLogic.freeName(root, "notes").name)
    }
}
