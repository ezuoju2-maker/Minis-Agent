# Configuration system and its audit boundary

`config/` owns how a setting is described, resolved, validated, confirmed,
written, audited and reverted. The `minis-config` bridge is the only path an
agent can use to change the app; the user-facing confirmation card and the
config-audit screen are the two places that decision becomes visible.

## Numbering note (user-sequence board 21 / board21-1)

Like boards 14–20, `docs/` has no `board 21` label (0 hits), so this round adds
no collision. The historical ones remain and are NOT renamed:
`docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13` for sandbox
runtime audit, `docs/mcp.md` + `docs/security.md` use `board 12` for MCP
isolation, `docs/security.md` has four `(board 04)` sections,
`docs/observability.md` has "Audit chain (board 04)", `docs/i18n.md` uses
board 15, `docs/agent-loop.md` board 16, `docs/permissions.md` `board17-1`,
`docs/architecture.md` carries board 13 / 14 / 18 sections, the remote `main`
commit message says `(board 13)`, `docs/distribution.md` uses `board19-1` and
`docs/observability.md` uses `board20-1`.

**Document baseline (the tenth direction).** This file did not exist in HEAD
and does not exist locally → created from scratch (the same move as board 09's
`docs/skills.md` and board 10's `docs/memory.md`). Three other file kinds are
in play: `ConfigBridge.kt` / `ConfigSchema.kt` / `ConfigValue.kt` /
`ConfigAuditLog.kt` and the rest of the 28+14 config package files are
**byte-identical to HEAD** and edited in place; `docs/observability.md` (294
local lines), `docs/permissions.md` (421), `docs/architecture.md` (461),
`docs/security.md` (423), `AndroidManifest.xml` (392) and `ChatViewModel.kt`
(14 170) carry all earlier accumulated edits and are only appended to /
wired; and all 14 `app/src/test/.../config/` test files are **HEAD-only** in
the sparse checkout, so board 21 adds three NEW test files and asserts the
existing contracts against HEAD without materialising any of them.

## Scope line

Board 20 owns the evidence a running app leaves behind (logs, correlation
ids, span trees, crash / ANR / tombstone reports, self-checks, probes) and
whether every one of those writers redacts before a user shares a file.
Board 21 owns **the lifecycle of a setting**. The overlap is deliberate:
board 20 found one unredacted crash writer in `filesDir/logs/`; board 21
finds the same shape in `config_audit` — four audit writers, one masked.

## What is already here (22 PROVIDED, do not rebuild it)

`ConfigSchema` is a sealed nine-kind type system with min/max, maxLength,
regex, enum cases, Optional, Array and Json. `ConfigField` is one declarative
interface; `ConfigBuiltins` registers 58 items into `ConfigRegistry`, which
resolves dotted paths, splits collection paths and gives an actionable
`explainUnknownPath()` rather than silently dropping a typo [citation:8].
`ConfigBridge.performWriteBatch()` runs `normalize → schema.validate →
field.validate` before any write; `ConfigAccess` is HIDDEN / READONLY /
READWRITE and `ConfigRisk` is NORMAL / SENSITIVE / DESTRUCTIVE.

`ConfigConfirmationGate` is a Mutex-guarded queue with a 120 s timeout,
`ConfigAuditLog` is a 13-column SQLite table with a 1 000-row cap, three
indexes, a `revision` StateFlow and an `onOpen()` column migration, and
`ConfigAuditScreen` / `ConfigAuditDetailScreen` render the readable summary.
`ConfigValue.SECRET_KEYS` (five leaf names), `redactingSecrets()`,
`maskScalarSecret()` and `RedactedConfigValue` mask object payloads and scalar
secret fields; `$$NAME` references are deliberately left intact because they
are references, not credentials [citation:7]. `ConfigReadableLeakTest` proves
the readable text never leaves in a bridge response. `MinisConfigPermissionStore`
is an opt-out switch, `ConfigWriteWarnings` is a nesting-safe ThreadLocal
collector, and seven collections plus Room-backed provider/model config
complete the surface.

## The finding: one SQLite table, four audit writers, one masked

`ConfigBridge.performWriteBatch()` constructs `ConfigAuditEntry` in **four**
places — TIMEOUT, batch REJECTED, per-row REJECTED and APPLIED. Before board
21 only the APPLIED row preferred `r.auditNewValue` (a masked scalar) or
`redactingSecrets()` (a masked object payload). The other three wrote
`r.oldValue.jsonString()` and `r.newValue.jsonString()` **verbatim**. The
APPLIED REMOVE branch additionally wrote `snapshotCollectionChild()` verbatim;
that snapshot reads every field of the child, including `apiKey` and
`password`.

All of it is rendered by `ConfigAuditScreen` via
`displayJSON(entry.oldValueJSON)` and `displayJSON(entry.newValueJSON)`. So a
key the user **CANCELLED**, a confirmation that **TIMED OUT**, the **PREVIOUS**
key of a field being changed, or the credentials of a provider being
**REMOVED** all landed in cleartext on the very screen that reviews the
change. A cancelled write is still a durable secret. This is the board-20
"one directory, two crash writers, one redacted" shape, one board later.

A second, smaller hole: `ConfigSchema.Str.validate()` compiled the schema
regex inside `try { Regex(regex) } catch { null }` and then guarded with
`if (re != null && !re.matches(s))`. An uncompilable regex therefore accepted
EVERY string silently — validation, a hard boundary, was fail-open.
`PrefsStringField` exposes the `regex` parameter but no shipped field passes
one, so this is a latent rather than active leak.

## What board 21 really changes

- **`config/ConfigBridge.kt`**: three pure helpers become the single boundary
  — `auditSafe(v) = v.redactingSecrets()`, `auditNewOf(r)` prefers the
  pre-masked `r.auditNewValue`, and `auditOldOf(r)` additionally masks a
  scalar old value when the row is a secret field. All four audit rows, the
  APPLIED initial values, the response `applied` display strings and the
  REMOVE snapshot now go through them. No new rule table is introduced, so
  the two existing redactors cannot drift from this boundary.
- **`config/ConfigSchema.kt`**: an uncompilable regex now throws a typed
  `ConfigError.InvalidValue("invalid regex in schema: …")` instead of skipping
  the check. `RegexMismatch` is unchanged for valid patterns, and the nine
  other schema branches are untouched.
- **`docs/config.md`**: this file.
- **`ChatViewModel.kt`**: one contract line plus three guard verdict/audit
  lines appended to the send path. All thirteen earlier accumulated contract
  lines remain.
- **7 new Kotlin files**: 4 pure-JVM objects in `config/contract/`, 3 test
  files with 80 new `@Test`.

### Four new pure-JVM objects

Zero `android.*`, `androidx.*`, `org.json` imports, zero `buildList`.

- **`ConfigAuditRedactionGuard.kt`** — 4 writers / 3 leak surfaces / 5 secret
  keys / 1 previously-masked writer / 2 screen renderers / 1 000-row cap;
  `shipped()` = `BOUNDARY_PARTIAL` (DEGRADED, shippable), `beforeFix()` =
  `LEAK_PATH_DETECTED` (BLOCKED), `withCompleteKeyList()` = `ALL_PATHS_REDACTED`.
- **`ConfigSourcePrecedenceGuard.kt`** — 5 sources / 9 schema kinds / 3 access
  / 3 risk / 58 registered items / 14 config tests / 3 validation steps;
  `shipped()` = `PRECEDENCE_IMPLICIT`, `beforeFix()` = `SOURCE_LOST`,
  `withExplicitPrecedence()` = `PRECEDENCE_EXPLICIT`, `audit()` records
  `atomic_writes = 0` [citation:2][citation:5][citation:9].
- **`ConfigIntegrityGuard.kt`** — 6 mutable surfaces (`clearAll`,
  `markReverted`, `CONFLICT_REPLACE`, rolling prune, empty `onUpgrade`, no
  hash chain), 13 columns, 3 indexes, 4 statuses, 1 board-04 chained sink
  (`events.jsonl` only), 5 verifier checks [citation:4].
- **`ConfigurationSurfaceContract.kt`** — **30 capabilities: 22 PROVIDED /
  2 PARTIAL / 6 ABSENT**, continuing boards 8–20's 17→…→29;
  `requiredGates()` grows from 51 to **52** (new gate
  `shared_config_audit_redaction`); `line()` carries `config_doc_lines:166` /
  `config_doc_lines_at_head:0` / `audit_writers:4` / `secret_keys:5` /
  `leak_surfaces:3` / `config_sources:5`.

Every audit line is redacted NDJSON with `security_boundary: false`; no key,
value, path, id, message or user data is logged, only counts, classes,
versions and verdict names.

## Known gaps after this round

- The 2 PARTIAL rows stay partial. `SECRET_KEYS` is a case-sensitive
  allow-list of five leaf names: a future `token`, `secret`,
  `client_secret`, `access_token`, `authorization` or `private_key` would
  still pass unmasked, and `ConfigSchema.Json.validate()` is a no-op. The
  five sources (builtin default, SharedPreferences, Room, `$$` env reference,
  CLI write) still have no published precedence chain, no schema version or
  sha256 drift fingerprint [citation:5], and every write uses
  `SharedPreferences.edit().apply()` with no temp+rename or fsync [citation:9].
- The 6 ABSENT rows are repo-wide zero hits: a config-audit integrity chain
  (board 04's `AuditChain` is wired to `events.jsonl` only, and
  `docs/observability.md` has recorded this since board 04), a schema
  version / drift CI gate, atomic config writes with fsync, a CI gate that
  binds SENSITIVE fields to `SECRET_KEYS`, a config-value prompt-injection
  eval [citation:10], and a real-device config regression.
- **No real Kotlin build locally.** Only JRE 11 is available — no kotlinc,
  gradle or Android SDK. The seven new Kotlin files get lexical delimiter
  balance, a pure-JVM dependency scan and manual semantic review; the
  redaction-boundary matrix, source-precedence decisions, integrity matrix,
  `ConfigValue.redactingSecrets()` behaviour and 30/52 contract arithmetic
  are **really compiled and run on a JVM** and checked line-by-line against
  an independent Python replica. Kotlin compilation, the JVM unit-test
  suite, manifest merge, a Gradle build and real-device config / confirm /
  audit behaviour are left to the account-side Actions run after the final
  atomic commit. These claims must not be conflated.
