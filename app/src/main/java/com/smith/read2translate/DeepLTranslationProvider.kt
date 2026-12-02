package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.TranslationProvider
import com.smith.read2translate.core.withMatchingTarget
import okhttp3.Call
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

internal enum class DeepLPlan(val endpoint: String) {
    FREE("https://api-free.deepl.com/v2/translate"),
    PRO("https://api.deepl.com/v2/translate"),
}

internal class DeepLCredentials(val key: String, val plan: DeepLPlan)

internal class DeepLTranslationProvider(
    private val credentials: DeepLCredentials,
    private val calls: Call.Factory = onlineTranslationClient,
) : TranslationProvider {
    override suspend fun translate(context: ReadingContext): Translation {
        val body = JSONObject()
            .put("text", JSONArray(listOf(context.targetText, context.sentence)))
            .put("source_lang", "EN")
            .put("target_lang", "RU")
            .put("context", context.sentence)
            .toString()
            .toByteArray(Charsets.UTF_8)
        if (body.size > MAX_TRANSLATION_BODY_BYTES) throw TranslationException(TranslationProblem.REPLY)
        val request = Request.Builder()
            .url(credentials.plan.endpoint)
            .header("Authorization", "DeepL-Auth-Key ${credentials.key}")
            .post(body.toRequestBody(translationJsonType))
            .build()

        val translation = translateRequest(calls, request, ::readTranslation)
        return translation.withMatchingTarget(context, translation.target)
    }

    private fun readTranslation(response: Response): Translation {
        if (!response.isSuccessful) {
            val problem = when (response.code) {
                401, 403 -> TranslationProblem.KEY
                456 -> TranslationProblem.QUOTA
                429 -> TranslationProblem.THROTTLED
                408, in 500..599 -> TranslationProblem.SERVER
                else -> TranslationProblem.REPLY
            }
            throw TranslationException(problem)
        }

        val translations = JSONObject(response.readTranslationBody()).getJSONArray("translations")
        if (translations.length() != 2) throw TranslationException(TranslationProblem.REPLY)

        val target = translationText(translations.getJSONObject(0))
        val sentence = translationText(translations.getJSONObject(1))
        return Translation(target, sentence)
    }

    private fun translationText(entry: JSONObject): String =
        (entry.opt("text") as? String)?.takeIf { it.isNotBlank() }
            ?: throw TranslationException(TranslationProblem.REPLY)
}
