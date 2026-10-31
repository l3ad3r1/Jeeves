package com.hermes.agent.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jeeves.core.settings.JeevesSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FavoriteModelsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `starred models survive a round trip and can be unstarred`() {
        assertEquals(emptySet<String>(), JeevesSettings.favoriteModels(context))
        JeevesSettings.setFavoriteModels(context, setOf("custom_relay|claude-sonnet-4-6", "groq|llama-3.3-70b"))
        assertEquals(setOf("custom_relay|claude-sonnet-4-6", "groq|llama-3.3-70b"), JeevesSettings.favoriteModels(context))
        JeevesSettings.setFavoriteModels(context, setOf("groq|llama-3.3-70b"))
        assertEquals(setOf("groq|llama-3.3-70b"), JeevesSettings.favoriteModels(context))
    }
}
