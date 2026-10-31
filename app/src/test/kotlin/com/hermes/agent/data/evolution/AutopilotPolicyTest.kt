package com.hermes.agent.data.evolution

import com.hermes.agent.data.plugin.evolution.EvolutionModuleInstaller.ModuleReview
import com.hermes.agent.data.plugin.evolution.EvolutionProposal
import com.hermes.agent.data.plugin.evolution.ProposalKind
import com.hermes.agent.data.plugin.evolution.Verdict
import com.hermes.agent.data.plugin.script.ScriptPluginManifest
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutopilotPolicyTest {

    private fun review(
        passed: Boolean = true,
        verdict: Verdict? = Verdict.APPROVE,
        kind: ProposalKind = ProposalKind.MODULE_FEATURE,
        permissions: List<String> = listOf("data.read"),
        hasManifest: Boolean = true,
    ): ModuleReview {
        val proposal = mockk<EvolutionProposal> {
            every { reviewVerdict } returns verdict
            every { this@mockk.kind } returns kind
        }
        val manifest = mockk<ScriptPluginManifest> { every { this@mockk.permissions } returns permissions }
        return mockk {
            every { this@mockk.passed } returns passed
            every { this@mockk.proposal } returns proposal
            every { this@mockk.manifest } returns manifest.takeIf { hasManifest }
        }
    }

    @Test
    fun `a passing approved read-only module may go live unattended`() {
        assertTrue(AutopilotPolicy.mayInstallUnattended(review()))
        assertTrue(AutopilotPolicy.mayInstallUnattended(review(permissions = listOf("data.read", "network"))))
    }

    @Test
    fun `a failed check blocks the install`() {
        assertFalse(AutopilotPolicy.mayInstallUnattended(review(passed = false)))
    }

    @Test
    fun `a reviewer that did not approve blocks the install`() {
        assertFalse(AutopilotPolicy.mayInstallUnattended(review(verdict = Verdict.REQUEST_CHANGES)))
        assertFalse(AutopilotPolicy.mayInstallUnattended(review(verdict = null)))
    }

    @Test
    fun `a module that writes the user's data waits for a person`() {
        assertFalse(AutopilotPolicy.mayInstallUnattended(review(permissions = listOf("data.read", "data.write"))))
    }

    @Test
    fun `a missing manifest or an app change is never installed here`() {
        assertFalse(AutopilotPolicy.mayInstallUnattended(review(hasManifest = false)))
        assertFalse(AutopilotPolicy.mayInstallUnattended(review(kind = ProposalKind.APP_CHANGE)))
    }
}
