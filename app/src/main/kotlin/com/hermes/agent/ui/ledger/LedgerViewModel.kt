package com.hermes.agent.ui.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.domain.ledger.ActivityLedger
import com.hermes.agent.domain.model.ActivityEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Which receipts to show: the phone-as-computer steps can be looked at on their own. */
enum class LedgerFilter(val label: String, val tools: Set<String>?) {
    ALL("All", null),
    BROWSER("Browser", setOf("browser", "web_fetch", "web_search")),
    SHELL("Shell", setOf("shell", "termux")),
    APPS("Apps", setOf("app_launch", "app_tap", "app_type", "app_swipe", "app_analyze_screen")),
    ;

    fun matches(entry: ActivityEntry): Boolean = tools == null || entry.title in tools
}

@HiltViewModel
class LedgerViewModel @Inject constructor(
    ledger: ActivityLedger,
) : ViewModel() {

    private val _filter = MutableStateFlow(LedgerFilter.ALL)
    val filter: StateFlow<LedgerFilter> = _filter.asStateFlow()

    val entries: StateFlow<List<ActivityEntry>> = combine(ledger.observeRecent(), _filter) { all, f -> all.filter(f::matches) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setFilter(f: LedgerFilter) {
        _filter.value = f
    }
}
