package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class HaArea(
    val id: String,
    val name: String,
    val floorId: String? = null,
    val labels: List<String> = emptyList(),
)

data class HaRegEntity(
    val entityId: String,
    val deviceId: String? = null,
    val areaId: String? = null,
    /** `diagnostic` or `config`, else null. */
    val category: String? = null,
    val hidden: Boolean = false,
    val disabled: Boolean = false,
    val labels: List<String> = emptyList(),
)

data class HaDevice(
    val id: String,
    val name: String? = null,
    val areaId: String? = null,
    /** Set for sub-devices (e.g. one socket of a power strip). */
    val parentId: String? = null,
    val labels: List<String> = emptyList(),
)

/** Areas, entities and devices from HA's registries, with the lookups the dashboard needs. */
class HaRegistry(
    areas: List<HaArea> = emptyList(),
    entities: List<HaRegEntity> = emptyList(),
    devices: List<HaDevice> = emptyList(),
    /** Label id to display name, from the label registry. */
    labelNames: Map<String, String> = emptyMap(),
) {
    val areas: Map<String, HaArea> = areas.associateBy { it.id }
    val labelNames: Map<String, String> = labelNames
    private val entities: Map<String, HaRegEntity> = entities.associateBy { it.entityId }
    private val devices: Map<String, HaDevice> = devices.associateBy { it.id }

    fun entity(entityId: String): HaRegEntity? = entities[entityId]

    /**
     * The area an entity belongs to: its own, else its device's, else (for a sub-device with none)
     * its parent device's, and so on up. Ids that are not a known area give null, as does a cycle.
     */
    fun areaIdOf(entityId: String): String? {
        val reg = entities[entityId] ?: return null
        reg.areaId?.takeIf { it in areas }?.let { return it }
        var device = reg.deviceId?.let { devices[it] }
        val seen = HashSet<String>()
        while (device != null && seen.add(device.id)) {
            device.areaId?.takeIf { it in areas }?.let { return it }
            device = device.parentId?.let { devices[it] }
        }
        return null
    }

    fun areaNameOf(entityId: String): String? = areaIdOf(entityId)?.let { areas[it]?.name }

    /** The name of the device an entity belongs to, for stripping from its friendly name. */
    fun deviceNameOf(entityId: String): String? =
        entities[entityId]?.deviceId?.let { devices[it]?.name }?.takeIf { it.isNotBlank() }

    /** The device an entity directly belongs to. */
    fun deviceIdOf(entityId: String): String? = entities[entityId]?.deviceId?.takeIf { it in devices }

    /** The topmost device above [deviceId] (itself when it has no parent): a power strip for one of its sockets. */
    fun rootDeviceOf(deviceId: String): String {
        var current = deviceId
        val seen = HashSet<String>()
        while (seen.add(current)) {
            val parent = devices[current]?.parentId?.takeIf { it in devices } ?: break
            current = parent
        }
        return current
    }

    fun deviceName(deviceId: String): String? = devices[deviceId]?.name?.takeIf { it.isNotBlank() }

    /** Every device, for working out which labels act as places. */
    val allDevices: Collection<HaDevice> get() = devices.values

    /** Every registry entity, for the same. */
    val allEntities: Collection<HaRegEntity> get() = entities.values

    /**
     * The labels that apply to an entity: its own if it has any, else its device's, else the nearest
     * parent device's. An entity's own labels win so one sensor of a device can be filed elsewhere.
     */
    fun labelsOf(entityId: String): List<String> {
        val reg = entities[entityId] ?: return emptyList()
        if (reg.labels.isNotEmpty()) return reg.labels
        var device = reg.deviceId?.let { devices[it] }
        val seen = HashSet<String>()
        while (device != null && seen.add(device.id)) {
            if (device.labels.isNotEmpty()) return device.labels
            device = device.parentId?.let { devices[it] }
        }
        return emptyList()
    }

    companion object {
        fun parse(
            areas: JsonElement?,
            entities: JsonElement?,
            devices: JsonElement?,
            labels: JsonElement? = null,
        ): HaRegistry = HaRegistry(
            areas = (areas as? JsonArray).objects().mapNotNull {
                val id = it.str("area_id") ?: return@mapNotNull null
                HaArea(id, it.str("name") ?: id, it.str("floor_id"), it.strList("labels"))
            },
            entities = (entities as? JsonArray).objects().mapNotNull {
                val id = it.str("entity_id") ?: return@mapNotNull null
                HaRegEntity(
                    entityId = id,
                    deviceId = it.str("device_id"),
                    areaId = it.str("area_id"),
                    category = it.str("entity_category"),
                    hidden = it.str("hidden_by") != null,
                    disabled = it.str("disabled_by") != null,
                    labels = it.strList("labels"),
                )
            },
            devices = (devices as? JsonArray).objects().mapNotNull {
                val id = it.str("id") ?: return@mapNotNull null
                HaDevice(
                    id = id,
                    name = it.str("name_by_user") ?: it.str("name"),
                    areaId = it.str("area_id"),
                    parentId = it.str("parent_device_id"),
                    labels = it.strList("labels"),
                )
            },
            labelNames = (labels as? JsonArray).objects().mapNotNull {
                val id = it.str("label_id") ?: return@mapNotNull null
                id to (it.str("name") ?: id)
            }.toMap(),
        )

        private fun JsonArray?.objects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject } ?: emptyList()
        private fun JsonObject.strList(key: String): List<String> =
            (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotEmpty() } } ?: emptyList()

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.takeIf { it.isNotEmpty() }
    }
}
