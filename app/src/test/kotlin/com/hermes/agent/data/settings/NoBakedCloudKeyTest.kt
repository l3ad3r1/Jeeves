package com.hermes.agent.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * No API key may ever be compiled into the app: with nothing stored by the user the resolved
 * cloud key is empty, and no build-time key field exists to fall back to.
 */
@RunWith(RobolectricTestRunner::class)
class NoBakedCloudKeyTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /**
     * Other Robolectric tests in the same JVM (e.g. FullBackupTest) leave a stored key behind.
     * Deleting the DataStore file is not enough: `preferencesDataStore` keeps one instance per
     * process with the data cached in memory, so the old key kept coming back whenever this
     * class ran after them. Replacing every entry through the live store (the restore path)
     * actually empties it.
     */
    @Before
    fun freshDataStore() = runBlocking {
        SettingsRepositoryImpl(context, PlaintextSecretCipher()).importRawPreferences(emptyMap())
        Unit
    }

    @Test
    fun `with no stored key the resolved cloud api key is empty`() = runBlocking {
        val settings = SettingsRepositoryImpl(context, PlaintextSecretCipher())
        assertEquals("", settings.current().cloudApiKey)
    }

    @Test
    fun `a key the user stores is what gets resolved`() = runBlocking {
        val settings = SettingsRepositoryImpl(context, PlaintextSecretCipher())
        settings.setCloudApiKey("test-fake-key-not-real")
        assertEquals("test-fake-key-not-real", settings.current().cloudApiKey)
        settings.setCloudApiKey("")
        assertEquals("", settings.current().cloudApiKey)
    }

    @Test
    fun `the settings BuildConfig has no api key field`() {
        val fields = Class.forName("com.hermes.agent.core.settings.BuildConfig").declaredFields.map { it.name }
        assertTrue("CLOUD_API_KEY must not exist, found $fields", "CLOUD_API_KEY" !in fields)
        assertTrue(fields.containsAll(listOf("CLOUD_BASE_URL", "CLOUD_MODEL")))
    }

    @Test
    fun `the app BuildConfig has no api key field`() {
        val fields = Class.forName("com.hermes.agent.BuildConfig").declaredFields.map { it.name }
        assertTrue("CLOUD_API_KEY must not exist, found $fields", "CLOUD_API_KEY" !in fields)
    }
}
