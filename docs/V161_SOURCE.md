# CineTor Full v161 source and distribution review

## Source and build

The [public tree](https://github.com/RosendoGaylord/torrent-player/tree/ccb485b076b8a3b1c362b3815e1ceb835743026f) contains the Android app, shared inputs, Rust workspace, JNI wrapper, build scripts and CI workflow. Use Git for the release recipe, which reads commit metadata. On Linux with Git, Docker, the Android SDK and build tools, follow [build #64](https://github.com/RosendoGaylord/torrent-player/actions/runs/49389931123) and its [workflow](https://github.com/RosendoGaylord/torrent-player/blob/ccb485b076b8a3b1c362b3815e1ceb835743026f/.github/workflows/android-release.yml).

```sh
git clone https://github.com/RosendoGaylord/torrent-player.git
cd torrent-player
git checkout --detach ccb485b076b8a3b1c362b3815e1ceb835743026f
SKIP_SIGN=1 bash scripts/fdroid-release.sh HEAD
```

The recipe uses the F-Droid buildserver, generates metadata for code 161 and writes unsigned output to artifacts/. The historical metadata alone targets older versions. CI used Rust 1.99.1 and aarch64-linux-android. The app specifies compile SDK 36 and NDK 28.2.13676358. Use your own key to sign modified builds. A different key cannot update an official installation in place. No rebuild or reproducibility claim is made here.

## Components

- [MIT application code](../LICENSE), [MPL 2.0 engine](../engine-rs/NOTICE.md), [locked crate versions and checksums](../engine-rs/Cargo.lock) and [dependency notices](../android/app/src/main/assets/licenses/). Crate source archives are available from https://static.crates.io/crates/NAME/NAME-VERSION.crate using the lockfile entries. Preserve MPL source rights and notices under §3.3 for the larger work.
- [NewPipeExtractor source](https://github.com/TeamNewPipe/NewPipeExtractor/archive/6ce85c1af05bbb854bae73f8936fd9f75bb8f9e1.zip), [dependency catalog](https://github.com/TeamNewPipe/NewPipeExtractor/blob/6ce85c1af05bbb854bae73f8936fd9f75bb8f9e1/gradle/libs.versions.toml) and [nanojson fork](https://github.com/TeamNewPipe/nanojson/tree/e9d656ddb49a412a5a0a5d5ef20ca7ef09549996). The APK includes the upstream GPL text and online media notice.
- [Android dependencies](../android/app/build.gradle.kts) use [Google Maven](https://maven.google.com/), [Maven Central](https://central.sonatype.com/) and restricted JitPack groups. Media3 [1.6.1](https://github.com/androidx/media/tree/1.6.1) is Apache-2.0. See also the [core module](../android/core/build.gradle.kts).
- [Native libraries and relinking](../NOTICE.md) and [fetch and build script](../android/mpv/build.sh). Build #64 logs confirm the eight source tags listed there. Use the [libplacebo mirror](https://github.com/haasn/libplacebo/tree/v7.349.0) with submodules. Keep the LGPL, attribution and data notices with redistributed copies.

## Publication hold

The app directly calls NewPipeExtractor. Review the combined distribution under [GPLv3](../licenses/NewPipeExtractor-GPL-3.0.txt) or later, preserving component rights. Classic is unchanged.

1. Sections 0, 5(d) and 6 cover appropriate legal notices for interactive interfaces. The signed APK and [SettingsScreen.kt lines 1183–1184](https://github.com/RosendoGaylord/torrent-player/blob/ccb485b076b8a3b1c362b3815e1ceb835743026f/android/app/src/main/java/webtor/app/SettingsScreen.kt#L1183-L1184) point to the upstream repository and its [v2.4.4 notice](https://github.com/karmugilen/torrent-player/blob/v2.4.4/NOTICE.md). That page lacks Full’s copyright, GPL redistribution rights, warranty disclaimer and directions to the GPL. The bundled license file alone does not establish that the interface displays the required notices. No applicable exception was established for the new interface around the extractor library. Obtain a licensing determination for these exact bytes or separately authorize a corrected build. Changing release text cannot redirect the signed APK’s menu.
2. Section 6(d) allows external source hosting with clear directions alongside the APK. The source tree, Cargo lockfile and native tags are available. The CI artifacts contain no complete resolved Android runtime dependency inventory or matching source bundle. Before publication, reconcile the exact packaged dependencies with retrievable source and notices, including transitive libraries. Supply any missing source, keep the directions beside the APK and maintain equivalent free access while distributing it. A GitHub auto-generated archive alone omits external libraries.

Evidence for the inventory gap — the APK contains AndroidX version files, but `META-INF/androidx.arch.core_core-runtime.version` contains the Gradle task description instead of a version. These markers are partial. Use the original releaseRuntimeClasspath resolution report if available and match artifacts to source jars or upstream revisions. A later resolution alone cannot prove what the original build consumed.


## Corrected-build candidate — compliance-only handoff (2026-12-15 IST)

The owner has authorized fixing both distribution blockers before publication. On branch `cinetor/v161-release-compliance`, Settings > About now displays the Full GPL notice and directs source and license links to the CineTor fork. The old signed v161 APK remains unchanged. No playback, native engine, dependency, signing or updater changes were made. This source correction is not yet compiled or device-tested and is not a legal clearance.

### Required corresponding-source evidence for the corrected APK

1. In the actual release build environment, record the exact source commit, toolchain, dependency repository configuration and resolved `:app:releaseRuntimeClasspath` and relevant core/module configurations. Export selected component coordinates, artifact hashes, transitive graph and source artifacts using Gradle resolution results from that build; a declared-dependency list or APK version-marker scan is not sufficient.
2. Match each required component to the exact retrievable preferred source form (source archive or immutable upstream revision), license and notices. Include NewPipeExtractor v0.27.1 and its transitives, Media3 1.6.1, Compose/BOM-resolved modules, Haze, OkHttp/Okio, Kotlin/AndroidX, JSON and other selected runtime dependencies. Resolve from actual evidence rather than assuming the list is exhaustive.
3. Record Cargo.lock selected target dependencies, registry checksums and git revisions; native srclib commits, recursive submodules, patches, build scripts and all linked libraries; data/assets licensing and any required LGPL relinking or installation information. Retain original component licenses and notices. Verify exact source retrieval and hashes, record any excluded system libraries/tools and justification.
4. Provide a release-specific source manifest and corresponding-source archive(s) or verified equivalent free source access alongside the signed APK, with source locations, build and modification instructions, and checksums. Include the exact corrected source tree and necessary build scripts. Do not include signing secrets. Verify source downloads independently, including external archives, and retain access for the distribution period.
5. Review GPLv3 sections 1, 5 and 6, and LGPL/MPL/other component obligations; do not claim legal clearance merely because the repository is public. Reconcile bundled and visible notices, inspect the actual signed APK, verify package, version, certificate and checksums, and smoke-test About links and existing playback. If any required source is unavailable, keep publication on hold.

The current branch retains versionCode 161 pending a release decision. If updating installed v161 testers via the in-app updater is required, use the next monotonic versionCode (162) for the compliance-only build and reconcile the planned extractor-update milestone. Never replace the original v144 release or overwrite its tag/assets. Do not reuse original v161 APK hashes for a corrected build. No release has been published.

## Superseded for the corrected candidate

The original APK and its findings above are historical. See the [v162 audit](v162/README.md) for the signed compliance candidate, actual resolved graph, source mappings, license checks and remaining device and public access checks. Use only the [v162 checksums](v162/SHA256SUMS) for this candidate.
