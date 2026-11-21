package com.sassybutler.alarm

import android.content.Context
import com.jeeves.core.settings.VoiceCatalog as CoreVoiceCatalog

/**
 * Butler-side view of the shared [CoreVoiceCatalog]. This used to be a second copy of the voice
 * list with its own default (bm_george) while Settings used af_heart, so with no voice chosen
 * Settings showed one voice and the alarm spoke another. Everything now reads the core catalog.
 */
object VoiceCatalog {

    val VOICES: List<CoreVoiceCatalog.Voice> get() = CoreVoiceCatalog.VOICES

    fun selected(context: Context): String = CoreVoiceCatalog.selected(context)

    fun select(context: Context, voiceName: String) = CoreVoiceCatalog.select(context, voiceName)

    fun indexOf(voiceName: String): Int = CoreVoiceCatalog.indexOf(voiceName)

    fun isAvailable(context: Context, voiceName: String): Boolean =
        CoreVoiceCatalog.isAvailable(context, voiceName)

    /** British voices are trained on en-gb phonemes; everything else en-us. */
    fun dialectFor(voiceName: String): PhonemeEncoder.Dialect =
        if (voiceName.startsWith("b")) PhonemeEncoder.Dialect.EN_GB
        else PhonemeEncoder.Dialect.EN_US
}
