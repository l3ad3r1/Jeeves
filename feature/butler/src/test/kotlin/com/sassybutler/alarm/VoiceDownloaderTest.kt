package com.sassybutler.alarm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceDownloaderTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `an error page is not accepted as the voice pack`() {
        val f = tmp.newFile("voices.bin").apply { writeText("Entry not found") }
        assertFalse(VoiceDownloader.looksLikePack(f))
    }

    @Test
    fun `a small zip is rejected as truncated`() {
        val f = tmp.newFile("voices.bin").apply { writeBytes(byteArrayOf(0x50, 0x4B, 3, 4) + ByteArray(1024)) }
        assertFalse(VoiceDownloader.looksLikePack(f))
    }

    @Test
    fun `a full size zip is accepted`() {
        val f = tmp.newFile("voices.bin")
        f.outputStream().use { out ->
            out.write(byteArrayOf(0x50, 0x4B, 3, 4))
            val block = ByteArray(1024 * 1024)
            repeat(21) { out.write(block) }
        }
        assertTrue(VoiceDownloader.looksLikePack(f))
    }
}
