package com.hermes.agent.watch

import android.content.Context
import com.hermes.agent.data.hamobile.HaFix
import com.hermes.agent.data.hamobile.HaLocationGate
import com.hermes.agent.data.hamobile.HaMobileHttp
import com.hermes.agent.data.hamobile.HaMobileJson
import com.hermes.agent.data.hamobile.HaMobileStore
import com.hermes.agent.data.hamobile.HaMobileUrls
import com.hermes.agent.data.presence.HttpReply
import com.hermes.agent.data.settings.KeystoreSecretCipher
import com.hermes.agent.domain.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

// The watch as its own Home Assistant device ("Jeeves Watch", device_tracker.jeeves_watch), so its
// GPS is a second, independent opinion of where you are for presence automations.
//
//   watch → phone  message /jeeves/location  JSON {lat, lon, acc, t, alt?, speed?, bearing?, battery?,
//                                                  manufacturer, model, os}
//
// The watch sends only fixes from its own GPS receiver - never the fused/network location a paired
// watch borrows from the phone, which would just repeat the phone. It reports through the phone (it
// has no network of its own when on Bluetooth), so it reports nothing while the phone is away.

object WatchDevicePaths {
    const val LOCATION = "/jeeves/location"
}

/** A watch location message, or null when it is not one. */
internal fun watchFix(o: JSONObject): HaFix? {
    if (!o.has("lat") || !o.has("lon") || !o.has("acc") || !o.has("t")) return null
    return HaFix(
        latitude = o.optDouble("lat"),
        longitude = o.optDouble("lon"),
        accuracyM = o.optDouble("acc").toFloat(),
        timeMs = o.optLong("t"),
        altitudeM = o.optDouble("alt").takeIf { o.has("alt") && it.isFinite() },
        speedMps = o.optDouble("speed").toFloat().takeIf { o.has("speed") && it.isFinite() },
        bearingDeg = o.optDouble("bearing").toFloat().takeIf { o.has("bearing") && it.isFinite() },
    )
}

@Singleton
class WatchHaDevice internal constructor(
    private val phone: HaMobileStore,
    /** The watch's own registration: the same store, kept in its own preferences file. */
    val store: HaMobileStore,
    private val settings: SettingsRepository,
    private val http: HaMobileHttp,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        phone: HaMobileStore,
        settings: SettingsRepository,
        http: HaMobileHttp,
    ) : this(
        phone,
        HaMobileStore(context.getSharedPreferences("ha_watch_device", Context.MODE_PRIVATE), KeystoreSecretCipher()),
        settings,
        http,
    )

    private val lock = Mutex()

    /** Registers the watch on its first fix (once the phone itself is registered), then reports the fix. */
    suspend fun report(o: JSONObject, now: Long = System.currentTimeMillis()): String = lock.withLock {
        val fix = watchFix(o) ?: return@withLock "not a location"
        if (!phone.registered) return@withLock "phone not registered with Home Assistant"
        HaLocationGate.rejection(fix, now)?.let { store.recordLocationError("watch: $it", now); return@withLock it }
        if (!store.registered) register(o)?.let { store.recordLocationError(it, now); return@withLock it }
        val battery = o.optInt("battery", -1).takeIf { it in 0..100 }
        val r = webhook(HaMobileJson.updateLocation(fix, battery))
        val outcome = when {
            r.code in 200..299 -> {
                store.recordLocation(now, fix.accuracyM.toInt())
                if (battery != null) sendBattery(battery)
                "sent"
            }
            r.code == 410 -> {
                // HA deleted the device: forget it, and the next fix registers a fresh one.
                store.clearRegistration()
                "Home Assistant no longer knows the watch"
            }
            r.code < 0 -> "Home Assistant unreachable"
            else -> "watch location answered HTTP ${r.code}"
        }
        if (outcome != "sent") store.recordLocationError(outcome, now)
        Timber.tag(TAG).i("watch location: %s (accuracy %d m)", outcome, fix.accuracyM.toInt())
        outcome
    }

    private suspend fun register(o: JSONObject): String? {
        val s = settings.current()
        val base = HaMobileUrls.base(s.homeAssistantUrl) ?: return "Home Assistant URL not set"
        val token = s.homeAssistantToken.trim().ifEmpty { return "Home Assistant token not set" }
        if (store.deviceName == HaMobileStore.DEFAULT_NAME) store.deviceName = WATCH_NAME
        val body = HaMobileJson.registration(
            deviceName = store.deviceName,
            deviceId = store.deviceId,
            appVersion = o.optString("app", "watch"),
            manufacturer = o.optString("manufacturer").ifBlank { "unknown" },
            model = o.optString("model").ifBlank { "Wear OS watch" },
            osVersion = o.optString("os"),
            pushChannel = false,
        ).toString()
        val reply = try {
            http.postJson(HaMobileUrls.registrations(base), body, token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return "Could not reach Home Assistant to register the watch"
        }
        if (reply.code !in 200..201) return "Registering the watch answered HTTP ${reply.code}"
        val id = HaMobileJson.webhookIdFromRegistration(reply.body) ?: return "Home Assistant's reply had no webhook id"
        if (!store.saveRegistration(id)) return "Could not encrypt the watch registration"
        Timber.tag(TAG).i("watch registered as %s", store.deviceName)
        return null
    }

    private suspend fun sendBattery(percent: Int) {
        if (!store.sensorsRegistered) {
            if (webhook(HaMobileJson.registerBatterySensor(percent)).code in 200..299) store.sensorsRegistered = true
            return
        }
        val r = webhook(HaMobileJson.updateBatterySensor(percent))
        if (r.code in 200..299 && HaMobileJson.sensorNotRegistered(r.body)) store.sensorsRegistered = false
    }

    private suspend fun webhook(payload: JsonObject): HttpReply {
        val base = HaMobileUrls.base(settings.current().homeAssistantUrl) ?: return HttpReply(-1, "")
        val id = store.webhookId().ifEmpty { return HttpReply(-1, "") }
        return try {
            http.postJson(HaMobileUrls.webhook(base, id), payload.toString(), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            HttpReply(-1, "")
        }
    }

    private companion object {
        const val TAG = "WatchHaDevice"
        const val WATCH_NAME = "Jeeves Watch"
    }
}
