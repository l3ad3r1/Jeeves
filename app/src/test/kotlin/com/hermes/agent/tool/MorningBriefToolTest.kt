package com.hermes.agent.tool

import com.hermes.agent.data.life.LifeApi
import com.hermes.agent.data.mail.MailNotification
import com.hermes.agent.data.swarm.SwarmApi
import com.hermes.agent.data.swarm.SwarmReply
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MorningBriefToolTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 12, 7, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun at(day: Int, h: Int) = ZonedDateTime.of(2026, 12, day, h, 0, 0, 0, zone).toInstant().toEpochMilli()

    private class Cal(val items: List<AgendaItem>?, val boom: Boolean = false) : AgendaSource {
        override suspend fun events(fromMs: Long, toMs: Long): List<AgendaItem>? {
            if (boom) error("provider crashed"); return items?.filter { it.startMs in fromMs until toMs || it.endMs > fromMs && it.startMs < toMs }
        }
    }
    private class Mail(val on: Boolean = true, val items: List<MailNotification> = emptyList()) : BriefMail {
        override fun enabled() = on; override fun recent(limit: Int) = items
    }
    private class Life(val reply: SwarmReply, val configured: Boolean = true) : LifeApi {
        override fun configured() = configured
        override suspend fun get(path: String) = reply; override suspend fun post(path: String, jsonBody: String) = reply
    }
    private class Swarm(val reply: SwarmReply, val configured: Boolean = true) : SwarmApi {
        override fun configured() = configured
        override suspend fun get(path: String) = reply; override suspend fun post(path: String, jsonBody: String) = reply
    }

    private fun mail(sender: String, subject: String) = MailNotification("Samsung Mail", sender, subject, "", now - 3_600_000)
    private fun tool(cal: AgendaSource, m: BriefMail, life: LifeApi, swarm: SwarmApi, home: HomeLine = HomeLine { "All fine: nothing open, unlocked or unavailable. 2 lights and 1 switches on." }) =
        MorningBriefTool(cal, m, life, swarm, home).also { it.clock = { now }; it.zone = zone }
    private val okLife = Life(SwarmReply(200, """{"count":2}"""))
    private val okSwarm = Swarm(SwarmReply(200, """{"active_runs":[],"latest_run":null}"""))

    @Test
    fun `gathers all four sections and separates people from automated mail`() = runTest {
        val t = tool(
            Cal(listOf(AgendaItem("Standup", at(12, 9), at(12, 10), false, null))),
            Mail(items = listOf(mail("Priya Nair", "Quote for Palasa"), mail("Medium Daily Digest", "Your SaaS Will Be Dead"), mail("noreply@ahrefs.com", "Slow page"))),
            okLife, okSwarm,
        )
        val out = t.execute(emptyMap()).output
        assertTrue(out.startsWith(MorningBriefTool.FENCE_OPEN) && out.endsWith(MorningBriefTool.FENCE_CLOSE))
        assertTrue(out.contains("Saturday 12 December"))
        assertTrue(out.contains("09:00-10:00 Standup"))
        assertTrue(out.contains("3 new: 1 from people, 2 automated"))
        assertTrue(out.contains("- Priya Nair: Quote for Palasa"))
        assertFalse(out.contains("- Medium Daily Digest"))
        assertTrue(out.contains("2 fact(s) waiting for your approval"))
        assertTrue(out.contains("No run is active."))
    }

    @Test
    fun `empty days point to the next event`() = runTest {
        val out = tool(Cal(listOf(AgendaItem("Sales meeting", at(14, 11), at(14, 12), false, null))), Mail(), okLife, okSwarm).execute(emptyMap()).output
        assertTrue(out.contains("Nothing today or tomorrow. Next:"))
        assertTrue(out.contains("Sales meeting"))
        val none = tool(Cal(emptyList()), Mail(), okLife, okSwarm).execute(emptyMap()).output
        assertTrue(none.contains("Nothing in the next 7 days either."))
    }

    @Test
    fun `a failing section is reported and the others still arrive`() = runTest {
        val out = tool(Cal(null, boom = true), Mail(on = false), Life(SwarmReply(-1, "no route")), Swarm(SwarmReply(401, "")))
            .execute(emptyMap()).output
        assertTrue(out.contains("Calendar unavailable"))
        assertTrue(out.contains("Mail capture is off"))
        assertTrue(out.contains("Life memory unavailable (-1)"))
        assertTrue(out.contains("Swarm unavailable (401)"))
        val denied = tool(Cal(null), Mail(), Life(SwarmReply(200, "{}"), configured = false), Swarm(SwarmReply(200, "{}"), configured = false)).execute(emptyMap()).output
        assertTrue(denied.contains("Calendar access is not granted"))
        assertTrue(denied.contains("Life memory is not set up.") && denied.contains("Swarm is not set up."))
    }

    @Test
    fun `only names that look like people count as people`() {
        for (n in listOf("Priya Nair", "Arush K. Menon", "Sharon Jacob")) assertTrue(n, MorningBriefTool.looksLikePerson(n))
        for (n in listOf("Zoom", "hirist.com", "BOBCAR", "Google Security", "Medium Daily Digest", "Amazon Pay", "noreply@x.com", ""))
            assertFalse(n, MorningBriefTool.looksLikePerson(n))
        assertTrue(MorningBriefTool.isAutomated(mail("Zoom", "Quarterly notice")))
        assertFalse(MorningBriefTool.isAutomated(mail("Priya Nair", "Quote for Palasa")))
    }

    @Test
    fun `home line is in the brief and an unreachable home does not blank it`() = runTest {
        val ok = tool(Cal(emptyList()), Mail(), okLife, okSwarm).execute(emptyMap()).output
        assertTrue(ok.contains("HOME\nAll fine"))
        val down = tool(Cal(emptyList()), Mail(), okLife, okSwarm, HomeLine { null }).execute(emptyMap()).output
        assertTrue(down.contains("Home Assistant is not reachable") && down.contains("SWARM") && down.contains("CALENDAR"))
        val boom = tool(Cal(emptyList()), Mail(), okLife, okSwarm, HomeLine { error("x") }).execute(emptyMap()).output
        assertTrue(boom.contains("Home check failed") && boom.contains("SWARM"))
    }

    @Test
    fun `plain text drops the fence lines for the notification`() = runTest {
        val out = tool(Cal(emptyList()), Mail(), okLife, okSwarm).execute(emptyMap()).output
        val plain = MorningBriefTool.plainText(out)
        assertFalse(plain.contains("brief_data"))
        assertTrue(plain.startsWith("Morning brief for Saturday 12 December."))
        assertTrue(plain.contains("CALENDAR") && plain.contains("SWARM"))
    }

    @Test
    fun `old mail is left out and the tool never asks to confirm`() = runTest {
        val old = MailNotification("Samsung Mail", "Priya Nair", "Old thing", "", now - 30 * 3_600_000L)
        val out = tool(Cal(emptyList()), Mail(items = listOf(old)), okLife, okSwarm)
        assertTrue(out.execute(emptyMap()).output.contains("No new mail notifications."))
        assertFalse(out.descriptor.requiresConfirmation)
    }
}
