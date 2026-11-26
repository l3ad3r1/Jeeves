package com.hermes.agent.ui.postoffice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.postoffice.PostOfficeFeedFetcher
import com.hermes.agent.data.postoffice.PostOfficeFeedState
import com.hermes.agent.data.postoffice.PostOfficeFeedStore
import com.hermes.agent.work.PostOfficeFeedScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Settings + actions for the Post Office mail pull (Connections settings, Post Office screen). */
@HiltViewModel
class PostOfficeFeedViewModel @Inject constructor(
    private val store: PostOfficeFeedStore,
    private val fetcher: PostOfficeFeedFetcher,
    private val scheduler: PostOfficeFeedScheduler,
) : ViewModel() {

    val state: StateFlow<PostOfficeFeedState> = store.stateFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), store.state())

    fun setEnabled(enabled: Boolean) {
        store.enabled = enabled
        scheduler.updateSchedule(enabled)
        if (enabled) viewModelScope.launch { fetcher.fetchIfDue() }
    }

    fun setUrl(url: String) {
        store.url = url
    }

    fun setToken(token: String) {
        if (token.isNotBlank()) store.token = token
    }

    fun fetchNow() {
        viewModelScope.launch { fetcher.fetchNow() }
    }

    /** Throttled; called when the app comes to the foreground and when the Post Office screen opens. */
    fun refreshIfDue() {
        viewModelScope.launch { fetcher.fetchIfDue() }
    }
}
