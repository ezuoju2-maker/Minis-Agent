package com.openminis.app.network

import java.io.Closeable
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object NetworkUrlRequest {

    class Response internal constructor(
        val code: Int,
        val contentLength: Long,
        private val input: () -> InputStream,
        private val onClose: () -> Unit,
        val headers: Map<String, String> = emptyMap(),
    ) : Closeable {
        fun body(): InputStream = input()

        fun text(): String = body().bufferedReader().readText()

        override fun close() = onClose()
    }

    private val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followSslRedirects(false)
            // 缺省也给超时：调用方忘了传时，0（无限等待）会让后台任务永久挂住。
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    internal fun routedClient(tag: String): OkHttpClient? {
        val ep = NetworkRuntime.endpoint(tag) ?: return null
        if (ep.httpPort == null) return null
        return NetworkHttp.client(tag, baseClient)
    }

    fun open(
        tag: String,
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        connectTimeoutMs: Int? = null,
        readTimeoutMs: Int? = null,
    ): Response {
        val routed = routedClient(tag) ?: return openDirect(url, method, headers, body, connectTimeoutMs, readTimeoutMs)
        val client = if (connectTimeoutMs == null && readTimeoutMs == null) routed else routed.newBuilder().apply {
            connectTimeoutMs?.let { connectTimeout(it.toLong(), TimeUnit.MILLISECONDS) }
            readTimeoutMs?.let { readTimeout(it.toLong(), TimeUnit.MILLISECONDS) }
        }.build()
        val builder = Request.Builder().url(url)
        for ((k, v) in headers) builder.header(k, v)
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            System.getProperty("http.agent")?.takeIf { it.isNotEmpty() }?.let { builder.header("User-Agent", it) }
        }
        val type = (headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
            ?: "application/x-www-form-urlencoded").toMediaTypeOrNull()
        val requestBody = body?.toRequestBody(type) ?: if (method == "POST" || method == "PUT") ByteArray(0).toRequestBody(type) else null
        builder.method(method, requestBody)
        val resp = client.newCall(builder.build()).execute()
        val code = resp.code
        return Response(
            code,
            resp.body?.contentLength() ?: -1L,
            // A 4xx body is data, not a failure: device-code flows answer 400 with
            // {"error":"authorization_pending"} and the caller must read it. Only the
            // absence of a body is an I/O problem.
            input = { resp.body?.byteStream() ?: java.io.ByteArrayInputStream(ByteArray(0)) },
            onClose = { resp.close() },
            headers = resp.headers.names().associateWith { name -> resp.header(name).orEmpty() },
        )
    }

    private fun openDirect(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: ByteArray?,
        connectTimeoutMs: Int?,
        readTimeoutMs: Int?,
    ): Response {
        val conn = URL(url).openConnection() as HttpURLConnection
        if (method != "GET") conn.requestMethod = method
        connectTimeoutMs?.let { conn.connectTimeout = it }
        readTimeoutMs?.let { conn.readTimeout = it }
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.write(body)
        }
        val code = conn.responseCode
        val headerMap = conn.headerFields.entries
            .mapNotNull { e -> e.key?.let { k -> k to e.value.firstOrNull().orEmpty() } }
            .toMap()
        return Response(
            code, conn.contentLengthLong,
            input = { (if (code >= 400) conn.errorStream else null) ?: conn.inputStream },
            onClose = { conn.disconnect() },
            headers = headerMap,
        )
    }
}
