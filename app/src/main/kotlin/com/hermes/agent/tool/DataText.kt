package com.hermes.agent.tool

/**
 * Someone else's text (a calendar title, a mail subject, a device name, a stored fact) as one safe line for a data fence:
 * no line breaks, control or direction characters, no angle brackets that could close the fence, and at most [max] long.
 */
internal fun dataText(text: String, max: Int): String {
    val flat = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        when {
            cp == '<'.code -> flat.append('\u2039')
            cp == '>'.code -> flat.append('\u203A')
            cp == 0x200C || cp == 0x200D -> flat.appendCodePoint(cp) // joiners: Indic scripts and emoji need them
            Character.isISOControl(cp) || Character.isWhitespace(cp) || Character.isSpaceChar(cp) ||
                Character.getType(cp) == Character.FORMAT.toInt() -> flat.append(' ')
            else -> flat.appendCodePoint(cp)
        }
    }
    val line = flat.toString().replace(Regex(" {2,}"), " ").trim()
    if (line.length <= max) return line
    return line.take(if (line[max - 1].isHighSurrogate()) max - 1 else max)
}
