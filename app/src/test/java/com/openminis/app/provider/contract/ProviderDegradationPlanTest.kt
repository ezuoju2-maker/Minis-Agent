package com.openminis.app.provider.contract

import com.openminis.app.provider.contract.ProviderDegradationPlan.Candidate
import com.openminis.app.provider.contract.ProviderDegradationPlan.Dimension
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProviderDegradationPlanTest {

    private val P = ProviderDegradationPlan

    @Before
    fun setUp() {
        ProviderResilience.reset()
    }

    private fun candidate(
        id: String,
        vendor: String,
        model: String = "gpt-5",
        region: String = "default",
        protocol: String = "chat",
        business: String = "openai",
     ) = Candidate(
        id = id, modelKey = "$vendor/$model", vendorKey = vendor,
        regionKey = region, protocolKey = protocol, businessKey = business,
    )

    @Test fun `a healthy plan keeps the caller order`() {
        val a = candidate("a", "openai")
        val b = candidate("b", "anthropic")
        val plan = P.plan(listOf(a, b), primaryVendorKey = "openai", nowMs = 1_000)
        assertEquals(listOf("a", "b"), plan.ordered.map { it.id })
        assertTrue(plan.skipped.isEmpty())
        assertFalse(plan.vendorDivergence)
    }

    @Test fun `an open vendor is skipped and the other vendor goes first`() {
        repeat(ProviderResilience.CORRELATED_STREAK) {
            P.observe(Dimension.VENDOR, "openai", ProviderResilience.Outcome.RATE_LIMITED)
        }
        val plan = P.plan(
            listOf(candidate("a", "openai"), candidate("b", "anthropic")),
            primaryVendorKey = "openai",
            nowMs = System.currentTimeMillis() + 1,
        )
        assertEquals(listOf("b"), plan.ordered.map { it.id })
        assertEquals("a", plan.skipped.single().id)
        assertEquals(Dimension.VENDOR, plan.skipped.single().dimension)
        assertTrue(plan.vendorDivergence)
    }

    @Test fun `the model dimension reads the loop breaker key`() {
        repeat(ProviderResilience.CORRELATED_STREAK) {
            ProviderResilience.observe("openai/gpt-5", ProviderResilience.Outcome.TRANSIENT)
        }
        val plan = P.plan(listOf(candidate("a", "openai")), nowMs = System.currentTimeMillis() + 1)
        assertEquals(1, plan.skipped.size)
        assertEquals(Dimension.MODEL, plan.skipped.single().dimension)
        assertEquals("openai/gpt-5", plan.skipped.single().key)
    }

    @Test fun `region protocol and business dimensions each block`() {
        val names = listOf(
            Dimension.REGION to "eu.example.com",
            Dimension.PROTOCOL to "responses",
            Dimension.BUSINESS to "openrouter",
        )
        for ((dim, key) in names) {
            ProviderResilience.reset()
            repeat(ProviderResilience.CORRELATED_STREAK) {
                P.observe(dim, key, ProviderResilience.Outcome.CAPACITY)
            }
            val c = candidate(
                "x", "openai",
                region = if (dim == Dimension.REGION) key else "default",
                protocol = if (dim == Dimension.PROTOCOL) key else "chat",
                business = if (dim == Dimension.BUSINESS) key else "openai",
            )
            val plan = P.plan(listOf(c), nowMs = System.currentTimeMillis() + 1)
            assertEquals("$dim should block", 1, plan.skipped.size)
            assertEquals(dim, plan.skipped.single().dimension)
        }
    }

    @Test fun `allow one probe keeps a request alive when everything is blocked`() {
        repeat(ProviderResilience.CORRELATED_STREAK) {
            P.observe(Dimension.VENDOR, "openai", ProviderResilience.Outcome.RATE_LIMITED)
        }
        val candidates = listOf(candidate("a", "openai"), candidate("b", "openai", model = "gpt-4"))
        val plan = P.plan(candidates, primaryVendorKey = "openai", nowMs = System.currentTimeMillis() + 1)
        assertTrue(plan.ordered.isEmpty())
        val rescued = P.allowOneProbe(plan, candidates)
        assertEquals(1, rescued.ordered.size)
        assertFalse(rescued.vendorDivergence)
    }

    @Test fun `line is parseable and names the blocked dimensions`() {
        repeat(ProviderResilience.CORRELATED_STREAK) {
            P.observe(Dimension.VENDOR, "openai", ProviderResilience.Outcome.RATE_LIMITED)
        }
        val plan = P.plan(
            listOf(candidate("a", "openai"), candidate("b", "anthropic")),
            primaryVendorKey = "openai",
            nowMs = System.currentTimeMillis() + 1,
        )
        val json = JSONObject(P.line(plan))
        assertEquals("provider-degradation", json.getString("event"))
        assertEquals("board11-2", json.getString("policy_version"))
        assertEquals(1, json.getInt("blocked"))
        assertTrue(json.getString("skipped").contains("vendor"))
        assertFalse(json.getBoolean("security_boundary"))
    }
}
