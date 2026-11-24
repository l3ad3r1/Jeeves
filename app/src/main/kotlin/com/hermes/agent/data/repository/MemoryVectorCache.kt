package com.hermes.agent.data.repository

import android.content.Context
import com.hermes.agent.data.memory.EmbeddingService
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Memory vectors kept on disk between launches. Without it the first memory search after every
 * launch re-embedded every saved memory: 12 s on the tablet, paid by the first question asked.
 *
 * Each vector is tied to its memory's text ([textKey]), and the whole file to the embedder that
 * made it, identified by the vector it gives a fixed probe sentence: a different model, or the
 * hash fallback when the model is missing, gives a different probe vector and the file is ignored.
 */
@Singleton
class MemoryVectorCache internal constructor(private val file: File) {

    @Inject constructor(@ApplicationContext context: Context) :
        this(File(context.filesDir, "memory_vectors.bin"))

    class Entry(val id: String, val textKey: Long, val vector: FloatArray)

    /** Cached vectors by memory id, or empty if the file is missing, unreadable or from another embedder. */
    suspend fun load(embedder: EmbeddingService): Map<String, Entry> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            val probe = embedder.embed(PROBE)
            DataInputStream(BufferedInputStream(file.inputStream())).use { input ->
                if (input.readInt() != MAGIC) return emptyMap()
                val dim = input.readInt()
                val savedProbe = FloatArray(dim) { input.readFloat() }
                if (dim != probe.size || savedProbe.indices.any { abs(savedProbe[it] - probe[it]) > PROBE_TOLERANCE }) {
                    Timber.tag("MemoryVectorCache").i("embedder changed; cache ignored")
                    return emptyMap()
                }
                val count = input.readInt()
                buildMap(count) {
                    repeat(count) {
                        val id = input.readUTF()
                        val key = input.readLong()
                        put(id, Entry(id, key, FloatArray(dim) { input.readFloat() }))
                    }
                }
            }
        }.onFailure { Timber.tag("MemoryVectorCache").w(it, "cache unreadable") }.getOrDefault(emptyMap())
    }

    suspend fun save(embedder: EmbeddingService, entries: Collection<Entry>) {
        runCatching {
            val probe = embedder.embed(PROBE)
            val tmp = File(file.parentFile, file.name + ".tmp")
            DataOutputStream(BufferedOutputStream(tmp.outputStream())).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(probe.size)
                probe.forEach(out::writeFloat)
                val valid = entries.filter { it.vector.size == probe.size }
                out.writeInt(valid.size)
                for (e in valid) {
                    out.writeUTF(e.id)
                    out.writeLong(e.textKey)
                    e.vector.forEach(out::writeFloat)
                }
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }.onFailure { Timber.tag("MemoryVectorCache").w(it, "cache not saved") }
    }

    companion object {
        private const val MAGIC = 0x4d564331 // "MVC1"
        private const val PROBE = "Jeeves memory vector cache probe sentence."
        private const val PROBE_TOLERANCE = 1e-4f

        /** Identifies a memory's text: a vector is reused only for the exact text it was made from. */
        fun textKey(text: String): Long =
            java.nio.ByteBuffer.wrap(java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray())).long
    }
}
