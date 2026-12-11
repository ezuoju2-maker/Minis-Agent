package com.openminis.app.tools

/**
 * The preinstalled-tool directory the model can actually search.
 *
 * [CliAssetManifest] is the shipping inventory, but before this file nothing
 * published it to `tool_search`: ToolRoutePlanner's recommendation was a fixed
 * 18-line table and its comment claimed it picked "the highest-tier usable
 * asset" from the manifest, which it did not do. So a large tool inventory
 * existed on disk while the agent still had to guess a shell command.
 *
 * This object merges two evidence layers:
 *  - the shipping inventory, mapped to a common row shape (declared by the
 *    repository, NOT verified on a device);
 *  - a 63-row security-tool matrix expanded from the 2026-12 full rewalk's
 *    58 research rows (combined entries split, two extra verdicts added). Each
 *    row separates "an arm64 package/asset exists" from "runs inside PRoot
 *    without root", names the kernel capability it needs, and gives either a
 *    degraded local command or an explicit remote-execution route.
 *
 * "Declared ready" and "verified on device" are deliberately different
 * numbers. Nothing here has been smoke-tested on a real Android 13 device, so
 * [verifiedOnDevice] is false for every row and [availability] reports
 * `verification_status=unverified`. Counting names is not evidence that a tool
 * works. Pure JVM, no Android, no org.json, deterministic order by name.
 */
object PreinstalledToolDirectory {

    const val TAG = "tool-directory"
    const val POLICY_VERSION = "board03-2"
    /** 58 research rows, with combined entries split and two extra verdicts
     * (Falco, sslscan) made explicit: 63 concrete rows. */
    const val SECURITY_MATRIX_ROWS = 63

    enum class Verdict { RUNNABLE, DEGRADED, UNAVAILABLE, UNVERIFIED }
    enum class Capability {
        NONE, RAW_SOCKET, PTRACE, GPU, KERNEL_MODULE, GUI_JRE, LARGE_RUNTIME, NET_ADMIN,
    }

    data class Row(
        val name: String,
        val domain: String,
        val supply: String,
        val verdict: Verdict,
        val capability: Capability,
        val command: String,
        val alternative: String,
        val remoteOffload: Boolean,
        val evidence: String,
        val summary: String,
        val verifiedOnDevice: Boolean = false,
    ) {
        /** One bounded NDJSON line. No target, secret or payload is ever here. */
        fun ndjson(): String = buildString(320) {
            append("{\"tool\":\"").append(name).append('"')
            append(",\"domain\":\"").append(domain).append('"')
            append(",\"supply\":\"").append(esc(supply.take(90))).append('"')
            append(",\"verdict\":\"").append(verdict.name.lowercase()).append('"')
            append(",\"capability\":\"").append(capability.name.lowercase()).append('"')
            append(",\"remote_offload\":").append(remoteOffload)
            append(",\"evidence\":\"").append(esc(evidence.take(80))).append('"')
            append(",\"verified_on_device\":").append(verifiedOnDevice)
            append('}')
        }

        /** What tool_search hands back: exact command, tier, and the honest limit. */
        fun describe(): String = buildString(260) {
            append(name).append(" [").append(domain).append(" | ").append(verdict.name.lowercase())
            if (capability != Capability.NONE) append(" | needs ").append(capability.name.lowercase())
            append(" | ").append(supply.take(64)).append("]")
            if (command.isNotEmpty()) append(" run: ").append(command.take(140))
            if (alternative.isNotEmpty()) append(" | else: ").append(alternative.take(100))
            if (remoteOffload) append(" | REMOTE-ONLY: provision a cloud/desktop backend, do not try locally")
            append(" | declared, not device-verified")
        }

        private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", " ").replace("\t", " ")
    }

