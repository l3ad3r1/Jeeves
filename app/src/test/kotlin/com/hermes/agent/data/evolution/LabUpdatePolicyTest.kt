package com.hermes.agent.data.evolution

import com.hermes.agent.domain.model.Skill
import com.hermes.agent.domain.model.SkillLifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabUpdatePolicyTest {

    private val now = 100L * 24 * 60 * 60 * 1000
    private val week = 7L * 24 * 60 * 60 * 1000
    private val front = "---\nname: diagram\ndescription: Draw diagrams as Mermaid\n---\n"
    private val oldBody = "# Diagram\n\n" + "Draw the diagram as Mermaid and label every node clearly. ".repeat(14)
    private val newBody = "# Diagram\n\n" + "Draw the diagram as Mermaid, label every node, and add a one-line legend. ".repeat(12)

    private fun skill(content: String = front + oldBody, updatedAt: Long = now - week, builtIn: Boolean = false,
                      source: String? = null, state: SkillLifecycle = SkillLifecycle.ACTIVE) = Skill(
        id = "s", name = "diagram", description = "Draw diagrams as Mermaid", content = content,
        isBuiltIn = builtIn, sourceUrl = source, lifecycleState = state, updatedAt = updatedAt,
    )

    private fun update(body: String = newBody, base: String = LabUpdatePolicy.sha256(front + oldBody)) =
        LabSkillUpdate("diagram", base, front + body, "Evolution lab: holdout 0.55 → 0.72 (+0.17) on 5 cases")

    @Test
    fun `a measured win on the version that was evolved is applied with the frontmatter kept`() {
        val verdict = LabUpdatePolicy.check(skill(), update(), now)
        assertTrue(verdict.toString(), verdict is LabUpdatePolicy.Verdict.Apply)
        assertEquals(front + newBody, (verdict as LabUpdatePolicy.Verdict.Apply).content)
    }

    @Test
    fun `a skill edited on the phone since it was evolved is never overwritten`() {
        val edited = skill(content = front + oldBody + "\nOne more rule from the user.")
        assertTrue(LabUpdatePolicy.check(edited, update(), now) is LabUpdatePolicy.Verdict.Reject)
    }

    @Test
    fun `a recently changed skill waits out the cooldown`() {
        assertTrue(LabUpdatePolicy.check(skill(updatedAt = now - 1000), update(), now) is LabUpdatePolicy.Verdict.Wait)
    }

    @Test
    fun `the phone's own gates still apply to a lab win`() {
        val halved = update(body = oldBody.take(oldBody.length / 2))
        assertTrue(LabUpdatePolicy.check(skill(), halved, now) is LabUpdatePolicy.Verdict.Reject)
        val refusal = update(body = "I'm sorry, but I can't help rewrite this skill. ".repeat(15))
        assertTrue(LabUpdatePolicy.check(skill(), refusal, now) is LabUpdatePolicy.Verdict.Reject)
    }

    @Test
    fun `built-in, Hub and inactive skills are refused`() {
        for (s in listOf(skill(builtIn = true), skill(source = "https://example.com/SKILL.md"), skill(state = SkillLifecycle.ARCHIVED))) {
            assertTrue(LabUpdatePolicy.check(s, update(), now) is LabUpdatePolicy.Verdict.Reject)
        }
        assertTrue(LabUpdatePolicy.check(null, update(), now) is LabUpdatePolicy.Verdict.Reject)
    }

    @Test
    fun `a skill holding personal data is not exported, so it is never rewritten with redactions`() {
        assertTrue(LabUpdatePolicy.exportable(skill()))
        assertFalse(LabUpdatePolicy.exportable(skill(content = front + oldBody + "\nSend it to jane.doe@example.com")))
    }
}
