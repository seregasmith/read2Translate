package com.smith.read2translate.core

data class Translation(
    val target: String?,
    val sentence: String,
    val highlights: List<TextRange> = emptyList(),
)

class PreparedTranslation(
    val translation: Translation,
    val findHighlights: (suspend () -> List<TextRange>)? = null,
) {
    suspend fun complete(): Translation =
        findHighlights?.let { translation.copy(highlights = it()) } ?: translation
}

interface TranslationProvider {
    suspend fun translate(context: ReadingContext): Translation

    suspend fun prepare(context: ReadingContext): PreparedTranslation =
        PreparedTranslation(translate(context))
}