    data class Availability(
        val rows: Int,
        val matrixRows: Int,
        val declaredRunnable: Int,
        val declaredDegraded: Int,
        val declaredUnavailable: Int,
        val unverified: Int,
        val remoteOffload: Int,
        val verifiedOnDevice: Int,
        val securitySubdomains: Int,
        val declaredReadyRate: Double,
        val verifiedRate: Double,
    ) {
        /** Names are not evidence: this is false until a real device matrix runs. */
        val evidenceComplete: Boolean get() = verifiedOnDevice > 0 && verifiedRate > 0.0
    }

    private fun r(
        name: String, domain: String, supply: String, verdict: Verdict,
        capability: Capability, command: String, alternative: String,
        remoteOffload: Boolean, evidence: String, summary: String,
    ) = Row(name, domain, supply, verdict, capability, command, alternative,
        remoteOffload, evidence, summary)

    /**
     * 63 concrete security-tool rows (58 researched entries expanded), judged
     * on Android 13 / PRoot aarch64 / no root.
     * supply = upstream artefact fact; verdict = local runnability judgement;
     * neither is a device measurement. Tools that only work with a kernel
     * capability we do not have are marked remoteOffload instead of being
     * quietly left in a list as if they worked.
     */
    val SECURITY_MATRIX: List<Row> = listOf(
        // ---- reconnaissance ----
        r("nmap", "recon", "Debian/Kali arm64 .deb exists", Verdict.DEGRADED, Capability.RAW_SOCKET,
            "nmap -sT -Pn --unprivileged --top-ports 100 <authorised-host>",
            "full SYN/ARP discovery needs a provisioned backend", false,
            "A:Kali pool; C:PRoot raw socket report",
            "Connect scan only; -sS/-sn need SOCK_RAW/AF_PACKET"),
        r("masscan", "recon", "official release only x86_64; arm64 unverified", Verdict.UNAVAILABLE, Capability.RAW_SOCKET,
            "", "naabu -scan-mode connect / nmap -sT, or remote executor", true,
            "A:official release assets; B:arm64 unverified",
            "AF_PACKET sender; no CAP_NET_RAW on the device"),
        r("rustscan", "recon", "official arm64 asset unverified; needs nmap", Verdict.UNVERIFIED, Capability.RAW_SOCKET,
            "", "nmap -sT --top-ports 100", false,
            "B:upstream dependency docs; arm64 asset unverified",
            "Only a concurrent nmap wrapper; inherits the same raw-socket limit"),
        r("naabu", "recon", "ProjectDiscovery linux_arm64 release", Verdict.DEGRADED, Capability.RAW_SOCKET,
            "naabu -host <authorised-host> -scan-mode connect -top-ports 100",
            "default SYN needs CAP_NET_RAW; use connect mode", false,
            "A:PD releases",
            "Connect-mode port scan is usable; SYN mode is not"),
        // ---- web and API ----
        r("OWASP ZAP", "web", "official linux/arm64 image (~1.09 GB compressed), pure Java", Verdict.DEGRADED, Capability.LARGE_RUNTIME,
            "", "zap-api lightweight script or remote ZAP; ~1 GB is not phone-sized", true,
            "A:Docker Hub zaproxy/zap-stable",
            "Java-only but too large for an always-on device install"),
        r("Burp Suite Community", "web", "official Linux package x86_64; arm64 unverified", Verdict.UNAVAILABLE, Capability.GUI_JRE,
            "", "mitmproxy / ZAP / remote desktop session", true,
            "A:PortSwigger download page; arm64 unverified",
            "Desktop GUI + JRE; no arm64 package and no headless phone path"),
        r("ffuf", "web", "Go official release linux_arm64", Verdict.RUNNABLE, Capability.NONE,
            "ffuf -u <url>/FUZZ -w <wordlist> -mc 200,301 -t 20", "", false,
            "A:ffuf releases", "Pure HTTP fuzzer, static arm64"),
        r("feroxbuster", "web", "Rust release aarch64-unknown-linux-gnu (glibc)", Verdict.RUNNABLE, Capability.NONE,
            "feroxbuster -u <url> --depth 2 --threads 20", "glibc must match the Ubuntu 24.04 rootfs", false,
            "A:feroxbuster releases", "Recursive content discovery, pure userland"),
        r("httpx", "web", "official v1.12.0 linux_arm64.zip ~17.1 MB", Verdict.RUNNABLE, Capability.NONE,
            "httpx -u <host> -status-code -title -tech-detect", "ICMP-based probes unavailable; TCP probes fine", false,
            "A:PD releases", "HTTP probe with tech detection, static arm64"),
        r("nuclei", "web", "official linux_arm64", Verdict.RUNNABLE, Capability.NONE,
            "nuclei -u <url> -t <templates> -severity low,medium,high,critical",
            "template library downloaded on demand", false,
            "A:PD releases", "Template-driven scanner, TCP/HTTP only"),
        r("sqlmap", "web", "pure Python; Kali/Debian all-arch package", Verdict.RUNNABLE, Capability.NONE,
            "sqlmap -u <authorised-url> --batch --level 1 --risk 1", "authorised target and scope only", false,
            "A:Kali package index", "Python engine, no kernel capability needed"),
        r("wpscan", "web", "Ruby gem; Kali arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "wpscan --url <authorised-url> --no-update", "slow on a phone; keep the scan bounded", false,
            "A:Kali package index", "WordPress scanner, pure userland"),
        r("nikto", "web", "Perl; Kali arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "nikto -h <authorised-url> -Tuning 1,2,3", "slower than nuclei on a phone", false,
            "A:Kali package index", "Web server scanner, pure userland"),
        r("katana", "web", "official linux_arm64", Verdict.DEGRADED, Capability.NONE,
            "katana -u <url> -d 2 -silent", "headless-browser mode needs Chromium", false,
            "A:PD releases", "Crawler; plain HTTP mode usable, browser mode limited"),
        // ---- exploitation frameworks ----
        r("Metasploit Framework", "exploit", "Kali arm64 .deb ~252 MB (6.5.12)", Verdict.DEGRADED, Capability.LARGE_RUNTIME,
            "msfvenom / offline exploit index lookup only",
            "full msfconsole + handlers need a provisioned backend", true,
            "A:Kali pool arm64 .deb",
            "Installable but slow; many modules need raw sockets or low ports"),
        r("searchsploit", "exploit", "data + shell script; Kali arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "searchsploit --json <term>", "", false,
            "A:Kali package index", "Offline Exploit-DB lookup"),
        r("pwntools", "exploit", "pure-Python wheel", Verdict.DEGRADED, Capability.PTRACE,
            "python3 -c 'from pwn import remote; ...'",
            "local process()/gdb.debug() need ptrace; use qemu-user", false,
            "A:PyPI; B:PRoot ptrace analysis",
            "remote() over TCP works; local debugging is blocked by PRoot"),
        // ---- passwords ----
        r("hashcat", "password", "Kali arm64 .deb 8.0.0 ~9.3 MB", Verdict.UNAVAILABLE, Capability.GPU,
            "", "john with a small wordlist; large jobs to a GPU backend", true,
            "A:Kali pool; A:PRoot no /dev/dri",
            "CPU backend runs but no OpenCL device exists; not useful on device"),
        r("John the Ripper", "password", "Kali arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "john --wordlist=<small-list> <hashfile>", "keep wordlists small", false,
            "A:Kali package index", "Offline recovery, pure userland"),
        r("hydra", "password", "Kali arm64 package", Verdict.DEGRADED, Capability.NONE,
            "hydra -l <user> -P <list> -t 4 <authorised-host> <service>",
            "limit threads on weak networks", false,
            "A:Kali package index", "Network login audit; device CPU limits concurrency"),
        r("crunch", "password", "small C tool; Kali arm64", Verdict.RUNNABLE, Capability.NONE,
            "crunch <min> <max> <charset> -o <file>", "", false,
            "A:Kali package index", "Wordlist generation, pure userland"),
        // ---- traffic ----
        r("tshark", "traffic", "Kali/Debian arm64 package", Verdict.DEGRADED, Capability.RAW_SOCKET,
            "tshark -r <capture.pcap> -q -z io,phs",
            "live capture needs AF_PACKET; record via in-app HTTP proxy instead", false,
            "A:Debian arm64; A:libpcap EPERM without CAP_NET_RAW",
            "Offline pcap analysis only; no live capture"),
        r("tcpdump", "traffic", "arm64 package", Verdict.DEGRADED, Capability.RAW_SOCKET,
            "tcpdump -r <capture.pcap> -nn", "live -i any fails with EPERM", false,
            "A:Debian arm64; A:AF_PACKET requirement", "Offline pcap read only"),
        r("Zeek", "traffic", "source build possible; Kali arm64 package unverified", Verdict.UNVERIFIED, Capability.RAW_SOCKET,
            "zeek -r <capture.pcap>", "offline pcap only; realtime needs AF_PACKET", false,
            "B:source analysis; arm64 package unverified", "Offline log generation, arm64 supply unconfirmed"),
        r("Suricata", "traffic", "Kali arm64 package", Verdict.DEGRADED, Capability.KERNEL_MODULE,
            "suricata -r <capture.pcap> -c <config>", "eBPF/XDP modes need kernel capabilities", false,
            "A:Kali pool; A:XDP/eBPF requirement", "Offline pcap IDS mode; no live/XDP path"),
        // ---- forensics ----
        r("Volatility 3", "forensics", "pure Python pip", Verdict.RUNNABLE, Capability.NONE,
            "vol -f <dump> windows.info", "dump must be acquired outside the app", false,
            "A:Volatility docs (no acquisition capability)",
            "Analyses an externally acquired memory dump; does not acquire one"),
        r("binwalk", "forensics", "Kali arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "binwalk -B <firmware>", "", false,
            "A:Kali package index", "Firmware signature scan"),
        r("foremost", "forensics", "arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "foremost -i <image> -o <out>", "", false,
            "A:Debian arm64", "File carving, pure userland"),
        r("exiftool", "forensics", "Perl script, architecture independent", Verdict.RUNNABLE, Capability.NONE,
            "exiftool -j <file>", "", false,
            "A:Debian package index", "Metadata extraction, pure userland"),
        r("steghide", "forensics", "small C/C++ tool; arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "steghide info <file>", "", false,
            "A:Debian arm64", "Steganography triage, pure userland"),
        // ---- reverse engineering ----
        r("Ghidra", "reverse", "official arm64 Linux asset unverified; JVM layer plausible", Verdict.UNVERIFIED, Capability.LARGE_RUNTIME,
            "", "rizin / radare2 + objdump static analysis", true,
            "B:community aarch64 builds; official arm64 unverified",
            "Headless analyser is memory-heavy; keep as an extension/remote item"),
        r("rizin", "reverse", "Kali/Termux arm64 package", Verdict.DEGRADED, Capability.PTRACE,
            "rizin -A -q -c 'pdf' <binary>", "debug mode needs ptrace; use static analysis", false,
            "A:Kali/Termux arm64", "Static reversing works; live debugging blocked"),
        r("gdb", "reverse", "arm64 package", Verdict.UNAVAILABLE, Capability.PTRACE,
            "", "qemu-user -g or purely static analysis", true,
            "A:Debian arm64; A:PRoot owns ptrace",
            "Installable, but PRoot already traces the target process"),
        r("objdump", "reverse", "binutils aarch64 package", Verdict.RUNNABLE, Capability.NONE,
            "objdump -d <binary>", "", false,
            "A:Debian arm64", "Disassembly, pure userland"),
        r("angr", "reverse", "pure Python (some native deps)", Verdict.DEGRADED, Capability.NONE,
            "python3 -c 'import angr; ...'", "slow symbolic execution on a phone", false,
            "A:PyPI", "Userland symbolic execution; no ptrace needed"),
        r("frida", "reverse", "frida-server needs ptrace/SELinux; Gadget needs APK repack", Verdict.UNAVAILABLE, Capability.PTRACE,
            "", "Frida Gadget in a repacked OWN APK is outside PRoot scope", true,
            "A:Frida docs; A:Android SELinux", "No injection into other processes on a non-root device"),
        // ---- wireless ----
        r("aircrack-ng", "wireless", "arm64 package installable", Verdict.DEGRADED, Capability.NET_ADMIN,
            "aircrack-ng <capture.cap> -w <list>",
            "monitor mode / injection needs net_admin ioctl; offline cap check only", false,
            "A:Debian arm64; A:monitor-mode requirement", "Offline capture validation only"),
        r("bettercap", "wireless", "Go/arm64 build possible", Verdict.UNAVAILABLE, Capability.RAW_SOCKET,
            "", "HTTP proxy mode only, or a remote executor", true,
            "A:bettercap docs; A:AF_PACKET requirement",
            "ARP spoofing needs AF_PACKET; no local equivalent"),
        // ---- cloud, container and supply chain ----
        r("trivy", "cloud", "official arm64 static binary", Verdict.RUNNABLE, Capability.NONE,
            "trivy fs --severity HIGH,CRITICAL <path>",
            "vulnerability DB must be pre-seeded or downloaded", false,
            "A:Aqua Security releases", "Image/filesystem/SBOM scanner, structured JSON"),
        r("grype", "cloud", "official linux_arm64 tar.gz", Verdict.RUNNABLE, Capability.NONE,
            "grype <image-or-sbom> -o json", "pair with syft for SBOM generation", false,
            "A:Anchore releases", "SBOM vulnerability matching, pure userland"),
        r("syft", "cloud", "official linux_arm64 tar.gz", Verdict.RUNNABLE, Capability.NONE,
            "syft <path> -o json", "", false,
            "A:Anchore releases", "SBOM generation, pure userland"),
        r("prowler", "cloud", "pure Python / pip", Verdict.RUNNABLE, Capability.NONE,
            "prowler <provider> --output-formats json", "read-only audit; needs cloud credentials", false,
            "A:Prowler docs", "Read-only cloud posture audit"),
        r("kube-bench", "cloud", "Go cross-build possible; official arm64 asset unverified", Verdict.UNVERIFIED, Capability.NONE,
            "kube-bench --benchmark <version>", "compare against an offline kubectl dump", false,
            "B:upstream source; official arm64 release unverified",
            "Offline benchmark comparison; no live cluster required"),
        r("checkov", "cloud", "pure Python pip", Verdict.RUNNABLE, Capability.NONE,
            "checkov -d <path> -o json", "tfsec was archived into checkov", false,
            "A:PyPI / Bridgecrew docs", "IaC static analysis, pure userland"),
        r("osv-scanner", "cloud", "official release includes arm64", Verdict.RUNNABLE, Capability.NONE,
            "osv-scanner --lockfile=<lockfile> --format json",
            "go install path requires a newer Go toolchain; prefer the binary", false,
            "A:Google OSV releases", "Open-source vulnerability matching, structured JSON"),
        r("tfsec", "cloud", "archived and absorbed into checkov", Verdict.UNAVAILABLE, Capability.NONE,
            "", "checkov", false,
            "A:upstream archive notice", "Do not ship a deprecated standalone binary"),
        // ---- OSINT ----
        r("theHarvester", "osint", "pure Python pip", Verdict.RUNNABLE, Capability.NONE,
            "theHarvester -d <domain> -b all -l 50",
            "egress rate limits; query public sources only", false,
            "A:PyPI", "Public-source email/host collection"),
        r("recon-ng", "osint", "Python, reduced maintenance", Verdict.RUNNABLE, Capability.NONE,
            "recon-ng -r <workspace>", "many modules need API keys", false,
            "A:upstream repo", "OSINT framework, pure userland"),
        r("sherlock", "osint", "pure Python pip", Verdict.RUNNABLE, Capability.NONE,
            "sherlock <username> --print-found", "observe site rate limits", false,
            "A:PyPI", "Public username enumeration"),
        r("holehe", "osint", "pure Python pip", Verdict.RUNNABLE, Capability.NONE,
            "holehe <email>", "observe site rate limits", false,
            "A:PyPI", "Public account-existence check"),
        r("maigret", "osint", "pure Python pip", Verdict.RUNNABLE, Capability.NONE,
            "maigret <username> --json", "observe site rate limits", false,
            "A:PyPI", "Public profile discovery"),
        // ---- detection and defence ----
        r("YARA", "defense", "source build; official arm64 binary unverified", Verdict.UNVERIFIED, Capability.NONE,
            "yara <rules.yar> <sample>", "compile in the rootfs, or use sec_yara_match offline", false,
            "A:VirusTotal docs; arm64 binary unverified", "Pattern engine, userland once built"),
        r("Sigma", "defense", "rule set + pySigma pure Python", Verdict.RUNNABLE, Capability.NONE,
            "sigma check <rules> <event>", "", false,
            "A:SigmaHQ", "Detection rules, no runtime dependency"),
        r("Semgrep", "defense", "pure-Python fallback when no arm64 wheel", Verdict.DEGRADED, Capability.NONE,
            "semgrep --config auto <path>", "slower without a native wheel", false,
            "A:Semgrep docs", "SAST, pure userland"),
        r("ClamAV", "defense", "Kali arm64 package; clamscan needs no daemon", Verdict.RUNNABLE, Capability.NONE,
            "clamscan --no-summary <path>", "signature database is large", false,
            "A:Debian arm64", "Offline signature scan, pure userland"),
        r("Falco", "defense", "requires kernel module / eBPF", Verdict.UNAVAILABLE, Capability.KERNEL_MODULE,
            "", "remote collector or host-side audit", true,
            "A:Falco docs", "Kernel-level sensor; impossible inside PRoot"),
        // ---- CTF and TLS ----
        r("CyberChef", "ctf", "offline web app (Node + browser)", Verdict.DEGRADED, Capability.GUI_JRE,
            "", "open the offline page in the host WebView, or use minis-cap codec", false,
            "A:GCHQ repo", "Browser-based codec toolkit; host WebView is the practical path"),
        r("SageMath", "ctf", "arm64 supply unverified; heavy compile", Verdict.UNVERIFIED, Capability.LARGE_RUNTIME,
            "", "sympy for symbolic math", true,
            "B:package index; arm64 unverified", "Do not preinstall on a phone"),
        r("stegsolve", "ctf", "Java jar", Verdict.DEGRADED, Capability.GUI_JRE,
            "", "headless use is limited; use steghide/exiftool", false,
            "A:upstream jar", "Image steganography viewer, needs JRE and display"),
        r("testssl.sh", "tls", "bash + openssl, architecture independent", Verdict.RUNNABLE, Capability.NONE,
            "testssl.sh --fast --parallel <host>:443", "slow; bound the run", false,
            "A:testssl.sh repo", "TLS audit, pure userland"),
        r("openssl", "tls", "arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "openssl s_client -connect <host>:443 -servername <host>", "", false,
            "A:Debian arm64", "TLS inspection and certificate chain"),
        r("sslyze", "tls", "Python with native OpenSSL bindings; arm64 needs a build", Verdict.DEGRADED, Capability.NONE,
            "sslyze <host>:443 --json_out <file>", "prefer testssl.sh / openssl s_client", false,
            "A:PyPI; arm64 wheel unverified", "TLS scanner, heavier to install"),
        r("sslscan", "tls", "C tool, arm64 package", Verdict.RUNNABLE, Capability.NONE,
            "sslscan --no-failed <host>:443", "", false,
            "A:Debian arm64", "Cipher/protocol enumeration, pure userland"),
    ).sortedBy { it.name }

