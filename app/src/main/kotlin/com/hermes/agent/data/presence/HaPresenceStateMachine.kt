package com.hermes.agent.data.presence

enum class PresenceState { HOME, AWAY }

/** Everything the state machine knows. Persisted by [HaPresenceStore] because every run may be a fresh process. */
data class PresenceSnapshot(
    /** What the last probe(s) say. Null until a probe has produced a result (startup). */
    val observed: PresenceState? = null,
    /** The last state Home Assistant accepted (and, with a check entity, confirmed). Null = never. */
    val reported: PresenceState? = null,
    /** When the current streak of failed probes began; 0 when the last probe succeeded. */
    val awaySince: Long = 0L,
    val lastAttemptAt: Long = 0L,
    val lastAttemptOk: Boolean = true,
)

sealed interface PresenceAction {
    data object None : PresenceAction
    data class Report(val state: PresenceState) : PresenceAction

    /** Probe again in [delayMs]: inside the away debounce window, or waiting out the flap cooldown. */
    data class Reprobe(val delayMs: Long) : PresenceAction
}

data class PresenceStep(val snapshot: PresenceSnapshot, val action: PresenceAction)

/**
 * Decides when to tell Home Assistant. No clock, no I/O: callers pass `now`.
 *
 * - arriving is reported at once; leaving only after probes have failed for [AWAY_DEBOUNCE_MS]
 * - nothing is reported until a probe has produced a result
 * - an unchanged state is never reported again
 * - a report that was not delivered leaves `reported` unchanged, so the next run sends it again
 * - two reports are never closer than [MIN_REPORT_INTERVAL_MS], and a failed one is not retried
 *   sooner than [FAILURE_RETRY_INTERVAL_MS]
 */
object HaPresenceStateMachine {
    /** How long probes must keep failing before "left" is reported. */
    const val AWAY_DEBOUNCE_MS = 150_000L

    /** Gap between the re-probes scheduled inside the debounce window. */
    const val REPROBE_INTERVAL_MS = 60_000L

    /** Cooldown after a delivered report, so a flapping Wi-Fi cannot spam Home Assistant. */
    const val MIN_REPORT_INTERVAL_MS = 60_000L

    /** After a failed report, the next run waits at least this long before trying again. */
    const val FAILURE_RETRY_INTERVAL_MS = 300_000L

    /** [force] (the "report now" button) skips the debounce, the cooldown and duplicate suppression. */
    fun onProbe(s: PresenceSnapshot, up: Boolean, now: Long, force: Boolean = false): PresenceStep {
        if (up) return decide(s.copy(observed = PresenceState.HOME, awaySince = 0L), PresenceState.HOME, now, force)

        val since = if (s.awaySince == 0L) now else s.awaySince
        val elapsed = now - since
        if (force || s.reported == PresenceState.AWAY || elapsed >= AWAY_DEBOUNCE_MS) {
            return decide(s.copy(observed = PresenceState.AWAY, awaySince = since), PresenceState.AWAY, now, force)
        }
        val wait = minOf(REPROBE_INTERVAL_MS, AWAY_DEBOUNCE_MS - elapsed).coerceAtLeast(1_000L)
        return PresenceStep(s.copy(awaySince = since), PresenceAction.Reprobe(wait))
    }

    fun onReportResult(s: PresenceSnapshot, state: PresenceState, delivered: Boolean, now: Long): PresenceSnapshot =
        s.copy(
            reported = if (delivered) state else s.reported,
            lastAttemptAt = now,
            lastAttemptOk = delivered,
        )

    private fun decide(s: PresenceSnapshot, desired: PresenceState, now: Long, force: Boolean): PresenceStep {
        if (force) return PresenceStep(s, PresenceAction.Report(desired))
        if (s.reported == desired) return PresenceStep(s, PresenceAction.None)
        if (s.lastAttemptAt != 0L) {
            val interval = if (s.lastAttemptOk) MIN_REPORT_INTERVAL_MS else FAILURE_RETRY_INTERVAL_MS
            val remaining = s.lastAttemptAt + interval - now
            if (remaining > 0) {
                // Cooldown after a failure waits for the next natural run; after a success the
                // state must not be lost, so look again when the cooldown ends.
                return if (s.lastAttemptOk) PresenceStep(s, PresenceAction.Reprobe(remaining.coerceAtLeast(1_000L)))
                else PresenceStep(s, PresenceAction.None)
            }
        }
        return PresenceStep(s, PresenceAction.Report(desired))
    }
}
