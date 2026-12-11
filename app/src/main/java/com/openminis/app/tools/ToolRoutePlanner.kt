package com.openminis.app.tools

import com.openminis.app.data.context.PrefixStability
import java.util.Locale

/**
 * Deterministic two-level tool routing.
 *
 * A model that has to guess `shell_execute` arguments burns turns. This planner
 * resolves a task description to a domain, then to a concrete callable command,
 * with a stable score rather than a model call. The first level is a keyword
 * vote over the domains in TERMS; the second uses the small hand-maintained
 * COMMANDS table below, NOT the full shipping inventory. The complete
 * preinstalled tool directory is published separately by `tool_search` through
 * PreinstalledToolDirectory. Unknown input always falls back to `tool_search`,
 * never to a guessed shell command.
 *
 * The tool set itself is never reordered at runtime: routing only produces a
 * recommendation string. That keeps the prompt-cache prefix byte-stable.
 *
 * Pure JVM, no Android, no org.json. Deterministic for the same input.
 */
object ToolRoutePlanner {

    const val TAG = "tool-route"
    const val POLICY_VERSION = "board03-1"
    const val TOP_K = 5
    const val GOLDEN_PER_DOMAIN = 18
    const val CONFUSION_PAIRS = 40

    enum class Domain(val wire: String) {
        CODE_REPO("code_repo"), DATA_TABLE("data_table"), PDF_DOCUMENT("pdf_document"),
        OFFICE("office"), IMAGE_OCR("image_ocr"), SPEECH_TO_TEXT("speech_to_text"),
        TEXT_TO_SPEECH("text_to_speech"), WEB("web"), CALENDAR_CONTACT("calendar_contact"),
        MAP_LOCATION("map_location"), TRANSLATION("translation"), SYMBOLIC_MATH("symbolic_math"),
        DATABASE_SQL("database_sql"), HTTP_API("http_api"), CRYPTO_HASH("crypto_hash"),
        ARCHIVE("archive"), DEVICE_DIAGNOSTICS("device_diagnostics"), SECURITY("security"),
    }

    /** Keyword vote table. The first term of a query carries a higher weight. */
    private val TERMS: Map<Domain, List<String>> = mapOf(
        Domain.CODE_REPO to listOf("repo", "git", "patch", "hunk", "refactor", "codebase", "diff"),
        Domain.DATA_TABLE to listOf("csv", "table", "spreadsheet", "rows", "duckdb", "dataframe"),
        Domain.PDF_DOCUMENT to listOf("pdf", "pdftotext", "page", "document"),
        Domain.OFFICE to listOf("docx", "xlsx", "pptx", "office", "pandoc"),
        Domain.IMAGE_OCR to listOf("ocr", "image", "screenshot", "tesseract", "picture"),
        Domain.SPEECH_TO_TEXT to listOf("transcribe", "speech", "audio", "voice", "whisper"),
        Domain.TEXT_TO_SPEECH to listOf("tts", "speak", "synthesize", "narrate"),
        Domain.WEB to listOf("browser", "webpage", "crawl", "scrape", "navigate", "tab"),
        Domain.CALENDAR_CONTACT to listOf("calendar", "contact", "event", "reminder", "attendee"),
        Domain.MAP_LOCATION to listOf("map", "location", "geocode", "coordinates", "route"),
        Domain.TRANSLATION to listOf("translate", "translation", "language", "locale"),
        Domain.SYMBOLIC_MATH to listOf("math", "calculate", "formula", "equation", "unit", "convert"),
        Domain.DATABASE_SQL to listOf("sql", "sqlite", "query", "select", "database"),
        Domain.HTTP_API to listOf("http", "api", "curl", "endpoint", "request", "json"),
        Domain.CRYPTO_HASH to listOf("hash", "sha256", "md5", "base64", "encode", "decode", "jwt"),
        Domain.ARCHIVE to listOf("zip", "archive", "tar", "unzip", "compress"),
        Domain.DEVICE_DIAGNOSTICS to listOf("device", "diagnostics", "battery", "memory", "logcat"),
        Domain.SECURITY to listOf("nmap", "scan", "nuclei", "ffuf", "vuln", "cve", "pentest",
            "yara", "subdomain", "fuzz", "sqlmap", "port"),
    )

