package com.sassybutler.alarm

import android.content.Context
import android.util.Log
import java.io.Reader

/**
 * Pronunciations in misaki's alphabet (the one Kokoro and KittenTTS share):
 *   1. assets/tts/lexicon_us.tsv: ~174k words, built by tools/kokoro/build_lexicon.py from misaki
 *      (Apache-2.0, LICENSE-misaki.txt);
 *   2. assets/tts/cmu_us.tsv: the ~76k words CMUdict adds beyond it, mostly names ("Kevin", "Paul",
 *      "Sophia" were all letter-ruled before), from KittenML's cmu_misaki_us.json (already in misaki's
 *      alphabet; Apache-2.0, tts/kitten/LICENSE-kittentts.txt). KittenTTS's own front end uses the same
 *      order: misaki first, CMUdict for what misaki lacks.
 *
 * [PhonemeEncoder]'s built-in lists cover only the alarm lines; any other word falls to letter rules.
 * The tables load once per process, on first use, on the caller's thread (synthesis already runs
 * off the main thread); every engine shares them. A missing asset leaves the built-in lists in charge.
 */
class KokoroLexicon(private val context: Context) {

    fun lookup(word: String, dialect: PhonemeEncoder.Dialect): String? = table(context, dialect)[word]

    companion object {
        private const val TAG = "KokoroLexicon"
        private val tables = HashMap<PhonemeEncoder.Dialect, Map<String, String>>()

        @Synchronized
        private fun table(context: Context, dialect: PhonemeEncoder.Dialect): Map<String, String> = tables.getOrPut(dialect) {
            // KittenTTS is US English only; the British list was Kokoro's and is gone.
            if (dialect != PhonemeEncoder.Dialect.EN_US) return@getOrPut emptyMap()
            val merged = HashMap<String, String>(260_000)
            for (asset in listOf("tts/cmu_us.tsv", "tts/lexicon_us.tsv")) {   // later wins: misaki over CMU
                runCatching { context.assets.open(asset).bufferedReader(Charsets.UTF_8).use(::parse) }
                    .onSuccess { merged.putAll(it); Log.d(TAG, "Loaded $asset (${it.size} words)") }
                    .onFailure { Log.w(TAG, "No pronunciation list $asset", it) }
            }
            merged
        }

        /** "word<TAB>phonemes" per line; anything else is skipped. */
        fun parse(reader: Reader): Map<String, String> {
            val map = HashMap<String, String>(200_000)
            reader.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0 && tab < line.length - 1) map[line.substring(0, tab)] = line.substring(tab + 1)
            }
            return map
        }
    }
}
