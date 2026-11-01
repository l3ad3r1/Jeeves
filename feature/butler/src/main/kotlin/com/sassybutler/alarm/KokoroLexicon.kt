package com.sassybutler.alarm

import android.content.Context
import android.util.Log
import java.io.Reader

/**
 * Kokoro's own pronunciations for ~180k English words per accent (assets/tts/lexicon_gb.tsv and
 * lexicon_us.tsv, built by tools/kokoro/build_lexicon.py from misaki, Apache-2.0).
 *
 * [PhonemeEncoder]'s built-in lists cover only the alarm lines; any other word was spelled out by
 * letter rules, which mispronounced most of a chat reply and threw off its pitch and tone. Each
 * list loads once, on first use, on the caller's thread (synthesis already runs off the main
 * thread). A missing asset leaves the built-in lists in charge.
 */
class KokoroLexicon(private val context: Context) {

    private val tables = HashMap<PhonemeEncoder.Dialect, Map<String, String>>()

    fun lookup(word: String, dialect: PhonemeEncoder.Dialect): String? = table(dialect)[word]

    @Synchronized
    private fun table(dialect: PhonemeEncoder.Dialect): Map<String, String> = tables.getOrPut(dialect) {
        val asset = if (dialect == PhonemeEncoder.Dialect.EN_GB) "tts/lexicon_gb.tsv" else "tts/lexicon_us.tsv"
        runCatching { context.assets.open(asset).bufferedReader(Charsets.UTF_8).use(::parse) }
            .onSuccess { Log.d(TAG, "Loaded $asset (${it.size} words)") }
            .onFailure { Log.w(TAG, "No pronunciation list $asset; using the built-in one", it) }
            .getOrDefault(emptyMap())
    }

    companion object {
        private const val TAG = "KokoroLexicon"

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