    /** The shipping inventory mapped into the same row shape, without pretending it was measured. */
    private fun fromManifest(): List<Row> = CliAssetManifest.ALL.map { a ->
        val verdict = when (a.tier) {
            CliAssetManifest.Tier.A_READY -> Verdict.RUNNABLE
            CliAssetManifest.Tier.B_DEGRADED -> Verdict.DEGRADED
            CliAssetManifest.Tier.C_UNAVAILABLE -> Verdict.UNAVAILABLE
        }
        val capability = when (a.name) {
            "masscan", "rustscan", "bettercap", "tcpdump" -> Capability.RAW_SOCKET
            "hashcat" -> Capability.GPU
            "gdb", "strace" -> Capability.PTRACE
            "metasploit", "zaproxy" -> Capability.LARGE_RUNTIME
            "burpsuite", "maltego" -> Capability.GUI_JRE
            else -> Capability.NONE
        }
        Row(
            name = a.name,
            domain = a.domain.name.lowercase(),
            supply = if (a.arm64) "repo inventory: arm64 declared" else "repo inventory: arm64 not declared",
            verdict = verdict,
            capability = capability,
            command = a.command,
            alternative = a.alternative,
            remoteOffload = verdict == Verdict.UNAVAILABLE,
            evidence = "repo:CliAssetManifest",
            summary = a.summary,
        )
    }

