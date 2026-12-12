# Sandbox execution contract

`sandbox/` runs every shell command inside a PRoot guest on the phone. PRoot is
a userspace path-translation runner built on `ptrace`: it is **not** an OS
security boundary. There is no PID namespace, no network namespace, no readonly
rootfs enforcement and no containment of a process that deliberately detaches.
The only guarantees here are the ones the supervisor actively enforces: a
deadline, a process-group kill, bounded output, bounded concurrency and an
audit record. This document is the map of those guarantees and their limits.

## The four surfaces

| Surface | Entry | Completion signal |
|---|---|---|
| Fresh process (default) | `FreshProcessShell` via `ExecutionCoordinator` | `process.waitFor()` + status file |
| Warm shell (rollback) | `PersistentShell` / `ShellExecutor` | in-band `__MINIS_DONE_<marker>_EXIT_` marker |
| Interactive terminal | `TerminalSession` | status `< 0` means signal |
| Device offload | `sandbox/offload/*` | bridge reply |

`ShellExecutionStrategy.DEFAULT = FRESH_PROCESS`; only the warm shell needs the
in-band marker or must be recycled after a timeout. `ForegroundCommandGroup`
makes each command a process-group leader via `setsid`, so the watchdog can
`kill(-pgid)` the whole group instead of destroying the PRoot process a daemon
depends on.

## One budget, one deadline

The bounds used to be scattered and did not compose:

| Concern | Old owner | Problem |
|---|---|---|
| Command timeout | `ShellTimeoutPolicy.forCommand` | guessed per command; a retry got a fresh full budget |
| Idle / quiet window | `FreshProcessShell.OUTPUT_QUIET_MS` etc. | separate clocks, not part of the deadline |
| Captured stdout | `TerminalSanitizer` (50k chars, 400k pre-cap) | caps the **result** after the full String is built |
| Captured stderr | `StderrDrain` | **unbounded** `StringBuilder` |
| Concurrency | `GlobalShellThrottle` | queue wait not charged to the same deadline |

`ExecutionBudget` fixes the composition rule: `D = start + totalMs`; every step
gets `min(stepBudget, remaining(D, now))`. Queue wait, start retries, the
output drain and the idle window all consume the same `D`. `forCommand()` lifts
`ShellTimeoutPolicy`'s per-command value into `totalMs` without changing that
policy's table (its tests stay authoritative).

`BoundedOutputAccumulator` fixes the *capture* bound. It is a byte ring per
stream: peak memory is `capBytes` plus the read buffer, independent of how much
the child wrote. Overflow **keeps draining and discards the oldest bytes** —
stopping the read would fill the pipe, and a writer the kernel has stopped
cannot answer its own deadline. It retains a **tail** (the stack trace and exit
summary are at the end), records `totalBytes / keptBytes / droppedBytes /
truncated`, and skips a dangling UTF-8 continuation byte when decoding the
window. `StderrDrain` is now wired to it with a 512 KiB default; the existing
`finish(waitMs)` signature and the PRoot-debug-line split are unchanged.

`TerminalSanitizer` still bounds what reaches the model (50k characters, head +
tail with an explicit omission marker). That is a **different** bound from the
capture bound; the two are not interchangeable and comments must not describe
one as if it were the other.

## One termination vocabulary

`ShellTermination` owns why a command ended. The distinction that matters to
the agent loop is `supervisorInitiated`: a timeout, cancellation, queue
rejection or output cap is our decision and is **not** evidence that the
command's logic is wrong; a non-zero exit or a signal is the command's result.

| Exit | Reason | Initiator |
|---|---|---|
| `0` | `success` | command |
| `1..123`, `126`, `127` | `exit_nonzero` | command |
| `124` | `timeout` (GNU `timeout(1)`, `FreshProcessShell`, `ShellExecutor`) | supervisor |
| `125` | `output_limit` / fail-closed sandbox error | supervisor |
| `130` (`FreshProcessShell.CANCELLED_EXIT`) | `cancelled` | supervisor / user |
| `128 + N` | `signal` (`SIGINT` 130, `SIGKILL` 137, `SIGTERM` 143, …) | command / our kill |
| `132 / 135 / 139 / 159` | `seccomp_crash` (`SIGILL` / `SIGBUS` / `SIGSEGV` / `SIGSYS`) | seccomp filter |
| `null` / negative | `unknown` | — |

