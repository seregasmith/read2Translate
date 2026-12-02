package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import com.smith.read2translate.core.Translation
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject

class DeepLTranslationProviderTest {
    private val context = ReadingContext("We sat on the river bank.", TextRange(20, 24))
    private val credentials = DeepLCredentials("test-key", DeepLPlan.FREE)

    @Test
    fun `one request sends the selected text and its sentence as context`() = runBlocking {
        val observed = CompletableDeferred<Request>()
        val provider = provider { chain ->
            observed.complete(chain.request())
            answer(chain, 200, """{"translations":[{"text":"берег"},{"text":"Мы сидели на берегу реки."}]}""")
        }
        assertEquals(Translation("берег", "Мы сидели на берегу реки.", listOf(TextRange(13, 19))), provider.translate(context))

        val request = observed.await()
        assertEquals("https://api-free.deepl.com/v2/translate", request.url.toString())
        assertEquals("POST", request.method)
        assertEquals("DeepL-Auth-Key test-key", request.header("Authorization"))
        val body = Buffer()
        checkNotNull(request.body).writeTo(body)
        val json = JSONObject(body.readUtf8())
        assertEquals(setOf("text", "context", "source_lang", "target_lang"), json.keys().asSequence().toSet())
        assertEquals("EN", json.getString("source_lang"))
        assertEquals("RU", json.getString("target_lang"))
        assertEquals("We sat on the river bank.", json.getString("context"))
        val text = json.getJSONArray("text")
        assertEquals(2, text.length())
        assertEquals("bank", text.getString(0))
        assertEquals("We sat on the river bank.", text.getString(1))
    }

    @Test
    fun `a Pro plan uses the Pro endpoint and reports a rejected key`() = runBlocking {
        val host = CompletableDeferred<String>()
        val provider = provider(DeepLCredentials("test-key", DeepLPlan.PRO)) { chain ->
            host.complete(chain.request().url.host)
            answer(chain, 403, """{"message":"Unauthorized"}""")
        }
        assertEquals(TranslationProblem.KEY, assertFailsWith<TranslationException> {
            provider.translate(context)
        }.problem)
        assertEquals("api.deepl.com", host.await())
    }

    @Test
    fun `quota and incomplete replies produce distinct errors`() = runBlocking {
        val quota = provider { chain -> answer(chain, 456, "") }
        assertEquals(TranslationProblem.QUOTA, assertFailsWith<TranslationException> {
            quota.translate(context)
        }.problem)
        val incomplete = provider { chain -> answer(chain, 200, """{"translations":[{"text":"берег"}]}""") }
        assertEquals(TranslationProblem.REPLY, assertFailsWith<TranslationException> {
            incomplete.translate(context)
        }.problem)
    }

    @Test
    fun `canceling the translation cancels the HTTP call`() = runBlocking {
        val started = CompletableDeferred<Call>()
        val finish = CountDownLatch(1)
        val provider = provider { chain ->
            started.complete(chain.call())
            finish.await(10, TimeUnit.SECONDS)
            answer(chain, 200, "{}")
        }
        val job = launch { provider.translate(context) }
        try {
            val call = withTimeout(5_000) { started.await() }
            job.cancelAndJoin()
            assertTrue(call.isCanceled())
        } finally {
            finish.countDown()
        }
    }

    private fun provider(credentials: DeepLCredentials = this.credentials, interceptor: Interceptor) =
        DeepLTranslationProvider(credentials, OkHttpClient.Builder().addInterceptor(interceptor).build())

    private fun answer(chain: Interceptor.Chain, status: Int, body: String) = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(status)
        .message("Test response")
        .body(body.toResponseBody())
        .build()
}
