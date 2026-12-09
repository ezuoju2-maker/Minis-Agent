package com.openminis.app.sandbox

import java.io.File

/**
 * The host-bind allowlist: the boundary PRoot cannot enforce for itself.
 *
 * `PRootKernel.buildProotCommand()` deliberately binds the host's `/proc`,
 * `/sys` and `/dev` into the guest, plus any folder the user selected under
 * `/var/minis/mounts/<name>`. Those are the holes the sandbox itself opens.
 * The blast radius of a sandbox is not set by the isolation technology but by
 * the host-side code serving the holes you opened: two published Docker
 * Sandboxes escapes crossed a microVM boundary through symlink races on a
 * workspace share and a guest-to-host Unix socket forward, without ever
 * touching the hardware boundary.
 *
 * PRoot is a userspace path-translation runner on `ptrace`, not an OS
 * security boundary. It has no mount namespace of its own to hide a path, so
 * the only place these binds can be governed is the host side, before the
 * `-b` argument is built.
 *
 * This object makes that governance explicit and machine-readable:
 *  - the three system channels are `ACKNOWLEDGED_RISK`, never silent. Each
 *    carries the concrete residual (`/proc/self/exe`, `/proc/PID/fd`, host PID
 *    visibility, `/dev/socket/NAME` AF_UNIX endpoints) and the layer that
 *    compensates for it;
 *  - a user-selected external mount is ALLOW only when its guest path is in
 *    `/var/minis/mounts/`, its host path is absolute, has no `..` segment,
 *    canonicalises to a non-denied root, and carries no credential marker.
 *    Network namespaces do not cover `AF_UNIX`, so socket-bearing host
 *    directories are denied outright;
 *  - every decision is one redacted `host-bind` NDJSON line. No host path
 *    value is written into the line — only the rule id and the guest path.
 *
 * Pure JVM: no Android, no org.json, deterministic, synchronised.
 */
object HostBindPolicy {

    const val TAG = "host-bind"
    const val POLICY_VERSION = "board05-1"
    const val EXTERNAL_GUEST_PREFIX = "/var/minis/mounts/"

    enum class Action { ALLOW, ACKNOWLEDGED_RISK, DENY }

    enum class Channel(val guest: String, val residual: String, val mitigation: String) {
        PROC(
            "/proc",
            "/proc/self/exe, /proc/*/fd and host PID visibility; procfs is a window to the real kernel",
            "PathAccessPolicy + DataFlowGuard; no claim of a PID namespace",
        ),
        SYS(
            "/sys",
            "host device and kernel knobs are visible from the guest",
            "PathAccessPolicy system-root deny list",
        ),
        DEV(
            "/dev",
            "/dev/socket/* AF_UNIX endpoints survive a network namespace; /dev/* device nodes are host nodes",
            "GuestNetworkBootstrap + WebUrlPolicy for outbound; AF_UNIX is a documented open gap",
        ),
    }

    /** Denied host-side roots. A user folder selector must never resolve here. */
    val DENIED_ROOTS = listOf(
        "/proc", "/sys", "/dev", "/system", "/vendor", "/boot", "/odm", "/product",
        "/data/data", "/data/user", "/data/app", "/data/misc",
        "/etc", "/usr", "/bin", "/sbin", "/lib", "/lib64",
        "/var/run", "/run", "/dev/socket",
        "/sdcard/Android/data", "/storage/emulated/0/Android/data",
        "/var/minis", // guest paths, not host paths; binding them back would loop
    )

    /** Credential-bearing components that must never be mounted into a guest. */
    val DENIED_MARKERS = listOf(
        ".ssh", "id_rsa", "id_ed25519", ".gnupg", ".aws", ".kube",
        "credentials", "keystore", ".minis", "private_key", "shadow", "passwd",
    )

    data class Verdict(
        val action: Action,
        val rule: String,
        val reason: String = "",
        val guestPath: String = "",
        val channel: Channel? = null,
    ) {
        val allowed: Boolean get() = action != Action.DENY
    }

    private var seq = 0L

    /** The three system binds are required for the guest to boot. Acknowledge, do not pretend. */
    @Synchronized
    fun acknowledgeSystemChannels(): List<Verdict> = Channel.values().map { ch ->
        Verdict(
            action = Action.ACKNOWLEDGED_RISK,
            rule = "acknowledged-system-channel",
            reason = ch.residual,
            guestPath = ch.guest,
            channel = ch,
        )
    }

    @Synchronized
    fun evaluate(
        guestPath: String,
        hostPath: String,
        canonicalHost: String? = null,
    ): Verdict {
        val guest = guestPath.trim()
        val host = hostPath.trim()

        if (!guest.startsWith(EXTERNAL_GUEST_PREFIX) || guest.length <= EXTERNAL_GUEST_PREFIX.length) {
            return deny("guest-path-outside-mounts", "external binds must live under /var/minis/mounts/", guest)
        }
        if (guest.contains("..") || guest.contains('\u0000') || guest.contains('\\')) {
            return deny("guest-path-traversal", "guest path contains a traversal or control character", guest)
        }
        if (host.isEmpty() || !host.startsWith("/")) {
            return deny("host-path-not-absolute", "host path must be absolute", guest)
        }
        if (host.split('/').contains("..") || host.contains('\u0000')) {
            return deny("host-path-traversal", "host path contains a parent segment or NUL", guest)
        }
        val canonical = canonicalHost ?: runCatching { File(host).canonicalPath }.getOrNull() ?: host
        for (root in DENIED_ROOTS) {
            if (matches(canonical, root) || matches(host, root)) {
                return deny("host-root-denied", "host path resolves into a protected root", guest)
            }
        }
        val lowered = canonical.lowercase()
        for (marker in DENIED_MARKERS) {
            if (lowered.split('/').any { it == marker } || lowered.contains(marker)) {
                return deny("credential-dir-denied", "host path carries a credential marker", guest)
            }
        }
        return Verdict(Action.ALLOW, "allow-external-mount", guestPath = guest)
    }

    private fun matches(path: String, root: String): Boolean =
        path == root || path.startsWith(root.trimEnd('/') + "/")

    private fun deny(rule: String, reason: String, guest: String): Verdict =
        Verdict(Action.DENY, rule, reason, guest)

    /** One line per decision. Host paths are never written — only ids. */
    @Synchronized
    fun line(v: Verdict): String = buildString(240) {
        append("{\"seq\":").append(++seq)
        append(",\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"action\":\"").append(v.action.name.lowercase()).append('"')
        append(",\"rule\":\"").append(esc(v.rule)).append('"')
        append(",\"guest\":\"").append(esc(v.guestPath.take(96))).append('"')
        append(",\"channel\":\"").append(esc(v.channel?.guest ?: "")).append('"')
        append(",\"reason\":\"").append(esc(v.reason.take(160))).append('"')
        append('}')
    }

    /** One bounded summary of the acknowledged holes, emitted when a command is built. */
    @Synchronized
    fun systemChannelsLine(): String = buildString(320) {
        val chs = Channel.values()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"action\":\"acknowledged_risk\"")
        append(",\"channels\":\"").append(esc(chs.joinToString(",") { it.guest })).append('"')
        append(",\"count\":").append(chs.size)
        append(",\"af_unix_gap\":\"").append(esc(Channel.DEV.residual)).append('"')
        append(",\"mitigation\":\"").append(esc(Channel.DEV.mitigation)).append('"')
        append('}')
    }

    @Synchronized
    fun reset() {
        seq = 0L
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
}
