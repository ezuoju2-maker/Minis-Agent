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
one as if it were the other. Board 13 wired the fresh stdout path too:
`FreshProcessShell` now appends every read chunk to a `BoundedOutputAccumulator`
instead of an unbounded `StringBuilder`, materialises the retained tail once
before stderr is appended, and exposes `stdoutStats()` / `stderrStats()` for
the audit line. The drain keeps reading after the cap, so a noisy writer still
cannot wedge on a full pipe.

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

## One runtime deadline (board 13)

`ExecutionBudget` was a contract with no caller. `ExecutionCoordinator.execute()`
now creates `budget = ExecutionBudget.forCommand(command)` and one `startedAt`
at the very start of the request, before queueing. Both strategies receive that
same pair and compute `clampStepMs(timeout, startedAt, now)` for the command's
timeout. Queue wait, start retries and a seccomp retry therefore consume the
same `D = startedAt + totalMs`; a command admitted late gets the remaining
slice, never a fresh full timeout. `emitAudit` warns when the run reaches `D`.

`CommandResult` carries only the audit facts (`strategy`, `stdoutStats`,
`stderrStats`, `seccompFallback`) — never the command text. The warm path uses
the same deadline and emits the same record.

## Live audit emission (board 13)

`SandboxRunAudit` is the bridge between a completed execution and the two
observability surfaces. It assembles `Facts`, asks the shared `ShellTermination`
vocabulary why the run ended, then:

1. `SandboxRunAudit.emit()` calls `TraceLog.record(kind = "sandbox", …)` so the
   board-11 live collector produces a real SANDBOX child span with the
   termination reason as its summary;
2. it returns the full `SandboxAuditLine.build()` NDJSON line, which
   `ExecutionCoordinator` writes via `AppLogger.info("sandbox_exec", line)`;
3. `traceId` comes from the installed `RunTraceCollector`, so the line and the
   span share one correlation pointer. A queue timeout is recorded as
   `start_rejected` rather than being silently dropped.

`SandboxRunAudit.executableOf()` keeps only `argv[0]` (last path segment),
skips `VAR=value` assignments and caps it at 96 characters. No command text,
arguments, environment values or output content enter the audit path. Exactly
one line and one span per execution; early "stopped before start" returns are
not executions and are documented as such.

## Known gaps

- **The warm-shell stdout path is still not yet wired** to a capture-time
  bound. `PersistentShell` / `ShellExecutor` remain on their existing buffers;
  only the fresh path and stderr use `BoundedOutputAccumulator`. The warm path
  is the rollback strategy, so this is a smaller exposure, but it is not zero.
- **No `previous_response`-style capability negotiation for the sandbox.**
  `SandboxToolchain` / `ToolchainBootstrap` still probe tools ad hoc.
- **No cost/rlimit attribution** on the audit line (CPU time, peak RSS, file
  bytes written). Output caps cover captured bytes only, not files the guest
  creates.
- **No OTLP receiver for sandbox spans.** The line is in the local log and the
  live tree; shipping it off-device is still an opt-in, caller-driven export.
- **Queue deadlines are advisory at the throttle.** `GlobalShellThrottle` owns
  admission; the shared budget clamps the command timeout and records
  `queued_ms`, but cannot cancel a queued request itself.