    /** Second level: a concrete, runnable recommendation per domain. */
    private val COMMANDS: Map<Domain, String> = mapOf(
        Domain.CODE_REPO to "apply_patch (or `git -C <repo> status --short`)",
        Domain.DATA_TABLE to "minis-cap csv head <file.csv> (or `duckdb -c 'SELECT * FROM read_csv_auto(<f>) LIMIT 20'`)",
        Domain.PDF_DOCUMENT to "`pdftotext -f 1 -l 1 -layout <file.pdf> -`",
        Domain.OFFICE to "`pandoc -f docx -t plain <file>`",
        Domain.IMAGE_OCR to "`tesseract <image> stdout -l eng`",
        Domain.SPEECH_TO_TEXT to "minis-cap text stats <transcript> (offline triage)",
        Domain.TEXT_TO_SPEECH to "minis-cap text speak <text> (device TTS)",
        Domain.WEB to "browser_use / minis-web <url>",
        Domain.CALENDAR_CONTACT to "minis-cap json query <payload>",
        Domain.MAP_LOCATION to "minis-map <place>",
        Domain.TRANSLATION to "minis-dict <word>",
        Domain.SYMBOLIC_MATH to "minis-cap math '<expression>' / minis-cap unit 10 km mi",
        Domain.DATABASE_SQL to "`sqlite3 -readonly <db> 'SELECT ... LIMIT 20'`",
        Domain.HTTP_API to "`curl -sS --max-time 20 <url>` (or `jq -c '<filter>' <file.json>`)",
        Domain.CRYPTO_HASH to "minis-cap hash sha256 <text> / minis-cap codec b64e <text> / minis-cap jwt <token>",
        Domain.ARCHIVE to "minis-cap archive list <archive.zip> (or `zipinfo -1 <archive.zip>`)",
        Domain.DEVICE_DIAGNOSTICS to "minis-check / minis-cap text stats <logcat>",
        Domain.SECURITY to "sec_catalog / sec_recon (offline, no authorisation) or `minis-sandbox install offsec` for scoped engines",
    )

    data class Scored(val domain: Domain, val score: Int, val firstTermBoost: Boolean)

    data class Route(
        val domain: Domain?,
        val confidence: Double,
        val command: String,
        val candidates: List<Scored>,
        val matchedTerms: List<String>,
    ) {
        val fallback: Boolean get() = domain == null
    }

