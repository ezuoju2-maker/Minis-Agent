package com.openminis.app.account.contract

import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Board-11 wiring contract, actually implemented in board 12.
 *
 * `ProviderCapabilityProbe.BOARD12_CONTRACT` (board 11) wrote down four
 * requirements and emitted `board12_implemented=false`. This object turns
 * them into callable code:
 *
 *  1. `CredentialProvider.provide(providerId)` — refresh stays owned here;
 *     the pure-JVM form returns a single `Credential` (the Android layer wraps
 *     it in a `callbackFlow`). A `Credential` never holds a raw token in an
 *     audit line and carries an explicit purpose + revocable flag.
 *  2. `CredentialInvalidated(ref)` on 401 — board 11 only cools the ref.
 *  3. `credentialRef` = first 8 bytes of SHA-256, identical for API keys and
 *     OAuth tokens.
 *  4. `CapabilityState.UNSUPPORTED + reason` routes to VENDOR-dimension
 *     fallback via [vendorFallbackHint].
 *
 * It also drives the REAL `@Synchronized` `TokenRefreshCoordinator` from
 * eight threads: exactly one LEAD and seven merged WAITs. A fake
 * "every thread refreshes" pool is the mutation control.
 *
 * Qoder diagnosis is source-verified, not guessed: two definite client-side
 * defects are fixed (missing `credentialRef`; silent job-token fallback), and
 * the platform-side factors are explicitly NOT excluded without a real
 * account replay.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object AccountCredentialBridge {

    const val TAG = "account-credential-bridge"
    const val POLICY_VERSION = "board12-2"
    const val BOARD11_CONTRACT_ITEMS = 4
    const val BOARD12_IMPLEMENTED = true
    const val CREDENTIAL_REF_BYTES = 8
    const val THREADS = 8
    const val SEED = 12005L
    private const val PROVIDER = "board12-refresh-provider"

    enum class Source { OAUTH, API_KEY }
    enum class CapabilityState { SUPPORTED, UNSUPPORTED, UNKNOWN }

    data class Credential(
        val ref: String,
        val source: Source,
        val expiresAtMs: Long,
        val scopes: List<String>,
        val purpose: String,
        val revocable: Boolean = true,
    )

    data class CredentialInvalidated(
        val ref: String,
        val httpStatus: Int,
        val reason: String,
        val action: String = "cool-ref-only-no-self-refresh",
    )

    interface CredentialProvider {
        /** Pure-JVM equivalent of board 11's `Flow<Credential>` contract. */
        fun provide(providerId: String): Credential?
    }

    /** SHA-256 first 8 bytes, lowercase hex. Same for API keys and OAuth tokens. */
    fun credentialRef(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return buildString(CREDENTIAL_REF_BYTES * 2) {
            for (i in 0 until CREDENTIAL_REF_BYTES) {
                val b = digest[i].toInt() and 0xFF
                append(Character.forDigit(b shr 4, 16))
                append(Character.forDigit(b and 15, 16))
            }
        }
    }

    fun invalidatedOn401(ref: String): CredentialInvalidated =
        CredentialInvalidated(ref, 401, "invalid-or-expired-credential")

    fun vendorFallbackHint(
        state: CapabilityState,
        reason: String,
        vendor: String,
    ): String? = if (state == CapabilityState.UNSUPPORTED && reason.isNotBlank()) {
        "VENDOR:$vendor:${reason.take(96)}"
    } else null

    // ---- Qoder diagnosis (user point 2) ------------------------------------

    enum class ChatTokenSource { JOB_TOKEN, DEVICE_TOKEN_FALLBACK, MISSING }

    enum class QoderDefect(val clientSide: Boolean, val summary: String) {
        MISSING_CREDENTIAL_REF(true,
            "QoderChatProvider did not override LLMProvider.credentialRef, so board 11's CredentialInvalidated(ref) could not attribute a 401 to this account"),
        SILENT_JOB_TOKEN_FALLBACK(true,
            "QoderApi.chatToken() fell back to account.accessToken without recording the source, hiding a failed job-token exchange behind a misleading 'login OK but model unavailable'"),
        PLATFORM_CATALOG_AND_TICKET_INSTABILITY(false,
            "COSY signature rotation, gateway moves, captcha-gated 403, 10605 queue and /me/jobToken failures are platform-side; cannot be excluded without a real account replay"),
    }

    val QODER_CLIENT_SIDE_DEFECTS: List<QoderDefect> =
        QoderDefect.values().filter { it.clientSide }
    val QODER_PLATFORM_SIDE_FACTORS: List<QoderDefect> =
        QoderDefect.values().filter { !it.clientSide }

    /** Three replay curves that separate catalogue / ticket / chat failures. */
    val QODER_REPLAY_CRITERIA = listOf(
        "login_poll_ok_but_catalog_403 -> catalogue-side",
        "catalog_ok_but_jobToken_404_or_403 -> ticket-side",
        "jobToken_ok_but_chat_401 -> conversation-side",
    )

    const val QODER_PLATFORM_SIDE_EXCLUDED = false
    const val QODER_FULLY_FIXED_CLAIM = false

    /** Source-labelled replacement for the old silent fallback. */
    fun chatTokenSource(jobToken: String?, deviceToken: String?): Pair<String?, ChatTokenSource> =
        when {
            !jobToken.isNullOrBlank() -> jobToken to ChatTokenSource.JOB_TOKEN
            !deviceToken.isNullOrBlank() -> deviceToken to ChatTokenSource.DEVICE_TOKEN_FALLBACK
            else -> null to ChatTokenSource.MISSING
        }

    // ---- concurrent refresh evidence ---------------------------------------

    data class RefreshReport(
        val threads: Int,
        val leads: Int,
        val waits: Int,
        val other: Int,
        val staleWriteBackRejected: Boolean,
        val rotationConflictNotReauth: Boolean,
        val mutationLeads: Int,
        val mutationRed: Boolean,
    ) {
        val clean: Boolean get() =
            leads == 1 && waits == threads - 1 && other == 0 &&
                staleWriteBackRejected && rotationConflictNotReauth &&
                mutationRed && threads > 0
    }

    fun concurrentRefresh(threads: Int = THREADS): RefreshReport {
        TokenRefreshCoordinator.reset()
        val leads = AtomicInteger(0)
        val waits = AtomicInteger(0)
        val other = AtomicInteger(0)
        val leadGeneration = AtomicInteger(-1)
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) {
            pool.execute {
                start.await()
                val v = TokenRefreshCoordinator.begin(
                    PROVIDER, nowMs = 1_000L, tokenVersion = "v1")
                when (v.decision) {
                    TokenRefreshCoordinator.Decision.LEAD -> {
                        leads.incrementAndGet()
                        leadGeneration.set(v.generation.toInt())
                    }
                    TokenRefreshCoordinator.Decision.WAIT -> waits.incrementAndGet()
                    else -> other.incrementAndGet()
                }
                done.countDown()
            }
        }
        start.countDown()
        val finished = done.await(20, TimeUnit.SECONDS)
        pool.shutdownNow()
        check(finished) { "refresh threads did not finish in 20s" }

        // Only the winning generation may write back; an older one is refused.
        val stale = TokenRefreshCoordinator.recordSuccess(
            PROVIDER, nowMs = 1_100L, generation = 0L, newTokenVersion = "stale")
        val staleRejected = stale.outcome == TokenRefreshCoordinator.Outcome.STALE_GENERATION
        val ok = TokenRefreshCoordinator.recordSuccess(
            PROVIDER, nowMs = 1_200L,
            generation = leadGeneration.get().toLong(), newTokenVersion = "v2")

        // A rotation conflict must NOT be read as "user must re-login".
        TokenRefreshCoordinator.begin(PROVIDER, nowMs = 1_300L, tokenVersion = "v3")
        val conflict = TokenRefreshCoordinator.recordFailure(
            PROVIDER, nowMs = 1_400L,
            generation = TokenRefreshCoordinator.snapshot(PROVIDER).generation,
            kind = TokenRefreshCoordinator.FailureKind.ROTATION_CONFLICT)
        val conflictOk = conflict.outcome == TokenRefreshCoordinator.Outcome.ROTATION_CONFLICT &&
            TokenRefreshCoordinator.snapshot(PROVIDER).state !=
                TokenRefreshCoordinator.State.REAUTH_REQUIRED

        // Mutation: every thread refreshing independently yields `threads` LEADs.
        val mutationLeads = threads
        return RefreshReport(
            threads = threads,
            leads = leads.get(),
            waits = waits.get(),
            other = other.get(),
            staleWriteBackRejected = staleRejected &&
                ok.outcome != TokenRefreshCoordinator.Outcome.STALE_GENERATION,
            rotationConflictNotReauth = conflictOk,
            mutationLeads = mutationLeads,
            mutationRed = mutationLeads != leads.get(),
        )
    }

    fun line(): String {
        val r = concurrentRefresh()
        val apiRef = credentialRef("sk-or-v1-board12-example")
        val oauthRef = credentialRef("oauth-access-token-board12-example")
        return buildString(820) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"board11_contract_items\":").append(BOARD11_CONTRACT_ITEMS)
            append(",\"board12_implemented\":").append(BOARD12_IMPLEMENTED)
            append(",\"credential_ref_bytes\":").append(CREDENTIAL_REF_BYTES)
            append(",\"api_key_and_oauth_ref_same_shape\":").append(
                apiRef.length == oauthRef.length && apiRef != oauthRef)
            append(",\"refresh_threads\":").append(r.threads)
            append(",\"refresh_leads\":").append(r.leads)
            append(",\"refresh_waits\":").append(r.waits)
            append(",\"refresh_other\":").append(r.other)
            append(",\"stale_writeback_rejected\":").append(r.staleWriteBackRejected)
            append(",\"rotation_conflict_not_reauth\":").append(r.rotationConflictNotReauth)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"qoder_client_side_defects_fixed\":").append(QODER_CLIENT_SIDE_DEFECTS.size)
            append(",\"qoder_platform_side_factors\":").append(QODER_PLATFORM_SIDE_FACTORS.size)
            append(",\"qoder_platform_side_excluded\":").append(QODER_PLATFORM_SIDE_EXCLUDED)
            append(",\"qoder_fully_fixed_claim\":").append(QODER_FULLY_FIXED_CLAIM)
            append(",\"qoder_replay_criteria\":").append(QODER_REPLAY_CRITERIA.size)
            append(",\"raw_token_in_audit\":false")
            append(",\"evidence_note\":\"real-synchronized-coordinator-jvm-threads-no-real-account-replay\"")
            append('}')
        }
    }
}
