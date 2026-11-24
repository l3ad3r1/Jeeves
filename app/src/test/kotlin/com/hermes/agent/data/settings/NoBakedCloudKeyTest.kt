package com.hermes.agent.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.datastore.preferences.core.edit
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
     * Deleting the file is not enough: the settings DataStore is a process-wide singleton that
     * keeps its contents in memory (CI read FullBackupTest's "sk-live-original" here), so it is
     * cleared through its own API. It is private to SettingsRepositoryImpl.kt, hence reflection.
     */
    @Before
    fun freshDataStore() {
        java.io.File(context.filesDir, "datastore").deleteRecursively()
        val accessor = Class.forName("com.hermes.agent.data.settings.SettingsRepositoryImplKt")
            .getDeclaredMethod("getHermesDataStore", Context::class.java)
            .apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val store = accessor.invoke(null, context) as androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>
        runBlocking { store.edit { it.clear() } }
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
