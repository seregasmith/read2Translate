package com.smith.read2translate.core

private const val WORD = "[\\p{L}\\p{M}\\p{N}\\p{Pc}]"
private const val JOINER = "['’\\-‐‑]"

private val wholeWord = Regex("$WORD+(?:$JOINER$WORD+)*")

fun TextRange.isValidFor(text: String): Boolean =
    start >= 0 && endExclusive > start && endExclusive <= text.length &&
        !text[start].isLowSurrogate() &&
        (endExclusive == text.length || !text[endExclusive].isLowSurrogate())

// A separately translated word cannot identify the selected occurrence if the word repeats.
fun ReadingContext.distinctTargetText(): String? {
    if (!target.isValidFor(sentence)) return null
    val term = targetText.trimWordEdges()
    val match = uniqueWholeMatch(sentence, term) ?: return null
    return term.takeIf { match.start >= target.start && match.endExclusive <= target.endExclusive }
}

fun Translation.withMatchingTarget(context: ReadingContext, termTranslation: String?): Translation {
    val sourceTerm = context.distinctTargetText() ?: return this
    val candidate = termTranslation?.trimWordEdges() ?: return this
    if (candidate.equals(sourceTerm, ignoreCase = true)) return this
    if (candidate.any(Char::isWhitespace) && candidate.equals(sentence.trimWordEdges(), ignoreCase = true) &&
        !sourceTerm.equals(context.sentence.trimWordEdges(), ignoreCase = true)
    ) return this
    val matches = wholeMatches(sentence, candidate) + inflectedMatches(sentence, candidate)
    val match = matches.distinct().take(2).singleOrNull() ?: return this
    return copy(highlights = listOf(match))
}

fun ReadingContext.sentenceWithoutTarget(): String? {
    if (!target.isValidFor(sentence)) return null
    val before = sentence.substring(0, target.start).trimEnd()
    val after = sentence.substring(target.endExclusive).trimStart()
    if (before.none(Char::isLetterOrDigit) || after.none(Char::isLetterOrDigit)) return null
    val separator = if (after.first() in ".,;:!?)]}") "" else " "
    return before + separator + after
}

fun Translation.withContextDifference(comparison: String): Translation {
    val full = wholeWord.findAll(sentence).toList()
    val shorter = wholeWord.findAll(comparison).toList()
    val difference = full.size - shorter.size
    if (difference <= 0 || shorter.size < 2) return this

    // Both sides must match in order, and only one possible span may have disappeared.
    val prefix = matchingWords(full, shorter)
    val suffix = matchingWords(full.asReversed(), shorter.asReversed())
    val earliest = shorter.size - suffix
    if (earliest != prefix || earliest !in 1 until shorter.size) return this

    val range = TextRange(full[earliest].range.first, full[earliest + difference - 1].range.last + 1)
    return copy(highlights = listOf(range))
}

private fun matchingWords(full: List<MatchResult>, shorter: List<MatchResult>): Int =
    full.zip(shorter).takeWhile { (a, b) -> a.value.equals(b.value, ignoreCase = true) }.size

private fun String.trimWordEdges(): String = trim { !it.isLetterOrDigit() && it.category != CharCategory.NON_SPACING_MARK }

private fun uniqueWholeMatch(text: String, term: String): TextRange? =
    wholeMatches(text, term).take(2).singleOrNull()

private fun wholeMatches(text: String, term: String): Sequence<TextRange> {
    if (term.isEmpty()) return emptySequence()
    val escaped = Regex.escape(term)
    val pattern = Regex("(?<!$WORD)(?<!$WORD$JOINER)$escaped(?!$WORD|$JOINER$WORD)", RegexOption.IGNORE_CASE)
    return pattern.findAll(text).map { TextRange(it.range.first, it.range.last + 1) }
}

private fun inflectedMatches(text: String, term: String): Sequence<TextRange> {
    val words = term.split(Regex("\\s+"))
    if (words.any { !wholeWord.matches(it) }) return emptySequence()

    return wholeWord.findAll(text).windowed(words.size, partialWindows = false)
        .filter { window ->
            window.zipWithNext().all { (left, right) ->
                text.substring(left.range.last + 1, right.range.first).all(Char::isWhitespace)
            } && words.zip(window).all { (word, token) ->
                word.equals(token.value, ignoreCase = true) || sameRussianWordForm(word, token.value)
            }
        }
        .map { TextRange(it.first().range.first, it.last().range.last + 1) }
}
