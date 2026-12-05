# Contributing

Thanks for helping. This is an Android agent that runs a Linux userland on the
phone, so a change is judged by three things: does it keep the agent honest, does
it keep the device safe, and does it keep the build reproducible.

## Before you start

- Read [`SECURITY.md`](SECURITY.md) if your change touches tools, approvals,
  permissions, or anything that executes commands.
- Skim [`evals/README.md`](evals/README.md): behaviour changes are expected to come
  with an eval case.

## Build

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :app:assembleDebug          # APK at app/build/outputs/apk/github/debug/
./gradlew :app:testDebugUnitTest      # full unit-test suite
./gradlew :app:testDebugUnitTest --tests "com.openminis.app.evals.*"   # evals only
```

The repo ships a development signing key so a clone builds an installable APK.
Official builds inject their own key:

```bash
export MINIS_STORE_FILE=/secure/minis-release.jks
export MINIS_STORE_PASSWORD=…
export MINIS_KEY_ALIAS=minis
export MINIS_KEY_PASSWORD=…
```

A dev-key APK cannot upgrade an official install (different signature) — that is
expected, not a bug.

## Pull requests

1. One concern per PR. A refactor plus a behaviour change is two PRs.
2. `testDebugUnitTest` must be green; CI runs it, the `evals` job publishes a
   scorecard, and neither is allowed to fail silently.
3. New user-visible text goes through `values/` + `values-zh/` resources — no
   hard-coded Chinese or English in Composables.
4. Touching a tool, a permission, or the approval path? Say so in the description
   and explain the failure mode you considered.
5. Keep `ChatViewModel` from growing: new logic belongs in a testable object
   (`provider/`, `agent/`, `tools/`), not another method on the ViewModel.

## Commit messages

`area: what changed` — e.g. `provider: honour Retry-After on 429`. Explain *why* in
the body when the change is not self-evident; the diff already shows *what*.

## Reporting bugs

Use the issue template. Include versionCode, device, Android version, and the
smallest reproduction. Logs: `Settings → Logs` (they are redacted, but skim before
pasting).

## License

By contributing you agree your work is licensed under the [Apache License 2.0](LICENSE).
