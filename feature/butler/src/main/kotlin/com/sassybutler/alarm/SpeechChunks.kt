package com.sassybutler.alarm

/**
 * Cuts text into pieces to speak one at a time: the voice can start on the first sentence while
 * the rest is still being written or synthesized. Shared by [ButlerSpeech] (synthesize the next
 * sentence while this one plays) and Talk mode (speak finished sentences before the reply ends).
 * Adapted from AllFather's watch app (MIT, kaishi00 + JusticeFist): licenses/ALLFATHER-LICENSE.txt.
 */
object SpeechChunks {
    /** The first clip may be this short, so the voice starts as soon as possible. */
    const val FIRST_MIN = 15

    /** Later clips wait until they're at least this long: each clip has a fixed start-up cost. */
    const val NEXT_MIN = 40

    /** A clip longer than this is split at a comma or similar (Kokoro truncates past ~510 phonemes). */
    const val MAX_CLIP = 240

    /**
     * Whole sentences in [text] from [from] on. A sentence ends at . ! ? … followed by whitespace,
     * or at a line break. A clip shorter than [FIRST_MIN] (the first) or [NEXT_MIN] (later ones)
     * waits for the next sentence. [final] flushes the rest. Returns the clips and where the
     * unspoken text now starts.
     */
    fun speakable(text: String, from: Int, final: Boolean): Pair<List<String>, Int> {
        val clips = mutableListOf<String>()
        var start = from.coerceIn(0, text.length)
        for (i in start until text.length) {
            val c = text[i]
            val end = c == '\n' || (c in ".!?…" && i + 1 < text.length && text[i + 1].isWhitespace())
            if (!end) continue
            val piece = text.substring(start, i + 1).trim()
            val min = if (from == 0 && clips.isEmpty()) FIRST_MIN else NEXT_MIN
            if (piece.length >= min) { clips += piece; start = i + 1 }
        }
        if (final && text.substring(start).isNotBlank()) { clips += text.substring(start).trim(); start = text.length }
        return clips.flatMap(::bounded) to start
    }

    /** All of [text] as clips, for speaking a finished reply. */
    fun split(text: String): List<String> = speakable(text, 0, final = true).first.filter { it.isNotBlank() }

    /** Splits an over-long clip at the last , ; : or – before [MAX_CLIP], else at a space. */
    internal fun bounded(clip: String): List<String> {
        if (clip.length <= MAX_CLIP) return listOf(clip)
        val out = mutableListOf<String>()
        var rest = clip
        while (rest.length > MAX_CLIP) {
            val window = rest.substring(0, MAX_CLIP)
            val cut = listOf(", ", "; ", ": ", " – ", " — ").maxOf { window.lastIndexOf(it) }
                .takeIf { it > MAX_CLIP / 3 }?.plus(1)
                ?: window.lastIndexOf(' ').takeIf { it > 0 }
                ?: MAX_CLIP
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotBlank()) out += rest
        return out
    }
}
