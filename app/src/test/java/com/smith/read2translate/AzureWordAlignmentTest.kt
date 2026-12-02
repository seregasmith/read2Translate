package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals

class AzureWordAlignmentTest {
    private val context = ReadingContext("The bank is near the bank.", TextRange(21, 25))
    private val russian = "Банк стоит около банка."

    @Test
    fun `alignment identifies the second occurrence and its inflection`() {
        assertEquals(
            listOf(TextRange(17, 22)),
            azureHighlights(context, russian, "4:7-0:3 21:24-17:21"),
        )
    }

    @Test
    fun `an omitted source word produces no highlight`() {
        assertEquals(emptyList(), azureHighlights(context, russian, "4:7-0:3"))
    }

    @Test
    fun `shared alignment cannot attribute the word to only the selection`() {
        assertEquals(emptyList(), azureHighlights(context, russian, "4:7-17:21 21:24-17:21"))
        assertEquals(emptyList(), azureHighlights(context, russian, "17:24-17:21"))
    }

    @Test
    fun `malformed alignment leaves the translation plain`() {
        assertEquals(emptyList(), azureHighlights(context, russian, "21:24-17:999"))
        assertEquals(emptyList(), azureHighlights(context, russian, "21:24-22:22"))
    }
}
