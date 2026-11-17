package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.sin

class HaHistoryTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val utc = ZoneId.of("UTC")

    // Frames captured read-only from the live server (trimmed): seconds in history, milliseconds in statistics.
    private val historyFrame = """
        {"sensor.wipro_smart_extension_power":[{"s":"70.4","lu":1794865736.573},{"s":"90.4","lu":1794866010.5284107},{"s":"60.2","lu":1794866015.4433658}],
         "sensor.interloper_clients":[{"s":"unavailable","lu":1794865881.485}],
         "sensor.act_data_down":[{"s":"1451","lu":1794865881.485},{"s":"1452","lu":1794866026.9287434}]}
    """.trimIndent()

    private val statsFrame = """
        {"sensor.act_data_down":[{"start":1794877200000,"end":1794880800000,"change":59},{"start":1794880800000,"end":1794884400000,"change":370}],
         "sensor.wipro_smart_extension_voltage":[{"start":1794801600000,"end":1794805200000,"max":242.5,"mean":242.5,"min":242.5,"change":null}]}
    """.trimIndent()

    private fun pts(vararg tv: Pair<Long, Double>) = tv.map { HaPoint(it.first, it.second) }

    // ---- parsing ----

    @Test
    fun `history seconds become milliseconds and numbers become points`() {
        val h = HaHistoryParser.parseHistory(Json.parseToJsonElement(historyFrame))
        val power = h.getValue("sensor.wipro_smart_extension_power")
        assertEquals(3, power.size)
        assertEquals(1794865736573L, power[0].t)
        assertEquals(70.4, power[0].v, 1e-9)
        assertEquals(1794866010528L, power[1].t)
        assertEquals(1452.0, h.getValue("sensor.act_data_down")[1].v, 0.0)
    }

    @Test
    fun `unavailable and unknown are gaps, and consecutive gaps collapse`() {
        val h = HaHistoryParser.parseHistory(Json.parseToJsonElement(historyFrame))
        assertTrue(h.getValue("sensor.interloper_clients").single().isGap)
        val frame = """{"sensor.x":[{"s":"5","lu":1.0},{"s":"unavailable","lu":2.0},{"s":"unknown","lu":3.0},{"s":"7","lu":4.0},{"s":"idle","lu":5.0}]}"""
        val x = HaHistoryParser.parseHistory(Json.parseToJsonElement(frame)).getValue("sensor.x")
        assertEquals(listOf(false, true, false, true), x.map { it.isGap })
    }

    @Test
    fun `the full non-minimal shape with ISO times is read too`() {
        val frame = """{"sensor.y":[{"state":"3.5","last_updated":"2026-11-17T10:00:00+00:00"},{"entity_id":"x"},"junk"]}"""
        val y = HaHistoryParser.parseHistory(Json.parseToJsonElement(frame)).getValue("sensor.y")
        assertEquals(1, y.size)
        assertEquals(Instant.parse("2026-11-17T10:00:00Z").toEpochMilli(), y[0].t)
    }

    @Test
    fun `a missing or odd result parses to nothing, never throws`() {
        assertTrue(HaHistoryParser.parseHistory(null).isEmpty())
        assertTrue(HaHistoryParser.parseHistory(JsonPrimitive("x")).isEmpty())
        assertTrue(HaHistoryParser.parseStatistics(null).isEmpty())
    }

    @Test
    fun `statistics keep milliseconds and tolerate null change`() {
        val s = HaHistoryParser.parseStatistics(Json.parseToJsonElement(statsFrame))
        val down = s.getValue("sensor.act_data_down")
        assertEquals(1794877200000L, down[0].start)
        assertEquals(59.0, down[0].change!!, 0.0)
        assertNull(down[0].mean)
        val v = s.getValue("sensor.wipro_smart_extension_voltage").single()
        assertEquals(242.5, v.mean!!, 0.0)
        assertEquals(242.5, v.min!!, 0.0)
        assertNull(v.change)
    }

    // ---- counter to rate ----

    private val hour = HOUR_MS

    @Test
    fun `a counter becomes an amount per hour`() {
        val t0 = 10 * hour
        // 100 -> 160 inside hour 10, then nothing in hour 11.
        val points = pts(t0 to 100.0, t0 + 20 * MINUTE_MS to 130.0, t0 + 40 * MINUTE_MS to 160.0)
        val r = HaChartMath.rate(points, hour, t0, t0 + 3 * hour, utc)
        assertEquals(listOf(t0, t0 + hour, t0 + 2 * hour, t0 + 3 * hour), r.map { it.t })
        assertEquals(60.0, r[0].v, 1e-9)
        assertEquals(0.0, r[1].v, 1e-9)
    }

    @Test
    fun `a counter reset counts the new reading as the increase, never a negative`() {
        val t0 = 10 * hour
        val points = pts(
            t0 to 100.0,
            t0 + 10 * MINUTE_MS to 150.0, // +50
            t0 + 20 * MINUTE_MS to 10.0, // reset: +10
            t0 + 30 * MINUTE_MS to 40.0, // +30
        )
        val r = HaChartMath.rate(points, hour, t0, t0 + 2 * hour, utc)
        assertEquals(90.0, r[0].v, 1e-9)
        assertTrue(r.all { it.v >= 0.0 })
    }

    @Test
    fun `a gap is neither a reset nor an increase, the next reading carries the difference`() {
        val t0 = 10 * hour
        val points = listOf(
            HaPoint(t0, 100.0),
            HaPoint(t0 + 10 * MINUTE_MS, Double.NaN),
            HaPoint(t0 + hour + 5 * MINUTE_MS, 160.0),
        )
        val r = HaChartMath.rate(points, hour, t0, t0 + 2 * hour, utc)
        assertEquals(0.0, r[0].v, 1e-9)
        assertEquals(60.0, r[1].v, 1e-9)
    }

    @Test
    fun `the unfinished last bucket is scaled by how much of it has passed`() {
        val t0 = 10 * hour
        val points = pts(t0 to 0.0, t0 + 15 * MINUTE_MS to 30.0)
        // Only a quarter of the hour has passed: 30 in 15 minutes is 120 an hour.
        val r = HaChartMath.rate(points, hour, t0, t0 + 15 * MINUTE_MS, utc)
        assertEquals(1, r.size)
        assertEquals(120.0, r[0].v, 1e-9)
    }

    @Test
    fun `no readings give no rate`() {
        assertTrue(HaChartMath.rate(emptyList(), hour, 0, hour, utc).isEmpty())
        assertTrue(HaChartMath.rate(listOf(HaPoint(0, Double.NaN)), hour, 0, hour, utc).isEmpty())
    }

    // ---- downsampling ----

    @Test
    fun `downsampling keeps the spike and the ends and respects the limit`() {
        val raw = (0 until 5000).map { HaPoint(it * 1000L, 50 + 10 * sin(it / 200.0)) }.toMutableList()
        raw[2345] = HaPoint(raw[2345].t, 500.0)
        val out = HaChartMath.downsample(raw, 240)
        assertTrue("${out.size} points", out.size <= 240)
        assertTrue(out.size > 40)
        assertEquals(raw.first(), out.first())
        assertEquals(raw.last(), out.last())
        assertTrue("the spike survived", out.any { it.v == 500.0 })
        assertTrue("still in time order", out.zipWithNext().all { it.first.t <= it.second.t })
    }

    @Test
    fun `few points are left alone and a gap stays a gap`() {
        val small = pts(1L to 1.0, 2L to 2.0)
        assertSame(small, HaChartMath.downsample(small, 240))
        val withGap = (0 until 2000).map { HaPoint(it * 1000L, if (it in 900..1000) Double.NaN else it.toDouble()) }
        val out = HaChartMath.downsample(withGap, 100)
        assertTrue(out.any { it.isGap })
    }

    // ---- local buckets ----

    @Test
    fun `local hours are aligned to the zone, so a half-hour zone keeps its own hour`() {
        val t = Instant.parse("2026-11-17T10:40:00Z").toEpochMilli() // 16:10 in Kolkata
        assertEquals(Instant.parse("2026-11-17T10:30:00Z").toEpochMilli(), HaChartMath.floorLocal(t, HOUR_MS, ist))
        assertEquals(Instant.parse("2026-11-17T10:00:00Z").toEpochMilli(), HaChartMath.floorLocal(t, HOUR_MS, utc))
        assertEquals(Instant.parse("2026-11-16T18:30:00Z").toEpochMilli(), HaChartMath.floorDay(t, ist))
    }

    private fun bucket(start: String, change: Double?) =
        HaStatBucket(Instant.parse(start).toEpochMilli(), Instant.parse(start).toEpochMilli() + 5 * MINUTE_MS, null, null, null, change)

    @Test
    fun `five-minute changes sum into local hours and local days`() {
        val buckets = listOf(
            bucket("2026-11-17T09:35:00Z", 0.01), // 15:05 IST
            bucket("2026-11-17T10:25:00Z", 0.02), // 15:55 IST: the same local hour
            bucket("2026-11-17T10:30:00Z", 0.04), // 16:00 IST
            bucket("2026-11-17T10:35:00Z", null), // no change reported
            bucket("2026-11-16T20:00:00Z", 0.5), // 01:30 IST on the 17th
            bucket("2026-11-16T17:00:00Z", 0.3), // 22:30 IST on the 16th
        )
        val hourly = HaChartMath.sumChange(buckets, daily = false, zone = ist)
        val at = hourly.associate { it.t to it.v }
        assertEquals(0.03, at.getValue(Instant.parse("2026-11-17T09:30:00Z").toEpochMilli()), 1e-9)
        assertEquals(0.04, at.getValue(Instant.parse("2026-11-17T10:30:00Z").toEpochMilli()), 1e-9)
        val daily = HaChartMath.sumChange(buckets, daily = true, zone = ist)
        assertEquals(2, daily.size)
        assertEquals(0.3, daily[0].v, 1e-9)
        assertEquals(0.01 + 0.02 + 0.04 + 0.5, daily[1].v, 1e-9)
    }

    @Test
    fun `today means since local midnight`() {
        val now = Instant.parse("2026-11-17T10:40:00Z").toEpochMilli()
        val buckets = listOf(
            bucket("2026-11-16T17:00:00Z", 0.3), // yesterday, local
            bucket("2026-11-16T19:00:00Z", 0.5), // 00:30 IST today
            bucket("2026-11-17T10:25:00Z", 0.02),
        )
        assertEquals(0.52, HaChartMath.sinceMidnight(buckets, now, ist), 1e-9)
    }

    @Test
    fun `a negative change is dropped`() {
        val b = listOf(bucket("2026-11-17T10:25:00Z", -2.0), bucket("2026-11-17T10:30:00Z", 1.0))
        assertEquals(1.0, HaChartMath.sumChange(b, false, utc).sumOf { it.v }, 1e-9)
    }

    @Test
    fun `live readings append only when newer, and a non-number becomes one gap`() {
        val base = pts(1000L to 5.0)
        assertSame(base, HaChartMath.appendLive(base, 900L, "6"))
        assertEquals(2, HaChartMath.appendLive(base, 2000L, "6").size)
        val gapped = HaChartMath.appendLive(base, 2000L, "unavailable")
        assertTrue(gapped.last().isGap)
        assertSame(gapped, HaChartMath.appendLive(gapped, 3000L, "unknown"))
    }

    // ---- graph specs, plans and assembling ----

    private fun item(id: String, name: String, state: String, vararg attrs: Pair<String, String>): HaItem {
        val s = HaState(id, state, (mapOf("friendly_name" to name) + attrs.toMap()).mapValues { JsonPrimitive(it.value) })
        return HaItem(
            id, s.domain, name, s, state, s.attr("unit_of_measurement"), false, !s.unavailable, HaAction.NONE, false,
            s.attr("device_class"), null,
        )
    }

    private fun fence(kind: HaFenceKind, vararg items: HaItem) = HaFence(
        "x/y", "Fence", kind, HaGlyph.SENSOR, emptyList(), items.filter { it.available }, emptyList(), items.filter { !it.available },
    )

    private val board = fence(
        HaFenceKind.EXTENSION_BOARD,
        item("sensor.p", "Main 1 Power", "80", "device_class" to "power", "state_class" to "measurement", "unit_of_measurement" to "W"),
        item("sensor.v", "Main 1 Voltage", "230", "device_class" to "voltage", "state_class" to "measurement", "unit_of_measurement" to "V"),
        item("sensor.e", "Main 1 Total energy", "0.4", "device_class" to "energy", "state_class" to "total_increasing", "unit_of_measurement" to "kWh"),
    )

    private val router = fence(
        HaFenceKind.ROUTER,
        item("sensor.act_signal", "ACT Signal", "-56", "device_class" to "signal_strength", "state_class" to "measurement", "unit_of_measurement" to "dBm"),
        item("sensor.airtel_signal", "Airtel Signal", "unavailable", "device_class" to "signal_strength", "state_class" to "measurement"),
        item("sensor.act_data_down", "ACT Data Down", "2884", "state_class" to "total_increasing", "unit_of_measurement" to "MB", "device_class" to "data_size"),
        item("sensor.act_data_up", "ACT Data Up", "713", "state_class" to "total_increasing", "unit_of_measurement" to "MB", "device_class" to "data_size"),
        item("sensor.router_clients", "Router Clients", "3"),
        item("sensor.router_load", "Router Load", "0.25", "state_class" to "measurement"),
        item("sensor.interloper_clients", "Interloper Clients", "unavailable"),
    )

    @Test
    fun `a power strip gets power, a voltage band and energy bars`() {
        val specs = HaGraphs.specsFor(board)
        assertEquals(listOf("power", "voltage", "energy"), specs.map { it.id })
        assertEquals(listOf(HaGraphKind.LINE, HaGraphKind.BAND, HaGraphKind.BARS), specs.map { it.kind })
        assertTrue(specs.first().primary)
    }

    @Test
    fun `a router gets signal, data rates, clients and load, from whichever uplink has the sensors`() {
        val specs = HaGraphs.specsFor(router)
        assertEquals(listOf("signal", "down", "up", "clients", "load"), specs.map { it.id })
        assertEquals(listOf("sensor.act_signal", "sensor.airtel_signal"), specs[0].entities.map { it.entityId })
        assertEquals("MB/h", specs[1].unit)
        assertEquals(HaGraphSource.HISTORY_RATE, specs[1].source)
        // The unavailable Interloper copy is still asked about: it drops out if it has no data.
        assertEquals(listOf("sensor.router_clients", "sensor.interloper_clients"), specs[3].entities.map { it.entityId })
    }

    @Test
    fun `a fence with nothing to graph has no specs`() {
        assertTrue(HaGraphs.specsFor(fence(HaFenceKind.LIGHTS, item("sensor.x", "X", "1"))).isEmpty())
    }

    private val now = Instant.parse("2026-11-17T10:40:00Z").toEpochMilli()

    @Test
    fun `plans pick the source per range and per entity`() {
        val power = HaGraphs.specsFor(board).first { it.id == "power" }
        val day = HaGraphs.plan(power, HaRange.H24, now, ist).single() as HaFetchStep.History
        assertEquals(now - 24 * HOUR_MS, day.startMs)
        val week = HaGraphs.plan(power, HaRange.D7, now, ist)
        assertEquals("hour", (week.single() as HaFetchStep.Stats).period)

        // router_clients has no state class: even a week of it comes from the recorded states.
        val clients = HaGraphs.specsFor(router).first { it.id == "clients" }
        val wk = HaGraphs.plan(clients, HaRange.D7, now, ist)
        assertEquals(1, wk.size)
        assertTrue(wk.single() is HaFetchStep.History)

        val energy = HaGraphs.specsFor(board).first { it.id == "energy" }
        val e = HaGraphs.plan(energy, HaRange.H6, now, ist).single() as HaFetchStep.Stats
        assertEquals("5minute", e.period)
        assertEquals(listOf("change"), e.types)
        // The question reaches back to local midnight even for a 6 h range, so "today" is whole.
        assertEquals(HaChartMath.floorDay(now, ist), e.startMs)
    }

    @Test
    fun `assembling a counter graph gives a rate and drops series with nothing in them`() {
        val spec = HaGraphs.specsFor(router).first { it.id == "down" }
        val t0 = HaChartMath.floorLocal(now - 24 * HOUR_MS, HOUR_MS, ist)
        val history = mapOf(
            "sensor.act_data_down" to pts(t0 to 1000.0, t0 + 30 * MINUTE_MS to 1100.0, t0 + 90 * MINUTE_MS to 50.0),
        )
        val chart = HaGraphs.assemble(spec, HaRange.H24, now, ist, HaFetchResult(history = history))
        val s = chart.series.single()
        assertEquals("MB/h", chart.unit)
        assertEquals(100.0, s.points.first().v, 1e-9)
        // The reset in the second hour counts 50 as the increase.
        assertEquals(50.0, s.points[1].v, 1e-9)
        assertTrue(s.points.all { it.v >= 0 })

        val none = HaGraphs.assemble(HaGraphs.specsFor(router).first { it.id == "clients" }, HaRange.H24, now, ist,
            HaFetchResult(history = mapOf("sensor.interloper_clients" to listOf(HaPoint(1, Double.NaN)))))
        assertTrue(none.isEmpty)
    }

    @Test
    fun `assembling energy gives local-hour bars and today's total`() {
        val spec = HaGraphs.specsFor(board).first { it.id == "energy" }
        val stats = mapOf(
            "sensor.e" to listOf(
                bucket("2026-11-16T19:00:00Z", 0.5), // 00:30 IST today
                bucket("2026-11-17T09:35:00Z", 0.01),
                bucket("2026-11-17T10:25:00Z", 0.02),
            ),
        )
        val chart = HaGraphs.assemble(spec, HaRange.H24, now, ist, HaFetchResult(stats = stats))
        assertEquals(HaGraphKind.BARS, chart.kind)
        assertEquals(0.53, chart.today!!, 1e-9)
        // 00:30 IST (its own local hour) and the 15:00-16:00 IST hour that holds the other two.
        assertEquals(2, chart.series.single().points.size)
        assertFalse(chart.isEmpty)
    }

    @Test
    fun `assembling a voltage band carries the min and max edges`() {
        val spec = HaGraphs.specsFor(board).first { it.id == "voltage" }
        val b = HaStatBucket(now - HOUR_MS, now, 230.0, 225.0, 236.0, null)
        val chart = HaGraphs.assemble(spec, HaRange.H24, now, ist, HaFetchResult(stats = mapOf("sensor.v" to listOf(b))))
        val s = chart.series.single()
        assertEquals(230.0, s.points.single().v, 0.0)
        assertEquals(225.0, s.lo.single().v, 0.0)
        assertEquals(236.0, s.hi.single().v, 0.0)
        assertTrue(abs(s.hi.single().v - s.lo.single().v) > 1)
    }
}
