package com.hermes.agent.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import com.hermes.agent.data.hamobile.haLinkText
import com.hermes.agent.data.hamobile.haLocationHint
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Labels shown in the Home Assistant device section; one place so the UI and the docs agree. */
internal object HaMobileText {
    const val HEADER = "Home Assistant device"
    const val INTRO = "Registers Jeeves in Home Assistant as its own phone: it reports your location " +
        "(device_tracker) and receives Home Assistant notifications (notify.mobile_app_<name>), from any " +
        "network, so the official companion app is not needed. Uses the URL and access token above. " +
        "Off until you tap Register."
    const val NAME = "Device name"
    const val NAME_HINT = "Home Assistant builds the entity ids from this (Jeeves -> device_tracker.jeeves). Fixed once registered."
    const val REGISTER = "Register with Home Assistant"
    const val REMOVE = "Remove registration"
    const val SEND_NOW = "Send location now"
    const val RECONNECT = "Reconnect"
    const val LIVE_LINK = "Live link (instant notifications)"
    const val LIVE_LINK_HINT = "Keeps a connection open so Home Assistant notifications reach Jeeves instantly. " +
        "Android then shows a permanent notification. Off: location and Wi-Fi still report every 15 minutes, " +
        "but Home Assistant cannot send notifications to Jeeves."
    const val GRANT = "Allow location and notifications"
    const val BG_TITLE = "Allow location all the time"
    const val BG_BODY = "To keep your arrive and leave automations working while Jeeves is closed, Android needs " +
        "\"Allow all the time\" location access, which it asks for on a separate screen. On the next screen choose " +
        "\"Allow all the time\". Location is sent only to your own Home Assistant."
    const val BG_CONTINUE = "Continue"
    const val BG_LATER = "Not now"
}

private fun clock(at: Long) = SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(at))

/** "Home Assistant device": registers Jeeves as a mobile_app device (location + push notifications). Off by default. */
@Composable
fun HaMobileSection(viewModel: HaMobileViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val permissions = remember(tick, state.registered) { viewModel.permissions() }

    var explainBackground by remember { mutableStateOf(false) }
    val backgroundLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        tick++
        viewModel.onPermissionsChanged()
        viewModel.requestBatteryExemptionIfPending()
    }
    val baseLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        tick++
        viewModel.onPermissionsChanged()
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true || viewModel.permissions().fineLocation
        if (fine && !viewModel.permissions().backgroundLocation) explainBackground = true
        else viewModel.requestBatteryExemptionIfPending()
    }
    // Step 1 of 2: precise location and notifications. Step 2 (after an explanation): "all the time".
    val askPermissions = {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        baseLauncher.launch(wanted.toTypedArray())
    }

    // Launched here, not from the ViewModel: a launcher from a screen that was left would throw.
    val justRegistered by viewModel.justRegistered.collectAsStateWithLifecycle()
    LaunchedEffect(justRegistered) {
        if (justRegistered) {
            viewModel.consumeJustRegistered()
            askPermissions()
        }
    }

    if (explainBackground) {
        AlertDialog(
            onDismissRequest = { explainBackground = false; viewModel.requestBatteryExemptionIfPending() },
            title = { Text(HaMobileText.BG_TITLE) },
            text = { Text(HaMobileText.BG_BODY) },
            confirmButton = {
                TextButton(onClick = {
                    explainBackground = false
                    backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }) { Text(HaMobileText.BG_CONTINUE) }
            },
            dismissButton = { TextButton(onClick = { explainBackground = false; viewModel.requestBatteryExemptionIfPending() }) { Text(HaMobileText.BG_LATER) } },
        )
    }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(HaMobileText.INTRO, style = MaterialTheme.typography.bodySmall, color = muted)

            var name by remember(state.deviceName) { mutableStateOf(state.deviceName) }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(HaMobileText.NAME) },
                supportingText = { Text(HaMobileText.NAME_HINT) },
                enabled = !state.registered,
                singleLine = true,
                colors = com.hermes.agent.ui.theme.hermesFieldColors(),
                modifier = Modifier.fillMaxWidth().onFocusChanged {
                    if (!it.isFocused && name != state.deviceName) viewModel.setDeviceName(name)
                },
            )

            if (!state.registered) {
                OutlinedButton(
                    onClick = {
                        viewModel.setDeviceName(name)
                        viewModel.register()
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { ButtonLabel(if (busy) "Registering..." else HaMobileText.REGISTER) }
            } else {
                if (!permissions.fineLocation || !permissions.backgroundLocation || !permissions.notifications) {
                    OutlinedButton(
                        onClick = {
                            if (permissions.fineLocation && !permissions.backgroundLocation && permissions.notifications) {
                                explainBackground = true
                            } else {
                                askPermissions()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { ButtonLabel(HaMobileText.GRANT) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(HaMobileText.LIVE_LINK, style = MaterialTheme.typography.bodyLarge)
                        Text(HaMobileText.LIVE_LINK_HINT, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Switch(checked = state.liveLink, onCheckedChange = viewModel::setLiveLink)
                }
                OutlinedButton(
                    onClick = viewModel::sendLocationNow,
                    modifier = Modifier.fillMaxWidth(),
                ) { ButtonLabel(HaMobileText.SEND_NOW) }
                if (state.liveLink) {
                    OutlinedButton(
                        onClick = viewModel::reconnect,
                        modifier = Modifier.fillMaxWidth(),
                    ) { ButtonLabel(HaMobileText.RECONNECT) }
                }
                OutlinedButton(
                    onClick = viewModel::unregister,
                    modifier = Modifier.fillMaxWidth(),
                ) { ButtonLabel(HaMobileText.REMOVE) }
            }

            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            Text(
                text = if (state.registered) "Registered as \"${state.deviceName}\"" else "Not registered",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
            if (state.registered) {
                Text(
                    text = "Permissions: location " + (if (permissions.fineLocation) "precise" else "off") +
                        ", background " + (if (permissions.backgroundLocation) "on" else "off") +
                        ", notifications " + (if (permissions.notifications) "on" else "off"),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
                Text(
                    text = "Last location sent: " + if (state.lastLocationAt > 0) {
                        "${clock(state.lastLocationAt)} (accuracy ${state.lastLocationAccuracyM} m)"
                    } else "none yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
                Text(
                    text = if (!state.liveLink) "Notification channel: off (live link is off)" else
                        "Notification channel: " + haLinkText(state.link, System.currentTimeMillis()) +
                        (if (state.lastLinkAt > 0) ", last confirmed ${clock(state.lastLinkAt)}" else "") +
                        if (state.lastNotificationAt > 0) ", last notification ${clock(state.lastNotificationAt)}" else ", none received yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
                viewModel.watchStatus()?.let { Text(text = it, style = MaterialTheme.typography.bodySmall, color = muted) }
                haLocationHint(permissions.fineLocation, permissions.backgroundLocation)?.let { hint ->
                    Text(text = hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (state.channelError.isNotBlank()) {
                    Text(
                        text = "Notification channel error: ${state.channelError}" + if (state.channelErrorAt > 0) " (${clock(state.channelErrorAt)})" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (state.lastError.isNotBlank()) {
                    Text(
                        text = "Location error: ${state.lastError}" + if (state.lastErrorAt > 0) " (${clock(state.lastErrorAt)})" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
