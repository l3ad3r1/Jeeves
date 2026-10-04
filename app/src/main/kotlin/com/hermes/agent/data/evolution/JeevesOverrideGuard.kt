package com.hermes.agent.data.evolution

import com.hermes.agent.domain.tool.Tool
import com.hermes.agent.domain.tool.ToolDescriptor
import com.hermes.agent.domain.tool.ToolRegistry
import com.hermes.agent.domain.tool.ToolResult
import kotlinx.serialization.json.JsonElement

/**
 * Jeeves-only built-ins that an evolution module must never shadow, on top of agent-core's
 * `ToolOverridePolicy` (whose denylist covers the Hermes tools: `notes`, `alarm`, …).
 *
 * Jotter's `create_note` writes the user's notes and Butler's `set_alarm` schedules alarms; both
 * are `productivity` tools without a confirmation prompt, so the shared policy would let a module
 * replace them. Butler's `delete_alarm` is listed too, as a backstop. Every place that asks the
 * policy about a built-in sees them as confirmation-requiring instead, which the policy denies:
 * - the vetter and the dispatcher, through [forOverridePolicy];
 * - agent-core's `ToolOverrideController`, which re-evaluates the policy against the registered
 *   tool at wiring time (the gate for a module row that never went through the vetter, e.g.
 *   `installLocal` called directly, a rollback to an older version, or a restored backup),
 *   through [guardedRegistry].
 * The right home for these names is the agent-core denylist; until it has them, this keeps both
 * the install path and the wiring path closed.
 */
object JeevesOverrideGuard {
    /**
     * `delete_alarm` is already refused by the shared policy (it requires confirmation and its
     * name is a sensitive verb); it is listed so that stays true if its descriptor ever changes.
     */
    val PROTECTED: Set<String> = setOf("create_note", "set_alarm", "delete_alarm")

    fun forOverridePolicy(descriptor: ToolDescriptor?): ToolDescriptor? =
        descriptor?.let { if (it.name in PROTECTED) it.copy(requiresConfirmation = true) else it }

    /**
     * [registry] as the override controller must see it: identical, except that [byName] answers
     * a [PROTECTED] name with a view of the tool that requires confirmation, so the controller's
     * own policy check refuses to wire an override for it. Only for the controller: the view is
     * never registered (a refused override wires nothing).
     */
    fun guardedRegistry(registry: ToolRegistry): ToolRegistry = GuardedRegistry(registry)

    private class GuardedRegistry(private val delegate: ToolRegistry) : ToolRegistry by delegate {
        override fun byName(name: String): Tool? {
            val tool = delegate.byName(name) ?: return null
            return if (name in PROTECTED) ConfirmationRequired(tool) else tool
        }
    }

    private class ConfirmationRequired(private val tool: Tool) : Tool {
        override val descriptor: ToolDescriptor = tool.descriptor.copy(requiresConfirmation = true)
        override suspend fun execute(arguments: Map<String, JsonElement>): ToolResult = tool.execute(arguments)
        override fun requiresConfirmation(arguments: Map<String, JsonElement>): Boolean = true
    }
}
