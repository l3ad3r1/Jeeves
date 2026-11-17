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
import com.hermes.agent.data.hamobile.HaMobileClient
import com.hermes.agent.data.hamobile.HaMobileStore
import com.hermes.agent.data.hamobile.HaPushChannel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Hosts the Home Assistant push WebSocket. Runs only while Jeeves is registered as a Home
 * Assistant mobile_app device; the persistent notification is minimum-prominence and says whether
 * the channel is connected. Typed `remoteMessaging`, which (unlike `dataSync`) has no time limit
 * and may be started from BOOT_COMPLETED.
 */
@AndroidEntryPoint
class HaMobileService : Service() {

    @Inject lateinit var channel: HaPushChannel
    @Inject lateinit var store: HaMobileStore
    @Inject lateinit var client: HaMobileClient

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var statusJob: Job? = null
    private var networkJob: Job? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !store.registered) {
            // startForegroundService() obliges a startForeground() call even when we are leaving.
            runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification("Stopping"), type()) }
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(STATE_CONNECTING), type())
        if (loop?.isActive != true) {
            loop = scope.launch {
                runCatching { channel.runForever(this) }
                    .onFailure { Timber.tag(TAG).w("push loop ended: ${it.javaClass.simpleName}") }
                // Ended for good (token rejected, device removed, unregistered): leave quietly.
                store.setConnected(false)
                stopSelf()
            }
            statusJob = scope.launch {
                store.connected.collectLatest { connected ->
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, notification(if (connected) STATE_CONNECTED else STATE_CONNECTING))
                }
            }
            registerNetworkCallback()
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
                networkJob?.cancel()
                networkJob = scope.launch {
                    delay(NETWORK_SETTLE_MS)
                    runCatching { client.reportLocation(force = true) }
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
            .onSuccess { callback = cb }
            .onFailure { Timber.tag(TAG).w("network callback not registered: ${it.javaClass.simpleName}") }
    }

    private fun type() =
        if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Home Assistant link", NotificationManager.IMPORTANCE_LOW).apply {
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
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        callback?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        store.setConnected(false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "HaMobile"
        const val CHANNEL_ID = "jeeves_ha_mobile"
        const val NOTIFICATION_ID = 9032
        const val ACTION_STOP = "com.jeeves.app.action.HA_MOBILE_STOP"
        private const val STATE_CONNECTED = "Connected: notifications will arrive"
        private const val STATE_CONNECTING = "Connecting..."
        private const val NETWORK_SETTLE_MS = 5_000L

        /** Starts the service; false when Android refuses (app in the background without an exemption). */
        fun start(context: Context): Boolean = runCatching {
            ContextCompat.startForegroundService(context, Intent(context, HaMobileService::class.java))
        }.onFailure { Timber.tag(TAG).w("service not started: ${it.javaClass.simpleName}") }.isSuccess

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, HaMobileService::class.java)) }
        }
    }
}
