# Build and signing

Minis ships as a single GitHub APK. There is no app-store listing and no in-app
updater: a new version is a new APK the user installs over the old one, and the
app contains no code that downloads, verifies or installs packages.

## Build

```bash
./gradlew :app:assembleGithubDebug     # debug APK, development key
./gradlew :app:assembleGithubRelease   # release APK, needs the keystore below
```

The `github` product flavour is the only distribution target. It is the flavour
that may download the Lightpanda browser engine at first use (SHA-256 pinned, size
checked); that download is an engine binary inside the sandbox, not a package
install.

## Signing

Official builds are signed with a keystore injected at build time:

```bash
export MINIS_STORE_FILE=/secure/minis-release.jks
export MINIS_STORE_PASSWORD=…
export MINIS_KEY_ALIAS=minis
export MINIS_KEY_PASSWORD=…
./gradlew :app:assembleGithubRelease
```

A release build without those variables fails on purpose. The checked-in
development key (`app/signing/minis-signing.b64`) signs debug and perf builds only,
so local builds stay convenient without making a forged official release possible.
A dev build can never upgrade an official install, and vice versa; Android reports
the mismatch as `INSTALL_FAILED_UPDATE_INCOMPATIBLE` at install time.

## Release checklist

1. `./gradlew :app:testGithubDebugUnitTest` — green.
2. Bump `versionCode` / `versionName` in `app/build.gradle.kts`, add a `CHANGELOG.md` entry.
3. Tag, build, attach the APK, paste the SHA-256 into the release notes.
4. Update `docs/permissions.md` if the manifest permission set changed.

---

## Update and distribution cleanup (user-sequence board 19 / board19-1)

**Numbering note.** Like boards 14–18, `docs/` has no `board 19` label (0 hits), so this round adds no new collision. The historical ones remain and are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md` use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)` sections, `docs/i18n.md` uses board 15, `docs/agent-loop.md` uses board 16, `docs/permissions.md` uses `board17-1`, `docs/architecture.md` carries the board 13 / 14 / 18 sections, and the remote `main` commit message itself says `(board 13)`. This section uses `board19-1`.

**Document-baseline note (the eighth direction, MIXED WITH THREE FILE KINDS).** Board 18 hit a combination: a 404-line locally accumulated `architecture.md` plus two HEAD-only `res/xml` rule files. Board 19 hits three different baselines at once:

- `docs/distribution.md` and `app/src/test/java/com/openminis/app/distribution/DistributionSurfaceTest.kt` are **MISSING from the sparse checkout** (HEAD has 42 and 64 lines) → export from HEAD, then extend in place;
- 31 `res/values*/strings*.xml` files are **MISSING from the sparse checkout** (23 `strings.xml` + 8 `strings_config_readable.xml`) → export from HEAD, then delete dead lines;
- `CHANGELOG.md` (459 lines) and `app/build.gradle.kts` (365 lines) are **already on disk and byte-identical to HEAD** → edit in place, never re-export.

The verification script asserts the HEAD prefix of `distribution.md` and the existing surface test survives, every surviving locale file still parses as XML, and no HEAD-only file is accidentally dropped from the final blob upload.

**Scope line.** Board 18 owns the portable `.minisbak` package, the platform Auto Backup / D2D extraction rules, restore consistency, and the format / schema / credential boundary. Board 19 owns the *shape of a release*: which APK exists, how it is signed, how it is versioned, how the user obtains it, and — this round's whole point — the dead residue left behind when the in-app updater was deleted. Board 19 adds **no** updater, store channel, install permission, signing scheme or distribution feature. It only cleans up and pins the boundary.

### The decision that is already correct

