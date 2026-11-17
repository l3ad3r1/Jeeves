package com.hermes.agent.data.homeassistant

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HaDashboardPrefsTest {
    private lateinit var sp: SharedPreferences

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        sp = context.getSharedPreferences("ha_dash_prefs_${System.nanoTime()}", Context.MODE_PRIVATE)
    }

    @Test
    fun `nothing is stored until the user chooses`() {
        val p = HaDashboardPrefs(sp)
        assertTrue(p.pinned.value.isEmpty())
        assertTrue(p.askBeforeOff.value.isEmpty())
        assertTrue(sp.all.isEmpty())
    }

    @Test
    fun `choices persist across a restart`() {
        val p = HaDashboardPrefs(sp)
        p.setPinned("switch.a", true)
        p.setPinned("script.b", true)
        p.setAskBeforeOff("switch.a", true)
        p.setPinned("script.b", false)

        val again = HaDashboardPrefs(sp)
        assertEquals(setOf("switch.a"), again.pinned.value)
        assertEquals(setOf("switch.a"), again.askBeforeOff.value)
    }

    @Test
    fun `pinning and the ask list are independent`() {
        val p = HaDashboardPrefs(sp)
        p.setAskBeforeOff("switch.a", true)
        assertTrue(p.pinned.value.isEmpty())
        p.setAskBeforeOff("switch.a", false)
        assertTrue(p.askBeforeOff.value.isEmpty())
    }
}
