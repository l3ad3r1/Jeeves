package com.hermes.agent.watch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import timber.log.Timber

// The phone side of the Jeeves watch app (wear/…/Bridge.kt has the same paths; keep them equal).
// Ported from AllFather's Wear OS companion (MIT, kaishi00 + JusticeFist): see licenses/ALLFATHER-LICENSE.txt.
//
//   watch → phone  message /jeeves/ask     JSON {q}
//   phone → watch  message /jeeves/reply   JSON {text, done, error?}: an empty one on receipt, then as the answer streams
//   phone → watch  data    /jeeves/status  {name, next_title, next_at, working, stamp}
//
// A question from the watch runs as a saved BACKGROUND agent turn in one "From the watch" chat,
// so it shows up in the app's conversation list like any other chat.

object WatchPaths {
    const val PREFIX = "/jeeves"
    const val ASK = "/jeeves/ask"
    const val REPLY = "/jeeves/reply"
    const val STATUS = "/jeeves/status"
}

/** Questions from the watch, even while the phone app is closed. */
class WatchListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            WatchSwitchPaths.REFRESH -> return WatchHaWorker.enqueue(applicationContext, WatchHaWorker.ACTION_REFRESH, event.sourceNodeId, "")
            WatchSwitchPaths.TOGGLE -> return WatchHaWorker.enqueue(applicationContext, WatchHaWorker.ACTION_TOGGLE, event.sourceNodeId, String(event.data))
            WatchDevicePaths.LOCATION -> return WatchHaWorker.enqueue(applicationContext, WatchHaWorker.ACTION_LOCATION, event.sourceNodeId, String(event.data))
        }
        if (event.path != WatchPaths.ASK) return
        val payload = String(event.data)
        val question = runCatching { JSONObject(payload).optString("q") }.getOrNull()?.takeIf { it.isNotBlank() } ?: payload
        if (question.isBlank()) return
        Timber.tag("WatchBridge").i("question from watch (%d chars)", question.length)
        // Tell the watch the phone has it, so a long turn isn't mistaken for a dead link.
        WatchLink.reply(applicationContext, event.sourceNodeId, "", done = false)
        // A turn can take minutes, far longer than this callback lives: hand it to expedited work.
        val request = OneTimeWorkRequestBuilder<WatchAskWorker>()
            .setInputData(workDataOf(WatchAskWorker.KEY_NODE to event.sourceNodeId, WatchAskWorker.KEY_QUESTION to question))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        // A newer question replaces one still running: the watch only shows the latest exchange.
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(WatchAskWorker.UNIQUE_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}

/** Sends replies and the tile/complication status to the watch. */
object WatchLink {
    const val NAME = "Jeeves"

    fun reply(context: Context, node: String, text: String, done: Boolean, error: String? = null) =
        Wearable.getMessageClient(context).sendMessage(node, WatchPaths.REPLY, body(text, done, error))
            .addOnFailureListener { Timber.tag("WatchBridge").w(it, "reply not delivered") }

    /** The last message of an answer: awaited, so the work doesn't end (and the process die) before it leaves. */
    suspend fun finalReply(context: Context, node: String, text: String, error: String? = null) {
        runCatching { reply(context, node, text, done = true, error = error).await() }
    }

    private fun body(text: String, done: Boolean, error: String?) =
        JSONObject().put("text", text).put("done", done).apply { error?.let { put("error", it) } }.toString().toByteArray()

    /** The status the tile and complication read: name, the next calendar event (with permission) and whether Jeeves is working. */
    suspend fun pushStatus(context: Context, working: Boolean) {
        runCatching {
            val (title, at) = nextEvent(context) ?: (null to 0L)
            val req = PutDataMapRequest.create(WatchPaths.STATUS).apply {
                dataMap.putString("name", NAME)
                dataMap.putString("next_title", title.orEmpty())
                dataMap.putLong("next_at", at)
                dataMap.putBoolean("working", working)
                // A data item only reaches the watch when it changes; the stamp also refreshes the next event.
                dataMap.putLong("stamp", System.currentTimeMillis() / 60_000)
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
        }.onFailure { Timber.tag("WatchBridge").d(it, "status not pushed") }
    }

    /** The next timed event in the coming two days, when the user has granted calendar access. */
    private fun nextEvent(context: Context): Pair<String, Long>? {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val now = System.currentTimeMillis()
        val cols = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY)
        return runCatching {
            CalendarContract.Instances.query(context.contentResolver, cols, now, now + 2 * 86_400_000L)?.use { c ->
                var best: Pair<String, Long>? = null
                while (c.moveToNext()) {
                    if (c.getInt(2) == 1) continue
                    val begin = c.getLong(1)
                    if (begin >= now && (best == null || begin < best.second)) best = (c.getString(0) ?: "Event") to begin
                }
                best
            }
        }.getOrNull()
    }
}
