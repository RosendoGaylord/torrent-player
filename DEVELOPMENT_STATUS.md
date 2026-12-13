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
| 145 (R8 fix) | [`27a0585`](https://github.com/RosendoGaylord/torrent-player/commit/27a058570434839472c9cdbdcc2e379c77286331) | [CI #47](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619) | Success; signed APK and original certificate verified |

| 146 (UI follow-up) | [`7b3da70`](https://github.com/RosendoGaylord/torrent-player/commit/7b3da702a7b76b39d7d3026cb17be98db59fdb14) | [CI #48](https://github.com/RosendoGaylord/torrent-player/actions/runs/49174162017) — in_progress | Owner-approved dock + Liquid Glass; build/device verification pending |

Documentation changes do not constitute a new app build.

## Editions and release state

- Classic v144 source: [37825da](https://github.com/RosendoGaylord/torrent-player/commit/37825da7153a7c32342479deff64f0cb6e3f59b6). Tag `v144` was read successfully and has versionCode 144.
- Owner reported publishing [Classic v144 release](https://github.com/RosendoGaylord/torrent-player/releases/tag/v144). Release asset not independently verified through the available connector; check assets before claiming permanent APK availability.
- [Signed CI artifact](https://github.com/RosendoGaylord/torrent-player/actions/runs/49133530049/artifacts/16684459015) was verified available; recorded expiry 2026-12-27 at 16:31 UTC. Do not rely on temporary artifacts for permanent releases.
- Full v145: initial source pushed; pinned-tag regex corrected in 6214d3a. CI #46 failed at R8; targeted compatibility rules committed in 27a0585. [CI #47](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619) — successful; signed APK verified. [Artifact 16699634200](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619/artifacts/16699634200), expires 2026-12-27 22:26:43 UTC. Owner reports successful v145 online playback after updating, with screenshots confirming the online search entry and page. Other regression tests remain open.

## Resume here

1. CI #47 compilation, signing and artifact upload are successful. Do not rebuild solely for the resolved configuration/R8 issues.
2. Test an in-place v144 to v145 update on a device, preserving settings/library data; verify live extraction and playback. CI success does not establish device compatibility.
3. Regression-test Classic behaviors: torrent add/search/download, Direct Play, seeking, cache pressure, playback/resume, external player, settings and upgrade compatibility.
4. Test online search, direct URL resolution, quality/track selection, supported HLS/DASH/HTTPS paths, expiry refresh, error handling, cancellation, DNS, and isolation from torrent playback. These are planned acceptance checks, not claims that all features already work.
5. Update these handoff documents with exact commit, workflow, outcome, owner decisions and next action. The owner prioritized the v146 online UI follow-up; defer the extractor update milestone to a later build (provisionally v147), after baseline and UI regression checks.

## Signing and updater audit (2026-12-14)

- Compared v144 and the actual v145 build commit 27a0585. Signing workflow, CineTorUpdater.kt, UpdateTokenStore.kt, MainActivity.kt, SettingsScreen.kt and update FileProvider paths have identical blobs.
- Both signing job logs verify the same pinned certificate SHA-256 `0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4`, one signer and APK signatures v2/v3. Package `webtor.app`, versionCode increases 144 to 145.
- CI builds unsigned APK separately, then signs using the restricted `cinetor-signing` environment, zipalign, apksigner verification and SHA256SUMS/BUILD_INFO. Keep signing secrets out of app code and logs; do not change them.
- Updater checks successful CI runs on the intended branch and workflow, newer signed artifact, package/certificate/version and checksums. Read-only GitHub Actions token is needed for in-app artifact download; optional local storage uses Android Keystore AES-GCM. Imported signed APK/ZIP is also supported. Automatic check is daily on app startup; installation requires Android user confirmation.
- v145 adds onlineClient to AppDns without modifying the existing updater open() path; manifest adds online activities without changing updater provider. Owner subsequently reported v145 online playback working and supplied screenshots after updating; full updater/data-retention regression still unverified. The current channel can offer v145 to v144 users; no separate Classic/Full channel selection exists in the reviewed updater. Public Full release remains gated by device tests, licensing review and owner approval.

## Owner constraints

Existing UI accepted and locked except the explicitly authorized online tab + online search styling in v146. Skip additional CPU/thermal changes, advanced decoder changes and download-manager upgrades. Prefer stability, backwards compatibility, narrowly scoped changes and no unnecessary features. Preserve v144. Do not change signing keys or application ID without approval.

## Access and limits

GitHub read/write/admin permissions were confirmed; source and documentation commits and CI log reads worked. Direct release publishing/upload was not exposed by the available connector. Device/Termux control and full old-chat transcript access were not established. Do not claim an action or test succeeded without evidence. Ask the owner to perform only those device checks that cannot be performed by available tools.

This handoff is reconstructed from the available earlier conversation and Git history. Missing original milestones are not invented.

## v146 owner-approved scope

- Dock order: Search, Library, Online, Settings. Online uses the same home glass dock; remove the redundant Online videos pill from torrent search.
- Reuse existing glass shader, search-field styling, SettingsButton/SettingsOutlinedButton and ThemedCard; no new dependency or changes to extractor, playback, signing or update mechanism. Preserve online query/service/quality across dock switches; result list can be reloaded.
- Bump versionCode to 146 so the existing updater detects the new build. Static source/diff review performed; Android compilation and device UI checks pending. Check dock spacing, back navigation, keyboard, light/dark modes and online/torrent playback.
