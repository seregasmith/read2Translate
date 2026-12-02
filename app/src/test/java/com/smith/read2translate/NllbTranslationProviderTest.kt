package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import com.smith.read2translate.core.Translation
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class NllbTranslationProviderTest {
    private val context = ReadingContext("We crossed the bridge.", TextRange(15, 21))
    private val russian = "Мы перешли мост."

    @Test
    fun `sentence is available before the offline word lookup`() = runBlocking {
        val inputs = mutableListOf<String>()
        val provider = NllbTranslationProvider(File("test-model")) { _, text ->
            inputs += text
            when (text) {
                context.sentence -> russian
                "bridge" -> "мост"
                else -> error("Unexpected text")
            }
        }

        val prepared = provider.prepare(context)
        assertEquals(Translation(null, russian), prepared.translation)
        assertEquals(listOf(context.sentence), inputs)
        assertEquals(listOf(TextRange(11, 15)), prepared.complete().highlights)
        assertEquals(listOf(context.sentence, "bridge"), inputs)
    }

    @Test
    fun `canceling the word lookup leaves no late highlight`() = runBlocking {
        val wordStarted = CompletableDeferred<Unit>()
        val provider = NllbTranslationProvider(File("test-model")) { _, text ->
            if (text == context.sentence) {
                russian
            } else {
                wordStarted.complete(Unit)
                awaitCancellation()
            }
        }
        val prepared = provider.prepare(context)
        val findHighlights = assertNotNull(prepared.findHighlights)
        val tagged = CompletableDeferred<List<TextRange>>()
        val job = launch { tagged.complete(findHighlights()) }
        try {
            withTimeout(5_000) { wordStarted.await() }
        } finally {
            job.cancelAndJoin()
        }
        assertTrue(job.isCancelled)
        assertTrue(!tagged.isCompleted)
    }

    @Test
    fun `an offline word lookup error keeps the sentence`() = runBlocking {
        val provider = NllbTranslationProvider(File("test-model")) { _, text ->
            if (text == context.sentence) russian else error("Optional lookup failed")
        }
        val prepared = provider.prepare(context)
        assertEquals(prepared.translation, prepared.complete())
    }
}
