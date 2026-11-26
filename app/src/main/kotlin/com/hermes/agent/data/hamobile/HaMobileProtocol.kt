package com.hermes.agent.data.hamobile

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToInt

/**
 * Everything Jeeves says to and hears from Home Assistant's `mobile_app` integration, as pure
 * functions so it is unit-tested without a device. Field names and types follow HA core's
 * `mobile_app` schemas (http_api.py, webhook.py, device_tracker.py, push_notification.py,
 * websocket_api.py).
 */

/** A location fix, already detached from `android.location.Location`. */
data class HaFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float,
    val timeMs: Long,
    val altitudeM: Double? = null,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
    val verticalAccuracyM: Float? = null,
)

object HaMobileJson {
    const val APP_ID = "com.jeeves.app"
    const val APP_NAME = "Jeeves"
    const val BATTERY_SENSOR_ID = "battery_level"
    const val WIFI_SSID_SENSOR_ID = "wifi_ssid"
    const val WIFI_CONNECTED_SENSOR_ID = "wifi_connected"

    /** `POST /api/mobile_app/registrations`. `device_id` is ours and stable, so a re-registration is recognisable. */
    fun registration(
        deviceName: String,
        deviceId: String,
        appVersion: String,
        manufacturer: String,
        model: String,
        osVersion: String,
        /** False for a device that never opens the push WebSocket (the watch reports through the phone). */
        pushChannel: Boolean = true,
    ): JsonObject = buildJsonObject {
        put("app_id", APP_ID)
        put("app_name", APP_NAME)
        put("app_version", appVersion)
        put("device_name", deviceName)
        put("device_id", deviceId)
        put("manufacturer", manufacturer)
        put("model", model)
        put("os_name", "Android")
        put("os_version", osVersion)
        put("supports_encryption", false)
        // Local push over the WebSocket: no Firebase, no push_url.
        if (pushChannel) put("app_data", buildJsonObject { put("push_websocket_channel", true) })
    }

    /**
     * `update_location`. HA wants gps_accuracy as a float, battery/speed/course/vertical_accuracy as
     * non-negative ints and altitude as a float; absent values are left out, never sent as null or 0.
     */
    fun updateLocation(fix: HaFix, batteryPercent: Int?): JsonObject = buildJsonObject {
        put("type", "update_location")
        put("data", buildJsonObject {
            putJsonArray("gps") { add(JsonPrimitive(fix.latitude)); add(JsonPrimitive(fix.longitude)) }
            put("gps_accuracy", fix.accuracyM.coerceAtLeast(0f).toDouble())
            batteryPercent?.takeIf { it in 0..100 }?.let { put("battery", it) }
            fix.speedMps?.takeIf { it.isFinite() && it >= 0f }?.let { put("speed", it.roundToInt()) }
            fix.altitudeM?.takeIf { it.isFinite() }?.let { put("altitude", it) }
            fix.bearingDeg?.takeIf { it.isFinite() && it >= 0f }?.let { put("course", it.roundToInt() % 360) }
            fix.verticalAccuracyM?.takeIf { it.isFinite() && it >= 0f }?.let { put("vertical_accuracy", it.roundToInt()) }
        })
    }

    fun registerBatterySensor(percent: Int): JsonObject = buildJsonObject {
        put("type", "register_sensor")
        put("data", buildJsonObject {
            put("unique_id", BATTERY_SENSOR_ID)
            put("name", "Battery Level")
            put("type", "sensor")
            put("device_class", "battery")
            put("state_class", "measurement")
            put("unit_of_measurement", "%")
            put("entity_category", "diagnostic")
            put("icon", "mdi:battery")
            put("state", percent)
        })
    }

    fun updateBatterySensor(percent: Int): JsonObject = buildJsonObject {
        put("type", "update_sensor_states")
        put("data", buildJsonArray {
            add(buildJsonObject {
                put("unique_id", BATTERY_SENSOR_ID)
                put("type", "sensor")
                put("state", percent)
                put("icon", "mdi:battery")
            })
        })
    }

    /** `register_sensor` for the SSID sensor. HA answers success again for a unique_id it already has. */
    fun registerWifiSsidSensor(w: HaWifiState): JsonObject = buildJsonObject {
        put("type", "register_sensor")
        put("data", buildJsonObject {
            put("unique_id", WIFI_SSID_SENSOR_ID)
            put("name", "Wi-Fi SSID")
            put("type", "sensor")
            put("icon", w.icon)
            put("state", w.ssid)
        })
    }

    fun registerWifiConnectedSensor(w: HaWifiState): JsonObject = buildJsonObject {
        put("type", "register_sensor")
        put("data", buildJsonObject {
            put("unique_id", WIFI_CONNECTED_SENSOR_ID)
            put("name", "Wi-Fi connected")
            put("type", "binary_sensor")
            put("device_class", "connectivity")
            put("icon", w.icon)
            put("state", w.connected)
        })
    }

