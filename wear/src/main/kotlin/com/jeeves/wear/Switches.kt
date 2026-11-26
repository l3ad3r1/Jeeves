package com.jeeves.wear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Chip as TileChip
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.Colors
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text as TileText
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.wearable.Wearable
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

// Switches for the place you are in, and the watch's own GPS for Home Assistant. The phone decides
// the place and the list (app/…/watch/WatchSwitchboard.kt) and registers the watch in HA
// (app/…/watch/WatchHaDevice.kt); keep these paths equal to the phone's.
//   watch → phone  message /jeeves/switches/refresh
//   watch → phone  message /jeeves/toggle          JSON {id, on, confirmed}
//   watch → phone  message /jeeves/location        JSON {lat, lon, acc, t, ...}
//   phone → watch  data    /jeeves/switches        {json, stamp}
//   phone → watch  message /jeeves/toggle/result   JSON {id, on, ok, error?}

const val SWITCHES = "/jeeves/switches"
const val SWITCHES_REFRESH = "/jeeves/switches/refresh"
const val TOGGLE = "/jeeves/toggle"
const val TOGGLE_RESULT = "/jeeves/toggle/result"
const val LOCATION = "/jeeves/location"

data class HomeSwitch(
    val id: String,
    val name: String,
    val on: Boolean,
    val available: Boolean,
    val ask: Boolean,
    val glyph: String = "TOGGLE",
    val value: String = "",
)

/** The switch shown as [on] before Home Assistant confirms: the state line follows the tile. */
fun HomeSwitch.flipped(on: Boolean) = copy(on = on, value = if (on) "On" else "Off")

data class HomeSensor(val name: String, val value: String, val glyph: String)
data class HomeSection(val title: String, val tiles: List<String>, val onCount: Int, val sensors: List<HomeSensor>)
data class HomeHeader(
    val greeting: String,
    val presence: String?,
    val temperature: String?,
    val condition: String?,
    val weatherGlyph: String?,
    val health: List<Pair<String, Boolean>>,
)

/** The list the phone last sent, plus what the watch is waiting on. */
object Switches {
    var place by mutableStateOf<String?>(null)
    var here by mutableStateOf(false)
    var items by mutableStateOf<List<HomeSwitch>>(emptyList())
    var header by mutableStateOf<HomeHeader?>(null)
    var favouritesTitle by mutableStateOf("Favourites")
    var favourites by mutableStateOf<List<String>>(emptyList())
    var sections by mutableStateOf<List<HomeSection>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    /** Taps sent and not yet answered: the chip shows the new state but stays greyed. */
    var pending by mutableStateOf<Set<String>>(emptySet())
    var updatedAt by mutableLongStateOf(0L)

    fun apply(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        val arr = o.optJSONArray("items")
        val list = ArrayList<HomeSwitch>()
        if (arr != null) for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            list += HomeSwitch(
                s.optString("id"), s.optString("name"), s.optBoolean("on"), s.optBoolean("available", true), s.optBoolean("ask"),
                s.optString("glyph", "TOGGLE"), s.optString("value"),
            )
        }
        fun strings(a: org.json.JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
        header = o.optJSONObject("header")?.let { h ->
            val health = h.optJSONArray("health")
            HomeHeader(
                greeting = h.optString("greeting"),
                presence = h.optString("presence").ifBlank { null },
                temperature = h.optString("temperature").ifBlank { null },
                condition = h.optString("condition").ifBlank { null },
                weatherGlyph = h.optString("weather_glyph").ifBlank { null },
                health = if (health == null) emptyList() else (0 until health.length()).mapNotNull { i ->
                    health.optJSONObject(i)?.let { it.optString("label") to it.optBoolean("bad") }
                },
            )
        }
        favouritesTitle = o.optString("favourites_title", "Favourites")
        favourites = strings(o.optJSONArray("favourites"))
        val secs = o.optJSONArray("sections")
        sections = if (secs == null) emptyList() else (0 until secs.length()).mapNotNull { i ->
            val x = secs.optJSONObject(i) ?: return@mapNotNull null
            val sensors = x.optJSONArray("sensors")
            HomeSection(
                title = x.optString("title"),
                tiles = strings(x.optJSONArray("tiles")),
                onCount = x.optInt("on"),
                sensors = if (sensors == null) emptyList() else (0 until sensors.length()).mapNotNull { j ->
                    sensors.optJSONObject(j)?.let { HomeSensor(it.optString("name"), it.optString("value"), it.optString("glyph", "SENSOR")) }
                },
            )
        }
        place = o.optString("place").ifBlank { null }
        here = o.optBoolean("here")
        items = list
        error = o.optString("error").ifBlank { null }
        loading = false
        // A fresh list from Home Assistant replaces any optimistic state.
        pending = emptySet()
        updatedAt = System.currentTimeMillis()
    }

