package com.hermes.agent.watch

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import org.json.JSONObject

/**
 * Home Assistant work the watch asked for: publish the switch list, carry out a tap, or report the
 * watch's own location. Messages arrive in a listener that lives only milliseconds, hence a worker.
 */
@HiltWorker
class WatchHaWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val switchboard: WatchSwitchboard,
    private val watchDevice: WatchHaDevice,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val node = inputData.getString(KEY_NODE).orEmpty()
        val payload = runCatching { JSONObject(inputData.getString(KEY_PAYLOAD).orEmpty().ifEmpty { "{}" }) }.getOrDefault(JSONObject())
        when (inputData.getString(KEY_ACTION)) {
            ACTION_REFRESH -> switchboard.publish()
            ACTION_TOGGLE -> {
                val id = payload.optString("id")
                if (id.isNotBlank() && node.isNotBlank()) {
                    switchboard.toggle(node, id, on = payload.optBoolean("on"), confirmed = payload.optBoolean("confirmed"))
                }
            }
            ACTION_LOCATION -> watchDevice.report(payload)
        }
        return Result.success()
    }

    /** Expedited work needs this before Android 12; it never shows on newer phones. */
    override suspend fun getForegroundInfo(): ForegroundInfo = WatchAskWorker.foregroundInfo(applicationContext)

    companion object {
        const val KEY_ACTION = "action"
        const val KEY_NODE = "node"
        const val KEY_PAYLOAD = "payload"
        const val ACTION_REFRESH = "refresh"
        const val ACTION_TOGGLE = "toggle"
        const val ACTION_LOCATION = "location"

        fun enqueue(context: Context, action: String, node: String, payload: String) {
            val request = OneTimeWorkRequestBuilder<WatchHaWorker>()
                .setInputData(workDataOf(KEY_ACTION to action, KEY_NODE to node, KEY_PAYLOAD to payload))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            val wm = WorkManager.getInstance(context)
            when (action) {
                // Taps are never merged or replaced: each one is carried out.
                ACTION_TOGGLE -> wm.enqueue(request)
                // A refresh already queued reads the freshest state anyway.
                ACTION_REFRESH -> wm.enqueueUniqueWork("watch_switches_refresh", ExistingWorkPolicy.KEEP, request)
                // Only the newest location matters.
                else -> wm.enqueueUniqueWork("watch_location", ExistingWorkPolicy.REPLACE, request)
            }
        }
    }
}
