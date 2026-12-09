package com.openminis.app.tools

import java.security.MessageDigest
import java.util.Locale

/**
 * Domain-level capability index for non-shell tasks.
 *
 * ToolCatalog lists shipped tools. This object lists the *task domains* the
 * agent is asked about ("extract text from a PDF", "transcribe this voice
 * note", "query a CSV") and maps each to either an existing first-class tool
 * or an explicit, parameterised sandbox fallback. tool_search uses the domain
 * hit to hand the model a callable recommendation instead of making it probe
 * shell_execute with a guess.
 *
 * Status is deliberately honest: WIRED means a first-class tool with that name
 * is registered in ToolCatalog; INDEX_ONLY means the domain is indexed and has
 * a shell fallback, but no dedicated Kotlin tool exists yet. The audit reports
 * both counts so the index can never be mistaken for implemented tools.
 *
 * Pure JVM, deterministic, no Android and no org.json.
 */
object DomainToolIndex {

    const val SCHEMA_VERSION = 1
    const val MIN_ENTRIES = 20
    const val MAX_ENTRIES = 120
    const val MIN_DESCRIPTION = 40
    const val MAX_DESCRIPTION = 240
    const val DEFAULT_MAX_OUTPUT_BYTES = 4096
    const val DEFAULT_TIMEOUT_MS = 30_000
    const val REQUIRED_DOMAIN_COUNT = 17

    private val NAME_RE = Regex("^[a-z][a-z0-9_]{2,47}$")
    private val HEX64 = Regex("^[0-9a-f]{64}$")

    enum class Domain(val wire: String) {
        CODE_REPO("code_repo"),
        DATA_TABLE("data_table"),
        PDF_DOCUMENT("pdf_document"),
        OFFICE("office"),
        IMAGE_OCR("image_ocr"),
        SPEECH_TO_TEXT("speech_to_text"),
        TEXT_TO_SPEECH("text_to_speech"),
        WEB("web"),
        CALENDAR_CONTACT("calendar_contact"),
        MAP_LOCATION("map_location"),
        TRANSLATION("translation"),
        SYMBOLIC_MATH("symbolic_math"),
        DATABASE_SQL("database_sql"),
        HTTP_API("http_api"),
        CRYPTO_HASH("crypto_hash"),
        ARCHIVE("archive"),
        DEVICE_DIAGNOSTICS("device_diagnostics"),
    }

    enum class Backend(val wire: String) { ON_DEVICE("on_device"), SANDBOX("sandbox"), EXTERNAL("external") }
    enum class Risk(val wire: String) { SAFE("SAFE"), WARN("WARN"), BLOCK("BLOCK") }
    enum class SideEffect(val wire: String) {
        READ("read"), IDEMPOTENT("idempotent"), WRITE("write"), DESTRUCTIVE("destructive"),
    }
    enum class Status(val wire: String) { WIRED("wired"), INDEX_ONLY("index_only") }

    /** T-02: eleven required fields, plus the domain/routing fields this index adds. */
    data class Entry(
        val name: String,
        val domain: Domain,
        val description: String,
        val inputSchema: String,
        val risk: Risk,
        val sideEffect: SideEffect,
        val reversible: Boolean,
        val timeoutMs: Int,
        val maxOutputBytes: Int,
        val idempotencyKeySupported: Boolean,
        val version: String,
        val capabilities: List<String>,
        val backend: Backend,
        val offline: Boolean,
        val status: Status,
        val primaryTool: String,
        val shellFallback: String,
        val tags: String,
    ) {
        val schemaSha256: String get() = sha256(canonical())

        /** Stable, version-independent input to the schema hash. */
        fun canonical(): String = listOf(
            name, domain.wire, description, inputSchema, risk.wire, sideEffect.wire,
            reversible.toString(), timeoutMs.toString(), maxOutputBytes.toString(),
            idempotencyKeySupported.toString(), version, capabilities.sorted().joinToString(","),
            backend.wire, offline.toString(), status.wire, primaryTool, shellFallback, tags,
        ).joinToString("|")
    }

    data class Scored(val entry: Entry, val score: Int)

    data class Audit(
        val entries: Int,
        val domains: Int,
        val wired: Int,
        val indexOnly: Int,
        val offline: Int,
        val problems: List<String>,
    ) {
        val clean: Boolean get() = problems.isEmpty()
    }

