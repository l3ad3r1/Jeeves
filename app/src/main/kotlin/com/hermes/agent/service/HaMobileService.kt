package com.hermes.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.hermes.agent.MainActivity
import com.hermes.agent.R
import com.hermes.agent.data.hamobile.HaLinkState
import com.hermes.agent.data.hamobile.HaMobileClient
import com.hermes.agent.data.hamobile.HaMobileStore
import com.hermes.agent.data.hamobile.HaPushChannel
import com.hermes.agent.data.hamobile.HaWifiMonitor
import com.hermes.agent.data.hamobile.haLinkText
import com.hermes.agent.data.hamobile.haStartFailure
import com.hermes.agent.data.remote.TailnetNode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/**
 * Hosts the Home Assistant push WebSocket. Runs only while Jeeves is registered as a Home
 * Assistant mobile_app device; the persistent notification is minimum-prominence and says what the
 * link is doing right now. Typed `remoteMessaging`, which (unlike `dataSync`) has no time limit
 * and may be started from BOOT_COMPLETED.
 *
 * Location is deliberately not part of this service: nothing here needs the location permission,
 * so a revoked or one-time grant can never stop the socket.
 */
@AndroidEntryPoint
class HaMobileService : Service() {

    @Inject lateinit var channel: HaPushChannel
    @Inject lateinit var store: HaMobileStore
    @Inject lateinit var client: HaMobileClient
    @Inject lateinit var tailnet: TailnetNode
    @Inject lateinit var wifi: HaWifiMonitor
    @Inject lateinit var settingsRepository: com.hermes.agent.domain.settings.SettingsRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var statusJob: Job? = null
    private var networkJob: Job? = null
    private var wifiJob: Job? = null
    private var apiPolicyJob: Job? = null
    private val homeNamesListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ApiHomeNetworks.KEY) scheduleApiServerPolicy()
    }
    private var callback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        createChannel()
        // A new service instance has not connected yet, whatever an earlier one left behind.
        store.setLink(HaLinkState.Connecting)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !store.registered) {
            // startForegroundService() obliges a startForeground() call even when we are leaving.
            runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification("Stopping"), type()) }
            stopSelf()
            return START_NOT_STICKY
        }
        // Must come first: after startForegroundService() Android allows only a few seconds. From a
        // background start (sticky restart after a kill, a worker) it may refuse and throw; that
        // has to end the service quietly and tell the user, never crash the app.
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(haLinkText(store.link.value, System.currentTimeMillis())), type(),
            )
        } catch (t: Throwable) {
            Timber.tag(TAG).w("startForeground refused: ${t.javaClass.simpleName}")
            reportStartFailure(this, t)
            stopSelf()
            return START_NOT_STICKY
        }
        // Running again: drop the "link stopped, open Jeeves" error and its notification.
        store.clearStartFailure()
        getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIFICATION_ID)
        if (loop?.isActive != true) {
            loop = scope.launch {
                // The service must not depend on the UI having started the embedded tailnet node.
                withContext(Dispatchers.IO) { runCatching { tailnet.startIfEnabled() } }
                runCatching { channel.runForever(this) }
                    .onFailure { Timber.tag(TAG).w("push loop ended: ${it.javaClass.simpleName}") }
                // Ended for good (token rejected, device removed, unregistered): leave, and say why.
                val reason = store.state().channelError.ifBlank { "the push loop ended" }
                store.setLink(HaLinkState.Stopped(reason))
                if (store.registered) postAlert(this@HaMobileService, "Home Assistant link stopped: $reason")
                stopSelf()
            }
            statusJob = scope.launch {
                store.link.collectLatest { link ->
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, notification(haLinkText(link, System.currentTimeMillis())))
                }
            }
            registerNetworkCallback()
            startWifiReporting()
        }
        return START_STICKY
    }

    /**
     * A new default network (Wi-Fi to mobile data and back) is when "am I home" can change and
     * when a socket on the old network has died: report the location and reconnect at once.
     */
    private fun registerNetworkCallback() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                channel.reconnectNow()
                scheduleWifiReport()
                scheduleApiServerPolicy()
                networkJob?.cancel()
                networkJob = scope.launch {
                    delay(NETWORK_SETTLE_MS)
                    runCatching { client.reportLocation(force = true) }
                }
            }

            // Losing the default network (Wi-Fi off, nothing to fall back on) is also a Wi-Fi change.
            override fun onLost(network: Network) {
                scheduleWifiReport()
                scheduleApiServerPolicy()
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
            .onSuccess { callback = cb }
            .onFailure { Timber.tag(TAG).w("network callback not registered: ${it.javaClass.simpleName}") }
    }

    /**
     * The Wi-Fi sensors: report once now (this also registers them for a registration made before
     * they existed), then on every Wi-Fi connect, disconnect or SSID change.
     */
    private fun startWifiReporting() {
        wifi.listener = { scheduleWifiReport() }
        wifi.start()
        scheduleWifiReport(0L)
        scheduleApiServerPolicy(0L)
        ApiHomeNetworks.prefs(this).registerOnSharedPreferenceChangeListener(homeNamesListener)
    }

    /**
     * Starts or stops the local API server to match the network: on only while on Wi-Fi. Android may
     * refuse a foreground-service start from the background; that is logged and the server then
     * stays off until Jeeves is opened (HermesAppStartup applies the same rule on launch).
     */
    private fun scheduleApiServerPolicy(settleMs: Long = WIFI_SETTLE_MS) {
        apiPolicyJob?.cancel()
        apiPolicyJob = scope.launch {
            delay(settleMs)
            runCatching {
                val switchOn = settingsRepository.current().apiServerEnabled
                val home = ApiHomeNetworks.get(this@HaMobileService)
                if (apiServerWanted(switchOn, wifi.current(), home)) {
                    ApiServerController.start(this@HaMobileService)
                } else if (switchOn) {
                    ApiServerController.stop(this@HaMobileService)
                }
            }.onFailure { Timber.tag(TAG).w("api server policy not applied: ${it.javaClass.simpleName}") }
        }
    }

    /** Debounced and retried; a newer event replaces an older one, which has stale state anyway. */
    private fun scheduleWifiReport(settleMs: Long = WIFI_SETTLE_MS) {
        wifiJob?.cancel()
        wifiJob = scope.launch {
            delay(settleMs)
            runCatching { client.reportWifiWithRetry() }
        }
    }

    private fun type() =
        if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        // IMPORTANCE_MIN: shade only, no status-bar icon. Importance cannot be lowered on an existing
        // channel, hence a new id and removal of the old one.
        getSystemService(NotificationManager::class.java).deleteNotificationChannel(LEGACY_CHANNEL_ID)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Home Assistant link", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Keeps the connection to Home Assistant open so its notifications arrive"
                setShowBadge(false)
            },
        )
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Home Assistant")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_jeeves)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runCatching { ApiHomeNetworks.prefs(this).unregisterOnSharedPreferenceChangeListener(homeNamesListener) }
        wifi.listener = null
        wifi.stop()
        callback?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        running = false
        store.setLink(HaLinkState.Stopped("service stopped"))
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "HaMobile"
        const val CHANNEL_ID = "jeeves_ha_mobile_quiet"
        private const val LEGACY_CHANNEL_ID = "jeeves_ha_mobile"
        const val NOTIFICATION_ID = 9032
        const val ALERT_CHANNEL_ID = "jeeves_ha_mobile_alert"
        const val ALERT_NOTIFICATION_ID = 9034
        const val ACTION_STOP = "com.jeeves.app.action.HA_MOBILE_STOP"
        private const val NETWORK_SETTLE_MS = 5_000L
        private const val WIFI_SETTLE_MS = 1_500L

        /** True while a service instance is alive in this process (set in onCreate, cleared in onDestroy). */
        @Volatile
        var running: Boolean = false
            private set

        /**
         * Starts the service; false when Android refuses (app in the background without an
         * exemption). A refusal is recorded for Settings and answered with an ordinary
         * notification asking the user to open Jeeves; it is never thrown.
         */
        fun start(context: Context): Boolean {
            val app = context.applicationContext
            return try {
                ContextCompat.startForegroundService(app, Intent(app, HaMobileService::class.java))
                true
            } catch (t: Throwable) {
                Timber.tag(TAG).w("service not started: ${t.javaClass.simpleName}")
                reportStartFailure(app, t)
                false
            }
        }

        /** Starts the service unless one is already alive in this process (periodic worker, receivers). */
        fun ensureRunning(context: Context): Boolean = running || start(context)

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, HaMobileService::class.java)) }
            runCatching { context.getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIFICATION_ID) }
        }

        private fun reportStartFailure(context: Context, error: Throwable) {
            val failure = haStartFailure(error)
            // A throwaway store is fine here: only the persisted error has to reach Settings.
            runCatching { HaMobileStore(context.applicationContext).recordChannelError(failure.status, System.currentTimeMillis()) }
            postAlert(context, failure.status)
        }

        /** An ordinary, dismissible notification (not the ongoing one) that opens Jeeves. */
        private fun postAlert(context: Context, text: String) {
            runCatching {
                val app = context.applicationContext
                val nm = app.getSystemService(NotificationManager::class.java)
                if (Build.VERSION.SDK_INT >= 26) {
                    nm.createNotificationChannel(
                        NotificationChannel(ALERT_CHANNEL_ID, "Home Assistant link problems", NotificationManager.IMPORTANCE_DEFAULT),
                    )
                }
                val open = PendingIntent.getActivity(
                    app, 1, Intent(app, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                nm.notify(
                    ALERT_NOTIFICATION_ID,
                    NotificationCompat.Builder(app, ALERT_CHANNEL_ID)
                        .setContentTitle("Home Assistant")
                        .setContentText(text)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                        .setSmallIcon(R.drawable.ic_stat_jeeves)
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .build(),
                )
            }.onFailure { Timber.tag(TAG).w("alert not posted: ${it.javaClass.simpleName}") }
        }
    }
}
