package com.hermes.agent.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.memory.MemoryConsolidator
import com.hermes.agent.data.today.Idea
import com.hermes.agent.data.today.NextAlarm
import com.hermes.agent.data.today.TodayLogic
import com.hermes.agent.data.today.WatchSummary
import com.hermes.agent.data.today.Watches
import com.hermes.agent.data.work.WorkRepository
import com.hermes.agent.data.work.WorkState
import com.hermes.agent.domain.model.ScheduledTask
import com.hermes.agent.domain.repository.CronRepository
import com.hermes.agent.domain.repository.KanbanRepository
import com.hermes.agent.domain.repository.MemoryRepository
import com.hermes.agent.util.IdGenerator
import com.hermes.agent.work.CronScheduler
import com.jeeves.core.settings.JeevesSettings
import com.sassybutler.alarm.AlarmStore
import com.sassybutler.alarm.CalendarSyncManager
import com.sassybutler.alarm.WeatherService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The parts of the day read from the device (alarms, calendar, weather); refreshed on resume. */
data class DayGlance(
    val nextAlarm: NextAlarm? = null,
    val events: List<CalendarSyncManager.TodayEvent> = emptyList(),
    val calendarAllowed: Boolean = false,
    val weather: String? = null,
)

/** Work counts for the Today summary line. */
data class WorkGlance(val needsYou: Int = 0, val running: Int = 0)

/**
 * The Today briefing: the day at a glance, what is waiting on you, ideas drawn from things you
 * said you would do, and the watches Jeeves keeps for you.
 */
@HiltViewModel
class TodayViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    workRepository: WorkRepository,
    memoryRepository: MemoryRepository,
    private val cronRepository: CronRepository,
    private val cronScheduler: CronScheduler,
    private val kanbanRepository: KanbanRepository,
) : ViewModel() {

    private val _day = MutableStateFlow(DayGlance())
    val day: StateFlow<DayGlance> = _day.asStateFlow()

    val work: StateFlow<WorkGlance> = workRepository.observe()
        .map { items ->
            WorkGlance(
                needsYou = items.count { it.state == WorkState.NEEDS_YOU },
                running = items.count { it.state == WorkState.RUNNING },
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkGlance())

    val ideas: StateFlow<List<Idea>> =
        combine(memoryRepository.observeMemories(), JeevesSettings.dismissedIdeasFlow(context)) { memories, dismissed ->
            TodayLogic.ideas(
                memories = memories,
                dismissed = dismissed,
                commitmentPrefix = MemoryConsolidator.COMMITMENT_PREFIX,
                nowMillis = System.currentTimeMillis(),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val watches: StateFlow<List<WatchSummary>> = cronRepository.observe()
        .map { tasks -> tasks.mapNotNull(Watches::parse) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Re-reads alarms, today's calendar and cached weather; cheap, called when Today resumes. */
    fun refresh() {
        viewModelScope.launch {
            _day.value = withContext(Dispatchers.IO) {
                val calendarAllowed = CalendarSyncManager.hasReadPermission(context)
                DayGlance(
                    nextAlarm = TodayLogic.nextAlarm(AlarmStore.all(context)),
                    events = if (calendarAllowed) runCatching { CalendarSyncManager.todayEvents(context) }.getOrDefault(emptyList()) else emptyList(),
                    calendarAllowed = calendarAllowed,
                    weather = WeatherService.cached(context)?.sentence(),
                )
            }
        }
    }

    fun dismissIdea(idea: Idea) = JeevesSettings.dismissIdea(context, idea.id)

    /** Accepting an idea puts it on the task board and takes it off Today. */
    fun ideaToTask(idea: Idea) {
        viewModelScope.launch {
            kanbanRepository.create(title = idea.evidence.replaceFirstChar { it.uppercase() }, body = "From something you said you would do.")
            JeevesSettings.dismissIdea(context, idea.id)
        }
    }

    /** Persist and schedule together (L-005). */
    fun addWatch(what: String, condition: String, cronExpression: String) {
        if (what.isBlank() || condition.isBlank()) return
        val task = ScheduledTask(
            id = IdGenerator.newId(),
            label = "Watch: ${what.trim().take(40)}",
            prompt = Watches.storedPrompt(what, condition),
            cronExpression = cronExpression,
        )
        viewModelScope.launch {
            cronRepository.add(task)
            cronScheduler.schedule(task)
        }
    }

    fun toggleWatch(id: String) {
        viewModelScope.launch {
            cronRepository.toggle(id)
            val toggled = cronRepository.observe().first().find { it.id == id } ?: return@launch
            if (toggled.isEnabled) cronScheduler.schedule(toggled) else cronScheduler.cancel(id)
        }
    }

    fun deleteWatch(id: String) {
        viewModelScope.launch {
            cronRepository.delete(id)
            cronScheduler.cancel(id)
        }
    }
}
