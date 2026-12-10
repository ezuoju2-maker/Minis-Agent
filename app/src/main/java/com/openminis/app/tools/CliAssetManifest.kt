package com.openminis.app.tools

/**
 * What the agent can actually run, and what it cannot.
 *
 * A tool inventory that lists a name without saying whether the arm64 binary
 * exists, whether PRoot without root can run it, and what to use instead is a
 * wish list. This manifest is the shipping inventory: every row carries an
 * availability tier, the resolved command, the authorisation scope and a
 * concrete alternative for the tools the phone cannot run. The offline
 * capability CLI is shipped as an asset; the rest are declared with honest
 * tiers so `tool_search` can hand the model a command that works.
 *
 * Pure JVM, no Android, no org.json. Deterministic order by name.
 */
object CliAssetManifest {

    const val TAG = "cli-manifest"
    const val POLICY_VERSION = "board03-1"

    /** A = arm64 static / preinstalled and runnable; B = needs a flag or a smaller engine; C = not runnable here. */
    enum class Tier { A_READY, B_DEGRADED, C_UNAVAILABLE }
    /** Passive inspection needs no authorisation; active scanning needs a scope; exploit needs token + allowlist + scope. */
    enum class Scope { PASSIVE, ACTIVE, EXPLOIT }
    enum class Domain {
        RECON, WEB_FUZZ, VULN, PASSWORD, FORENSICS, DEFENSE, FILE_TEXT, DATA_TABLE,
        DEV_BUILD, NET_API, CRYPTO, SYSTEM, DOC_OCR, BROWSER, ARCHIVE, DEVICE,
    }

    data class Asset(
        val name: String,
        val domain: Domain,
        val tier: Tier,
        val scope: Scope,
        val arm64: Boolean,
        val command: String,
        val alternative: String,
        val risk: String,
        val summary: String,
    ) {
        fun ndjson(): String = buildString(240) {
            append("{\"tool\":\"").append(name).append('"')
            append(",\"domain\":\"").append(domain.name.lowercase()).append('"')
            append(",\"tier\":\"").append(tier.name.lowercase()).append('"')
            append(",\"scope\":\"").append(scope.name.lowercase()).append('"')
            append(",\"arm64\":").append(arm64)
            append(",\"risk\":\"").append(risk).append('"')
            append(",\"command\":\"").append(esc(command.take(120))).append('"')
            append(",\"alternative\":\"").append(esc(alternative.take(90))).append('"')
            append('}')
        }

        private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", " ").replace("\t", " ")
    }

    data class Audit(
        val rows: Int,
        val ready: Int,
        val degraded: Int,
        val unavailable: Int,
        val domains: Int,
        val missingAlternatives: List<String>,
        val badScope: List<String>,
        val duplicates: List<String>,
        val problems: List<String>,
    ) {
        val clean: Boolean get() = problems.isEmpty()
    }

    private fun a(
        name: String, domain: Domain, tier: Tier, scope: Scope, arm64: Boolean,
        command: String, alternative: String, risk: String, summary: String,
    ) = Asset(name, domain, tier, scope, arm64, command, alternative, risk, summary)

