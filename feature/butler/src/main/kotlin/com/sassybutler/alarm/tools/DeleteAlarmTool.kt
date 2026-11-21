package com.sassybutler.alarm.tools

import android.content.Context
import com.hermes.agent.domain.tool.ParameterType
import com.hermes.agent.domain.tool.Tool
import com.hermes.agent.domain.tool.ToolDescriptor
import com.hermes.agent.domain.tool.ToolParameter
import com.hermes.agent.domain.tool.ToolResult
import com.sassybutler.alarm.Alarm
import com.sassybutler.alarm.AlarmScheduler
import com.sassybutler.alarm.AlarmStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Removes a Sassy Butler alarm — the counterpart of [SetAlarmTool]. Without it the
 * agent could set alarms but, asked to delete one, reached for the system clock's
 * `alarm` tool, which cannot see Butler's alarms.
 *
 * Cancels the scheduled fire and deletes the stored alarm, as the Daybook list does.
 */
@Singleton
class DeleteAlarmTool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarmScheduler: AlarmScheduler,
) : Tool {

    override val descriptor = ToolDescriptor(
        name = "delete_alarm",
        description = "Delete a Sassy Butler alarm (one set with set_alarm or in Daybook). " +
            "Give its label, or its id when several alarms share a label. Called with " +
            "neither, it lists the alarms so you can pick one.",
        parameters = listOf(
            ToolParameter(
                name = "label",
                type = ParameterType.STRING,
                description = "The alarm's label, e.g. 'Standup' (case-insensitive).",
                required = false,
            ),
            ToolParameter(
                name = "id",
                type = ParameterType.INTEGER,
                description = "The alarm's id, from the list this tool returns.",
                required = false,
            ),
        ),
        category = "productivity",
        capabilities = setOf("notes_and_reminders"),
        // A deleted alarm is one the user may be relying on to wake up.
        requiresConfirmation = true,
    )

    override suspend fun execute(arguments: Map<String, JsonElement>): ToolResult {
        val alarms = AlarmStore.all(context)
        val id = (arguments["id"] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()
        val label = (arguments["label"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

        if (alarms.isEmpty()) return ToolResult.error("there are no alarms to delete")
        if (id == null && label == null) {
            return ToolResult.error("say which alarm to delete (label or id). Alarms: ${describe(alarms)}")
        }

        val matches = when {
            id != null -> alarms.filter { it.id == id }
            else -> alarms.filter { it.label.equals(label, ignoreCase = true) }
                .ifEmpty { alarms.filter { it.label.contains(label!!, ignoreCase = true) } }
        }
        val alarm = when (matches.size) {
            0 -> return ToolResult.error("no alarm matches ${id ?: "\"$label\""}. Alarms: ${describe(alarms)}")
            1 -> matches.single()
            else -> return ToolResult.error("several alarms match \"$label\"; give the id. Matches: ${describe(matches)}")
        }

        return try {
            alarmScheduler.cancel(alarm.id, alarm.hour, alarm.minute)
            AlarmStore.delete(context, alarm.id)
            ToolResult.ok("deleted alarm \"${alarm.label}\" (${time(alarm)})")
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            ToolResult.error("could not delete alarm: ${e.message}")
        }
    }

    private fun describe(alarms: List<Alarm>): String =
        alarms.joinToString("; ") { "id ${it.id}: \"${it.label}\" at ${time(it)}" }

    private fun time(alarm: Alarm): String = "%02d:%02d".format(alarm.hour, alarm.minute)
}
