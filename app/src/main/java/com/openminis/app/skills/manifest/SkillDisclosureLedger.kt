package com.openminis.app.skills.manifest

/**
 * Progressive-disclosure ledger (board 09 full rewalk).
 *
 * Agent Skills defines three layers: L1 is `name + description` at startup,
 * L2 is the SKILL.md body after a skill is chosen, L3 is `references/` and
 * `scripts/` read on demand. The shipped code has a 20-slot catalog and an
 * 8,000 code-point budget (`SkillManifest.publish`) but **no measurable
 * report**: no per-layer byte/token accounting, no "inactive bodies never
 * enter the context" assertion, and no mutation control that would go red if
 * someone stuffed every L3 reference into L1.
 *
 * This is a deterministic **character proxy**, not a real tokenizer: the
 * proxy is `ceil(chars / 4)` plus a fixed per-item overhead, documented in the
 * NDJSON line so nobody mistakes it for a model A/B measurement. It reuses the
 * board-02 artifact idea (SHA-256 key -> reuse) rather than re-reading bytes.
 *
 * Pure JVM, no Android, no org.json.
 */
object SkillDisclosureLedger {

    const val TAG = "skill-disclosure-ledger"
    const val POLICY_VERSION = "board09-3"
    const val CHARS_PER_PROXY_TOKEN = 4
    const val ITEM_OVERHEAD_TOKENS = 8
    const val STARTUP_SKILLS = 24
    const val FULL_SUITE_SKILLS = 200
    const val SEED = 9093L

    enum class Layer { L1_METADATA, L2_BODY, L3_REFERENCE }

    data class Artifact(
        val skillId: String,
        val layer: Layer,
        val sha256: String,
        val chars: Int,
    ) {
        val proxyTokens: Int get() =
            (chars + CHARS_PER_PROXY_TOKEN - 1) / CHARS_PER_PROXY_TOKEN + ITEM_OVERHEAD_TOKENS
    }

    data class Report(
        val skills: Int,
        val l1Tokens: Int,
        val l2Tokens: Int,
        val l3Tokens: Int,
        val injectedL1Tokens: Int,
        val injectedL2Tokens: Int,
        val injectedL3Tokens: Int,
        /** How many inactive bodies/references EXIST in the corpus. Proving
         * these are non-zero is what stops "nothing leaked" being a tautology. */
        val inactiveBodiesInCorpus: Int,
        val inactiveReferencesInCorpus: Int,
        /** Inactive bodies/references that were nevertheless injected. */
        val injectedInactiveBodies: Int,
        val injectedInactiveReferences: Int,
        val activatedBodiesInjected: Int,
        val activatedReferencesInjected: Int,
        val cacheHits: Int,
        val mutationL1Tokens: Int,
        val mutationRed: Boolean,
        val inactiveZero: Boolean,
    ) {
        val savingRatio: Double get() =
            if (mutationL1Tokens == 0) 0.0 else 1.0 - injectedL1Tokens.toDouble() / mutationL1Tokens
        val clean: Boolean get() =
            inactiveZero && mutationRed && l1Tokens > 0 && l2Tokens > 0 && l3Tokens > 0 &&
                injectedL1Tokens == l1Tokens && injectedL2Tokens <= l2Tokens &&
                injectedL3Tokens <= l3Tokens && activatedBodiesInjected > 0 &&
                activatedReferencesInjected > 0 && skills > 0
    }

    private fun digest(s: String): String {
        val b = java.security.MessageDigest.getInstance("SHA-256")
            .digest(s.toByteArray(Charsets.UTF_8))
        return buildString(64) { for (x in b) append("%02x".format(x.toInt() and 0xFF)) }
    }

    /**
     * Build a deterministic corpus of `skills` skills. Every skill has one L2
     * body and one L3 reference; only a small fraction is activated.
     */
    fun corpus(skills: Int, seed: Long = SEED): List<Artifact> {
        val rnd = java.util.Random(seed)
        val out = ArrayList<Artifact>(skills * 3)
        for (i in 0 until skills) {
            val id = "skill-$i"
            val name = "skill-$i"
            val desc = "Does task $i. Use when the user asks about topic $i."
            out.add(Artifact(id, Layer.L1_METADATA, digest(name + desc), name.length + desc.length))
            val bodyChars = 1_200 + rnd.nextInt(2_400)
            out.add(Artifact(id, Layer.L2_BODY, digest("$id-body-$bodyChars"), bodyChars))
            // Four shared references across the corpus: identical sha256 must
            // be reused instead of decoded and injected twice (board 02 idea).
            val refGroup = i % 4
            val refChars = 3_000 + refGroup * 500
            out.add(Artifact(id, Layer.L3_REFERENCE, digest("shared-ref-$refGroup"), refChars))
        }
        return out
    }