Explicit flags (`startRejected`, `cancelled`, `timedOut`, `outputLimitHit`)
win over the numeric code: a run killed at its deadline is never relabelled
`success` because the process returned 0 while dying.

`SeccompFallbackPolicy` now derives `RETRYABLE_EXIT_CODES` and `signalName()`
from `ShellTermination.SECCOMP_FATAL_SIGNALS` instead of carrying a second
copy of the signal table. Its behaviour is unchanged: only an early (<1.5 s),
output-free death on one of those four codes retries once with
`PROOT_NO_SECCOMP=1`. `137`/`143` (our own kills) and `134` (SIGABRT) still do
not retry.

## Audit record

`SandboxAuditLine.build()` emits exactly one NDJSON line per execution:
`event=sandbox_exec`, optional `trace_id` / `span_id` (the board-7 `RunTrace`
correlation pointers), executable name, strategy, backend, exit code,
termination reason, `supervisor_initiated`, signal, duration, queue wait,
seccomp fallback, and per-stream byte stats.

It accepts **no command text, no arguments, no environment values and no
output content**. Those are precisely the fields a production trace would leak
into an eval dataset. Free-text fields pass through `TraceRedaction.safeText`
from the approval layer. Paths and executable names stay visible because they are needed
for an actionable run report.

## What PRoot does not guarantee

Stated plainly so nobody treats the sandbox as a security boundary:

- No readonly rootfs. Bind writes follow host permissions; `-b` `!` avoids
  destination symlink dereferencing, it does **not** mean readonly.
- No network namespace. The guest shares the host network; only specific
  config files are bound. No PID namespace either — host process visibility
  depends on explicit mounts.
- No containment of detached processes. The process-group deadline is
  cooperative lifecycle management, not isolation.
- Output caps cover **captured bytes only**. They do not bound files the guest
  creates, memory, CPU, or disk usage. There is no `rlimit` / cgroup pass on
  this Android runtime.
- Explicit host binds are not a secrecy allowlist. Credential directories
  must never be bound into the guest.

## Live audit and the runtime budget clock

`SandboxAuditLine` is a pure builder and `ExecutionBudget` is a
pure contract. Neither was live: no call site wrote the line, no sandbox event
reached the run trace, and a seccomp retry still received a fresh full timeout.
The loop closes at `ExecutionCoordinator` without touching
`FreshProcessShell`'s stdout reader.

`SandboxBudgetClock` is the runtime clock of the contract. One instance is created
per `execute()` call with `D = start + timeout`; queue wait, the fresh/warm
attempt and a seccomp retry all draw `min(stepBudget, remaining(D, now))` from
it. A retry that wakes with 100 ms left gets 100 ms, not another full timeout;
when the budget is exhausted the retry is skipped entirely. `Snapshot.line()`
emits one bounded NDJSON line for the run report. The clock is injectable, so
the composition rule is behaviour-tested without sleeping. It uses wall-clock
epoch ms to match `ShellTimeoutPolicy`; a monotonic clock is a known next step.

`SandboxRunAudit` is the emission boundary. It classifies the exit with the
single `ShellTermination` vocabulary, builds the redacted `SandboxAuditLine`
(no command text, argv, environment values or output content), correlates
`trace_id` / `span_id` with the live `RunTraceCollector`, and emits one
`sandbox` `TraceEvent` into `TraceLog`. That event is lifted by the live
collector into a real SANDBOX span, so "which shell command did this turn run"
is finally a query on the span tree rather than a grep through `events.jsonl`.
`executableNameOf()` keeps only the executable token and skips leading
`VAR=value` assignments so a secret can never become the `executable` field.

`ExecutionCoordinator.emitAudit()` is called on every path: fresh, warm,
user-stopped (also an early rejection) and queue timeout. One line per command
goes to `AppLogger` and one event to the trace. `SandboxRunAudit` is pure JVM;
tests pass their own `TraceLog` so the global sink stays untouched.

### Bounded stdout capture

