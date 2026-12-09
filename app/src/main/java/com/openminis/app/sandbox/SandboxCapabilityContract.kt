package com.openminis.app.sandbox

/**
 * Machine-readable capability negotiation for the PRoot runtime.
 *
 * `docs/sandbox-execution.md` states the limits in prose: PRoot is a
 * userspace path-translation runner on `ptrace`, **not** an OS security
 * boundary; there is no readonly rootfs, no network/PID namespace, no
 * containment of a deliberately detached process, and no rlimit/cgroup
 * pass on this Android runtime. Prose cannot be consumed by a gate, cannot
 * be asserted in CI, and quietly rots when the runtime changes.
 *
 * This object turns those statements into a policy. The point of a sandbox
 * policy is not how strong the isolation is, but that what the agent may
 * touch is written down as an auditable contract. A gap that is tracked and
 * named is different from one that is silently accepted.
 *
 * Status vocabulary:
 *  - PROVIDED — the supervisor actively enforces it for every execution;
 *  - PARTIAL  — enforced, but with a documented limit on what it bounds;
 *  - ABSENT   — no kernel-level guarantee; the runtime shares the host kernel
 *               and is one system call away from the host.
 *
 * `requiredGates()` derives, from the ABSENT/PARTIAL set alone, which
 * compensating controls must be live for this execution. It never upgrades
 * a status and never claims a namespace exists. `line()` emits one
 * `sandbox-capability` NDJSON record per execution so a run report can
 * answer "under what isolation level did this command actually run?".
 *
 * Pure JVM: no Android, no org.json, deterministic.
 */
object SandboxCapabilityContract {

    const val TAG = "sandbox-capability"
    const val POLICY_VERSION = "board05-1"
    const val BACKEND = "proot-ptrace"

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Capability {
        PATH_TRANSLATION,
        DEADLINE,
        PROCESS_GROUP_KILL,
        OUTPUT_BOUND,
        AUDIT_LINE,
        SECCOMP_FILTER,
        HOST_BIND_GOVERNANCE,
        READONLY_ROOTFS,
        NET_NAMESPACE,
        PID_NAMESPACE,
        DETACHED_CONTAINMENT,
        RLIMIT_CGROUP,
        HOST_BIND_SECRECY,
        AF_UNIX_EGRESS_CONTROL,
    }

