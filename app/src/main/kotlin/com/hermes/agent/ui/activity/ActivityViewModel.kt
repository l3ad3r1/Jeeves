package com.hermes.agent.ui.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.work.WorkFilter
import com.hermes.agent.data.work.WorkItem
import com.hermes.agent.data.work.WorkRepository
import com.hermes.agent.data.work.WorkState
import com.hermes.agent.domain.tool.PendingConfirmation
import com.hermes.agent.domain.tool.ToolConfirmationService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** All work, filtered, plus the tool call (if any) waiting for the user's OK. */
@HiltViewModel
class ActivityViewModel @Inject constructor(
    workRepository: WorkRepository,
    private val toolConfirmationService: ToolConfirmationService,
) : ViewModel() {

    private val _filter = MutableStateFlow(WorkFilter.ALL)
    val filter: StateFlow<WorkFilter> = _filter.asStateFlow()

    private val all: StateFlow<List<WorkItem>> = workRepository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val items: StateFlow<List<WorkItem>> = combine(all, _filter) { items, f -> items.filter { it.state in f.states } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** How many items each filter would show, for the chip labels. */
    val counts: StateFlow<Map<WorkFilter, Int>> = all
        .map { items -> WorkFilter.entries.associateWith { f -> items.count { it.state in f.states } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val pendingApproval: StateFlow<PendingConfirmation?> = toolConfirmationService.pendingRequest

    fun setFilter(f: WorkFilter) { _filter.value = f }

    fun answer(requestId: String, approved: Boolean) =
        toolConfirmationService.submitConfirmation(requestId, approved)
}

/**
 * App-shell state: the pending approval, shown as a dialog on any screen that does not show its
 * own, and the number of things waiting on the user, shown as a badge on the Activity tab.
 */
@HiltViewModel
class ShellViewModel @Inject constructor(
    workRepository: WorkRepository,
    private val toolConfirmationService: ToolConfirmationService,
) : ViewModel() {

    val pendingApproval: StateFlow<PendingConfirmation?> = toolConfirmationService.pendingRequest

    val needsYouCount: StateFlow<Int> = combine(workRepository.observe(), pendingApproval) { items, pending ->
        items.count { it.state == WorkState.NEEDS_YOU } + if (pending != null) 1 else 0
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun answer(requestId: String, approved: Boolean) =
        toolConfirmationService.submitConfirmation(requestId, approved)
}
