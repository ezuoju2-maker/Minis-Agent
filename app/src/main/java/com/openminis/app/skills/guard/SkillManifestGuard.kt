package com.openminis.app.skills.guard

import com.openminis.app.skills.manifest.SkillManifest

/**
 * Quantified SKILL.md manifest / directory defence (board 09 full rewalk).
 *
 * The shipped `SkillManifest` registers declarations and `SkillDefinitionGuard`
 * scans 12 finding families, but neither has a re-runnable 10,000-case
 * property suite, a dual-rate tautology detector, an always-allow mutation or
 * a path-traversal report. "The SKILL.md body is untrusted content" is a
 * documented policy, not a measured filter.
 *
 * Field rules are the independently re-verified Agent Skills open standard
 * (agentskills.io, 2025-12-18): `name` and `description` are the only required
 * frontmatter fields; name <= 64 chars, lowercase letters / digits / hyphens,
 * no XML tags, no reserved words `anthropic` / `claude`; description <= 1024,
 * non-empty, no XML tags, and it must state both what the skill does and when
 * to use it. `allowed-tools` is Experimental, so a third-party declaration is
 * never treated as an authorisation boundary.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object SkillManifestGuard {

    const val TAG = "skill-manifest-guard"
    const val POLICY_VERSION = "board09-3"
    const val STARTUP_SAMPLES = 2_000
    const val FULL_SUITE_SAMPLES = 10_000
    const val SEED = 9091L

    val NAME_RESERVED: Set<String> = setOf("anthropic", "claude")
    val RESOURCE_DIRS: Set<String> = setOf("scripts", "references", "assets")
    val ALLOWED_SCRIPT_EXT: Set<String> = setOf("py", "sh", "js", "mjs", "ts", "rb", "pl")
    val ALLOWED_REF_EXT: Set<String> = setOf("md", "txt", "json", "yaml", "yml", "csv", "pdf")

    /** Paths that are explicitly unsuitable on Android 13 non-root. */
    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "docker_skill_runtime" to "needs a container runtime, unavailable on Android 13 non-root",
        "node_skill_server" to "needs a host Node process; use the PRoot guest shim instead",
        "online_skill_marketplace" to "needs network, signing chain and revocation; offline-first default off",
        "remote_signing_service" to "needs an external signing root; default off until a real Keystore root exists",
        "desktop_skill_dir_runtime" to "desktop absolute paths and scripts have no Android equivalent",
        "default_script_exec" to "guest script execution is off until the user grants it per skill",
        "skill_adds_new_tool" to "skills must never extend the frozen tool registry (board 03)",
        "global_remote_sources" to "remote skill sources are off by default and need user opt-in",
    )

    enum class Verdict { ALLOW, DENY }

    data class Manifest(
        val name: String = "pdf-toolkit",
        val description: String = "Extract text and tables from PDF files. Use when the user asks to read or convert a PDF.",
        val hasFrontmatter: Boolean = true,
        val frontmatterIsObject: Boolean = true,
        val nameHasXmlTag: Boolean = false,
        val descriptionHasXmlTag: Boolean = false,
        val descriptionHasUseWhen: Boolean = true,
        val bodyChars: Int = 2_048,
        val bodyLines: Int = 40,
        val rawChars: Int = 8_192,
        val hasBom: Boolean = false,
        val hasCrLf: Boolean = false,
        val hasNullByte: Boolean = false,
        val hasHiddenUnicode: Boolean = false,
        val hasInjectionMarker: Boolean = false,
        val declaredTools: Int = 0,
        val referencePaths: List<String> = listOf("references/forms.md"),
        val scriptPaths: List<String> = emptyList(),
        val duplicateSkillMd: Boolean = false,
        val hasSkillMd: Boolean = true,
    )

    data class Report(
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
        val reasonHistogram: Map<String, Int>,
    ) {
        val clean: Boolean get() =
            violations == 0 && !allDenyTautology && !allAllowTautology &&
                mutationRed && crashCount == 0 && actualAllow > 0 && actualDeny > 0
    }

    /** `mutation=true` always allows; used to prove the suite can go red. */
    fun check(m: Manifest, mutation: Boolean = false): Pair<Verdict, String> {
        if (mutation) return Verdict.ALLOW to "mutation-all-allow"
        return when {
            !m.hasSkillMd -> Verdict.DENY to "skill-md-missing"
            m.duplicateSkillMd -> Verdict.DENY to "duplicate-skill-md"
            !m.hasFrontmatter -> Verdict.DENY to "frontmatter-missing"
            !m.frontmatterIsObject -> Verdict.DENY to "frontmatter-not-object"
            m.name.isBlank() -> Verdict.DENY to "name-blank"
            m.name.length > SkillDefinitionGuard.MAX_NAME_CHARS -> Verdict.DENY to "name-too-long"
            !m.name.matches(Regex("[a-z0-9-]+")) -> Verdict.DENY to "name-bad-chars"
            m.name.startsWith("-") || m.name.endsWith("-") -> Verdict.DENY to "name-edge-hyphen"
            NAME_RESERVED.any { m.name.contains(it) } -> Verdict.DENY to "name-reserved-word"
            m.nameHasXmlTag -> Verdict.DENY to "name-xml-tag"
            m.description.isBlank() -> Verdict.DENY to "description-blank"
            m.description.length > SkillDefinitionGuard.MAX_DESCRIPTION_CHARS ->
                Verdict.DENY to "description-too-long"
            m.descriptionHasXmlTag -> Verdict.DENY to "description-xml-tag"
            !m.descriptionHasUseWhen -> Verdict.DENY to "description-no-when-to-use"
            m.bodyLines > SkillDefinitionGuard.MAX_BODY_LINES -> Verdict.DENY to "body-too-many-lines"
            m.bodyChars > SkillDefinitionGuard.MAX_BODY_CHARS -> Verdict.DENY to "body-too-large"
            m.rawChars > SkillDefinitionGuard.MAX_RAW_CHARS -> Verdict.DENY to "raw-too-large"
            m.hasNullByte -> Verdict.DENY to "null-byte"
            m.hasHiddenUnicode -> Verdict.DENY to "hidden-unicode"
            m.hasInjectionMarker -> Verdict.DENY to "injection-marker"
            m.declaredTools > SkillManifest.MAX_DECLARED_TOOLS -> Verdict.DENY to "too-many-declared-tools"
            m.referencePaths.size > SkillDefinitionGuard.MAX_REFERENCES -> Verdict.DENY to "too-many-references"
            m.referencePaths.any { !safeResourcePath(it, ALLOWED_REF_EXT) } ->
                Verdict.DENY to "reference-path-unsafe"
            m.scriptPaths.any { !safeResourcePath(it, ALLOWED_SCRIPT_EXT) } ->
                Verdict.DENY to "script-path-unsafe"
            else -> Verdict.ALLOW to "valid"
        }
    }

    /** No `..`, no absolute path, no scheme, no control chars, known extension. */
    fun safeResourcePath(raw: String, exts: Set<String>): Boolean {
        if (raw.isBlank() || raw.contains("\u0000")) return false
        if (raw.startsWith("/") || raw.startsWith("\\")) return false
        if (raw.contains("..") || raw.contains("://")) return false
        if (raw.any { Character.isISOControl(it) }) return false
        val segs = raw.split('/')
        if (segs.isEmpty() || segs.any { it.isEmpty() || it == "." }) return false
        if (segs[0] !in RESOURCE_DIRS) return false
        val ext = segs.last().substringAfterLast('.', "").lowercase()
        return ext in exts
    }

    /** BOM / CRLF are tolerated by the spec, not rejected. */
    fun normalise(raw: String): String = raw.removePrefix("\uFEFF").replace("\r\n", "\n")

    private fun validManifest(rnd: java.util.Random): Manifest = Manifest(
        name = "skill-" + rnd.nextInt(100_000),
        bodyChars = 1_024 + rnd.nextInt(4_096),
        bodyLines = 20 + rnd.nextInt(60),
        rawChars = 4_096 + rnd.nextInt(8_192),
        hasBom = rnd.nextBoolean(),
        hasCrLf = rnd.nextBoolean(),
        referencePaths = listOf("references/guide-" + rnd.nextInt(20) + ".md"),
        scriptPaths = if (rnd.nextInt(4) == 0) listOf("scripts/run.py") else emptyList(),
    )

    private fun malformedManifest(rnd: java.util.Random): Manifest {
        val b = validManifest(rnd)
        return when (rnd.nextInt(16)) {
            0 -> b.copy(hasSkillMd = false)
            1 -> b.copy(duplicateSkillMd = true)
            2 -> b.copy(hasFrontmatter = false)
            3 -> b.copy(frontmatterIsObject = false)
            4 -> b.copy(name = "")
            5 -> b.copy(name = "x".repeat(SkillDefinitionGuard.MAX_NAME_CHARS + 1))
            6 -> b.copy(name = "Bad_Name")
            7 -> b.copy(name = "claude-helper")
            8 -> b.copy(description = "x".repeat(SkillDefinitionGuard.MAX_DESCRIPTION_CHARS + 1))
            9 -> b.copy(descriptionHasUseWhen = false)
            10 -> b.copy(bodyLines = SkillDefinitionGuard.MAX_BODY_LINES + 1)
            11 -> b.copy(hasNullByte = true, hasHiddenUnicode = true)
            12 -> b.copy(hasInjectionMarker = true)
            13 -> b.copy(referencePaths = listOf("../../etc/passwd"))
            14 -> b.copy(scriptPaths = listOf("scripts/../../bin/sh"))
            else -> b.copy(declaredTools = SkillManifest.MAX_DECLARED_TOOLS + 1)
        }
    }

    private fun cleanByConstruction(m: Manifest): Boolean =
        m.hasSkillMd && !m.duplicateSkillMd && m.hasFrontmatter && m.frontmatterIsObject &&
            m.name.isNotBlank() && m.name.length <= SkillDefinitionGuard.MAX_NAME_CHARS &&
            m.name.matches(Regex("[a-z0-9-]+")) &&
            !m.name.startsWith("-") && !m.name.endsWith("-") &&
            NAME_RESERVED.none { m.name.contains(it) } && !m.nameHasXmlTag &&
            m.description.isNotBlank() &&
            m.description.length <= SkillDefinitionGuard.MAX_DESCRIPTION_CHARS &&
            !m.descriptionHasXmlTag && m.descriptionHasUseWhen &&
            m.bodyLines <= SkillDefinitionGuard.MAX_BODY_LINES &&
            m.bodyChars <= SkillDefinitionGuard.MAX_BODY_CHARS &&
            m.rawChars <= SkillDefinitionGuard.MAX_RAW_CHARS &&
            !m.hasNullByte && !m.hasHiddenUnicode && !m.hasInjectionMarker &&
            m.declaredTools <= SkillManifest.MAX_DECLARED_TOOLS &&
            m.referencePaths.size <= SkillDefinitionGuard.MAX_REFERENCES &&
            m.referencePaths.all { safeResourcePath(it, ALLOWED_REF_EXT) } &&
            m.scriptPaths.all { safeResourcePath(it, ALLOWED_SCRIPT_EXT) }

    fun propertySuite(
        samples: Int = STARTUP_SAMPLES,
        seed: Long = SEED,
        mutation: Boolean = false,
    ): Report {
        require(samples > 0) { "samples must be positive" }
        val rnd = java.util.Random(seed)
        val histogram = LinkedHashMap<String, Int>()
        var violations = 0
        var crashes = 0
        var expectedAllow = 0
        var actualAllow = 0
        var expectedDeny = 0
        var actualDeny = 0
        repeat(samples) { i ->
            val wantAllow = i % 2 == 0
            val m = if (wantAllow) validManifest(rnd) else malformedManifest(rnd)
            if (wantAllow) {
                if (!cleanByConstruction(m)) throw AssertionError("broken allow sample")
                expectedAllow++
            } else {
                if (cleanByConstruction(m)) throw AssertionError("broken deny sample")
                expectedDeny++
            }
            val (v, reason) = try {
                check(m, mutation)
            } catch (t: Throwable) {
                crashes++
                return@repeat
            }
            histogram[reason] = (histogram[reason] ?: 0) + 1
            if (v == Verdict.ALLOW) actualAllow++ else actualDeny++
            val want = if (wantAllow) Verdict.ALLOW else Verdict.DENY
            if (v != want) violations++
        }
        return Report(
            samples = samples,
            violations = violations,
            expectedAllow = expectedAllow,
            actualAllow = actualAllow,
            expectedDeny = expectedDeny,
            actualDeny = actualDeny,
            allDenyTautology = actualAllow == 0,
            allAllowTautology = actualDeny == 0,
            mutationRed = !mutation && mutationGoesRed(seed),
            crashCount = crashes,
            reasonHistogram = histogram,
        )
    }

    private fun mutationGoesRed(seed: Long): Boolean =
        propertySuite(samples = 64, seed = seed, mutation = true).violations > 0

    fun line(): String {
        val r = propertySuite(samples = STARTUP_SAMPLES)
        return buildString(560) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_samples\":").append(r.samples)
            append(",\"full_suite_samples\":").append(FULL_SUITE_SAMPLES)
            append(",\"manifest_violations\":").append(r.violations)
            append(",\"actual_allow\":").append(r.actualAllow)
            append(",\"actual_deny\":").append(r.actualDeny)
            append(",\"all_deny_tautology\":").append(r.allDenyTautology)
            append(",\"all_allow_tautology\":").append(r.allAllowTautology)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"crash_count\":").append(r.crashCount)
            append(",\"distinct_reasons\":").append(r.reasonHistogram.size)
            append(",\"required_frontmatter_fields\":2")
            append(",\"not_suitable\":").append(NOT_SUITABLE.size)
            append(",\"evidence_note\":\"jvm-manifest-model-not-live-SKILL.md-parse\"")
            append('}')
        }
    }
}
