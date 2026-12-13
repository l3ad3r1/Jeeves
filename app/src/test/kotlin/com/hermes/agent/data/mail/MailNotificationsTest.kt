package com.hermes.agent.data.mail

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MailNotificationsTest {

    private val store = MailNotificationStore(ApplicationProvider.getApplicationContext())
    private val samsung = "com.samsung.android.email.provider"

    @Test
    fun `samsung email notification becomes sender subject and preview`() {
        val m = MailNotificationParser.parse(samsung, "Airtel Billing", "Your bill is ready", "Your bill for Dec is Rs 599, due 15 Dec", 1_000)
        assertNotNull(m)
        assertEquals("Samsung Email", m!!.source)
        assertEquals("Airtel Billing", m.sender)
        assertEquals("Your bill is ready", m.subject)
        assertEquals("Your bill for Dec is Rs 599, due 15 Dec", m.preview)
    }

    @Test
    fun `other apps are ignored`() {
        assertNull(MailNotificationParser.parse("com.whatsapp", "Amma", "hello", null, 1))
        assertNull(MailNotificationParser.parse(null, "x", "y", null, 1))
    }

    @Test
    fun `group summaries ongoing and empty notifications are ignored`() {
        assertNull(MailNotificationParser.parse(samsung, "3 new emails", "x", null, 1, isGroupSummary = true))
        assertNull(MailNotificationParser.parse(samsung, "Syncing", "x", null, 1, isOngoing = true))
        assertNull(MailNotificationParser.parse(samsung, "", "", null, 1))
    }

    @Test
    fun `preview equal to subject is dropped`() {
        val m = MailNotificationParser.parse("com.google.android.gm", "Bank", "Statement", "Statement", 1)
        assertEquals("", m!!.preview)
    }

    @Test
    fun `capture is off by default and store is empty`() {
        assertFalse(store.captureEnabled)
        assertTrue(store.recent().isEmpty())
    }

    @Test
    fun `recent returns newest first and deduplicates`() {
        val a = MailNotification("Samsung Email", "A", "one", "", 1_000)
        val b = MailNotification("Samsung Email", "B", "two", "", 2_000)
        store.add(a); store.add(b); store.add(a)
        val r = store.recent()
        assertEquals(listOf("two", "one"), r.map { it.subject })
        assertEquals(2, store.count())
    }

    @Test
    fun `store is bounded and clear empties it`() {
        repeat(MailNotificationStore.MAX_ENTRIES + 5) { i ->
            store.add(MailNotification("Gmail", "s$i", "sub$i", "", i.toLong()))
        }
        assertEquals(MailNotificationStore.MAX_ENTRIES, store.count())
        store.clear()
        assertEquals(0, store.count())
    }
}