    data class Fact(
        val capability: Capability,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    /**
     * One row per capability. ABSENT rows are the point: they are the places
     * where the runtime shares the host kernel, not a claim we forgot to make.
     */
    val FACTS: List<Fact> = listOf(
        Fact(Capability.PATH_TRANSLATION, Status.PROVIDED, "PRootKernel.buildProotCommand -r <rootfs>"),
        Fact(Capability.DEADLINE, Status.PROVIDED, "SandboxBudgetClock / ExecutionBudget D=start+totalMs",
            mitigation = "monotonic production clock; wall-clock duration measurements remain"),
        Fact(Capability.PROCESS_GROUP_KILL, Status.PARTIAL, "ForegroundCommandGroup setsid + kill(-pgid)",
            residual = "cooperative lifecycle management, not containment of a detached process",
            mitigation = "ShellTermination.supervisorInitiated distinguishes our kill from a command result"),
        Fact(Capability.OUTPUT_BOUND, Status.PARTIAL, "BoundedOutputAccumulator 512 KiB tail per stream",
            residual = "bounds captured bytes only, not files created, memory, CPU or disk",
            mitigation = "TerminalSanitizer separately bounds what reaches the model"),
        Fact(Capability.AUDIT_LINE, Status.PROVIDED, "SandboxRunAudit -> SandboxAuditLine + TraceLog SANDBOX span"),
        Fact(Capability.SECCOMP_FILTER, Status.PARTIAL, "PRoot seccomp filter with PROOT_NO_SECCOMP=1 fallback",
            residual = "a fallback run has no seccomp filter at all",
            mitigation = "SeccompFallbackPolicy retries once only for an early output-free fatal signal"),
        Fact(Capability.HOST_BIND_GOVERNANCE, Status.PROVIDED, "HostBindPolicy evaluates external binds + acknowledges /proc,/sys,/dev"),
        Fact(Capability.READONLY_ROOTFS, Status.ABSENT, "-b is a bind, not readonly; writes follow host permissions",
            residual = "the guest can write anywhere host permissions allow",
            mitigation = "PathAccessPolicy system-root deny list + CommandRiskPolicy"),
        Fact(Capability.NET_NAMESPACE, Status.ABSENT, "the guest shares the host network; --fake-netlink only fakes netlink",
            residual = "outbound TCP/UDP is not confined by a network namespace",
            mitigation = "WebUrlPolicy four-layer egress check + DataFlowGuard marker correlation"),
        Fact(Capability.PID_NAMESPACE, Status.ABSENT, "host /proc is explicitly bound into the guest",
            residual = "host process visibility, /proc/self/exe and /proc/*/fd are reachable",
            mitigation = "PathAccessPolicy; no claim of a PID namespace"),
        Fact(Capability.DETACHED_CONTAINMENT, Status.ABSENT, "PRoot is ptrace path translation, not a security boundary",
            residual = "a process that deliberately detaches is not contained",
            mitigation = "process-group deadline only"),
        Fact(Capability.RLIMIT_CGROUP, Status.ABSENT, "no rlimit / cgroup v2 accounting pass on this Android runtime",
            residual = "no cpu.max / memory.max / pids.max / io.max; CPU, RSS and file bytes are unattributed",
            mitigation = "GlobalShellThrottle process admission + bounded output"),
        Fact(Capability.HOST_BIND_SECRECY, Status.ABSENT, "explicit host binds are not a secrecy allowlist",
            residual = "credential directories bound into the guest would be readable",
            mitigation = "HostBindPolicy denies credential markers and protected roots"),
        Fact(Capability.AF_UNIX_EGRESS_CONTROL, Status.ABSENT, "network namespaces do not cover AF_UNIX; /dev/socket/* is bound",
            residual = "a visible host unix socket path can still be connected from the guest",
            mitigation = "HostBindPolicy denies socket-bearing host roots; closing this needs a mount namespace"),
    )

    val BY_CAPABILITY: Map<Capability, Fact> = FACTS.associateBy { it.capability }

    fun status(c: Capability): Status = BY_CAPABILITY.getValue(c).status

    /**
     * Compensating controls that must be live given what the runtime does NOT
     * provide. Derived from the fact table, never hard-coded as a wish list.
     */
    fun requiredGates(seccompFallback: Boolean = false): List<String> {
        val gates = LinkedHashSet<String>()
        if (status(Capability.READONLY_ROOTFS) == Status.ABSENT) {
            gates += "path_access_policy"
            gates += "command_risk_policy"
        }
        if (status(Capability.NET_NAMESPACE) == Status.ABSENT) {
            gates += "web_url_policy"
            gates += "data_flow_guard"
        }
        if (status(Capability.PID_NAMESPACE) == Status.ABSENT ||
            status(Capability.DETACHED_CONTAINMENT) == Status.ABSENT) {
            gates += "process_group_deadline"
        }
        if (status(Capability.RLIMIT_CGROUP) == Status.ABSENT) {
            gates += "global_shell_throttle"
            gates += "bounded_output_accumulator"
        }
        if (status(Capability.HOST_BIND_SECRECY) == Status.ABSENT) {
            gates += "host_bind_policy"
        }
        if (status(Capability.AF_UNIX_EGRESS_CONTROL) == Status.ABSENT) {
            gates += "af_unix_documented_gap"
        }
        if (seccompFallback) gates += "seccomp_fallback_declared"
        return gates.toList()
    }

    /** The ABSENT set is the honest answer to "is this a security boundary?". */
    fun absent(): List<Capability> = FACTS.filter { it.status == Status.ABSENT }.map { it.capability }

    fun counts(): Triple<Int, Int, Int> = Triple(
        FACTS.count { it.status == Status.PROVIDED },
        FACTS.count { it.status == Status.PARTIAL },
        FACTS.count { it.status == Status.ABSENT },
    )

    /** One bounded NDJSON line, emitted once per execution next to the audit line. */
    fun line(
        strategy: String = "fresh_process",
        seccompFallback: Boolean = false,
        traceId: String? = null,
    ): String = buildString(420) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates(seccompFallback)
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"backend\":\"").append(BACKEND).append('"')
        append(",\"strategy\":\"").append(esc(strategy.take(32))).append('"')
        append(",\"trace_id\":\"").append(esc((traceId ?: "").take(64))).append('"')
        append(",\"seccomp_fallback\":").append(seccompFallback)
        append(",\"capabilities\":").append(FACTS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"").append(
            esc(absent().joinToString(",") { it.name.lowercase() }),
        ).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
        append('}')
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