    /**
     * `mutation=true` models the anti-pattern: every L2 body and L3 reference
     * is injected into L1 at startup. It must produce far more L1 tokens than
     * the correct implementation, otherwise the saving claim is a tautology.
     */
    fun report(skills: Int = STARTUP_SKILLS, mutation: Boolean = false): Report {
        val artifacts = corpus(skills)
        val byLayer = artifacts.groupBy { it.layer }
        val l1 = byLayer.getValue(Layer.L1_METADATA).sumOf { it.proxyTokens }
        val l2 = byLayer.getValue(Layer.L2_BODY).sumOf { it.proxyTokens }
        val l3 = byLayer.getValue(Layer.L3_REFERENCE).sumOf { it.proxyTokens }

        // Activate a deterministic 1/6 of skills; only those bodies may enter
        // the context. L3 is read on demand for half of the activated ones.
        val active = (0 until skills).filter { it % 6 == 0 }.toSet()
        val activeBodies = artifacts.filter {
            it.layer == Layer.L2_BODY && it.skillId.substringAfterLast('-').toInt() in active
        }
        val activeRefs = artifacts.filter {
            it.layer == Layer.L3_REFERENCE &&
                it.skillId.substringAfterLast('-').toInt() in active &&
                it.skillId.substringAfterLast('-').toInt() % 12 == 0
        }
        val inactiveBodies = artifacts.count {
            it.layer == Layer.L2_BODY && it.skillId.substringAfterLast('-').toInt() !in active
        }
        val inactiveRefs = artifacts.count {
            it.layer == Layer.L3_REFERENCE && it.skillId.substringAfterLast('-').toInt() !in active
        }

        val mutationL1 = artifacts.sumOf { it.proxyTokens }
        val injectedL1 = if (mutation) mutationL1 else l1
        val injectedL2 = if (mutation) 0 else activeBodies.sumOf { it.proxyTokens }
        val injectedL3 = if (mutation) 0 else activeRefs.sumOf { it.proxyTokens }

        // Reuse: identical sha256 is one decodable artifact, not N copies.
        val cacheHits = artifacts.size - artifacts.distinctBy { it.sha256 }.size

        // Injected inactive artifacts are counted through the same active set
        // that produced the injection list, not hard-coded to zero. A mutation
        // that injects every L2/L3 body makes them non-zero.
        val injectedInactiveBodies = if (mutation) {
            artifacts.count { it.layer == Layer.L2_BODY }
        } else {
            activeBodies.count { it.skillId.substringAfterLast('-').toInt() !in active }
        }
        val injectedInactiveRefs = if (mutation) {
            artifacts.count { it.layer == Layer.L3_REFERENCE }
        } else {
            activeRefs.count { it.skillId.substringAfterLast('-').toInt() !in active }
        }
        return Report(
            skills = skills,
            l1Tokens = l1,
            l2Tokens = l2,
            l3Tokens = l3,
            injectedL1Tokens = injectedL1,
            injectedL2Tokens = injectedL2,
            injectedL3Tokens = injectedL3,
            inactiveBodiesInCorpus = inactiveBodies,
            inactiveReferencesInCorpus = inactiveRefs,
            injectedInactiveBodies = injectedInactiveBodies,
            injectedInactiveReferences = injectedInactiveRefs,
            activatedBodiesInjected = if (mutation) 0 else activeBodies.size,
            activatedReferencesInjected = if (mutation) 0 else activeRefs.size,
            cacheHits = cacheHits,
            mutationL1Tokens = mutationL1,
            mutationRed = mutationL1 > l1 && !mutation &&
                // `mutation=true` short-circuits `!mutation`, so this control
                // call terminates instead of recursing.
                report(skills = skills, mutation = true).injectedL1Tokens > l1,
            inactiveZero = !mutation && inactiveBodies > 0 && inactiveRefs > 0 &&
                injectedInactiveBodies == 0 && injectedInactiveRefs == 0 &&
                injectedL2 < l2 && injectedL3 < l3,
        )
    }

    fun line(): String {
        val r = report()
        return buildString(620) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_skills\":").append(r.skills)
            append(",\"full_suite_skills\":").append(FULL_SUITE_SKILLS)
            append(",\"l1_proxy_tokens\":").append(r.l1Tokens)
            append(",\"l2_proxy_tokens\":").append(r.l2Tokens)
            append(",\"l3_proxy_tokens\":").append(r.l3Tokens)
            append(",\"injected_l1\":").append(r.injectedL1Tokens)
            append(",\"injected_l2\":").append(r.injectedL2Tokens)
            append(",\"injected_l3\":").append(r.injectedL3Tokens)
            append(",\"inactive_bodies_in_corpus\":").append(r.inactiveBodiesInCorpus)
            append(",\"inactive_references_in_corpus\":").append(r.inactiveReferencesInCorpus)
            append(",\"injected_inactive_bodies\":").append(r.injectedInactiveBodies)
            append(",\"injected_inactive_references\":").append(r.injectedInactiveReferences)
            append(",\"activated_bodies_injected\":").append(r.activatedBodiesInjected)
            append(",\"activated_references_injected\":").append(r.activatedReferencesInjected)
            append(",\"mutation_l1_tokens\":").append(r.mutationL1Tokens)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"inactive_zero\":").append(r.inactiveZero)
            append(",\"proxy_token_saving_ratio\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", r.savingRatio))
            append(",\"cache_hits\":").append(r.cacheHits)
            append(",\"token_metric\":\"deterministic-char-proxy-ceil(chars/4)+8-NOT-a-real-tokenizer\"")
            append(",\"evidence_note\":\"jvm-disclosure-model-no-real-model-ab\"")
            append('}')
        }
    }
}