    /** Matrix rows win on a name collision: they carry the arm64/kernel facts.
     * Kotlin Map.plus keeps the RIGHT-hand value, so the matrix must be last. */
    val ALL: List<Row> = (fromManifest().associateBy { it.name.lowercase() } +
        SECURITY_MATRIX.associateBy { it.name.lowercase() })
        .values
        .sortedBy { it.name }

    private val STOP_WORDS = setOf(
        "a", "an", "the", "of", "to", "for", "in", "on", "with", "and", "or",
        "is", "are", "be", "do", "does", "how", "can", "i", "me", "my",
        "please", "use", "using", "from", "by", "it", "this", "that",
        "into", "about", "not", "get", "give", "show", "want", "tool", "tools",
    )

    fun terms(query: String): List<String> = query.lowercase()
        .split(Regex("[^a-z0-9_-]+"))
        .map { it.trim('-', '_', '.') }
        .filter { it.length >= 2 && it !in STOP_WORDS }

    /** All terms must match; stable order keeps tool_search output byte-stable. */
    private fun score(row: Row, ts: List<String>): Int {
        val name = row.name.lowercase()
        val domain = row.domain.lowercase()
        val text = (row.summary + " " + row.alternative + " " + row.command +
            " " + row.supply + " " + row.evidence).lowercase()
        var total = 0
        for (t in ts) {
            var s = 0
            if (name.contains(t)) s += 8
            if (domain.contains(t)) s += 3
            if (text.contains(t)) s += 1
            if (s == 0) return -1
            total += s
        }
        // A locally runnable, non-remote answer is the better first suggestion.
        if (row.verdict == Verdict.RUNNABLE) total += 2
        if (row.remoteOffload) total -= 1
        return total
    }

