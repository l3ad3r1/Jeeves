package com.hermes.agent.data.evolution

import com.hermes.agent.domain.tool.ToolDescriptor

/**
 * Jeeves-only built-ins that an evolution module must never shadow, on top of agent-core's
 * `ToolOverridePolicy` (whose denylist covers the Hermes tools: `notes`, `alarm`, …).
 *
 * Jotter's `create_note` writes the user's notes and Butler's `set_alarm` schedules alarms; both
 * are `productivity` tools without a confirmation prompt, so the shared policy would let a module
 * replace them. The phone's vetter sees them as confirmation-requiring, which the policy denies.
 * The right home for these names is the agent-core denylist; until it has them, this keeps the
 * install path closed (nothing installs an override without passing the vetter).
 */
object JeevesOverrideGuard {
    val PROTECTED: Set<String> = setOf("create_note", "set_alarm")

    fun forOverridePolicy(descriptor: ToolDescriptor?): ToolDescriptor? =
        descriptor?.let { if (it.name in PROTECTED) it.copy(requiresConfirmation = true) else it }
}
