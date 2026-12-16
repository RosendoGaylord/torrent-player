# CineTor Full v162 · Archived distribution record

[Full v179](../v179/README.md) updates this same app. The hashes and APK checks below apply only to the historical v162 build. The shared dependency evidence remains relevant to v179.

[CI #65](https://github.com/RosendoGaylord/torrent-player/actions/runs/49401268324) built and signed [38e00a9f2121d42b648c38b544ccd84db826fc08](https://github.com/RosendoGaylord/torrent-player/tree/38e00a9f2121d42b648c38b544ccd84db826fc08). [Full v162](https://github.com/RosendoGaylord/torrent-player/tree/v162) is a historical source tag.

On 2026-12-16 the owner retired the Full v162 release and its assets. [Verification](https://github.com/RosendoGaylord/torrent-player/actions/runs/49731254801) confirmed unchanged Git tags, Classic v144 and Latest Full v179. The v162 source kit remains inside the v179 source archive for shared dependencies.

The only Android changes since ccb485b are the About text, two destinations and the versionCode. The signing job is unchanged.

## APK verification

| Item | Result |
|---|---|
| Signed artifact | [16814837674](https://github.com/RosendoGaylord/torrent-player/actions/runs/49401268324/artifacts/16814837674), archive SHA-256 `3e29c6255263706011e4803f4e23f4cf9724d3b7ac699672ea19a6fb0d4de558` |
| CineTor-v162.apk | 24,442,845 bytes, SHA-256 `bab16597bd56e80038ffb64c28b97bbbf8e8f57db97555ec5f232baf17ef7d40` |
| Binary manifest | webtor.app, 2.7.2-search (162), min SDK 26, ARM64 |
| Signer | One, SHA-256 `0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4`, same as v144 and v161 |
| Unsigned artifact | 16814062417, APK SHA-256 `5b01793e42b7f738791a314adf205efdc5c6d0ae3752d56d863bfb98eae46f0d` |
| Build log | 16814477134 |
| CI dependency evidence | [16815426851](https://github.com/RosendoGaylord/torrent-player/actions/runs/49401268324/artifacts/16815426851), archive SHA-256 `139c0d215f8dcf6d714d37b943ad16708c06d739f4ab149490be1a28481ce7fe` |

All four downloaded archives matched GitHub digests. APK checksums matched CI. Google apksig 8.7.3 verified v2 and v3. All 336 original ZIP entries matched after signing. Only signing metadata was added. Eleven of twelve native libraries matched v161 byte for byte. The rebuilt libengine.so differs despite unchanged Rust sources and lockfile. No binary reproducibility claim is made.

The signed DEX contains the complete Full copyright, GPLv3-or-later rights, modification, redistribution and warranty text and the corrected [source](https://github.com/RosendoGaylord/torrent-player) and [notice](https://github.com/RosendoGaylord/torrent-player/blob/karmugilen/rust-engine/NOTICE.md) destinations. The old upstream notice URL is absent. Both links and the linked GPL text returned HTTP 200. All eight assets matched the tree, including the six license and attribution files. The GPL text also matched upstream NewPipeExtractor. Settings renders the supporting text without a line limit. Static evidence establishes the §5(d) correction in the APK. The owner subsequently accepted the Android update, notice, links and playback smoke checks.

## Corresponding source

Use [build and relinking instructions](BUILD.md) with the release source kit. GPLv3 §§1, 5 and 6 cover source, modification notices, combined distribution and access. Keep the full source kit and checksums next to the APK at no additional charge and preserve the kit for as long as the binary is distributed. Do not rely on expiring Actions links.

- [CineTor source ZIP](https://codeload.github.com/RosendoGaylord/torrent-player/zip/38e00a9f2121d42b648c38b544ccd84db826fc08) SHA-256 `b7c1eb411026c37b514b5c183834e87b73130b37e011ffa1936b0c184a04e22e`. All 703 file contents matched Git objects. CI's repository settings and Cargo.lock matched the same tree. Gradle 8.11.1, Java 21.0.13.1, Rust 1.99.1, NDK r28c. The build scripts and repository configuration are in the ZIP.
- [Actual Gradle graph](gradle.tsv) includes requested and selected edges and hashes from assembleRelease for :app:releaseRuntimeClasspath, :core:runtimeClasspath and :app:coreLibraryDesugaring. [Android source manifest](android.tsv) lists 154 external components. All 96 distinct binary artifacts matched independent repository downloads. The other 58 are metadata or variant redirects. Six compatibility artifacts had no classes or native code. Their POMs and original artifacts are retained. For the remaining 90, 86 have verified Maven source jars, three have upstream archives and one uses the R8 source mapping below. All 148 Gradle source results were checked against their recorded hashes. The kit includes AAR manifests, resources, shrinker inputs and inherited license metadata. Guava uses Apache-2.0, protobuf-javalite BSD-3-Clause and Rhino MPL-2.0. Preserve upstream attribution and sources.
- NewPipeExtractor v0.27.1 and nanojson include both upstream trees and resolved source jars. The extractor's two generated Java files correspond to the playlist and xtags schemas in the upstream ZIP. The desugar JDK library uses Google's 2.1.5 release preparation commit. The matching [R8 configuration sources](https://r8.googlesource.com/r8/+/decf0a4af222e0d21cc87a5e9390f334f49ebdfa/src/library_desugar/) identify configuration_nio 2.1.5 and cover every helper class. The kit also includes the resolved D8 configuration. This mapping is by release identifier and source coverage, not a byte-for-byte compiler reproduction.
- [Cargo tree](cargo-tree.txt) matched an independent Android target resolution after normalizing checkout paths. The [crate manifest](rust.tsv) gives name, version, license, lockfile SHA-256 and URL. All 287 registry archives were independently downloaded and matched Cargo.lock. Eight local crates are in the tree. No Git crates. All normal dependency notices are present. Ten additional build dependencies are covered by the source archives.
- [Native commits](native-upstream.tsv), [CI submodules](native.txt) and [linked ELF libraries](elf.tsv) cover the source tags and runtime links. All eight upstream Git commits matched. All 15,273 files in the CI native archive matched the upstream blobs, including six libplacebo submodules. The source kit additionally includes the 28 files of the uninitialized FreeType dlg submodule at its pinned commit. The build uses the F-Droid exclusions and linker flags in webtor.app.yml and android/mpv/build.sh. The libplacebo pkg-config edit adds libc++ at link time. System libraries include libc, libm, libdl, libz, libandroid, libmediandk, liblog, libOpenSLES and libEGL.
- The AndroidX graphics-path ARM64 library matched the 1.0.1 AAR. Its [release history](https://developer.android.com/jetpack/androidx/releases/graphics) identifies [native source](https://android.googlesource.com/platform/frameworks/support/+archive/8a05a22af450d589ef911d772a001a49dcb05b71/graphics/graphics-path.tar.gz). The NDK libc++ ELF identifies LLVM [r530567e](https://android.googlesource.com/toolchain/llvm-project/+/97a699bf4812a18fb657c2779f5296a4ab2694d2/) and [r522817](https://android.googlesource.com/toolchain/llvm-project/+/d8003a456d14a3deb8054cdaa529ffbf02d9b262/). The kit includes libcxx, libcxxabi, libunwind and compiler-rt builtins sources.

## [CineTor Full — Torrent + Online](https://github.com/RosendoGaylord/torrent-player/tree/v162) · v162

Published 2026-12-14T22:26:41Z as stable and latest. Classic v144 remains available unchanged. Owner accepted the Android update, About and playback smoke checks. Tag v162 resolves to build #65 commit `38e00a9f2121d42b648c38b544ccd84db826fc08`. No rebuild or re-signing. Verified unauthenticated release downloads against the original files and both SHA-256 entries. SHA256SUMS itself matched `ae0308bec59e3a969ec3f266ede3c9e74a833f7ff88a2aab30f75e00ac4de5c5`. Keep the complete source ZIP accessible alongside the APK. The kit contains the audit as recorded before publication.
