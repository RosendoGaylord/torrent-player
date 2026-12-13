# CineTor — Development status and handoff

Snapshot: 2026-12-14 (IST). Recheck the live branch and Actions before starting any new work.

## Repository and architecture

- Repository: https://github.com/RosendoGaylord/torrent-player
- Branch: `karmugilen/rust-engine` (default)
- Package: `webtor.app`; versionName on v144/v145: `2.7.2-search`; distinguish versions by versionCode.
- Android: Kotlin / Jetpack Compose; native Rust engine in `engine-rs/`; existing torrent playback uses mpv/FFmpeg.
- Online path (v145 development): pinned NewPipeExtractor `v0.27.1`, separate Media3 HTTPS player. Not a validated stable release.

## Last confirmed builds

| Code | Source commit | GitHub Actions | Result |
| --- | --- | --- | --- |
| 142 | `266b446` | [#42](https://github.com/RosendoGaylord/torrent-player/actions/runs/49088467908) | Success |
| 143 | `4ae40b0` | [#43](https://github.com/RosendoGaylord/torrent-player/actions/runs/49090116571) | Success |
| 144 | `37825da` | [#44](https://github.com/RosendoGaylord/torrent-player/actions/runs/49133530049) | Success; signed APK |
| 145 | `8939fd0` | [#45](https://github.com/RosendoGaylord/torrent-player/actions/runs/49165422893) | Failed in Gradle configuration; no signed APK |

| 145 (fix) | [`6214d3a`](https://github.com/RosendoGaylord/torrent-player/commit/6214d3a5691f2a1cd936c38f497e9962c8bdb975) | [#46](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960) | Failed at release minification (R8); signing skipped |
| 145 (R8 fix) | [`27a0585`](https://github.com/RosendoGaylord/torrent-player/commit/27a058570434839472c9cdbdcc2e379c77286331) | [CI #47](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619) — in_progress | New build verification pending |

Documentation changes do not constitute a new app build.

## Editions and release state

- Classic v144 source: [37825da](https://github.com/RosendoGaylord/torrent-player/commit/37825da7153a7c32342479deff64f0cb6e3f59b6). Tag `v144` was read successfully and has versionCode 144.
- Owner reported publishing [Classic v144 release](https://github.com/RosendoGaylord/torrent-player/releases/tag/v144). Release asset not independently verified through the available connector; check assets before claiming permanent APK availability.
- [Signed CI artifact](https://github.com/RosendoGaylord/torrent-player/actions/runs/49133530049/artifacts/16684459015) was verified available; recorded expiry 2026-12-27 at 16:31 UTC. Do not rely on temporary artifacts for permanent releases.
- Full v145: initial source pushed; pinned-tag regex corrected in 6214d3a. CI #46 failed at R8; targeted compatibility rules committed in 27a0585. [CI #47](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619) — in_progress. No successful v145 build verified yet. No v146 implementation confirmed.

## Resume here

1. Check CI for 27a0585 (R8 compatibility fix). If it fails, inspect the new full build log; see [KNOWN_ISSUES.md](KNOWN_ISSUES.md).
2. Verify CI compilation, signing and artifacts. A successful CI build does not establish device playback success.
3. Regression-test Classic behaviors: torrent add/search/download, Direct Play, seeking, cache pressure, playback/resume, external player, settings and upgrade compatibility.
4. Test online search, direct URL resolution, quality/track selection, supported HLS/DASH/HTTPS paths, expiry refresh, error handling, cancellation, DNS, and isolation from torrent playback. These are planned acceptance checks, not claims that all features already work.
5. Update these handoff documents with exact commit, workflow, outcome, owner decisions and next action. Then proceed to v146 only with v145 verified.

## Owner constraints

UI accepted and finished. Skip additional CPU/thermal changes, advanced decoder changes and download-manager upgrades. Prefer stability, backwards compatibility, narrowly scoped changes and no unnecessary features. Preserve v144. Do not change signing keys or application ID without approval.

## Access and limits

GitHub read/write/admin permissions were confirmed; source and documentation commits and CI log reads worked. Direct release publishing/upload was not exposed by the available connector. Device/Termux control and full old-chat transcript access were not established. Do not claim an action or test succeeded without evidence. Ask the owner to perform only those device checks that cannot be performed by available tools.

This handoff is reconstructed from the available earlier conversation and Git history. Missing original milestones are not invented.
