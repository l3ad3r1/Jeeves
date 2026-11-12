package com.hermes.agent.data.presence

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules the delayed re-probe the state machine asks for. Implemented by the WorkManager scheduler. */
fun interface HaPresenceReprobeScheduler {
    fun scheduleReprobe(delayMs: Long)
}

sealed interface PresenceRunResult {
    data object Disabled : PresenceRunResult
    data object NotConfigured : PresenceRunResult
    data class Checked(val observed: PresenceState?, val action: PresenceAction, val report: ReportResult?) : PresenceRunResult
}

/**
 * One presence check: probe, ask the state machine, report if it says so, remember the outcome.
 * Shared by the background worker and the "Check now" buttons; a lock keeps two runs from
 * overlapping. The persisted snapshot is the only state, so it works from a freshly started process.
 */
@Singleton
class HaPresenceRunner @Inject constructor(
    private val store: HaPresenceStore,
    private val probe: HaPresenceProbe,
    private val reporter: HaPresenceReporter,
    private val reprobe: HaPresenceReprobeScheduler,
) {
    private val lock = Mutex()

    suspend fun run(force: Boolean = false, now: () -> Long = System::currentTimeMillis): PresenceRunResult {
        if (!store.enabled) return PresenceRunResult.Disabled
        return lock.withLock {
            val config = store.config()
            if (config == null) {
                store.recordResult("${time(now())} not configured: set the home network check (host:port)", now())
                return@withLock PresenceRunResult.NotConfigured
            }
            val up = probe.check(config.probe) is ProbeResult.Up
            store.lastCheckAt = now()
            val step = HaPresenceStateMachine.onProbe(store.loadSnapshot(), up, now(), force)
            store.saveSnapshot(step.snapshot)
            when (val action = step.action) {
                PresenceAction.None -> PresenceRunResult.Checked(step.snapshot.observed, action, null)
                is PresenceAction.Reprobe -> {
                    reprobe.scheduleReprobe(action.delayMs)
                    PresenceRunResult.Checked(step.snapshot.observed, action, null)
                }
                is PresenceAction.Report -> {
                    val result = try {
                        reporter.report(action.state)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Class name only: a message could carry the request URL.
                        Timber.tag(TAG).w("report failed: ${e.javaClass.simpleName}")
                        ReportResult(ReportOutcome.NETWORK_ERROR, "failed (${e.javaClass.simpleName})")
                    }
                    val at = now()
                    store.saveSnapshot(
                        HaPresenceStateMachine.onReportResult(step.snapshot, action.state, result.outcome.delivered, at),
                    )
                    store.recordResult(describe(action.state, result, at), at)
                    PresenceRunResult.Checked(step.snapshot.observed, action, result)
                }
            }
        }
    }

    /** Reporter details that start with "reported" mean the webhook was sent; anything else was not. */
    private fun describe(state: PresenceState, result: ReportResult, at: Long): String {
        val prefix = "${time(at)} ${HaPresenceReporter.label(state)} -> "
        return if (result.detail.startsWith("reported")) prefix + result.detail else prefix + "not reported: " + result.detail
    }

    private fun time(at: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))

    private companion object {
        const val TAG = "HaPresence"
    }
}
