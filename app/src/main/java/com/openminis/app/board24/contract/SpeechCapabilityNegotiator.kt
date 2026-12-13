package com.openminis.app.board24.contract

/**
 * 24-A: speech capability negotiation, offline degrade truth table and a
 * reentrant release ledger for audio focus / recogniser handles.
 *
 * Decision layer only: it does not touch `SpeechRecognizer`, TTS or any
 * Android handle. Unknown/no-evidence states return NEEDS_EVIDENCE rather
 * than ALLOWED, matching the shipped security contract's posture.
 *
 * Pure JVM: no Android, no org.json.
 */
object SpeechCapabilityNegotiator {

    const val TAG = "speech-capability-negotiator"
    const val POLICY_VERSION = "board24-2"
    /** 3 offline-pack x 4 recognizer x 3 network x 3 audio-focus = 108. */
    val COMBINATIONS: Int get() = OfflinePack.values().size *
        Recognizer.values().size * Network.values().size * AudioFocus.values().size

    enum class OfflinePack { PRESENT, ABSENT, UNKNOWN }
    enum class Recognizer { READY, BUSY, ERROR, UNKNOWN }
    enum class Network { AVAILABLE, RESTRICTED, UNKNOWN }
    enum class AudioFocus { GRANTED, DENIED, UNKNOWN }

    enum class State { READY, DEGRADED, BLOCKED, NEEDS_EVIDENCE }

    data class Input(val offlinePack: OfflinePack, val recognizer: Recognizer,
        val network: Network, val audioFocus: AudioFocus)

    data class Decision(val state: State, val localOnly: Boolean,
        val releaseRequired: Boolean, val reason: String)

    fun decide(i: Input): Decision {
        if (i.offlinePack == OfflinePack.UNKNOWN ||
            i.recognizer == Recognizer.UNKNOWN ||
            i.network == Network.UNKNOWN ||
            i.audioFocus == AudioFocus.UNKNOWN) {
            return Decision(State.NEEDS_EVIDENCE, true, true,
                "unknown-capability-needs-evidence-not-allowed")
        }
        if (i.audioFocus == AudioFocus.DENIED || i.recognizer == Recognizer.ERROR) {
            return Decision(State.BLOCKED, true, true,
                "audio-focus-denied-or-recognizer-error")
        }
        if (i.offlinePack == OfflinePack.ABSENT &&
            i.network == Network.RESTRICTED) {
            return Decision(State.BLOCKED, true, true,
                "offline-pack-absent-and-cloud-restricted-no-silent-fallback")
        }
        if (i.offlinePack == OfflinePack.ABSENT ||
            i.recognizer == Recognizer.BUSY) {
            return Decision(State.DEGRADED, false, true,
                "degrade-to-network-or-deferred-recognition")
        }
        return Decision(State.READY, true, true, "on-device-recognition-ready")
    }

    /** reentrant release ledger: onError must bring the balance back to 0 */
    class ReleaseLedger {
        private val held = LinkedHashSet<String>()
        var balance: Int = 0; private set
        var duplicateReleases: Int = 0; private set

        fun acquire(id: String): Boolean {
            if (!held.add(id)) return false
            balance++
            return true
        }

        fun release(id: String): Boolean {
            if (!held.remove(id)) { duplicateReleases++; return false }
            balance--
            return true
        }

        fun onError(): Int {
            for (id in held.toSet()) release(id)
            return balance
        }
    }

    fun allCombinations(): List<Decision> = buildList {
        for (p in OfflinePack.values()) for (r in Recognizer.values())
            for (n in Network.values()) for (f in AudioFocus.values())
                add(decide(Input(p, r, n, f)))
    }

    fun invariants(c: List<Decision> = allCombinations()): List<String> = buildList {
        if (c.size != COMBINATIONS) add("COMBINATION_COUNT:" + c.size)
        for ((i, d) in c.withIndex()) {
            if (d.state == State.NEEDS_EVIDENCE && !d.localOnly)
                add("UNKNOWN_NOT_LOCAL_ONLY:" + i)
            if (d.state == State.BLOCKED && d.localOnly == false)
                add("BLOCKED_MAY_USE_CLOUD:" + i)
            if (!d.releaseRequired) add("NO_RELEASE_ON_STATE:" + i)
        }
        if (c.none { it.state == State.NEEDS_EVIDENCE }) add("NO_UNKNOWN_CASE")
        if (c.none { it.state == State.BLOCKED }) add("NO_BLOCKED_CASE")
    }

    fun line(): String {
        val c = allCombinations()
        val ledger = ReleaseLedger()
        ledger.acquire("audio-focus")
        ledger.acquire("recognizer")
        val afterError = ledger.onError()
        val dup = ledger.release("recognizer")
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"combinations\":").append(c.size)
            append(",\"ready\":").append(c.count { it.state == State.READY })
            append(",\"degraded\":").append(c.count { it.state == State.DEGRADED })
            append(",\"blocked\":").append(c.count { it.state == State.BLOCKED })
            append(",\"needs_evidence\":").append(
                c.count { it.state == State.NEEDS_EVIDENCE })
            append(",\"release_balance_after_error\":").append(afterError)
            append(",\"duplicate_release_rejected\":").append(!dup)
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"hot_path_installed\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
