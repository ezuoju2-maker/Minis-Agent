package com.openminis.app.cloudflare

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudflareDeviceFlowTest {

    @Test
    fun `the 400 authorization_pending of RFC 8628 is a wait, not a failure`() {
        // Cloudflare answers the token endpoint with HTTP 400 while the browser
        // step is still open. Discarding that body is what made the app report
        // "unknown_error" after a successful browser authorization.
        val body = JSONObject(
            """{"error":"authorization_pending","error_description":"The authorization request is still pending"}""",
        )
        assertEquals(CloudflareDeviceFlow.PollResult.Pending, CloudflareDeviceFlow.classify(body, httpOK = false))
    }

    @Test
    fun `a body we cannot read is retried instead of ending the flow`() {
        assertEquals(CloudflareDeviceFlow.PollResult.Unreadable, CloudflareDeviceFlow.classify(JSONObject(), httpOK = false))
        assertEquals(CloudflareDeviceFlow.PollResult.Unreadable, CloudflareDeviceFlow.classify(JSONObject(), httpOK = true))
    }

    @Test
    fun `a token reply carries the refresh token and the expiry`() {
        val body = JSONObject()
            .put("access_token", "at")
            .put("refresh_token", "rt")
            .put("expires_in", 3600)
        val done = CloudflareDeviceFlow.classify(body, httpOK = true) as CloudflareDeviceFlow.PollResult.Done
        assertEquals("at", done.token.accessToken)
        assertEquals("rt", done.token.refreshToken)
        assertTrue("an expiry is recorded so the keeper can renew it", done.token.expiresAt > System.currentTimeMillis())
    }

    @Test
    fun `a token without expires_in never looks expired`() {
        val token = CloudflareDeviceFlow.Token("at", "rt", 0L)
        assertEquals(0L, token.expiresAt)
    }

    @Test
    fun `terminal errors say what to do`() {
        fun failed(error: String) = (
            CloudflareDeviceFlow.classify(JSONObject().put("error", error), httpOK = false)
                as CloudflareDeviceFlow.PollResult.Failed
            ).message
        assertTrue(failed("access_denied").contains("拒绝"))
        assertTrue(failed("expired_token").contains("过期"))
        assertTrue(failed("invalid_grant").contains("重新发起"))
        assertEquals(CloudflareDeviceFlow.PollResult.SlowDown, CloudflareDeviceFlow.classify(JSONObject().put("error", "slow_down"), false))
    }

    @Test
    fun `the device code reply is parsed with its complete url`() {
        val json = JSONObject()
            .put("device_code", "dc")
            .put("user_code", "ABCD")
            .put("verification_uri", "https://dash.cloudflare.com/oauth2/device/verify")
            .put("verification_uri_complete", "https://dash.cloudflare.com/oauth2/device/verify?user_code=ABCD")
            .put("expires_in", 299)
            .put("interval", 5)
        val auth = CloudflareDeviceFlow.parse(json)!!
        assertEquals("ABCD", auth.userCode)
        assertEquals(299L, auth.expiresInSeconds)
        assertTrue(auth.openUrl.contains("user_code=ABCD"))
    }
}
