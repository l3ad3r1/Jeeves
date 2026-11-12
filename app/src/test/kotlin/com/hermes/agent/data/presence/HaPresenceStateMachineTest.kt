package com.hermes.agent.data.presence

import com.hermes.agent.data.presence.HaPresenceStateMachine.AWAY_DEBOUNCE_MS
import com.hermes.agent.data.presence.HaPresenceStateMachine.FAILURE_RETRY_INTERVAL_MS
import com.hermes.agent.data.presence.HaPresenceStateMachine.MIN_REPORT_INTERVAL_MS
import com.hermes.agent.data.presence.HaPresenceStateMachine.REPROBE_INTERVAL_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HaPresenceStateMachineTest {

    private val t0 = 1_000_000L
    private val sm = HaPresenceStateMachine

    private fun PresenceStep.report() = (action as? PresenceAction.Report)?.state

    @Test
    fun `startup is unknown and nothing is reported before a probe result`() {
        val fresh = PresenceSnapshot()
        assertEquals(null, fresh.observed)
        assertEquals(null, fresh.reported)
        // The first failed probe is only a candidate: no report, a re-probe is scheduled.
        val step = sm.onProbe(fresh, up = false, now = t0)
        assertTrue(step.action is PresenceAction.Reprobe)
        assertEquals(null, step.snapshot.observed)
        assertEquals(t0, step.snapshot.awaySince)
    }

    @Test
    fun `arriving is reported immediately`() {
        val step = sm.onProbe(PresenceSnapshot(), up = true, now = t0)
        assertEquals(PresenceState.HOME, step.report())
        assertEquals(PresenceState.HOME, step.snapshot.observed)
    }

    @Test
    fun `leaving is reported only after probes keep failing for the debounce window`() {
        var s = PresenceSnapshot(observed = PresenceState.HOME, reported = PresenceState.HOME, lastAttemptAt = t0 - 3_600_000)
        var now = t0
        s = sm.onProbe(s, false, now).also { assertTrue(it.action is PresenceAction.Reprobe) }.snapshot
        // Still inside the window: re-probe, no report.
        now += REPROBE_INTERVAL_MS
        s = sm.onProbe(s, false, now).also { assertTrue(it.action is PresenceAction.Reprobe) }.snapshot
        now += REPROBE_INTERVAL_MS
        s = sm.onProbe(s, false, now).also { assertTrue(it.action is PresenceAction.Reprobe) }.snapshot
        // One probe short of the window is still not enough.
        now = t0 + AWAY_DEBOUNCE_MS - 1
        assertTrue(sm.onProbe(s, false, now).action is PresenceAction.Reprobe)
        // At the window end it reports.
        now = t0 + AWAY_DEBOUNCE_MS
        val step = sm.onProbe(s, false, now)
        assertEquals(PresenceState.AWAY, step.report())
        assertEquals(PresenceState.AWAY, step.snapshot.observed)
    }

    @Test
    fun `reprobe delay never overshoots the end of the window`() {
        val s = PresenceSnapshot(reported = PresenceState.HOME, awaySince = t0, lastAttemptAt = 1)
        val step = sm.onProbe(s, false, t0 + AWAY_DEBOUNCE_MS - 5_000)
        assertEquals(PresenceAction.Reprobe(5_000), step.action)
        val early = sm.onProbe(s, false, t0 + 1_000)
        assertEquals(PresenceAction.Reprobe(REPROBE_INTERVAL_MS), early.action)
    }

    @Test
    fun `a probe that succeeds inside the window cancels the away candidate and reports nothing`() {
        val home = PresenceSnapshot(observed = PresenceState.HOME, reported = PresenceState.HOME, lastAttemptAt = 1)
        val failing = sm.onProbe(home, false, t0).snapshot
        assertEquals(t0, failing.awaySince)
        val back = sm.onProbe(failing, true, t0 + 40_000)
        assertEquals(PresenceAction.None, back.action)
        assertEquals(0L, back.snapshot.awaySince)
        // A later failure starts a fresh window rather than inheriting the old start.
        val again = sm.onProbe(back.snapshot, false, t0 + 200_000)
        assertEquals(t0 + 200_000, again.snapshot.awaySince)
        assertTrue(again.action is PresenceAction.Reprobe)
    }

    @Test
    fun `an unchanged state is never reported twice`() {
        val home = PresenceSnapshot(observed = PresenceState.HOME, reported = PresenceState.HOME, lastAttemptAt = 1)
        repeat(5) { assertEquals(PresenceAction.None, sm.onProbe(home, true, t0 + it * 900_000L).action) }
        val away = PresenceSnapshot(observed = PresenceState.AWAY, reported = PresenceState.AWAY, lastAttemptAt = 1)
        repeat(5) { assertEquals(PresenceAction.None, sm.onProbe(away, false, t0 + it * 900_000L).action) }
    }

    @Test
    fun `once away is reported a failing probe needs no further debounce`() {
        val away = PresenceSnapshot(observed = PresenceState.AWAY, reported = PresenceState.AWAY, lastAttemptAt = 1)
        assertEquals(PresenceAction.None, sm.onProbe(away, false, t0).action)
    }

    @Test
    fun `a delivered report records the state and a failed one does not`() {
        val s = PresenceSnapshot(observed = PresenceState.HOME)
        val ok = sm.onReportResult(s, PresenceState.HOME, delivered = true, now = t0)
        assertEquals(PresenceState.HOME, ok.reported)
        assertTrue(ok.lastAttemptOk)
        val bad = sm.onReportResult(s, PresenceState.HOME, delivered = false, now = t0)
        assertEquals(null, bad.reported)
        assertEquals(false, bad.lastAttemptOk)
        assertEquals(t0, bad.lastAttemptAt)
    }

    @Test
    fun `an unconfirmed report is retried on the next run once the retry interval has passed`() {
        var s = PresenceSnapshot()
        val first = sm.onProbe(s, true, t0)
        assertEquals(PresenceState.HOME, first.report())
        s = sm.onReportResult(first.snapshot, PresenceState.HOME, delivered = false, now = t0)

        // Too soon: held back, and no timer is scheduled (the next natural run retries it).
        assertEquals(PresenceAction.None, sm.onProbe(s, true, t0 + 60_000).action)
        // After the retry interval the same state is sent again.
        val retry = sm.onProbe(s, true, t0 + FAILURE_RETRY_INTERVAL_MS)
        assertEquals(PresenceState.HOME, retry.report())
        val done = sm.onReportResult(retry.snapshot, PresenceState.HOME, delivered = true, now = t0 + FAILURE_RETRY_INTERVAL_MS)
        assertEquals(PresenceAction.None, sm.onProbe(done, true, t0 + 2 * FAILURE_RETRY_INTERVAL_MS).action)
    }

    @Test
    fun `a failed leave report is retried while the phone stays away`() {
        var s = PresenceSnapshot(observed = PresenceState.HOME, reported = PresenceState.HOME, lastAttemptAt = 1)
        s = sm.onProbe(s, false, t0).snapshot
        val due = sm.onProbe(s, false, t0 + AWAY_DEBOUNCE_MS)
        assertEquals(PresenceState.AWAY, due.report())
        s = sm.onReportResult(due.snapshot, PresenceState.AWAY, delivered = false, now = t0 + AWAY_DEBOUNCE_MS)
        assertEquals(PresenceState.HOME, s.reported)
        val later = sm.onProbe(s, false, t0 + AWAY_DEBOUNCE_MS + FAILURE_RETRY_INTERVAL_MS)
        assertEquals(PresenceState.AWAY, later.report())
    }

    @Test
    fun `flapping Wi-Fi cannot spam reports`() {
        // Home is reported, then the phone leaves and returns every 30 seconds for ten minutes.
        var s = PresenceSnapshot()
        var now = t0
        var reports = 0
        fun probe(up: Boolean) {
            val step = sm.onProbe(s, up, now)
            s = step.snapshot
            val a = step.action
            if (a is PresenceAction.Report) {
                reports++
                s = sm.onReportResult(s, a.state, delivered = true, now = now)
            }
        }
        probe(true)
        repeat(20) {
            now += 30_000; probe(false)
            now += 30_000; probe(true)
        }
        // Leaving never lasted 150 s, so only the first arrival was ever reported.
        assertEquals(1, reports)
    }

    @Test
    fun `a quick return after a delivered leave report waits out the cooldown instead of being lost`() {
        val leftAt = t0
        val s = PresenceSnapshot(
            observed = PresenceState.AWAY, reported = PresenceState.AWAY,
            lastAttemptAt = leftAt, lastAttemptOk = true,
        )
        val step = sm.onProbe(s, true, leftAt + 10_000)
        assertEquals(PresenceAction.Reprobe(MIN_REPORT_INTERVAL_MS - 10_000), step.action)
        // When the cooldown is over, the arrival goes out.
        assertEquals(PresenceState.HOME, sm.onProbe(step.snapshot, true, leftAt + MIN_REPORT_INTERVAL_MS).report())
    }

    @Test
    fun `force reports the current state even when it was already reported and skips debounce and cooldown`() {
        val home = PresenceSnapshot(observed = PresenceState.HOME, reported = PresenceState.HOME, lastAttemptAt = t0, lastAttemptOk = true)
        assertEquals(PresenceState.HOME, sm.onProbe(home, true, t0 + 1, force = true).report())
        // A forced probe failure reports AWAY at once, without waiting out the window.
        assertEquals(PresenceState.AWAY, sm.onProbe(home, false, t0 + 1, force = true).report())
    }
}
