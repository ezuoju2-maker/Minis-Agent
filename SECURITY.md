# Security policy

## Supported versions

| version | supported |
|---|---|
| latest release (v2.1 and newer) | yes |
| older builds | no — upgrade first, the fix is usually already in |

## Reporting a vulnerability

Please **do not open a public issue** for anything that could be exploited before a
fix ships. Use GitHub's private channel:

1. Go to the [Security tab](https://github.com/ezuoju2-maker/Minis-Agent/security)
   → *Report a vulnerability*.
2. Include: affected version (`Settings → About` shows versionCode), device and
   Android version, the exact steps, and what an attacker gains.
3. If the report involves a leaked credential, rotate it first — do not paste a
   live key into the report.

You can expect an acknowledgement within 7 days and a status update within 30 days.
Credit is given in the release notes unless you ask otherwise.

## What counts as a vulnerability here

Minis runs a real Linux userland on the phone and gives a model control over it, so
the interesting boundary is **model output → device state**, not only network input:

- escaping the sandbox (PRoot/seccomp), reaching files outside the session roots
- getting a tool to run without the approval the UI promises
- prompt injection that makes the agent exfiltrate data, install software, or
  change its own approvals/permissions
- leaking API keys, OAuth tokens, or chat content to a third party (including
  through the model provider the user configured)
- weakening update integrity: forged APK, downgrade, tampered update channel

## Hardening already in place

- Every tool result is wrapped in `<external_content>` and the system prompt tells
  the model to treat it as data — indirect injection has to fight that boundary.
- `CommandRiskPolicy` blocks destructive shell patterns (root wipes, fork bombs,
  `curl | sh`, `mkfs`, device writes) before execution, independent of the model.
- `SecretScan` refuses to write credential-shaped strings into the workspace.
- Writes are checkpointed (`checkpoint_restore`) and file writes are confined to
  `PathAccessPolicy.writableRoots()`.
- OAuth tokens live in encrypted preferences excluded from cloud backup and
  device-to-device transfer (`backup_rules.xml`, `data_extraction_rules.xml`).
- Release builds can be signed with an injected keystore (`MINIS_STORE_FILE`,
  `MINIS_STORE_PASSWORD`, `MINIS_KEY_ALIAS`, `MINIS_KEY_PASSWORD`); `BuildConfig.OFFICIAL_SIGNING`
  records whether that happened.

## Out of scope

- Anything that requires a rooted device or an unlocked bootloader
- Malicious skills/MCP servers the user explicitly installed — report them, but the
  trust decision is the user's
- Denial of service that only affects the reporting user's own session
