package com.jeeves.wear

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

// Generated from the phone's ui/dashboard/HaIcons.kt so the watch dashboard draws the same icon for
// the same thing. The phone sends HaGlyph names; keep the two in step when a glyph is added.

/** [on] picks the lit variant where there is one (a filled bulb). Unknown names fall back to a sensor. */
fun haGlyphVector(glyph: String, on: Boolean, domain: String = ""): ImageVector = when (glyph) {
    "PRINTER_3D" -> Printer3dIcon
    "PROJECTOR" -> ProjectorIcon
    "POWER_STRIP" -> PowerStripIcon
    "LAPTOP" -> Icons.Outlined.Laptop
    "UPS" -> Icons.Outlined.BatteryChargingFull
    "COOLER" -> Icons.Outlined.Air
    "FAN" -> Icons.Outlined.Toys
    "WASHER" -> Icons.Outlined.LocalLaundryService
    "AC" -> Icons.Outlined.AcUnit
    "SERVER" -> Icons.Outlined.Dns
    "CLOUD_SERVER" -> Icons.Outlined.Cloud
    "ROUTER" -> Icons.Outlined.Router
    "WIFI" -> Icons.Outlined.Wifi
    "SIGNAL" -> Icons.Outlined.SignalWifi4Bar
    "DOWNLOAD" -> Icons.Outlined.Download
    "UPLOAD" -> Icons.Outlined.Upload
    "CLIENTS" -> Icons.Outlined.People
    "PUBLIC_IP" -> Icons.Outlined.Public
    "INTERNET_DOWN" -> Icons.Outlined.CloudOff
    "UPLINK" -> Icons.Outlined.SwapVert
    "PLUG" -> Icons.Outlined.Outlet
    "POWER" -> Icons.Outlined.PowerSettingsNew
    "BOLT" -> Icons.Outlined.Bolt
    "VOLTAGE" -> Icons.Outlined.ElectricalServices
    "CURRENT" -> Icons.Outlined.Cable
    "LOCK" -> if (domain == "lock" && !on) Icons.Outlined.LockOpen else Icons.Outlined.Lock
    "INDICATOR" -> Icons.Outlined.Light
    "MEMORY" -> Icons.Outlined.Memory
    "STORAGE" -> Icons.Outlined.Storage
    "TEMPERATURE", "CLIMATE" -> Icons.Outlined.Thermostat
    "HUMIDITY" -> Icons.Outlined.WaterDrop
    "LOAD" -> Icons.Outlined.Speed
    "UPTIME" -> Icons.Outlined.Timer
    "BACKUP" -> Icons.Outlined.Backup
    "BATTERY" -> Icons.Outlined.BatteryFull
    "SCHEDULE" -> Icons.Outlined.Schedule
    "FACTORY" -> Icons.Outlined.Factory
    "LEAF" -> Icons.Outlined.Eco
    "SUN" -> Icons.Outlined.WbSunny
    "PHONE" -> Icons.Outlined.Smartphone
    "PERSON" -> Icons.Outlined.Person
    "LOCATION" -> Icons.Outlined.LocationOn
    "LIGHT_BULB", "LAMP" -> if (on) Icons.Filled.LightbulbFilled else Icons.Outlined.Lightbulb
    "CAMERA" -> Icons.Outlined.Videocam
    "ALARM" -> Icons.Outlined.Security
    "SCRIPT" -> Icons.Outlined.PlayArrow
    "SCENE" -> Icons.Outlined.AutoAwesome
    "AUTOMATION" -> Icons.Outlined.AutoMode
    "BUTTON" -> Icons.Outlined.TouchApp
    "TOGGLE" -> Icons.Outlined.ToggleOn
    "TUNE" -> Icons.Outlined.Tune
    "UPDATE" -> Icons.Outlined.SystemUpdate
    "MEDIA" -> Icons.Outlined.Tv
    "COVER" -> Icons.Outlined.Blinds
    "TODO" -> Icons.Outlined.Checklist
    "SHOPPING" -> Icons.Outlined.ShoppingBasket
    "MOTION" -> Icons.Outlined.DirectionsRun
    "PROBLEM" -> Icons.Outlined.ReportProblem
    "RUNNING" -> Icons.Outlined.Autorenew
    "DATA" -> Icons.Outlined.DataUsage
    "WEATHER_SUNNY" -> Icons.Outlined.WbSunny
    "WEATHER_NIGHT" -> Icons.Outlined.NightsStay
    "WEATHER_CLOUDY" -> Icons.Outlined.Cloud
    "WEATHER_PARTLY" -> Icons.Outlined.WbCloudy
    "WEATHER_RAIN" -> Icons.Outlined.Umbrella
    "WEATHER_SNOW" -> Icons.Outlined.AcUnit
    "WEATHER_STORM" -> Icons.Outlined.Thunderstorm
    "WEATHER_WIND" -> Icons.Outlined.Air
    "WEATHER_FOG" -> Icons.Outlined.Dehaze
    "WEATHER_OTHER" -> Icons.Outlined.CloudQueue
    "SENSOR" -> Icons.Outlined.Sensors
    else -> Icons.Outlined.Sensors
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
