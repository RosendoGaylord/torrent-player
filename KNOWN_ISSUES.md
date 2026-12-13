# CineTor — Known issues and verification backlog

Last checked: 2026-12-14. Recheck the live branch and CI before fixing any item.

## P0 — v145 initial configuration failure (cleared in CI #46)

- Source: [8939fd0](https://github.com/RosendoGaylord/torrent-player/commit/8939fd0ece0510a54cd56b1e32da119d9d9c6f50)
- CI: [run #45](https://github.com/RosendoGaylord/torrent-player/actions/runs/49165422893), [failed job](https://github.com/RosendoGaylord/torrent-player/actions/runs/49165422893/job/151243705353).
- File: `android/app/build.gradle.kts`, line 9 in the failed revision.
- Exact error: `Use a pinned stable NewPipeExtractor tag`.
- `android/gradle.properties` currently declares `cinetor.extractorVersion=v0.27.1`.
- Confirmed over-escaped Kotlin regex. Fixed in [6214d3a](https://github.com/RosendoGaylord/torrent-player/commit/6214d3a5691f2a1cd936c38f497e9962c8bdb975) using `v[0-9]+[.][0-9]+[.][0-9]+`. Eight pattern cases passed in a standalone equivalent regex check; Kotlin/Gradle CI itself is not yet verified. The pinned version and validation guard remain unchanged.
- Replacement [CI #46](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960) progressed beyond configuration and failed later at R8.
- The build stopped during Gradle configuration. Kotlin compilation, APK generation, signing and runtime behavior remain unverified.
- Exit criteria: successful configuration, compilation and signing, followed by device verification. More compile or dependency errors may become visible afterward.

## P0 — v145 release minification failure (targeted fix committed; CI pending)

- [CI #46](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960) completed with failure at `:app:minifyReleaseWithR8`; signing skipped.
- [Job log](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960/job/151258557911) reports R8 compilation failed to complete, but the visible summary does not identify the specific missing class or other root cause.
- [Full build-log artifact](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960/artifacts/16700246321): inspect before choosing a fix. Avoid blanket warning suppression or disabling shrinking without evidence.
- Full artifact inspected: R8 reports missing optional desktop JavaBeans classes, javax.script and jdk.dynalink references from Rhino. Service-provider metadata also emitted a warning.
- [27a0585](https://github.com/RosendoGaylord/torrent-player/commit/27a058570434839472c9cdbdcc2e379c77286331) adds targeted ProGuard rules informed by [upstream NewPipe Android rules](https://github.com/TeamNewPipe/NewPipe/blob/dev/app/proguard-rules.pro). R8 and resource shrinking remain enabled. No broad suppression of unrelated dependencies. Existing UI, engine, signing and extractor pin unchanged.
- [CI #47](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619) — in_progress. CI and actual online playback still need verification.

## P1 — Full playback validation pending (not a confirmed runtime bug)

- Verify search and URL resolution, available quality/track selection, Media3 HTTPS/HLS/DASH playback where applicable, expired URL refresh, resume, cancellation, errors and DNS behavior.
- Regression-test torrent Direct Play, downloads, seeking, buffer recovery and external players. Ensure online failure does not break the Rust engine, mpv path or existing stored data.
- Do not start v146 until the v145 baseline is verified.

## P1 — Release and upgrade verification

- Classic v144 CI signed artifact was verified, with expiry 2026-12-27 16:31 UTC. The owner reported publishing v144 to GitHub Releases; the permanent asset still needs independent verification.
- Same package ID across editions means normal Android upgrade and signature rules apply. Test same-signature updates and avoid data loss. Never assume a downgrade works.
- Preserve Classic's existing tag and APK. Never overwrite them for Full.

## Inherited test debt (historical, current status unverified)

The previous AGENTS.md reports four failing tests: two in `RamCachePolicyTest`, one in `DownloadEntryTest`, and Rust `test_cache_shrink_preserves_dirty_download_bytes`. Re-run before classifying them as current failures; do not silently ignore new test failures or weaken assertions.

## Documentation assets

README uses the CineTor glass banner and actual adaptive launcher foreground. Older upstream PNG screenshots and legacy launcher PNGs still show Torrent Player branding. The owner supplied current screenshots in chat; upload/README integration was not completed and is not part of this handoff task. No UI redesign requested.

## Reporting rule

Record reproducible symptoms, version, commit/run, relevant logs, expected behavior, proposed fix, verification and status. Mark resolved only after evidence. Separate observed defects from hypotheses and planned tests.
