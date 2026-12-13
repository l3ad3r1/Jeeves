package com.hermes.agent.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.hermes.agent.data.evolution.EvalCaseExporter
import com.hermes.agent.data.evolution.EvolutionSettings
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import com.jeeves.core.util.runCatchingCancellable

/**
 * Sends new evaluation cases to the PC evolution lab through the relay and syncs skills. Runs
 * daily (charging + unmetered network) when opted in on the Feature evolution screen, and once,
 * expedited, for "Send test cases now" ([KEY_MANUAL]); that one used to run on the screen and
 * died with it when the user switched apps and Android reclaimed the memory. Fail-soft: always
 * success, the next run re-sends the window and the relay keeps only what is new.
 */
@HiltWorker
class EvalCaseExportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val exporter: EvalCaseExporter,
    private val labSync: com.hermes.agent.data.evolution.LabSkillSync,
    private val settings: EvolutionSettings,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!settings.current().exportEvalCases && !inputData.getBoolean(KEY_MANUAL, false)) return Result.success()
        try {
            val cases = describe(exporter.export())
            // Skills go up and measured improvements come back in the same daily pass.
            val skills = runCatchingCancellable { labSync.sync() }.fold({ describe(it) }, { "skill sync failed: ${it.message}" })
            settings.recordEvalExport(System.currentTimeMillis(), "$cases; $skills")
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Timber.tag("EvalExport").w(t, "eval export failed")
        }
        return Result.success()
    }

    /** Expedited work needs this before Android 12; later versions run it as an expedited job. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Evolution lab sync", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(com.hermes.agent.R.drawable.ic_stat_jeeves)
            .setContentTitle("Sending test cases to your PC")
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val UNIQUE_NAME = "hermes.feature_evolution.eval_export"
        const val UNIQUE_NAME_NOW = "hermes.feature_evolution.eval_export_now"
        const val KEY_MANUAL = "manual"
        private const val CHANNEL_ID = "hermes_evolution_lab"
        private const val NOTIFICATION_ID = 9007

        fun describe(outcome: EvalCaseExporter.Outcome): String = when (outcome) {
            is EvalCaseExporter.Outcome.Sent -> "${outcome.stored} new of ${outcome.built} case(s) sent"
            EvalCaseExporter.Outcome.NothingToSend -> "No cases in recent use"
            is EvalCaseExporter.Outcome.NoRelay -> outcome.reason
            is EvalCaseExporter.Outcome.Failed -> "Failed: ${outcome.message}"
        }

        fun describe(result: com.hermes.agent.data.evolution.LabSkillSync.Result?): String = when {
            result == null -> "skills not synced (no relay)"
            else -> buildString {
                append("${result.exported} skill(s) shared")
                if (result.applied.isNotEmpty()) append(", improved: ${result.applied.joinToString()}")
                if (result.waiting > 0) append(", ${result.waiting} improvement(s) waiting")
                if (result.rejected > 0) append(", ${result.rejected} refused")
            }
        }
    }
}
