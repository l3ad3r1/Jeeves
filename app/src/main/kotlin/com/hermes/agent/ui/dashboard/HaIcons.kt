package com.hermes.agent.ui.dashboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lightbulb as LightbulbFilled
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Blinds
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Dehaze
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.ElectricalServices
import androidx.compose.material.icons.outlined.Factory
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Light
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Outlet
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.SignalWifi4Bar
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Toys
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbCloudy
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.hermes.agent.data.homeassistant.HaFence
import com.hermes.agent.data.homeassistant.HaGlyph
import com.hermes.agent.data.homeassistant.HaItem

/**
 * The glyph for an entity. The choosing (keywords first, then device class, then domain) lives in
 * `HaGlyphs` where it is unit-tested; this only maps the answer to a picture.
 */
internal fun haIcon(item: HaItem): ImageVector = haGlyphVector(item.glyph, on = item.on, domain = item.domain)

internal fun haFenceIcon(fence: HaFence): ImageVector = haGlyphVector(fence.glyph, on = false, domain = "")

/** The glyph for a `weather.*` condition. */
internal fun haWeatherIcon(condition: String): ImageVector =
    haGlyphVector(com.hermes.agent.data.homeassistant.HaGlyphs.weather(condition), on = false, domain = "weather")

/** [on] picks the lit variant where there is one: a filled bulb, a closed lock. */
internal fun haGlyphVector(glyph: HaGlyph, on: Boolean, domain: String): ImageVector = when (glyph) {
    HaGlyph.PRINTER_3D -> Printer3dIcon
    HaGlyph.PROJECTOR -> ProjectorIcon
    HaGlyph.POWER_STRIP -> PowerStripIcon
    HaGlyph.LAPTOP -> Icons.Outlined.Laptop
    HaGlyph.UPS -> Icons.Outlined.BatteryChargingFull
    HaGlyph.COOLER -> Icons.Outlined.Air
    HaGlyph.FAN -> Icons.Outlined.Toys
    HaGlyph.WASHER -> Icons.Outlined.LocalLaundryService
    HaGlyph.AC -> Icons.Outlined.AcUnit
    HaGlyph.SERVER -> Icons.Outlined.Dns
    HaGlyph.CLOUD_SERVER -> Icons.Outlined.Cloud
    HaGlyph.ROUTER -> Icons.Outlined.Router
    HaGlyph.WIFI -> Icons.Outlined.Wifi
    HaGlyph.SIGNAL -> Icons.Outlined.SignalWifi4Bar
    HaGlyph.DOWNLOAD -> Icons.Outlined.Download
    HaGlyph.UPLOAD -> Icons.Outlined.Upload
    HaGlyph.CLIENTS -> Icons.Outlined.People
    HaGlyph.PUBLIC_IP -> Icons.Outlined.Public
    HaGlyph.INTERNET_DOWN -> Icons.Outlined.CloudOff
    HaGlyph.UPLINK -> Icons.Outlined.SwapVert
    HaGlyph.PLUG -> Icons.Outlined.Outlet
    HaGlyph.POWER -> Icons.Outlined.PowerSettingsNew
    HaGlyph.BOLT -> Icons.Outlined.Bolt
    HaGlyph.VOLTAGE -> Icons.Outlined.ElectricalServices
    HaGlyph.CURRENT -> Icons.Outlined.Cable
    HaGlyph.LOCK -> if (domain == "lock" && !on) Icons.Outlined.LockOpen else Icons.Outlined.Lock
    HaGlyph.INDICATOR -> Icons.Outlined.Light
    HaGlyph.MEMORY -> Icons.Outlined.Memory
    HaGlyph.STORAGE -> Icons.Outlined.Storage
    HaGlyph.TEMPERATURE, HaGlyph.CLIMATE -> Icons.Outlined.Thermostat
    HaGlyph.HUMIDITY -> Icons.Outlined.WaterDrop
    HaGlyph.LOAD -> Icons.Outlined.Speed
    HaGlyph.UPTIME -> Icons.Outlined.Timer
    HaGlyph.BACKUP -> Icons.Outlined.Backup
    HaGlyph.BATTERY -> Icons.Outlined.BatteryFull
    HaGlyph.SCHEDULE -> Icons.Outlined.Schedule
    HaGlyph.FACTORY -> Icons.Outlined.Factory
    HaGlyph.LEAF -> Icons.Outlined.Eco
    HaGlyph.SUN -> Icons.Outlined.WbSunny
    HaGlyph.PHONE -> Icons.Outlined.Smartphone
    HaGlyph.PERSON -> Icons.Outlined.Person
    HaGlyph.LOCATION -> Icons.Outlined.LocationOn
    HaGlyph.LIGHT_BULB, HaGlyph.LAMP -> if (on) Icons.Filled.LightbulbFilled else Icons.Outlined.Lightbulb
    HaGlyph.CAMERA -> Icons.Outlined.Videocam
    HaGlyph.ALARM -> Icons.Outlined.Security
    HaGlyph.SCRIPT -> Icons.Outlined.PlayArrow
    HaGlyph.SCENE -> Icons.Outlined.AutoAwesome
    HaGlyph.AUTOMATION -> Icons.Outlined.AutoMode
    HaGlyph.BUTTON -> Icons.Outlined.TouchApp
    HaGlyph.TOGGLE -> Icons.Outlined.ToggleOn
    HaGlyph.TUNE -> Icons.Outlined.Tune
    HaGlyph.UPDATE -> Icons.Outlined.SystemUpdate
    HaGlyph.MEDIA -> Icons.Outlined.Tv
    HaGlyph.COVER -> Icons.Outlined.Blinds
    HaGlyph.TODO -> Icons.Outlined.Checklist
    HaGlyph.SHOPPING -> Icons.Outlined.ShoppingBasket
    HaGlyph.MOTION -> Icons.Outlined.DirectionsRun
    HaGlyph.PROBLEM -> Icons.Outlined.ReportProblem
    HaGlyph.RUNNING -> Icons.Outlined.Autorenew
    HaGlyph.DATA -> Icons.Outlined.DataUsage
    HaGlyph.WEATHER_SUNNY -> Icons.Outlined.WbSunny
    HaGlyph.WEATHER_NIGHT -> Icons.Outlined.NightsStay
    HaGlyph.WEATHER_CLOUDY -> Icons.Outlined.Cloud
    HaGlyph.WEATHER_PARTLY -> Icons.Outlined.WbCloudy
    HaGlyph.WEATHER_RAIN -> Icons.Outlined.Umbrella
    HaGlyph.WEATHER_SNOW -> Icons.Outlined.AcUnit
    HaGlyph.WEATHER_STORM -> Icons.Outlined.Thunderstorm
    HaGlyph.WEATHER_WIND -> Icons.Outlined.Air
    HaGlyph.WEATHER_FOG -> Icons.Outlined.Dehaze
    HaGlyph.WEATHER_OTHER -> Icons.Outlined.CloudQueue
    HaGlyph.SENSOR -> Icons.Outlined.Sensors
}

