package com.hermes.agent.data.evolution

import com.hermes.agent.data.plugin.evolution.EvolutionModuleInstaller
import com.hermes.agent.data.plugin.evolution.EvolutionProposal
import com.hermes.agent.data.plugin.evolution.ProposalKind
import com.hermes.agent.data.plugin.evolution.ProposalStatus
import com.hermes.agent.data.plugin.evolution.Verdict
import com.hermes.agent.data.plugin.evolution.transition
import com.hermes.agent.data.plugin.script.ScriptPluginPermissions
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What autonomous mode may do without asking. Pure, so the rules are testable and
 * visible in one place.
 *
 * Nothing here weakens the engine: the phone's vetting, the smoke tests, the reviewer
 * bot's verdict, the SHA-256 pin and the auto-revert still run exactly as they do for a
 * hand-approved module. The autopilot only stands in for the tap.
 */
object AutopilotPolicy {
    /** New builds started by autonomous mode per [WINDOW_MS]; a runaway loop cannot flood the bots. */
    const val MAX_AUTO_APPROVALS = 3
    const val WINDOW_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * Permissions a module may hold and still go live unattended. Writing the user's notes,
     * tasks and bookmarks is the one thing a rollback cannot undo, so a module that wants it
     * waits at READY for a person.
     */
    val UNATTENDED_PERMISSIONS: Set<String> =
        setOf(ScriptPluginPermissions.DATA_READ, ScriptPluginPermissions.NETWORK)

    fun mayInstallUnattended(review: EvolutionModuleInstaller.ModuleReview): Boolean {
        val manifest = review.manifest ?: return false
        return review.passed &&
            review.proposal.reviewVerdict == Verdict.APPROVE &&
            review.proposal.kind.hotLoadable &&
            manifest.permissions.all { it in UNATTENDED_PERMISSIONS }
    }
}

/** Autonomous mode: approves its own proposals, builds them, and installs what passes every check. */
@Singleton
class EvolutionAutopilot @Inject constructor(
    private val store: RoomEvolutionStore,
    private val installer: EvolutionModuleInstaller,
    private val filer: RepairReporterAppChangeFiler,
    private val scheduler: FeatureEvolutionScheduler,
    private val settings: EvolutionSettings,
    private val gateway: GatewayEvolutionBotGateway,
) {
    private fun on() = settings.current().autonomous

    /** Approves and dispatches new proposals, within the weekly cap. Returns how many builds were started. */
    suspend fun afterAnalysis(created: List<EvolutionProposal>): Int {
        if (!on()) return 0
        val s = settings.current()
        val canBuild = s.builderProfile.isNotBlank() && s.reviewerProfile.isNotBlank() && gateway.isConfigured()
        var started = 0
        for (p in created) {
            // Without bots there is nothing to build with, so the proposal waits for them.
            if (!canBuild) break
            if (!settings.reserveAutoApproval(System.currentTimeMillis())) break
            store.transition(p.id, ProposalStatus.APPROVED, "Approved automatically (autonomous mode).") ?: continue
            scheduler.dispatch(p.id)
            started++
        }
        Timber.tag(TAG).i("autonomous: started %d build(s) of %d proposal(s)", started, created.size)
        return started
    }

    /** After a build: install a passing module, or file a finished app-change spec. */
    suspend fun afterBuild(proposalId: String) {
        if (!on()) return
        val p = store.get(proposalId) ?: return
        if (p.status != ProposalStatus.READY) return
        if (p.kind == ProposalKind.APP_CHANGE) {
            // Files a draft PR for the PC pipeline; merging and shipping it are not done here.
            installer.fileAppChange(proposalId, filer)
                .onFailure { Timber.tag(TAG).w(it, "autonomous filing failed for %s", proposalId) }
            return
        }
        val review = installer.review(proposalId).getOrElse {
            Timber.tag(TAG).w(it, "autonomous review failed for %s", proposalId)
            return
        }
        if (!AutopilotPolicy.mayInstallUnattended(review)) {
            Timber.tag(TAG).i("left %s for a person: checks or permissions not eligible", proposalId)
            return
        }
        installer.install(proposalId, review.sha256)
            .onSuccess { Timber.tag(TAG).i("autonomous: installed %s", proposalId) }
            .onFailure { Timber.tag(TAG).w(it, "autonomous install failed for %s", proposalId) }
    }

    private companion object {
        const val TAG = "EvolutionAutopilot"
    }
}
