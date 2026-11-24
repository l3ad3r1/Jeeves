package com.sassybutler.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class KittenEngineTest {
    @Test fun endTokenFramesAreCutAndEdgesFaded() {
        // 10 tokens of 4 frames each = 40 frames over 400 samples -> 10 samples per frame.
        // The end token (last) lasts 4 frames: (4 - 1) * 10 = 30 trailing samples are cut.
        val wav = FloatArray(400) { 0.5f }
        val dur = LongArray(10) { 4L }
        val out = KittenEngine.trimAndFade(wav, dur)
        assertEquals(370, out.size)
        assertEquals(0f, out.first(), 0f)
        assertEquals(0.5f, out[out.size / 2], 0f)
        assertTrue(out.last() < 0.01f)
    }

    @Test fun samplesAreClipped() {
        val out = KittenEngine.trimAndFade(FloatArray(1000) { 3f }, longArrayOf(10, 10, 1))
        assertTrue(out.all { it <= 1f })
    }

    @Test fun tinyOutputIsNotTrimmedToNothing() {
        val out = KittenEngine.trimAndFade(FloatArray(20) { 0.1f }, longArrayOf(1, 9))
        assertTrue(out.isNotEmpty())
    }

    @Test fun parsesAFloat32NpyTable() {
        val rows = 3
        val header = "{'descr': '<f4', 'fortran_order': False, 'shape': ($rows, 256), }".padEnd(118) + "\n"
        val data = ByteBuffer.allocate(rows * 256 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(rows * 256) { data.putFloat(it.toFloat()) }
        val bytes = byteArrayOf(0x93.toByte()) + "NUMPY".toByteArray() + byteArrayOf(1, 0,
            (header.length and 0xFF).toByte(), (header.length shr 8).toByte()) + header.toByteArray() + data.array()
        val table = KittenEngine.parseNpy(bytes)
        assertNotNull(table)
        assertEquals(rows, table!!.size)
        assertEquals(256f, table[1][0], 0f)
    }

    @Test fun rejectsNonFloat32() {
        val header = "{'descr': '<f2', 'fortran_order': False, 'shape': (1, 256), }".padEnd(118) + "\n"
        val bytes = byteArrayOf(0x93.toByte()) + "NUMPY".toByteArray() + byteArrayOf(1, 0, header.length.toByte(), 0) +
            header.toByteArray() + ByteArray(512)
        assertNull(KittenEngine.parseNpy(bytes))
    }

    @Test fun kittenVoiceNamesAreRecognised() {
        assertEquals("pico" to "eleanor", VoiceCatalog.kitten("kitten_pico:eleanor"))
        assertNull(VoiceCatalog.kitten("bm_george"))
        assertNull(VoiceCatalog.kitten("kitten_pico"))
        // Every voice in the picker is a Pico voice that resolves.
        assertTrue(VoiceCatalog.VOICES.all { VoiceCatalog.kitten(it.name)?.first == KittenEngine.FAMILY })
    }

    @Test fun anOldKokoroVoiceFallsBackToOtis() {
        assertEquals("kitten_pico:otis", VoiceCatalog.DEFAULT_VOICE)
        assertEquals("pico" to "otis", VoiceCatalog.kittenOrDefault("bm_george"))
        assertEquals("pico" to "otis", VoiceCatalog.kittenOrDefault("af_heart"))
        assertEquals("pico" to "frank", VoiceCatalog.kittenOrDefault("kitten_pico:frank"))
    }
}