// ---- drawn icons: Material has no projector, 3D printer or power strip ----

private fun strokeIcon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }.build()

private fun androidx.compose.ui.graphics.vector.PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    moveTo(cx - r, cy)
    arcTo(r, r, 0f, true, true, cx + r, cy)
    arcTo(r, r, 0f, true, true, cx - r, cy)
    close()
}

private val ProjectorIcon: ImageVector by lazy {
    strokeIcon("Projector") {
        // body
        moveTo(5f, 8f); horizontalLineTo(19f)
        arcTo(2f, 2f, 0f, false, true, 21f, 10f); verticalLineTo(15f)
        arcTo(2f, 2f, 0f, false, true, 19f, 17f); horizontalLineTo(5f)
        arcTo(2f, 2f, 0f, false, true, 3f, 15f); verticalLineTo(10f)
        arcTo(2f, 2f, 0f, false, true, 5f, 8f); close()
        // lens
        circle(16f, 12.5f, 2.4f)
        // vents and feet
        moveTo(6f, 11f); horizontalLineTo(10f)
        moveTo(6f, 14f); horizontalLineTo(10f)
        moveTo(6f, 17f); verticalLineTo(19f)
        moveTo(18f, 17f); verticalLineTo(19f)
    }
}

private val Printer3dIcon: ImageVector by lazy {
    strokeIcon("Printer3d") {
        // frame, gantry, nozzle, bed and a print on it
        moveTo(4f, 3f); horizontalLineTo(20f); verticalLineTo(21f); horizontalLineTo(4f); close()
        moveTo(4f, 8f); horizontalLineTo(20f)
        moveTo(12f, 8f); verticalLineTo(11f)
        moveTo(10.5f, 11f); horizontalLineTo(13.5f); lineTo(12f, 13.5f); close()
        moveTo(7f, 18f); horizontalLineTo(17f)
        moveTo(10f, 18f); verticalLineTo(16f); horizontalLineTo(14f); verticalLineTo(18f)
    }
}

private val PowerStripIcon: ImageVector by lazy {
    strokeIcon("PowerStrip") {
        moveTo(5f, 8f); horizontalLineTo(19f)
        arcTo(3f, 3f, 0f, false, true, 22f, 11f); verticalLineTo(13f)
        arcTo(3f, 3f, 0f, false, true, 19f, 16f); horizontalLineTo(5f)
        arcTo(3f, 3f, 0f, false, true, 2f, 13f); verticalLineTo(11f)
        arcTo(3f, 3f, 0f, false, true, 5f, 8f); close()
        // three outlets, two pins each
        for (x in listOf(7f, 12f, 17f)) {
            moveTo(x - 1.2f, 10.5f); verticalLineTo(12.2f)
            moveTo(x + 1.2f, 10.5f); verticalLineTo(12.2f)
        }
    }
}
