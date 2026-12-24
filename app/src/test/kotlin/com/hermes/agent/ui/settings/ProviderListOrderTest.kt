package com.hermes.agent.ui.settings

import com.hermes.agent.domain.settings.CloudProviderProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderListOrderTest {
    private fun profile(id: String, enabled: Boolean = true) = CloudProviderProfile(
        id = id, name = id, baseUrl = "https://$id.example/v1", model = "m", apiKey = "k", enabled = enabled,
        quality = 0.8, cost = 0.1, latency = 0.5, toolReliability = 0.8,
    )

    @Test
    fun `flipping a switch keeps every provider where it was`() {
        val list = listOf(profile("nim"), profile("relay"), profile("groq"))
        val flipped = list.replacingInPlace("nim", list[0].copy(enabled = false))
        assertEquals(listOf("nim", "relay", "groq"), flipped.map { it.id })
        assertTrue(!flipped[0].enabled && flipped[1].enabled && flipped[2].enabled)
        // Flipping again, and flipping a later one, still changes nothing about the order.
        val again = flipped.replacingInPlace("groq", flipped[2].copy(enabled = false))
        assertEquals(listOf("nim", "relay", "groq"), again.map { it.id })
    }

    @Test
    fun `a new provider goes to the end`() {
        val list = listOf(profile("nim"), profile("relay"))
        assertEquals(listOf("nim", "relay", "openai"), list.replacingInPlace("openai", profile("openai")).map { it.id })
    }
}
