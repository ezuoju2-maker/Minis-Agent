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

Before board 8 the bounds were scattered and did not compose:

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
from board 7. Paths and executable names stay visible because they are needed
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

## Live audit and the runtime budget clock (board 13)

Board 8 shipped `SandboxAuditLine` as a pure builder and `ExecutionBudget` as a
pure contract. Neither was live: no call site wrote the line, no sandbox event
reached the run trace, and a seccomp retry still received a fresh full timeout.
Board 13 closes the loop at `ExecutionCoordinator` without touching
`FreshProcessShell`'s stdout reader.

`SandboxBudgetClock` is the runtime half of the contract. One clock is created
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
`trace_id` / `span_id` with board 11's live `RunTraceCollector`, and emits one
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

## Known gaps

- **No CPU / RSS / file-byte attribution.** Board 13 emits `SandboxAuditLine`
  live with real per-stream byte stats, but there is still no `rlimit` / cgroup
  accounting pass on this Android runtime: that is not yet wired, so the line
  cannot report CPU time, peak RSS or file bytes written.
- **Wall-clock deadline, not monotonic.** `SandboxBudgetClock` uses
  `System.currentTimeMillis()` so a clock jump can shrink the budget. Moving it
  to `elapsedRealtime()` is the next increment.
- **No `previous_response`-style capability negotiation for the sandbox.**
  `SandboxToolchain` / `ToolchainBootstrap` still probe tools ad hoc.
