package com.hermes.agent.data.evolution

import com.hermes.agent.domain.llm.GeneratedTextGuard
import com.hermes.agent.domain.model.Skill
import com.hermes.agent.domain.model.SkillLifecycle
import com.hermes.agent.domain.repository.SkillRepository
import com.hermes.agent.domain.skill.SkillAutoEditPolicy
import com.hermes.agent.domain.skill.SkillConstraints
import com.hermes.agent.domain.skill.SkillDoc
import com.hermes.agent.domain.skill.SkillGuard
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import timber.log.Timber
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import com.jeeves.core.util.runCatchingCancellable

/** One skill improvement the PC lab measured as a win. */
data class LabSkillUpdate(val name: String, val baseSha256: String, val content: String, val note: String)

/**
 * Whether a lab improvement may replace a skill on this phone. Pure, so the rules are tested.
 *
 * The lab evolved a specific version of the skill, identified by its SHA-256; if the skill has
 * changed on the phone since, the result is stale and is refused rather than overwriting the
 * newer text. The phone's own gates (Skills Guard, size/growth/shrink/structure, refusal and
 * error text) run again here regardless of what the lab checked.
 */
object LabUpdatePolicy {
    sealed interface Verdict {
        data class Apply(val content: String) : Verdict
        /** Not now (cooldown); try again on a later sync. */
        data class Wait(val reason: String) : Verdict
        /** Never: tell the lab so it drops the update. */
        data class Reject(val reason: String) : Verdict
    }

    fun check(skill: Skill?, update: LabSkillUpdate, now: Long = System.currentTimeMillis()): Verdict {
        if (skill == null) return Verdict.Reject("no skill named '${update.name}' on the phone")
        if (!exportable(skill)) return Verdict.Reject("built-in, Hub-installed or inactive skill")
        if (sha256(skill.content) != update.baseSha256) return Verdict.Reject("the skill changed on the phone since it was evolved")
        if (!SkillAutoEditPolicy.mayAutoEdit(skill, now)) return Verdict.Wait("changed recently; waiting out the cooldown")

        val oldBody = SkillDoc.extractBody(skill.content)
        val newBody = SkillDoc.extractBody(update.content)
        if (newBody.trim() == oldBody.trim()) return Verdict.Reject("no change")
        if (!GeneratedTextGuard.isUsable(newBody)) return Verdict.Reject("not a skill (refusal or error text)")
        if (!SkillGuard.vet(newBody).ok) return Verdict.Reject("rejected by Skills Guard")
        val gates = SkillConstraints.validate(newBody, baselineBody = oldBody)
        if (!SkillConstraints.allPass(gates)) {
            return Verdict.Reject("failed " + gates.filterNot { it.passed }.joinToString { it.name })
        }
        return Verdict.Apply(SkillDoc.replaceBody(skill.content, newBody))
    }

    /**
     * Skills the lab may work on: the user's own (not built-in, not from the Hub), active, and
     * free of anything the evidence sanitizer would change, since a redacted skill written back
     * would lose the redacted text.
     */
    fun exportable(skill: Skill): Boolean =
        !skill.isBuiltIn && skill.sourceUrl == null && skill.lifecycleState == SkillLifecycle.ACTIVE &&
            AppEvidenceSanitizer.sanitize(skill.content) == skill.content.trim()

    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/**
 * Keeps the PC lab and the phone's skills in step: uploads the skills the lab may evolve, and
 * applies the improvements it measured as wins. Applying is automatic only in autonomous mode;
 * otherwise they wait at the lab. Every applied change is a skill revision, restorable from the
 * skill's History, and the user is notified.
 */
@Singleton
class LabSkillSync @Inject constructor(
    private val skills: SkillRepository,
    private val lab: EvolutionLabClient,
    private val settings: EvolutionSettings,
    private val notifier: EvolutionNotifier,
) {
    data class Result(val exported: Int, val applied: List<String>, val waiting: Int, val rejected: Int)

    /** Null when no relay answered. */
    suspend fun sync(): Result? {
        val relay = lab.findRelay() ?: return null
        val all = skills.getAll()

        val exportable = all.filter(LabUpdatePolicy::exportable)
        lab.post(relay, "skills", buildJsonObject {
            put("skills", buildJsonArray {
                exportable.forEach { s ->
                    add(buildJsonObject {
                        put("name", s.name)
                        put("content", s.content)
                        put("sha256", LabUpdatePolicy.sha256(s.content))
                        put("updated_at", s.updatedAt)
                        put("use_count", s.useCount)
                    })
                }
            })
        })

        val updates = lab.get(relay, "skill-updates").jsonObject["updates"]?.jsonArray.orEmpty().mapNotNull { parse(it.jsonObject) }
        val applied = mutableListOf<String>()
        var waiting = 0
        var rejected = 0
        for (update in updates) {
            when (val verdict = LabUpdatePolicy.check(all.firstOrNull { it.name == update.name }, update)) {
                is LabUpdatePolicy.Verdict.Reject -> {
                    rejected++
                    ack(relay, update, applied = false, reason = verdict.reason)
                }
                is LabUpdatePolicy.Verdict.Wait -> waiting++
                is LabUpdatePolicy.Verdict.Apply -> {
                    if (!settings.current().autonomous) {
                        waiting++
                        continue
                    }
                    val skill = all.first { it.name == update.name }
                    skills.upsert(
                        name = skill.name,
                        description = skill.description,
                        content = verdict.content,
                        category = skill.category,
                        tags = skill.tags,
                        version = SkillDoc.bumpPatch(skill.version),
                        requiresTools = skill.requiresTools,
                        fallbackForTools = skill.fallbackForTools,
                        revisionNote = update.note.take(200),
                    )
                    applied += skill.name
                    ack(relay, update, applied = true, reason = "applied")
                }
            }
        }
        if (applied.isNotEmpty()) runCatching { notifier.notifySkillsImproved(applied) }
        return Result(exportable.size, applied, waiting, rejected)
            .also { Timber.tag("LabSkillSync").i("lab sync: %s", it) }
    }

    private suspend fun ack(relay: com.hermes.agent.domain.settings.CloudProviderProfile, update: LabSkillUpdate, applied: Boolean, reason: String) {
        runCatchingCancellable {
            lab.post(relay, "skill-updates/ack", buildJsonObject {
                put("name", update.name)
                put("base_sha256", update.baseSha256)
                put("applied", applied)
                put("reason", reason)
            })
        }.onFailure { Timber.tag("LabSkillSync").w(it, "ack failed for %s", update.name) }
    }

    private fun parse(o: JsonObject): LabSkillUpdate? {
        fun s(key: String) = o[key]?.jsonPrimitive?.contentOrNull
        return LabSkillUpdate(
            name = s("name") ?: return null,
            baseSha256 = s("base_sha256") ?: return null,
            content = s("content") ?: return null,
            note = s("note").orEmpty().ifBlank { "Evolution lab improvement" },
        )
    }
}