This app deliberately has no in-app updater and no store listing: a new version is an APK the user installs. `docs/roadmap.md` lists both under "Explicitly not planned". `app/build.gradle.kts` declares exactly one product flavour (`github`, `isDefault = true`), `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, `versionCode = 250` and `versionName = "2.2.19-security-2026-12-07"`. Targeting API 36 matches the 2026-08-31 Google Play requirement for new apps and updates (existing apps must reach API 35 to stay available on newer devices).

Release signing is **fail-closed**: `MINIS_STORE_FILE` / `MINIS_STORE_PASSWORD` / `MINIS_KEY_ALIAS` / `MINIS_KEY_PASSWORD` must be injected or any `assemble*Release` throws. The checked-in `app/signing/minis-signing.b64` is a PUBLIC development key used only by `debug` / `perf`, so a dev build can never upgrade an official install — Android reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. `versionCode` is the platform's downgrade guard (`INSTALL_FAILED_VERSION_DOWNGRADE`), capped at 2 100 000 000 by Play. CI gates 16 KB ELF alignment on the **actual APK** via `scripts/verify_16kb_elf.py`, not on CMake flags, and publishes a rolling `latest-build` prerelease because CI artifacts need a signed-in session to download.

The existing `DistributionSurfaceTest.kt` is the real gem here: it walks every main `.kt` file as raw text and asserts the deleted checker / policy / state-store / auto-checker / pending-store classes, the release-repo constant, the two update preference keys, the install permission, the session API, the install action, the unknown-source settings action, the runtime capability probe and the install-shaped MIME combination never come back. That is a proper "the guard exists AND has a test" pattern.

### Six classes of residue (all reproducible, none denies the above)

A *previous* cleanup removed the updater but left its traces:

1. `app/build.gradle.kts` still declared one BuildConfig field for the removed update channel — **1 hit in the whole tree, ZERO readers**. A dead constant that would mislead the next reader into thinking a channel exists.
2. `CHANGELOG.md` 2.2.19 still advertised the deleted feature: "self update points at this repo", an "all versions" link, and "signature certificate compared before install". `GET_SIGNING_CERTIFICATES` / `signingInfo` / signer-digest code are **0 hits**. The release notes directly contradicted `docs/distribution.md` ("no in-app updater") and `docs/roadmap.md`.
3. Three `update_error_*` string resources survived in **all 23 locales** with ZERO `R.string.*` references — dead UI copy for a screen that no longer exists.
4. Four `cfgr_*` config-readability labels survived in **8 locales** with ZERO references: the update channel, its stable/beta values and the auto-check toggle. `ConfigReadableStrings.kt` maps 232 labels but never maps these four.
5. `network_default_route_covers` still listed "update checks" as one of the app's own routed requests in the base and zh locales, next to still-valid items (skill downloads, voice, weather, images).
6. No machine-readable statement of the boundary itself: which APK may install over which, why the dev key and the release key are mutually exclusive, and what a lower `versionCode` does. The individual facts were scattered across Gradle, CI, docs and one test.

All six are "the feature is gone but the description of it is not" — the same shape as board 18's "the guard exists but nobody proved what it guards".

### What board 19 really changes (cleanup, not features)

- **`app/build.gradle.kts`**: the orphan channel BuildConfig field is deleted (1 line). No other build configuration, signing logic, flavour, version or task graph is touched.
- **`CHANGELOG.md`**: the stale 2.2.19 "update" entry is rewritten to state that the in-app updater and channel constant were removed and that distribution is a manual GitHub APK install. History is not erased; the contradiction is.
- **31 `res/values*/strings*.xml` files**: **101 dead resource lines** are removed (3 keys × 23 locales = 69, 4 keys × 8 locales = 32). Every one had zero references and no dynamic `getIdentifier` lookup. Every touched file is re-parsed as real XML.
- **2 `strings_network.xml` files**: "update checks, " / "检查更新、" is dropped from the routed-requests sentence; the other four still-valid items are preserved verbatim.
- **`docs/distribution.md`**: this section is appended to the HEAD-only 42-line doc.
- **`DistributionSurfaceTest.kt`**: four assertions are added so the residue cannot return (orphan BuildConfig field, dead resource keys in every locale, rewritten CHANGELOG line, four intentionally preserved classes).
- **`ChatViewModel.kt`**: one contract line plus three guard verdict/audit lines are appended to the send path. All eleven earlier accumulated contract lines remain.

### Four things INTENTIONALLY preserved (recorded, not deleted)

- `about_version_format` (23 locales, zero current references) is a version-**display** resource, not an updater artefact. The CHANGELOG says Settings → About shows the `versionCode`, so removing it needs a separate UI check.
- `filepreview_apk_install` (23 locales, ONE real reference) opens an APK with an external viewer from the file preview screen using the APK MIME. It does not install anything; the existing surface test forbids only the install-shaped MIME + `Intent.FLAG` combination.
- `requestLegacyExternalStorage="true"` / `preserveLegacyExternalStorage="true"` are inert at `targetSdk 36`, but deleting them changes manifest merge behaviour for a store with Shizuku, mounted folders and an extracted rootfs. That needs a real-device storage regression, so board 19 records them instead of flipping them — the same restraint board 18 applied to `allowBackup`.
- `RestrictedSettingsManager` reads two package-source constants only to explain Android's "restricted settings" screen on a sideloaded build; it never opens an install session.

### Four new pure-JVM objects (`distribution/contract/`)

Zero `android.*`, zero `androidx.*`, zero `org.json` imports. **None of them spells out a forbidden updater / installer identifier** — the existing surface test scans all main `.kt` files as raw text, so concrete identifiers live only in the TEST sources and in abstract enum names here.

- **`DistributionResiduePolicy.kt`** — 6 cleaned classes / 4 preserved classes, 23 + 8 locales, 101 removed lines, 31 touched files, `CLEAN` / `CLEAN_WITH_PRESERVED` / `REGRESSED` / `UNKNOWN` verdicts; `shipped()` and `regressed()` make the cleanup assertable.
- **`ReleaseIdentityGuard.kt`** — pins `compileSdk/targetSdk/minSdk/versionCode/versionName`, API 36 / 35 Play thresholds, the 2 100 000 000 code cap, 16 KB alignment and v1–v4 signature schemes; `canInstallOver()` encodes the two hard platform gates (key match + monotonic code); `devBuild()` / `mismatch()` / `downgrade()` model the three refusal paths.
- **`InstallSurfaceGuard.kt`** — 6 forbidden surfaces / 2 legitimate surfaces, 5 channels, the single `github` flavour, the `latest-build` rolling prerelease and the APK MIME; `shipped()` returns `SIDELOAD_ONLY`.
- **`DistributionSurfaceContract.kt`** — **28 capabilities: 20 PROVIDED / 2 PARTIAL / 6 ABSENT**, continuing boards 8–18's 17→…→27; `requiredGates()` grows from 49 to **50**; `line()` carries `distribution_doc_lines:42` / `roadmap_doc_lines:91` / `changelog_lines:459` / `surface_test_lines:64` / `resource_xml_files_touched:31` / `dead_resource_lines_removed:101`.

Every audit line is redacted NDJSON with `security_boundary: false`; no keystore path, password, alias, URL, credential or package name is logged, only counts, classes, versions and verdict names.

### Known gaps after this round

- The 2 PARTIAL rows stay partial: there is still **no CI step that mechanically scans zero-reference resources**, no locale regression test that re-adds one translation without the others, no `SHA256SUMS` / checksum asset manifest, no anonymous re-download verification of published assets, no published signer certificate digest, no v3 key-rotation lineage and no real-device over-install / downgrade / signature-mismatch test.
- The 6 ABSENT rows are repo-wide zero hits: asset manifest, signer digest publication, key-rotation lineage, real-device over-install test, dead-resource CI gate and release-checklist automation. `docs/roadmap.md` also carries the R8 full mode / Baseline Profile / APK-size debt; none of it is touched here.
- The extended `DistributionSurfaceTest` is a **targeted** regression net for the five specific dead keys, not a general unused-resource scanner.
- **No real Kotlin build locally.** Only JRE 11 is available — no kotlinc, gradle or Android SDK. The four new objects get lexical delimiter balance, a pure-JVM dependency scan and manual semantic review; the residue matrix, release-identity decisions, install-surface matrix and 28/50 arithmetic are **really compiled and run on a JVM** and checked line-by-line against an independent Python replica. All 31 touched locale XML files are additionally parsed as real XML. Kotlin compilation, the JVM unit-test suite, manifest merge, a Gradle build and real-device install behaviour are left to the account-side Actions run after the final atomic commit. These claims must not be conflated.

### Board 19 full rewalk (2026-12-13)

The full-rewalk residue scan found **no file to delete**: ten keyword families
over main sources, Manifest, gradle, the version catalog, CI, proguard and the
locale resources produced zero blocking hits. All hits are in one of four
preserved quadrants — test denylists, historical documentation, contract
evidence and live version identity. Zero declarations and zero `R.string`
references remain for the seven dead keys; the disabled surface is pinned by
the existing tests. No build config, Manifest, res/xml, shipped contract or
version constant was changed, and no updater, channel, download or installer
was added.

Nine pure-JVM decision/evidence objects and 59 failing-capable tests now make
that scan, the seven audit drifts, the reference counter, a two-way mutation
harness, the release-asset checklist and an 11-dimension scorecard
re-runnable. Their verdicts are visible on each request; the removal list is
empty (`removal_list_size=0`). Real-device over-install, `apksigner` checks,
SHA256SUMS publication and the CI dead-resource gate remain with the final
delivery step. The `*_AT_HEAD` snapshot constants above are historical and
will drift further as this doc grows; they are recorded, not rewritten.
