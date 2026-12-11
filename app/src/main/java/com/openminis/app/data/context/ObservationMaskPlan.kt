package com.openminis.app.data.context

import com.openminis.app.data.model.LLMMessage
import java.security.MessageDigest

/**
 * Keeps the observation-mask decision monotonic across turns.
 *
 * Prompt caches match on bytes. If each turn re-masks "all but the last two
 * results", a newly arriving result pushes one previously full result behind
 * the cut line, so a different old part is rewritten every single turn and the
 * cached prefix dies from that point on. The fix is to freeze the set of
 * stubbed tool-call ids, never remove one, and only grow it in a batch that is
 * worth one cache rewrite.
 *
 * Pure JVM: no Android, no JSON, no clock. [update] is idempotent for one
 * history, so a request builder may call it more than once per turn.
 */
class ObservationMaskPlan(
    private val config: ObservationMasker.Config = ObservationMasker.Config(),
    private val batchChars: Int = DEFAULT_BATCH_CHARS,
) {

    init {
        require(batchChars > 0) { "batchChars must be positive" }
    }

    private val frozen = LinkedHashMap<String, String>()

    data class Verdict(
        val messages: List<LLMMessage>,
        val activeStubs: Int,
        val addedStubs: Int,
        val freedChars: Int,
    ) {
        val changed: Boolean get() = addedStubs > 0
    }

    /**
     * Re-plan against the current history, keep every existing stub, and only
     * adopt new ones when they free at least [batchChars] characters in one go.
     */
    fun update(messages: List<LLMMessage>): Verdict {
        val fresh = ObservationMasker.plan(messages, config)
        val extra = fresh.filter { it.id !in frozen }
        val freed = extra.sumOf { it.savedChars }
        var added = 0
        if (freed >= batchChars) {
            for (s in extra) frozen[s.id] = s.text
            added = extra.size
        }
        val applied = ObservationMasker.applyStubs(messages, frozen)
        return Verdict(applied.messages, frozen.size, added, applied.savedChars)
    }

    /** A new run starts with a clean plan. */
    fun reset() {
        frozen.clear()
    }

    /**
     * Export the frozen decisions so a later process can rebuild the same
     * outbound prefix. The header carries a policy version, a schema version and
     * a checksum over every row. A restored stub replaces a tool result in the
     * outbound request, so an edited state file is a prompt-injection surface:
     * the whole recording is rejected if any byte of it changed.
     */
    fun exportLines(): List<String> {
        val rows = frozen.map { (id, text) ->
            "{\"id\":\"${esc(id)}\",\"text\":\"${esc(text)}\"}"
        }
        val header =
            "{\"event\":\"$STATE_EVENT\",\"policy_version\":\"$STATE_VERSION\"," +
                "\"schema\":$STATE_SCHEMA,\"stubs\":${rows.size}," +
                "\"checksum\":\"${checksum(rows)}\"}"
        return listOf(header) + rows
    }

    /** Restore only a complete, checksum-valid recording. The set only grows. */
    fun restore(lines: Sequence<String>): Int {
        val rows = lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (rows.isEmpty()) return 0
        val header = rows[0]
        if (!header.contains("\"policy_version\":\"$STATE_VERSION\"")) return 0
        if (fieldInt(header, "schema") != STATE_SCHEMA) return 0
        val declared = fieldInt(header, "stubs") ?: return 0
        val expected = fieldString(header, "checksum") ?: return 0
        val body = rows.drop(1)
        if (body.size != declared || checksum(body) != expected) return 0
        val parsed = LinkedHashMap<String, String>()
        for (raw in body) {
            val id = fieldString(raw, "id") ?: return 0
            val text = fieldString(raw, "text") ?: return 0
            if (id.isBlank() || text.isBlank()) return 0
            parsed[id] = text
        }
        var added = 0
        for ((id, text) in parsed) {
            if (!frozen.containsKey(id)) {
                frozen[id] = text
                added++
            }
        }
        return added
    }

    fun line(seq: Int, verdict: Verdict): String = buildString(160) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"seq\":").append(seq)
        append(",\"active_stubs\":").append(verdict.activeStubs)
        append(",\"added_stubs\":").append(verdict.addedStubs)
        append(",\"freed_chars\":").append(verdict.freedChars)
        append(",\"batch_chars\":").append(batchChars)
        append('}')
    }

    companion object {
        const val TAG = "ctx-mask-plan"
        const val STATE_EVENT = "ctx-mask-state"
        const val STATE_VERSION = "board02-3"
        const val STATE_SCHEMA = 2
        const val DEFAULT_BATCH_CHARS = 12_000

        private val HEX = "0123456789abcdef"

        /** Digest over the exported rows; also usable to verify a recording offline. */
        fun checksum(rows: List<String>): String {
            val md = MessageDigest.getInstance("SHA-256")
                .digest(rows.joinToString("\n").toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(md.size * 2)
            for (b in md) {
                val v = b.toInt() and 0xff
                sb.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
            }
            return sb.toString()
        }

        private fun fieldInt(raw: String, key: String): Int? {
            val marker = "\"$key\":"
            val start = raw.indexOf(marker)
            if (start < 0) return null
            var i = start + marker.length
            val sb = StringBuilder()
            while (i < raw.length && (raw[i].isDigit() || raw[i] == '-')) {
                sb.append(raw[i]); i++
            }
            return sb.toString().toIntOrNull()
        }

        private fun esc(raw: String): String {
            val sb = StringBuilder(raw.length + 4)
            for (ch in raw) when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
            }
            return sb.toString()
        }

        private fun fieldString(raw: String, key: String): String? {
            val marker = "\"$key\":\""
            val start = raw.indexOf(marker)
            if (start < 0) return null
            val from = start + marker.length
            val sb = StringBuilder()
            var i = from
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '\\' && i + 1 < raw.length) {
                    sb.append(ch).append(raw[i + 1])
                    i += 2
                    continue
                }
                if (ch == '"') return decode(sb.toString())
                sb.append(ch)
                i++
            }
            return null
        }

        private fun decode(raw: String): String {
            val sb = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '\\' && i + 1 < raw.length) {
                    when (raw[i + 1]) {
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        else -> sb.append(raw[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(ch)
                    i++
                }
            }
            return sb.toString()
        }
    }
}
