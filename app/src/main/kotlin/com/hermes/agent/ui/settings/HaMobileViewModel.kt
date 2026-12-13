package com.hermes.agent.ui.settings

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.hamobile.HaMobileClient
import com.hermes.agent.data.hamobile.HaMobileLocations
import com.hermes.agent.data.hamobile.HaMobileStore
import com.hermes.agent.data.hamobile.HaMobileUiState
import com.hermes.agent.data.hamobile.HaRegisterResult
import com.hermes.agent.service.AgentServiceController
import com.hermes.agent.work.HaMobileScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Which of the three permissions the Home Assistant device wants are in place. */
data class HaMobilePermissions(val fineLocation: Boolean, val backgroundLocation: Boolean, val notifications: Boolean)

/** Settings and actions for Jeeves as a Home Assistant mobile_app device (Connections settings). */
@HiltViewModel
class HaMobileViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: HaMobileStore,
    private val client: HaMobileClient,
    private val scheduler: HaMobileScheduler,
    private val locations: HaMobileLocations,
    private val watch: com.hermes.agent.watch.WatchHaDevice,
) : ViewModel() {

    val state: StateFlow<HaMobileUiState> = store.stateFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), store.state())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _justRegistered = MutableStateFlow(false)

    /** True once after a successful registration, so the screen (not this ViewModel) starts the permission prompts. */
    val justRegistered: StateFlow<Boolean> = _justRegistered.asStateFlow()

    fun consumeJustRegistered() { _justRegistered.value = false }

    private var batteryPromptPending = false

    /** The Doze exemption prompt, shown once, after the permission prompts so the two dialogs never race. */
    fun requestBatteryExemptionIfPending() {
        if (!batteryPromptPending) return
        batteryPromptPending = false
        AgentServiceController.requestBatteryOptimizationExemption(context)
    }

    fun permissions() = HaMobilePermissions(
        fineLocation = locations.hasFine(),
        backgroundLocation = locations.hasBackground(),
        notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
    )

    /** The name HA shows and builds `device_tracker.<name>` / `notify.mobile_app_<name>` from; fixed at registration. */
    fun setDeviceName(text: String) {
        if (!store.registered) store.deviceName = text
    }

    /** Registers with Home Assistant, then starts everything. On success [justRegistered] fires. */
    fun register() {
        if (_busy.value) return
        _busy.value = true
        _message.value = null
        viewModelScope.launch {
            try {
                when (val result = client.register()) {
                    HaRegisterResult.Registered -> {
                        scheduler.apply()
                        scheduler.enqueueLocation(force = true)
                        _message.value = "Registered. Look for a device named \"${store.deviceName}\" in Home Assistant."
                        batteryPromptPending = true
                        _justRegistered.value = true
                    }
                    is HaRegisterResult.Failed -> _message.value = result.reason
                }
            } finally {
                _busy.value = false
            }
        }
    }

    /** Forgets the registration here. Home Assistant keeps its device until the user deletes it there. */
    fun unregister() {
        store.clearRegistration()
        scheduler.apply()
        _message.value = "Removed from Jeeves. To finish, delete the device in Home Assistant: Settings > Devices & services > Mobile App."
    }

    /** After a permission answer: location updates can only be requested once the permission exists. */
    fun onPermissionsChanged() {
        if (store.registered) {
            scheduler.apply()
            scheduler.enqueueLocation(force = true)
        }
    }

    fun sendLocationNow() {
        scheduler.enqueueLocation(force = true)
        _message.value = "Location report queued."
    }

    /** One line on the watch as its own Home Assistant device; null when it has never reported. */
    fun watchStatus(): String? {
        val w = watch.store.state()
        val fmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault())
        return when {
            w.registered -> "Watch: registered as \"${w.deviceName}\"" +
                (if (w.lastLocationAt > 0) ", last GPS fix ${fmt.format(java.util.Date(w.lastLocationAt))} (accuracy ${w.lastLocationAccuracyM} m)" else ", no GPS fix sent yet") +
                (if (w.lastError.isNotBlank()) ". Last problem: ${w.lastError}" else "")
            w.lastError.isNotBlank() -> "Watch: not registered yet (${w.lastError})"
            else -> "Watch: registers itself on its first GPS fix (open Jeeves on the watch and allow location)"
        }
    }

    /** Turns the always-on push link on or off; [HaMobileStore.liveLink] says what each costs. */
    fun setLiveLink(on: Boolean) {
        store.liveLink = on
        if (!on) store.clearChannelError()
        scheduler.apply()
        _message.value = if (on) {
            "Live link on: Home Assistant notifications arrive instantly; Android shows a notification while it runs."
        } else {
            "Live link off: location and Wi-Fi still report every 15 minutes; Home Assistant notifications to Jeeves are not delivered."
        }
    }

    /** Restarts the push service, e.g. after fixing the token it was refused with. */
    fun reconnect() {
        store.clearChannelError()
        scheduler.apply()
    }
}
