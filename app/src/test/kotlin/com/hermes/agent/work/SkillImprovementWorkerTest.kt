package com.hermes.agent.work

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.hermes.agent.data.evolution.EvolutionNotifier
import com.hermes.agent.data.evolution.ReflectiveSkillRefiner
import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.domain.llm.LlmProvider
import com.hermes.agent.domain.llm.LlmResponse
import com.hermes.agent.domain.model.Skill
import com.hermes.agent.domain.repository.SkillRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The weekly pass must never rewrite a skill from a partial view, nor a skill it has no business editing. */
class SkillImprovementWorkerTest {

    private val day = 24L * 60 * 60 * 1000
    private val skills = mockk<SkillRepository>(relaxed = true)
    private val llm = mockk<LlmProvider>(relaxed = true)
    private val refiner = mockk<ReflectiveSkillRefiner>(relaxed = true)
    private val notifier = mockk<EvolutionNotifier>(relaxed = true)

    private fun skill(
        name: String = "demo",
        body: String = "# Demo\n" + "Step one explains the first thing in some detail.\n".repeat(40),
        sourceUrl: String? = null,
        updatedDaysAgo: Long = 30,
    ) = Skill(
        id = "id-$name", name = name, description = "A demo skill description",
        content = "---\nname: $name\ndescription: A demo skill description\n---\n$body",
        updatedAt = System.currentTimeMillis() - updatedDaysAgo * day,
        sourceUrl = sourceUrl,
    )

    private suspend fun run(vararg all: Skill, rewrite: String? = null): ListenableWorker.Result {
        coEvery { skills.getAll() } returns all.toList()
        coEvery { skills.applyLifecycleTransitions(any(), any(), any()) } returns (0 to 0)
        coEvery { llm.isAvailable() } returns true
        coEvery { refiner.refine(any()) } returns ReflectiveSkillRefiner.Outcome.NoChange("no traces")
        coEvery { llm.complete(any()) } returns LlmResponse(rewrite ?: "NO_CHANGE", 0, "m")
        val worker = SkillImprovementWorker(
            mockk<Context>(relaxed = true), mockk<WorkerParameters>(relaxed = true),
            skills, llm, refiner, notifier,
        )
        return worker.doWork()
    }

    private fun bodyOf(s: Skill) = s.content.substringAfter("---\n").substringAfter("---\n")

    @Test
    fun `a skill too long to show the model in full is left alone, not cut`() = runTest {
        val long = skill(body = "# Long\n" + "A detailed paragraph that matters to the skill.\n".repeat(200)) // > 6,000 chars
        run(long)
        coVerify(exactly = 0) { llm.complete(any()) }
        coVerify(exactly = 0) { skills.upsert(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `the model is sent the whole skill`() = runTest {
        val s = skill()
        val sent = mutableListOf<List<LlmMessage>>()
        coEvery { skills.getAll() } returns listOf(s)
        coEvery { skills.applyLifecycleTransitions(any(), any(), any()) } returns (0 to 0)
        coEvery { llm.isAvailable() } returns true
        coEvery { refiner.refine(any()) } returns ReflectiveSkillRefiner.Outcome.NoChange("no traces")
        coEvery { llm.complete(capture(sent)) } returns LlmResponse("NO_CHANGE", 0, "m")
        SkillImprovementWorker(mockk(relaxed = true), mockk(relaxed = true), skills, llm, refiner, notifier).doWork()
        assertEquals(s.content, sent.single().last().content)
    }

    @Test
    fun `a rewrite that halves the skill is rejected and nothing is saved`() = runTest {
        val s = skill()
        run(s, rewrite = "# Demo\n" + "Step one explains the first thing in some detail.\n".repeat(18))
        coVerify(exactly = 0) { skills.upsert(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a refusal or relay error is never written over the skill`() = runTest {
        for (reply in listOf("I'm sorry, but I can't help with rewriting this skill.", "[relay error] HTTP 429: quota exceeded")) {
            run(skill(), rewrite = reply)
        }
        coVerify(exactly = 0) { skills.upsert(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a Hub-installed skill is never touched`() = runTest {
        run(skill(sourceUrl = "https://raw.githubusercontent.com/anthropics/skills/x/SKILL.md"))
        coVerify(exactly = 0) { refiner.refine(any()) }
        coVerify(exactly = 0) { llm.complete(any()) }
    }

    @Test
    fun `a skill changed within the cooldown is skipped`() = runTest {
        run(skill(updatedDaysAgo = 1))
        coVerify(exactly = 0) { refiner.refine(any()) }
        coVerify(exactly = 0) { llm.complete(any()) }
    }

    @Test
    fun `a sound rewrite of a normal skill is still applied`() = runTest {
        val s = skill()
        val better = "# Demo\n" + "Step one explains the first thing in some detail.\n".repeat(36) + "Edge case: nothing to do.\n"
        run(s, rewrite = better)
        coVerify(exactly = 1) { skills.upsert(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }
}