    data class Hit(val row: Row, val score: Int)

    fun search(query: String, limit: Int = 6): List<Hit> {
        val ts = terms(query)
        if (ts.isEmpty()) return emptyList()
        return ALL.mapNotNull { r ->
            val s = score(r, ts)
            if (s < 0) null else Hit(r, s)
        }
            .sortedWith(compareByDescending<Hit> { it.score }.thenBy { it.row.name })
            .take(limit.coerceIn(1, 20))
    }

    fun byName(name: String): Row? = ALL.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun securitySubdomains(): Set<String> = SECURITY_MATRIX.map { it.domain }.toSet()

    /** Declared readiness is NOT device-verified readiness. Both are reported. */
    fun availability(): Availability {
        val runnable = ALL.count { it.verdict == Verdict.RUNNABLE }
        val degraded = ALL.count { it.verdict == Verdict.DEGRADED }
        val unavailable = ALL.count { it.verdict == Verdict.UNAVAILABLE }
        val unverified = ALL.count { it.verdict == Verdict.UNVERIFIED }
        val verified = ALL.count { it.verifiedOnDevice }
        return Availability(
            rows = ALL.size,
            matrixRows = SECURITY_MATRIX.size,
            declaredRunnable = runnable,
            declaredDegraded = degraded,
            declaredUnavailable = unavailable,
            unverified = unverified,
            remoteOffload = ALL.count { it.remoteOffload },
            verifiedOnDevice = verified,
            securitySubdomains = securitySubdomains().size,
            declaredReadyRate = (runnable + degraded).toDouble() / ALL.size,
            verifiedRate = verified.toDouble() / ALL.size,
        )
    }

