package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.TranslationProvider
import com.smith.read2translate.core.isValidFor
import java.io.File

internal class OpusTranslationProvider(
    private val directory: File,
    private val infer: suspend (File, String, TextRange?) -> AlignedSentence = LocalTranslationRuntime::translateOpus,
) : TranslationProvider {
    override suspend fun translate(context: ReadingContext): Translation = translateLocally {
        val target = context.target.takeIf { it.isValidFor(context.sentence) }?.let {
            val words = wordPattern.findAll(context.targetText).toList()
            if (words.isEmpty()) null else TextRange(
                context.target.start + words.first().range.first,
                context.target.start + words.last().range.last + 1,
            )
        }
        val result = infer(directory, context.sentence, target)
        Translation(target = null, sentence = result.text, highlights = result.wholeWordHighlights())
    }
}

private val wordPattern = Regex("""[\p{L}\p{M}\p{N}]+(?:[-‑’'][\p{L}\p{M}\p{N}]+)*""")

// The native offsets refer to UTF-8 bytes. The popup uses UTF-16 offsets.
internal class AlignedSentence(val text: String, private val pieces: IntArray) {
    fun wholeWordHighlights(): List<TextRange> {
        if (pieces.isEmpty()) return emptyList()
        val coverage = BooleanArray(text.toByteArray(Charsets.UTF_8).size)
        for (index in pieces.indices step 2) {
            val start = pieces[index]
            val end = pieces[index + 1]
            if (end == 0) break
            if (start !in 0 until end || end > coverage.size) return emptyList()
            coverage.fill(true, start, end)
        }
        val words = wordPattern.findAll(text).filter { word ->
            val start = text.utf8Offset(word.range.first)
            val end = text.utf8Offset(word.range.last + 1)
            (start until end).all { coverage[it] }
        }.toList()
        if (words.isEmpty()) return emptyList()
        if (words.zipWithNext().any { (left, right) ->
                text.substring(left.range.last + 1, right.range.first).any { !it.isWhitespace() }
            }) return emptyList()
        return listOf(TextRange(words.first().range.first, words.last().range.last + 1))
    }
}
