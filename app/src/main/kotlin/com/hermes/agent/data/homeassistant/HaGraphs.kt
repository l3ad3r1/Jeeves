package com.hermes.agent.data.homeassistant

import java.time.ZoneId

enum class HaGraphKind { LINE, BAND, BARS }

/** Where a graph's numbers come from. */
enum class HaGraphSource {
    /** The recorded states (hours back), or hourly statistics for a week on sensors that keep them. */
    HISTORY,

    /** A `total_increasing` counter turned into an amount per hour. */
    HISTORY_RATE,

    /** Mean with a min-max band, from statistics. */
    STATS_BAND,

    /** A counter's change per local hour or day, from statistics. */
    STATS_CHANGE,
}

data class HaGraphEntity(val entityId: String, val label: String, val hasStatistics: Boolean)

data class HaGraphSpec(
    val id: String,
    val title: String,
    val unit: String,
    val kind: HaGraphKind,
    val source: HaGraphSource,
    val entities: List<HaGraphEntity>,
    /** The one the fence header's sparkline shows. */
    val primary: Boolean = false,
)

/** One series ready to draw; [lo] and [hi] are the band edges for a [HaGraphKind.BAND] graph. */
data class HaChartSeries(
    val key: String,
    val label: String,
    val points: List<HaPoint>,
    val lo: List<HaPoint> = emptyList(),
    val hi: List<HaPoint> = emptyList(),
)

data class HaChartData(
    val unit: String,
    val kind: HaGraphKind,
    val series: List<HaChartSeries>,
    val fromMs: Long,
    val toMs: Long,
    /** For energy: what has accrued since local midnight. */
    val today: Double? = null,
    val fetchedAt: Long = toMs,
) {
    val isEmpty: Boolean get() = series.none { it.points.any { p -> !p.isGap } }
}

/** One question for Home Assistant. */
sealed interface HaFetchStep {
    data class History(val entityIds: List<String>, val startMs: Long, val endMs: Long) : HaFetchStep
    data class Stats(
        val entityIds: List<String>,
        val startMs: Long,
        val endMs: Long,
        val period: String,
        val types: List<String>,
    ) : HaFetchStep
}

/** What came back for a plan's steps. */
data class HaFetchResult(
    val history: Map<String, List<HaPoint>> = emptyMap(),
    val stats: Map<String, List<HaStatBucket>> = emptyMap(),
)

/**
 * Which graphs a fence gets, which questions each needs asked and how the answers become a chart.
 * Specs are chosen by what the entities are (device class, state class, name words), not by fixed
 * ids, so any router or power strip with the same kind of sensors gets them; an entity with no data
 * (the unavailable `sensor.interloper_*`) is simply dropped when the answers come back.
 */
object HaGraphs {
    fun specsFor(fence: HaFence): List<HaGraphSpec> {
        val items = fence.sensors + fence.unavailable.filter { it.domain == "sensor" }
        return when {
            fence.kind == HaFenceKind.ROUTER -> router(items)
            fence.kind == HaFenceKind.SERVER -> server(items)
            else -> power(items)
        }
    }

    private fun ent(item: HaItem) =
        HaGraphEntity(item.entityId, item.state.friendlyName ?: item.name, item.state.attr("state_class") != null)

    private fun words(item: HaItem) = HaGlyphs.words("${item.state.friendlyName.orEmpty()} ${item.entityId.substringAfter('.')}")