    /** One `update_sensor_states` carrying both Wi-Fi sensors, so they never disagree in HA. */
    fun updateWifiSensors(w: HaWifiState): JsonObject = buildJsonObject {
        put("type", "update_sensor_states")
        put("data", buildJsonArray {
            add(buildJsonObject {
                put("unique_id", WIFI_SSID_SENSOR_ID); put("type", "sensor"); put("state", w.ssid); put("icon", w.icon)
            })
            add(buildJsonObject {
                put("unique_id", WIFI_CONNECTED_SENSOR_ID); put("type", "binary_sensor"); put("state", w.connected); put("icon", w.icon)
            })
        })
    }

    /** True when a sensor-states reply says a sensor is unknown to HA (it was never registered, or HA lost it). */
    fun sensorNotRegistered(body: String): Boolean = runCatching {
        Json.parseToJsonElement(body).jsonObject.values.any { v ->
            (v as? JsonObject)?.get("error")?.jsonObject?.get("code")?.jsonPrimitive?.contentOrNull == "not_registered"
        }
    }.getOrDefault(false)

    /** The webhook id from a registration reply, or null when the body is not what HA documents. */
    fun webhookIdFromRegistration(body: String): String? = runCatching {
        Json.parseToJsonElement(body).jsonObject["webhook_id"]?.jsonPrimitive?.contentOrNull
    }.getOrNull()?.takeIf { it.isNotBlank() && it.length <= 128 && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' } }
}

/** What the phone's Wi-Fi looks like, in the exact terms reported to HA. */
data class HaWifiState(val connected: Boolean, val ssid: String) {
    val icon: String get() = if (connected) "mdi:wifi" else "mdi:wifi-off"

    companion object {
        const val NOT_CONNECTED = "not_connected"
        const val UNKNOWN = "unknown"
        val DISCONNECTED = HaWifiState(false, NOT_CONNECTED)

        /** On Wi-Fi; [rawSsid] is what Android reported (possibly quoted or redacted). */
        fun connected(rawSsid: String?): HaWifiState = HaWifiState(true, normalizeSsid(rawSsid) ?: UNKNOWN)

        /** Strips the quotes Android puts around an SSID; null for a redacted, blank or missing one. */
        fun normalizeSsid(raw: String?): String? {
            var s = raw?.trim() ?: return null
            if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s = s.substring(1, s.length - 1)
            if (s.isEmpty() || s.equals("<unknown ssid>", ignoreCase = true)) return null
            return s
        }
    }
}

/** Where to send things, derived from the saved Home Assistant URL. */
object HaMobileUrls {
    /** The saved URL without a trailing slash, or null when it is not an http(s) URL. */
    fun base(saved: String): String? {
        val t = saved.trim().trimEnd('/')
        return t.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    fun registrations(base: String) = "$base/api/mobile_app/registrations"

    fun webhook(base: String, id: String) = "$base/api/webhook/$id"

    /** `ws[s]://host/api/websocket`, keeping any path prefix the user's URL has. */
    fun websocket(base: String): String =
        (if (base.startsWith("https://", true)) "wss://" + base.substring(8) else "ws://" + base.substring(7)) + "/api/websocket"

    /** The same over a loopback forward ("127.0.0.1:port") reaching a plain-HTTP tailnet host. */
    fun websocketViaForward(forwardAddr: String) = "ws://$forwardAddr/api/websocket"
}

/** What HA asked the phone to do with one pushed notification. */
sealed interface HaPush {
    /** HA tells us to confirm delivery within 10 s or it tears the channel down (push_notification.py). */
    val confirmId: String?

    data class Show(
        val title: String,
        val message: String,
        val tag: String?,
        val channel: String,
        val high: Boolean,
        val clickAction: String?,
        override val confirmId: String?,
    ) : HaPush {
        /** Android fixes a channel's importance when it is first created, so importance is part of the id. */
        val channelId: String get() = "ha_" + slug(channel) + if (high) "_high" else ""
    }

    data class Clear(val tag: String, override val confirmId: String?) : HaPush
    data class RequestLocation(override val confirmId: String?) : HaPush
    data class Ignored(override val confirmId: String?) : HaPush

    companion object {
        const val DEFAULT_CHANNEL = "General"

        fun slug(name: String): String =
            name.lowercase().map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").replace(Regex("_+"), "_").trim('_').ifEmpty { "general" }.take(40)

        /** Parses the event body HA pushes: `message`, optional `title`, optional `data`, and `hass_confirm_id`. */
        fun parse(event: JsonObject): HaPush {
            val confirm = event["hass_confirm_id"].str()
            val data = event["data"] as? JsonObject
            val message = event["message"].str().orEmpty()
            when (message) {
                "clear_notification" -> {
                    val tag = data?.get("tag").str()
                    return if (tag.isNullOrEmpty()) Ignored(confirm) else Clear(tag, confirm)
                }
                "request_location_update" -> return RequestLocation(confirm)
            }
            // Other commands (command_*, remove_channel, ...) are not notifications.
            if (message.startsWith("command_") || message == "remove_channel") return Ignored(confirm)
            val title = event["title"].str().orEmpty().ifEmpty { "Home Assistant" }
            if (message.isEmpty()) return Ignored(confirm)
            val importance = data?.get("importance").str()?.lowercase()
            val priority = data?.get("priority").str()?.lowercase()
            val high = priority == "high" || importance == "high" || importance == "max"
            val click = (data?.get("clickAction").str() ?: data?.get("url").str())?.takeIf { it.isNotBlank() }
            return Show(
                title = title,
                message = message,
                tag = data?.get("tag").str()?.takeIf { it.isNotEmpty() },
                channel = data?.get("channel").str()?.takeIf { it.isNotBlank() }?.take(60) ?: DEFAULT_CHANNEL,
                high = high,
                clickAction = click,
                confirmId = confirm,
            )
        }

        private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
    }
}

/** What the WebSocket loop must do after one frame. */
sealed interface HaWsAction {
    data class Send(val text: String) : HaWsAction
    data object Subscribed : HaWsAction
    data class Push(val push: HaPush) : HaWsAction

