package com.openminis.app.provider

import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.data.model.LLMModel
import com.openminis.app.provider.anthropic.AnthropicProvider
import com.openminis.app.provider.gemini.GeminiProvider
import com.openminis.app.provider.openai.OpenAIProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The same upstream failure must mean the same thing whichever adapter
 * answered. Before the shared classifier these three copies disagreed.
 */
class ProviderHttpErrorParityTest {

    private lateinit var server: MockWebServer

    /** An adapter may retry internally; a fixed enqueue would leave the second
     *  request waiting on an empty queue until OkHttp times out. A dispatcher
     *  answers every request with the current failure instead. */
    @Volatile private var nextStatus = 400
    @Volatile private var nextBody = ""

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(nextStatus).setBody(nextBody)
        }
        server.start()
    }
    @After fun tearDown() { server.shutdown() }

    private fun openai() = OpenAIProvider(
        apiKey = "test-key",
        model = LLMModel.gpt4oMini,
        basePath = server.url("/v1").toString().trimEnd('/'),
    )

    private fun anthropic() = AnthropicProvider(
        apiKey = "test-key",
        model = LLMModel.claudeHaiku45,
        basePath = server.url("/").toString().trimEnd('/'),
    )

    private fun gemini() = GeminiProvider(
        apiKey = "test-key",
        model = LLMModel.gemini25Flash,
        basePath = server.url("/").toString().trimEnd('/'),
    )

    private fun errorOf(provider: LLMProvider, status: Int, body: String): LLMError {
        nextStatus = status
        nextBody = body
        val e = runCatching {
            runBlocking {
                withTimeout(15_000) {
                    provider.sendMessage(listOf(LLMMessage(LLMMessage.Role.USER, "Hi")), null, 1024)
                }
            }
        }.exceptionOrNull()
        assertTrue("expected LLMError, got $e", e is LLMError)
        return e as LLMError
    }

    @Test
    fun `three adapters agree on the category for the same status`() {
        val body = """{"error":{"message":"upstream failure"}}"""
        for (status in listOf(400, 401, 408, 429, 500, 501, 503, 522)) {
            val errors = listOf(errorOf(openai(), status, body), errorOf(anthropic(), status, body), errorOf(gemini(), status, body))
            val categories = errors.map { HttpErrorClassifier.category(it) }.distinct()
            assertEquals("status $status produced different categories: $categories", 1, categories.size)
            val serverErrors = errors.map { it.isHttpServerError }.distinct()
            assertEquals("status $status produced different server-error flags", 1, serverErrors.size)
            assertTrue("status $status: $errors", errors.all { it.statusCode == status || it is LLMError.InvalidApiKey })
        }
    }

    @Test
    fun `a 522 html body keeps its server-error identity on every adapter`() {
        val html = "<html><body><h1>522 Connection timed out</h1></body></html>"
        for (p in listOf(openai(), anthropic(), gemini())) {
            val e = errorOf(p, 522, html)
            assertEquals(522, e.httpServerErrorStatus!!)
            assertTrue(e.isHttpServerError)
            assertTrue("522 must be transient, got ${e.javaClass.simpleName}", e is LLMError.TransientError)
        }
    }

    @Test
    fun `a 429 is a rate limit on every adapter`() {
        for (p in listOf(openai(), anthropic(), gemini())) {
            val e = errorOf(p, 429, """{"error":{"message":"quota"}}""")
            assertTrue(e is LLMError.RateLimited)
            assertEquals(429, e.statusCode!!)
        }
    }

    @Test
    fun `a 400 is never a server error on any adapter`() {
        for (p in listOf(openai(), anthropic(), gemini())) {
            val e = errorOf(p, 400, """{"error":{"message":"bad request"}}""")
            assertTrue(e is LLMError.ProviderError)
            assertTrue(e.httpServerErrorStatus == null)
        }
    }
}
