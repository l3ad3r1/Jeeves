package com.hermes.agent.ui.share

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareTargetActivityTest {
    @Test
    fun `each share button puts its verb in front of the text`() {
        assertEquals("Summarize:\nhello", ShareTargetActivity.promptFor("summarize", "hello"))
        assertEquals("Remind me:\nhello", ShareTargetActivity.promptFor("remind_me", "hello"))
        assertEquals("hello", ShareTargetActivity.promptFor("something_else", "hello"))
    }
}
