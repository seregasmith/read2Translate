package com.smith.read2translate.core

data class AnkiSentenceCard(val front: String, val back: String)

fun ankiSentenceCard(context: ReadingContext, translation: Translation): AnkiSentenceCard =
    AnkiSentenceCard(
        front = highlightedHtml(context.sentence, listOf(context.target)),
        back = highlightedHtml(translation.sentence, translation.highlights),
    )

private fun highlightedHtml(text: String, highlights: List<TextRange>): String = buildString {
    val ranges = mutableListOf<TextRange>()
    for (range in highlights.filter { it.isValidFor(text) }.sortedBy { it.start }) {
        val previous = ranges.lastOrNull()
        if (previous != null && previous.endExclusive >= range.start) {
            ranges[ranges.lastIndex] = TextRange(previous.start, maxOf(previous.endExclusive, range.endExclusive))
        } else {
            ranges.add(range)
        }
    }

    var start = 0
    for (range in ranges) {
        appendEscaped(text, start, range.start)
        append("<b>")
        appendEscaped(text, range.start, range.endExclusive)
        append("</b>")
        start = range.endExclusive
    }
    appendEscaped(text, start, text.length)
}

private fun StringBuilder.appendEscaped(text: String, start: Int, end: Int) {
    for (index in start until end) {
        when (val character = text[index]) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '[' -> append("&#91;")
            ']' -> append("&#93;")
            '\n' -> append("<br>")
            '\u0000', '\u001f' -> append(' ')
            else -> append(character)
        }
    }
}
