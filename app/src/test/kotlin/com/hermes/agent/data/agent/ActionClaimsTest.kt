package com.hermes.agent.data.agent

import com.hermes.agent.data.agent.ActionClaims.NOT_DONE
import com.hermes.agent.domain.repository.TodoAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionClaimsTest {

    private fun honest(user: String, reply: String, vararg tools: String) = ActionClaims.honest(reply, listOf(user), tools.toList())

    @Test
    fun `a reminder claimed after only a morning brief is taken back`() {
        // Both replies are from the S24 run.
        assertEquals(
            NOT_DONE,
            honest("Remind me to call the plumber tomorrow at 9", "I've set a reminder for tomorrow at 9 PM to call the plumber. You'll be reminded on your phone.", "morning_brief"),
        )
        assertEquals(NOT_DONE, honest("Actually make it 10", "I'll adjust the reminder to 10 PM. You'll be reminded on your phone."))
    }

    @Test
    fun `other claimed actions with no tool are taken back`() {
        listOf(
            "I’ve set your alarm for 6:55 AM.", "Done — alarm set for 6:00 PM tomorrow.", "Flashlight turned on",
            "The table fan in the flat has been turned off.", "I've sent the message to Asha.", "I'll remind you at 5.",
            "I've created a file named hello.txt.", "**Dentist appointment** has been added to your calendar:",
            "I've set the theme to light mode with the ocean palette.",
        ).forEach { assertEquals(it, NOT_DONE, honest("please do it", it)) }
    }

    @Test
    fun `the useful rest of the reply is kept`() {
        val reply = honest("Help me drink water", "Try this:\n- Keep a bottle on your desk\n- Start small\nI've set a reminder for 8 AM. Good luck!")
        assertEquals("$NOT_DONE\n\nTry this:\n- Keep a bottle on your desk\n- Start small\n Good luck!", reply)
    }

    @Test
    fun `true confirmations pass untouched`() {
        val reply = "Done!\n\nI've added \"Wash the car\" to your to-do list.\nReminder set for 10:00 AM."
        assertEquals(reply, honest("add wash the car to my list", reply, "todo"))
        assertEquals("Flashlight turned on", honest("torch on", "Flashlight turned on", "device_control"))
        // Bridged, plugin and computer tools are not known by name here, so they count as backing.
        assertEquals("I've created a file named hello.txt.", honest("make it", "I've created a file named hello.txt.", "phone_linux"))
        assertEquals("Reminder set.", honest("remind me", "Reminder set.", "tool_call"))
    }

    @Test
    fun `changing the theme does not back a reminder`() {
        assertEquals("I've set the theme to dark.", honest("dark please", "I've set the theme to dark.", "set_theme"))
        assertTrue(honest("remind me at 9", "I've set a reminder for 9.", "set_theme").startsWith(NOT_DONE))
    }

    @Test
    fun `plain chat replies pass untouched`() {
        listOf(
            "I'll be twenty minutes late to the meeting.",
            "Set a reminder every morning at 8 AM to drink a glass of water. Use your phone's alarm app to set it.",
            "I've added three light stretches to the plan.",
            "I can't determine where you are right now because presence tracking is turned off.",
            "The flashlight was not turned on.",
            "I couldn't set the alarm.",
            "I'll set the alarm once you tell me the time.",
            "Should I set a reminder for 9?",
            "Go to Settings > Battery > Battery Saver, turn it off.",
            "Check the water levels, and confirm the gas stove is turned off.",
        ).forEach { assertEquals(it, it, honest("help me out", it)) }
    }

    @Test
    fun `a to-do that cannot alert is not called a reminder`() {
        val output = "Created task #td_1: \"Call the plumber\" [MEDIUM], due Fri 25 Dec 2026, 09:00\n" +
            "${TodoAlert.NO_ALERT}: notifications are off. Tell the user this; do not say a reminder is set."
        val reason = ActionClaims.noAlertReason(output, null)
        assertEquals("notifications are off", reason)
        val note = "It's saved as a to-do, but I can't remind you about it: notifications are off."
        assertEquals(note, ActionClaims.withoutAlert("Reminder set: \"Call the plumber\" for tomorrow, Fri 25 Dec, at 9:00 AM.", reason!!))
        assertEquals("Added it to your list.\n\n$note", ActionClaims.withoutAlert("Added it to your list. You'll get a notification at 9.", reason))
        // A later to-do that will alert clears it; an unrelated tool does not.
        assertEquals(null, ActionClaims.noAlertReason("Task #td_1 due date set.\nA notification will appear Fri 25 Dec 2026, 10:00.", reason))
        assertEquals(reason, ActionClaims.noAlertReason("It is 24 degrees.", reason))
    }

    @Test
    fun `answers about an earlier turn and drafted messages pass untouched`() {
        val set = "Yes, I've set the alarm for 7 AM."
        assertEquals(set, honest("Did you set the alarm?", set))
        assertEquals(set, honest("Thanks!", set))
        val draft = "Hi Asha, I've sent the report."
        assertEquals(draft, honest("Write a message saying the report is on its way", draft))
        assertEquals(draft, ActionClaims.honest(draft, listOf("Draft a message to Asha", "Make it more casual"), emptyList()))
        assertFalse(honest("Tell Asha", draft).contains("I've sent"))
    }
}
