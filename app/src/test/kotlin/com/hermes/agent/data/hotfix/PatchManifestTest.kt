package com.hermes.agent.data.hotfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PatchManifestTest {

    private val sha = "a".repeat(64)

    private fun json(
        base: String = "jeeves-110-0123456789ab",
        version: Int = 2,
        sha256: String = sha,
        size: Long = 1234,
        extra: String = "",
    ) = """{"schema":1,"baseTinkerId":"$base","patchVersion":$version,"sha256":"$sha256","size":$size,
        |"notes":"Fixes the calendar crash","minRestartPrompt":false$extra}""".trimMargin()

    @Test
    fun `a valid manifest parses with defaults`() {
        val m = PatchManifest.parse(json()).getOrThrow()
        assertEquals("jeeves-110-0123456789ab", m.baseTinkerId)
        assertEquals(2, m.patchVersion)
        assertEquals(1234L, m.size)
        assertFalse(m.minRestartPrompt)
        assertEquals("jeeves-patch-jeeves-110-0123456789ab-2.apk", m.assetName)
    }

    @Test
    fun `unknown fields are ignored and an explicit asset name is kept`() {
        val m = PatchManifest.parse(json(extra = ""","asset":"fix.apk","futureField":42""")).getOrThrow()
        assertEquals("fix.apk", m.assetName)
    }

    @Test
    fun `malformed or out-of-range manifests are rejected whole`() {
        val bad = listOf(
            json(sha256 = "A".repeat(64)),               // uppercase hex
            json(sha256 = "abc"),                        // short digest
            json(version = 0),
            json(size = 0),
            json(size = PatchManifest.MAX_PATCH_BYTES + 1),
            json(base = "90-numeric-start"),
            json(base = "jeeves 110"),
            json(extra = ""","asset":"../../evil.apk""""),
            json(extra = ""","asset":"fix.dex""""),
            json().replace("\"schema\":1", "\"schema\":2"),
            json(extra = ""","notes":"${"x".repeat(PatchManifest.MAX_NOTES + 1)}""""),
            "not json",
            "{}",
        )
        bad.forEach { assertTrue("should reject: ${it.take(120)}", PatchManifest.parse(it).isFailure) }
    }

    @Test
    fun `manifest asset names are recognised`() {
        assertTrue(PatchManifest.isManifestAsset("jeeves-patch.json"))
        assertTrue(PatchManifest.isManifestAsset("jeeves-patch-jeeves-110-abc.json"))
        assertFalse(PatchManifest.isManifestAsset("jeeves-1.1.3.apk"))
        // Jeeves publishes jeeves-patch assets; the Hermes name is not Jeeves' manifest.
        assertFalse(PatchManifest.isManifestAsset("hermes-patch.json"))
        assertFalse(PatchManifest.isManifestAsset("notes.json"))
    }

    @Test
    fun `TINKER_ID matching is exact and never matches a missing id`() {
        assertTrue(TinkerIds.matches("jeeves-110-abc", "jeeves-110-abc"))
        assertFalse(TinkerIds.matches("jeeves-110-abc", "jeeves-110-abd"))
        assertFalse(TinkerIds.matches("jeeves-110-abc", "JEEVES-110-ABC"))
        assertFalse(TinkerIds.matches(null, "jeeves-110-abc"))
        assertFalse(TinkerIds.matches("", ""))
        assertFalse(TinkerIds.matches("jeeves-110-abc", null))
    }
}
