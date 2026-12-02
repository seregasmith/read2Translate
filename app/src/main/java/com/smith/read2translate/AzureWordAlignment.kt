package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import com.smith.read2translate.core.isValidFor

private val projectionEntry = Regex("([0-9]+):([0-9]+)-([0-9]+):([0-9]+)")
private val projectionSeparator = Regex("\\s+")

internal fun azureHighlights(context: ReadingContext, translated: String, projection: String): List<TextRange> {
    if (projection.isBlank()) return emptyList()
    // Skip offsets whose interpretation could differ between UTF-16 and code points.
    if (context.sentence.any(Char::isSurrogate) || translated.any(Char::isSurrogate)) return emptyList()

    val selected = mutableListOf<TextRange>()
    val others = mutableListOf<TextRange>()
    for (entry in projection.trim().split(projectionSeparator)) {
        val fields = projectionEntry.matchEntire(entry)?.groupValues ?: return emptyList()
        val source = projectedRange(fields[1], fields[2], context.sentence) ?: return emptyList()
        val target = projectedRange(fields[3], fields[4], translated) ?: return emptyList()
        if (source.start >= context.target.start && source.endExclusive <= context.target.endExclusive) {
            selected += target
        } else {
            others += target
        }
    }
    return selected.distinct().sortedBy { it.start }.filter { range ->
        translated.substring(range.start, range.endExclusive).any(Char::isLetterOrDigit) &&
            others.none { range.start < it.endExclusive && it.start < range.endExclusive }
    }
}

private fun projectedRange(start: String, endInclusive: String, text: String): TextRange? {
    val first = start.toIntOrNull() ?: return null
    val last = endInclusive.toIntOrNull() ?: return null
    if (last !in first until text.length) return null
    return TextRange(first, last + 1).takeIf { it.isValidFor(text) }
}
