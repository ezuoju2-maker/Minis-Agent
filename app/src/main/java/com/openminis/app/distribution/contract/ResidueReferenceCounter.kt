package com.openminis.app.distribution.contract

/**
 * Board 19 P1: "confirm no references, then remove" as a pure JVM decision.
 *
 * This round's removal list is EMPTY, so no key is ever passed to a delete
 * path. The counter models the four reference families that the research
 * checked by hand (declarations, R.string, main-kotlin literals and the
 * ConfigReadable mapping table) and returns a conservative disposition.
 *
 * Pure JVM: no Android, no org.json, no I/O, no deletion.
 */
object ResidueReferenceCounter {

    const val TAG = "residue-reference-counter"
    const val POLICY_VERSION = "board19-2"
    const val DEAD_KEY_COUNT = 7
    const val RESOURCE_XML_FILES = 31
    const val ABOUT_LOCALES = 23
    const val FILEPREVIEW_REFERENCES = 1

    enum class Disposition { ALREADY_ABSENT, SAFE, REVIEW, KEEP }

    data class Counts(
        val declarations: Int = 0,
        val rStringRefs: Int = 0,
        val mainLiterals: Int = 0,
        val configReadableMappings: Int = 0,
    ) {
        val total: Int get() = declarations + rStringRefs + mainLiterals +
            configReadableMappings
    }

    data class Decision(
        val keyClass: String,
        val counts: Counts,
        val disposition: Disposition,
        val reason: String,
    ) {
        val deletable: Boolean get() = disposition == Disposition.SAFE
    }

    fun decide(keyClass: String, c: Counts): Decision {
        val d = when {
            c.total == 0 -> Disposition.ALREADY_ABSENT
            c.rStringRefs > 0 || c.mainLiterals > 0 -> Disposition.KEEP
            c.configReadableMappings > 0 -> Disposition.REVIEW
            c.declarations > 0 -> Disposition.REVIEW
            else -> Disposition.SAFE
        }
        val reason = when (d) {
            Disposition.ALREADY_ABSENT -> "no-declaration-no-reference-already-removed"
            Disposition.SAFE -> "declaration-unreferenced-safe-to-remove"
            Disposition.REVIEW -> "declaration-or-mapping-needs-human-confirmation"
            Disposition.KEEP -> "live-code-reference-must-not-delete"
        }
        return Decision(keyClass, c, d, reason)
    }

    /** The seven dead update keys measured in the full-rewalk scan. */
    val DEAD_KEYS: List<String> = listOf(
        "update_error_network_unreachable", "update_error_forbidden_with_link",
        "update_error_open_releases", "cfgr_update_channel", "cfgr_stable",
        "cfgr_beta", "cfgr_check_for_updates_automatically",
    )

    fun shippedDecisions(): List<Decision> = buildList {
        for (k in DEAD_KEYS) add(decide("dead_key", Counts()))
        add(decide("about_version_format",
            Counts(declarations = ABOUT_LOCALES)))
        add(decide("filepreview_apk_install",
            Counts(declarations = ABOUT_LOCALES,
                rStringRefs = FILEPREVIEW_REFERENCES)))
    }

    fun invariants(d: List<Decision> = shippedDecisions()): List<String> = buildList {
        if (d.subList(0, DEAD_KEY_COUNT).any {
                it.disposition != Disposition.ALREADY_ABSENT }) add("DEAD_KEY_NOT_ABSENT")
        if (d[DEAD_KEY_COUNT].disposition != Disposition.REVIEW)
            add("ABOUT_VERSION_FORMAT_NOT_REVIEW")
        if (d[DEAD_KEY_COUNT + 1].disposition != Disposition.KEEP)
            add("FILEPREVIEW_NOT_KEPT")
        if (d.any { it.deletable }) add("UNEXPECTED_DELETE_CANDIDATE")
    }

    fun line(d: List<Decision> = shippedDecisions()): String = buildString(460) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"checked_keys\":").append(d.size)
        append(",\"already_absent\":").append(
            d.count { it.disposition == Disposition.ALREADY_ABSENT })
        append(",\"review\":").append(d.count { it.disposition == Disposition.REVIEW })
        append(",\"keep\":").append(d.count { it.disposition == Disposition.KEEP })
        append(",\"delete_candidates\":").append(d.count { it.deletable })
        append(",\"resource_xml_files\":").append(RESOURCE_XML_FILES)
        append(",\"invariant_violations\":").append(invariants(d).size)
        append(",\"key_in_audit\":false")
        append(",\"no_deletion_performed\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
