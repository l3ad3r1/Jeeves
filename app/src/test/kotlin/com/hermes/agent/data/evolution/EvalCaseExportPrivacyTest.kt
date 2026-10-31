package com.hermes.agent.data.evolution

import com.hermes.agent.data.plugin.evolution.ChatRecord
import com.hermes.agent.data.plugin.evolution.EvalCase
import com.hermes.agent.data.plugin.evolution.EvalCaseBuilder
import com.hermes.agent.data.plugin.evolution.ToolCallRecord
import com.hermes.agent.data.plugin.evolution.UsageSnapshot
import com.hermes.agent.domain.settings.CloudProviderProfile
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What leaves the phone for the PC lab, built with the app's real sanitizer: no credential and no
 * contact detail may survive into any field of the serialized cases.
 */
class EvalCaseExportPrivacyTest {

    private val builder = EvalCaseBuilder(AppEvidenceSanitizer, app = EvalCaseExporter.APP)

    private fun msg(role: String, content: String, at: Long, convo: String = "c1") = ChatRecord(role, content, convo, at)

    private fun exported(messages: List<ChatRecord>, calls: List<ToolCallRecord> = emptyList()): String {
        val cases = builder.build(UsageSnapshot(calls, messages, emptyMap(), emptySet()))
        return Json { encodeDefaults = true }.encodeToString(ListSerializer(EvalCase.serializer()), cases)
    }

    @Test
    fun `contact details never reach the export`() {
        val json = exported(listOf(
            msg("user", "Email the invoice to jane.doe@example.com and text +44 20 7946 0958", 1),
            msg("assistant", "I can't send email to jane.doe@example.com from here.", 2),
            msg("user", "Ping my server at 192.168.1.20 and tell me if it's up", 3, "c2"),
            msg("assistant", "I'm unable to reach 192.168.1.20.", 4, "c2"),
        ))

        assertTrue("cases were still built", json.contains("capability_gap"))
        for (leak in listOf("jane.doe", "example.com", "7946", "192.168")) {
            assertFalse("$leak leaked: $json", json.contains(leak))
        }
    }

    @Test
    fun `a request carrying a credential is not exported at all`() {
        val json = exported(listOf(
            msg("user", "Use sk-abcdefghijklmnopqrstuvwxyz0123456789 to call the API for me", 1),
            msg("assistant", "I can't use raw API keys.", 2),
            msg("user", "my password: hunter22 — log me into the router", 3, "c2"),
            msg("assistant", "I'm not able to log in for you.", 4, "c2"),
        ))
        assertEquals("[]", json)
    }

    @Test
    fun `a credential in tool error text is kept out of the rubric`() {
        val json = exported(
            messages = listOf(msg("user", "What's the weather in Thiruvalla today?", 1)),
            calls = listOf(ToolCallRecord("web_fetch", false, "401 for Authorization: Bearer abcdefghijklmnopqrstuvwxyz012345", 2)),
        )
        assertTrue(json.contains("web_fetch"))
        assertFalse(json, json.contains("abcdefghijklmnopqrstuvwxyz012345"))
    }

    @Test
    fun `the relay endpoint is derived from the provider base url`() {
        fun profile(base: String) = CloudProviderProfile(
            id = "r", name = "relay", baseUrl = base, model = "hermes-relay", apiKey = "k",
            quality = 0.0, cost = 0.0, latency = 0.0, toolReliability = 0.0,
        )
        assertEquals("https://pc.tail1234.ts.net/v1/eval-cases", EvolutionLabClient.endpoint(profile("https://pc.tail1234.ts.net/v1/"), "eval-cases"))
        assertEquals("https://pc.tail1234.ts.net/v1/skills", EvolutionLabClient.endpoint(profile("https://pc.tail1234.ts.net"), "skills"))
    }
}
