package com.smith.read2translate.core

import java.text.BreakIterator
import java.util.Locale

data class RecognizedWord(val text: String, val bounds: PixelRect?)
data class RecognizedLine(val words: List<RecognizedWord>)
data class RecognizedBlock(val lines: List<RecognizedLine>)

data class TextRange(val start: Int, val endExclusive: Int)

data class ReadingContext(val sentence: String, val target: TextRange) {
    val targetText: String get() = sentence.substring(target.start, target.endExclusive)
}

sealed interface TextSelection {
    data class Found(val context: ReadingContext) : TextSelection
    data object NoText : TextSelection
    data object Ambiguous : TextSelection
}

fun resolveSelection(blocks: List<RecognizedBlock>, selection: PixelRect): TextSelection {
    var matchedBlock: RecognizedBlock? = null
    var matchedIndices = emptyList<Int>()
    for (block in blocks) {
        val indices = block.lines.flatMap { it.words }.mapIndexedNotNull { index, word ->
            index.takeIf { word.bounds?.let { coversHalf(it, selection) } == true }
        }
        if (indices.isEmpty()) continue
        if (matchedBlock != null || indices.last() - indices.first() + 1 != indices.size) {
            return TextSelection.Ambiguous
        }
        matchedBlock = block
        matchedIndices = indices
    }
    val block = matchedBlock ?: return TextSelection.NoText
    val (paragraph, wordRanges) = writeParagraph(block)
    val target = TextRange(
        wordRanges[matchedIndices.first()].start,
        wordRanges[matchedIndices.last()].endExclusive,
    )
    if (paragraph.substring(target.start, target.endExclusive).none(Char::isLetterOrDigit)) {
        return TextSelection.NoText
    }
    return sentenceFor(paragraph, target)?.let { TextSelection.Found(it) } ?: TextSelection.Ambiguous
}

private fun coversHalf(word: PixelRect, selection: PixelRect): Boolean {
    if (word.width <= 0 || word.height <= 0) return false
    val width = (minOf(word.right, selection.right) - maxOf(word.left, selection.left)).coerceAtLeast(0)
    val height = (minOf(word.bottom, selection.bottom) - maxOf(word.top, selection.top)).coerceAtLeast(0)
    val wordArea = word.width.toLong() * word.height
    return width.toLong() * height >= (wordArea + 1) / 2
}

private fun writeParagraph(block: RecognizedBlock): Pair<String, List<TextRange>> {
    val paragraph = StringBuilder()
    val ranges = mutableListOf<TextRange>()
    var previous = ""
    for (line in block.lines) {
        line.words.forEachIndexed { index, word ->
            val text = word.text.replace("\u00AD", "")
            val first = text.firstOrNull()
            val wrapsAfterHyphen = index == 0 && (previous.endsWith('-') || previous.endsWith('\u00AD'))
            val joinsPrevious = first != null && first in ".,;:!?%)]}’-"
            val followsOpening = previous.lastOrNull()?.let { it in "([{‘“" } == true
            if (paragraph.isNotEmpty() && !wrapsAfterHyphen && !joinsPrevious && !followsOpening) {
                paragraph.append(' ')
            }
            val start = paragraph.length
            paragraph.append(text)
            ranges.add(TextRange(start, paragraph.length))
            previous = word.text
        }
    }
    return paragraph.toString() to ranges
}

private val titles = setOf("mr.", "mrs.", "ms.", "dr.", "prof.", "st.", "rev.", "sr.", "jr.")

private fun sentenceFor(paragraph: String, target: TextRange): ReadingContext? {
    val sentences = BreakIterator.getSentenceInstance(Locale.ENGLISH).apply { setText(paragraph) }
    var start = sentences.first()
    var end = sentences.next()
    while (end != BreakIterator.DONE) {
        if (end < paragraph.length) {
            val lastWord = paragraph.substring(start, end).trimEnd().substringAfterLast(' ')
            if (lastWord.lowercase(Locale.ENGLISH) in titles) {
                end = sentences.next()
                continue
            }
        }
        if (target.start in start until end && target.endExclusive <= end) {
            return ReadingContext(
                paragraph.substring(start, end).trimEnd(),
                TextRange(target.start - start, target.endExclusive - start),
            )
        }
        start = end
        end = sentences.next()
    }
    return null
}
