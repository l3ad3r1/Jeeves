package com.hermes.agent.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.presence.HaPresenceInput
import com.hermes.agent.data.presence.HaPresenceStore
import com.hermes.agent.data.presence.HaPresenceUiState
import com.hermes.agent.data.presence.WebhookKind
import com.hermes.agent.data.presence.WebhookSave
import com.hermes.agent.work.HaPresenceScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Settings and actions for the Home Assistant presence reporter (Connections settings). */
@HiltViewModel
class HaPresenceViewModel @Inject constructor(
    private val store: HaPresenceStore,
    private val scheduler: HaPresenceScheduler,
) : ViewModel() {

    val state: StateFlow<HaPresenceUiState> = store.stateFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), store.state())

    /** Turning it on registers the network callback and the safety net and checks once; off undoes all of it. */
    fun setEnabled(enabled: Boolean) {
        store.enabled = enabled
        scheduler.updateSchedule(enabled)
        if (enabled) scheduler.enqueueCheck() else store.clearSnapshot()
    }

    /** Returns an error to show next to the field, or null when saved. */
    fun setHomeCheck(text: String): String? {
        if (text.isBlank()) { store.homeCheck = ""; return null }
        if (HaPresenceInput.parseHostPort(text) == null) return "Use host:port, for example 192.168.8.183:8123"
        store.homeCheck = text
        return null
    }

    fun setTailnetHost(text: String): String? {
        if (text.isBlank()) { store.tailnetHost = ""; return null }
        val host = HaPresenceInput.normalizeHost(text)
        if (host.isEmpty()) return "That is not a host name"
        store.tailnetHost = host
        return null
    }

    fun setTailnetPort(text: String): String? {
        val port = HaPresenceInput.normalizePort(text) ?: return "Port must be 1 to 65535"
        store.tailnetPort = port
        return null
    }

    fun setCheckEntity(text: String): String? {
        val entity = HaPresenceInput.normalizeEntity(text) ?: return "Use an entity id such as input_boolean.example"
        store.checkEntity = entity
        return null
    }

    /** Saves only the webhook id from a pasted URL or bare id; nothing is stored unless it is sealed. */
    fun setWebhook(kind: WebhookKind, text: String): WebhookSave = store.setWebhook(kind, text)

    fun clearWebhook(kind: WebhookKind) = store.clearWebhook(kind)

    /** Probe now through the same expedited job the network callback uses; reports only if the state changed. */
    fun checkNow() = scheduler.enqueueCheck(force = false)

    /** Probe now and report whatever it finds, even if that state was already reported. */
    fun reportNow() = scheduler.enqueueCheck(force = true)
}