    /** The token was refused: do not retry, HA may ban repeated failures. */
    data object AuthInvalid : HaWsAction
    data class SubscribeFailed(val code: String) : HaWsAction
}

/**
 * One WebSocket conversation with HA: auth, then `mobile_app/push_notification_channel`, then
 * events. Holds the token only to write the auth frame; it has no `toString` that prints it.
 */
class HaPushProtocol(private val token: String, private val webhookId: String) {
    private var nextId = 1
    private var subscribeId = -1

    fun onMessage(text: String): List<HaWsAction> {
        val obj = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        return when (obj["type"].asString()) {
            "auth_required" -> listOf(HaWsAction.Send(buildJsonObject {
                put("type", "auth"); put("access_token", token)
            }.toString()))
            "auth_ok" -> {
                subscribeId = nextId++
                listOf(HaWsAction.Send(buildJsonObject {
                    put("id", subscribeId)
                    put("type", "mobile_app/push_notification_channel")
                    put("webhook_id", webhookId)
                    put("support_confirm", true)
                }.toString()))
            }
            "auth_invalid" -> listOf(HaWsAction.AuthInvalid)
            "result" -> {
                if (obj["id"].asInt() != subscribeId) return emptyList()
                if (obj["success"]?.jsonPrimitive?.booleanOrNull == true) listOf(HaWsAction.Subscribed)
                else listOf(HaWsAction.SubscribeFailed(
                    (obj["error"] as? JsonObject)?.get("code").asString() ?: "unknown",
                ))
            }
            "event" -> {
                if (obj["id"].asInt() != subscribeId) return emptyList()
                val event = obj["event"] as? JsonObject ?: return emptyList()
                listOf(HaWsAction.Push(HaPush.parse(event)))
            }
            else -> emptyList()
        }
    }

    fun confirmFrame(confirmId: String): String = buildJsonObject {
        put("id", nextId++)
        put("type", "mobile_app/push_notification_confirm")
        put("webhook_id", webhookId)
        put("confirm_id", confirmId)
    }.toString()

    private fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.asInt(): Int? = (this as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
}

/** Reconnect delays: 2 s doubling to a 5 minute cap, plus up to 20% jitter. */
object HaBackoff {
    const val BASE_MS = 2_000L
    const val CAP_MS = 300_000L

    fun delayMs(attempt: Int, jitter: Double = 0.0): Long {
        val shift = attempt.coerceIn(0, 20)
        val base = minOf(CAP_MS, BASE_MS shl shift)
        return (base * (1.0 + 0.2 * jitter.coerceIn(0.0, 1.0))).toLong()
    }
}

/**
 * Keeps a stale or coarse fix from reaching HA: a last-known cell fix can put the phone in
 * `zone.home` for a minute and fire the arrive automation falsely.
 */
object HaLocationGate {
    const val MAX_AGE_MS = 3 * 60_000L
    const val MAX_ACCURACY_M = 200f

    fun acceptable(fix: HaFix, nowMs: Long): Boolean =
        fix.latitude in -90.0..90.0 && fix.longitude in -180.0..180.0 &&
            !(fix.latitude == 0.0 && fix.longitude == 0.0) &&
            fix.accuracyM > 0f && fix.accuracyM <= MAX_ACCURACY_M &&
            nowMs - fix.timeMs in -MAX_AGE_MS..MAX_AGE_MS

    /** The newest acceptable fix (ties go to the more accurate): a minutes-old precise fix from a kilometre back must not beat the one that just woke the app. */
    fun newestAcceptable(fixes: List<HaFix>, nowMs: Long): HaFix? =
        fixes.filter { acceptable(it, nowMs) }.sortedWith(compareByDescending<HaFix> { it.timeMs }.thenBy { it.accuracyM }).firstOrNull()

    fun rejection(fix: HaFix?, nowMs: Long): String? = when {
        fix == null -> "no location fix available"
        acceptable(fix, nowMs) -> null
        fix.accuracyM > MAX_ACCURACY_M -> "fix too coarse (${fix.accuracyM.roundToInt()} m)"
        else -> "fix too old or invalid"
    }
}
