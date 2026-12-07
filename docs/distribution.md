# Distribution and signing

Minis is published in two shapes from one codebase. Which flavour you build decides
what the app is allowed to do at runtime and how updates are trusted.

## Flavours

| flavour | channel | runtime engine download | auto update check |
|---|---|---|---|
| `github` | GitHub Releases (the release APK) | allowed — SHA-256 pinned, size checked | on |
| `store` | Play / F-Droid | refused by design (`BuildConfig.ALLOW_ENGINE_DOWNLOAD = false`) | store-managed |

The GitHub build fetches the Lightpanda browser engine on first use. Google Play's
*Device and Network Abuse* policy and F-Droid's inclusion rules both frown on an app
that downloads and executes new binaries, so the store build does not: it expects a
`/usr/local/bin/lightpanda` the user or the distribution put there, and says so
plainly instead of failing silently.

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
repository (`app/signing/minis-signing.b64`). That key is public, which makes dev
builds convenient and official releases impossible to forge — but it also means a
dev build can never upgrade an official install, and vice versa. `BuildConfig.OFFICIAL_SIGNING`
is `true` only for builds signed with the injected key; the About screen and update
checker read it.

Android 14+ blocks installing packages that target an SDK below 23, and from 2026
sideloading on stock Android requires the installer to be a registered developer.
Before handing a downloaded APK to the package installer the updater checks three
things: the archive's package name, its `versionCode` (must be greater than the
installed one), and its signer — the SHA-256 of each signing certificate is compared
against the installed app's. A different signer is refused in-app with a plain
"this build is not signed by the same key" message instead of the system's
`INSTALL_FAILED_UPDATE_INCOMPATIBLE` after the fact.

`BuildConfig.RELEASE_REPO` decides which repository the check reads, and
`UpdateChecker.RELEASES_URL` is derived from it so the "all versions" link can never
point somewhere else. Both are pinned by `UpdateSourceTest`.

## Release checklist

1. `./gradlew :app:testDebugUnitTest` — green, including the eval suite.
2. Bump `versionCode` / `versionName` in `app/build.gradle.kts`, add a `CHANGELOG.md` entry.
3. Tag, build, attach the APK, paste the SHA-256 into the release notes.
4. Update `docs/permissions.md` if the manifest permission set changed (CI checks it).