    /** The phone's answer to one tap. A refusal or failure restores the switch; the phone sends the real list next. */
    fun onResult(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        val id = o.optString("id")
        pending = pending - id
        if (!o.optBoolean("ok")) {
            val wanted = o.optBoolean("on")
            items = items.map { if (it.id == id) it.flipped(!wanted) else it }
            error = o.optString("error").ifBlank { null }
        }
    }

    fun save(context: Context, json: String) = Prefs.of(context).edit().putString("switches", json).apply()

    /** The tile and a cold start draw from the last list rather than waiting on the phone. */
    fun loadCached(context: Context) {
        if (items.isEmpty()) Prefs.of(context).getString("switches", null)?.let { apply(it); loading = false }
    }
}

object PhoneSwitches {
    private suspend fun send(context: Context, path: String, body: ByteArray): Boolean {
        val nodes = runCatching { Wearable.getNodeClient(context).connectedNodes.await() }.getOrDefault(emptyList())
        if (nodes.isEmpty()) return false
        val client = Wearable.getMessageClient(context)
        return nodes.map { runCatching { client.sendMessage(it.id, path, body).await() }.isSuccess }.any { it }
    }

    suspend fun refresh(context: Context) {
        Switches.loading = true
        if (!send(context, SWITCHES_REFRESH, ByteArray(0))) {
            Switches.loading = false
            Switches.error = context.getString(R.string.phone_not_connected)
        }
    }

    /** Explicit on/off, never "toggle", so a repeated message cannot flip it back. */
    suspend fun set(context: Context, s: HomeSwitch, on: Boolean, confirmed: Boolean) {
        Switches.error = null
        Switches.pending = Switches.pending + s.id
        Switches.items = Switches.items.map { if (it.id == s.id) it.flipped(on) else it }
        val body = JSONObject().put("id", s.id).put("on", on).put("confirmed", confirmed).toString().toByteArray()
        if (!send(context, TOGGLE, body)) {
            Switches.pending = Switches.pending - s.id
            Switches.items = Switches.items.map { if (it.id == s.id) it.flipped(!on) else it }
            Switches.error = context.getString(R.string.phone_not_connected)
        }
    }

    suspend fun location(context: Context, body: ByteArray): Boolean = send(context, LOCATION, body)
}

private val Accent = Color(0xFFF7F7F7)
private val Muted = Color(0xFFB8B8B8)
private val ErrorRed = Color(0xFFFF6B6B)

/**
 * The phone's Home Assistant dashboard, wrist-sized: the header card, then Favourites (or Quick
 * controls) and the place's areas, each with switch tiles two to a row and a few sensor rows. Same
 * look as the phone's Classic theme: a tile that is on is filled white, off is outlined; section
 * labels are small uppercase grey; values are monospace. [confirming] is the switch waiting for a
 * "Switch off?" answer; the phone refuses an unconfirmed turn-off of an ask-first switch anyway.
 */
