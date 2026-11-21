package com.hermes.agent.data.homeassistant

/**
 * Places: the homes (and the "Infrastructure" of servers and routers) that HA labels name. The
 * dashboard shows one place at a time, starting with the one the person is in.
 *
 * A label counts as a place when at least one device or entity carries it. An entity's place is its
 * own label, else its device's; an area's place is the label most of its labelled devices carry,
 * else the one most devices on the same floor carry. With no labels at all there are no places and
 * the dashboard falls back to plain areas.
 */
class HaPlaces(private val registry: HaRegistry) {
    /** Place label ids, in a stable order. */
    val ids: List<String>
    private val areaPlace = HashMap<String, String?>()

    init {
        val used = LinkedHashSet<String>()
        registry.allDevices.forEach { used += it.labels }
        registry.allEntities.forEach { used += it.labels }
        ids = used.sortedBy { name(it).lowercase() }

        // Votes per area from the labelled devices that sit in it.
        val votes = HashMap<String, MutableMap<String, Int>>()
        registry.allDevices.forEach { d ->
            val area = d.areaId?.takeIf { it in registry.areas } ?: return@forEach
            d.labels.firstOrNull { it in used }?.let { l ->
                val m = votes.getOrPut(area) { HashMap() }
                m[l] = (m[l] ?: 0) + 1
            }
        }
        val floorVotes = HashMap<String, MutableMap<String, Int>>()
        votes.forEach { (area, m) ->
            val floor = registry.areas[area]?.floorId ?: return@forEach
            val f = floorVotes.getOrPut(floor) { HashMap() }
            m.forEach { (l, n) -> f[l] = (f[l] ?: 0) + n }
        }
        for (area in registry.areas.values) {
            val own = area.labels.firstOrNull { it in used }
            areaPlace[area.id] = own
                ?: votes[area.id]?.let(::winner)
                ?: area.floorId?.let { floorVotes[it] }?.let(::winner)
        }
    }

    private fun winner(m: Map<String, Int>): String? =
        m.entries.sortedWith(compareBy({ -it.value }, { it.key })).firstOrNull()?.key

    val isEmpty: Boolean get() = ids.isEmpty()

    fun name(id: String): String = registry.labelNames[id] ?: HaDashboard.humanize(id)

    /** The place an entity is labelled for, else its area's. */
    fun ofEntity(entityId: String): String? =
        registry.labelsOf(entityId).firstOrNull { it in ids } ?: registry.areaIdOf(entityId)?.let { areaPlace[it] }

    /** The place an entity's own or device label puts it in, ignoring its area. */
    fun labelledPlaceOf(entityId: String): String? = registry.labelsOf(entityId).firstOrNull { it in ids }

    fun ofArea(areaId: String): String? = areaPlace[areaId]

    /** The place a section belongs to: a place-wide section, else its area's place, else none (Other). */
    fun ofSection(sectionId: String): String? = when {
        sectionId.startsWith(SECTION_PREFIX) -> sectionId.removePrefix(SECTION_PREFIX)
        else -> areaPlace[sectionId]
    }

    /** The place whose name matches the zone the person is in ("Hyderabad Flat", or the home zone's name). */
    fun byZoneName(zoneName: String?): String? {
        val z = zoneName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return ids.firstOrNull { name(it).lowercase() == z || it.lowercase() == slug(z) }
    }

    companion object {
        /** Section id for entities filed by label away from their area (the router in the flat, labelled Infrastructure). */
        const val SECTION_PREFIX = "_place:"

        fun slug(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
    }
}
