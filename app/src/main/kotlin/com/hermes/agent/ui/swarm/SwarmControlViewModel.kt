package com.hermes.agent.ui.swarm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.swarm.SwarmApi
import com.hermes.agent.data.swarm.SwarmControlStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SwarmControlState(val url: String, val hasToken: Boolean, val testResult: String = "")

/** Settings > Connections > Swarm control: where the control endpoint is, its token, and a test button. */
@HiltViewModel
class SwarmControlViewModel @Inject constructor(
    private val store: SwarmControlStore,
    private val api: SwarmApi,
) : ViewModel() {
    private val _state = MutableStateFlow(SwarmControlState(store.url, store.token.isNotEmpty()))
    val state: StateFlow<SwarmControlState> = _state

    fun setUrl(url: String) {
        store.url = url
        _state.value = _state.value.copy(url = store.url)
    }

    fun setToken(token: String) {
        if (token.isBlank()) return
        store.token = token
        _state.value = _state.value.copy(hasToken = true)
    }

    fun clearToken() {
        store.clearToken()
        _state.value = _state.value.copy(hasToken = false, testResult = "")
    }

    fun test() {
        viewModelScope.launch {
            _state.value = _state.value.copy(testResult = "Testing...")
            val reply = api.get("/status")
            val text = when {
                reply.ok -> "Connected."
                reply.code == 401 -> "Reached op8, but the token was refused."
                reply.code == 403 -> "Reached op8, but this phone is not on its allow list."
                else -> "Failed: ${reply.body.take(120)}"
            }
            _state.value = _state.value.copy(testResult = text)
        }
    }
}
