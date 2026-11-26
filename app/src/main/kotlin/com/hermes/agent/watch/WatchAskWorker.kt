package com.hermes.agent.watch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.repository.ChatRepository
import com.hermes.agent.domain.repository.ConversationRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * Answers one question from the watch: a saved BACKGROUND turn (the same path the local API
 * server uses), streamed back to the watch as it is written. BACKGROUND means tools that need
 * a confirmation are refused rather than waiting on a dialog nobody on the wrist can see.
 */
@HiltWorker
class WatchAskWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val chatRepository: ChatRepository,
    private val conversationRepository: ConversationRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val node = inputData.getString(KEY_NODE) ?: return Result.failure()
        val question = inputData.getString(KEY_QUESTION) ?: return Result.failure()
        val ctx = applicationContext
        WatchLink.pushStatus(ctx, working = true)
        var text = ""
        var lastSent = 0L
        try {
            conversationRepository.ensureConversation(CONVERSATION_ID, CONVERSATION_TITLE)
            var failure: String? = null
            var final: String? = null
            chatRepository.sendMessageOrchestrated(CONVERSATION_ID, prompt(question), ExecutionOrigin.BACKGROUND).collect { event ->
                when (event) {
                    is OrchestratorEvent.ReplyToken -> {
                        text += event.text
                        val now = System.currentTimeMillis()
                        // Twice a second at most: each message wakes the watch's radio.
                        if (now - lastSent > 500) { lastSent = now; WatchLink.reply(ctx, node, text, done = false) }
                    }
                    is OrchestratorEvent.ReplyComplete -> final = event.finalText
                    is OrchestratorEvent.Failed -> failure = event.message
                    else -> Unit
                }
            }
            val answer = (final ?: text).trim()
            if (failure != null) WatchLink.finalReply(ctx, node, answer, error = failure)
            else WatchLink.finalReply(ctx, node, answer.ifBlank { "Done." })
            return Result.success()
        } catch (e: CancellationException) {
            // Replaced by a newer question from the watch (or the system stopped the work).
            throw e
        } catch (t: Throwable) {
            Timber.tag("WatchBridge").w(t, "watch turn failed")
            WatchLink.finalReply(ctx, node, text, error = t.message ?: "Jeeves couldn't answer.")
            return Result.failure()
        } finally {
            WatchLink.pushStatus(ctx, working = false)
        }
    }

    /** Expedited work needs this before Android 12; later versions run it as an expedited job. */
    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(applicationContext)

    companion object {
        /** Expedited work needs a notification before Android 12; shared with [WatchHaWorker]. */
        fun foregroundInfo(context: Context): ForegroundInfo {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Watch questions", NotificationManager.IMPORTANCE_LOW))
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.hermes.agent.R.drawable.ic_stat_jeeves)
                .setContentTitle("Answering your watch")
                .setOngoing(true)
                .build()
            return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }

        const val KEY_NODE = "watch_node"
        const val KEY_QUESTION = "watch_question"
        const val UNIQUE_NAME = "jeeves.watch.ask"
        const val CONVERSATION_ID = "watch-companion"
        const val CONVERSATION_TITLE = "From the watch"
        private const val CHANNEL_ID = "jeeves_watch"
        private const val NOTIFICATION_ID = 9311

        /** The watch reads the answer on a small screen, often aloud: ask for brevity, visibly. */
        fun prompt(question: String) =
            "[From the watch: reply in 1 to 3 short sentences, in the user's language, no tables, lists or code]\n$question"
    }
}
