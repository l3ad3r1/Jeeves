package com.hermes.agent.data.hamobile

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaMobileProtocolTest {

    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun `registration carries the documented fields and asks for the websocket channel`() {
        val r = HaMobileJson.registration("Jeeves", "dev-1", "1.1.8", "samsung", "SM-S928B", "15")
        assertEquals("com.jeeves.app", r["app_id"]!!.jsonPrimitive.content)
        assertEquals("Jeeves", r["app_name"]!!.jsonPrimitive.content)
        assertEquals("Jeeves", r["device_name"]!!.jsonPrimitive.content)
        assertEquals("dev-1", r["device_id"]!!.jsonPrimitive.content)
        assertEquals("Android", r["os_name"]!!.jsonPrimitive.content)
        assertFalse(r["supports_encryption"]!!.jsonPrimitive.boolean)
        assertTrue(r["app_data"]!!.jsonObject["push_websocket_channel"]!!.jsonPrimitive.boolean)
        assertNull(r["app_data"]!!.jsonObject["push_url"])
        for (k in listOf("app_version", "manufacturer", "model", "os_version")) assertNotNull(k, r[k])
    }

    @Test
    fun `update_location uses HA's types and leaves absent values out`() {
        val full = HaMobileJson.updateLocation(
            HaFix(17.385, 78.4867, 12.4f, 0L, altitudeM = 505.5, speedMps = 1.6f, bearingDeg = 359.6f, verticalAccuracyM = 3.2f), 87,
        )
        assertEquals("update_location", full["type"]!!.jsonPrimitive.content)
        val d = full["data"]!!.jsonObject
        assertEquals(listOf(17.385, 78.4867), d["gps"]!!.jsonArray.map { it.jsonPrimitive.double })
        assertEquals(12.4, d["gps_accuracy"]!!.jsonPrimitive.double, 0.01)
        assertEquals(87, d["battery"]!!.jsonPrimitive.int)
        assertEquals(2, d["speed"]!!.jsonPrimitive.int)
        assertEquals(505.5, d["altitude"]!!.jsonPrimitive.double, 0.0)
        assertEquals(0, d["course"]!!.jsonPrimitive.int) // 359.6 rounds to 360, which is 0
        assertEquals(3, d["vertical_accuracy"]!!.jsonPrimitive.int)

        val bare = HaMobileJson.updateLocation(HaFix(1.0, 2.0, 30f, 0L), null)["data"]!!.jsonObject
        assertEquals(setOf("gps", "gps_accuracy"), bare.keys)
    }

    @Test
    fun `negative or non-finite optional values are dropped, not sent`() {
        val d = HaMobileJson.updateLocation(
            HaFix(1.0, 2.0, 5f, 0L, altitudeM = Double.NaN, speedMps = -1f, bearingDeg = Float.NaN), 101,
        )["data"]!!.jsonObject
        assertEquals(setOf("gps", "gps_accuracy"), d.keys)
    }

    @Test
    fun `battery sensor payloads`() {
        val reg = HaMobileJson.registerBatterySensor(55)["data"]!!.jsonObject
        assertEquals("battery_level", reg["unique_id"]!!.jsonPrimitive.content)
        assertEquals("battery", reg["device_class"]!!.jsonPrimitive.content)
        assertEquals("sensor", reg["type"]!!.jsonPrimitive.content)
        val upd = HaMobileJson.updateBatterySensor(54)
        assertEquals("update_sensor_states", upd["type"]!!.jsonPrimitive.content)
        assertEquals(54, (upd["data"] as JsonArray)[0].jsonObject["state"]!!.jsonPrimitive.int)
        assertTrue(HaMobileJson.sensorNotRegistered("""{"battery_level":{"success":false,"error":{"code":"not_registered","message":"x"}}}"""))
        assertFalse(HaMobileJson.sensorNotRegistered("""{"battery_level":{"success":true}}"""))
        assertFalse(HaMobileJson.sensorNotRegistered("not json"))
    }

    @Test
    fun `registration reply is parsed strictly`() {
        assertEquals("abc_123-X", HaMobileJson.webhookIdFromRegistration("""{"webhook_id":"abc_123-X","cloudhook_url":null}"""))
        assertNull(HaMobileJson.webhookIdFromRegistration("""{"webhook_id":"has space"}"""))
        assertNull(HaMobileJson.webhookIdFromRegistration("""{"other":1}"""))
        assertNull(HaMobileJson.webhookIdFromRegistration("<html>"))
    }

    @Test
    fun `urls`() {
        assertEquals("http://op8.ts.net:8123", HaMobileUrls.base(" http://op8.ts.net:8123/ "))
        assertNull(HaMobileUrls.base("op8.ts.net:8123"))
        assertEquals("ws://h:8123/api/websocket", HaMobileUrls.websocket("http://h:8123"))
        assertEquals("wss://h/ha/api/websocket", HaMobileUrls.websocket("https://h/ha"))
        assertEquals("ws://127.0.0.1:5000/api/websocket", HaMobileUrls.websocketViaForward("127.0.0.1:5000"))
        assertEquals("http://h/api/webhook/id", HaMobileUrls.webhook("http://h", "id"))
    }

    @Test
    fun `push parsing covers title, message, tag, channel, priority and click action`() {
        val p = HaPush.parse(obj("""{"message":"Door open","title":"Alert","hass_confirm_id":"c1",
            "data":{"tag":"door","channel":"Security","priority":"high","clickAction":"https://x.example/a"}}""")) as HaPush.Show
        assertEquals("Alert", p.title)
        assertEquals("Door open", p.message)
        assertEquals("door", p.tag)
        assertEquals("Security", p.channel)
        assertTrue(p.high)
        assertEquals("https://x.example/a", p.clickAction)
        assertEquals("c1", p.confirmId)
        assertEquals("ha_security_high", p.channelId)
    }

    @Test
    fun `a plain notification gets defaults`() {
        val p = HaPush.parse(obj("""{"message":"hi"}""")) as HaPush.Show
        assertEquals("Home Assistant", p.title)
        assertEquals("General", p.channel)
        assertFalse(p.high)
        assertNull(p.tag)
        assertNull(p.confirmId)
        assertEquals("ha_general", p.channelId)
        // importance and url alternatives
        val q = HaPush.parse(obj("""{"message":"m","data":{"importance":"high","url":"/lovelace/0"}}""")) as HaPush.Show
        assertTrue(q.high)
        assertEquals("/lovelace/0", q.clickAction)
    }

    @Test
    fun `clear_notification and request_location_update are commands, not notifications`() {
        assertEquals(HaPush.Clear("door", "c"), HaPush.parse(obj("""{"message":"clear_notification","hass_confirm_id":"c","data":{"tag":"door"}}""")))
        assertTrue(HaPush.parse(obj("""{"message":"clear_notification"}""")) is HaPush.Ignored)
        assertEquals(HaPush.RequestLocation("z"), HaPush.parse(obj("""{"message":"request_location_update","hass_confirm_id":"z"}""")))
        assertTrue(HaPush.parse(obj("""{"message":"command_screen_on"}""")) is HaPush.Ignored)
        assertTrue(HaPush.parse(obj("""{"title":"no message"}""")) is HaPush.Ignored)
    }

    @Test
    fun `channel slug is safe and bounded`() {
        assertEquals("living_room_lights", HaPush.slug("Living Room / Lights!"))
        assertEquals("general", HaPush.slug("!!!"))
        assertEquals(40, HaPush.slug("a".repeat(100)).length)
    }

    @Test
    fun `websocket conversation authenticates, subscribes, then delivers and confirms`() {
        val p = HaPushProtocol("TOKEN", "hook1")
        val auth = (p.onMessage("""{"type":"auth_required","ha_version":"2026.11"}""").single() as HaWsAction.Send).text
        assertEquals("auth", obj(auth)["type"]!!.jsonPrimitive.content)
        assertEquals("TOKEN", obj(auth)["access_token"]!!.jsonPrimitive.content)

        val sub = obj((p.onMessage("""{"type":"auth_ok"}""").single() as HaWsAction.Send).text)
        assertEquals("mobile_app/push_notification_channel", sub["type"]!!.jsonPrimitive.content)
        assertEquals("hook1", sub["webhook_id"]!!.jsonPrimitive.content)
        assertTrue(sub["support_confirm"]!!.jsonPrimitive.boolean)
        val id = sub["id"]!!.jsonPrimitive.int

        assertEquals(listOf(HaWsAction.Subscribed), p.onMessage("""{"id":$id,"type":"result","success":true,"result":null}"""))
        val push = p.onMessage("""{"id":$id,"type":"event","event":{"message":"hello","hass_confirm_id":"cc"}}""").single() as HaWsAction.Push
        assertEquals("cc", push.push.confirmId)

        val confirm = obj(p.confirmFrame("cc"))
        assertEquals("mobile_app/push_notification_confirm", confirm["type"]!!.jsonPrimitive.content)
        assertEquals("cc", confirm["confirm_id"]!!.jsonPrimitive.content)
        assertEquals("hook1", confirm["webhook_id"]!!.jsonPrimitive.content)
        assertTrue(confirm["id"]!!.jsonPrimitive.int > id)

        // events and results for other ids are not ours
        assertTrue(p.onMessage("""{"id":99,"type":"event","event":{"message":"x"}}""").isEmpty())
        assertTrue(p.onMessage("""{"id":99,"type":"result","success":true}""").isEmpty())
        assertTrue(p.onMessage("garbage").isEmpty())
    }

    @Test
    fun `a refused token and a refused subscription are reported`() {
        val p = HaPushProtocol("T", "h")
        assertEquals(listOf(HaWsAction.AuthInvalid), p.onMessage("""{"type":"auth_invalid","message":"no"}"""))
        val id = obj((p.onMessage("""{"type":"auth_ok"}""").single() as HaWsAction.Send).text)["id"]!!.jsonPrimitive.int
        assertEquals(
            listOf(HaWsAction.SubscribeFailed("not_found")),
            p.onMessage("""{"id":$id,"type":"result","success":false,"error":{"code":"not_found","message":"x"}}"""),
        )
    }

    @Test
    fun `backoff doubles from 2 seconds, caps at 5 minutes and adds bounded jitter`() {
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L), (0..3).map { HaBackoff.delayMs(it) })
        assertEquals(300_000L, HaBackoff.delayMs(8))
        assertEquals(300_000L, HaBackoff.delayMs(500))
        assertEquals(2_400L, HaBackoff.delayMs(0, 1.0))
        assertEquals(360_000L, HaBackoff.delayMs(10, 1.0))
        assertEquals(2_000L, HaBackoff.delayMs(-3))
    }

    @Test
    fun `the location gate refuses stale, coarse and null-island fixes`() {
        val now = 1_000_000_000L
        assertTrue(HaLocationGate.acceptable(HaFix(17.0, 78.0, 30f, now - 10_000), now))
        assertFalse(HaLocationGate.acceptable(HaFix(17.0, 78.0, 30f, now - 10 * 60_000), now))
        assertFalse(HaLocationGate.acceptable(HaFix(17.0, 78.0, 900f, now), now))
        assertFalse(HaLocationGate.acceptable(HaFix(17.0, 78.0, Float.MAX_VALUE, now), now))
        assertFalse(HaLocationGate.acceptable(HaFix(0.0, 0.0, 10f, now), now))
        assertFalse(HaLocationGate.acceptable(HaFix(95.0, 78.0, 10f, now), now))
        assertEquals("no location fix available", HaLocationGate.rejection(null, now))
        assertEquals("fix too coarse (900 m)", HaLocationGate.rejection(HaFix(17.0, 78.0, 900f, now), now))
        assertNull(HaLocationGate.rejection(HaFix(17.0, 78.0, 20f, now), now))
    }

    @Test
    fun `the newest acceptable cached fix wins over a more accurate older one`() {
        val now = 1_000_000_000L
        val oldPrecise = HaFix(17.0, 78.0, 5f, now - 150_000)
        val newCoarse = HaFix(17.01, 78.01, 80f, now - 5_000)
        val tooOld = HaFix(1.0, 1.0, 5f, now - 20 * 60_000)
        val tooCoarse = HaFix(2.0, 2.0, 900f, now)
        assertEquals(newCoarse, HaLocationGate.newestAcceptable(listOf(oldPrecise, newCoarse, tooOld, tooCoarse), now))
        val same = HaFix(3.0, 3.0, 10f, now - 1_000)
        assertEquals(same, HaLocationGate.newestAcceptable(listOf(HaFix(3.0, 3.0, 40f, now - 1_000), same), now))
        assertNull(HaLocationGate.newestAcceptable(listOf(tooOld, tooCoarse), now))
        assertNull(HaLocationGate.newestAcceptable(emptyList(), now))
    }

    @Test
    fun `ssid normalisation strips quotes and rejects redacted values`() {
        assertEquals("HomeNet", HaWifiState.normalizeSsid("\"HomeNet\""))
        assertEquals("HomeNet", HaWifiState.normalizeSsid("  HomeNet "))
        assertEquals("My \"quoted\" net", HaWifiState.normalizeSsid("\"My \"quoted\" net\""))
        assertEquals("\"", HaWifiState.normalizeSsid("\""))
        assertNull(HaWifiState.normalizeSsid("<unknown ssid>"))
        assertNull(HaWifiState.normalizeSsid("\"<unknown ssid>\""))
        assertNull(HaWifiState.normalizeSsid("\"\""))
        assertNull(HaWifiState.normalizeSsid(""))
        assertNull(HaWifiState.normalizeSsid(null))
    }

    @Test
    fun `wifi state maps to ssid, unknown and not_connected`() {
        assertEquals(HaWifiState(true, "HomeNet"), HaWifiState.connected("\"HomeNet\""))
        assertEquals(HaWifiState(true, "unknown"), HaWifiState.connected("<unknown ssid>"))
        assertEquals(HaWifiState(false, "not_connected"), HaWifiState.DISCONNECTED)
        assertEquals("mdi:wifi", HaWifiState.connected("a").icon)
        assertEquals("mdi:wifi-off", HaWifiState.DISCONNECTED.icon)
    }

    @Test
    fun `wifi sensor registrations carry the documented fields`() {
        val ssid = HaMobileJson.registerWifiSsidSensor(HaWifiState.connected("HomeNet"))
        assertEquals("register_sensor", ssid["type"]!!.jsonPrimitive.content)
        val d = ssid["data"]!!.jsonObject
        assertEquals("wifi_ssid", d["unique_id"]!!.jsonPrimitive.content)
        assertEquals("Wi-Fi SSID", d["name"]!!.jsonPrimitive.content)
        assertEquals("sensor", d["type"]!!.jsonPrimitive.content)
        assertEquals("mdi:wifi", d["icon"]!!.jsonPrimitive.content)
        assertEquals("HomeNet", d["state"]!!.jsonPrimitive.content)

        val conn = HaMobileJson.registerWifiConnectedSensor(HaWifiState.DISCONNECTED)["data"]!!.jsonObject
        assertEquals("wifi_connected", conn["unique_id"]!!.jsonPrimitive.content)
        assertEquals("Wi-Fi connected", conn["name"]!!.jsonPrimitive.content)
        assertEquals("binary_sensor", conn["type"]!!.jsonPrimitive.content)
        assertEquals("connectivity", conn["device_class"]!!.jsonPrimitive.content)
        assertFalse(conn["state"]!!.jsonPrimitive.boolean) // a real JSON boolean, not the string "false"
        assertFalse(conn["state"]!!.jsonPrimitive.isString)
    }

    @Test
    fun `wifi update sends both sensors in one update_sensor_states`() {
        val u = HaMobileJson.updateWifiSensors(HaWifiState.connected("HomeNet"))
        assertEquals("update_sensor_states", u["type"]!!.jsonPrimitive.content)
        val items = u["data"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("wifi_ssid", "wifi_connected"), items.map { it["unique_id"]!!.jsonPrimitive.content })
        assertEquals(listOf("sensor", "binary_sensor"), items.map { it["type"]!!.jsonPrimitive.content })
        assertEquals("HomeNet", items[0]["state"]!!.jsonPrimitive.content)
        assertTrue(items[1]["state"]!!.jsonPrimitive.boolean)
        val off = HaMobileJson.updateWifiSensors(HaWifiState.DISCONNECTED)["data"]!!.jsonArray.map { it.jsonObject }
        assertEquals("not_connected", off[0]["state"]!!.jsonPrimitive.content)
        assertFalse(off[1]["state"]!!.jsonPrimitive.boolean)
    }
}