    /** Level 1: keyword vote. Weighted by the leading term, then by total hits. */
    fun rankDomains(query: String, k: Int = TOP_K): List<Scored> {
        val words = query.lowercase()
            .split(Regex("[^a-z0-9_]+"))
            .filter { it.length >= 2 }
        if (words.isEmpty()) return emptyList()
        val lead = words.first()
        val focus = words.getOrNull(1).orEmpty()
        val scored = TERMS.map { (domain, terms) ->
            val hits = terms.filter { words.contains(it) }
            val boost = terms.any { t ->
                lead == t || focus == t || lead.startsWith(t) || t.startsWith(lead)
            }
            val score = hits.size * 10 + if (boost) 5 else 0
            Scored(domain, score, boost)
        }.filter { it.score > 0 }
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.domain.wire })
        return scored.take(k)
    }

    /** Level 2: pick the concrete command. Unknown input falls back to tool_search. */
    fun route(query: String): Route {
        val ranked = rankDomains(query, TOP_K)
        val top = ranked.firstOrNull()
        val maxScore = top?.score ?: 0
        // A single weak hit is not enough to bypass tool_search.
        val chosen = top?.takeIf { maxScore >= 10 }
        val confidence = if (ranked.isEmpty()) 0.0 else
            (maxScore.toDouble() / (maxScore + ranked.drop(1).sumOf { it.score } + 10.0))
        return Route(
            domain = chosen?.domain,
            confidence = confidence,
            command = chosen?.let { COMMANDS.getValue(it.domain) } ?: "tool_search <what you want to do>",
            candidates = ranked,
            matchedTerms = chosen?.let { d ->
                TERMS.getValue(d.domain).filter { query.lowercase().contains(it) }
            } ?: emptyList(),
        )
    }

    /** One human-readable line appended to tool_search results. */
    fun recommendation(query: String): String {
        val r = route(query)
        if (r.fallback) return "Route: no confident domain. Call tool_search with a more specific query; do not guess a shell command."
        val c = r.candidates.take(3).joinToString(", ") { "${it.domain.wire}=${it.score}" }
        val confidence = String.format(Locale.US, "%.2f", r.confidence)
        return "Route: ${r.domain!!.wire} (confidence=$confidence, candidates: $c). " +
            "Run ${r.command}. For a specific engine name, call tool_search with that name to get " +
            "the exact preinstalled command and its remote-only status. Only the tool definitions " +
            "themselves stay in the cached prefix."
    }

    /** NDJSON for the audit stream. */
    fun line(query: String): String = buildString(200) {
        val r = route(query)
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"query_digest\":\"").append(PrefixStability.fnv(query)).append('"')
        append(",\"domain\":\"").append(r.domain?.wire ?: "fallback").append('"')
        append(",\"confidence\":").append(String.format(Locale.US, "%.3f", r.confidence))
        append(",\"top_k\":").append(r.candidates.size)
        append(",\"fallback\":").append(r.fallback)
        append(",\"command\":\"").append(r.command.replace("\\", "\\\\").replace("\"", "\\\"").take(160)).append('"')
        append('}')
    }

    /**
     * Deterministic synthetic golden set: every domain in [TERMS] x 18
     * templates + 40 near-neighbour confusion pairs. This measures routing
     * determinism and recall, NOT model task success. Real provider A/B is a
     * separate exception item.
     */
    fun goldenSetSize(): Int = TERMS.size * GOLDEN_PER_DOMAIN + CONFUSION_PAIRS

    fun goldenSet(): List<Pair<String, Domain>> {
        val verbs = listOf("extract", "inspect", "convert", "list", "check", "parse",
            "summarize", "compare", "search", "run", "open", "query", "verify",
            "generate", "read", "measure", "clean", "report")
        val out = ArrayList<Pair<String, Domain>>(goldenSetSize())
        for ((domain, terms) in TERMS) {
            for (i in 0 until GOLDEN_PER_DOMAIN) {
                val term = terms[i % terms.size]
                val verb = verbs[i % verbs.size]
                out.add("$verb $term from the supplied input" to domain)
            }
        }
        // Confusion pairs: a security term plus a neighbouring domain term. The
        // leading term decides; the router must still put the expected domain in top-5.
        for (i in 0 until CONFUSION_PAIRS) {
            val sec = TERMS.getValue(Domain.SECURITY)[i % TERMS.getValue(Domain.SECURITY).size]
            val other = when (i % 5) {
                0 -> "csv"; 1 -> "curl"; 2 -> "sha256"; 3 -> "browser"; else -> "sqlite"
            }
            out.add("$sec scan with $other context" to Domain.SECURITY)
        }
        return out
    }

    /** Recall@TOP_K over the golden set. */
    fun recallAtK(): Double {
        val set = goldenSet()
        if (set.isEmpty()) return 0.0
        val hit = set.count { (q, expected) ->
            rankDomains(q, TOP_K).any { it.domain == expected }
        }
        return hit.toDouble() / set.size.toDouble()
    }

    /** Same input must always give the same route, including a bounded digest. */
    fun deterministic(query: String): Boolean {
        val a = route(query)
        val b = route(query)
        return a.domain == b.domain && a.command == b.command &&
            a.confidence == b.confidence && line(query) == line(query)
    }
}
