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
