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

## Resolved CI blocker — v145 release minification failure

- [CI #46](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960) completed with failure at `:app:minifyReleaseWithR8`; signing skipped.
- [Job log](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960/job/151258557911) reports R8 compilation failed to complete, but the visible summary does not identify the specific missing class or other root cause.
- [Full build-log artifact](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960/artifacts/16700246321): inspect before choosing a fix. Avoid blanket warning suppression or disabling shrinking without evidence.
- Full artifact inspected: R8 reports missing optional desktop JavaBeans classes, javax.script and jdk.dynalink references from Rhino. Service-provider metadata also emitted a warning.
- [27a0585](https://github.com/RosendoGaylord/torrent-player/commit/27a058570434839472c9cdbdcc2e379c77286331) adds targeted ProGuard rules informed by [upstream NewPipe Android rules](https://github.com/TeamNewPipe/NewPipe/blob/dev/app/proguard-rules.pro). R8 and resource shrinking remain enabled. No broad suppression of unrelated dependencies. Existing UI, engine, signing and extractor pin unchanged.
- [CI #47](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619) — completed successfully; release compilation, original certificate signing and artifact upload verified. Actual online playback still needs device verification.

## P1 — Full playback validation pending (not a confirmed runtime bug)

- Verify search and URL resolution, available quality/track selection, Media3 HTTPS/HLS/DASH playback where applicable, expired URL refresh, resume, cancellation, errors and DNS behavior.
- Regression-test torrent Direct Play, downloads, seeking, buffer recovery and external players. Ensure online failure does not break the Rust engine, mpv path or existing stored data.
- Owner reports v145 playback works; v146 is explicitly requested online UI follow-up. Further extractor-update work deferred until regression checks.

## P1 — Release and upgrade verification

- Classic v144 CI signed artifact was verified, with expiry 2026-12-27 16:31 UTC. The owner reported publishing v144 to GitHub Releases; the permanent asset still needs independent verification.
- Same package ID across editions means normal Android upgrade and signature rules apply. Test same-signature updates and avoid data loss. Never assume a downgrade works.
- Preserve Classic's existing tag and APK. Never overwrite them for Full.

## Inherited test debt (historical, current status unverified)

The previous AGENTS.md reports four failing tests: two in `RamCachePolicyTest`, one in `DownloadEntryTest`, and Rust `test_cache_shrink_preserves_dirty_download_bytes`. Re-run before classifying them as current failures; do not silently ignore new test failures or weaken assertions.

## Documentation assets

README uses the CineTor glass banner and actual adaptive launcher foreground. Older upstream PNG screenshots and legacy launcher PNGs still show Torrent Player branding. The owner supplied current screenshots in chat; upload/README integration was not completed and is not part of this handoff task. No UI redesign requested.

## Pre-build compatibility review (2026-12-14)

- Reviewed exact [Extractor v0.27.1 README](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/README.md), [dependency manifest](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/gradle/libs.versions.toml), [extractor build](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/build.gradle.kts), [NewPipe Android dependency manifest](https://github.com/TeamNewPipe/NewPipe/blob/dev/gradle/libs.versions.toml) and [Android R8 rules](https://github.com/TeamNewPipe/NewPipe/blob/dev/app/proguard-rules.pro).
- Upstream Android dev uses the same v0.27.1 extractor and desugar_jdk_libs_nio 2.1.5. Extractor Java 17 is consistent with CineTor's Java/Kotlin 17. CineTor minSdk 26 meets the baseline and includes NIO desugaring. Extractor uses Rhino core/engine 1.8.1, protobuf-javalite 4.36.2, jsoup 1.24.1 and pinned nanojson; upstream OkHttp 5.5.1 is a test dependency in the extractor, not a reason by itself to replace CineTor's 4.12.0 HTTP stack.
- Compare resolved runtime dependencies and upstream R8 retention rules (including protobuf generated fields, Rhino engine and optional desktop references) if CI or device tests indicate an issue. CI #47 passed R8 and signing. Runtime retention and playback still need tests; avoid speculative changes.
- Reviewed local NewPipeMediaProvider, OnlinePlaybackActivity, Gradle settings and docs/ONLINE_MEDIA.md. The separate adapter design and HTTPS pipeline are present, but live extraction, release-minified runtime behavior, device compatibility and regression tests are not verified. Check the adapter's exact APIs and supported stream types against the pinned release before further changes.
- GPL-3.0-or-later distribution review remains a release gate for Full: existing GPL text and online-media notices are present, but NOTICE.md and README must accurately describe the combined distribution and corresponding source obligations. Do not claim compliance or publish Full publicly until reviewed; preserve Classic's original licensing.
- Mandatory pre-build review now in AGENTS.md. Local Android execution is not available in this connector session; static review is not a substitute for compilation, shrinking and device tests.

## Updater compatibility and edition separation

- v144 and v145 signing logs match the original certificate, package ID and increasing versionCode. Updater and signing workflow files unchanged; same certificate required for future updates.
- [Signed v145 artifact](https://github.com/RosendoGaylord/torrent-player/actions/runs/49171378619/artifacts/16699634200) verified present; expires 2026-12-27 22:26:43 UTC.
- Owner reports v145 playback works after update; full data preservation and updater regression remain untested. The current updater offers any newer successful signed artifact from the intended branch, including Full v145 to Classic v144. A separate Classic-only update channel does not yet exist. Do not silently change updater UI or channel policy; obtain owner direction if needed.
- No changes to application source, signing environment or update UI made during this audit.

## Reporting rule

Record reproducible symptoms, version, commit/run, relevant logs, expected behavior, proposed fix, verification and status. Mark resolved only after evidence. Separate observed defects from hypotheses and planned tests.

## v146 UI follow-up verification

- https://github.com/RosendoGaylord/torrent-player/commit/7b3da702a7b76b39d7d3026cb17be98db59fdb14 — owner-approved Online dock tab and matching Liquid Glass search. No new libraries or changes to playback/signing.
- [CI #48](https://github.com/RosendoGaylord/torrent-player/actions/runs/49174162017) — successful; signed APK. Owner screenshots verify the dock and online page and show playing video; broader device checks pending. Validate four-tab width, selected indicator, back behavior, keyboard, theme settings and results scroll above dock. Query/service/quality are saveable; results reload after leaving the tab.

## v147 Advanced Online Player verification

- Owner approved complete Online Video Player redesign after v146 screenshots. v147 adds dark translucent glass controls, safe-inset title, portrait/landscape fullscreen, auto-hide, actual available resolution selection, Media3 adaptive tracks where present, position/play state/speed preservation on source rebuild, volume/brightness/seek gestures, double tap, audio tracks, fit/fill/zoom, buffered seek bar. No dependency bump, signing change or Torrent Player changes.
- Pinned Media3 1.6.1 APIs checked against upstream source; existing PlayerGestures and glass feedback reused. Exact staged OnlineMediaPolicy.kt compiled on local Kotlin/JVM and 14 smoke assertions passed (matching blob e8ca5f1). Added JUnit policy case; Android SDK/build/device tests unavailable locally. CI #49 successful; signed APK artifact 16727794618 (22.66 MiB ZIP), expires 2026-12-28 08:00:21 UTC. Device testing pending.
- [CI #49](https://github.com/RosendoGaylord/torrent-player/actions/runs/49238519049) completed successfully; signing and artifact upload verified. Device checks: title safe areas, gesture conflict with sliders and OS edges, layout on narrow/landscape screens, fullscreen rotation/back, actual available quality and resolution, fallback/expiry behavior, position and play/pause preservation, live edge behavior, track selection and non-online regression.
- No new dependency or change to signing/updater; source switches may buffer, adaptive bitrate requires a suitable manifest, and audio selection is limited to current Media3 tracks. No promise of exact quality on every site/device. Preserve v144/v145/v146 artifacts; public Full release still gated on licensing and tests.

## v148 portrait refinement verification

- Owner screenshot confirms v147 portrait player renders and plays at 1080p. Owner approved video-first mockup, then delegated implementation of its Online Player layout. v148 retains one Media3 PlayerView and existing playback callbacks; portrait video is top 16:9, followed by expandable title, real resolution/duration, persistent seek/transport controls, Quality/Speed/Audio/Fit/Fullscreen tiles and live playback details. Fullscreen/landscape retains immersive controls and gestures. Rounded buffered seek bar and dark purple glass panels. No mock playlist, autoplay, captions or related results; these require separate implementation. Static source/diff review only; Android SDK unavailable locally. CI and real-device visual/gesture/rotation/quality checks pending. Torrent engine, other UI, dependencies, signing and updater untouched.
- [CI #50](https://github.com/RosendoGaylord/torrent-player/actions/runs/49253393629): in_progress. SurfaceView rounded-corner appearance, safe areas, scroll/gesture interaction, rotation continuity and slider behavior need real-device verification.

## Planned Playlist and Up Next — pre-implementation gates

See [ONLINE_QUEUE_PLAN.md](docs/ONLINE_QUEUE_PLAN.md). Upstream v0.27.1 supports YouTube/SoundCloud playlist and related item APIs; Bandcamp album/related album support differs, media.ccc.de has no playlist extractor. Actual service behavior untested. Must separate existing per-video source retry queue from new media queue, guard natural-end events, retain no CDN URLs, bound pagination/retries, verify persistence and UI approval. No implementation until v148 owner testing.

## v148 CI #50 compilation failure

- Full log artifact 16735261317 confirms three implicit receiver AnimatedVisibility overload errors and downstream composable-context errors. [5ee8edd](https://github.com/RosendoGaylord/torrent-player/commit/5ee8edd7a5453ff5765ea996dc70e4daa0cde405) calls the unscoped Compose function explicitly; no visual or behavior changes intended. [CI #51](https://github.com/RosendoGaylord/torrent-player/actions/runs/49255035598) successful; Android compile/signing verification pending unless CI completes successfully.
- Parallel drafts: Owner authorized parallel isolated preparation while v148 builds. [v149 queue development](https://github.com/RosendoGaylord/torrent-player/tree/cinetor/v149-queue-dev) (cdd54c4877491661ba79b7fd6b6108be0dbc71a0): pure Kotlin queue policy and six JUnit test methods; exact policy compiled locally and 27 standalone JVM assertions passed. [v150 playlist development](https://github.com/RosendoGaylord/torrent-player/tree/cinetor/v150-playlist-dev) (dc7609b1d2e0f217314b253a5a73d52e13e9e276): SQLite schema prototype, six host SQLite tests passed on exact committed blobs. Neither branch is integrated, version-bumped, signed, or released. Provider, queue controller, DB integration, Android and device tests, and owner UI review remain pending. The default branch remains v148. Do not merge until v148 is accepted; reconcile both drafts with accepted baseline, then follow the queue plan. Pushes on these branches do not trigger the reviewed default-branch release workflow.

CI #51 successful; signed artifact 16736460899 (22.66 MiB ZIP), expires 2026-12-28 09:40:36 UTC; owner device acceptance pending.

## Deferred v148 device feedback

Owner tested v148: screenshots show portrait video-first UI and landscape playback at 1080p, and an extractor unavailable-content error for some unidentified videos. This is partial device evidence, not full regression acceptance. Owner directs finishing prior roadmap before fullscreen transparency/button-position refinement or playback compatibility work. Do not infer login requirement from generic error; specific failing URLs and diagnosis pending. No sign-in or credentials changes.

Parallel draft progress: v149 branch cinetor/v149-queue-dev commit 8655b742a8f6567afd647784ae0f5b748975b5bc includes queue controller, canonical stream metadata/related adapter, portrait Up Next and foreground natural-end/next/previous integration. It is not merged or built. Earlier pure-policy checks apply only to the earlier exact blob; new controller tests are authored, not executed. Search-result queue handoff, durable session restoration, artwork rendering, queue ordering/selection edge cases, recovery and compile/device tests remain. v150 branch cinetor/v150-playlist-dev commit 19d92f85de385d68ccc4e7bc5fa846a7de9d72b9 adds a remote playlist adapter and bounded in-memory continuation registry on the v149 draft plus previous SQLite schema prototype; Android persistence, local playlist UX, provider integration, partial/truncated page handling, cursor cancellation/fingerprint validation and tests remain. Neither draft has a new versionCode or signed APK. Main remains signed v148. Finish and verify v149 before integrating v150, then v151 verified extractor update plan; after those, schedule fullscreen control refinement and playback compatibility investigation (provisional v152+). Preserve torrent engine, original signing, updater and public release gate.

## v149 verification gates

Owner directed autonomous completion of prior milestones. v149 integrated to default branch [dee78e8](https://github.com/RosendoGaylord/torrent-player/commit/dee78e83f8e520ffbe8ec986c70d789331d7dbca), versionCode 149; [CI #52](https://github.com/RosendoGaylord/torrent-player/actions/runs/49262402511) successful. Scope: search result tail/one-item queue handoff, pinned provider related stream metadata, portrait Up Next controls, opt-in autoplay, repeat/shuffle, Next/Previous, manual select, Play Next/add/remove/reorder, guarded foreground natural-end transitions, and a bounded app-private SharedPreferences JSON snapshot with explicit Resume queue/Clear and paused restore. v149 deliberately uses one active-session snapshot instead of introducing the v150 named-playlist SQLite schema early; no CDN URLs, credentials or thumbnails persisted. Related suggestions are refetched, prior transient related history may be dropped on process recreation. Fullscreen layout and existing torrent engine/signing/updater/dependency pins unchanged. No automatic skipping of unavailable content. Thumbnail rendering deferred until safe network/cache path is verified. Exact committed Kotlin blobs 823c005 (policy), 5efd67f (controller) and 88887a1 (media policy) matched local git hashes; policy 27 standalone checks and controller 16 checks passed, 43 total. Android SDK not available locally; full Android compilation, JUnit Gradle execution, device playback, persistence process-death and upgrade testing pending. v150 remote playlist adapter/SQLite prototype remains isolated; reconcile with v149 after testing. v151 extractor updates, v152 fullscreen polish, v153 unavailable-video diagnosis remain later.

- v149: CI #52 completed successfully, including signing and verification. [Signed artifact 16738888476](https://github.com/RosendoGaylord/torrent-player/actions/runs/49262402511/artifacts/16738888476), 22.68 MiB, expires 2026-12-28 10:24:12 UTC. Owner device testing remains pending.

## v149 device screenshots — 2026-12-14

Owner supplied screenshots following v149 signed build: landscape video at 1080p and 1:04/4:36, portrait watch page at 1080p, Up Next populated with real related results and uploader/duration metadata, Autoplay default off and Next/Previous/Shuffle/Repeat controls visible. Portrait screenshot shows buffering at 0:04 and 2% buffered; duration/cause of buffering not established. This confirms rendering and related-media retrieval on the owner device, not successful natural-end transitions, queue reorder, repeat/shuffle execution, process-death restore or torrent regression. Thumbnail rendering is still deferred. Prior fullscreen polish and playback compatibility work remain deferred per owner priority. v150 remains the next planned milestone; do not represent screenshots as comprehensive acceptance.

## Online startup stall reported after v149

Owner confirmed v149 autoplay works but reports recurrent online video buffering around 3–4 seconds after starting many (not necessarily all) items, including new items reached by autoplay. A manual +10s seek restores uninterrupted playback for the rest of the affected item. No failing URL, device log or network trace collected; root cause not confirmed. Exact Media3 1.6.1 DefaultLoadControl, ExoPlayer builder, Player seekable/position APIs and OkHttpDataSource inspected; default initial playback threshold is 1s, existing player only recovers on explicit errors. Upstream NewPipe uses service-specific data-source behavior, but no URL rewriting or unverified range-query changes included. v150 is a narrow startup-stall hotfix ([44263bf](https://github.com/RosendoGaylord/torrent-player/commit/44263bf9a01f640e99178949f7aabf555bff609c)); [CI #53](https://github.com/RosendoGaylord/torrent-player/actions/runs/49269917265) in_progress. For non-live paired progressive audio/video, initial playback buffer increased to 4.5s and post-rebuffer threshold to 3s while retaining default 50s min/max and allocation behavior. One startup watchdog per current player: position 1–12s, active/seekable/foreground BUFFERING, no position or meaningful buffered progress for 8s -> reopen same candidate at exact current position, once per item (manual Retry resets). No forward skip, no live recovery, no auto-skip unavailable content, no changed dependencies, UI, signing or torrent path. Existing error/refresh/candidate fallback unchanged. Watcher cancelled on release/lifecycle/transition. Exact detector blob 1ea836e7922e23aeb0752eb1dcb60df1dd802478 compiled under local Kotlin/JVM; 16 standalone checks passed. JUnit cases added; Android compilation, device behavior and regression tests pending. Startup may take slightly longer on paired progressive streams. Recovery is a mitigation, not proof of root cause or guaranteed fix. Test affected titles from start and autoplay without touching seek, and pause/quality/rotation/normal playback. If still occurs collect affected public URL, quality, stall duration and redacted logcat. To allow in-place signed update, hotfix consumes versionCode 150; prior playlist work remains on cinetor/v150-playlist-dev and becomes provisional v151, verified extractor update v152, fullscreen v153, compatibility investigation v154. No feature dropped.
