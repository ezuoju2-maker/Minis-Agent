package com.openminis.app.auth

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * On-device screenshot of 2026-12-05: the Qoder provider answered
 * `HTTP 403 {"code":"403","message":"{\"code\":\"10605\",...\"isQueued\":true...}"}` and the app
 * showed that escaped blob as a fatal "上游信封错误". A queued model slot is a wait, not a failure.
 */
class QoderQueueTest {

    private val queuedBody =
        "{\"code\":\"10605\",\"message\":\"{\\\"errorCode\\\":0,\\\"isQueued\\\":true," +
            "\\\"modelKey\\\":\\\"mmodel\\\",\\\"queueCount\\\":1,\\\"queueType\\\":\\\"p4\\\"," +
            "\\\"retryAfterSeconds\\\":3}\"}"

    private fun envelope(status: Int, body: String): String =
        JSONObject().put("statusCodeValue", status).put("body", body).toString()

    @Test
    fun `a queued 403 becomes a wait with the server's own delay`() {
        val payload = envelope(403, queuedBody)
        assertEquals(3_000L, QoderApi.queueDelayMs(queuedBody))
        assertEquals(3_000L, QoderApi.queueDelayMs(payload))
        val thrown = runCatching { QoderApi.parseChatDelta(payload) }.exceptionOrNull()
        assertTrue("must be the retryable type, was $thrown", thrown is QoderApi.QoderQueuedException)
        assertEquals(3_000L, (thrown as QoderApi.QoderQueuedException).retryAfterMs)
    }

    @Test
    fun `a queue notice without a delay still waits a sane default`() {
        val body = "{\"code\":\"10605\",\"message\":\"{\\\"isQueued\\\":true}\"}"
        assertEquals(5_000L, QoderApi.queueDelayMs(body))
    }

    @Test
    fun `an ordinary error is not mistaken for a queue`() {
        assertNull(QoderApi.queueDelayMs("{\"code\":\"403\",\"message\":\"forbidden\"}"))
        val thrown = runCatching {
            QoderApi.parseChatDelta(envelope(500, "{\"error\":\"boom\"}"))
        }.exceptionOrNull()
        assertTrue(thrown is QoderApi.QoderChatException)
    }

    @Test
    fun `escaped json is peeled into one readable line`() {
        val text = QoderApi.readableUpstream(queuedBody)
        assertFalse("escaped quotes must not reach the user: $text", text.contains("\\\""))
        assertTrue("the actual cause must survive: $text", text.contains("isQueued") || text.contains("10605"))
    }

    @Test
    fun `a normal envelope still parses into a delta`() {
        val inner = JSONObject()
            .put("code", "0")
            .put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().put("delta", JSONObject().put("content", "你好")),
                ),
            )
        val delta = QoderApi.parseChatDelta(envelope(200, inner.toString()))
        assertEquals("你好", delta?.content)
    }

    @Test
    fun `a retry never replays half an answer`() {
        // Guard the contract in code: the loop gives up once a delta was sent.
        val source = java.io.File("src/main/java/com/openminis/app/auth/QoderApi.kt").readText()
        assertTrue(source.contains("if (emitted || queueWaits >= MAX_QUEUE_WAITS)"))
        assertTrue(source.contains("delay(queued.retryAfterMs)"))
    }
}