`FreshProcessShell` no longer builds an unbounded `StringBuilder` while the
child writes. Every chunk is appended to a `BoundedOutputAccumulator` (512 KiB
tail, still draining after overflow so a stopped writer cannot wedge on a full
pipe), and the retained window is materialised once before stderr is appended.
The exact `StreamStats` for both streams are exposed through `stdoutStats()` /
`stderrStats()` and carried into `SandboxRunAudit.Facts`, so the audit line's
`stdout` / `stderr` objects are real measurements, not estimates.
`TerminalSanitizer` still bounds what reaches the model — a different bound,
unchanged. `SandboxBoundedCaptureTest` replays the read-loop contract without
an Android process.

## Host-bind governance (board 05)

`buildProotCommand()` deliberately binds the host's `/proc`, `/sys` and `/dev`
into the guest, plus any folder the user selected under
`/var/minis/mounts/<name>`. These are the holes the sandbox opens on purpose.
The blast radius of a sandbox is not set by the isolation technology but by the
host-side code serving those holes — two published microVM escapes crossed the
hardware boundary through symlink races on a workspace share and a guest-to-host
Unix socket forward without ever touching the virtualisation layer.

PRoot is a userspace path-translation runner on `ptrace`. It has no mount
namespace of its own to hide a path, so the only place a bind can be governed
is the host side, before the `-b` argument is built. `HostBindPolicy` is that
host-side gate:

- the three system channels are `ACKNOWLEDGED_RISK`, never a silent allow. Each
  names its residual explicitly: `/proc/self/exe`, `/proc/*/fd` and host PID
  visibility for `/proc`; `/dev/socket/*` AF_UNIX endpoints for `/dev` — a
  network namespace does **not** cover `AF_UNIX`, so those endpoints remain a
  documented open gap; `/sys` exposes host device and kernel knobs;
- a user-selected external mount is ALLOW only when its guest path is under
  `/var/minis/mounts/`, its host path is absolute, has no `..` segment or NUL,
  canonicalises outside the denied roots, and carries no credential marker.
  `File.canonicalPath` is checked as well as the literal string, so a symlink
  whose target resolves into a protected root is refused;
- denied roots include `/data/data`, `/data/user`, `/proc`, `/sys`, `/dev`,
  `/system`, `/vendor`, `/etc`, `/run`, `/var/run`, `/dev/socket`,
  `/sdcard/Android/data` and `/var/minis` itself. Denied markers include
  `.ssh`, `id_rsa`, `.gnupg`, `.aws`, `credentials`, `keystore` and `.minis`;
- every decision emits one redacted `host-bind` NDJSON line that carries the
  rule id and the guest path but **never the host path**. `systemChannelsLine()`
  is emitted once when the argv is assembled so the acknowledged holes appear
  in the run report.

`SessionMounts.build()` applies the policy to `externalMounts`; a refused bind
is added to `skipped` and never reaches `-b`. The internal session/global
directories are not re-checked — they are created by the app itself under its
own `filesDir`. `SandboxAuditLine` and the existing bind-order contract are
unchanged.

## Capability negotiation (board 05)

The prose list in "What PRoot does not guarantee" could not be consumed by a
gate, could not be asserted in CI, and rotted quietly when the runtime changed.
`SandboxCapabilityContract` turns it into a policy of 14 capabilities with a
three-state vocabulary:

- **PROVIDED** — the supervisor actively enforces it: path translation,
  one end-to-end deadline, the audit line, host-bind governance;
- **PARTIAL** — enforced with a named limit: process-group kill is lifecycle
  management not containment; output bounds cover captured bytes only; the
  seccomp filter can be turned off by the documented fallback;
- **ABSENT** — no kernel-level guarantee: readonly rootfs, network namespace,
  PID namespace, detached containment, rlimit/cgroup, host-bind secrecy and
  AF_UNIX egress control. These seven are the honest answer to "is this a
  security boundary?" — the runtime shares the host kernel.

`requiredGates()` derives the compensating controls from the ABSENT/PARTIAL set
alone (path access + command risk for the missing readonly rootfs; web URL
policy + data-flow guard for the missing network namespace; host-bind policy and
an explicit `af_unix_documented_gap` for the unconfined Unix socket path). It
never upgrades a status and never claims a namespace exists. A `seccomp`
fallback run adds its own declared gate.

