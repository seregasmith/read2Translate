package com.smith.read2translate

import com.smith.read2translate.core.PreparedTranslation
import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TranslationProvider
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal suspend fun prepareTranslationWithFallback(
    context: ReadingContext,
    online: (suspend () -> TranslationProvider)?,
    offline: (suspend () -> TranslationProvider?)?,
    onOffline: () -> Unit,
): PreparedTranslation {
    val onlineFailure = online?.let {
        try {
            return it().prepare(context)
        } catch (error: TranslationException) {
            error
        }
    }

    currentCoroutineContext().ensureActive()
    if (offline == null) throw onlineFailure ?: TranslationException(TranslationProblem.UNAVAILABLE)

    val localProvider = offline()
        ?: throw onlineFailure ?: TranslationException(TranslationProblem.LOCAL_MODEL_NEEDED)
    currentCoroutineContext().ensureActive()
    onOffline()
    return localProvider.prepare(context)
}
