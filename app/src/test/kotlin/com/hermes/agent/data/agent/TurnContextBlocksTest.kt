package com.hermes.agent.data.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TurnContextBlocksTest {

    @Test fun `the turn carries the local date and time`() {
        val now = ZonedDateTime.of(2026, 12, 1, 7, 5, 0, 0, ZoneId.of("Asia/Kolkata"))
        val block = currentTimeBlock(now)
        assertTrue(block, block.contains("Tuesday 1 December 2026, 07:05 (Asia/Kolkata)"))
        assertTrue(block.contains("do not call a tool only to learn the date"))
    }

    @Test fun `a weather question points at weather_get`() {
        val hint = weatherToolHint("what's the weather in Hyderabad today", setOf("weather_get", "web_search"))
        assertTrue(hint.contains("call weather_get"))
    }

    @Test fun `no hint without weather words or without the tool`() {
        assertEquals("", weatherToolHint("set an alarm for 6", setOf("weather_get")))
        assertEquals("", weatherToolHint("is it going to rain", setOf("web_search")))
    }
}
