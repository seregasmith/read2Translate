package com.smith.read2translate

import com.smith.read2translate.core.PreparedTranslation
import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.TranslationProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

class TranslationFallbackTest {
    private val context = ReadingContext("We sat on the river bank.", TextRange(20, 24))
    private val onlineResult = Translation(null, "Мы сидели на берегу реки.")
    private val offlineResult = Translation(null, "Мы сидели у реки.")

    @Test
    fun `a successful online response skips the offline model`() = runBlocking {
        val result = prepareTranslationWithFallback(
            context,
            online = { provider(onlineResult) },
            offline = { error("Offline model should not load") },
            onOffline = { error("Unexpected offline status") },
        )
        assertEquals(onlineResult, result.translation)
    }

    @Test
    fun `the fallback stage does not wait for optional highlighting`() = runBlocking {
        val online = object : TranslationProvider {
            override suspend fun translate(context: ReadingContext): Translation = error("Expected staged translation")

            override suspend fun prepare(context: ReadingContext): PreparedTranslation =
                PreparedTranslation(onlineResult) { error("The sentence should be returned first") }
        }
        val result = prepareTranslationWithFallback(
            context,
            online = { online },
            offline = { error("Offline model should not load") },
            onOffline = { error("Unexpected offline status") },
        )
        assertEquals(onlineResult, result.translation)
    }

    @Test
    fun `offline translates directly when online is unavailable`() = runBlocking {
        val events = mutableListOf<String>()
        val result = prepareTranslationWithFallback(
            context,
            online = null,
            offline = { provider(offlineResult) },
            onOffline = { events += "offline" },
        )
        assertEquals(offlineResult, result.translation)
        assertEquals(listOf("offline"), events)
    }

    @Test
    fun `online request and configuration failures both use offline`() = runBlocking {
        val failures = listOf(TranslationProblem.NETWORK, TranslationProblem.QUOTA, TranslationProblem.ONLINE_SETUP)
        for (problem in failures) {
            val result = prepareTranslationWithFallback(
                context,
                online = {
                    if (problem == TranslationProblem.ONLINE_SETUP) throw TranslationException(problem)
                    failure(problem)
                },
                offline = { provider(offlineResult) },
                onOffline = {},
            )
            assertEquals(offlineResult, result.translation)
        }
    }

    @Test
    fun `a canceled request does not start fallback`() = runBlocking {
        val online = object : TranslationProvider {
            override suspend fun translate(context: ReadingContext): Translation = throw CancellationException()
        }
        assertFailsWith<CancellationException> {
            prepareTranslationWithFallback(
                context,
                online = { online },
                offline = { error("Offline model should not load after cancellation") },
                onOffline = { error("Unexpected offline status") },
            )
        }
        Unit
    }

    @Test
    fun `an online error is retained when the offline model is missing`() = runBlocking {
        val error = assertFailsWith<TranslationException> {
            prepareTranslationWithFallback(
                context,
                online = { failure(TranslationProblem.THROTTLED) },
                offline = { null },
                onOffline = { error("Unexpected offline status") },
            )
        }
        assertEquals(TranslationProblem.THROTTLED, error.problem)
    }

    @Test
    fun `direct offline use reports that the model needs a download`() = runBlocking {
        val error = assertFailsWith<TranslationException> {
            prepareTranslationWithFallback(
                context,
                online = null,
                offline = { null },
                onOffline = { error("Unexpected offline status") },
            )
        }
        assertEquals(TranslationProblem.LOCAL_MODEL_NEEDED, error.problem)
    }

    @Test
    fun `an explicitly disabled offline translator is skipped`() = runBlocking {
        val error = assertFailsWith<TranslationException> {
            prepareTranslationWithFallback(
                context,
                online = { failure(TranslationProblem.SERVER) },
                offline = null,
                onOffline = { error("Unexpected offline status") },
            )
        }
        assertEquals(TranslationProblem.SERVER, error.problem)
    }

    private fun provider(result: Translation) = object : TranslationProvider {
        override suspend fun translate(context: ReadingContext): Translation = result
    }

    private fun failure(problem: TranslationProblem) = object : TranslationProvider {
        override suspend fun translate(context: ReadingContext): Translation = throw TranslationException(problem)
    }
}
