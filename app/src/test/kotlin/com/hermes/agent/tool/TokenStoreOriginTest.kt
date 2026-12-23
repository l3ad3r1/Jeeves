package com.hermes.agent.tool

import android.content.SharedPreferences
import com.hermes.agent.data.life.LifeMemoryStore
import com.hermes.agent.data.settings.SecretCipher
import com.hermes.agent.data.swarm.SwarmControlStore
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

/** Both op8 stores drop the saved token in the same step that points them at another server. */
class TokenStoreOriginTest {
    private val values = mutableMapOf<String, String>()
    private val prefs = mockk<SharedPreferences> {
        every { getString(any(), any()) } answers { values[firstArg()] ?: secondArg() }
        every { edit() } answers {
            val editor = mockk<SharedPreferences.Editor>()
            every { editor.putString(any(), any()) } answers { values[firstArg()] = secondArg(); editor }
            every { editor.remove(any()) } answers { values.remove(firstArg<String>()); editor }
            every { editor.apply() } returns Unit
            editor
        }
    }
    private val plain = object : SecretCipher {
        override fun encrypt(plaintext: String) = plaintext
        override fun decrypt(stored: String) = stored
    }

    @Test
    fun `life memory token stays with its server`() {
        val store = LifeMemoryStore(prefs, plain)
        store.token = "secret"
        store.url = LifeMemoryStore.DEFAULT_URL + "/"
        store.url = ""
        assertEquals("secret", store.token)
        store.url = "http://elsewhere.example:9912"
        assertEquals("", store.token)
    }

    @Test
    fun `swarm token stays with its server`() {
        val store = SwarmControlStore(prefs, plain)
        store.token = "secret"
        store.url = SwarmControlStore.DEFAULT_URL
        assertEquals("secret", store.token)
        store.url = SwarmControlStore.DEFAULT_URL.replace(":9911", ":9000")
        assertEquals("", store.token)
    }
}
