package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

/** One reading. [v] is NaN for a gap: the sensor was unavailable or unknown from [t] until the next point. */
data class HaPoint(val t: Long, val v: Double) {
    val isGap: Boolean get() = v.isNaN()
}

/** One bucket of HA's long-term statistics. Times are epoch milliseconds; any value may be missing. */
data class HaStatBucket(
    val start: Long,
    val end: Long,
    val mean: Double?,
    val min: Double?,
    val max: Double?,
    val change: Double?,
)

/** How far back a graph looks. */
enum class HaRange(val label: String, val hours: Int) {
    H6("6 h", 6), H24("24 h", 24), D7("7 d", 168);

    fun startMs(nowMs: Long): Long = nowMs - hours * HOUR_MS
}

const val HOUR_MS = 3_600_000L
const val MINUTE_MS = 60_000L
const val DAY_MS = 24 * HOUR_MS

/**
 * Reads the two history answers. They use different clocks: `history/history_during_period` stamps
 * points in epoch seconds (`lu`, a double) while `recorder/statistics_during_period` uses epoch
 * milliseconds (`start`, `end`); both are turned into milliseconds here. Frames with something
 * unexpected in them are skipped, never thrown on.
 */
object HaHistoryParser {
    /**
     * `result` of `history/history_during_period` with `minimal_response`: `{entity_id: [{s, lu}, ...]}`.
     * The full (non-minimal) shape, `{state, last_updated}` in ISO text, is read too. A state that is
     * not a finite number (unavailable, unknown, text) becomes a gap point; consecutive gaps collapse.
     */
    fun parseHistory(result: JsonElement?): Map<String, List<HaPoint>> {
        val obj = result as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, List<HaPoint>>()
        for ((id, rows) in obj) {
            val list = ArrayList<HaPoint>()
            for (row in (rows as? JsonArray) ?: continue) {
                val o = row as? JsonObject ?: continue
                val state = (o["s"] ?: o["state"]).str() ?: continue
                val t = time(o) ?: continue
                val v = state.toDoubleOrNull()?.takeIf { it.isFinite() } ?: Double.NaN
                if (v.isNaN() && list.lastOrNull()?.isGap == true) continue
                list += HaPoint(t, v)
            }
            out[id] = list
        }
        return out
    }

    /** `result` of `recorder/statistics_during_period`: `{statistic_id: [{start, end, mean, min, max, change}, ...]}`. */
    fun parseStatistics(result: JsonElement?): Map<String, List<HaStatBucket>> {
        val obj = result as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, List<HaStatBucket>>()
        for ((id, rows) in obj) {
            out[id] = ((rows as? JsonArray) ?: continue).mapNotNull { row ->
                val o = row as? JsonObject ?: return@mapNotNull null
                val start = o["start"].millis() ?: return@mapNotNull null
                HaStatBucket(
                    start = start,
                    end = o["end"].millis() ?: start,
                    mean = o["mean"].num(),
                    min = o["min"].num(),
                    max = o["max"].num(),
                    change = o["change"].num(),
                )
            }
        }
        return out
    }

    private fun time(o: JsonObject): Long? {
        (o["lu"] ?: o["lc"]).num()?.let { return (it * 1000).toLong() }
        val iso = (o["last_updated"] ?: o["last_changed"]).str() ?: return null
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
    private fun JsonElement?.millis(): Long? = num()?.toLong()
}

/** Turning raw readings into what a chart draws. Pure. */
object HaChartMath {
    /** Start of the local bucket (hour, quarter-hour, six hours...) that holds [t]; aligned to local time, so :30 zones stay on their own hour. */
    fun floorLocal(t: Long, bucketMs: Long, zone: ZoneId): Long {
        val offset = zone.rules.getOffset(Instant.ofEpochMilli(t)).totalSeconds * 1000L
        return Math.floorDiv(t + offset, bucketMs) * bucketMs - offset
    }