`ExecutionCoordinator.emitAudit()` emits one `sandbox-capability` NDJSON line
next to the `SandboxAuditLine` on **every** execution path, carrying the
strategy, `seccomp_fallback`, the `trace_id` correlation pointer, the three
status counts, the absent capability names, and `security_boundary: false`.
A run report can now answer "under what isolation level did this command
actually run?" without reading prose. The board-13 wiring contract
`SandboxBudgetClock.forTimeout(` is deliberately kept.

## Monotonic budget clock (board 05)

`SandboxBudgetClock.forTimeout()` — the **production** factory used by
`ExecutionCoordinator` — now derives `nowMs()` from `System.nanoTime()`, a JVM
monotonic source, mapped into the epoch-ms domain that `ExecutionBudget`,
`ShellTimeoutPolicy` and the `sandbox_budget` NDJSON line all speak. A
forwards NTP jump can no longer truncate a run that barely started; a backwards
jump can no longer inflate `remainingMs()` beyond the original budget. The
public shape (`start_ms` / `now_ms` / `deadline_ms`, the injectable `clock`
parameter, the `forTimeout` name) is unchanged; the snapshot gains a
`monotonic` boolean so a report can tell the two modes apart. The original
wall-clock mode remains available for callers that explicitly want it, and its
existing composition tests stay authoritative.

Duration **measurements** in `ExecutionCoordinator` still use
`System.currentTimeMillis()` and can be skewed by a jump, but they never decide
whether a step may start — the deadline does.

## Known gaps

- **CPU / file-byte proxies, RSS and rlimit still unmeasured.** Board 05 adds
  `SandboxResourceMeter`: a monotonic elapsed value, wall-derived CPU proxy,
  real stdout+stderr byte totals as a file-byte proxy, `rss_mib = -1`, and a
  0.95 watermark with three application-level limits. These are *proxies*, not
  `cpu.max` / `memory.max` / `pids.max` / `io.max`; a real `/proc` sampler
  and an `rlimit` pass are not yet wired and still need a device.
- **Wall-clock deadline: fixed on the production path.** `forTimeout()` is now
  monotonic. The remaining exposure is the five `System.currentTimeMillis()`
  duration measurements in `ExecutionCoordinator`, which affect reporting
  only. `elapsedRealtime()` would require an Android API in a pure-JVM object;
  `System.nanoTime()` gives the same monotonicity without breaking JVM tests.
- **No `previous_response`-style capability negotiation for the toolchain.**
  `SandboxCapabilityContract` declares the *runtime* isolation level, but
  `SandboxToolchain` / `ToolchainBootstrap` still probe tools ad hoc; there is
  no negotiated tool capability set.
- **AF_UNIX egress is genuinely open.** A network namespace would not cover it,
  and `/dev/socket/*` is bound into the guest. `HostBindPolicy` refuses
  socket-bearing host roots for *user-selected* mounts, but the system `/dev`
  bind remains. Closing it needs a real mount namespace (a bwrap-style
  migration) or an execve-level broker, not another path check.
- **Structured `sandbox_exec` is chained; anchoring is still a file.**
  `SandboxChainBridge` publishes the full redacted line and `installEventSink`
  consumes it once into `audit-chain.jsonl` with its sha256 `result_hash`.
- **No kernel-level isolation.** `SandboxCapabilityContract` names seven ABSENT
  capabilities; a workload on the shared host kernel is still one system call
  away from the host. Moving to gVisor / a microVM is a platform decision, not
  a policy object.

## Board 05 tests

| Object | Test | Cases |
| --- | --- | --- |
| `HostBindPolicy` | `HostBindPolicyTest` | 18 |
| `SandboxCapabilityContract` | `SandboxCapabilityContractTest` | 16 |
| `SandboxBudgetClock` (monotonic) | `SandboxMonotonicBudgetTest` | 13 |

All three are pure JVM. Wiring is additionally pinned with `ProductionSources`
source-level contracts; the independent Python replica and the static
`--strict` gate are re-run on the synced worktree. Build artefacts and on-device
behaviour remain in the final CI pass.

