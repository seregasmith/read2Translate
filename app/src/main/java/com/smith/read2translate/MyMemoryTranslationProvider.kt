package com.smith.read2translate

import com.smith.read2translate.core.PreparedTranslation
import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.TranslationProvider
import com.smith.read2translate.core.distinctTargetText
import com.smith.read2translate.core.sentenceWithoutTarget
import com.smith.read2translate.core.withContextDifference
import com.smith.read2translate.core.withMatchingTarget
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject

internal class MyMemoryTranslationProvider(
    private val calls: Call.Factory = onlineTranslationClient,
) : TranslationProvider {
    override suspend fun translate(context: ReadingContext): Translation = prepare(context).complete()

    override suspend fun prepare(context: ReadingContext): PreparedTranslation {
        val result = translateText(context.sentence)
        val term = context.distinctTargetText() ?: return PreparedTranslation(result)
        if (term == context.sentence) return PreparedTranslation(result)

        return PreparedTranslation(result) {
            withTimeoutOrNull(2_500) {
                try {
                    val match = result.withMatchingTarget(context, translateText(term).sentence)
                    if (match.highlights.isNotEmpty()) return@withTimeoutOrNull match.highlights
                    val comparison = context.sentenceWithoutTarget() ?: return@withTimeoutOrNull emptyList()
                    result.withContextDifference(translateText(comparison).sentence).highlights
                } catch (_: TranslationException) {
                    emptyList()
                }
            }.orEmpty()
        }
    }

    private suspend fun translateText(text: String): Translation {
        if (text.toByteArray(Charsets.UTF_8).size > 500) {
            throw TranslationException(TranslationProblem.ONLINE_INPUT)
        }
        val url = "https://api.mymemory.translated.net/get".toHttpUrl().newBuilder()
            .addQueryParameter("q", text)
            .addQueryParameter("langpair", "en|ru")
            .build()
        return translateRequest(calls, Request.Builder().url(url).build()) { response ->
            if (!response.isSuccessful) throw TranslationException(myMemoryError(response.code))
            val body = JSONObject(response.readTranslationBody())
            val status = body.optInt("responseStatus")
            if (status != 200) throw TranslationException(myMemoryError(status))
            val sentence = (body.getJSONObject("responseData").opt("translatedText") as? String)
                ?.takeIf { it.isNotBlank() }
                ?: throw TranslationException(TranslationProblem.REPLY)
            Translation(target = null, sentence = sentence)
        }
    }

    private fun myMemoryError(status: Int): TranslationProblem =
        if (status == 429) TranslationProblem.QUOTA else onlineTranslationError(status)
}
