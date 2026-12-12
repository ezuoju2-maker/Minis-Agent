package com.openminis.app.devicecontrol

/**
 * Quantified evidence for device-control actionability and node identity.
 *
 * Board 07 full rewalk read the shipped kernel and found two gaps: there is
 * no re-runnable report for the pre-action checks (visible / enabled /
 * clickable / bounds / occlusion / password), and `InteractiveIndex.sameNode`
 * compares only `NodeRef.key()`. That key is built from a *normalised label*,
 * so a list reorder that keeps the same labels can pass as "same node" even
 * though a different row is now under the finger. There is no epoch in
 * `NodeRef`, and no 100-case reorder report.
 *
 * This object supplies both reports plus a resolver that binds a ref to an
 * explicit `identity` and `epoch`. It also reports the legacy key-collision
 * rate as a control: a "100% detected" claim is worthless if the fixture has
 * no true-reorder cases, so every report separates true-stale, true-same,
 * false-stale and false-same, and an always-OK mutation must go red.
 *
 * Pure JVM, deterministic, no Android, no org.json, no network.
 */
object DeviceActionEvidence {

    const val TAG = "device-action-evidence"
    const val POLICY_VERSION = "board07-2"
    const val STARTUP_SAMPLES = 2_000
    const val FULL_SUITE_SAMPLES = 10_000
    const val REORDER_CASES = 100
    const val SEED = 7071L

    enum class Verdict { ALLOW, DENY }

    /** A node as seen by the host layer; no live Binder handle. */
    data class UiNode(
        val identity: String,
        val epoch: Int,
        val label: String,
        val visible: Boolean,
        val enabled: Boolean,
        val clickable: Boolean,
        val boundsValid: Boolean,
        val occluded: Boolean,
        val password: Boolean,
        val siblingOrdinal: Int = 0,
    ) {
        /**
         * Approximation of `NodeRef.key()`: window/pkg/class/resource are
         * unchanged here, so the parts that can move are the normalised label
         * and the sibling ordinal. Keeping the ordinal in the key means the
         * legacy check DOES catch some reorders — only the ones where the
         * ordinal also changed. A report where every stale case collided would
         * be a constructed tautology, not evidence.
         */
        fun legacyKey(): String = NodeRef.normalizeLabel(label) + "|" +
            boundsValid + "|" + clickable + "|" + siblingOrdinal
    }

    data class ActionabilityReport(
        val samples: Int,
        val violations: Int,
        val expectedAllow: Int,
        val actualAllow: Int,
        val expectedDeny: Int,
        val actualDeny: Int,
        val allDenyTautology: Boolean,
        val allAllowTautology: Boolean,
        val mutationRed: Boolean,
        val crashCount: Int,
    ) {
        val clean: Boolean get() =
            violations == 0 && !allDenyTautology && !allAllowTautology &&
                mutationRed && crashCount == 0 && actualAllow > 0 && actualDeny > 0
    }

    data class ReorderReport(
        val cases: Int,
        val staleCases: Int,
        val staleDetected: Int,
        val sameCases: Int,
        val sameAccepted: Int,
        val falseStale: Int,
        val falseSame: Int,
        val legacyKeyCollisions: Int,
        val mutationRed: Boolean,
    ) {
        val clean: Boolean get() =
            staleDetected == staleCases && sameAccepted == sameCases &&
                falseStale == 0 && falseSame == 0 && mutationRed &&
                legacyKeyCollisions > 0
    }

    /** Independent pre-action check. `mutation=true` always allows. */
    fun check(node: UiNode, mutation: Boolean = false): Pair<Verdict, String> {
        if (mutation) return Verdict.ALLOW to "mutation-all-allow"
        return when {
            !node.visible -> Verdict.DENY to "not-visible"
            !node.enabled -> Verdict.DENY to "not-enabled"
            !node.clickable -> Verdict.DENY to "not-clickable"
            !node.boundsValid -> Verdict.DENY to "invalid-bounds"
            node.occluded -> Verdict.DENY to "occluded"
            node.password -> Verdict.DENY to "password-field"
            else -> Verdict.ALLOW to "actionable"
        }
    }

    data class Ref(val frameId: String, val index: Int, val identity: String, val epoch: Int)

    /** Identity + epoch resolver: a redraw or reorder invalidates the ref. */
    class RefResolver {
        private val lock = Any()
        private val frames = HashMap<String, List<Ref>>()
        private val epochs = HashMap<String, Int>()

        fun publish(frameId: String, refs: List<Ref>, epoch: Int) = synchronized(lock) {
            frames[frameId] = refs.toList()
            epochs[frameId] = epoch
        }

