package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import com.smith.read2translate.core.Translation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray

class OnlineTranslationProvidersTest {
    private val context = ReadingContext("We sat on the river bank.", TextRange(20, 24))
    private val russian = "Мы сидели на берегу реки."

    @Test
    fun `Azure sends one sentence with a key and the configured region`() = runBlocking {
        val observed = CompletableDeferred<Request>()
        val client = stub(
            200,
            """[{"translations":[{"text":"$russian","to":"ru","alignment":{"proj":"20:23-13:18"}}]}]""",
            observed,
        )
        val provider = AzureTranslationProvider(AzureCredentials("test-key", "westeurope"), client)
        assertEquals(Translation(null, russian, listOf(TextRange(13, 19))), provider.translate(context))

        val request = observed.await()
        assertEquals("api.cognitive.microsofttranslator.com", request.url.host)
        assertEquals("/translate", request.url.encodedPath)
        assertEquals("POST", request.method)
        assertEquals(setOf("api-version", "from", "to", "includeAlignment"), request.url.queryParameterNames)
        assertEquals("3.0", request.url.queryParameter("api-version"))
        assertEquals("en", request.url.queryParameter("from"))
        assertEquals("ru", request.url.queryParameter("to"))
        assertEquals("true", request.url.queryParameter("includeAlignment"))
        assertEquals("test-key", request.header("Ocp-Apim-Subscription-Key"))
        assertEquals("westeurope", request.header("Ocp-Apim-Subscription-Region"))
        val buffer = Buffer()
        checkNotNull(request.body).writeTo(buffer)
        val payload = JSONArray(buffer.readUtf8())
        assertEquals(1, payload.length())
        assertEquals(context.sentence, payload.getJSONObject(0).getString("Text"))
    }

    @Test
    fun `Azure distinguishes the free quota from a rejected credential`() = runBlocking {
        val observed = CompletableDeferred<Request>()
        val credentials = AzureCredentials("test-key", "")
        val quota = AzureTranslationProvider(
            credentials,
            stub(403, """{"error":{"code":403001,"message":"Free quota exceeded"}}""", observed),
        )
        assertEquals(TranslationProblem.QUOTA, assertFailsWith<TranslationException> {
            quota.translate(context)
        }.problem)
        assertNull(observed.await().header("Ocp-Apim-Subscription-Region"))

        val unauthorized = AzureTranslationProvider(credentials, stub(401, "{}"))
        assertEquals(TranslationProblem.KEY, assertFailsWith<TranslationException> {
            unauthorized.translate(context)
        }.problem)
    }

    @Test
    fun `MyMemory highlights an exact selection match using its second response`() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val translated = if (request.url.queryParameter("q") == "bank") "берегу" else russian
            answer(chain, 200, """{"responseStatus":200,"responseData":{"translatedText":"$translated"}}""")
        }.build()
        val provider = MyMemoryTranslationProvider(client)
        val prepared = provider.prepare(context)
        assertEquals(Translation(null, russian), prepared.translation)
        assertEquals(listOf(context.sentence), requests.map { it.url.queryParameter("q") })

        assertEquals(Translation(null, russian, listOf(TextRange(13, 19))), prepared.complete())
        assertEquals(listOf(context.sentence, "bank"), requests.map { it.url.queryParameter("q") })
        requests.forEach { request ->
            assertEquals("api.mymemory.translated.net", request.url.host)
            assertEquals("/get", request.url.encodedPath)
            assertEquals("GET", request.method)
            assertEquals(setOf("q", "langpair"), request.url.queryParameterNames)
            assertEquals("en|ru", request.url.queryParameter("langpair"))
        }
    }

    @Test
    fun `MyMemory keeps the sentence when the optional word lookup fails`() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            if (chain.request().url.queryParameter("q") == "bank") {
                answer(chain, 429, "{}")
            } else {
                answer(chain, 200, """{"responseStatus":200,"responseData":{"translatedText":"$russian"}}""")
            }
        }.build()
        assertEquals(Translation(null, russian), MyMemoryTranslationProvider(client).translate(context))
    }

    @Test
    fun `MyMemory highlights the word from stable sentence context when the lookup differs`() = runBlocking {
        val source = "THE PIZZA TASTED like rotten eggs."
        val reduced = "THE PIZZA TASTED like eggs."
        val russian = "ПИЦЦА БЫЛА НА ВКУС КАК ТУХЛЫЕ ЯЙЦА."
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val query = checkNotNull(chain.request().url.queryParameter("q"))
            requests += query
            val translated = when (query) {
                source -> russian
                "rotten" -> "гнилой"
                reduced -> "ПИЦЦА БЫЛА НА ВКУС КАК ЯЙЦА."
                else -> error("Unexpected request")
            }
            answer(chain, 200, """{"responseStatus":200,"responseData":{"translatedText":"$translated"}}""")
        }.build()

        val start = source.indexOf("rotten")
        val context = ReadingContext(source, TextRange(start, start + "rotten".length))
        val result = MyMemoryTranslationProvider(client).translate(context)
        val match = result.highlights.single()
        assertEquals("ТУХЛЫЕ", result.sentence.substring(match.start, match.endExclusive))
        assertEquals(listOf(source, "rotten", reduced), requests)
    }

    @Test
    fun `MyMemory checks the byte limit before any network call`() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { error("Unexpected request") }.build()
        val oversized = ReadingContext("a".repeat(499) + "é", TextRange(0, 1))
        assertEquals(TranslationProblem.ONLINE_INPUT, assertFailsWith<TranslationException> {
            MyMemoryTranslationProvider(client).translate(oversized)
        }.problem)
    }

    @Test
    fun `MyMemory handles quota messages inside an HTTP success`() = runBlocking {
        val provider = MyMemoryTranslationProvider(
            stub(200, """{"responseStatus":429,"responseData":{"translatedText":"Daily quota exceeded"}}"""),
        )
        assertEquals(TranslationProblem.QUOTA, assertFailsWith<TranslationException> {
            provider.translate(context)
        }.problem)
    }

    private fun stub(code: Int, json: String, request: CompletableDeferred<Request>? = null) =
        OkHttpClient.Builder().addInterceptor { chain ->
            request?.complete(chain.request())
            answer(chain, code, json)
        }.build()

    private fun answer(chain: Interceptor.Chain, status: Int, body: String) = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(status)
        .message("Test response")
        .body(body.toResponseBody())
        .build()
}
