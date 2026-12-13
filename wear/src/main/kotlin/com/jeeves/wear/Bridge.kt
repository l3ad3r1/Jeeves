package com.jeeves.wear

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

// Watch ↔ phone over the Wearable Data Layer. The phone side is app/…/watch/WatchBridge.kt: keep the paths equal.
// Ported from AllFather's Wear OS companion (MIT, kaishi00 + JusticeFist): see licenses/ALLFATHER-LICENSE.txt.
//   watch → phone  message /jeeves/ask     JSON {q}
//   phone → watch  message /jeeves/reply   JSON {text, done, error?}: an empty one on receipt, then as the answer streams
//   phone → watch  data    /jeeves/status  {name, next_title, next_at, working}

const val ASK = "/jeeves/ask"
const val REPLY = "/jeeves/reply"
const val STATUS = "/jeeves/status"

/** What the watch shows: the last exchange and the phone's status. */
object WatchState {
    var name by mutableStateOf("Jeeves")
    var question by mutableStateOf<String?>(null)
    var reply by mutableStateOf("")
    var busy by mutableStateOf(false)
    /** The phone confirmed it has the current question (it is working on it). */
    var acked by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var nextTitle by mutableStateOf<String?>(null)
    var nextAt by mutableLongStateOf(0L)
    var working by mutableStateOf(false)
    /** Bumped when a reply is complete. */
    var finished by mutableIntStateOf(0)
}

object Prefs {
    fun of(context: Context) = context.getSharedPreferences("watch", Context.MODE_PRIVATE)
    fun speak(context: Context) = of(context).getBoolean("speak", true)
    fun setSpeak(context: Context, on: Boolean) = of(context).edit().putBoolean("speak", on).apply()
}

object Phone {
    /** Sends the question to every connected phone node (normally one). False when none is reachable. */
    suspend fun ask(context: Context, text: String): Boolean {
        val payload = JSONObject().put("q", text).toString().toByteArray()
        val nodes = runCatching { Wearable.getNodeClient(context).connectedNodes.await() }.getOrDefault(emptyList())
        if (nodes.isEmpty()) return false
        val client = Wearable.getMessageClient(context)
        return nodes.map { runCatching { client.sendMessage(it.id, ASK, payload).await() }.isSuccess }.any { it }
    }

    /** The status data item, read once (the tile and complication call this; the app gets live updates). */
    suspend fun loadStatus(context: Context) {
        runCatching {
            Wearable.getDataClient(context).dataItems.await().use { items ->
                items.firstOrNull { it.uri.path == STATUS }?.let { apply(DataMapItem.fromDataItem(it).dataMap) }
            }
        }
    }

    /** What the tile and complication show, to tell whether a fresh read changed anything. */
    fun signature() = listOf(WatchState.name, WatchState.nextTitle, WatchState.nextAt, WatchState.working)

    fun apply(map: DataMap) {
        map.getString("name")?.takeIf { it.isNotBlank() }?.let { WatchState.name = it }
        WatchState.nextTitle = map.getString("next_title")?.takeIf { it.isNotBlank() }
        WatchState.nextAt = map.getLong("next_at")
        WatchState.working = map.getBoolean("working")
    }
}

