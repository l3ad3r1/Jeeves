package com.hermes.agent.data.agent

import com.hermes.agent.domain.repository.TodoAlert

/**
 * Catches a reply that says something was done when no tool that could have done it succeeded.
 *
 * On the S24 the on-device model answered "Remind me to call the plumber tomorrow at 9" by running
 * `morning_brief` and then saying "I've set a reminder for tomorrow at 9 PM". Nothing was set.
 *
 * It errs towards letting a reply through: English only, only claims about things outside the chat
 * (reminders, files, devices, sent messages), and any successful tool not known to be read-only counts
 * as backing. So a wrong write tool behind a claim is not caught here.
 */
internal object ActionClaims {

    /** [reply] unchanged, or with its unbacked claims replaced by [NOT_DONE]. */
    fun honest(reply: String, userMessages: List<String>, succeededTools: Collection<String>): String {
        val asked = userMessages.lastOrNull()?.trim().orEmpty()
        // "Did you set it?" and "thanks" are answered from an earlier turn, and a drafted message may
        // say "I've sent the file" in the user's voice, also when the next message only restyles it.
        if (LOOKS_BACK.containsMatchIn(asked) || userMessages.takeLast(2).any(DRAFTING::containsMatchIn)) return reply
        val acted = succeededTools.filterNot { it in READ_ONLY }
        val claims = reply.split(SENTENCE).filter { sentence ->
            isClaim(sentence) && acted.none { it != "set_theme" || sentence.contains("theme", ignoreCase = true) }
        }
        if (claims.isEmpty()) return reply
        // Cut out of the original text, so a list in the rest keeps its lines.
        val rest = claims.fold(reply) { text, claim -> text.replace(claim, "") }.replace(Regex(" {2,}"), " ").trim()
        return if (rest.any(Char::isLetterOrDigit)) "$NOT_DONE\n\n$rest" else NOT_DONE
    }

    /** The reason in a to-do result that no alert will come; [previous] when the result is about something else. */
    fun noAlertReason(output: String, previous: String?): String? = when {
        TodoAlert.NO_ALERT in output -> output.substringAfter(TodoAlert.NO_ALERT + ": ").substringBefore(". Tell the user")
        "A notification will appear" in output -> null
        else -> previous
    }

    /** Title of the to-do a `todo` result says was saved without a due time; null when it had one; [previous] for any other result. */
    fun noTimeTitle(output: String, previous: String?): String? = when {
        TodoAlert.NO_DUE in output -> TITLE_IN_RESULT.find(output)?.groupValues?.get(1) ?: ""
        "A notification will appear" in output || TodoAlert.NO_ALERT in output -> null
        else -> previous
    }

    /** Whether [message] gave a time or asked to be reminded, so a to-do without a due time is not what they wanted. */
    fun askedForTime(message: String): Boolean =
        REMIND_ME.containsMatchIn(message) || com.hermes.agent.data.tools.NaturalTime.find(message) != null

    fun noTimeReply(title: String): String =
        (if (title.isBlank()) "I saved that as a to-do" else "I saved \u201c$title\u201d as a to-do") +
            ", but without a time, so nothing will alert you. Tell me when it is due and I'll set it."

    private val TITLE_IN_RESULT = Regex("""Created task #\S+: "([^"]*)"""")
    private val REMIND_ME = Regex("""\bremind(?:er)?\b""", RegexOption.IGNORE_CASE)

    /** [reply] without its promises of a reminder, plus the reason none will come. */
    fun withoutAlert(reply: String, reason: String): String {
        val promises = reply.split(SENTENCE).filter { isClaim(it) && REMINDER.containsMatchIn(it) }
        val rest = promises.fold(reply) { text, promise -> text.replace(promise, "") }.trim()
        return "$rest\n\nIt's saved as a to-do, but I can't remind you about it: $reason.".trim()
    }

    private fun isClaim(sentence: String): Boolean {
        val s = sentence.replace('’', '\'').replace(QUOTED, "").trim()
        if (s.endsWith("?")) return false
        return DONE.any { it.containsMatchIn(s) } || (PROMISED.any { it.containsMatchIn(s) } && !CONDITION.containsMatchIn(s))
    }

    const val NOT_DONE = "I haven't done that. Nothing was set, changed or sent just now, because the tool for it " +
        "didn't run. Please ask me again, or do it yourself if it's important."

    private const val THING = "(?:reminders?|alarms?|timers?|calendar|appointments?|to-?do|files?|theme|volume|brightness)"
    private const val ADVERB = "(?:(?:now|just|also|already|successfully)\\s+)*"
    private fun re(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    private val DONE = listOf(
        re("\\bI(?:'ve| have) $ADVERB(?:set|scheduled|rescheduled|created|added|updated|changed|moved|adjusted|cancell?ed|deleted|removed|saved)\\b.*\\b$THING\\b"),
        re("\\bI(?:'ve| have) $ADVERB(?:sent|emailed|texted|locked|unlocked)\\b"),
        re("\\bI(?:'ve| have) $ADVERB(?:turned|switched)\\b.*\\b(?:on|off)\\b"),
        re("\\b$THING\\b.*\\b(?:has|have) been (?:set|scheduled|rescheduled|created|added|updated|changed|moved|cancell?ed|deleted|removed|saved)\\b"),
        re("\\b(?:has|have) been (?:turned|switched) (?:on|off)\\b"),
        re("^(?:done\\W+)?(?:your |the )?(?:reminder|alarm|timer)(?: is| was)?(?: now)? set\\b"),
        re("^(?:the )?(?:flashlight|torch|lights?|fan) (?:is |are )?(?:now )?turned (?:on|off)\\b"),
    )

    /** Nothing runs after the reply, so a promise to act is as empty as a claim to have acted. */
    private val PROMISED = listOf(
        re("\\bI(?:'ll| will) $ADVERB(?:set|schedule|reschedule|create|add|update|change|move|adjust|cancel|delete|remove|save)\\b.*\\b$THING\\b"),
        re("\\bI(?:'ll| will) $ADVERB(?:remind you|notify you|(?:turn|switch) (?:on|off)|send)\\b"),
        re("\\byou(?:'ll| will) (?:be reminded|be notified|(?:get|receive) an? (?:reminder|notification|alert))\\b"),
    )
    private val REMINDER = re("remind|alarm|notif|alert")
    private val CONDITION = re("\\b(?:if|once|when|after|until|unless|before)\\b")

    private val LOOKS_BACK = re("^(?:thanks|thank you|did|have|has|is|are|was|were|what|when|which|why|how)\\b")
    private val DRAFTING = re("\\b(?:write|draft|compose|rewrite|reword|translate|proofread|story|poem)\\b")
    private val QUOTED = Regex("\"[^\"]*\"|“[^”]*”")
    private val SENTENCE = Regex("(?<=[.!?])\\s+(?=[^a-z])|\\n+")

    /** Tools that cannot have done any of the things above. A tool missing here counts as able to. */
    private val READ_ONLY = setOf(
        "agenda", "app_analyze_screen", "calculator", "clarify", "contact_lookup", "contacts_get", "contacts_search",
        "file_list", "file_read", "get_current_datetime", "get_weather", "home_status", "morning_brief", "presence",
        "read_file", "read_notifications", "read_recent_mail", "search_conversations", "search_files", "search_notes",
        "session_search", "swarm_status", "tool_describe", "tool_search", "transcribe_audio", "usage_insights",
        "vision_analyze", "weather_get", "web_fetch", "web_search",
    )
}
