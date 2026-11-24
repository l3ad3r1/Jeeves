package com.hermes.agent.ui.voice

/**
 * What Jeeves says aloud while it works on a spoken request, so it thinks out loud like a person
 * ("Let me check your calendar.") instead of going silent or saying a canned "One moment.".
 *
 * Selective: at each tool step it gets the model's text written alongside the tool call and the
 * model's reasoning for that step, and speaks at most one short, first-person, natural line from
 * them. It never speaks third-person narration ("The user wants…"), tool or function talk, code,
 * or anything long. When nothing qualifies it falls back to a line about the tool being used.
 */
object SpokenThought {

    /** Longest line it will say: a quick aside, not a monologue. */
    const val MAX_CHARS = 90

    /**
     * The line to say for one tool step, or null to stay quiet. [content] is the text the model wrote
     * with its tool call, [reasoning] its thinking for the step, [tools] the tools it is calling,
     * [turnIndex] how many thoughts this answer has spoken already (varies the fallback wording).
     */
    fun pick(content: String, reasoning: String, tools: List<String>, turnIndex: Int = 0): String =
        fromContent(content) ?: fromReasoning(reasoning) ?: forTools(tools, turnIndex)

    /** The model's own aside to the user, used as it is when it reads like one. */
    internal fun fromContent(content: String): String? =
        firstSentence(content)?.takeIf { it.isSpokenAside() }

    /**
     * A plan sentence from the reasoning, turned to the user: "I need to check the user's calendar"
     * becomes "Let me check your calendar.".
     */
    internal fun fromReasoning(reasoning: String): String? {
        for (sentence in sentences(reasoning)) {
            val m = PLAN.find(sentence) ?: continue
            val rest = m.groupValues[2].trim().trimEnd('.', '!', ',', ';', ':')
            if (rest.isBlank()) continue
            val spoken = "Let me " + toUser(rest) + "."
            if (spoken.isSpokenAside()) return spoken
        }
        return null
    }

    /** A line about the tool itself when the model gave nothing sayable. */
    fun forTools(tools: List<String>, turnIndex: Int = 0): String {
        val name = tools.firstOrNull().orEmpty().lowercase()
        val options = TOOL_LINES.entries.firstOrNull { (key, _) -> key in name }?.value ?: GENERIC
        return options[turnIndex.mod(options.size)]
    }

    private fun String.isSpokenAside(): Boolean {
        val t = trim()
        if (t.length < 6 || t.length > MAX_CHARS) return false
        if (BANNED.containsMatchIn(t)) return false
        // First person or addressed to the user, the way a person talks while they work.
        return FIRST_PERSON.containsMatchIn(t)
    }

    /** "the user's" → "your", "the user" → "you", "them/their" left alone (ambiguous). */
    private fun toUser(s: String): String = s
        .replace(Regex("\\bthe user's\\b", RegexOption.IGNORE_CASE), "your")
        .replace(Regex("\\bthe user\\b", RegexOption.IGNORE_CASE), "you")
        .replace(Regex("\\buser's\\b", RegexOption.IGNORE_CASE), "your")

    private fun sentences(text: String): List<String> =
        text.replace(Regex("[*_`#>]"), " ").split(Regex("(?<=[.!?])\\s+|\\n+"))
            .map { it.trim() }.filter { it.isNotEmpty() }

    private fun firstSentence(text: String): String? = sentences(text).firstOrNull()

    private val FIRST_PERSON = Regex("^(let me|let's|i'll|i will|i'm|i am|okay|ok,|alright|one sec|just a|checking|looking|give me|hang on|sure)", RegexOption.IGNORE_CASE)

    /** Things a person would not say aloud: narration about "the user", tool plumbing, code. */
    private val BANNED = Regex(
        "\\bthe user\\b|\\buser's\\b|\\btool\\b|\\bfunction\\b|\\bapi\\b|\\bjson\\b|\\bschema\\b|\\bparameter|\\bargument|\\bsystem prompt\\b|[{}<>\\[\\]`]|https?://",
        RegexOption.IGNORE_CASE,
    )

    /** "I need to / I should / I'll / I will / I'm going to / I have to / Let me" + the plan. */
    private val PLAN = Regex(
        "^(i need to|i should|i'll|i will|i'm going to|i am going to|i have to|i must|let me|i want to)\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )

    private val TOOL_LINES: Map<String, List<String>> = linkedMapOf(
        "calendar" to listOf("Let me check your calendar.", "Checking your calendar."),
        "weather" to listOf("Let me check the weather.", "Checking the weather."),
        "web" to listOf("Let me look that up.", "Looking that up."),
        "search" to listOf("Let me look that up.", "Searching for that."),
        "extract" to listOf("Let me read that.", "Reading it now."),
        "home_assistant" to listOf("On it.", "Sure, one moment."),
        "ha_" to listOf("On it.", "Sure, one moment."),
        "todo" to listOf("Let me check your list.", "Checking your list."),
        "note" to listOf("Let me check your notes.", "Looking at your notes."),
        "alarm" to listOf("Setting that up.", "On it."),
        "scheduler" to listOf("Setting that up.", "Let me schedule that."),
        "memory" to listOf("Let me think back.", "Let me remember."),
        "contact" to listOf("Let me find them.", "Looking them up."),
        "phone" to listOf("On it.", "Sure."),
        "navigation" to listOf("Let me find the way.", "Checking the route."),
        "datetime" to listOf("Let me check.", "One second."),
        "calculator" to listOf("Let me work that out.", "Working it out."),
        "notification" to listOf("Let me check your notifications.", "Checking your notifications."),
    )

    private val GENERIC = listOf("Let me see.", "One moment.", "Just a second.")

    /**
     * Reserve lines, so a spoken turn is never silent for long. [acknowledgement] is said the moment
     * the user finishes (the model's first reply can take 15-20 s on the relay); [stillWorking] when
     * Jeeves has been quiet a while and is still working. Both rotate by [index] across turns.
     */
    fun acknowledgement(index: Int): String = ACKS[index.mod(ACKS.size)]

    fun stillWorking(index: Int): String = STILL_WORKING[index.mod(STILL_WORKING.size)]

    private val ACKS = listOf("Okay.", "Sure, let me see.", "Alright.", "Okay, one moment.", "Right, let me think.", "Sure.")

    private val STILL_WORKING = listOf(
        "Still on it.", "Bear with me a moment.", "Almost there.", "Just pulling that together.",
        "Nearly done.", "Thanks for waiting.",
    )
}