/** Replies and status from the phone, even while the app is closed. */
class PhoneListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == TOGGLE_RESULT) {
            Switches.onResult(String(event.data))
            return
        }
        if (event.path != REPLY) return
        val o = runCatching { JSONObject(String(event.data)) }.getOrNull() ?: return
        val done = o.optBoolean("done")
        WatchState.acked = true
        WatchState.reply = o.optString("text")
        val error = o.optString("error").takeIf { it.isNotBlank() }
        // A late answer replaces the "no answer yet" hint.
        WatchState.error = error ?: WatchState.error.takeIf { WatchState.reply.isEmpty() }
        // Sentence by sentence while the answer is still being written, so the voice starts early.
        if (Prefs.speak(this)) Speaker.stream(this, WatchState.reply, final = done)
        if (done) {
            WatchState.busy = false
            WatchState.finished++
            // Closed app: a finished answer still reaches the wrist.
            if (!MainActivity.visible) Notify.answer(this, WatchState.reply.ifBlank { WatchState.error.orEmpty() })
        }
    }

    override fun onDataChanged(events: DataEventBuffer) {
        events.filter { it.dataItem.uri.path == SWITCHES }.forEach { e ->
            DataMapItem.fromDataItem(e.dataItem).dataMap.getString("json")?.let { json ->
                Switches.apply(json)
                Switches.save(this, json)
            }
            SwitchTile.refresh(this)
        }
        events.filter { it.dataItem.uri.path == STATUS }.forEach { Phone.apply(DataMapItem.fromDataItem(it.dataItem).dataMap) }
        Complication.refresh(this)
        Tile.refresh(this)
    }
}

/**
 * Whole sentences in [text] from [from] on, for speaking while the answer is still being written: a clip
 * ends at . ! ? … (followed by whitespace) or a line break; clips under 40 characters wait for the next one,
 * except the first, which only needs 15, so the voice starts sooner. [final] flushes the rest.
 * Returns the clips and where the unspoken text now starts.
 */
fun speakableClips(text: String, from: Int, final: Boolean): Pair<List<String>, Int> {
    val clips = mutableListOf<String>()
    var start = from.coerceIn(0, text.length)
    for (i in start until text.length) {
        val c = text[i]
        val end = c == '\n' || (c in ".!?…" && i + 1 < text.length && text[i + 1].isWhitespace())
        if (end && text.substring(start, i + 1).trim().length >= (if (from == 0 && clips.isEmpty()) 15 else 40)) {
            clips += text.substring(start, i + 1).trim(); start = i + 1
        }
    }
    if (final && text.substring(start).isNotBlank()) { clips += text.substring(start).trim(); start = text.length }
    return clips to start
}

/** Reads answers aloud with the watch's own TTS, in the watch's language. */
object Speaker {
    private var tts: android.speech.tts.TextToSpeech? = null
    private var ready = false
    private var failed = false
    private val pending = ArrayDeque<String>()
    private var spokenUpTo = 0
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun engine(context: Context): android.speech.tts.TextToSpeech =
        tts ?: android.speech.tts.TextToSpeech(context.applicationContext) { ok ->
            main.post {
                ready = ok == android.speech.tts.TextToSpeech.SUCCESS
                failed = !ready
                if (ready) {
                    tts?.language = java.util.Locale.getDefault()
                    while (pending.isNotEmpty()) say(pending.removeFirst())
                } else {
                    pending.clear()
                }
            }
        }.also { tts = it }

    private fun say(clip: String) {
        tts?.speak(clean(clip), android.speech.tts.TextToSpeech.QUEUE_ADD, null, "clip${clip.hashCode()}")
    }

    /** Markdown marks would be read out loud. */
    private fun clean(s: String) = s.replace(Regex("[*_#`>|]"), "").replace(Regex("\\[(.*?)]\\(.*?\\)"), "$1")

    /** The reply so far: speaks any sentences that are now complete. */
    fun stream(context: Context, text: String, final: Boolean) = main.post {
        if (failed) return@post
        // The final text can be a little shorter than the streamed one (steps joined differently): don't re-read it.
        if (text.length < spokenUpTo) spokenUpTo = text.length
        val (clips, upTo) = speakableClips(text, spokenUpTo, final)
        spokenUpTo = upTo
        if (clips.isEmpty()) return@post
        engine(context)
        clips.forEach { if (ready) say(it) else pending.addLast(it) }
    }

    /** A new question, or reading turned off: stop and forget the last answer. */
    fun reset() = main.post { tts?.stop(); pending.clear(); spokenUpTo = 0; failed = false }
}
