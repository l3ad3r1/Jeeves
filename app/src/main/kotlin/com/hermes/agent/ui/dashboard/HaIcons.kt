package com.hermes.agent.ui.dashboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.ElectricalServices
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Outlet
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Air
import androidx.compose.ui.graphics.vector.ImageVector
import com.hermes.agent.data.homeassistant.HaItem

/** The glyph for an entity, from its domain and device class. */
internal fun haIcon(item: HaItem): ImageVector = when (item.domain) {
    "light" -> Icons.Outlined.Lightbulb
    "switch" -> if (item.deviceClass == "outlet") Icons.Outlined.Outlet else Icons.Outlined.PowerSettingsNew
    "input_boolean" -> Icons.Outlined.ToggleOn
    "script" -> Icons.Outlined.PlayArrow
    "scene" -> Icons.Outlined.AutoAwesome
    "alarm_control_panel" -> Icons.Outlined.Security
    "camera" -> Icons.Outlined.Videocam
    "update" -> Icons.Outlined.SystemUpdate
    "select", "input_select", "number", "input_number" -> Icons.Outlined.Tune
    "device_tracker" -> Icons.Outlined.LocationOn
    "lock" -> Icons.Outlined.Lock
    "binary_sensor" -> when (item.deviceClass) {
        "connectivity" -> Icons.Outlined.Wifi
        "motion", "occupancy", "presence" -> Icons.Outlined.DirectionsRun
        "running" -> Icons.Outlined.Memory
        "problem", "safety" -> Icons.Outlined.Router
        else -> Icons.Outlined.Sensors
    }
    "sensor" -> when (item.deviceClass) {
        "power", "energy", "apparent_power", "power_factor" -> Icons.Outlined.Bolt
        "voltage", "current", "frequency" -> Icons.Outlined.ElectricalServices
        "temperature" -> Icons.Outlined.Thermostat
        "humidity", "moisture" -> Icons.Outlined.WaterDrop
        "battery" -> Icons.Outlined.BatteryFull
        "timestamp", "date", "duration" -> Icons.Outlined.Schedule
        "data_rate", "data_size", "signal_strength" -> Icons.Outlined.Speed
        else -> Icons.Outlined.Sensors
    }
    else -> Icons.Outlined.Sensors
}

/** The glyph for a `weather.*` condition. */
internal fun haWeatherIcon(condition: String): ImageVector = when (condition) {
    "sunny" -> Icons.Outlined.WbSunny
    "clear-night" -> Icons.Outlined.NightsStay
    "rainy", "pouring" -> Icons.Outlined.Umbrella
    "snowy", "snowy-rainy", "hail" -> Icons.Outlined.AcUnit
    "lightning", "lightning-rainy" -> Icons.Outlined.Thunderstorm
    "windy", "windy-variant" -> Icons.Outlined.Air
    else -> Icons.Outlined.Cloud
}
