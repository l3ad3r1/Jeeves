package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** One Home Assistant entity's current state, as the dashboard needs it. */
data class HaState(
    val entityId: String,
    val state: String,
    val attributes: Map<String, JsonElement> = emptyMap(),
    /** Epoch seconds, as HA sends them. */
    val lastChanged: Double? = null,
    val lastUpdated: Double? = null,
) {
    val domain: String get() = entityId.substringBefore('.')
    val friendlyName: String? get() = attr("friendly_name")
    val unavailable: Boolean get() = state == UNAVAILABLE

    fun attr(key: String): String? = (attributes[key] as? JsonPrimitive)?.contentOrNull
    fun attrNumber(key: String): Double? = (attributes[key] as? JsonPrimitive)?.doubleOrNull

    companion object {
        const val UNAVAILABLE = "unavailable"
        const val UNKNOWN = "unknown"
    }
}

/**
 * Applies one `subscribe_entities` event to the entity map. The event is HA's compressed diff:
 *
 * - `a` (added): `{entity_id: {s, a, c, lc, lu}}` - a whole state each. `s` is the state, `a` the
 *   attributes, `c` the context (a string id or an object; ignored), `lc`/`lu` last changed/updated.
 *   `lu` is left out when it equals `lc`.
 * - `c` (changed): `{entity_id: {"+": {...fields that changed...}, "-": {"a": [attribute keys gone]}}}`.
 *   In `+`, `a` is merged into the existing attributes; `lc` moves both timestamps (HA only sends
 *   `lc` when the two are equal); `lu` alone moves only last-updated.
 * - `r` (removed): `[entity_id, ...]`.
 *
 * Follows the order of HA's own JS client: add, remove, then change. A change for an entity we do
 * not know is ignored. Malformed parts are skipped rather than thrown on: a live socket must not
 * die over one odd frame. Returns a new map; [current] is not modified.
 */
object HaStateReducer {
    fun apply(current: Map<String, HaState>, event: JsonObject): Map<String, HaState> {
        val next = HashMap(current)
        (event["a"] as? JsonObject)?.forEach { (id, v) ->
            (v as? JsonObject)?.let { next[id] = fromCompressed(id, it) }
        }
        (event["r"] as? JsonArray)?.forEach { v ->
            (v as? JsonPrimitive)?.contentOrNull?.let { next.remove(it) }
        }
        (event["c"] as? JsonObject)?.forEach { (id, v) ->
            val old = next[id] ?: return@forEach
            val diff = v as? JsonObject ?: return@forEach
            next[id] = applyDiff(old, diff)
        }
        return next
    }

    fun fromCompressed(id: String, o: JsonObject): HaState {
        val lc = o["lc"].number()
        val lu = o["lu"].number() ?: lc
        return HaState(
            entityId = id,
            state = (o["s"] as? JsonPrimitive)?.contentOrNull ?: HaState.UNKNOWN,
            attributes = (o["a"] as? JsonObject)?.toMap() ?: emptyMap(),
            lastChanged = lc ?: lu,
            lastUpdated = lu,
        )
    }

    private fun applyDiff(old: HaState, diff: JsonObject): HaState {
        var state = old
        (diff["+"] as? JsonObject)?.let { plus ->
            (plus["s"] as? JsonPrimitive)?.contentOrNull?.let { state = state.copy(state = it) }
            (plus["a"] as? JsonObject)?.let { state = state.copy(attributes = state.attributes + it) }
            val lc = plus["lc"].number()
            val lu = plus["lu"].number()
            if (lc != null) state = state.copy(lastChanged = lc, lastUpdated = lu ?: lc)
            else if (lu != null) state = state.copy(lastUpdated = lu)
        }
        (diff["-"] as? JsonObject)?.let { minus ->
            (minus["a"] as? JsonArray)?.let { keys ->
                val gone = keys.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
                if (gone.isNotEmpty()) state = state.copy(attributes = state.attributes.filterKeys { it !in gone })
            }
        }
        return state
    }

    private fun JsonElement?.number(): Double? = (this as? JsonPrimitive)?.doubleOrNull
}