## Board 05 full rewalk: evidence, truncation and a recomputable scorecard (board05-3)

The earlier board-05 notes ended with a 14-dimension equal-weight average of
6.79 and `can_claim_9=false`. The 2026-12 full rewalk re-audited that verdict:
PRoot genuinely is **not** an isolation boundary (it is a ptrace path-translation
layer; the real boundary is Android UID + SELinux + zygote seccomp, and fake
`uid=0` is only a forged return value), but three of the four "structural gaps"
were scoring choices, not physics — syscall allowlisting in the PRoot
translation layer, JVM-side resource limits, and VpnService egress are all
implementable. Equal weighting of "documentation" with "isolation" is what
produced 6.79. See `docs/research/sandbox-linux-runtime-2026-12-full-recheck.md`.

**Three-way evidence ledger.** `RuntimeEvidenceLedger` separates two axes that
the old scorecard conflated into a single `simulated` boolean:
`EvidenceClass ∈ {MEASURED, DECLARED, SIMULATED}` and
`RuntimeClass ∈ {DEVICE, EMULATOR, JVM}`. It projects 47 numeric fields of
`RunEvidence` into `Field(value: Long?, ...)`: the old `-1` sentinel becomes
`null + DECLARED + NO_DEVICE` (a real measurement of -1 is no longer
indistinguishable from "no device"), a pure-JVM harness value becomes
`SIMULATED` (never `MEASURED`), and only a real device run with a fingerprint
produces `MEASURED`. `invariants()` returns five kinds of violations so a
mutation test can go red. The startup line reports `measured=0` and
`runtime_class=jvm` in this build — that is the honest state, not a failure.

**Quantified UTF-8 truncation.** `BoundedOutputAccumulator.text()` already
walked back a cut multi-byte sequence at the tail, but "the code looks right"
is not an acceptance report. `StreamStats` now carries `utf8Valid` (default
`true`, so the four existing positional constructors are unchanged), `stats()`
computes it from `text()`, and `SandboxAuditLine` emits `utf8_valid` per stream.
`OutputTruncationEvidence` runs ASCII / 2-byte / 3-byte CJK / 4-byte emoji
streams with deliberately cut tails: a 2,000-case startup probe, a 100,000-case
CI suite with `utf8_valid_rate=1.0`, a 65,536 B boundary check, and a naive
control without the repairs that must produce U+FFFD (`mutation_red=true`). The
startup line explicitly says `startup-probe-only-full-suite-in-CI`.

**Recomputable 11-dimension scorecard.** `RuntimeScorecard` encodes the weighted
dimensions (weights sum to 100), the 9.16 ceiling **with full evidence**, the
3.49 "components only" score, the D2 hard ceiling of 8.5, D8 ≤ 8.4 without a
device fingerprint, and the short-board / missing-evidence 8.9 cap. It is plain
Kotlin so a test can recompute the number instead of trusting an adjective.
`BOARD05_EVIDENCE` lists only the three dimensions this build can point at with
a re-runnable JVM artifact; the startup line therefore reports
`claim_9_pass=false`, `evidence_missing=8`, `NO_DEVICE_FINGERPRINT`, and labels
9.16 as `engineering-ceiling-not-measured`. **This board does not reach 9.0** —
8.9 is a cap (`cappedScore = min(weighted, 8.9)`), not a score: with 3/11
dimensions the actual weighted value is 4.564; full evidence without a device
gives 9.112 clamped to 8.9; components only gives 3.49. The gap is in evidence
artifacts (device fingerprint, 1,000
process-group terminations with an external observer, path-canonical property
tests, two-pass tar preflight, chain recomputation and `sandbox_exec` backrefs),
not in weights. Those nine items are listed in `EXCEPTIONS.md` section V and
need a real device / instrumented / JNI environment.

Nothing here changes the PRoot execution path or claims a stronger isolation
boundary. WAMR AOT for pure-computation policy scripts and an opt-in VpnService
remain tracked as possible future work; bubblewrap, gVisor, Firecracker, AVF /
pKVM / Microdroid, CRIU and in-tracee seccomp are judged infeasible on Android
13 without root and are deliberately not stubbed out.

