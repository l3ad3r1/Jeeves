package com.hermes.agent.work

import com.hermes.agent.data.today.Watches
import kotlinx.coroutines.flow.first

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hermes.agent.data.proactive.ProactiveNotifier
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.proactive.ProactiveSource
import com.hermes.agent.domain.repository.ChatRepository
import com.hermes.agent.domain.repository.CronRepository
import com.hermes.agent.domain.repository.ConversationRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import timber.log.Timber
import java.time.Duration

/**
 * Executes a single [com.hermes.agent.domain.model.ScheduledTask] via the
 * chat repository, then posts a notification with the result summary.
 *
 * Input data keys:
 *   TASK_ID   — the ScheduledTask id to run
 *   TASK_PROMPT — the natural-language prompt
 *   TASK_LABEL  — display name for the notification
 */
@HiltWorker
class ScheduledTaskWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val chatRepository: ChatRepository,
    private val conversationRepository: ConversationRepository,
    private val cronRepository: CronRepository,
    private val proactiveNotifier: ProactiveNotifier,
) : CoroutineWorker(context, params) {

    companion object {
        const val KEY_TASK_ID     = "task_id"
        const val KEY_TASK_PROMPT = "task_prompt"
        const val KEY_TASK_LABEL  = "task_label"
        const val KEY_TASK_CRON   = "task_cron"
        /** Longest reply a notification carries; Android collapses the rest behind "expand". */
        const val NOTIFICATION_TEXT_LIMIT = 4_000
    }

    override suspend fun doWork(): Result {
        val result = runTask()
        // Whatever happened, the next run goes back to the routine's own clock time.
        inputData.getString(KEY_TASK_CRON)?.let { cron ->
            NextRunAligner.nextCronAt(cron)?.let { next ->
                NextRunAligner.align<ScheduledTaskWorker>(
                    applicationContext, id, inputData,
                    Duration.ofMinutes(CronTiming.periodMinutes(cron)), next,
                )
            }
        }
        return result
    }

    private suspend fun runTask(): Result {
        val taskId     = inputData.getString(KEY_TASK_ID)     ?: return Result.failure()
        val prompt     = inputData.getString(KEY_TASK_PROMPT)  ?: return Result.failure()
        val label      = inputData.getString(KEY_TASK_LABEL)   ?: "Scheduled task"
        val cron       = inputData.getString(KEY_TASK_CRON)

        // Day-of-week gate: a 24h WorkManager period can't express
        // "weekdays only" (0 8 * * 1-5), so the filter is enforced here.
        if (cron != null && !CronTiming.shouldRunNow(cron)) {
            Timber.d("ScheduledTaskWorker: '$label' skipped — day-of-week filter ($cron)")
            return Result.success()
        }

        Timber.d("ScheduledTaskWorker: running '$label'")

        // Kept outside the try so a failed check can leave a watch's last finding as it was.
        val watchTask = Watches.isWatch(prompt)
        var baseline: String? = null

        return try {
            // A watch checks against what the previous run found and stays quiet when nothing
            // changed; any other routine runs its prompt as written.
            val isWatch = watchTask
            val previousFinding = if (isWatch) {
                cronRepository.observe().first().firstOrNull { it.id == taskId }?.lastResult
            } else {
                null
            }
            baseline = previousFinding
            val runPrompt = if (isWatch) Watches.runPrompt(prompt, previousFinding) else prompt

            // Create a throw-away conversation for this run.
            val convId = conversationRepository.createConversation(label)

            // Scheduled work uses the same orchestrator as an interactive turn,
            // but the BACKGROUND policy limits tools that cannot run headlessly.
            val tokens = StringBuilder()
            var finalText: String? = null
            chatRepository.sendMessageOrchestrated(
                conversationId = convId,
                content = runPrompt,
                origin = ExecutionOrigin.BACKGROUND,
            ).collect { event ->
                when (event) {
                    is OrchestratorEvent.ReplyToken -> tokens.append(event.text)
                    is OrchestratorEvent.ReplyComplete -> finalText = event.finalText
                    is OrchestratorEvent.Failed -> throw IllegalStateException(event.message)
                    else -> Unit
                }
            }
            val full = (finalText ?: tokens.toString()).take(NOTIFICATION_TEXT_LIMIT).ifBlank { "Task completed." }
            // Cron history keeps the short form; the notification gets the whole reply so
            // it can expand, and tapping it opens this run's conversation.
            val result = full.take(200)

            if (isWatch && Watches.isNoChange(result)) {
                // Keep the previous finding as the baseline for the next check; no ping, and no
                // chat left behind: an hourly watch would otherwise add about 8,700 a year.
                cronRepository.recordRun(taskId, previousFinding ?: result)
                runCatching { conversationRepository.deleteConversation(convId) }
                return Result.success()
            }
            cronRepository.recordRun(taskId, result)
            // Route through the proactive gate (roadmap v0.12): the annoyance
            // budget may suppress the ping, but the run and its result are
            // already durable in cron history above — quieter, never lost.
            proactiveNotifier.post(ProactiveSource.SCHEDULED_TASK, label, full, conversationId = convId)

            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A stopped worker is not a failed task; do not record it as one.
            throw e
        } catch (e: Exception) {
            Timber.e(e, "ScheduledTaskWorker failed for task $taskId")
            // A watch compares each check with the last finding. An error text saved in its place
            // would be compared next time (a false alert, or a real change missed), so a failed
            // check leaves the finding as it was.
            if (watchTask && baseline != null) {
                cronRepository.recordRun(taskId, baseline!!)
            } else {
                cronRepository.recordRun(taskId, "Error: ${e.message}")
            }
            // No retry: a retry re-runs the whole agent turn (cost, side effects, another
            // conversation) within the period, and most failures repeat anyway. The next
            // scheduled run is the retry.
            Result.success()
        }
    }

}
