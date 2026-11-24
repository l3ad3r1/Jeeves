package com.hermes.agent.data.agent

import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.data.llm.CloudLlmProvider
import com.hermes.agent.data.llm.ProfileCloudProviderFactory
import com.hermes.agent.domain.llm.LlmProvider
import com.hermes.agent.domain.llm.LlmToolResponse
import com.hermes.agent.domain.settings.CloudProviderProfile
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.domain.settings.UserSettings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class VoiceSpeedTest {

    private lateinit var latency: ProviderLatency

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("provider_latency", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        latency = ProviderLatency(context)
    }

    private fun profile(name: String) = CloudProviderProfile(
        id = name, name = name, baseUrl = "https://$name.example/v1", model = "m", apiKey = "k",
        quality = 0.8, cost = 0.5, latency = 0.5, toolReliability = 0.9,
    )

    private fun provider(name: String) = mockk<LlmProvider>(relaxed = true) { every { this@mockk.name } returns name }

    private fun chooser(vararg profiles: CloudProviderProfile): VoiceProviderChooser {
        val settings = mockk<SettingsRepository> { coEvery { current() } returns UserSettings(cloudProviderProfiles = profiles.toList()) }
        val factory = mockk<ProfileCloudProviderFactory> {
            every { create(any()) } answers { mockk<CloudLlmProvider>(relaxed = true) { every { name } returns firstArg<CloudProviderProfile>().name } }
        }
        return VoiceProviderChooser(settings, factory, latency)
    }

    @Test fun `the average follows recent rounds`() {
        latency.record("op8 relay", 100_000)
        assertEquals(100_000L, latency.averageMs("op8 relay"))
        latency.record("op8 relay", 10_000)
        assertEquals(70_000L, latency.averageMs("op8 relay"))
        assertNull(latency.averageMs("never used"))
    }

    @Test fun `a voice turn takes the provider proven clearly faster`() = runTest {
        latency.record("op8 relay", 40_000)
        latency.record("NVIDIA NIM", 3_000)
        val chosen = chooser(profile("op8 relay"), profile("NVIDIA NIM")).choose(provider("op8 relay"))
        assertNotNull(chosen)
        assertEquals("NVIDIA NIM", chosen!!.name)
    }

    @Test fun `no switch without a clear win, or without measurements`() = runTest {
        latency.record("A", 3_000)
        latency.record("B", 2_500)   // only 17% faster
        assertNull(chooser(profile("A"), profile("B")).choose(provider("A")))
        // The routed provider has never been timed: nothing to compare with.
        assertNull(chooser(profile("B")).choose(provider("unmeasured")))
        // Already the fastest.
        assertNull(chooser(profile("A"), profile("B")).choose(provider("B")))
    }

    @Test fun `a slow routed provider makes a voice turn try an untimed one`() = runTest {
        latency.record("op8 relay", 40_000)
        val chosen = chooser(profile("op8 relay"), profile("NVIDIA NIM")).choose(provider("op8 relay"))
        assertEquals("NVIDIA NIM", chosen?.name)
        // A quick routed provider is left alone, timed or not.
        latency.record("quick", 3_000)
        assertNull(chooser(profile("quick"), profile("other")).choose(provider("quick")))
    }

    @Test fun `a provider proven quick skips the router, which is asked only if it fails`() = runTest {
        latency.record("NVIDIA NIM", 2_800)
        var routerAsked = false
        val chosen = chooser(profile("NVIDIA NIM"), profile("op8 relay")).fastEnough { routerAsked = true; provider("routed") }
        assertEquals("NVIDIA NIM", chosen?.name)
        assertFalse(routerAsked)
        // Nothing measured, or nothing quick enough: route as usual.
        assertNull(chooser(profile("op8 relay")).fastEnough { provider("routed") })
        latency.record("op8 relay", 40_000)
        assertNull(chooser(profile("op8 relay")).fastEnough { provider("routed") })
    }

    @Test fun `a disabled or keyless profile is never chosen`() = runTest {
        latency.record("slow", 60_000)
        latency.record("off", 1_000)
        latency.record("nokey", 1_000)
        val chosen = chooser(profile("off").copy(enabled = false), profile("nokey").copy(apiKey = "")).choose(provider("slow"))
        assertNull(chosen)
    }

    @Test fun `the fast provider failing falls back to the routed one`() = runTest {
        val fast = mockk<LlmProvider>(relaxed = true) {
            every { name } returns "fast"
            coEvery { completeWithTools(any(), any()) } throws IllegalStateException("503")
        }
        val routed = mockk<LlmProvider>(relaxed = true) {
            every { name } returns "routed"
            coEvery { completeWithTools(any(), any()) } returns LlmToolResponse("ok", emptyList(), 1, "m", "stop")
        }
        val p = PreferredProvider(fast, routed)
        assertEquals("ok", p.completeWithTools(emptyList(), emptyList()).content)
        assertEquals("routed", p.name)
    }

    @Test fun `background work waits for the voice chat to end`() = runBlocking {
        val hold = VoiceSession.open()
        val waiting = async { VoiceSession.awaitIdle(maxWaitMs = 5_000); true }
        delay(1_500)
        assertFalse(waiting.isCompleted)
        hold.close()
        assertTrue(waiting.await())
    }

    @Test fun `one voice session ending does not release another's hold`() {
        val talk = VoiceSession.open()
        val bench = VoiceSession.open()
        talk.close()
        talk.close()   // closing twice must not release the bench's hold
        assertTrue(VoiceSession.active)
        bench.close()
        assertFalse(VoiceSession.active)
    }
}
