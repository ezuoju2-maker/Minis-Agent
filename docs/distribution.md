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

Without those variables Gradle falls back to the development key checked into the
repository (`app/signing/minis-signing.b64`). That key is public, which keeps local
builds convenient and makes a forged official release impossible — but it also
means a dev build can never upgrade an official install, and vice versa. Android
reports the mismatch as `INSTALL_FAILED_UPDATE_INCOMPATIBLE` at install time.

## Release checklist

1. `./gradlew :app:testGithubDebugUnitTest` — green.
2. Bump `versionCode` / `versionName` in `app/build.gradle.kts`, add a `CHANGELOG.md` entry.
3. Tag, build, attach the APK, paste the SHA-256 into the release notes.
4. Update `docs/permissions.md` if the manifest permission set changed.
