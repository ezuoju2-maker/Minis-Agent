package com.openminis.app.cloudflare

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The connector used to lie: it rendered "connected" as soon as a row existed in prefs,
 * and the agent's `minis-cf whoami` declared the token invalid because it asked
 * `/user/tokens/verify`, an endpoint that only accepts API tokens — never the `cfoat_`
 * OAuth token the device flow returns. These tests pin both halves of the fix.
 */
class CloudflareCredentialTest {

    @Test
    fun `credential kind is read from the documented prefixes`() {
        val oauth = "cfoat_" + "a".repeat(40)
        assertEqualsKind(CloudflareDeviceFlow.Credential.OAUTH_WRANGLER, oauth)
        assertEqualsKind(CloudflareDeviceFlow.Credential.USER_TOKEN, "cfut_" + "a".repeat(40))
        assertEqualsKind(CloudflareDeviceFlow.Credential.ACCOUNT_TOKEN, "cfat_" + "a".repeat(40))
        assertEqualsKind(CloudflareDeviceFlow.Credential.GLOBAL_KEY, "cfk_" + "a".repeat(40))
        assertEqualsKind(CloudflareDeviceFlow.Credential.UNKNOWN, "0123456789abcdef0123456789abcdef01234567")
    }

    private fun assertEqualsKind(expected: CloudflareDeviceFlow.Credential, token: String) {
        assertTrue(
            "expected $expected for ${token.take(5)}…",
            CloudflareDeviceFlow.credentialOf(token) == expected,
        )
    }

    @Test
    fun `only ok and no-account count as usable`() {
        assertTrue(CloudflareDeviceFlow.State.Ok(emptyList(), "a@b").usable)
        assertTrue(CloudflareDeviceFlow.State.NoAccount("a@b").usable)
        assertFalse(CloudflareDeviceFlow.State.Rejected(401, "expired").usable)
        assertFalse(CloudflareDeviceFlow.State.Unreachable("offline").usable)
    }

    @Test
    fun `whoami never sends an oauth token to the api-token verifier`() {
        val script = mountFile("usr/local/lib/minis/cf.py").readText()
        assertFalse(
            "cf.py must not CALL the api-token verifier: it rejects cfoat_ OAuth tokens that work everywhere else",
            script.contains("call(\"GET\", \"/user/tokens/verify\")"),
        )
        assertTrue("whoami must probe /accounts", script.contains("\"/accounts?per_page=50\""))
        assertTrue("a doctor subcommand must exist for self-diagnosis", script.contains("def cmd_doctor"))
        assertTrue("expired credentials must say how to fix it", script.contains("重新授权"))
    }

    @Test
    fun `the keeper renews every slot and marks refused grants`() {
        val keeper = File("src/main/java/com/openminis/app/cloudflare/CloudflareTokenKeeper.kt").readText()
        assertTrue(
            "a non-active slot used to keep an expired token in its env var",
            keeper.contains("writeAccessToken(account.slot"),
        )
        assertTrue("a refused refresh must be recorded", keeper.contains("markDead(account.slot"))
        assertTrue("a long task needs renewal without reopening a screen", keeper.contains("startPeriodic"))
    }

    private fun mountFile(rel: String): File {
        val candidates = listOf(File("src/main/assets/default_mount/$rel"))
        candidates.firstOrNull { it.exists() }?.let { return it }
        throw AssertionError("asset not found: $rel")
    }
}