@Composable
fun SwitchesScreen(
    confirming: HomeSwitch?,
    onTap: (HomeSwitch, Boolean) -> Unit,
    onConfirm: (Boolean) -> Unit,
    locationNote: String?,
    onLocation: (() -> Unit)?,
) {
    // Open at the top, on the header card (the default centres the second item).
    val list = rememberScalingLazyListState(initialCenterItemIndex = 0)
    Scaffold(timeText = { TimeText() }, positionIndicator = { androidx.wear.compose.material.PositionIndicator(scalingLazyListState = list) }) {
        ScalingLazyColumn(
            Modifier.fillMaxWidth(),
            state = list,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 10.dp, top = 26.dp, bottom = 40.dp),
        ) {
            if (confirming != null) {
                item { Text(stringResource(R.string.switch_off_q, confirming.name), fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp)) }
                item { Text(stringResource(R.string.switch_off_why), fontSize = 12.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 10.dp)) }
                item { Chip(onClick = { onConfirm(true) }, label = { Text(stringResource(R.string.switch_off)) }, colors = ChipDefaults.primaryChipColors(backgroundColor = ErrorRed), modifier = Modifier.fillMaxWidth()) }
                item { Chip(onClick = { onConfirm(false) }, label = { Text(stringResource(R.string.cancel)) }, colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth()) }
                return@ScalingLazyColumn
            }
            item { HeaderCard() }
            if (Switches.loading && Switches.items.isEmpty()) item { CircularProgressIndicator(indicatorColor = Accent, modifier = Modifier.size(24.dp)) }
            val byId = Switches.items.associateBy { it.id }
            val groups = buildList {
                Switches.favourites.mapNotNull { byId[it] }.takeIf { it.isNotEmpty() }?.let { add(Triple(Switches.favouritesTitle, it, emptyList<HomeSensor>()) to null) }
                Switches.sections.forEach { sec ->
                    val tiles = sec.tiles.mapNotNull { byId[it] }
                    add(Triple(sec.title, tiles, sec.sensors) to if (tiles.isEmpty()) null else "${tiles.count { it.on }}/${tiles.size} on")
                }
                // An older phone build sent no sections: show the plain list as one group.
                if (Switches.sections.isEmpty() && Switches.favourites.isEmpty() && Switches.items.isNotEmpty()) {
                    add(Triple(Switches.place ?: "Switches", Switches.items, emptyList<HomeSensor>()) to null)
                }
            }
            groups.forEach { (g, count) ->
                val (title, tiles, sensors) = g
                item { SectionLabel(title, count) }
                tiles.chunked(2).forEach { row ->
                    item {
                        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { s -> Tile(s, Modifier.weight(1f)) { onTap(s, !s.on) } }
                            if (row.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (sensors.isNotEmpty()) item { SensorSlabs(sensors) }
            }
            if (!Switches.loading && Switches.items.isEmpty() && Switches.error == null) {
                item { Text(stringResource(R.string.no_switches), fontSize = 12.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp)) }
            }
            Switches.error?.let { e -> item { Text(e, fontSize = 12.sp, color = ErrorRed, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp)) } }
            locationNote?.let { note ->
                item {
                    if (onLocation != null) {
                        Chip(onClick = onLocation, label = { Text(note, fontSize = 12.sp, maxLines = 3) }, colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth())
                    } else {
                        Text(note, fontSize = 11.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp))
                    }
                }
            }
        }
    }
}

private val Surface = Color(0xFF151515)
private val Outline = Color(0xFF3A3A3A)
private val TileShape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
private val Mono = androidx.compose.ui.text.font.FontFamily.Monospace

/** The phone's header card: greeting, where you are, weather, health chips. */
@Composable
private fun HeaderCard() {
    val h = Switches.header
    val where = h?.presence?.let { if (it == "Home" || it == "Away") "You're ${it.lowercase()}" else "At $it" }
        ?: Switches.place?.let { if (Switches.here) "At $it" else stringResource(R.string.away_favourites) }
        ?: stringResource(R.string.switches)
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth()
            .clip(TileShape)
            .background(Surface)
            .border(1.dp, Outline, TileShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                h?.greeting?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 11.sp, color = Muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                Text(where, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Accent, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (h?.temperature != null || h?.weatherGlyph != null) {
                androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.End) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        h.weatherGlyph?.let { androidx.wear.compose.material.Icon(haGlyphVector(it, on = false), null, tint = Accent, modifier = Modifier.size(18.dp)) }
                        h.temperature?.let { Text(" $it", fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = Mono, color = Accent) }
                    }
                    h.condition?.let { Text(it, fontSize = 10.sp, color = Muted, maxLines = 1) }
                }
            }
        }
        h?.health?.takeIf { it.isNotEmpty() }?.forEach { (label, bad) ->
            androidx.compose.foundation.layout.Row(
                Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(if (bad) Color(0xFF4A1C1C) else Color(0xFF262626))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.foundation.layout.Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (bad) ErrorRed else Muted))
                Text((if (bad) "  Problem: " else "  ") + label, fontSize = 10.sp, color = if (bad) Color(0xFFFFB4AB) else Muted, maxLines = 1)
            }
        }
    }
}

/** The dashboard's uppercase section label with its "2/8 on" count. */
@Composable
private fun SectionLabel(title: String, count: String?) {
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, color = Muted, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        count?.let { Text("  $it", fontSize = 10.sp, color = Muted) }
    }
}