    private fun router(items: List<HaItem>): List<HaGraphSpec> {
        val signal = items.filter { it.deviceClass == "signal_strength" || "signal" in words(it) }
        val counters = items.filter { it.state.attr("state_class") == "total_increasing" }
        val down = counters.filter { "data" in words(it) && "down" in words(it) }
        val up = counters.filter { "data" in words(it) && "up" in words(it) }
        val clients = items.filter { "clients" in words(it) }
        val load = items.filter { "load" in words(it) && "download" !in words(it) }
        val counterUnit = (down + up).firstNotNullOfOrNull { it.state.attr("unit_of_measurement") } ?: "MB"
        return listOfNotNull(
            signal.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("signal", "Signal", "dBm", HaGraphKind.LINE, HaGraphSource.HISTORY, it.map(::ent), primary = true)
            },
            down.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("down", "Data down", "$counterUnit/h", HaGraphKind.LINE, HaGraphSource.HISTORY_RATE, it.map(::ent))
            },
            up.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("up", "Data up", "$counterUnit/h", HaGraphKind.LINE, HaGraphSource.HISTORY_RATE, it.map(::ent))
            },
            clients.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("clients", "Clients", "", HaGraphKind.LINE, HaGraphSource.HISTORY, it.map(::ent), primary = signal.isEmpty())
            },
            load.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("load", "Load", "", HaGraphKind.LINE, HaGraphSource.HISTORY, it.map(::ent))
            },
        )
    }

    private fun server(items: List<HaItem>): List<HaGraphSpec> {
        val cpu = items.filter { val w = words(it); ("processor" in w || "cpu" in w) && it.deviceClass != "temperature" && "temperature" !in w }
        val mem = items.filter { val w = words(it); "memory" in w && "usage" in w }
        val temp = items.filter { it.deviceClass == "temperature" || "temperature" in words(it) }
        val load = (cpu + mem)
        return listOfNotNull(
            load.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("load", "CPU and memory", "%", HaGraphKind.LINE, HaGraphSource.HISTORY, it.map(::ent), primary = true)
            },
            temp.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("temp", "Temperature", temp.first().state.attr("unit_of_measurement") ?: "°C", HaGraphKind.LINE, HaGraphSource.HISTORY, it.map(::ent))
            },
        )
    }

    private fun power(items: List<HaItem>): List<HaGraphSpec> {
        val power = items.filter { it.deviceClass == "power" }
        val voltage = items.filter { it.deviceClass == "voltage" }
        val energy = items.filter { it.deviceClass == "energy" && it.state.attr("state_class") != null }
        return listOfNotNull(
            power.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("power", "Power", "W", HaGraphKind.LINE, HaGraphSource.HISTORY, it.map(::ent), primary = true)
            },
            voltage.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("voltage", "Voltage", "V", HaGraphKind.BAND, HaGraphSource.STATS_BAND, it.map(::ent))
            },
            energy.takeIf { it.isNotEmpty() }?.let {
                HaGraphSpec("energy", "Energy", energy.first().state.attr("unit_of_measurement") ?: "kWh", HaGraphKind.BARS, HaGraphSource.STATS_CHANGE, it.map(::ent))
            },
        )
    }

    /** Counter-rate bucket per range: fine for a few hours, coarser for a week. */
    fun rateBucketMs(range: HaRange): Long = when (range) {
        HaRange.H6 -> 15 * MINUTE_MS
        HaRange.H24 -> HOUR_MS
        HaRange.D7 -> 6 * HOUR_MS
    }

    /** The questions to ask for [spec] over [range]. */
    fun plan(spec: HaGraphSpec, range: HaRange, nowMs: Long, zone: ZoneId): List<HaFetchStep> {
        val start = range.startMs(nowMs)
        val ids = spec.entities.map { it.entityId }
        return when (spec.source) {
            HaGraphSource.HISTORY -> {
                if (range == HaRange.D7) {
                    // A week of raw states is thousands of rows: sensors that keep statistics answer from those.
                    val stats = spec.entities.filter { it.hasStatistics }.map { it.entityId }
                    val raw = spec.entities.filter { !it.hasStatistics }.map { it.entityId }
                    listOfNotNull(
                        stats.takeIf { it.isNotEmpty() }?.let { HaFetchStep.Stats(it, start, nowMs, "hour", listOf("mean")) },
                        raw.takeIf { it.isNotEmpty() }?.let { HaFetchStep.History(it, start, nowMs) },
                    )
                } else listOf(HaFetchStep.History(ids, start, nowMs))
            }
            HaGraphSource.HISTORY_RATE -> listOf(HaFetchStep.History(ids, start, nowMs))
            HaGraphSource.STATS_BAND ->
                listOf(HaFetchStep.Stats(ids, start, nowMs, if (range == HaRange.H6) "5minute" else "hour", listOf("mean", "min", "max")))
            // Five-minute buckets, summed into local hours or days afterwards: HA's own hour buckets
            // begin on the UTC hour, which in a :30 zone cuts every local hour in two.
            HaGraphSource.STATS_CHANGE ->
                listOf(HaFetchStep.Stats(ids, minOf(start, HaChartMath.floorDay(nowMs, zone)), nowMs, "5minute", listOf("change")))
        }
    }

    /** Builds the chart from the answers to [plan]. Series with nothing to draw are left out. */
    fun assemble(spec: HaGraphSpec, range: HaRange, nowMs: Long, zone: ZoneId, data: HaFetchResult): HaChartData {
        val start = range.startMs(nowMs)
        val series = ArrayList<HaChartSeries>()
        for (e in spec.entities) {
            when (spec.source) {
                HaGraphSource.HISTORY -> {
                    val stat = data.stats[e.entityId]?.takeIf { it.isNotEmpty() }
                    val points = if (stat != null) {
                        stat.mapNotNull { b -> b.mean?.let { HaPoint(b.start, it) } }
                    } else {
                        HaChartMath.downsample(data.history[e.entityId].orEmpty(), MAX_POINTS)
                    }
                    series += HaChartSeries(e.entityId, e.label, points)
                }
                HaGraphSource.HISTORY_RATE -> {
                    val raw = data.history[e.entityId].orEmpty()
                    series += HaChartSeries(e.entityId, e.label, HaChartMath.rate(raw, rateBucketMs(range), start, nowMs, zone))
                }
                HaGraphSource.STATS_BAND -> {
                    val b = data.stats[e.entityId].orEmpty().filter { it.mean != null }
                    series += HaChartSeries(
                        e.entityId, e.label,
                        b.map { HaPoint(it.start, it.mean!!) },
                        lo = b.mapNotNull { x -> x.min?.let { HaPoint(x.start, it) } },
                        hi = b.mapNotNull { x -> x.max?.let { HaPoint(x.start, it) } },
                    )
                }
                HaGraphSource.STATS_CHANGE -> {
                    val b = data.stats[e.entityId].orEmpty()
                    val bars = HaChartMath.sumChange(b, daily = range == HaRange.D7, zone = zone)
                        .filter { it.t >= (if (range == HaRange.D7) HaChartMath.floorDay(start, zone) else HaChartMath.floorLocal(start, HOUR_MS, zone)) }
                    series += HaChartSeries(e.entityId, e.label, if (b.isEmpty()) emptyList() else bars)
                }
            }
        }
        val energyToday = if (spec.source == HaGraphSource.STATS_CHANGE) {
            val all = spec.entities.flatMap { data.stats[it.entityId].orEmpty() }
            if (all.isEmpty()) null else HaChartMath.sinceMidnight(all, nowMs, zone)
        } else null
        return HaChartData(
            unit = spec.unit,
            kind = spec.kind,
            series = series.filter { s -> s.points.any { !it.isGap } },
            fromMs = start,
            toMs = nowMs,
            today = energyToday,
        )
    }

    const val MAX_POINTS = 240
}