    private fun e(
        name: String,
        domain: Domain,
        description: String,
        inputSchema: String,
        risk: Risk,
        sideEffect: SideEffect,
        reversible: Boolean,
        timeoutMs: Int,
        maxOutputBytes: Int,
        idempotencyKeySupported: Boolean,
        version: String,
        capabilities: List<String>,
        backend: Backend,
        offline: Boolean,
        status: Status,
        primaryTool: String,
        shellFallback: String,
        tags: String,
    ) = Entry(
        name, domain, description, inputSchema, risk, sideEffect, reversible,
        timeoutMs, maxOutputBytes, idempotencyKeySupported, version, capabilities,
        backend, offline, status, primaryTool, shellFallback, tags,
    )

    /** 24 rows across the 17 domains. Stable order is by name, not declaration order. */
    val ENTRIES: List<Entry> = listOf(
        e("repo_hunk_edit", Domain.CODE_REPO,
            "Replace a located code range with per-hunk preview. Do not use for whole-file rewrites.",
            "path,start_line,end_line,replacement; additionalProperties=false",
            Risk.WARN, SideEffect.WRITE, true, 30_000, 4096, false, "1",
            listOf("files"), Backend.ON_DEVICE, true, Status.WIRED, "apply_patch",
            "apply_patch with a unified diff", "code edit patch hunk diff refactor"),
        e("repo_map_outline", Domain.CODE_REPO,
            "Outline a repository without dumping every file. Only when a structure overview is needed.",
            "root,max_depth; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("files"), Backend.ON_DEVICE, true, Status.WIRED, "repo_map",
            "find with a depth cap", "repository structure tree outline files"),
        e("github_repo_action", Domain.CODE_REPO,
            "Read or change GitHub repos, issues, PRs, releases and Actions. Requires a connected account.",
            "action,owner,repo,payload; additionalProperties=false",
            Risk.WARN, SideEffect.WRITE, true, 15_000, 4096, false, "1",
            listOf("network", "account"), Backend.EXTERNAL, false, Status.WIRED, "github",
            "curl against the GitHub API", "github issue pr release actions remote"),
        e("csv_table_query", Domain.DATA_TABLE,
            "Run a read-only query over a CSV or spreadsheet and return sampled rows. Avoid dumping the table.",
            "path,sql,limit; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 30_000, 4096, true, "1",
            listOf("files"), Backend.SANDBOX, true, Status.INDEX_ONLY, "",
            "python3 -c 'import pandas as pd; ...' with a row cap", "csv xlsx table spreadsheet data query duckdb"),
        e("pdf_page_extract", Domain.PDF_DOCUMENT,
            "Extract text from one PDF page at a time. Only for text-layer PDFs; scanned pages go to OCR.",
            "path,page; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 30_000, 4096, true, "1",
            listOf("files"), Backend.SANDBOX, true, Status.INDEX_ONLY, "",
            "pdftotext -f PAGE -l PAGE -layout FILE -", "pdf document extract text page pdftotext"),
        e("office_doc_read", Domain.OFFICE,
            "Read structured cells or paragraphs from docx/xlsx. Do not execute macros or embedded objects.",
            "path,sheet,range; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 30_000, 4096, true, "1",
            listOf("files"), Backend.SANDBOX, true, Status.INDEX_ONLY, "",
            "python3 with openpyxl or python-docx", "office docx xlsx word excel cells document"),
        e("image_ocr_text", Domain.IMAGE_OCR,
            "Return recognised text with bounding boxes instead of the image. Handwriting and dense layouts degrade.",
            "path,language; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 30_000, 4096, true, "1",
            listOf("files", "vision"), Backend.ON_DEVICE, true, Status.INDEX_ONLY, "",
            "tesseract FILE stdout -l LANG", "ocr image text recognize bbox tesseract mlkit"),
        e("image_read_attach", Domain.IMAGE_OCR,
            "Attach an existing image to the conversation for visual reasoning. Not for text extraction.",
            "path; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("files", "vision"), Backend.ON_DEVICE, true, Status.WIRED, "read_image",
            "file_read with an image path", "image screenshot photo vision attach"),
        e("speech_transcribe", Domain.SPEECH_TO_TEXT,
            "Transcribe a voice attachment to text offline. Do not route through a shell whisper pipeline.",
            "audio_ref,language; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 30_000, 4096, true, "1",
            listOf("microphone", "speech"), Backend.ON_DEVICE, true, Status.INDEX_ONLY, "",
            "sherpa-onnx offline recognizer", "voice audio transcribe speech whisper asr stt"),
        e("speech_synthesize", Domain.TEXT_TO_SPEECH,
            "Speak a short text with the system voice. Avoid creating temporary audio files for one utterance.",
            "text,locale; additionalProperties=false",
            Risk.SAFE, SideEffect.IDEMPOTENT, true, 15_000, 4096, true, "1",
            listOf("speech"), Backend.ON_DEVICE, true, Status.INDEX_ONLY, "",
            "Android TextToSpeech", "tts speak voice synthesize audio output"),
        e("web_page_extract", Domain.WEB,
            "Extract one web page over CDP with a bounded read. Do not use when a screenshot is required.",
            "url,selector; additionalProperties=false",
            Risk.WARN, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("network"), Backend.EXTERNAL, false, Status.WIRED, "browser_headless",
            "curl -L with a byte cap", "web page scrape cdp lightpanda extract html"),
        e("web_accessibility_tree", Domain.WEB,
            "Read the visible page as an accessibility tree. Use when login state or a screenshot matters.",
            "url,action; additionalProperties=false",
            Risk.WARN, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("network", "accessibility"), Backend.EXTERNAL, false, Status.WIRED, "browser_use",
            "curl for static pages only", "browser accessibility click form dom visible page"),
        e("calendar_event_write", Domain.CALENDAR_CONTACT,
            "Create or update a calendar event. Writes require confirmation; never bulk-insert without asking.",
            "title,start_ms,end_ms; additionalProperties=false",
            Risk.WARN, SideEffect.WRITE, true, 15_000, 4096, false, "1",
            listOf("calendar"), Backend.ON_DEVICE, true, Status.INDEX_ONLY, "",
            "content insert via CalendarContract", "calendar event schedule reminder meeting"),
        e("contact_lookup", Domain.CALENDAR_CONTACT,
            "Look up a stored contact by name. Only when the user asks for a person, not for arbitrary files.",
            "query,limit; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("contacts"), Backend.ON_DEVICE, true, Status.INDEX_ONLY, "",
            "content query ContactsContract", "contact person phone email address book"),
        e("scheduled_task_create", Domain.CALENDAR_CONTACT,
            "Create an in-app scheduled task or reminder. Do not use for one-off immediate commands.",
            "title,when_ms,repeat; additionalProperties=false",
            Risk.WARN, SideEffect.WRITE, true, 15_000, 4096, false, "1",
            listOf("alarm"), Backend.ON_DEVICE, true, Status.WIRED, "minis-scheduled",
            "minis-scheduled add", "scheduled task reminder cron alarm later"),
        e("location_geocode", Domain.MAP_LOCATION,
            "Resolve a place name to structured coordinates. Requires location permission; never guess coordinates.",
            "query; additionalProperties=false",
            Risk.WARN, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("location"), Backend.EXTERNAL, false, Status.INDEX_ONLY, "",
            "geocoder API via curl with a pinned host", "map location geocode coordinates place geo"),
        e("text_translate", Domain.TRANSLATION,
            "Translate a bounded text segment. Split long documents into segments instead of one large call.",
            "text,target_language; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("network"), Backend.EXTERNAL, false, Status.INDEX_ONLY, "",
            "translation API with a byte cap", "translate language translation i18n text"),
        e("symbolic_math_eval", Domain.SYMBOLIC_MATH,
            "Evaluate a symbolic expression without generating a script first. Do not use for numeric simulation.",
            "expression; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("compute"), Backend.SANDBOX, true, Status.INDEX_ONLY, "",
            "python3 with sympy", "math symbolic algebra equation simplify calculus"),
        e("sqlite_readonly_query", Domain.DATABASE_SQL,
            "Run a read-only SQL query and return columns plus a bounded row set. Writes need a separate tool.",
            "path,sql,limit; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("files"), Backend.SANDBOX, true, Status.INDEX_ONLY, "",
            "sqlite3 -readonly FILE 'SELECT ... LIMIT N'", "sql database sqlite query rows columns"),
        e("http_request_debug", Domain.HTTP_API,
            "Issue one HTTP request with a fixed timeout and pinned host. Avoid guessing raw curl arguments.",
            "method,url,headers; additionalProperties=false",
            Risk.WARN, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("network"), Backend.EXTERNAL, false, Status.INDEX_ONLY, "",
            "curl -sS --max-time 15 with a pinned host", "http api request debug headers endpoint"),
        e("crypto_hash_digest", Domain.CRYPTO_HASH,
            "Compute a digest over a bounded input. Never accept key material supplied by tool output.",
            "path,algorithm; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 15_000, 4096, true, "1",
            listOf("files"), Backend.SANDBOX, true, Status.INDEX_ONLY, "",
            "sha256sum with a whitelisted binary", "hash sha256 checksum digest integrity"),
        e("archive_pack_unpack", Domain.ARCHIVE,
            "Pack or unpack an archive with containment checks. Reject absolute paths and parent traversal.",
            "path,target,mode; additionalProperties=false",
            Risk.WARN, SideEffect.WRITE, true, 30_000, 4096, false, "1",
            listOf("files"), Backend.SANDBOX, true, Status.INDEX_ONLY, "",
            "tar with a canonical root", "archive zip tar compress extract unpack zip-slip"),
        e("device_diagnostics", Domain.DEVICE_DIAGNOSTICS,
            "Return structured battery, memory and thermal state. Do not pass raw dumpsys text to the model.",
            "fields; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 500, 4096, true, "1",
            listOf("diagnostics"), Backend.ON_DEVICE, true, Status.INDEX_ONLY, "",
            "ActivityManager memory snapshot", "diagnostics battery memory thermal device health"),
        e("sensor_snapshot", Domain.DEVICE_DIAGNOSTICS,
            "Sample one sensor window into fixed JSON fields. Missing permission returns PERMISSION, not a crash.",
            "sensor,duration_ms; additionalProperties=false",
            Risk.SAFE, SideEffect.READ, true, 500, 4096, true, "1",
            listOf("sensors"), Backend.ON_DEVICE, true, Status.INDEX_ONLY, "",
            "SensorManager with a 500ms sampling cap", "sensor accelerometer steps gyroscope sample"),
    ).sortedBy { it.name }