        /**
         * OK only when identity AND epoch both match. A reorder with the same
         * labels but new identities must come back STALE.
         */
        fun resolve(
            frameId: String,
            index: Int,
            current: UiNode,
            epoch: Int,
            mutation: Boolean = false,
        ): Verdict = synchronized(lock) {
            if (mutation) return@synchronized Verdict.ALLOW
            val refs = frames[frameId] ?: return@synchronized Verdict.DENY
            val original = refs.getOrNull(index) ?: return@synchronized Verdict.DENY
            val publishedEpoch = epochs[frameId] ?: return@synchronized Verdict.DENY
            if (publishedEpoch != epoch) return@synchronized Verdict.DENY
            if (original.identity != current.identity) return@synchronized Verdict.DENY
            if (original.epoch != current.epoch) return@synchronized Verdict.DENY
            Verdict.ALLOW
        }
    }

    private fun randomNode(rnd: java.util.Random, expectAllow: Boolean): UiNode {
        // The generator's intent is the oracle; the checked path is `check()`.
        // This is not "both sides from the tested path": the expectation is
        // fixed by construction before any decision is made.
        val identity = "n" + rnd.nextInt(100_000)
        return UiNode(
            identity = identity,
            epoch = 1,
            label = "Item " + rnd.nextInt(50),
            visible = if (expectAllow) true else rnd.nextBoolean(),
            enabled = if (expectAllow) true else rnd.nextBoolean(),
            clickable = if (expectAllow) true else rnd.nextBoolean(),
            boundsValid = if (expectAllow) true else rnd.nextBoolean(),
            occluded = if (expectAllow) false else rnd.nextBoolean(),
            password = if (expectAllow) false else rnd.nextBoolean(),
        )
    }

    private fun isActionableByConstruction(n: UiNode): Boolean =
        n.visible && n.enabled && n.clickable && n.boundsValid && !n.occluded && !n.password

    fun actionability(
        samples: Int = STARTUP_SAMPLES,
        seed: Long = SEED,
        mutation: Boolean = false,
    ): ActionabilityReport {
        require(samples > 0) { "samples must be positive" }
        val rnd = java.util.Random(seed)
        var violations = 0
        var crashes = 0
        var expectedAllow = 0
        var actualAllow = 0
        var expectedDeny = 0
        var actualDeny = 0
        repeat(samples) { i ->
            // Half are intentionally action-attributable, half are not. A
            // generator that produced only one class would be a tautology.
            val wantAllow = i % 2 == 0
            val node = if (wantAllow) {
                randomNode(rnd, expectAllow = true)
            } else {
                // Guarantee at least one failing condition.
                var n = randomNode(rnd, expectAllow = true)
                when (rnd.nextInt(6)) {
                    0 -> n = n.copy(visible = false)
                    1 -> n = n.copy(enabled = false)
                    2 -> n = n.copy(clickable = false)
                    3 -> n = n.copy(boundsValid = false)
                    4 -> n = n.copy(occluded = true)
                    else -> n = n.copy(password = true)
                }
                n
            }
            if (wantAllow) {
                if (!isActionableByConstruction(node)) {
                    throw AssertionError("generator produced a broken allow sample")
                }
                expectedAllow++
            } else {
                if (isActionableByConstruction(node)) {
                    throw AssertionError("generator produced a broken deny sample")
                }
                expectedDeny++
            }
            val (v) = try {
                check(node, mutation)
            } catch (t: Throwable) {
                crashes++
                return@repeat
            }
            if (v == Verdict.ALLOW) actualAllow++ else actualDeny++
            val want = if (wantAllow) Verdict.ALLOW else Verdict.DENY
            if (v != want) violations++
        }
        val allDeny = actualAllow == 0
        val allAllow = actualDeny == 0
        return ActionabilityReport(
            samples = samples,
            violations = violations,
            expectedAllow = expectedAllow,
            actualAllow = actualAllow,
            expectedDeny = expectedDeny,
            actualDeny = actualDeny,
            allDenyTautology = allDeny,
            allAllowTautology = allAllow,
            mutationRed = !mutation && mutationGoesRed(seed),
            crashCount = crashes,
        )
    }

    private fun mutationGoesRed(seed: Long): Boolean =
        actionability(samples = 64, seed = seed, mutation = true).violations > 0

