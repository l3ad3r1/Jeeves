package com.hermes.agent.data.evolution

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Feature-evolution preferences, kept on the device (not in backups' shared
 * settings) because the bot choices name profiles on this user's own PC.
 *
 * The weekly analysis is OFF by default: it sends anonymised usage evidence to a
 * cloud model, which is a choice the user makes. "Analyze now" works either way,
 * and nothing is ever built or installed without a separate approval.
 */
@Singleton
class EvolutionSettings @Inject constructor(
    @ApplicationContext context: Context,
) {
    data class State(
        val weeklyAnalysis: Boolean = false,
        val builderProfile: String = "",
        val reviewerProfile: String = "",
        val lastAnalysisAt: Long = 0L,
        val lastAnalysisResult: String = "",
        /** Autonomous mode: approves, builds and installs without a tap. Off until the user turns it on. */
        val autonomous: Boolean = false,
        val autoWindowStart: Long = 0L,
        val autoCount: Int = 0,
        /** Daily export of evaluation cases to the PC lab through the relay. Off until turned on. */
        val exportEvalCases: Boolean = false,
        val lastEvalExportAt: Long = 0L,
        val lastEvalExportResult: String = "",
    )

    private val prefs = context.getSharedPreferences("feature_evolution", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()

    fun current(): State = _state.value

    fun setWeeklyAnalysis(enabled: Boolean) = write { putBoolean(KEY_WEEKLY, enabled) }
    /** The kill switch. Turning it on also turns the weekly analysis on: there is nothing to act on without it. */
    fun setAutonomous(enabled: Boolean) = write {
        putBoolean(KEY_AUTONOMOUS, enabled)
        if (enabled) putBoolean(KEY_WEEKLY, true)
    }

    /** Counts one automatic approval against the weekly cap; false once the cap is reached. */
    @Synchronized
    fun reserveAutoApproval(now: Long): Boolean {
        val s = _state.value
        val fresh = now - s.autoWindowStart >= AutopilotPolicy.WINDOW_MS
        val count = if (fresh) 0 else s.autoCount
        if (count >= AutopilotPolicy.MAX_AUTO_APPROVALS) return false
        write {
            putLong(KEY_AUTO_START, if (fresh) now else s.autoWindowStart)
            putInt(KEY_AUTO_COUNT, count + 1)
        }
        return true
    }

    fun setExportEvalCases(enabled: Boolean) = write { putBoolean(KEY_EXPORT, enabled) }

    fun recordEvalExport(at: Long, result: String) = write {
        putLong(KEY_EXPORT_AT, at)
        putString(KEY_EXPORT_RESULT, result.take(300))
    }

    fun setBuilderProfile(profile: String) = write { putString(KEY_BUILDER, profile.trim()) }
    fun setReviewerProfile(profile: String) = write { putString(KEY_REVIEWER, profile.trim()) }

    fun recordAnalysis(at: Long, result: String) = write {
        putLong(KEY_LAST_AT, at)
        putString(KEY_LAST_RESULT, result.take(300))
    }

    private fun write(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        _state.value = read()
    }

    private fun read() = State(
        weeklyAnalysis = prefs.getBoolean(KEY_WEEKLY, false),
        builderProfile = prefs.getString(KEY_BUILDER, null).orEmpty(),
        reviewerProfile = prefs.getString(KEY_REVIEWER, null).orEmpty(),
        lastAnalysisAt = prefs.getLong(KEY_LAST_AT, 0L),
        lastAnalysisResult = prefs.getString(KEY_LAST_RESULT, null).orEmpty(),
        autonomous = prefs.getBoolean(KEY_AUTONOMOUS, false),
        autoWindowStart = prefs.getLong(KEY_AUTO_START, 0L),
        autoCount = prefs.getInt(KEY_AUTO_COUNT, 0),
        exportEvalCases = prefs.getBoolean(KEY_EXPORT, false),
        lastEvalExportAt = prefs.getLong(KEY_EXPORT_AT, 0L),
        lastEvalExportResult = prefs.getString(KEY_EXPORT_RESULT, null).orEmpty(),
    )

    private companion object {
        const val KEY_WEEKLY = "weekly_analysis"
        const val KEY_BUILDER = "builder_profile"
        const val KEY_REVIEWER = "reviewer_profile"
        const val KEY_LAST_AT = "last_analysis_at"
        const val KEY_LAST_RESULT = "last_analysis_result"
        const val KEY_AUTONOMOUS = "autonomous"
        const val KEY_AUTO_START = "auto_window_start"
        const val KEY_AUTO_COUNT = "auto_count"
        const val KEY_EXPORT = "export_eval_cases"
        const val KEY_EXPORT_AT = "last_eval_export_at"
        const val KEY_EXPORT_RESULT = "last_eval_export_result"
    }
}
