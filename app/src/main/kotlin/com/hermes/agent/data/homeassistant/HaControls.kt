package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One thing the user asked a device to do: a service call, plus what the tile should show while it
 * is out and what to wait for afterwards. Everything that changes a device goes through one of these
 * and the view model's single path, so the optimistic update, rollback and ask-first rules apply to
 * all of them alike.
 */
data class HaCommand(
    val domain: String,
    val service: String,
    val entityId: String,
    val data: JsonObject? = null,
    /** The failure sentence's middle: "Couldn't {what(name)}". */
    val what: (String) -> String = { "run $it" },
    /** The state to show at once and to wait for; null when the command does not change the state. */
    val expectState: String? = null,
    /** Attributes to show at once and to wait for (numbers compare with a small tolerance). */
    val expectAttrs: Map<String, JsonElement> = emptyMap(),
) {
    /** True when the server's [state] shows what this command wanted. Always true without an expectation. */
    fun satisfiedBy(state: HaState): Boolean {
        if (expectState != null && state.state != expectState) return false
        return expectAttrs.all { (k, want) ->
            val have = state.attributes[k]
            val w = (want as? JsonPrimitive)?.doubleOrNull
            val h = (have as? JsonPrimitive)?.doubleOrNull
            if (w != null && h != null) abs(w - h) < 0.01 else have == want
        }
    }

    val hasExpectation: Boolean get() = expectState != null || expectAttrs.isNotEmpty()
}

/** Reads `supported_features` and the typed attributes of HA's richer domains. All bit values are HA's own `*EntityFeature` flags. */
object HaFeatures {
    fun of(state: HaState): Int = state.attrNumber("supported_features")?.toInt() ?: 0
    fun has(state: HaState, bit: Int): Boolean = of(state) and bit != 0

    // climate
    const val CLIMATE_TARGET_TEMPERATURE = 1
    const val CLIMATE_TARGET_TEMPERATURE_RANGE = 2
    const val CLIMATE_FAN_MODE = 8
    const val CLIMATE_PRESET_MODE = 16
    const val CLIMATE_TURN_OFF = 128
    const val CLIMATE_TURN_ON = 256

    // fan
    const val FAN_SET_SPEED = 1
    const val FAN_OSCILLATE = 2
    const val FAN_PRESET_MODE = 8
    const val FAN_TURN_OFF = 16
    const val FAN_TURN_ON = 32

    // media_player
    const val MEDIA_PAUSE = 1
    const val MEDIA_VOLUME_SET = 4
    const val MEDIA_VOLUME_MUTE = 8
    const val MEDIA_PREVIOUS = 16
    const val MEDIA_NEXT = 32
    const val MEDIA_TURN_ON = 128
    const val MEDIA_TURN_OFF = 256
    const val MEDIA_VOLUME_STEP = 1024
    const val MEDIA_SELECT_SOURCE = 2048
    const val MEDIA_STOP = 4096
    const val MEDIA_PLAY = 16384

    // cover
    const val COVER_OPEN = 1
    const val COVER_CLOSE = 2
    const val COVER_SET_POSITION = 4
    const val COVER_STOP = 8

    // lock
    const val LOCK_OPEN = 1

    // alarm_control_panel
    const val ALARM_ARM_HOME = 1
    const val ALARM_ARM_AWAY = 2
    const val ALARM_ARM_NIGHT = 4
    const val ALARM_ARM_CUSTOM_BYPASS = 16
    const val ALARM_ARM_VACATION = 32