/** A dashboard tile: glyph, name, state. On is the filled (inverted) tile, off the outlined one. */
@Composable
private fun Tile(s: HomeSwitch, modifier: Modifier, onClick: () -> Unit) {
    val busy = s.id in Switches.pending
    val on = s.on && s.available
    val fill = if (on) Accent else Surface
    val ink = if (on) Color.Black else Accent
    androidx.compose.foundation.layout.Column(
        modifier
            .alpha(if (s.available) 1f else 0.45f)
            .clip(TileShape)
            .background(fill)
            .then(if (on) Modifier else Modifier.border(1.dp, Outline, TileShape))
            .clickable(enabled = s.available && !busy, role = androidx.compose.ui.semantics.Role.Switch, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .height(72.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.wear.compose.material.Icon(haGlyphVector(s.glyph, on = on), contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            when {
                busy -> CircularProgressIndicator(indicatorColor = ink, trackColor = Color.Transparent, strokeWidth = 2.dp, modifier = Modifier.size(12.dp))
                s.ask -> androidx.compose.foundation.layout.Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (on) Color(0xFF8A1C1C) else ErrorRed))
            }
        }
        androidx.compose.foundation.layout.Column {
            Text(s.name, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 2, lineHeight = 12.sp,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(
                when {
                    !s.available -> stringResource(R.string.unavailable)
                    else -> s.value.ifBlank { if (s.on) "On" else "Off" }
                },
                fontSize = 9.sp, color = ink.copy(alpha = 0.7f), maxLines = 1,
            )
        }
    }
}

/** Read-only rows cut into slabs: big outer corners, small seams, monospace values. */
@Composable
private fun SensorSlabs(sensors: List<HomeSensor>) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        sensors.forEachIndexed { i, x ->
            val big = 16.dp
            val small = 4.dp
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(
                topStart = if (i == 0) big else small, topEnd = if (i == 0) big else small,
                bottomStart = if (i == sensors.lastIndex) big else small, bottomEnd = if (i == sensors.lastIndex) big else small,
            )
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().clip(shape).background(Surface).padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                androidx.wear.compose.material.Icon(haGlyphVector(x.glyph, on = false), null, tint = Muted, modifier = Modifier.size(14.dp))
                Text(x.name, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(x.value, fontSize = 11.sp, fontFamily = Mono, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/**
 * The watch's own GPS. Only fixes from the GPS receiver are sent: a paired watch's fused and
 * network locations come from the phone, and repeating the phone proves nothing. No fix (indoors,
 * usually) sends nothing, and Home Assistant keeps the last one.
 */
object WatchGps {
    private const val MAX_AGE_MS = 2 * 60_000L
    private const val FIX_TIMEOUT_MS = 60_000L

    fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun allowedInBackground(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("MissingPermission")
    suspend fun fix(context: Context): Location? {
        if (!allowed(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return null
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.takeIf { ageMs(it) < MAX_AGE_MS }?.let { return it }
        return withTimeoutOrNull(FIX_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                lm.getCurrentLocation(LocationManager.GPS_PROVIDER, cancel, context.mainExecutor) { loc -> if (cont.isActive) cont.resume(loc) }
            }
        }
    }

    private fun ageMs(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000

    /** One fix, sent to the phone. Returns a short outcome for the screen. */
    suspend fun report(context: Context): String {
        if (!allowed(context)) return context.getString(R.string.location_off)
        val l = fix(context) ?: return context.getString(R.string.no_gps_fix)
        val battery = context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val o = JSONObject()
            .put("lat", l.latitude).put("lon", l.longitude).put("acc", l.accuracy.toDouble()).put("t", l.time)
            .put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL).put("os", Build.VERSION.RELEASE)
            .put("app", runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "watch")
        if (l.hasAltitude()) o.put("alt", l.altitude)
        if (l.hasSpeed()) o.put("speed", l.speed.toDouble())
        if (l.hasBearing()) o.put("bearing", l.bearing.toDouble())
        if (battery != null && battery in 0..100) o.put("battery", battery)
        val sent = PhoneSwitches.location(context, o.toString().toByteArray())
        Prefs.of(context).edit().putLong("gps_at", if (sent) System.currentTimeMillis() else Prefs.of(context).getLong("gps_at", 0L)).apply()
        return if (sent) context.getString(R.string.gps_sent, l.accuracy.toInt()) else context.getString(R.string.phone_not_connected)
    }

    /** Every 15 minutes, once location may be read in the background. */
    fun schedule(context: Context) {
        if (!allowed(context) || !allowedInBackground(context)) return
        val request = PeriodicWorkRequestBuilder<GpsWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("jeeves_watch_gps", ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

class GpsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { WatchGps.report(applicationContext) }
        return Result.success()
    }
}

/** A tile with the first four switches here: a tap flips one (ask-first switches open the confirm screen). */
class SwitchTile : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        // Never wait on the phone here (main thread): draw the last list, and ask for a fresh one.
        Switches.loadCached(this)
        refreshFromTile(this)
        val device = requestParams.deviceConfiguration
        val column = LayoutElementBuilders.Column.Builder()
        Switches.items.filter { it.available }.take(4).forEach { s ->
            column.addContent(
                CompactChip.Builder(this, (if (s.on) "● " else "○ ") + s.name, clickable("t_${s.id}", toggleAction(s)), device)
                    .setChipColors(if (s.on) ChipColors(argb(WHITE), argb(BLACK)) else ChipColors(argb(0xFF303030.toInt()), argb(WHITE)))
                    .build(),
            )
            column.addContent(LayoutElementBuilders.Spacer.Builder().setHeight(androidx.wear.protolayout.DimensionBuilders.dp(4f)).build())
        }
        if (Switches.items.isEmpty()) {
            column.addContent(TileText.Builder(this, getString(R.string.no_switches_tile)).setTypography(Typography.TYPOGRAPHY_CAPTION1).setColor(argb(WHITE)).setMaxLines(3).build())
        }
        val layout = PrimaryLayout.Builder(device)
            .setPrimaryLabelTextContent(
                TileText.Builder(this, Switches.place?.let { if (Switches.here) it else getString(R.string.away_favourites) } ?: getString(R.string.switches))
                    .setTypography(Typography.TYPOGRAPHY_CAPTION1).setColor(argb(WHITE)).build(),
            )
            .setContent(column.build())
            .setPrimaryChipContent(
                TileChip.Builder(this, clickable("open", openAction()), device).setPrimaryLabelContent(getString(R.string.all_switches))
                    .setChipColors(ChipColors.primaryChipColors(Colors(WHITE, BLACK, 0xFF303030.toInt(), WHITE))).build(),
            )
            .build()
        val tile = TileBuilders.Tile.Builder().setResourcesVersion("1").setFreshnessIntervalMillis(15 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout)).build()
        return Futures.immediateFuture(tile)
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion("1").build())

    private fun clickable(id: String, action: ActionBuilders.Action) =
        ModifiersBuilders.Clickable.Builder().setId(id).setOnClick(action).build()

    private fun activity(extras: ActionBuilders.AndroidActivity.Builder.() -> Unit) = ActionBuilders.LaunchAction.Builder().setAndroidActivity(
        ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(MainActivity::class.java.name).apply(extras).build(),
    ).build()

    private fun openAction() = activity {
        addKeyToExtraMapping(MainActivity.EXTRA_SWITCHES, ActionBuilders.AndroidBooleanExtra.Builder().setValue(true).build())
    }

    private fun toggleAction(s: HomeSwitch) = activity {
        addKeyToExtraMapping(MainActivity.EXTRA_TOGGLE, ActionBuilders.AndroidStringExtra.Builder().setValue(s.id).build())
        addKeyToExtraMapping(MainActivity.EXTRA_TO, ActionBuilders.AndroidBooleanExtra.Builder().setValue(!s.on).build())
    }

    companion object {
        private const val WHITE = 0xFFF7F7F7.toInt()
        private const val BLACK = 0xFF000000.toInt()

        fun refresh(context: Context) = runCatching { getUpdater(context).requestUpdate(SwitchTile::class.java) }
    }
}

private fun refreshFromTile(context: Context) {
    // At most once a minute from the tile: it is drawn often.
    val last = Prefs.of(context).getLong("tile_refresh_at", 0L)
    if (System.currentTimeMillis() - last < 60_000L) return
    Prefs.of(context).edit().putLong("tile_refresh_at", System.currentTimeMillis()).apply()
    val app = context.applicationContext
    CoroutineScope(Dispatchers.Default).launch { runCatching { PhoneSwitches.refresh(app) } }
}
