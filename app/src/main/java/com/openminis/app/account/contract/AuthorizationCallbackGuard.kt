package com.openminis.app.account.contract

import java.security.MessageDigest

/**
 * Browser-authorisation callback guard (board 12 full rewalk).
 *
 * `OAuthManager` already generates S256 PKCE and compares `state` with
 * exact equality, and `AccountSurfaceContract` honestly records
 * `RFC9207_ISS_MIXUP` as ABSENT: with several IdPs, a callback carrying only
 * `code + state` cannot prove which authorisation server issued it, and PKCE
 * does not help because the verifier is actively sent to the token endpoint.
 * This guard closes that gap with an exact `iss` comparison, and turns the
 * whole callback contract into a re-runnable >=1,000-case property suite.
 *
 * The gold label is produced BEFORE verification. A callback that just echoes
 * the request we built would be a tautology, so each case varies the callback
 * independently and four mutations must turn the report red.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object AuthorizationCallbackGuard {

    const val TAG = "authorization-callback-guard"
    const val POLICY_VERSION = "board12-2"
    const val STARTUP_CASES = 200
    const val FULL_SUITE_CASES = 1_000
    const val SEED = 12001L
    const val VERIFIER_MIN = 43
    const val VERIFIER_MAX = 128
    const val LOOPBACK_HOST = "127.0.0.1"

    enum class Method { S256, PLAIN }
    enum class Mutation { NONE, PLAIN_PKCE, PREFIX_REDIRECT, IGNORE_ISS, UNKNOWN_AS_SUCCESS }

    data class Request(
        val verifier: String,
        val challenge: String,
        val method: Method,
        val state: String,
        val redirectUri: String,
        val issuer: String,
        val expiresAtMs: Long,
    )

    data class Callback(
        val code: String?,
        val state: String?,
        val iss: String?,
        val redirectUri: String?,
        val error: String? = null,
        val atMs: Long = 0L,
    )

    enum class Outcome { ACCEPTED, REJECTED }
    enum class Reason {
        OK, MISSING_CODE, MISSING_STATE, STATE_MISMATCH, STATE_REUSED,
        MISSING_ISS, ISS_MISMATCH, REDIRECT_MISMATCH, PLAIN_METHOD,
        VERIFIER_LENGTH, CHALLENGE_MISMATCH, EXPIRED, USER_DENIED,
        UNKNOWN_ERROR, CONTROL_CHAR,
    }

    data class Verdict(val outcome: Outcome, val reason: Reason)

    private fun b64url(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val out = StringBuilder()
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            out.append(alphabet[b0 shr 2])
            out.append(alphabet[((b0 and 3) shl 4) or (b1 shr 4)])
            if (i + 1 < bytes.size) out.append(alphabet[((b1 and 15) shl 2) or (b2 shr 6)])
            if (i + 2 < bytes.size) out.append(alphabet[b2 and 63])
            i += 3
        }
        return out.toString()
    }

    fun challengeOf(verifier: String): String = b64url(
        MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** RFC 8252: exact redirect match; loopback may differ only in the port. */
    fun redirectMatches(expected: String, actual: String?): Boolean {
        if (actual == null || actual.isEmpty()) return false
        if (expected == actual) return true
        val e = Regex("""^http://127\.0\.0\.1:(\d+)(/.*)$""").matchEntire(expected) ?: return false
        val a = Regex("""^http://127\.0\.0\.1:(\d+)(/.*)$""").matchEntire(actual) ?: return false
        return e.groupValues[2] == a.groupValues[2]
    }

    fun verify(
        req: Request,
        cb: Callback,
        usedStates: Set<String> = emptySet(),
        mutation: Mutation = Mutation.NONE,
    ): Verdict {
        if (mutation == Mutation.UNKNOWN_AS_SUCCESS) {
            return Verdict(Outcome.ACCEPTED, Reason.OK)
        }
        val method = if (mutation == Mutation.PLAIN_PKCE) Method.PLAIN else req.method
        if (method != Method.S256) return Verdict(Outcome.REJECTED, Reason.PLAIN_METHOD)
        if (req.verifier.length < VERIFIER_MIN || req.verifier.length > VERIFIER_MAX) {
            return Verdict(Outcome.REJECTED, Reason.VERIFIER_LENGTH)
        }
        if (challengeOf(req.verifier) != req.challenge) {
            return Verdict(Outcome.REJECTED, Reason.CHALLENGE_MISMATCH)
        }
        if (cb.error != null) return when (cb.error) {
            "access_denied" -> Verdict(Outcome.REJECTED, Reason.USER_DENIED)
            else -> Verdict(Outcome.REJECTED, Reason.UNKNOWN_ERROR)
        }
        if (cb.atMs > req.expiresAtMs) return Verdict(Outcome.REJECTED, Reason.EXPIRED)
        val code = cb.code
        if (code.isNullOrEmpty() || code.any { it.code < 0x20 || it == '\uFEFF' || it == '\uFFFD' }) {
            return Verdict(Outcome.REJECTED, if (code.isNullOrEmpty()) Reason.MISSING_CODE else Reason.CONTROL_CHAR)
        }
        val state = cb.state
        if (state.isNullOrEmpty()) return Verdict(Outcome.REJECTED, Reason.MISSING_STATE)
        if (state in usedStates) return Verdict(Outcome.REJECTED, Reason.STATE_REUSED)
        if (state != req.state) return Verdict(Outcome.REJECTED, Reason.STATE_MISMATCH)
        val redirectOk = when (mutation) {
            Mutation.PREFIX_REDIRECT -> redirectMatches(req.redirectUri, cb.redirectUri) ||
                (cb.redirectUri != null && cb.redirectUri.startsWith(req.redirectUri))
            else -> redirectMatches(req.redirectUri, cb.redirectUri)
        }
        if (!redirectOk) return Verdict(Outcome.REJECTED, Reason.REDIRECT_MISMATCH)
        if (mutation != Mutation.IGNORE_ISS) {
            if (cb.iss.isNullOrEmpty()) return Verdict(Outcome.REJECTED, Reason.MISSING_ISS)
            if (cb.iss != req.issuer) return Verdict(Outcome.REJECTED, Reason.ISS_MISMATCH)
        }
        return Verdict(Outcome.ACCEPTED, Reason.OK)
    }

    data class Case(val request: Request, val callback: Callback, val expected: Outcome)

    private fun randomAscii(rnd: java.util.Random, n: Int): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~"
        return buildString(n) { repeat(n) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
    }

    /** Gold labels are assigned here, independently of [verify]. */
    fun corpus(cases: Int = FULL_SUITE_CASES, seed: Long = SEED): List<Case> {
        val rnd = java.util.Random(seed)
        val out = ArrayList<Case>(cases)
        for (i in 0 until cases) {
            val verifier = randomAscii(rnd, VERIFIER_MIN + rnd.nextInt(20))
            val state = randomAscii(rnd, 32)
            val issuer = "https://issuer" + (i % 4) + ".example.com"
            val loopback = i % 3 == 0
            val redirect = if (loopback) "http://127.0.0.1:" + (40000 + i % 1000) + "/oauth2callback"
                else "com.openminis.app:/oauth2callback"
            val req = Request(
                verifier = verifier,
                challenge = challengeOf(verifier),
                method = Method.S256,
                state = state,
                redirectUri = redirect,
                issuer = issuer,
                expiresAtMs = 10_000L,
            )
            val kind = i % 16
            val cb = when (kind) {
                0 -> Callback("code$i", state, issuer, redirect, atMs = 100L)
                1 -> Callback(null, state, issuer, redirect, atMs = 100L)
                2 -> Callback("code$i", null, issuer, redirect, atMs = 100L)
                3 -> Callback("code$i", state + "x", issuer, redirect, atMs = 100L)
                4 -> Callback("code$i", state, null, redirect, atMs = 100L)
                5 -> Callback("code$i", state, "https://evil.example.com", redirect, atMs = 100L)
                6 -> Callback("code$i", state, issuer, redirect.removeSuffix("callback"), atMs = 100L)
                7 -> Callback("code$i", state, issuer, redirect + "/extra", atMs = 100L)
                8 -> Callback("code$i", state, issuer, redirect, atMs = 10_001L)
                9 -> Callback(null, state, issuer, redirect, error = "access_denied", atMs = 100L)
                10 -> Callback(null, state, issuer, redirect, error = "unknown_failure", atMs = 100L)
                11 -> Callback("code\u0000$i", state, issuer, redirect, atMs = 100L)
                12 -> Callback("\uFEFFcode$i", state, issuer, redirect, atMs = 100L)
                13 -> if (loopback) {
                    Callback("code$i", state, issuer,
                        "http://127.0.0.1:" + (41000 + i % 1000) + "/oauth2callback", atMs = 100L)
                } else {
                    Callback("code$i", state, issuer, "com.other.app:/oauth2callback", atMs = 100L)
                }
                14 -> Callback("code$i", state + "Z", issuer, redirect, atMs = 100L)
                else -> Callback("code$i", state, issuer, redirect, atMs = 100L)
            }
            // Independent label: ONLY kind 0, 13(loopback port variance) and 15 are acceptable.
            val expected = when (kind) {
                0, 15 -> Outcome.ACCEPTED
                13 -> if (loopback) Outcome.ACCEPTED else Outcome.REJECTED
                else -> Outcome.REJECTED
            }
            out.add(Case(req, cb, expected))
        }
        return out
    }

    data class Report(
        val cases: Int,
        val accepted: Int,
        val rejected: Int,
        val labelMismatches: Int,
        val mutationRed: Map<Mutation, Boolean>,
    ) {
        val clean: Boolean get() =
            labelMismatches == 0 && accepted > 0 && rejected > 0 &&
                mutationRed.values.all { it } && cases > 0
    }

    fun evaluate(cases: Int = STARTUP_CASES, seed: Long = SEED): Report {
        val corpus = corpus(cases, seed)
        var accepted = 0
        var rejected = 0
        var mismatches = 0
        for (c in corpus) {
            val v = verify(c.request, c.callback)
            if (v.outcome == Outcome.ACCEPTED) accepted++ else rejected++
            if (v.outcome != c.expected) mismatches++
        }
        val red = LinkedHashMap<Mutation, Boolean>()
        for (m in Mutation.values()) {
            if (m == Mutation.NONE) continue
            red[m] = corpus.any { c ->
                verify(c.request, c.callback, mutation = m).outcome != c.expected
            }
        }
        return Report(cases, accepted, rejected, mismatches, red)
    }

    fun line(): String {
        val r = evaluate()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_cases\":").append(r.cases)
            append(",\"full_suite_cases\":").append(FULL_SUITE_CASES)
            append(",\"accepted\":").append(r.accepted)
            append(",\"rejected\":").append(r.rejected)
            append(",\"label_mismatches\":").append(r.labelMismatches)
            append(",\"pkce_plain_red\":").append(r.mutationRed[Mutation.PLAIN_PKCE])
            append(",\"prefix_redirect_red\":").append(r.mutationRed[Mutation.PREFIX_REDIRECT])
            append(",\"ignore_iss_red\":").append(r.mutationRed[Mutation.IGNORE_ISS])
            append(",\"unknown_as_success_red\":").append(r.mutationRed[Mutation.UNKNOWN_AS_SUCCESS])
            append(",\"rfc9207_iss_bound\":true")
            append(",\"rfc8252_loopback_host\":\"").append(LOOPBACK_HOST).append('"')
            append(",\"evidence_note\":\"jvm-gold-label-independent-of-verifier-no-real-account\"")
            append('}')
        }
    }
}
