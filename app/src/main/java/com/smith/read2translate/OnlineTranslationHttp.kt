package com.smith.read2translate

import com.smith.read2translate.core.Translation
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException

internal enum class TranslationProblem {
    KEY, QUOTA, THROTTLED, NETWORK, SERVER, REPLY, ONLINE_INPUT,
    ONLINE_SETUP, ONLINE_STORAGE, LOCAL_MODEL_NEEDED, LOCAL_STORAGE, LOCAL_MODEL, LOCAL_INPUT, UNAVAILABLE,
}

internal class TranslationException(val problem: TranslationProblem) : IOException()

internal const val MAX_TRANSLATION_BODY_BYTES = 128 * 1024
internal val translationJsonType = "application/json; charset=utf-8".toMediaType()

internal val onlineTranslationClient = OkHttpClient.Builder()
    .callTimeout(15, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .build()

internal suspend fun translateRequest(
    calls: Call.Factory,
    request: Request,
    parse: (Response) -> Translation,
): Translation = suspendCancellableCoroutine { continuation ->
    val call = calls.newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(TranslationException(TranslationProblem.NETWORK))
        }

        override fun onResponse(call: Call, response: Response) {
            try {
                continuation.resume(response.use(parse))
            } catch (error: TranslationException) {
                continuation.resumeWithException(error)
            } catch (_: JSONException) {
                continuation.resumeWithException(TranslationException(TranslationProblem.REPLY))
            } catch (_: IOException) {
                continuation.resumeWithException(TranslationException(TranslationProblem.NETWORK))
            }
        }
    })
}

internal fun Response.readTranslationBody(): String {
    val source = body.source()
    if (source.request(MAX_TRANSLATION_BODY_BYTES + 1L)) throw TranslationException(TranslationProblem.REPLY)
    return source.readUtf8()
}

internal fun onlineTranslationError(status: Int): TranslationProblem = when (status) {
    429 -> TranslationProblem.THROTTLED
    408, in 500..599 -> TranslationProblem.SERVER
    else -> TranslationProblem.REPLY
}
