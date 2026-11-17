package com.hermes.agent.data.hamobile

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.hermes.agent.BuildConfig
import com.hermes.agent.data.presence.HttpReply
import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.domain.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** JSON POST to Home Assistant. Implementations throw [IOException] on transport failure. */
interface HaMobileHttp {
    suspend fun postJson(url: String, body: String, bearer: String?): HttpReply
}

/**
 * Real [HaMobileHttp]: a dedicated client with no logging interceptor (the webhook id is part of
 * the path), no redirects, and the embedded tailnet node's proxy for tailnet hosts only.
 */
@Singleton
class OkHttpHaMobileHttp @Inject constructor(
    private val tailnet: TailnetNode,
) : HaMobileHttp {
    private val base: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    override suspend fun postJson(url: String, body: String, bearer: String?): HttpReply = withContext(Dispatchers.IO) {
        // Not "invalid URL: $url": the message would carry the webhook id into a log.
        val httpUrl = url.toHttpUrlOrNull() ?: throw IOException("invalid request")
        val onTailnet = TailnetNode.isTailnetHost(httpUrl.host)
        if (onTailnet && !tailnet.awaitRunning(TAILNET_WAIT_MS)) throw IOException("tailnet node is not running")
        val client = if (onTailnet) tailnet.wrap(base) else base
        val request = Request.Builder().url(httpUrl)
            .apply { bearer?.let { header("Authorization", "Bearer $it") } }
            .post(body.toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { HttpReply(it.code, it.body?.string().orEmpty()) }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        const val TAILNET_WAIT_MS = 15_000L
    }
}

sealed interface HaRegisterResult {
    data object Registered : HaRegisterResult
    data class Failed(val reason: String) : HaRegisterResult
}

/**
 * Registers Jeeves as a `mobile_app` device and reports to it. Every failure is described by a
 * fixed phrase, an HTTP code or an exception class name: never a URL, token or webhook id.
 */
@Singleton
class HaMobileClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: HaMobileStore,
    private val settings: SettingsRepository,
    private val http: HaMobileHttp,
    private val locations: HaMobileLocations,
    private val wifi: HaWifiMonitor,
) {
    private val wifiLock = Mutex()
    private val sendLock = Mutex()

    @Volatile private var lastSentAt = 0L

    /** `POST /api/mobile_app/registrations` with the saved URL and long-lived token. */
    suspend fun register(): HaRegisterResult {
        val s = settings.current()
        val base = HaMobileUrls.base(s.homeAssistantUrl)
            ?: return HaRegisterResult.Failed("Set the Home Assistant URL (http:// or https://) above first")
        val token = s.homeAssistantToken.trim()
        if (token.isEmpty()) return HaRegisterResult.Failed("Save a Home Assistant access token above first")
        val body = HaMobileJson.registration(
            deviceName = store.deviceName,
            deviceId = store.deviceId,
            appVersion = BuildConfig.VERSION_NAME,
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "unknown" },
            model = Build.MODEL.orEmpty().ifBlank { "unknown" },
            osVersion = Build.VERSION.RELEASE.orEmpty(),
        ).toString()
        val reply = try {
            http.postJson(HaMobileUrls.registrations(base), body, token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return HaRegisterResult.Failed("Could not reach Home Assistant (${e.javaClass.simpleName})")
        }
        when (reply.code) {
            200, 201 -> Unit
            401, 403 -> return HaRegisterResult.Failed("Home Assistant refused the access token (HTTP ${reply.code})")
            404 -> return HaRegisterResult.Failed("Home Assistant has no mobile_app integration (HTTP 404); add the Mobile App integration")
            else -> return HaRegisterResult.Failed("Home Assistant answered HTTP ${reply.code}")
        }
        val id = HaMobileJson.webhookIdFromRegistration(reply.body)
            ?: return HaRegisterResult.Failed("Home Assistant's reply had no webhook id")
        if (!store.saveRegistration(id)) return HaRegisterResult.Failed("Could not encrypt the registration on this device, nothing saved")
        store.clearErrors()
        return HaRegisterResult.Registered
    }

    /**
     * Reads one trustworthy fix and sends it, with the battery level. Records the outcome in the
     * store. [force] skips the 45 s throttle that keeps a burst of movement events to one report.
     */
    suspend fun reportLocation(force: Boolean = false, now: () -> Long = System::currentTimeMillis): String =
        sendLock.withLock {
            if (!store.registered) return@withLock "not registered"
            if (!force && now() - lastSentAt < MIN_GAP_MS) return@withLock "throttled"
            if (!locations.hasFine()) return fail("location not allowed", now())
            val fix = try {
                locations.freshFix(now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            HaLocationGate.rejection(fix, now())?.let { return fail(it, now()) }
            fix!!
            val battery = batteryPercent()
            val result = webhook(HaMobileJson.updateLocation(fix, battery))
            when {
                result.code in 200..299 -> {
                    lastSentAt = now()
                    store.recordLocation(now(), fix.accuracyM.toInt())
                    if (battery != null) sendBattery(battery)
                    "sent"
                }
                result.code == 410 -> fail("Home Assistant no longer knows this device: register again", now())
                result.code < 0 -> fail("Home Assistant unreachable", now())
                else -> fail("location report answered HTTP ${result.code}", now())
            }
        }

    /**
     * Sends the Wi-Fi sensors once: registers them first when HA does not know them yet (also for a
     * registration made before they existed), otherwise updates. True when HA took it, or when there
     * is nothing to send because the device is not registered.
     */
    suspend fun reportWifi(): Boolean = wifiLock.withLock {
        if (!store.registered) return@withLock true
        val state = wifi.current()
        if (!store.wifiSensorsRegistered) {
            val a = webhook(HaMobileJson.registerWifiSsidSensor(state))
            val b = if (a.code in 200..299) webhook(HaMobileJson.registerWifiConnectedSensor(state)) else a
            val ok = a.code in 200..299 && b.code in 200..299
            if (ok) store.wifiSensorsRegistered = true
            return@withLock ok
        }
        val r = webhook(HaMobileJson.updateWifiSensors(state))
        if (r.code !in 200..299) return@withLock false
        if (HaMobileJson.sensorNotRegistered(r.body)) {
            store.wifiSensorsRegistered = false
            return@withLock false
        }
        true
    }

    /**
     * [reportWifi] with a few retries, because a Wi-Fi drop is exactly when the tailnet path is
     * re-establishing over mobile data. Each attempt reads the Wi-Fi afresh, so a later change wins.
     */
    suspend fun reportWifiWithRetry(retryDelaysMs: List<Long> = WIFI_RETRY_MS): Boolean {
        if (reportWifi()) return true
        for (d in retryDelaysMs) {
            delay(d)
            if (reportWifi()) return true
        }
        Timber.tag(TAG).w("wifi report gave up")
        return false
    }

    private fun fail(text: String, at: Long): String {
        store.recordLocationError(text, at)
        return text
    }

    private suspend fun sendBattery(percent: Int) {
        if (!store.sensorsRegistered) {
            val r = webhook(HaMobileJson.registerBatterySensor(percent))
            if (r.code in 200..299) store.sensorsRegistered = true
            return
        }
        val r = webhook(HaMobileJson.updateBatterySensor(percent))
        if (r.code in 200..299 && HaMobileJson.sensorNotRegistered(r.body)) store.sensorsRegistered = false
    }

    /** POST to the webhook; a transport failure is code -1. The id never leaves this function in text. */
    private suspend fun webhook(payload: JsonObject): HttpReply {
        val base = HaMobileUrls.base(settings.current().homeAssistantUrl) ?: return HttpReply(-1, "")
        val id = store.webhookId().ifEmpty { return HttpReply(-1, "") }
        return try {
            http.postJson(HaMobileUrls.webhook(base, id), payload.toString(), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Timber.tag(TAG).w("report failed: ${e.javaClass.simpleName}")
            HttpReply(-1, "")
        }
    }

    private fun batteryPercent(): Int? {
        val i: Intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) (level * 100 / scale) else null
    }

    private companion object {
        const val TAG = "HaMobile"
        const val MIN_GAP_MS = 45_000L
        val WIFI_RETRY_MS = listOf(5_000L, 15_000L, 45_000L, 120_000L)
    }
}
