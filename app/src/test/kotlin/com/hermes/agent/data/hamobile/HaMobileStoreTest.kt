package com.hermes.agent.data.hamobile

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.hermes.agent.data.presence.ReversingCipher
import com.hermes.agent.data.settings.SecretCipher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaMobileStoreTest {

    private val id = "Hook_Id-0123"
    private lateinit var prefs: SharedPreferences
    private lateinit var store: HaMobileStore

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences("ha_mobile_test_${System.nanoTime()}", Context.MODE_PRIVATE)
        store = HaMobileStore(prefs, ReversingCipher())
    }

    @Test
    fun `nothing is registered or stored by default`() {
        assertFalse(store.registered)
        assertEquals("Jeeves", store.deviceName)
        assertTrue(prefs.all.isEmpty())
        assertFalse(store.state().channelConnected)
    }

    @Test
    fun `the webhook id is sealed and never appears in plain text`() {
        assertTrue(store.saveRegistration(id))
        assertEquals("sealed:" + id.reversed(), prefs.getString("ha_mobile_webhook", null))
        assertTrue(prefs.all.values.none { it.toString().contains(id) })
        assertEquals(id, store.webhookId())
        assertTrue(store.registered)
        assertFalse(store.state().toString().contains(id))
    }

    @Test
    fun `a cipher that cannot seal refuses to store`() {
        val plain = HaMobileStore(prefs, object : SecretCipher {
            override fun encrypt(plaintext: String) = plaintext
            override fun decrypt(stored: String) = stored
        })
        assertFalse(plain.saveRegistration(id))
        assertFalse(plain.registered)
    }

    @Test
    fun `an unopenable stored value counts as not registered`() {
        prefs.edit().putString("ha_mobile_webhook", "enc:v2:broken").apply()
        val gone = HaMobileStore(prefs, object : SecretCipher {
            override fun encrypt(plaintext: String) = "enc:v2:$plaintext"
            override fun decrypt(stored: String) = ""
        })
        assertFalse(gone.registered)
    }

    @Test
    fun `clearing forgets the registration and its status`() {
        store.saveRegistration(id)
        store.recordLocation(5L, 12)
        store.recordNotification(6L)
        store.recordLocationError("boom", 7L)
        store.recordChannelError("down", 8L)
        store.setLink(HaLinkState.Connected)
        store.clearRegistration()
        assertFalse(store.registered)
        val s = store.state()
        assertEquals(0L, s.lastLocationAt)
        assertEquals(0L, s.lastNotificationAt)
        assertEquals("", s.lastError)
        assertEquals("", s.channelError)
        assertFalse(s.channelConnected)
    }

    @Test
    fun `a good location clears only the location error, and status flows`() = runBlocking {
        store.recordLocationError("fix too coarse", 1L)
        store.recordChannelError("Home Assistant rejected the access token", 2L)
        store.recordLocation(10L, 25)
        val s = store.stateFlow().first()
        assertEquals(10L, s.lastLocationAt)
        assertEquals(25, s.lastLocationAccuracyM)
        assertEquals("", s.lastError)
        assertEquals("Home Assistant rejected the access token", s.channelError)
        store.clearChannelError()
        assertEquals("", store.state().channelError)
    }

    @Test
    fun `device name is normalised and the device id is stable`() {
        store.deviceName = "  My   Phone  "
        assertEquals("My Phone", store.deviceName)
        store.deviceName = "   "
        assertEquals("Jeeves", store.deviceName)
        assertEquals(store.deviceId, store.deviceId)
        assertNotEquals("", store.deviceId)
    }

    /** No log line in the feature can carry a URL, token or webhook id: no Timber call interpolates them. */
    @Test
    fun `sources never log urls, tokens or webhook ids`() {
        val root = File("src/main/kotlin/com/hermes/agent/data/hamobile")
        val files = root.listFiles { f -> f.extension == "kt" }.orEmpty().toList() +
            listOf("service/HaMobileService.kt", "receiver/HaMobileReceiver.kt", "work/HaMobileScheduler.kt")
                .map { File("src/main/kotlin/com/hermes/agent/$it") }
        assertTrue(files.size >= 8)
        val bad = Regex("""(?i)(timber\.|Log\.)[^\n]*(url|token|webhook|\$\{?s\.|message\b|\.message)""")
        for (f in files) {
            f.readLines().forEachIndexed { i, line ->
                if (line.contains("Timber.") || line.contains("Log.")) {
                    // Fixed phrases and exception class names only.
                    assertFalse("${f.name}:${i + 1} may log a secret: $line", bad.containsMatchIn(line.replace("tag(TAG)", "").replace("tag(\"HaMobile\")", "")))
                }
            }
        }
    }

    @Test
    fun `the live link is off by default and remembered when turned on`() {
        assertFalse(store.liveLink)
        assertFalse(store.state().liveLink)

        store.liveLink = true

        assertTrue(store.liveLink)
        assertTrue(store.state().liveLink)
    }
}
