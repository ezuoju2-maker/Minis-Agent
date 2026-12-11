package com.openminis.app.provider.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ApiKeyPoolTest {

    @Before
    fun setUp() {
        ApiKeyPool.reset()
    }

    @Test fun `parse accepts lines commas semicolons and spaces`() {
        val keys = ApiKeyPool.parse("sk-a\nsk-b, sk-c; sk-d  sk-e\nsk-a")
        assertEquals(listOf("sk-a", "sk-b", "sk-c", "sk-d", "sk-e"), keys)
    }

    @Test fun `parse of blank is empty`() {
        assertTrue(ApiKeyPool.parse(null).isEmpty())
        assertTrue(ApiKeyPool.parse("   \n ").isEmpty())
    }

    @Test fun `ref is short and does not leak the key`() {
        val ref = ApiKeyPool.ref("sk-super-secret-value")
        assertEquals(12, ref.length)
        assertFalse(ref.contains("secret"))
        assertEquals(ref, ApiKeyPool.ref("sk-super-secret-value"))
        assertFalse(ref == ApiKeyPool.ref("sk-super-secret-value-2"))
    }

    @Test fun `smooth weighted round robin keeps the exact ratio`() {
        ApiKeyPool.register("p", listOf("a", "b", "c"), listOf(3, 2, 1))
        val counts = HashMap<String, Int>()
        repeat(60) {
            val picked = ApiKeyPool.select("p", nowMs = 1_000)!!
            counts[picked] = (counts[picked] ?: 0) + 1
        }
        assertEquals(30, counts["a"])
        assertEquals(20, counts["b"])
        assertEquals(10, counts["c"])
    }

    @Test fun `single key is returned unchanged`() {
        ApiKeyPool.register("one", listOf("only"))
        assertEquals("only", ApiKeyPool.select("one", 1_000))
        assertEquals("only", ApiKeyPool.select("one", 1_000))
    }

    @Test fun `rate limit cools the last selected key`() {
        ApiKeyPool.register("p", listOf("a", "b"))
        val first = ApiKeyPool.select("p", nowMs = 1_000)!!
        val alternative = ApiKeyPool.reportLastFailure(
            "p", ApiKeyPool.Failure.RATE_LIMIT, retryAfterMs = 60_000, nowMs = 1_000,
        )
        assertTrue(alternative)
        val second = ApiKeyPool.select("p", nowMs = 2_000)!!
        assertTrue("must not pick the cooling key", second != first)
        // After the cooldown both keys are eligible again.
        val later = (1..2).map { ApiKeyPool.select("p", nowMs = 62_000) }.toSet()
        assertTrue(later.contains(first))
    }

    @Test fun `auth disables the key until re-register`() {
        ApiKeyPool.register("p", listOf("a", "b"))
        val first = ApiKeyPool.select("p", 1_000)!!
        ApiKeyPool.reportLastFailure("p", ApiKeyPool.Failure.AUTH, nowMs = 1_000)
        repeat(4) {
            val next = ApiKeyPool.select("p", nowMs = 10_000_000)!!
            assertTrue(next != first)
        }
        ApiKeyPool.register("p", listOf("a", "b"))
        // Re-register keeps the disabled flag; a key returns only after the
        // user edits the field (new list) or restarts.
        val snap = ApiKeyPool.snapshot("p", 10_000_000)
        assertEquals(1, snap.disabled)
        assertEquals(1, snap.healthy)
    }

    @Test fun `quota uses a long cooldown`() {
        ApiKeyPool.register("p", listOf("a", "b"))
        ApiKeyPool.select("p", 1_000)
        ApiKeyPool.reportLastFailure("p", ApiKeyPool.Failure.QUOTA, nowMs = 1_000)
        val snap = ApiKeyPool.snapshot("p", nowMs = 1_000 + 60_000)
        assertEquals(1, snap.cooling)
    }

    @Test fun `network failure does not blame the key`() {
        ApiKeyPool.register("p", listOf("a", "b"))
        ApiKeyPool.select("p", 1_000)
        val alternative = ApiKeyPool.reportLastFailure("p", ApiKeyPool.Failure.NETWORK, nowMs = 1_000)
        assertFalse(alternative)
        val snap = ApiKeyPool.snapshot("p", nowMs = 1_000)
        assertEquals(2, snap.healthy)
        assertEquals(0, snap.cooling)
    }

    @Test fun `all keys cooling returns null`() {
        ApiKeyPool.register("p", listOf("a", "b"))
        repeat(2) {
            ApiKeyPool.select("p", 1_000)
            ApiKeyPool.reportLastFailure("p", ApiKeyPool.Failure.SERVER, nowMs = 1_000)
        }
        assertNull(ApiKeyPool.select("p", nowMs = 2_000))
        assertNotNull(ApiKeyPool.select("p", nowMs = 31_000))
    }

    @Test fun `report by ref blames the key that failed, not the last picked`() {
        ApiKeyPool.register("byref", listOf("a", "b"))
        val first = ApiKeyPool.select("byref", 1_000)
        ApiKeyPool.select("byref", 1_000)
        check(first != null)
        assertEquals(
            true,
            ApiKeyPool.reportFailureByRef(
                "byref", ApiKeyPool.ref(first!!), ApiKeyPool.Failure.RATE_LIMIT,
                retryAfterMs = 60_000, nowMs = 1_000,
            ),
        )
        val snap = ApiKeyPool.snapshot("byref", 2_000)
        assertEquals(1, snap.cooling)
        assertEquals(1, snap.healthy)
    }

    @Test fun `cooling fallback never retries a disabled key`() {
        ApiKeyPool.register("solo", listOf("a"))
        ApiKeyPool.select("solo", 1_000)
        ApiKeyPool.reportLastFailure("solo", ApiKeyPool.Failure.AUTH, nowMs = 1_000)
        assertNull(ApiKeyPool.select("solo", 2_000, allowCoolingFallback = true))
    }

    @Test fun `line is parseable and carries refs only`() {
        ApiKeyPool.register("pool-x", listOf("sk-aaa", "sk-bbb"))
        val json = JSONObject(ApiKeyPool.line(ApiKeyPool.snapshot("pool-x", 1_000)))
        assertEquals("api-key-pool", json.getString("event"))
        assertEquals("board11-2", json.getString("policy_version"))
        assertEquals(2, json.getInt("size"))
        assertFalse(json.getBoolean("security_boundary"))
        assertFalse(json.toString().contains("sk-aaa"))
        assertFalse(json.toString().contains("sk-bbb"))
    }
}