    /** Shipping inventory. A_READY rows are runnable on the phone with no root. */
    val ALL: List<Asset> = listOf(
        // ---- shipped offline capability CLI (one call, no shell guesswork) ----
        a("minis-cap", Domain.FILE_TEXT, Tier.A_READY, Scope.PASSIVE, true,
            "minis-cap <action> <payload>", "minis-cap catalog", "safe",
            "Offline capability CLI: hash, codec, csv, json, regex, diff, math, unit, time, uuid, password, jwt, archive, text"),
        // ---- security: A_READY, Go/Rust static arm64 or preinstalled ----
        a("ffuf", Domain.WEB_FUZZ, Tier.A_READY, Scope.ACTIVE, true,
            "ffuf -u <url>/FUZZ -w <wordlist> -mc 200,301 -t 20", "minis-cap regex", "active",
            "Fast web fuzzer, static arm64 binary"),
        a("feroxbuster", Domain.WEB_FUZZ, Tier.A_READY, Scope.ACTIVE, true,
            "feroxbuster -u <url> --depth 2 --threads 20", "ffuf", "active",
            "Recursive content discovery, Rust static"),
        a("gobuster", Domain.WEB_FUZZ, Tier.A_READY, Scope.ACTIVE, true,
            "gobuster dir -u <url> -w <wordlist> -t 20", "ffuf", "active",
            "Directory/DNS/vhost enumeration, Go static"),
        a("httpx", Domain.RECON, Tier.A_READY, Scope.PASSIVE, true,
            "httpx -u <host> -status-code -title -tech-detect", "curl -I", "passive",
            "HTTP probe with tech detection, Go static"),
        a("katana", Domain.RECON, Tier.A_READY, Scope.PASSIVE, true,
            "katana -u <url> -d 2 -headless -silent", "httpx", "passive",
            "Crawler with headless mode disabled on device, Go static"),
        a("nuclei", Domain.VULN, Tier.A_READY, Scope.ACTIVE, true,
            "nuclei -u <url> -t <templates> -severity low,medium,high,critical", "nmap -sT", "active",
            "Template-driven vulnerability scanner, Go static"),
        a("subfinder", Domain.RECON, Tier.A_READY, Scope.PASSIVE, true,
            "subfinder -d <domain> -silent", "minis-dns", "passive",
            "Passive subdomain enumeration, Go static"),
        a("naabu", Domain.RECON, Tier.A_READY, Scope.ACTIVE, true,
            "naabu -host <host> -scan-mode c -top-ports 100", "nmap -sT", "active",
            "Port scan in connect mode only; raw SYN needs CAP_NET_RAW"),
        a("yara", Domain.FORENSICS, Tier.A_READY, Scope.PASSIVE, true,
            "yara <rules.yar> <sample>", "minis-cap regex", "passive",
            "Pattern matching engine for malware triage"),
        a("openssl", Domain.CRYPTO, Tier.A_READY, Scope.PASSIVE, true,
            "openssl s_client -connect <host>:443 -servername <host>", "minis-cap hash", "passive",
            "TLS inspection, certificate chain, cipher listing"),
        a("strings", Domain.FORENSICS, Tier.A_READY, Scope.PASSIVE, true,
            "strings -n 6 <file> | head -200", "minis-cap text", "passive",
            "Extract printable strings from a binary"),
        // ---- security: B_DEGRADED, runnable with a restricted flag or a smaller engine ----
        a("nmap", Domain.RECON, Tier.B_DEGRADED, Scope.ACTIVE, true,
            "nmap -sT -Pn -T3 --top-ports 100 <host>", "naabu -scan-mode c", "active",
            "Connect scan only inside PRoot; -sS/-O need raw sockets"),
        a("sqlmap", Domain.VULN, Tier.B_DEGRADED, Scope.EXPLOIT, true,
            "sqlmap -u <url> --batch --level 1 --risk 1", "ghauri", "exploit",
            "Python3 engine; needs an authorised target and scope"),
        a("nikto", Domain.VULN, Tier.B_DEGRADED, Scope.ACTIVE, true,
            "nikto -h <url> -Tuning 1,2,3", "nuclei", "active",
            "Perl web scanner; slower on a phone"),
        a("whatweb", Domain.RECON, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "whatweb -a 1 <url>", "httpx -tech-detect", "passive",
            "Ruby fingerprinting, keep aggression low"),
        a("hydra", Domain.PASSWORD, Tier.B_DEGRADED, Scope.EXPLOIT, true,
            "hydra -l <user> -P <wordlist> -t 4 <host> <service>", "john --wordlist", "exploit",
            "Network brute force; device CPU limits concurrency"),
        a("john", Domain.PASSWORD, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "john --wordlist=<list> <hashfile>", "hashcat", "passive",
            "Offline password recovery; use small wordlists"),
        a("tshark", Domain.FORENSICS, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "tshark -r <capture.pcap> -q -z io,phs", "minis-cap text", "passive",
            "Offline pcap parsing only; live capture needs CAP_NET_RAW"),
        a("zaproxy", Domain.VULN, Tier.B_DEGRADED, Scope.ACTIVE, false,
            "zap-baseline.py -t <url>", "nuclei", "active",
            "Headless baseline scan needs Java 17+, not shipped"),
        a("testssl", Domain.CRYPTO, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "testssl.sh --fast --parallel <host>:443", "openssl s_client", "passive",
            "Shell TLS audit; bash + openssl required"),
        a("exiftool", Domain.FORENSICS, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "exiftool -j <file>", "minis-cap text", "passive",
            "Perl metadata extractor; install on demand"),
        a("binwalk", Domain.FORENSICS, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "binwalk -B <firmware>", "strings", "passive",
            "Firmware signature scan, Python3"),
        a("volatility3", Domain.FORENSICS, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "vol -f <dump> windows.info", "strings", "passive",
            "Memory forensics, Python3, large profiles"),
        a("semgrep", Domain.DEFENSE, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "semgrep --config auto <path>", "minis-cap regex", "passive",
            "Static analysis, Python3, heavy on a phone"),
        a("trivy", Domain.DEFENSE, Tier.B_DEGRADED, Scope.PASSIVE, false,
            "trivy fs --severity HIGH,CRITICAL <path>", "semgrep", "passive",
            "Go static but needs a vulnerability DB download"),
        // ---- security: C_UNAVAILABLE, honest alternatives ----
        a("masscan", Domain.RECON, Tier.C_UNAVAILABLE, Scope.ACTIVE, false,
            "", "naabu -scan-mode c", "active", "Needs CAP_NET_RAW / raw sockets"),
        a("rustscan", Domain.RECON, Tier.C_UNAVAILABLE, Scope.ACTIVE, false,
            "", "nmap -sT --top-ports 100", "active", "Raw SYN scan needs CAP_NET_RAW"),
        a("responder", Domain.PASSWORD, Tier.C_UNAVAILABLE, Scope.EXPLOIT, false,
            "", "impacket examples", "exploit", "Needs LLMNR/NBT-NS poisoning privileges"),
        a("bettercap", Domain.NET_API, Tier.C_UNAVAILABLE, Scope.EXPLOIT, false,
            "", "httpx + minis-net", "exploit", "Needs raw packet injection"),
        a("tcpdump", Domain.FORENSICS, Tier.C_UNAVAILABLE, Scope.PASSIVE, false,
            "", "tshark -r <pcap>", "passive", "Live capture needs AF_PACKET"),
        a("metasploit", Domain.VULN, Tier.C_UNAVAILABLE, Scope.EXPLOIT, false,
            "", "nuclei + searchsploit", "exploit", "Over 1 GB with Ruby and a database"),
        a("burpsuite", Domain.WEB_FUZZ, Tier.C_UNAVAILABLE, Scope.ACTIVE, false,
            "", "zap-baseline.py / ffuf", "active", "Desktop GUI application"),
        a("maltego", Domain.RECON, Tier.C_UNAVAILABLE, Scope.PASSIVE, false,
            "", "subfinder + theHarvester", "passive", "Desktop GUI with proprietary transforms"),
        a("hashcat", Domain.PASSWORD, Tier.C_UNAVAILABLE, Scope.PASSIVE, false,
            "", "john --wordlist", "passive", "Needs a GPU / OpenCL runtime"),
        a("gdb", Domain.FORENSICS, Tier.C_UNAVAILABLE, Scope.PASSIVE, false,
            "", "radare2 / strings", "passive", "ptrace is restricted inside PRoot"),
        // ---- general-purpose top-tier tools ----
        a("ripgrep", Domain.FILE_TEXT, Tier.A_READY, Scope.PASSIVE, true,
            "rg -n --max-count 50 <pattern> <path>", "minis-find", "safe", "Fast recursive search"),
        a("fd", Domain.FILE_TEXT, Tier.A_READY, Scope.PASSIVE, true,
            "fd --max-depth 3 <pattern>", "minis-find", "safe", "Fast file finder"),
        a("jq", Domain.DATA_TABLE, Tier.A_READY, Scope.PASSIVE, true,
            "jq -c '<filter>' <file.json>", "minis-cap json", "safe", "JSON query"),
        a("yq", Domain.DATA_TABLE, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "yq e '.key' <file.yaml>", "minis-cap json", "safe", "YAML processor"),
        a("pandoc", Domain.DOC_OCR, Tier.A_READY, Scope.PASSIVE, true,
            "pandoc -f <from> -t plain <file>", "pdftotext", "safe", "Document conversion"),
        a("pdftotext", Domain.DOC_OCR, Tier.A_READY, Scope.PASSIVE, true,
            "pdftotext -f 1 -l 1 -layout <file.pdf> -", "minis-cap text", "safe", "PDF text layer extraction"),
        a("tesseract", Domain.DOC_OCR, Tier.A_READY, Scope.PASSIVE, true,
            "tesseract <image> stdout -l eng", "minis-cap text", "safe", "Offline OCR"),
        a("ffmpeg", Domain.DOC_OCR, Tier.A_READY, Scope.PASSIVE, true,
            "ffmpeg -i <in> -vn -ac 1 -ar 16000 <out.wav>", "minis-cap text", "safe", "Media transcoding"),
        a("imagemagick", Domain.DOC_OCR, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "magick <in> -resize 1024x <out>", "minis-cap text", "safe", "Image conversion"),
        a("duckdb", Domain.DATA_TABLE, Tier.A_READY, Scope.PASSIVE, true,
            "duckdb -c 'SELECT * FROM read_csv_auto(<f>) LIMIT 20'", "minis-cap csv", "safe", "In-process analytics"),
        a("sqlite3", Domain.DATA_TABLE, Tier.A_READY, Scope.PASSIVE, true,
            "sqlite3 -readonly <db> 'SELECT ... LIMIT 20'", "minis-cap csv", "safe", "SQL over a local database"),
        a("curl", Domain.NET_API, Tier.A_READY, Scope.PASSIVE, true,
            "curl -sS --max-time 20 <url>", "minis-web", "safe", "HTTP client"),
        a("httpie", Domain.NET_API, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "http --timeout 20 GET <url>", "curl", "safe", "Human-friendly HTTP client"),
        a("grpcurl", Domain.NET_API, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "grpcurl -plaintext <host>:<port> list", "curl", "safe", "gRPC reflection client"),
        a("git", Domain.DEV_BUILD, Tier.A_READY, Scope.PASSIVE, true,
            "git -C <repo> status --short", "minis-cap text", "safe", "Version control"),
        a("python3", Domain.DEV_BUILD, Tier.A_READY, Scope.PASSIVE, true,
            "python3 -c '<code>'", "minis-cap math", "safe", "General scripting"),
        a("node", Domain.DEV_BUILD, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "node -e '<code>'", "python3", "safe", "JavaScript runtime, install on demand"),
        a("go", Domain.DEV_BUILD, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "go version", "python3", "safe", "Go toolchain, install on demand"),
        a("base64", Domain.CRYPTO, Tier.A_READY, Scope.PASSIVE, true,
            "base64 -d <file>", "minis-cap codec", "safe", "Encoding utility"),
        a("xxd", Domain.CRYPTO, Tier.A_READY, Scope.PASSIVE, true,
            "xxd -l 256 <file>", "minis-cap codec", "safe", "Hex dump"),
        a("zipinfo", Domain.ARCHIVE, Tier.A_READY, Scope.PASSIVE, true,
            "zipinfo -1 <archive.zip>", "minis-cap archive", "safe", "Archive listing"),
        a("strace", Domain.SYSTEM, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "strace -f -e trace=file <cmd>", "minis-check", "safe", "ptrace is limited inside PRoot"),
        a("lsof", Domain.SYSTEM, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "lsof -p <pid>", "minis-check", "safe", "Open file listing"),
        a("theHarvester", Domain.RECON, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "theHarvester -d <domain> -b all -l 50", "subfinder", "passive", "OSINT collection, Python3"),
        a("searchsploit", Domain.VULN, Tier.B_DEGRADED, Scope.PASSIVE, true,
            "searchsploit --json <term>", "nuclei", "passive", "Exploit-DB lookup"),
        a("wpscan", Domain.VULN, Tier.B_DEGRADED, Scope.ACTIVE, true,
            "wpscan --url <url> --no-update", "nuclei", "active", "WordPress scanner, Ruby"),
        a("commix", Domain.VULN, Tier.B_DEGRADED, Scope.EXPLOIT, true,
            "commix --url <url> --batch", "sqlmap", "exploit", "Command injection, Python3"),
        a("xsstrike", Domain.VULN, Tier.B_DEGRADED, Scope.ACTIVE, true,
            "xsstrike -u <url> --skip", "nuclei", "active", "XSS scanner, Python3"),
        a("nxc", Domain.PASSWORD, Tier.B_DEGRADED, Scope.EXPLOIT, true,
            "nxc smb <host> -u <user> -p <pass>", "impacket", "exploit", "Network exploitation, Python3"),
        a("impacket", Domain.NET_API, Tier.B_DEGRADED, Scope.ACTIVE, true,
            "python3 -m impacket.examples.<script> <args>", "nxc", "active", "Protocol library, Python3"),
        a("ghauri", Domain.VULN, Tier.B_DEGRADED, Scope.EXPLOIT, true,
            "ghauri -u <url> --batch", "sqlmap", "exploit", "SQLi engine, Python3"),
        a("minis-web", Domain.BROWSER, Tier.A_READY, Scope.PASSIVE, true,
            "minis-web <url>", "curl", "safe", "Shipped web fetch CLI"),
        a("minis-dns", Domain.RECON, Tier.A_READY, Scope.PASSIVE, true,
            "minis-dns <domain>", "subfinder", "safe", "Shipped DNS query CLI"),
        a("minis-find", Domain.FILE_TEXT, Tier.A_READY, Scope.PASSIVE, true,
            "minis-find <pattern> <path>", "ripgrep", "safe", "Shipped file search CLI"),
        a("minis-sandbox", Domain.SYSTEM, Tier.A_READY, Scope.PASSIVE, true,
            "minis-sandbox status", "apt", "safe", "Shipped package manager CLI"),
        a("minis-check", Domain.DEVICE, Tier.A_READY, Scope.PASSIVE, true,
            "minis-check", "minis-cap text", "safe", "Shipped device and sandbox diagnostics CLI"),
    ).sortedBy { it.name }

