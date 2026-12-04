package com.openminis.app.network

import com.openminis.app.ProductionSources
import okhttp3.Credentials
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NetworkCoverageTest {

    private lateinit var server: MockWebServer

    @Before fun setUp() {
        NetworkRuntime.resetForTest()
        NetworkHttp.clearCacheForTest()
        server = MockWebServer().also { it.start() }
    }

    @After fun tearDown() {
        server.shutdown()
        NetworkRuntime.resetForTest()
        NetworkHttp.clearCacheForTest()
    }


    @Test
    fun unconfiguredUrlRequestsAreThePlainHttpUrlConnection() {
        assertNull("no route: no OkHttp client at all", NetworkUrlRequest.routedClient(NetworkHttp.DEFAULT_TAG))
        server.enqueue(MockResponse().setBody("hello"))
        NetworkUrlRequest.open(
            NetworkHttp.DEFAULT_TAG, server.url("/a").toString(), "POST",
            headers = mapOf("Authorization" to "Bearer t", "Content-Type" to "application/json"),
            body = "{}".toByteArray(), connectTimeoutMs = 15_000, readTimeoutMs = 15_000,
        ).use { r ->
            assertEquals(200, r.code)
            assertEquals("hello", r.text())
        }
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/a", req.path)
        assertEquals("Bearer t", req.getHeader("Authorization"))
        assertEquals("{}", req.body.readUtf8())
        assertTrue(req.getHeader("User-Agent").orEmpty(), req.getHeader("User-Agent").orEmpty().startsWith("Java"))
        assertNull(req.getHeader("Proxy-Authorization"))
    }

    @Test
    fun anHttpErrorBodyIsReadableOnBothPaths() {
        // A 4xx body is data: device-code flows answer 400 with the JSON that says
        // "authorization_pending", and dropping it turns a wait into "unknown_error".
        server.enqueue(MockResponse().setResponseCode(400).setBody("{\"error\":\"authorization_pending\"}"))
        NetworkUrlRequest.open(NetworkHttp.DEFAULT_TAG, server.url("/x").toString()).use { r ->
            assertEquals(400, r.code)
            assertEquals("{\"error\":\"authorization_pending\"}", r.text())
        }
        routeDefaultThroughEntry(server.port)
        server.enqueue(MockResponse().setResponseCode(400).setBody("{\"error\":\"authorization_pending\"}"))
        NetworkUrlRequest.open(NetworkHttp.DEFAULT_TAG, "http://example.invalid/x").use { r ->
            assertEquals(400, r.code)
            assertEquals("{\"error\":\"authorization_pending\"}", r.text())
        }
    }

    @Test
    fun aRoutedUrlRequestGoesThroughTheEntryWithItsTag() {
        routeDefaultThroughEntry(server.port)
        assertNotNull(NetworkUrlRequest.routedClient(NetworkHttp.DEFAULT_TAG))
        server.enqueue(MockResponse().setResponseCode(407).setHeader("Proxy-Authenticate", "Basic realm=\"Minis\""))
        server.enqueue(MockResponse().setBody("via entry"))
        NetworkUrlRequest.open(
            NetworkHttp.DEFAULT_TAG, "http://example.invalid/skill.md",
            headers = mapOf("Cookie" to "a=b"), connectTimeoutMs = 5_000, readTimeoutMs = 5_000,
        ).use { r ->
            assertEquals(200, r.code)
            assertEquals("via entry", r.text())
        }
        server.takeRequest()
        val req = server.takeRequest()
        assertEquals("GET http://example.invalid/skill.md HTTP/1.1", req.requestLine)
        assertEquals(Credentials.basic(NetworkHttp.DEFAULT_TAG, "pw"), req.getHeader("Proxy-Authorization"))
        assertEquals("a=b", req.getHeader("Cookie"))
        NetworkRuntime.publish(NetworkRuntime.snapshot.copy(defaultRoute = "direct", tagRoutes = mapOf("browser" to "proxy:p")))
        assertNull(NetworkUrlRequest.routedClient(NetworkHttp.DEFAULT_TAG))
        assertNotNull(NetworkUrlRequest.routedClient(NetworkScope.BROWSER.tag))
    }

    private fun routeDefaultThroughEntry(httpPort: Int) {
        NetworkRuntime.publish(NetworkRuntime.Snapshot(port = 1, httpPort = httpPort, password = "pw", defaultRoute = "proxy:p"))
    }


    private fun src(path: String) = ProductionSources.read(path)

    private fun assertHas(path: String, vararg needles: String) {
        val s = src(path)
        for (n in needles) assertTrue("$path must contain: $n", s.contains(n))
    }

    @Test
    fun providerSideRequestsFollowTheProviderRoute() {
        for (f in listOf(
            "provider/openai/OpenAIModelsApi.kt", "provider/anthropic/AnthropicModelsApi.kt",
            "provider/gemini/GeminiModelsApi.kt", "provider/antigravity/AntigravityModelsApi.kt",
            "provider/openrouter/OpenRouterModelsApi.kt", "provider/openai/CodexModelsApi.kt",
        )) assertHas(f, "NetworkHttp.client(netTag, client)")
        val repo = src("data/repository/ProviderRepository.kt")
        assertTrue(repo.contains("val netTag = com.openminis.app.network.NetworkRuntime.providerTag(instance.id)"))
        assertEquals(6, repo.split("netTag = netTag").size - 1)
        assertTrue(repo.contains("netTag = com.openminis.app.network.NetworkRuntime.providerTag(instance.id),"))
        assertHas("quota/QuotaAdapters.kt", "NetworkHttp.client(netTag, baseClient)")
        assertHas("quota/QuotaStore.kt", "QuotaOkHttpTransport(com.openminis.app.network.NetworkRuntime.providerTag(d.instanceId))")
        assertHas("auth/OAuthManager.kt", "NetworkRuntime.providerTag(instanceId)", "NetworkHttp.client(netTag, baseHttpClient)")
        assertHas("auth/OpenAIOAuthManager.kt", "NetworkHttp.client(netTag, systemAwareHttpClient)")
        assertHas("auth/OpenRouterOAuthManager.kt", "NetworkHttp.client(netTag, client)", "providerTag(instanceId)")
        for (f in listOf("auth/GeminiOAuthManager.kt", "auth/AntigravityOAuthManager.kt")) {
            assertHas(f, "NetworkUrlRequest.open(netTag,")
            assertFalse("$f: no HttpURLConnection left", src(f).contains("HttpURLConnection\n") || src(f).contains("as HttpURLConnection"))
        }
    }

    @Test
    fun appRequestsFollowTheDefaultRoute() {
        assertHas("data/UpdateChecker.kt", "NetworkHttp.DEFAULT_TAG, baseClient)")
        assertHas("data/repository/SkillRepository.kt", "NetworkHttp.DEFAULT_TAG, baseHttpClient)")
        assertHas("offload/WeatherManager.kt", "NetworkHttp.DEFAULT_TAG, baseClient)")
        assertHas("provider/ModelsDevApi.kt", "NetworkHttp.DEFAULT_TAG, client)")
        assertHas("provider/voice/VoiceProvider.kt", "NetworkHttp.DEFAULT_TAG, baseHttpClient)")
        assertHas("MinisApp.kt", "NetworkHttp.DEFAULT_TAG, base).newCall(request)", "val base = okhttp3.OkHttpClient()")
        for (f in listOf("ui/settings/MinisSkillsBrowserScreen.kt", "ui/settings/SkillsManagementScreen.kt", "ui/components/FullscreenImageViewer.kt")) {
            assertHas(f, "NetworkUrlRequest.open(", "NetworkHttp.DEFAULT_TAG")
        }
        assertHas("browser/BrowserTabPool.kt", "NetworkScope.BROWSER.tag, url,")
        assertHas("agent/shell/OnDemandBash.kt", "NetworkScope.SHELL.tag, APK_PROBE_URL, \"HEAD\"")
    }

    @Test
    fun diagnosticsCheckTheHttpFrontAndNameWhatIsNotRouted() {
        val d = src("network/NetworkDiagnostics.kt")
        assertTrue(d.contains("require(anonymous.contains(\" 407\"))"))
        assertTrue(d.contains("require(ok.contains(\" 200\"))"))
        assertTrue("the tunnel targets a throwaway loopback listener, not the entry's own ports",
            d.contains("java.net.ServerSocket(0, 1, InetAddress.getByName(\"127.0.0.1\"))"))
        assertTrue(d.contains("checks += shellUdpDnsChecks(listening, magicName)"))
        assertTrue(d.contains("TailscaleNode.shellProbe(resolver, names, TIMEOUT_MS)"))
        assertTrue(d.contains("Check(\"Inbound / ICMP\", Result.SKIP"))
        assertTrue(d.contains("!WebViewNetworkProxy.isSupported()"))
        val early = d.indexOf("if (!s.needsEntry && !s.nodeWanted)")
        assertTrue(early in 0 until d.indexOf("httpFrontSelfTest(httpPort"))
        assertTrue(early < d.indexOf("checks += shellUdpDnsChecks("))
    }

    @Test
    fun everyHttpClientInTheAppIsAccountedFor() {
        val pattern = Regex("""OkHttpClient\.Builder\(\)|OkHttpClient\(\)|\.openConnection\(|\.openStream\(\)|ImageLoader\.Builder\(""")
        val root = ProductionSources.mainRoot()!!
        val found = ProductionSources.allKotlinFiles()
            .filter { pattern.containsMatchIn(it.readText()) }
            .map { it.relativeTo(root).path.replace('\\', '/') }
            .toSortedSet()
        val routed = setOf(
            "MinisApp.kt", "auth/OAuthManager.kt", "auth/OpenAIOAuthManager.kt", "auth/OpenRouterOAuthManager.kt",
            "auth/WorkBuddyApi.kt", "auth/QoderApi.kt", "auth/MiniMaxCodeApi.kt",
            "data/UpdateChecker.kt", "data/repository/SkillRepository.kt", "offload/WeatherManager.kt",
            "provider/ModelsDevApi.kt", "provider/anthropic/AnthropicModelsApi.kt", "provider/anthropic/AnthropicProvider.kt",
            "provider/antigravity/AntigravityModelsApi.kt", "provider/gemini/GeminiModelsApi.kt", "provider/gemini/GeminiProvider.kt",
            "provider/openai/CodexModelsApi.kt", "provider/openai/OpenAIModelsApi.kt", "provider/openai/OpenAIProvider.kt",
            "provider/openrouter/OpenRouterModelsApi.kt", "provider/voice/VoiceProvider.kt", "quota/QuotaAdapters.kt",
            "mcp/oauth/MCPOAuthDiscovery.kt",
            "mcp/oauth/MCPOAuthController.kt", "ui/settings/MCPIntegrationsScreen.kt",
            "network/NetworkHttp.kt", "network/NetworkUrlRequest.kt",
            "browser/lightpanda/LightPandaInstaller.kt",
        )
        val directByDecision = setOf(
            "ui/sandbox/MirrorSettingsScreen.kt",
            "auth/OAuthRedirectActivity.kt",
            "ui/MinisImageFetcher.kt",
            "browser/cdp/CdpClient.kt", "browser/lightpanda/LightPandaServer.kt",
            "debug/DebugRPCHandler.kt", "debug/NetDebugMethods.kt", "debug/ProviderMutationMethods.kt",
        )
        val unknown = found - routed - directByDecision
        assertTrue("HTTP clients without a Settings > Network decision: $unknown", unknown.isEmpty())
    }
}
