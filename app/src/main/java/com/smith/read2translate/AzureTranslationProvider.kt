package com.smith.read2translate

import android.content.Context
import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.TranslationProvider
import okhttp3.Call
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal class AzureTranslationProvider(
    private val credentials: AzureCredentials,
    private val calls: Call.Factory = onlineTranslationClient,
) : TranslationProvider {
    override suspend fun translate(context: ReadingContext): Translation {
        if (context.sentence.length > 50_000) throw TranslationException(TranslationProblem.ONLINE_INPUT)
        val body = JSONArray().put(JSONObject().put("Text", context.sentence))
            .toString().toByteArray(Charsets.UTF_8)
        if (body.size > MAX_TRANSLATION_BODY_BYTES) throw TranslationException(TranslationProblem.ONLINE_INPUT)
        val request = Request.Builder()
            .url("https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&from=en&to=ru&includeAlignment=true")
            .header("Ocp-Apim-Subscription-Key", credentials.key)
            .apply {
                if (credentials.region.isNotEmpty()) header("Ocp-Apim-Subscription-Region", credentials.region)
            }
            .post(body.toRequestBody(translationJsonType))
            .build()

        return translateRequest(calls, request) { response ->
            if (!response.isSuccessful) {
                val problem = when (response.code) {
                    401 -> TranslationProblem.KEY
                    403 -> {
                        val code = runCatching {
                            JSONObject(response.readTranslationBody()).getJSONObject("error").optInt("code")
                        }.getOrNull()
                        if (code == 403001) TranslationProblem.QUOTA else TranslationProblem.KEY
                    }
                    else -> onlineTranslationError(response.code)
                }
                throw TranslationException(problem)
            }
            val entries = JSONArray(response.readTranslationBody())
            if (entries.length() != 1) throw TranslationException(TranslationProblem.REPLY)
            val replies = entries.getJSONObject(0).getJSONArray("translations")
            if (replies.length() != 1) throw TranslationException(TranslationProblem.REPLY)
            val reply = replies.getJSONObject(0)
            val sentence = (reply.opt("text") as? String)?.takeIf { it.isNotBlank() }
            if (reply.optString("to") != "ru" || sentence == null) throw TranslationException(TranslationProblem.REPLY)
            val projection = reply.optJSONObject("alignment")?.optString("proj").orEmpty()
            Translation(target = null, sentence = sentence, highlights = azureHighlights(context, sentence, projection))
        }
    }
}

internal class AzureCredentials(val key: String, val region: String)

internal class AzureCredentialStore(context: Context) {
    private val storage = EncryptedTranslationKeyStore(context, "azure_translator", "read2translate.azure")

    fun savedRegion(): String? = storage.savedSetting()

    fun load(): AzureCredentials? = storage.load()?.let { AzureCredentials(it.key, it.setting) }

    fun save(key: String, region: String) {
        require(validRegion(region))
        storage.save(key, region)
    }

    fun remove() = storage.remove()

    companion object {
        fun validRegion(region: String): Boolean =
            region.length <= 64 && region.all { it in 'a'..'z' || it in '0'..'9' }
    }
}
