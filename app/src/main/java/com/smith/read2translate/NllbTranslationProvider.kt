package com.smith.read2translate

import com.smith.read2translate.core.PreparedTranslation
import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.TranslationProvider
import com.smith.read2translate.core.distinctTargetText
import com.smith.read2translate.core.withMatchingTarget
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class NllbTranslationProvider(
    private val directory: File,
    private val infer: suspend (File, String) -> String = LocalTranslationRuntime::translateNllb,
) : TranslationProvider {
    override suspend fun translate(context: ReadingContext): Translation = prepare(context).complete()

    override suspend fun prepare(context: ReadingContext): PreparedTranslation {
        val result = Translation(target = null, sentence = translateText(context.sentence))
        val term = context.distinctTargetText() ?: return PreparedTranslation(result)
        if (term == context.sentence) return PreparedTranslation(result)

        return PreparedTranslation(result) {
            val candidate = try {
                translateText(term)
            } catch (_: TranslationException) {
                null
            }
            result.withMatchingTarget(context, candidate).highlights
        }
    }

    private suspend fun translateText(text: String): String = translateLocally { infer(directory, text) }
}

internal suspend fun <T> translateLocally(action: suspend () -> T): T = withContext(Dispatchers.IO) {
    try {
        action()
    } catch (error: CancellationException) {
        throw error
    } catch (_: IllegalArgumentException) {
        throw TranslationException(TranslationProblem.LOCAL_INPUT)
    } catch (_: UnsatisfiedLinkError) {
        throw TranslationException(TranslationProblem.LOCAL_MODEL)
    } catch (_: IllegalStateException) {
        throw TranslationException(TranslationProblem.LOCAL_MODEL)
    }
}
