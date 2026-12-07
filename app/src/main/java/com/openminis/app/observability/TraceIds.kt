package com.openminis.app.observability

import java.security.SecureRandom

/** Stable-width hex ids for traces and spans (W3C: 32 and 16 hex chars). */
object TraceIds {

    private val random = SecureRandom()

    fun newTraceId(): String = hex(16)
    fun newSpanId(): String = hex(8)

    /** Deterministic trace id for a session, for reproducible exports. */
    fun forSession(sessionId: String): String =
        com.openminis.app.observability.otlp.OtlpTrace.hex(32, "trace:$sessionId")

    private fun hex(bytes: Int): String {
        val b = ByteArray(bytes)
        synchronized(random) { random.nextBytes(b) }
        val sb = StringBuilder(bytes * 2)
        for (x in b) {
            val v = x.toInt() and 0xff
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return sb.toString()
    }

    fun isTraceId(s: String?): Boolean = isHex(s, 32) && s!!.any { it != '0' }
    fun isSpanId(s: String?): Boolean = isHex(s, 16) && s!!.any { it != '0' }

    fun isHex(s: String?, len: Int): Boolean =
        s != null && s.length == len && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private val HEX = "0123456789abcdef"
}
