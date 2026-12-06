package com.openminis.app.sandbox

import android.util.Log
import java.io.File

/**
 * Files the guest needs before *any* resolver works, and which a slim rootfs does not ship.
 *
 * The 2026-12-06 audit found the exact failure this prevents: `getent hosts` and
 * `socket.gethostbyname` resolved fine while `curl` and `urllib` answered
 * "Could not resolve host" / "Temporary failure in name resolution". Those two clients do not
 * share a code path with getent:
 *
 *  - curl (threaded resolver) passes `AI_ADDRCONFIG`, which silently drops every result when
 *    the guest cannot enumerate a non-loopback interface;
 *  - glibc's `getaddrinfo` reads `/etc/nsswitch.conf` for the hosts database; a missing file
 *    falls back to "dns" on glibc but the fallback differs across builds, and Ubuntu's stock
 *    file pulls in `mdns4_minimal` / `myhostname` modules that do not exist in a PRoot guest;
 *  - two A/AAAA questions sent in parallel (`single-request` off) are the classic way a
 *    ptrace-based sandbox drops one of the replies.
 *
 * So: write a minimal nsswitch, keep a hosts file with the loopback entries, and put resolver
 * options in resolv.conf that make the query shape boring. Everything here is idempotent and
 * only touches files whose absence is a bug, never a user's own content.
 */
object GuestNetworkBootstrap {

    private const val TAG = "GuestNetwork"

    private val NSSWITCH = """
# minis: keep host lookups on files+dns; the mdns/myhostname modules do not exist in PRoot.
passwd:         files
group:          files
shadow:         files
hosts:          files dns
networks:       files
protocols:      files
services:       files
ethers:         files
rpc:            files
""".trimIndent() + "\n"

    private val HOSTS = """
127.0.0.1        localhost localhost.localdomain
::1              localhost localhost.localdomain ip6-localhost ip6-loopback
""".trimIndent() + "\n"

    /** Resolver options that survive a ptrace sandbox and a flaky mobile uplink. */
    private const val RESOLV_OPTIONS =
        "options timeout:2 attempts:2 single-request rotate\n"

    data class Result(
        val wroteNsswitch: Boolean,
        val wroteHosts: Boolean,
        val tunedResolv: Boolean,
        val nameservers: List<String>,
        val options: String?,
    ) {
        fun summary(): String = buildString {
            append("nameservers=")
            append(if (nameservers.isEmpty()) "(none)" else nameservers.joinToString(","))
            if (wroteNsswitch) append(" nsswitch=written")
            if (wroteHosts) append(" hosts=written")
            if (tunedResolv) append(" resolv=tuned")
        }
    }

    fun ensure(rootfs: File): Result {
        var wroteNsswitch = false
        var wroteHosts = false
        var tuned = false
        var servers = emptyList<String>()
        var options: String? = null

        runCatching {
            val nss = File(rootfs, "etc/nsswitch.conf")
            val current = if (nss.isFile) nss.readText() else ""
            val hostsLine = current.lineSequence().firstOrNull { it.trimStart().startsWith("hosts:") }
            val healthy = hostsLine != null &&
                hostsLine.contains("files") &&
                hostsLine.contains("dns") &&
                !hostsLine.contains("mdns") &&
                !hostsLine.contains("myhostname")
            if (!healthy) {
                nss.parentFile?.mkdirs()
                nss.writeText(if (current.isBlank()) NSSWITCH else mergeHostsLine(current))
                wroteNsswitch = true
            }
        }.onFailure { Log.w(TAG, "nsswitch: ${it.message}") }

        runCatching {
            val hosts = File(rootfs, "etc/hosts")
            val current = if (hosts.isFile) hosts.readText() else ""
            if (!current.contains("localhost")) {
                hosts.parentFile?.mkdirs()
                hosts.writeText(if (current.isBlank()) HOSTS else HOSTS + current)
                wroteHosts = true
            }
        }.onFailure { Log.w(TAG, "hosts: ${it.message}") }

        runCatching {
            val resolv = File(rootfs, "etc/resolv.conf")
            if (resolv.isFile) {
                val current = resolv.readText()
                servers = current.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("nameserver ") }
                    .map { it.removePrefix("nameserver ").trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
                options = current.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("options ") }

                // Always rebuild the file: strip every options line, keep search/nameserver,
                // then add exactly our line. Appending to the old text without a trailing
                // newline produced `nameserver 1.1.1.1options timeout:2…` — one malformed
                // line, no resolver options at all, and glibc fell back to parallel
                // A/AAAA queries that PRoot answers with EAI_AGAIN in 1–4 ms.
                val body = current.lineSequence()
                    .filterNot { it.trimStart().startsWith("options ") }
                    .joinToString("\n")
                    .trimEnd()
                val wanted = RESOLV_OPTIONS.trim()
                if (options?.trim() != wanted || !current.endsWith("\n")) {
                    resolv.writeText(
                        buildString {
                            if (body.isNotEmpty()) {
                                append(body)
                                append('\n')
                            }
                            append(wanted)
                            append('\n')
                        },
                    )
                    tuned = true
                }
            }
        }.onFailure { Log.w(TAG, "resolv.conf: ${it.message}") }

        val result = Result(wroteNsswitch, wroteHosts, tuned, servers, options)
        if (wroteNsswitch || wroteHosts || tuned) Log.i(TAG, "resolver bootstrap: ${result.summary()}")
        return result
    }

    /**
     * Rewrites only the `hosts:` line so a distro-provided nsswitch keeps its other entries.
     * Duplicate `hosts:` lines are dropped: glibc uses the first one, and a stale second line
     * has confused more than one bug report.
     */
    private fun mergeHostsLine(current: String): String {
        val out = StringBuilder()
        var replaced = false
        for (line in current.lineSequence()) {
            if (line.trimStart().startsWith("hosts:")) {
                if (replaced) continue
                out.append("hosts:          files dns\n")
                replaced = true
            } else {
                out.append(line).append('\n')
            }
        }
        if (!replaced) out.append("hosts:          files dns\n")
        return out.toString()
    }
}