    fun domains(query: String, limit: Int = 3): List<Domain> {
        val ts = terms(query)
        if (ts.isEmpty()) return emptyList()
        return Domain.values().mapNotNull { d ->
            val rows = ENTRIES.filter { it.domain == d }
            var score = 0
            for (t in ts) {
                val hit = rows.any {
                    it.domain.wire.contains(t) || it.tags.contains(t) ||
                        it.description.lowercase(Locale.ROOT).contains(t) ||
                        it.name.contains(t)
                }
                if (hit) score += 1 else return@mapNotNull null
            }
            d to score
        }.sortedWith(compareByDescending<Pair<Domain, Int>> { it.second }.thenBy { it.first.wire })
            .take(limit.coerceIn(1, Domain.values().size))
            .map { it.first }
    }

    /** Second-level search inside the domain catalogue. Stable: score desc, name asc. */
    fun search(query: String, limit: Int = 5): List<Scored> {
        val ts = terms(query)
        if (ts.isEmpty()) return emptyList()
        return ENTRIES.mapNotNull { row ->
            var score = 0
            for (t in ts) {
                val s = when {
                    row.name.contains(t) -> 8
                    row.tags.contains(t) -> 4
                    row.domain.wire.contains(t) -> 3
                    row.description.lowercase(Locale.ROOT).contains(t) -> 2
                    row.primaryTool.contains(t) || row.shellFallback.lowercase(Locale.ROOT).contains(t) -> 1
                    else -> return@mapNotNull null
                }
                score += s
            }
            Scored(row, score)
        }.sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.entry.name })
            .take(limit.coerceIn(1, 20))
    }

    /** One line for tool_search: a domain, a callable name or an explicit fallback. */
    fun hintFor(query: String): String {
        val hit = search(query, 1).firstOrNull() ?: return ""
        val row = hit.entry
        val route = if (row.status == Status.WIRED && row.primaryTool.isNotEmpty()) {
            "call " + row.primaryTool
        } else {
            "shell fallback: " + row.shellFallback
        }
        val text = "Domain hint: " + row.domain.wire + " -> " + row.name +
            " [" + row.status.wire + "] " + route
        return text.take(220)
    }

    fun audit(): Audit {
        val problems = ArrayList<String>()
        if (ENTRIES.size !in MIN_ENTRIES..MAX_ENTRIES) {
            problems.add("entry-count:${ENTRIES.size} outside $MIN_ENTRIES..$MAX_ENTRIES")
        }
        val names = ENTRIES.map { it.name }
        if (names.size != names.toSet().size) problems.add("duplicate-name")
        val covered = ENTRIES.map { it.domain }.toSet()
        if (covered.size != REQUIRED_DOMAIN_COUNT) problems.add("domain-coverage:${covered.size}")
        if (ENTRIES != ENTRIES.sortedBy { it.name }) problems.add("entry-order-not-stable")
        for (row in ENTRIES) {
            if (!NAME_RE.matches(row.name)) problems.add("name:${row.name}")
            if (row.description.length !in MIN_DESCRIPTION..MAX_DESCRIPTION) {
                problems.add("description-length:${row.name}:${row.description.length}")
            }
            if (!row.inputSchema.contains("additionalProperties=false")) {
                problems.add("schema:${row.name}")
            }
            if (!HEX64.matches(row.schemaSha256)) problems.add("hash:${row.name}")
            if (row.timeoutMs <= 0 || row.timeoutMs > DEFAULT_TIMEOUT_MS) problems.add("timeout:${row.name}")
            if (row.maxOutputBytes <= 0 || row.maxOutputBytes > DEFAULT_MAX_OUTPUT_BYTES) {
                problems.add("max-output:${row.name}")
            }
            if (row.sideEffect == SideEffect.READ && row.risk == Risk.BLOCK) {
                problems.add("read-marked-block:${row.name}")
            }
            if (row.sideEffect == SideEffect.DESTRUCTIVE && row.risk == Risk.SAFE) {
                problems.add("destructive-marked-safe:${row.name}")
            }
            if (row.version.isBlank() || row.capabilities.isEmpty()) problems.add("version-capabilities:${row.name}")
            if (row.status == Status.WIRED && row.primaryTool.isEmpty()) problems.add("wired-without-tool:${row.name}")
            if (row.status == Status.INDEX_ONLY && row.shellFallback.isEmpty()) {
                problems.add("index-only-without-fallback:${row.name}")
            }
            if (row.backend == Backend.EXTERNAL && row.offline) problems.add("external-marked-offline:${row.name}")
        }
        // T-04: at least 80% of rows must state when NOT to use the tool.
        val limiters = listOf(
            "do not", "avoid", "never", "only when", "only for", "not for",
            "instead of", "reject", "requires a", "need a separate", "not a crash",
        )
        val withLimit = ENTRIES.count { row ->
            val d = row.description.lowercase(Locale.ROOT)
            limiters.any { d.contains(it) }
        }
        val ratio = withLimit * 100 / ENTRIES.size
        if (ratio < 80) problems.add("negative-guidance-ratio:$ratio")
        return Audit(
            entries = ENTRIES.size,
            domains = covered.size,
            wired = ENTRIES.count { it.status == Status.WIRED },
            indexOnly = ENTRIES.count { it.status == Status.INDEX_ONLY },
            offline = ENTRIES.count { it.offline },
            problems = problems,
        )
    }

    fun toJsonl(): String = buildString {
        ENTRIES.forEach { append(it.canonical()).append('\n') }
    }

    private fun terms(query: String): List<String> = query.lowercase(Locale.ROOT)
        .split(Regex("\\s+"))
        .map { it.trim(',', '.', ':', ';', '?', '!', '(', ')', '"') }
        .filter { it.length >= 2 && it !in STOP_WORDS }

    private val STOP_WORDS = setOf(
        "a", "an", "the", "of", "to", "for", "in", "on", "with", "and", "or",
        "is", "are", "be", "do", "does", "how", "can", "i", "me", "my",
        "please", "use", "using", "from", "by", "it", "this", "that", "into",
        "about", "not", "get", "give", "show", "want", "what", "which",
    )

    fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(64)
        bytes.forEach { sb.append(String.format(Locale.US, "%02x", it.toInt() and 0xff)) }
        return sb.toString()
    }
}
