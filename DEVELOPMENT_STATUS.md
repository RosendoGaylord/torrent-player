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

| 146 (UI follow-up) | [`7b3da70`](https://github.com/RosendoGaylord/torrent-player/commit/7b3da702a7b76b39d7d3026cb17be98db59fdb14) | [CI #48](https://github.com/RosendoGaylord/torrent-player/actions/runs/49174162017) | Success; signed APK; owner screenshots confirm new dock, search and playing video |

| 147 (Advanced Online Player) | [`8b5d283`](https://github.com/RosendoGaylord/torrent-player/commit/8b5d2834becd03125710632d187d68287b9b8d4b) | [CI #49](https://github.com/RosendoGaylord/torrent-player/actions/runs/49238519049) | Success; signed APK; device testing pending |

| 148 (video-first watch page) | [`6cf9061`](https://github.com/RosendoGaylord/torrent-player/commit/6cf9061f3156f42be13300f29e5112ec7bc5bddb) | [CI #50](https://github.com/RosendoGaylord/torrent-player/actions/runs/49253393629) | Failed Kotlin compilation; signing skipped |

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
5. Update these handoff documents with exact commit, workflow, outcome, owner decisions and next action. The owner prioritized the v148 video-first Online Player refinement; plan Queue & Up Next (provisionally v149) and Playlist management (v150) after owner v148 testing; defer verified extractor updates (provisionally v151).

## Signing and updater audit (2026-12-14)

- Compared v144 and the actual v145 build commit 27a0585. Signing workflow, CineTorUpdater.kt, UpdateTokenStore.kt, MainActivity.kt, SettingsScreen.kt and update FileProvider paths have identical blobs.
- Both signing job logs verify the same pinned certificate SHA-256 `0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4`, one signer and APK signatures v2/v3. Package `webtor.app`, versionCode increases 144 to 145.
- CI builds unsigned APK separately, then signs using the restricted `cinetor-signing` environment, zipalign, apksigner verification and SHA256SUMS/BUILD_INFO. Keep signing secrets out of app code and logs; do not change them.
- Updater checks successful CI runs on the intended branch and workflow, newer signed artifact, package/certificate/version and checksums. Read-only GitHub Actions token is needed for in-app artifact download; optional local storage uses Android Keystore AES-GCM. Imported signed APK/ZIP is also supported. Automatic check is daily on app startup; installation requires Android user confirmation.
- v145 adds onlineClient to AppDns without modifying the existing updater open() path; manifest adds online activities without changing updater provider. Owner subsequently reported v145 online playback working and supplied screenshots after updating; full updater/data-retention regression still unverified. The current channel can offer v145 to v144 users; no separate Classic/Full channel selection exists in the reviewed updater. Public Full release remains gated by device tests, licensing review and owner approval.

## Owner constraints

Existing UI accepted and locked except the explicitly authorized online tab/search styling in v146 and Online Video Player redesign in v147–148. No blanket permission to redesign other screens. Skip additional CPU/thermal changes, advanced decoder changes and download-manager upgrades. Prefer stability, backwards compatibility, narrowly scoped changes and no unnecessary features. Preserve v144. Do not change signing keys or application ID without approval.

## Access and limits

GitHub read/write/admin permissions were confirmed; source and documentation commits and CI log reads worked. Direct release publishing/upload was not exposed by the available connector. Device/Termux control and full old-chat transcript access were not established. Do not claim an action or test succeeded without evidence. Ask the owner to perform only those device checks that cannot be performed by available tools.

This handoff is reconstructed from the available earlier conversation and Git history. Missing original milestones are not invented.

## v146 owner-approved scope

- Dock order: Search, Library, Online, Settings. Online uses the same home glass dock; remove the redundant Online videos pill from torrent search.
- Reuse existing glass shader, search-field styling, SettingsButton/SettingsOutlinedButton and ThemedCard; no new dependency or changes to extractor, playback, signing or update mechanism. Preserve online query/service/quality across dock switches; result list can be reloaded.
- Bump versionCode to 146 so the existing updater detects the new build. Static source/diff review performed; Android compilation and device UI checks pending. Check dock spacing, back navigation, keyboard, light/dark modes and online/torrent playback.

## v147 owner-approved scope and handoff

- Owner approved complete Online Video Player redesign after v146 screenshots. v147 adds dark translucent glass controls, safe-inset title, portrait/landscape fullscreen, auto-hide, actual available resolution selection, Media3 adaptive tracks where present, position/play state/speed preservation on source rebuild, volume/brightness/seek gestures, double tap, audio tracks, fit/fill/zoom, buffered seek bar. No dependency bump, signing change or Torrent Player changes.
- v146 CI #48 successful, signed [artifact 16701089009](https://github.com/RosendoGaylord/torrent-player/actions/runs/49174162017/artifacts/16701089009), expires 2026-12-27 22:51:17 UTC. Owner screenshots show dock, search screen and online video playing; full regression coverage not established.
- Pinned Media3 1.6.1 APIs checked against upstream source; existing PlayerGestures and glass feedback reused. Exact staged OnlineMediaPolicy.kt compiled on local Kotlin/JVM and 14 smoke assertions passed (matching blob e8ca5f1). Added JUnit policy case; Android SDK/build/device tests unavailable locally. CI #49 successful; signed APK artifact 16727794618 (22.66 MiB ZIP), expires 2026-12-28 08:00:21 UTC. Device testing pending.
- [v147 commit](https://github.com/RosendoGaylord/torrent-player/commit/8b5d2834becd03125710632d187d68287b9b8d4b) / [CI #49](https://github.com/RosendoGaylord/torrent-player/actions/runs/49238519049). CI and signed artifact verified. Next: test portrait/fullscreen/back, safe areas, actual quality menu and switching (including pause and seek position), speed, audio selection, fit/fill/zoom, gestures, buffering and retry. Adaptive behavior requires an adaptive manifest; progressive files may reopen and buffer, and audio overrides are scoped to the current stream. The glass controls are translucent overlays, not actual decoded-video backdrop blur. Live stream source switches may return to live edge. Do not claim seamless/no-buffer switching or full device verification.

## v148 owner-approved refinement

- Owner screenshot confirms v147 portrait player renders and plays at 1080p. Owner approved video-first mockup, then delegated implementation of its Online Player layout. v148 retains one Media3 PlayerView and existing playback callbacks; portrait video is top 16:9, followed by expandable title, real resolution/duration, persistent seek/transport controls, Quality/Speed/Audio/Fit/Fullscreen tiles and live playback details. Fullscreen/landscape retains immersive controls and gestures. Rounded buffered seek bar and dark purple glass panels. No mock playlist, autoplay, captions or related results; these require separate implementation. Static source/diff review only; Android SDK unavailable locally. CI and real-device visual/gesture/rotation/quality checks pending. Torrent engine, other UI, dependencies, signing and updater untouched.
- [Source commit](https://github.com/RosendoGaylord/torrent-player/commit/6cf9061f3156f42be13300f29e5112ec7bc5bddb); [CI #50](https://github.com/RosendoGaylord/torrent-player/actions/runs/49253393629). Next: verify CI/signing then test narrow and tall portrait layout, video gesture vs page scroll, fullscreen/back without playback reset, buffering/seek slider and options.

## Next milestone preparation (design only)

- Owner requested backend analysis and a plan for Playlist and Up Next, with implementation only after v148 testing. [Detailed source-grounded design](docs/ONLINE_QUEUE_PLAN.md) records exact pinned APIs, persistence schema, lifecycle, pagination, queue semantics, security and acceptance tests.
- v149 queue/related foundation, v150 local/remote playlist support, v151 deferred verified extractor updates are provisional. No app code, version or signing changes in this planning session. Existing UI approval boundaries remain. v148 CI #50 observed in_progress; device acceptance still pending.

## v148 build correction and parallel development

- CI #50 failed during Kotlin compilation. Full build log artifact 16735261317 inspected; three overlay calls in OnlinePlayerScreen.kt resolved to a scope-specific Compose overload. [Fix 5ee8edd](https://github.com/RosendoGaylord/torrent-player/commit/5ee8edd7a5453ff5765ea996dc70e4daa0cde405) qualifies the top-level animation calls without changing layout or version. [CI #51](https://github.com/RosendoGaylord/torrent-player/actions/runs/49255035598): successful; device acceptance still pending.
- Owner authorized parallel isolated preparation while v148 builds. [v149 queue development](https://github.com/RosendoGaylord/torrent-player/tree/cinetor/v149-queue-dev) (cdd54c4877491661ba79b7fd6b6108be0dbc71a0): pure Kotlin queue policy and six JUnit test methods; exact policy compiled locally and 27 standalone JVM assertions passed. [v150 playlist development](https://github.com/RosendoGaylord/torrent-player/tree/cinetor/v150-playlist-dev) (dc7609b1d2e0f217314b253a5a73d52e13e9e276): SQLite schema prototype, six host SQLite tests passed on exact committed blobs. Neither branch is integrated, version-bumped, signed, or released. Provider, queue controller, DB integration, Android and device tests, and owner UI review remain pending. The default branch remains v148. Do not merge until v148 is accepted; reconcile both drafts with accepted baseline, then follow the queue plan. Pushes on these branches do not trigger the reviewed default-branch release workflow.

CI #51 successful; signed artifact 16736460899 (22.66 MiB ZIP), expires 2026-12-28 09:40:36 UTC; owner device acceptance pending.

## Owner testing and priority decision — 2026-12-14

Owner tested v148: screenshots show portrait video-first UI and landscape playback at 1080p, and an extractor unavailable-content error for some unidentified videos. This is partial device evidence, not full regression acceptance. Owner directs finishing prior roadmap before fullscreen transparency/button-position refinement or playback compatibility work. Do not infer login requirement from generic error; specific failing URLs and diagnosis pending. No sign-in or credentials changes.

Parallel draft progress: v149 branch cinetor/v149-queue-dev commit 8655b742a8f6567afd647784ae0f5b748975b5bc includes queue controller, canonical stream metadata/related adapter, portrait Up Next and foreground natural-end/next/previous integration. It is not merged or built. Earlier pure-policy checks apply only to the earlier exact blob; new controller tests are authored, not executed. Search-result queue handoff, durable session restoration, artwork rendering, queue ordering/selection edge cases, recovery and compile/device tests remain. v150 branch cinetor/v150-playlist-dev commit 19d92f85de385d68ccc4e7bc5fa846a7de9d72b9 adds a remote playlist adapter and bounded in-memory continuation registry on the v149 draft plus previous SQLite schema prototype; Android persistence, local playlist UX, provider integration, partial/truncated page handling, cursor cancellation/fingerprint validation and tests remain. Neither draft has a new versionCode or signed APK. Main remains signed v148. Finish and verify v149 before integrating v150, then v151 verified extractor update plan; after those, schedule fullscreen control refinement and playback compatibility investigation (provisional v152+). Preserve torrent engine, original signing, updater and public release gate.

## v149 integration and preflight

Owner directed autonomous completion of prior milestones. v149 integrated to default branch [dee78e8](https://github.com/RosendoGaylord/torrent-player/commit/dee78e83f8e520ffbe8ec986c70d789331d7dbca), versionCode 149; [CI #52](https://github.com/RosendoGaylord/torrent-player/actions/runs/49262402511) successful. Scope: search result tail/one-item queue handoff, pinned provider related stream metadata, portrait Up Next controls, opt-in autoplay, repeat/shuffle, Next/Previous, manual select, Play Next/add/remove/reorder, guarded foreground natural-end transitions, and a bounded app-private SharedPreferences JSON snapshot with explicit Resume queue/Clear and paused restore. v149 deliberately uses one active-session snapshot instead of introducing the v150 named-playlist SQLite schema early; no CDN URLs, credentials or thumbnails persisted. Related suggestions are refetched, prior transient related history may be dropped on process recreation. Fullscreen layout and existing torrent engine/signing/updater/dependency pins unchanged. No automatic skipping of unavailable content. Thumbnail rendering deferred until safe network/cache path is verified. Exact committed Kotlin blobs 823c005 (policy), 5efd67f (controller) and 88887a1 (media policy) matched local git hashes; policy 27 standalone checks and controller 16 checks passed, 43 total. Android SDK not available locally; full Android compilation, JUnit Gradle execution, device playback, persistence process-death and upgrade testing pending. v150 remote playlist adapter/SQLite prototype remains isolated; reconcile with v149 after testing. v151 extractor updates, v152 fullscreen polish, v153 unavailable-video diagnosis remain later.

- v149: CI #52 completed successfully, including signing and verification. [Signed artifact 16738888476](https://github.com/RosendoGaylord/torrent-player/actions/runs/49262402511/artifacts/16738888476), 22.68 MiB, expires 2026-12-28 10:24:12 UTC. Owner device testing remains pending.

## v149 device screenshots — 2026-12-14

Owner supplied screenshots following v149 signed build: landscape video at 1080p and 1:04/4:36, portrait watch page at 1080p, Up Next populated with real related results and uploader/duration metadata, Autoplay default off and Next/Previous/Shuffle/Repeat controls visible. Portrait screenshot shows buffering at 0:04 and 2% buffered; duration/cause of buffering not established. This confirms rendering and related-media retrieval on the owner device, not successful natural-end transitions, queue reorder, repeat/shuffle execution, process-death restore or torrent regression. Thumbnail rendering is still deferred. Prior fullscreen polish and playback compatibility work remain deferred per owner priority. v150 remains the next planned milestone; do not represent screenshots as comprehensive acceptance.

## v150 startup buffering hotfix

Owner confirmed v149 autoplay works but reports recurrent online video buffering around 3–4 seconds after starting many (not necessarily all) items, including new items reached by autoplay. A manual +10s seek restores uninterrupted playback for the rest of the affected item. No failing URL, device log or network trace collected; root cause not confirmed. Exact Media3 1.6.1 DefaultLoadControl, ExoPlayer builder, Player seekable/position APIs and OkHttpDataSource inspected; default initial playback threshold is 1s, existing player only recovers on explicit errors. Upstream NewPipe uses service-specific data-source behavior, but no URL rewriting or unverified range-query changes included. v150 is a narrow startup-stall hotfix ([44263bf](https://github.com/RosendoGaylord/torrent-player/commit/44263bf9a01f640e99178949f7aabf555bff609c)); [CI #53](https://github.com/RosendoGaylord/torrent-player/actions/runs/49269917265) in_progress. For non-live paired progressive audio/video, initial playback buffer increased to 4.5s and post-rebuffer threshold to 3s while retaining default 50s min/max and allocation behavior. One startup watchdog per current player: position 1–12s, active/seekable/foreground BUFFERING, no position or meaningful buffered progress for 8s -> reopen same candidate at exact current position, once per item (manual Retry resets). No forward skip, no live recovery, no auto-skip unavailable content, no changed dependencies, UI, signing or torrent path. Existing error/refresh/candidate fallback unchanged. Watcher cancelled on release/lifecycle/transition. Exact detector blob 1ea836e7922e23aeb0752eb1dcb60df1dd802478 compiled under local Kotlin/JVM; 16 standalone checks passed. JUnit cases added; Android compilation, device behavior and regression tests pending. Startup may take slightly longer on paired progressive streams. Recovery is a mitigation, not proof of root cause or guaranteed fix. Test affected titles from start and autoplay without touching seek, and pause/quality/rotation/normal playback. If still occurs collect affected public URL, quality, stall duration and redacted logcat. To allow in-place signed update, hotfix consumes versionCode 150; prior playlist work remains on cinetor/v150-playlist-dev and becomes provisional v151, verified extractor update v152, fullscreen v153, compatibility investigation v154. No feature dropped.