    data class Audit(
        val rows: Int,
        val matrixRows: Int,
        val problems: List<String>,
    ) {
        val clean: Boolean get() = problems.isEmpty()
    }

    /** Invariants that stop the matrix from becoming a wish list. */
    fun audit(): Audit {
        val problems = buildList {
            if (SECURITY_MATRIX.size != SECURITY_MATRIX_ROWS) add("matrix-row-count:${SECURITY_MATRIX.size}")
            if (ALL.size != ALL.map { it.name.lowercase() }.distinct().size) add("duplicate-names")
            if (ALL.any { it.verifiedOnDevice }) add("device-verification-claimed-without-evidence")
            if (ALL.any { it.verdict == Verdict.UNAVAILABLE && !it.remoteOffload &&
                it.alternative.isBlank() }) add("unavailable-without-route")
            if (ALL.any { it.verdict == Verdict.UNVERIFIED && it.supply.contains("verified", ignoreCase = true) &&
                !it.supply.contains("unverified", ignoreCase = true) }) add("unverified-supply-labelled-verified")
            if (securitySubdomains().size < 10) add("security-subdomain-coverage-incomplete")
            if (ALL.any { it.verdict == Verdict.RUNNABLE && it.capability == Capability.RAW_SOCKET }) {
                add("raw-socket-tool-claimed-runnable")
            }
        }
        return Audit(ALL.size, SECURITY_MATRIX.size, problems)
    }

    fun line(): String = buildString(320) {
        val a = availability()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"rows\":").append(a.rows)
        append(",\"security_matrix_rows\":").append(a.matrixRows)
        append(",\"security_subdomains\":").append(a.securitySubdomains)
        append(",\"declared_runnable\":").append(a.declaredRunnable)
        append(",\"declared_degraded\":").append(a.declaredDegraded)
        append(",\"declared_unavailable\":").append(a.declaredUnavailable)
        append(",\"unverified\":").append(a.unverified)
        append(",\"remote_offload\":").append(a.remoteOffload)
        append(",\"verified_on_device\":").append(a.verifiedOnDevice)
        append(",\"declared_ready_rate\":")
        append(String.format(java.util.Locale.US, "%.3f", a.declaredReadyRate))
        append(",\"verified_rate\":")
        append(String.format(java.util.Locale.US, "%.3f", a.verifiedRate))
        append(",\"verification_status\":\"unverified\"")
        append(",\"clean\":").append(audit().clean)
        append('}')
    }

    fun toJsonl(): String = ALL.joinToString("\n") { it.ndjson() }
}