    /**
     * 100 deterministic reorder cases. Half keep identity and epoch (true
     * same), half reorder and bump identity/epoch (true stale). The legacy
     * `NodeRef.key()` comparison is reported as a control: it must collide on
     * at least one true-stale case, otherwise the new resolver is not proving
     * anything the old one lacked.
     */
    fun reorder(cases: Int = REORDER_CASES, seed: Long = SEED): ReorderReport {
        val rnd = java.util.Random(seed)
        var staleCases = 0
        var staleDetected = 0
        var sameCases = 0
        var sameAccepted = 0
        var falseStale = 0
        var falseSame = 0
        var legacyCollisions = 0
        val labels = listOf("Alpha", "Beta", "Gamma", "Delta", "Epsilon")
        for (c in 0 until cases) {
            val isStale = c % 2 == 0
            val count = 4 + rnd.nextInt(4)
            val base = (0 until count).map { i ->
                UiNode(
                    identity = "id-$c-$i",
                    epoch = 1,
                    label = labels[i % labels.size],
                    visible = true, enabled = true, clickable = true,
                    boundsValid = true, occluded = false, password = false,
                    siblingOrdinal = i,
                )
            }
            val resolver = RefResolver()
            resolver.publish("frame-$c", base.mapIndexed { i, n ->
                Ref("frame-$c", i, n.identity, n.epoch)
            }, epoch = 1)
            val index = rnd.nextInt(count)
            val original = base[index]
            // Half of the true-stale cases also move the sibling ordinal (the
            // legacy key would catch those); the other half keep it, so the
            // legacy key collides. Both must be caught by identity+epoch.
            val ordinalChanged = isStale && (c % 4 == 0)
            val current = if (isStale) {
                original.copy(
                    identity = "id-$c-$index-reordered",
                    epoch = 2,
                    siblingOrdinal = if (ordinalChanged) original.siblingOrdinal + 1 else original.siblingOrdinal,
                )
            } else {
                original.copy()
            }
            val verdict = resolver.resolve("frame-$c", index, current, epoch = 1)
            val legacySame = original.legacyKey() == current.legacyKey()
            if (isStale) {
                staleCases++
                if (verdict == Verdict.DENY) staleDetected++
                else falseSame++
                if (legacySame) legacyCollisions++
            } else {
                sameCases++
                if (verdict == Verdict.ALLOW) sameAccepted++
                else falseStale++
            }
        }
        return ReorderReport(
            cases = cases,
            staleCases = staleCases,
            staleDetected = staleDetected,
            sameCases = sameCases,
            sameAccepted = sameAccepted,
            falseStale = falseStale,
            falseSame = falseSame,
            legacyKeyCollisions = legacyCollisions,
            mutationRed = mutationGoesRedForRefs(),
        )
    }

    /** An always-OK resolver must stop detecting any true-stale case. */
    private fun mutationGoesRedForRefs(): Boolean {
        val resolver = RefResolver()
        val original = UiNode("a", 1, "Alpha", true, true, true, true, false, false)
        val changed = original.copy(identity = "b", epoch = 2)
        resolver.publish("f", listOf(Ref("f", 0, "a", 1)), 1)
        val clean = resolver.resolve("f", 0, changed, epoch = 1) == Verdict.DENY
        val mutation = resolver.resolve("f", 0, changed, epoch = 1, mutation = true) == Verdict.ALLOW
        return clean && mutation
    }

    fun line(): String {
        val a = actionability(samples = STARTUP_SAMPLES)
        val r = reorder()
        return buildString(520) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_samples\":").append(a.samples)
            append(",\"full_suite_samples\":").append(FULL_SUITE_SAMPLES)
            append(",\"actionability_violations\":").append(a.violations)
            append(",\"public_allow_equivalent\":").append(a.actualAllow)
            append(",\"expected_deny\":").append(a.actualDeny)
            append(",\"all_deny_tautology\":").append(a.allDenyTautology)
            append(",\"all_allow_tautology\":").append(a.allAllowTautology)
            append(",\"reorder_cases\":").append(r.cases)
            append(",\"stale_cases\":").append(r.staleCases)
            append(",\"stale_detected\":").append(r.staleDetected)
            append(",\"same_cases\":").append(r.sameCases)
            append(",\"same_accepted\":").append(r.sameAccepted)
            append(",\"false_stale\":").append(r.falseStale)
            append(",\"false_same\":").append(r.falseSame)
            append(",\"legacy_key_collisions\":").append(r.legacyKeyCollisions)
            append(",\"mutation_red\":").append(a.mutationRed && r.mutationRed)
            append(",\"evidence_note\":\"startup-probe-only-full-suite-in-CI-jvm-model-not-device\"")
            append('}')
        }
    }
}