    /** Start of the local day that holds [t]. */
    fun floorDay(t: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(t).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * Turns the readings of a `total_increasing` counter (MB of data, kWh) into a rate: the amount
     * added per hour, in buckets of [bucketMs] from [fromMs] to [toMs]. A reading lower than the one
     * before is a counter reset (the box rebooted): the new reading is what accrued since the reset,
     * so it is counted as the increase, never as a huge negative. Gaps neither reset nor count; the
     * increase across one lands in the bucket of the next reading. Empty buckets read 0. The last,
     * unfinished bucket is scaled by how much of it has passed. No readings give an empty list.
     */
    fun rate(points: List<HaPoint>, bucketMs: Long, fromMs: Long, toMs: Long, zone: ZoneId): List<HaPoint> {
        if (points.none { !it.isGap }) return emptyList()
        val sums = HashMap<Long, Double>()
        var prev: Double? = null
        for (p in points) {
            if (p.isGap) continue
            val before = prev
            prev = p.v
            if (before == null) continue
            val delta = if (p.v < before) p.v else p.v - before
            val bucket = floorLocal(p.t, bucketMs, zone)
            sums[bucket] = (sums[bucket] ?: 0.0) + delta
        }
        val out = ArrayList<HaPoint>()
        var b = floorLocal(fromMs, bucketMs, zone)
        val last = floorLocal(toMs, bucketMs, zone)
        while (b <= last) {
            val covered = if (b == last) max(toMs - b, MINUTE_MS) else bucketMs
            out += HaPoint(b, (sums[b] ?: 0.0) * (HOUR_MS.toDouble() / covered))
            b += bucketMs
        }
        return out
    }

    /**
     * Sums the `change` of [buckets] (HA's own counter difference, null when it has none) into local
     * hours or, with [daily], local days. A negative change is dropped: HA never reports one for a
     * well-formed counter and a bar below zero would only mislead.
     */
    fun sumChange(buckets: List<HaStatBucket>, daily: Boolean, zone: ZoneId): List<HaPoint> {
        val sums = java.util.TreeMap<Long, Double>()
        for (b in buckets) {
            val c = b.change?.takeIf { it > 0 } ?: 0.0
            val key = if (daily) floorDay(b.start, zone) else floorLocal(b.start, HOUR_MS, zone)
            sums[key] = (sums[key] ?: 0.0) + c
        }
        return sums.map { HaPoint(it.key, it.value) }
    }

    /** What accrued since local midnight, from the same buckets. */
    fun sinceMidnight(buckets: List<HaStatBucket>, nowMs: Long, zone: ZoneId): Double {
        val midnight = floorDay(nowMs, zone)
        return buckets.filter { it.start >= midnight }.sumOf { it.change?.takeIf { c -> c > 0 } ?: 0.0 }
    }

    /**
     * Cuts [points] to roughly [maxPoints] or fewer without losing the shape: each time slice keeps its
     * first, lowest, highest and last reading (so a spike survives), in time order, and a gap marker
     * stays a gap marker. Fewer points than the limit come back unchanged.
     */
    fun downsample(points: List<HaPoint>, maxPoints: Int): List<HaPoint> {
        if (points.size <= maxPoints || maxPoints < 8) return points
        val t0 = points.first().t
        val span = (points.last().t - t0).coerceAtLeast(1)
        val slices = (maxPoints - 2) / 5
        val out = ArrayList<HaPoint>(maxPoints)
        var i = 0
        for (s in 0 until slices) {
            val end = t0 + span * (s + 1) / slices
            val slice = ArrayList<HaPoint>()
            while (i < points.size && (points[i].t < end || s == slices - 1)) slice += points[i++]
            if (slice.isEmpty()) continue
            val valid = slice.filter { !it.isGap }
            val keep = LinkedHashSet<HaPoint>()
            if (valid.isNotEmpty()) {
                keep += valid.first()
                keep += valid.minBy { it.v }
                keep += valid.maxBy { it.v }
                keep += valid.last()
            }
            slice.firstOrNull { it.isGap }?.let { keep += it }
            out += keep.sortedBy { it.t }
        }
        return out
    }

    /** The lowest and highest finite reading of a series, or null when it has none. */
    fun bounds(points: List<HaPoint>): Pair<Double, Double>? {
        val v = points.filter { !it.isGap }.map { it.v }
        if (v.isEmpty()) return null
        return v.min() to v.max()
    }

    /** Appends a live reading (a gap for a non-number) when it is newer than the last one; returns the same list when not. */
    fun appendLive(points: List<HaPoint>, t: Long, state: String): List<HaPoint> {
        if (points.isNotEmpty() && t <= points.last().t) return points
        val v = state.toDoubleOrNull()?.takeIf { it.isFinite() } ?: Double.NaN
        if (v.isNaN() && points.lastOrNull()?.isGap == true) return points
        return points + HaPoint(t, v)
    }
}
