package com.hermes.agent.tool

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jeeves.core.settings.JeevesSettings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ThemeToolTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val tool = ThemeTool(context)

    @Test
    fun `make it violet in dark mode`() = runTest {
        val r = tool.execute(mapOf("palette" to JsonPrimitive("lavender"), "mode" to JsonPrimitive("dark")))
        assertTrue(r.output, r.success)
        assertEquals("lavender", JeevesSettings.colorPreset(context))
        assertEquals(JeevesSettings.THEME_DARK, JeevesSettings.themeMode(context))
    }

    @Test
    fun `default clears the palette`() = runTest {
        tool.execute(mapOf("palette" to JsonPrimitive("ocean")))
        tool.execute(mapOf("palette" to JsonPrimitive("default")))
        assertEquals("", JeevesSettings.colorPreset(context))
    }

    @Test
    fun `unknown values are refused and change nothing`() = runTest {
        tool.execute(mapOf("palette" to JsonPrimitive("forest")))
        val bad = tool.execute(mapOf("palette" to JsonPrimitive("chartreuse")))
        assertFalse(bad.success)
        assertTrue(bad.errorMessage.orEmpty(), bad.errorMessage.orEmpty().contains("lavender"))
        assertEquals("forest", JeevesSettings.colorPreset(context))
        assertFalse(tool.execute(mapOf("mode" to JsonPrimitive("sepia"))).success)
    }

    @Test
    fun `no arguments reports the current theme`() = runTest {
        tool.execute(mapOf("mode" to JsonPrimitive("light"), "palette" to JsonPrimitive("rose")))
        val r = tool.execute(emptyMap())
        assertTrue(r.output, r.output.startsWith("Current theme:"))
        assertTrue(r.output, r.output.contains("light") && r.output.contains("Rose"))
    }
}