    /** Every C row needs an alternative; every EXPLOIT row needs an explicit scope; names are unique. */
    fun audit(): Audit {
        val rows = ALL.size
        val ready = ALL.count { it.tier == Tier.A_READY }
        val degraded = ALL.count { it.tier == Tier.B_DEGRADED }
        val unavailable = ALL.count { it.tier == Tier.C_UNAVAILABLE }
        val domains = ALL.map { it.domain }.distinct().size
        val missingAlternatives = ALL.filter {
            (it.tier == Tier.C_UNAVAILABLE || !it.arm64) && it.alternative.isBlank()
        }.map { it.name }
        val badScope = ALL.filter {
            it.scope == Scope.EXPLOIT && it.tier != Tier.C_UNAVAILABLE && it.risk != "exploit"
        }.map { it.name } + ALL.filter {
            it.tier == Tier.C_UNAVAILABLE && it.command.isNotBlank()
        }.map { it.name }
        val duplicates = ALL.groupBy { it.name }.filter { it.value.size > 1 }.keys.toList()
        val problems = buildList {
            if (rows < 50) add("inventory-too-small:$rows")
            if (ALL.map { it.domain }.distinct().size < 16) add("domain-coverage-incomplete")
            if (missingAlternatives.isNotEmpty()) add("missing-alternatives")
            if (badScope.isNotEmpty()) add("bad-scope-or-command")
            if (duplicates.isNotEmpty()) add("duplicate-names")
            if (ALL.any { it.scope == Scope.PASSIVE && it.risk == "exploit" }) add("passive-exploit")
        }
        return Audit(rows, ready, degraded, unavailable, domains,
            missingAlternatives, badScope, duplicates, problems)
    }

    fun coverage(): Map<Domain, Int> = ALL.groupingBy { it.domain }.eachCount()

    fun forDomain(d: Domain): List<Asset> = ALL.filter { it.domain == d }

    fun byName(name: String): Asset? = ALL.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun toJsonl(): String = ALL.joinToString("\n") { it.ndjson() }

    fun line(): String = buildString(220) {
        val a = audit()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"rows\":").append(a.rows)
        append(",\"ready\":").append(a.ready)
        append(",\"degraded\":").append(a.degraded)
        append(",\"unavailable\":").append(a.unavailable)
        append(",\"domains\":").append(a.domains)
        append(",\"clean\":").append(a.clean)
        append('}')
    }
}
