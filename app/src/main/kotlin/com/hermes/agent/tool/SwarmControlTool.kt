package com.hermes.agent.tool

import com.hermes.agent.data.swarm.SwarmApi
import com.hermes.agent.domain.tool.Tool
import com.hermes.agent.domain.tool.ToolDescriptor
import com.hermes.agent.domain.tool.ToolParameter
import com.hermes.agent.domain.tool.ToolParameterType
import com.hermes.agent.domain.tool.ToolResult
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Acts on the user's Hermes swarm: start or stop a build run, or post a task to a node. Every call
 * asks the user to confirm first ([ToolDescriptor.requiresConfirmation]). It cannot approve a swarm
 * lesson, rule or proposal: those stay a human action on op8 and the endpoint has no route for them.
 */
@Singleton
class SwarmControlTool @Inject constructor(
    private val api: SwarmApi,
) : Tool {

    override val descriptor = ToolDescriptor(
        name = "swarm_control",
        description = "Act on the user's Hermes swarm. Actions: 'start_run' (name + optional spec; one run at a time), " +
            "'stop_run' (name), 'post_task' (title and to are both required, optional body: hands a task to a swarm node, e.g. to=charlie). " +
            "The user is asked to confirm each one. Use swarm_status first to see what is running.",
        parameters = listOf(
            ToolParameter(
                name = "action", type = ToolParameterType.STRING, description = "start_run, stop_run or post_task.", required = true,
                enumValues = listOf("start_run", "stop_run", "post_task"),
            ),
            ToolParameter(name = "name", type = ToolParameterType.STRING, description = "Run name: lowercase letters and digits, 3-20 chars, starting with a letter.", required = false),
            ToolParameter(name = "spec", type = ToolParameterType.STRING, description = "Spec file for start_run (default SPEC.md; swarm_status lists them).", required = false),
            ToolParameter(name = "title", type = ToolParameterType.STRING, description = "Task title for post_task.", required = false),
            ToolParameter(name = "to", type = ToolParameterType.STRING, description = "REQUIRED for post_task: the node that gets the task. One of op8, charlie, charlie1, charlie2, micro, micro2, legion, jeeves.", required = false, enumValues = listOf("op8", "charlie", "charlie1", "charlie2", "micro", "micro2", "legion", "jeeves")),
            ToolParameter(name = "body", type = ToolParameterType.STRING, description = "Task details for post_task.", required = false),
        ),
        category = "automation",
        capabilities = setOf("swarm_control"),
        requiresConfirmation = true,
    )

    override suspend fun execute(arguments: Map<String, JsonElement>): ToolResult {
        val start = System.currentTimeMillis()
        fun ms() = System.currentTimeMillis() - start
        if (!api.configured()) {
            return ToolResult.error("The swarm is not set up. Add the swarm token in Settings > Connections > Swarm control.", ms())
        }
        fun arg(k: String) = (arguments[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val action = arg("action")?.lowercase() ?: return ToolResult.error("Missing required parameter: 'action'", ms())

        val reply = when (action) {
            "start_run" -> {
                val name = arg("name")?.takeIf { RUN_RE.matches(it) }
                    ?: return ToolResult.error("'start_run' needs a valid run name (lowercase letters and digits, 3-20 chars, starting with a letter).", ms())
                api.post("/runs/start", buildJsonObject { put("name", name); put("spec", arg("spec") ?: "SPEC.md") }.toString())
            }
            "stop_run" -> {
                val name = arg("name")?.takeIf { RUN_RE.matches(it) }
                    ?: return ToolResult.error("'stop_run' needs the run name from swarm_status.", ms())
                api.post("/runs/stop", buildJsonObject { put("name", name) }.toString())
            }
            "post_task" -> {
                val title = arg("title")?.take(200) ?: return ToolResult.error("'post_task' needs a title.", ms())
                val to = arg("to")?.lowercase() ?: return ToolResult.error("'post_task' needs 'to': one of op8, charlie, charlie1, charlie2, micro, micro2, legion, jeeves.", ms())
                api.post("/tasks", buildJsonObject { put("title", title); put("to", to); put("body", arg("body").orEmpty().take(3000)) }.toString())
            }
            else -> return ToolResult.error("Unknown action '$action'. Expected start_run, stop_run or post_task.", ms())
        }
        if (!reply.ok) {
            val detail = runCatching { (reply.body.let { kotlinx.serialization.json.Json.parseToJsonElement(it) } as JsonObject)["error"] }
                .getOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
            return ToolResult.error(detail ?: SwarmStatusTool.describeFailure(reply.code, reply.body), ms())
        }
        val verb = when (action) { "start_run" -> "Started the run."; "stop_run" -> "Stopped the run."; else -> "Posted the task." }
        return ToolResult.ok(verb, ms())
    }

    private companion object {
        val RUN_RE = Regex("^[a-z][a-z0-9]{2,19}$")
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SwarmControlToolModule {
    @Binds
    @IntoSet
    abstract fun bindSwarmControlTool(tool: SwarmControlTool): Tool
}
