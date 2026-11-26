package com.hermes.agent.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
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
import com.hermes.agent.data.presence.HaPresenceReprobeScheduler
import com.hermes.agent.data.presence.HaPresenceRunner
import com.hermes.agent.data.presence.HaPresenceStore
import com.hermes.agent.receiver.HaPresenceReceiver
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One Home Assistant presence check, run by the network callback (expedited), by the delayed
 * re-probe inside the "left" debounce window, and by the 15-minute safety net. All the logic is in
 * [HaPresenceRunner]; this only hosts it. It always succeeds: a failed report is recorded in the
 * "Last result" line and retried by the next run, never by WorkManager's backoff.
 */
@HiltWorker
class HaPresenceWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val runner: HaPresenceRunner,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        try {
            runner.run(force = inputData.getBoolean(KEY_FORCE, false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Class name only: a message could carry a request URL.
            Timber.tag("HaPresence").w("check failed: ${e.javaClass.simpleName}")
        }
        return Result.success()
    }

    /** Expedited work needs this before Android 12; later versions run it as an expedited job. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Home presence check", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(com.hermes.agent.R.drawable.ic_stat_jeeves)
            .setContentTitle("Checking whether you are home")
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val UNIQUE_CHECK = "ha_presence_check"
        const val UNIQUE_REPROBE = "ha_presence_reprobe"
        const val UNIQUE_PERIODIC = "ha_presence_periodic"
        const val KEY_FORCE = "force"
        const val PERIODIC_MINUTES = 15L
        private const val CHANNEL_ID = "jeeves_ha_presence"
        private const val NOTIFICATION_ID = 9011
    }
}

/**
 * Owns every moving part of the feature: the system network callback, the expedited check, the
 * delayed re-probe and the periodic safety net. [updateSchedule] is the only place that turns them
 * on or off, and off cancels all of them, so the switch is the whole kill switch.
 *
 * Built by hand in [HaPresenceReceiver] (a manifest receiver has no Hilt), hence the plain constructor.
 */
@Singleton
class HaPresenceScheduler(
    private val context: Context,
    private val workManager: WorkManager,
    private val store: HaPresenceStore,
) : HaPresenceReprobeScheduler {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        store: HaPresenceStore,
    ) : this(context, WorkManager.getInstance(context), store)

    /** Re-applies the stored switch (cold start, boot, app update). */
    fun apply() = updateSchedule(store.enabled)

    fun updateSchedule(enabled: Boolean) {
        if (enabled) {
            registerNetworkCallback()
            val periodic = PeriodicWorkRequestBuilder<HaPresenceWorker>(HaPresenceWorker.PERIODIC_MINUTES, TimeUnit.MINUTES).build()
            workManager.enqueueUniquePeriodicWork(HaPresenceWorker.UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        } else {
            unregisterNetworkCallback()
            workManager.cancelUniqueWork(HaPresenceWorker.UNIQUE_PERIODIC)
            workManager.cancelUniqueWork(HaPresenceWorker.UNIQUE_CHECK)
            workManager.cancelUniqueWork(HaPresenceWorker.UNIQUE_REPROBE)
        }
    }

    /**
     * An expedited check now. REPLACE: the newest event wins, and a run cut short leaves its snapshot
     * unsaved, so the next run redoes it. Expedited work cannot be delayed, so [scheduleReprobe]
     * is a separate, ordinary request.
     */
    fun enqueueCheck(force: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<HaPresenceWorker>()
            .setInputData(Data.Builder().putBoolean(HaPresenceWorker.KEY_FORCE, force).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        workManager.enqueueUniqueWork(HaPresenceWorker.UNIQUE_CHECK, ExistingWorkPolicy.REPLACE, request)
    }

    override fun scheduleReprobe(delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<HaPresenceWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(HaPresenceWorker.UNIQUE_REPROBE, ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * Asks the system to wake the app (even a dead process) when a Wi-Fi network with internet
     * appears or disappears. The system holds the registration; it is lost on force-stop, reboot and
     * app update, which is why [apply] runs at app start, on boot and on package replace.
     * Registering a second time replaces the first, so this is idempotent.
     */
    fun registerNetworkCallback() {
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, networkPendingIntent(create = true) ?: return)
        }.onFailure { Timber.tag("HaPresence").w("could not register the network callback: ${it.javaClass.simpleName}") }
    }

    fun unregisterNetworkCallback() {
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
            // NO_CREATE: with the feature off and never used there is nothing registered, so do not mint a PendingIntent for it.
            cm.unregisterNetworkCallback(networkPendingIntent(create = false) ?: return)
        }.onFailure { Timber.tag("HaPresence").w("could not unregister the network callback: ${it.javaClass.simpleName}") }
    }

    /**
     * The system adds the network to this intent when it fires, so it must be mutable; it is
     * explicit (our own non-exported receiver), which Android 14+ requires for mutable intents.
     */
    private fun networkPendingIntent(create: Boolean): PendingIntent? {
        val intent = Intent(context, HaPresenceReceiver::class.java).setAction(HaPresenceReceiver.ACTION_NETWORK)
        val flags = PendingIntent.FLAG_MUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    private companion object {
        const val REQUEST_CODE = 9011
    }
}
