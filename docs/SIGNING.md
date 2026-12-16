# CineTor release signing

[Full v179](v179/README.md) uses the same signing certificate as Full v162 and Classic v144. Verify the APK with `apksigner verify --verbose --print-certs` and compare its certificate SHA-256 with the [v179 record](v179/README.md). The APK checksum identifies a specific file and changes between builds.

CineTor uses the [Android release workflow](../.github/workflows/android-release.yml) for signed builds. Public release requires separate owner approval.

## Inherited local signing reference

Torrent Player GitHub APKs should be signed with a **dedicated release
keystore**, not the Android Debug key.

## Local secrets (not in git)

On this machine the release key lives outside the repo:

- Keystore: `~/.config/webtor/webtor-release.pkcs12`
- Env file: `~/.config/webtor/credentials.env`

```bash
source ~/.config/webtor/credentials.env
cd android
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:assembleRelease --no-daemon
```

Do **not** pass `-Pwebtor.localSigning=true` when the `WEBTOR_*` variables are
set. That flag is only for debug-key local installs.

That signs a local build, which F-Droid cannot reproduce. Published releases
are built in F-Droid's buildserver image and signed by
`scripts/fdroid-release.sh` with the same key; see
[FDROID_SUBMISSION.md](FDROID_SUBMISSION.md).

Required environment variables (also documented in `README.md`):

- `WEBTOR_KEYSTORE`
- `WEBTOR_STORE_PASSWORD`
- `WEBTOR_KEY_ALIAS`
- `WEBTOR_KEY_PASSWORD`

`*.jks` / `*.keystore` are gitignored. Never commit the PKCS12 file or
passwords.

## Verify

```bash
apksigner verify --print-certs -v app/build/outputs/apk/release/app-release.apk
```

Expected signer DN includes `CN=Torrent Player` (not `CN=Android Debug`).

## Updating devices that used the old debug-signed builds

Installs signed with Android Debug **cannot** update in place to this release
key. Uninstall the old app once, then install the production-signed APK.
Keep using the same release keystore for every future GitHub build.

## Play Protect

A proper release signature does not fully remove Play Protect’s “scan this
app” prompt for sideloaded APKs. That warning is mainly about install source
(not Play Store). Publishing on Google Play is what reduces it for end users.

## CineTor automatic extractor test builds

The [monitor](../.github/workflows/cinetor-extractor-check.yml) checks the official stable NewPipeExtractor release at minute 17 every six hours UTC on the default branch. Manual dispatch on that branch is also supported. Newer numeric stable tags get an isolated branch named `cinetor/extractor-vX.Y.Z-build-N`. The candidate changes only the pin and version code. Keep those branch refs while test versions are in use. Before assigning a future app version, account for all reserved test codes so users can upgrade.

1. A new tag reserves the next code above the installed development baseline and existing numbered candidate branches. Repeated scheduled checks do not recreate it. Manual dispatch only retries a current candidate whose exact tree matches the expected change. Review stale or failed candidates separately.
2. Tests and unsigned F-Droid-style builds use the same candidate SHA, read-only repository access and no signing credentials. The default branch stays unchanged. Preserve build evidence and review source, upstream changes and licenses before any distribution.
3. Only the separate signing job uses the existing cinetor-signing environment. It requires passing checks and build, verifies the recorded commit, checksum, package and code, then signs and checks alignment and the original signer fingerprint. It never checks out candidate code. Keep these checks aligned with android-release.yml when maintaining signing.
4. A commit comment mentions the owner with the result. After success download the GitHub Actions ZIP within 14 days and use **App updates → Import downloaded APK or ZIP**. Android still requires confirmation. The test artifact is excluded from both regular updater feeds. Actions artifacts on this public repository are not private. GitHub notification preferences apply.

This workflow never merges a candidate or creates tags or public releases. The owner must approve integration and publication separately. If signing is blocked by environment rules, preserve those rules and report the blocker. Exercise actual search, playback and download on device before approving any release.
