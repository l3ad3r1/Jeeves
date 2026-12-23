package com.hermes.agent.ui.life

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.life.LifeApi
import com.hermes.agent.data.life.LifeMemoryStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LifeMemoryState(val url: String, val hasToken: Boolean, val hasAgentToken: Boolean = false, val testResult: String = "")

/** Settings > Connections > Life memory: where life-chief is, the agent and admin tokens, and a test button. */
@HiltViewModel
class LifeMemoryViewModel @Inject constructor(
    private val store: LifeMemoryStore,
    private val api: LifeApi,
) : ViewModel() {
    private val _state = MutableStateFlow(LifeMemoryState(store.url, store.token.isNotEmpty(), store.agentToken.isNotEmpty()))
    val state: StateFlow<LifeMemoryState> = _state

    fun setUrl(url: String) {
        store.url = url // a different server drops the saved token
        _state.value = _state.value.copy(url = store.url, hasToken = store.token.isNotEmpty(), hasAgentToken = store.agentToken.isNotEmpty())
    }

    fun setToken(token: String) {
        if (token.isBlank()) return
        store.token = token
        _state.value = _state.value.copy(hasToken = true)
    }

    fun setAgentToken(token: String) {
        if (token.isBlank()) return
        store.agentToken = token
        _state.value = _state.value.copy(hasAgentToken = true)
    }

    fun test() {
        viewModelScope.launch {
            _state.value = _state.value.copy(testResult = "Testing...")
            if (!api.configured()) {
                _state.value = _state.value.copy(testResult = "Enter the token for this address first.")
                return@launch
            }
            fun verdict(label: String, code: Int, body: String) = when {
                code in 200..299 -> "$label: connected."
                code == 401 -> "$label: reached op8, but the token was refused."
                code == 403 -> "$label: refused (wrong token type, or this phone is not allowed)."
                code == -1 -> "$label: $body"
                else -> "$label: failed (${body.take(80)})"
            }
            val everyday = api.get("/memory/pending/count")
            val admin = api.get("/memory/pending")
            val text = verdict("Everyday", everyday.code, everyday.body) + "\n" + verdict("Approvals", admin.code, admin.body)
            _state.value = _state.value.copy(testResult = text)
        }
    }
}