    fun strings(state: HaState, key: String): List<String> =
        (state.attributes[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()

    fun bool(state: HaState, key: String): Boolean? = (state.attributes[key] as? JsonPrimitive)?.booleanOrNull
}

/** A climate entity as the sheet needs it. */
data class HaClimateModel(
    val hvacMode: String,
    val hvacModes: List<String>,
    val hvacAction: String?,
    val current: Double?,
    val target: Double?,
    val targetLow: Double?,
    val targetHigh: Double?,
    val min: Double,
    val max: Double,
    val step: Double,
    val unit: String,
    val fanMode: String?,
    val fanModes: List<String>,
    val presetMode: String?,
    val presetModes: List<String>,
    val canTarget: Boolean,
    val canRange: Boolean,
    val canFanMode: Boolean,
    val canPreset: Boolean,
    val canTurnOn: Boolean,
    val canTurnOff: Boolean,
)

object HaClimate {
    fun parse(s: HaState): HaClimateModel {
        val unit = s.attr("temperature_unit") ?: "°C"
        val fahrenheit = unit.contains("F")
        val fanModes = HaFeatures.strings(s, "fan_modes")
        val presets = HaFeatures.strings(s, "preset_modes")
        return HaClimateModel(
            hvacMode = s.state,
            hvacModes = HaFeatures.strings(s, "hvac_modes"),
            hvacAction = s.attr("hvac_action"),
            current = s.attrNumber("current_temperature"),
            target = s.attrNumber("temperature"),
            targetLow = s.attrNumber("target_temp_low"),
            targetHigh = s.attrNumber("target_temp_high"),
            min = s.attrNumber("min_temp") ?: if (fahrenheit) 45.0 else 7.0,
            max = s.attrNumber("max_temp") ?: if (fahrenheit) 95.0 else 35.0,
            step = s.attrNumber("target_temp_step")?.takeIf { it > 0 } ?: if (fahrenheit) 1.0 else 0.5,
            unit = unit,
            fanMode = s.attr("fan_mode"),
            fanModes = fanModes,
            presetMode = s.attr("preset_mode"),
            presetModes = presets,
            canTarget = HaFeatures.has(s, HaFeatures.CLIMATE_TARGET_TEMPERATURE),
            canRange = HaFeatures.has(s, HaFeatures.CLIMATE_TARGET_TEMPERATURE_RANGE),
            canFanMode = HaFeatures.has(s, HaFeatures.CLIMATE_FAN_MODE) && fanModes.isNotEmpty(),
            canPreset = HaFeatures.has(s, HaFeatures.CLIMATE_PRESET_MODE) && presets.isNotEmpty(),
            canTurnOn = HaFeatures.has(s, HaFeatures.CLIMATE_TURN_ON),
            canTurnOff = HaFeatures.has(s, HaFeatures.CLIMATE_TURN_OFF),
        )
    }

    /** The target after [direction] steps (+1/-1), snapped to the step grid and kept inside min..max; null without a target. */
    fun stepped(m: HaClimateModel, direction: Int): Double? {
        val base = m.target ?: m.current ?: return null
        val next = ((base + direction * m.step) / m.step).roundToInt() * m.step
        return next.coerceIn(m.min, m.max)
    }
}

data class HaFanModel(
    val on: Boolean,
    val percentage: Int?,
    val step: Double,
    val oscillating: Boolean?,
    val presetMode: String?,
    val presetModes: List<String>,
    val canSpeed: Boolean,
    val canOscillate: Boolean,
    val canPreset: Boolean,
)

object HaFan {
    fun parse(s: HaState) = HaFanModel(
        on = s.state == "on",
        percentage = s.attrNumber("percentage")?.toInt(),
        step = s.attrNumber("percentage_step")?.takeIf { it > 0 } ?: 1.0,
        oscillating = HaFeatures.bool(s, "oscillating"),
        presetMode = s.attr("preset_mode"),
        presetModes = HaFeatures.strings(s, "preset_modes"),
        canSpeed = HaFeatures.has(s, HaFeatures.FAN_SET_SPEED),
        canOscillate = HaFeatures.has(s, HaFeatures.FAN_OSCILLATE),
        canPreset = HaFeatures.has(s, HaFeatures.FAN_PRESET_MODE) && HaFeatures.strings(s, "preset_modes").isNotEmpty(),
    )
}

data class HaMediaModel(
    val state: String,
    val playing: Boolean,
    val title: String?,
    val artist: String?,
    val picture: String?,
    val volume: Double?,
    val muted: Boolean?,
    val source: String?,
    val sources: List<String>,
    val canPause: Boolean,
    val canPlay: Boolean,
    val canStop: Boolean,
    val canPrevious: Boolean,
    val canNext: Boolean,
    val canVolumeSet: Boolean,
    val canVolumeStep: Boolean,
    val canSource: Boolean,
    val canTurnOn: Boolean,
    val canTurnOff: Boolean,
)

object HaMedia {
    fun parse(s: HaState): HaMediaModel {
        val sources = HaFeatures.strings(s, "source_list")
        return HaMediaModel(
            state = s.state,
            playing = s.state == "playing",
            title = s.attr("media_title"),
            artist = s.attr("media_artist"),
            picture = s.attr("entity_picture"),
            volume = s.attrNumber("volume_level"),
            muted = HaFeatures.bool(s, "is_volume_muted"),
            source = s.attr("source"),
            sources = sources,
            canPause = HaFeatures.has(s, HaFeatures.MEDIA_PAUSE),
            canPlay = HaFeatures.has(s, HaFeatures.MEDIA_PLAY),
            canStop = HaFeatures.has(s, HaFeatures.MEDIA_STOP),
            canPrevious = HaFeatures.has(s, HaFeatures.MEDIA_PREVIOUS),
            canNext = HaFeatures.has(s, HaFeatures.MEDIA_NEXT),
            canVolumeSet = HaFeatures.has(s, HaFeatures.MEDIA_VOLUME_SET),
            canVolumeStep = HaFeatures.has(s, HaFeatures.MEDIA_VOLUME_STEP),
            canSource = HaFeatures.has(s, HaFeatures.MEDIA_SELECT_SOURCE) && sources.isNotEmpty(),
            canTurnOn = HaFeatures.has(s, HaFeatures.MEDIA_TURN_ON),
            canTurnOff = HaFeatures.has(s, HaFeatures.MEDIA_TURN_OFF),
        )
    }

    /** The service for the play/pause button: pause while playing, play otherwise, falling back to the toggle. */
    fun playPauseService(m: HaMediaModel): String = when {
        m.playing && m.canPause -> "media_pause"
        m.playing && m.canStop -> "media_stop"
        !m.playing && m.canPlay -> "media_play"
        else -> "media_play_pause"
    }
}

data class HaCoverModel(
    val state: String,
    val position: Int?,
    val canOpen: Boolean,
    val canClose: Boolean,
    val canStop: Boolean,
    val canPosition: Boolean,
    val moving: Boolean,
)

object HaCover {
    fun parse(s: HaState) = HaCoverModel(
        state = s.state,
        position = s.attrNumber("current_position")?.toInt(),
        canOpen = HaFeatures.has(s, HaFeatures.COVER_OPEN),
        canClose = HaFeatures.has(s, HaFeatures.COVER_CLOSE),
        canStop = HaFeatures.has(s, HaFeatures.COVER_STOP),
        canPosition = HaFeatures.has(s, HaFeatures.COVER_SET_POSITION),
        moving = s.state == "opening" || s.state == "closing",
    )
}

enum class HaAlarmMode(val service: String, val label: String, val bit: Int) {
    HOME("alarm_arm_home", "Home", HaFeatures.ALARM_ARM_HOME),
    AWAY("alarm_arm_away", "Away", HaFeatures.ALARM_ARM_AWAY),
    NIGHT("alarm_arm_night", "Night", HaFeatures.ALARM_ARM_NIGHT),
    VACATION("alarm_arm_vacation", "Vacation", HaFeatures.ALARM_ARM_VACATION),
    CUSTOM("alarm_arm_custom_bypass", "Custom", HaFeatures.ALARM_ARM_CUSTOM_BYPASS),
}

data class HaAlarmModel(val state: String, val armModes: List<HaAlarmMode>, val needsCode: Boolean) {
    val armed: Boolean get() = state.startsWith("armed_") || state == "arming"
}

object HaAlarm {
    fun parse(s: HaState) = HaAlarmModel(
        state = s.state,
        armModes = HaAlarmMode.entries.filter { HaFeatures.has(s, it.bit) },
        needsCode = s.attr("code_format") != null,
    )
}

data class HaNumberModel(val value: Double?, val min: Double, val max: Double, val step: Double, val unit: String?)

object HaNumber {
    /** Works for `number` and `input_number`; the slider range is HA's own. */
    fun parse(s: HaState) = HaNumberModel(
        value = s.state.toDoubleOrNull(),
        min = s.attrNumber("min") ?: 0.0,
        max = s.attrNumber("max") ?: 100.0,
        step = s.attrNumber("step")?.takeIf { it > 0 } ?: 1.0,
        unit = s.attr("unit_of_measurement"),
    )
}

/** Builders for the commands the dashboard can send. Pure, so the service names and payloads are testable. */
object HaCommands {
    private fun num(v: Double): JsonElement = JsonPrimitive(v)

    fun turn(entityId: String, on: Boolean, name: String? = null) = HaCommand(
        domain = entityId.substringBefore('.'),
        service = if (on) "turn_on" else "turn_off",
        entityId = entityId,
        what = { "switch $it ${if (on) "on" else "off"}" },
        expectState = if (on) "on" else "off",
    )

    fun run(entityId: String) = HaCommand(entityId.substringBefore('.'), "turn_on", entityId, what = { "run $it" })

    fun press(entityId: String) = HaCommand(entityId.substringBefore('.'), "press", entityId, what = { "press $it" })

    fun trigger(automationId: String) = HaCommand("automation", "trigger", automationId, what = { "run $it" })

    fun climateTemperature(entityId: String, target: Double) = HaCommand(
        "climate", "set_temperature", entityId,
        data = buildJsonObject { put("temperature", target) },
        what = { "set the temperature of $it" },
        expectAttrs = mapOf("temperature" to num(target)),
    )

    fun climateMode(entityId: String, mode: String) = HaCommand(
        "climate", "set_hvac_mode", entityId,
        data = buildJsonObject { put("hvac_mode", mode) },
        what = { "set the mode of $it" },
        expectState = mode,
    )

    fun climateFanMode(entityId: String, mode: String) = HaCommand(
        "climate", "set_fan_mode", entityId,
        data = buildJsonObject { put("fan_mode", mode) },
        what = { "set the fan of $it" },
        expectAttrs = mapOf("fan_mode" to JsonPrimitive(mode)),
    )

    fun fanSpeed(entityId: String, percent: Int) = HaCommand(
        "fan", "set_percentage", entityId,
        data = buildJsonObject { put("percentage", percent.coerceIn(0, 100)) },
        what = { "set the speed of $it" },
        expectAttrs = mapOf("percentage" to num(percent.coerceIn(0, 100).toDouble())),
    )

    fun fanOscillate(entityId: String, on: Boolean) = HaCommand(
        "fan", "oscillate", entityId,
        data = buildJsonObject { put("oscillating", on) },
        what = { "set oscillation of $it" },
        expectAttrs = mapOf("oscillating" to JsonPrimitive(on)),
    )

    fun mediaTransport(entityId: String, service: String) =
        HaCommand("media_player", service, entityId, what = { "control $it" })

    fun mediaVolume(entityId: String, level: Double) = HaCommand(
        "media_player", "volume_set", entityId,
        data = buildJsonObject { put("volume_level", level.coerceIn(0.0, 1.0)) },
        what = { "set the volume of $it" },
        expectAttrs = mapOf("volume_level" to num(level.coerceIn(0.0, 1.0))),
    )

    fun mediaSource(entityId: String, source: String) = HaCommand(
        "media_player", "select_source", entityId,
        data = buildJsonObject { put("source", source) },
        what = { "change the source of $it" },
        expectAttrs = mapOf("source" to JsonPrimitive(source)),
    )

    fun cover(entityId: String, service: String) =
        HaCommand("cover", service, entityId, what = { "move $it" })

    fun coverPosition(entityId: String, position: Int) = HaCommand(
        "cover", "set_cover_position", entityId,
        data = buildJsonObject { put("position", position.coerceIn(0, 100)) },
        what = { "move $it" },
        expectAttrs = mapOf("current_position" to num(position.coerceIn(0, 100).toDouble())),
    )

    fun lock(entityId: String, lock: Boolean) = HaCommand(
        "lock", if (lock) "lock" else "unlock", entityId,
        what = { "${if (lock) "lock" else "unlock"} $it" },
        expectState = if (lock) "locked" else "unlocked",
    )

    fun alarmArm(entityId: String, mode: HaAlarmMode, code: String? = null) = HaCommand(
        "alarm_control_panel", mode.service, entityId,
        data = code?.takeIf { it.isNotEmpty() }?.let { buildJsonObject { put("code", it) } },
        what = { "arm $it" },
    )

    fun alarmDisarm(entityId: String, code: String? = null) = HaCommand(
        "alarm_control_panel", "alarm_disarm", entityId,
        data = code?.takeIf { it.isNotEmpty() }?.let { buildJsonObject { put("code", it) } },
        what = { "disarm $it" },
        expectState = "disarmed",
    )

    fun select(entityId: String, option: String) = HaCommand(
        entityId.substringBefore('.'), "select_option", entityId,
        data = buildJsonObject { put("option", option) },
        what = { "change $it" },
        expectState = option,
    )

    fun number(entityId: String, value: Double) = HaCommand(
        entityId.substringBefore('.'), "set_value", entityId,
        data = buildJsonObject { put("value", value) },
        what = { "change $it" },
        expectAttrs = emptyMap(),
    )
}

/** What the user is asked when a command needs a yes first. */
data class HaConfirmText(val title: String, val message: String, val confirmLabel: String)

/** The ask-first rules for everything but the original switch turn-off, which stays in [HaSafety.needsConfirmOff]. */
object HaConfirms {
    private val ALARM_SERVICES = setOf(
        "alarm_disarm", "alarm_arm_home", "alarm_arm_away", "alarm_arm_night", "alarm_arm_vacation",
        "alarm_arm_custom_bypass", "alarm_trigger",
    )

    /**
     * The confirmation [command] needs, or null when it can go straight out. Switching off a guarded
     * switch, pressing a button whose name matches [HaSafety.PROTECTED_WORDS] (a "Restart router"
     * button cuts the same cord as the switch does), any lock or unlock, and any alarm arm or disarm
     * all ask first.
     */
    fun forCommand(command: HaCommand, name: String, friendlyName: String?, userAsk: Set<String>): HaConfirmText? {
        val id = command.entityId
        return when {
            command.service == "turn_off" &&
                HaSafety.needsConfirmOff(id, friendlyName ?: name, userAsk) -> HaConfirmText(
                "Switch off $name?",
                "This may cut power to something the house or this dashboard depends on, such as Home Assistant itself or the network. Switch it off anyway?",
                "Switch off",
            )
            command.domain in setOf("button", "input_button") && command.service == "press" &&
                HaSafety.matchesProtectedWords(id, friendlyName ?: name) -> HaConfirmText(
                "Press $name?",
                "This may restart or cut off something the house or this dashboard depends on, such as Home Assistant itself or the network. Press it anyway?",
                "Press",
            )
            command.domain == "lock" && command.service in setOf("lock", "unlock", "open") -> HaConfirmText(
                "${command.service.replaceFirstChar { it.uppercase() }} $name?",
                if (command.service == "lock") "The door will be locked." else "The door will be ${if (command.service == "open") "opened" else "unlocked"}.",
                command.service.replaceFirstChar { it.uppercase() },
            )
            command.domain == "alarm_control_panel" && command.service in ALARM_SERVICES -> {
                val disarm = command.service == "alarm_disarm"
                HaConfirmText(
                    if (disarm) "Disarm $name?" else "Arm $name?",
                    if (disarm) "The alarm will stop watching the house." else "The alarm will start watching the house.",
                    if (disarm) "Disarm" else "Arm",
                )
            }
            else -> null
        }
    }
}
