package com.hermes.agent.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hermes.agent.data.hamobile.HaMobileClient
import com.hermes.agent.data.hamobile.HaMobileLocations
import com.hermes.agent.data.hamobile.HaMobileStore
import com.hermes.agent.service.HaMobileService
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sends one location report to Home Assistant. Runs from the 15-minute safety net (always sends)
 * and from the movement receiver (throttled by [HaMobileClient]). It always succeeds: a failure is
 * shown in Settings and retried by the next trigger, never by WorkManager's backoff.
 */
@HiltWorker
class HaMobileLocationWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val client: HaMobileClient,
    private val scheduler: HaMobileScheduler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // First, and independent of location: notifications must not depend on a location grant.
        runCatching { scheduler.ensureService() }
            .onFailure { Timber.tag("HaMobile").w("service check failed: ${it.javaClass.simpleName}") }
        try {
            client.reportLocation(force = inputData.getBoolean(KEY_FORCE, true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("HaMobile").w("location report failed: ${e.javaClass.simpleName}")
        }
        // The Wi-Fi sensors ride along, so an event missed while the tailnet was down heals here.
        try {
            client.reportWifi()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("HaMobile").w("wifi report failed: ${e.javaClass.simpleName}")
        }
        return Result.success()
    }

    /** Expedited work needs this before Android 12. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Home Assistant location", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(com.hermes.agent.R.drawable.ic_stat_jeeves)
            .setContentTitle("Updating your location in Home Assistant")
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val UNIQUE_EVENT = "ha_mobile_location"
        const val UNIQUE_PERIODIC = "ha_mobile_location_periodic"
        const val KEY_FORCE = "force"
        const val PERIODIC_MINUTES = 15L
        private const val CHANNEL_ID = "jeeves_ha_mobile_location"
        private const val NOTIFICATION_ID = 9033
    }
}

/**
 * Owns every moving part of the Home Assistant device: the movement request, the 15-minute safety
 * net and the push service. [apply] is the only place that turns them on or off, and unregistered
 * cancels all of them, so the registration is the whole kill switch.
 *
 * Built by hand in `HaMobileReceiver` (a manifest receiver has no Hilt), hence the plain constructor.
 */
@Singleton
class HaMobileScheduler(
    private val context: Context,
    private val workManager: WorkManager,
    private val store: HaMobileStore,
    private val locations: HaMobileLocations,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        store: HaMobileStore,
        locations: HaMobileLocations,
    ) : this(context, WorkManager.getInstance(context), store, locations)

    /** Re-applies the registration (cold start, boot, app update, a permission just granted). */
    fun apply() {
        // A channel left by a test build that tried to hide the link notification (2026-11-26).
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel("jeeves_ha_link_hidden")
        }
        if (store.registered) {
            val periodic = PeriodicWorkRequestBuilder<HaMobileLocationWorker>(HaMobileLocationWorker.PERIODIC_MINUTES, TimeUnit.MINUTES).build()
            workManager.enqueueUniquePeriodicWork(HaMobileLocationWorker.UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, periodic)
            locations.startUpdates()
            if (store.liveLink) HaMobileService.start(context) else HaMobileService.stop(context)
        } else {
            workManager.cancelUniqueWork(HaMobileLocationWorker.UNIQUE_PERIODIC)
            workManager.cancelUniqueWork(HaMobileLocationWorker.UNIQUE_EVENT)
            locations.stopUpdates()
            HaMobileService.stop(context)
        }
    }

    /**
     * Brings the push service back if the process was killed and nothing restarted it. Cheap when
     * it is running. Called by the 15-minute worker and the movement receiver: a background start
     * is allowed for an app on the battery-optimisation allow-list, and refused otherwise, in
     * which case the user is told to open Jeeves.
     */
    fun ensureService() {
        if (store.registered && store.liveLink) HaMobileService.ensureRunning(context)
    }

    /** An expedited report now. KEEP: a run already queued or running reads the freshest fix anyway. */
    fun enqueueLocation(force: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<HaMobileLocationWorker>()
            .setInputData(Data.Builder().putBoolean(HaMobileLocationWorker.KEY_FORCE, force).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        workManager.enqueueUniqueWork(HaMobileLocationWorker.UNIQUE_EVENT, ExistingWorkPolicy.KEEP, request)
    }
}
