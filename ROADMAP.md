# CineTor — Development roadmap

Last reconciled: 2026-12-14. This is the durable project roadmap, not a promise that every implemented feature has passed device testing.

## Project direction

CineTor is an Android-first fork of Torrent Player with a native Rust torrent engine, Kotlin/Compose UI and mpv/FFmpeg playback. Preserve the stable torrent experience while developing a separate online media path.

- **Classic:** build 144, torrent only (no NewPipe online extraction). Preserve tag `v144` and its signed APK.
- **Full:** build 145 onward, torrent plus optional online streaming. Do not advertise as stable until verified.

## Recovered milestones

| Build / milestone | Status | Scope |
| --- | --- | --- |
| 127–141: Liquid Glass UI | Owner accepted; closed | Adaptive light/dark glass, search/library/settings, responsive controls and final polish |
| 132: Secure update manager | Implemented | Verified CI APK updates |
| 133: Performance profiling | Implemented | Playback diagnostics and device measurements |
| 134: Performance Modes & Thermal Management | Implemented | Performance profiles and thermal-aware discovery |
| 135–137: Swarm and network controls | Implemented | Adaptive ranking, Classic/Smart selection, optional tracker DNS and TCP compatibility |
| 140: App DNS scope | Implemented | TMDB/artwork and supported HTTPS clients |
| 142: Predictive Auto RAM | CI successful | Profile-aware cache with pressure hysteresis |
| 143: Predictive seeking | CI successful | Bounded latest-target prefetch |
| 144: Instant Play & Intelligent Adaptive Buffering | CI successful; Classic release reported by owner | Timed buffering and delivery-pressure recovery |
| Additional CPU & thermal optimization | Skipped by owner | Retain existing performance/thermal implementation |
| Advanced video decoding | Skipped by owner | Retain existing decoder |
| Intelligent download manager upgrade | Skipped by owner | Keep existing manager unchanged |
| 145: NewPipe integration | CI #47 successful; owner reports online playback works; regression tests pending | Pinned extractor, isolated online adapter and HTTPS playback |
| 146: Online media UI follow-up | CI #48 successful; owner screenshots confirm dock and online page | Four-tab Liquid Glass dock and matching online search components |
| 147: Advanced Online Player | CI #49 successful; signed APK; device tests pending | Custom controls, quality switching, fullscreen, gestures and audio/scale/speed controls |
| 148: Video-first Online Player refinement | CI #51 successful; owner screenshots confirm portrait and landscape playback; broader tests pending | Portrait watch page, persistent controls, glass tiles and playback details |
| 149: Online Queue & Up Next | CI #52 successful; owner screenshots confirm Up Next and playback; behavioral tests pending | Manual queue, related metadata, opt-in autoplay, repeat/shuffle and lifecycle |
| 150: Online startup buffering hotfix | CI #53 successful; reported stall persists | Startup runway and bounded same-position recovery |
| 151: Segmented YouTube playback | CI #54 successful; owner reports startup stall resolved | Static DASH with progressive fallback, startup recovery and diagnostics |
| 152: Cinematic fullscreen player | CI #55 successful; owner reports completed, requests aesthetic follow-up | Owner-approved transparent controls, lock, queue, gestures and Fit cycle |
| 153: Adaptive Online Player and unified cinema controls | CI #56 successful; owner accepts UI | Owner-approved light/dark adaptation and Torrent-style fullscreen |
| 154: Online Playback Diagnostics | Code pushed; CI/device tests pending | Read-only decoder, frame, buffer, bandwidth, timing and OS metrics |
| 155 (provisional): Playlist management & import | Isolated remote playlist adapter and SQLite prototype; integration pending | Local playlists, remote import, pagination, durable storage |
| 156 (provisional): Verified extractor updates | Deferred; not implemented | Safe APK-based update pipeline; no remote executable JAR/DEX loading |
| 157 (provisional): Playback compatibility | Deferred by owner until prior milestones | Transparent cinematic overlay, reposition options, classify unavailable content; sign-in not assumed |
| F-Droid publishing | Planned; no version assigned | Audit metadata, license/dependencies, reproducibility and disclosures before submitting |

The earlier roadmap was described as 13 milestones. Its full original wording/order is not recoverable from the available chat excerpts; the table reconstructs known work and decisions using Git history and owner instructions, rather than inventing missing milestones.

## Execution order

1. CI #47 completed successfully, including original-certificate signing. Preserve this build; proceed with in-place update and playback tests.
2. Verify signed CI APK, then device-test the existing torrent paths and the separate online search/playback paths.
3. Verify v148 watch-page refinement and baseline regression checks, then implement [Online Queue & Up Next, followed by Playlist management](docs/ONLINE_QUEUE_PLAN.md) (v149 and provisional v151 after v150 hotfix). Review UI with owner before implementation. Then implement the deferred verified extractor update pipeline (provisionally v151). Design pinned dependency updates, review, tests, signing and rollback; do not dynamically load code from the network.
4. Prepare Full release when the owner approves and verification is complete.
5. F-Droid readiness review and publishing when requested.

UI is closed unless the owner requests a change or a regression requires a narrowly scoped fix. Do not revive skipped milestones without explicit approval.

## Related documents

[Current status](DEVELOPMENT_STATUS.md) · [Changelog](CHANGELOG.md) · [Agent instructions](AGENTS.md) · [Known issues](KNOWN_ISSUES.md)

Parallel preparation branches are allowed by owner; see DEVELOPMENT_STATUS.md. Default branch and signing remain gated on verified integration.

CI #51 successful; signed artifact 16736460899 (22.66 MiB ZIP), expires 2026-12-28 09:40:36 UTC; owner device acceptance pending.

- v149: CI #52 completed successfully, including signing and verification. [Signed artifact 16738888476](https://github.com/RosendoGaylord/torrent-player/actions/runs/49262402511/artifacts/16738888476), 22.68 MiB, expires 2026-12-28 10:24:12 UTC. Owner device testing remains pending.

## v151 verification — 2026-12-14

CI #54 (49275569853) succeeded, including signing. Signed artifact [16746226496](https://github.com/RosendoGaylord/torrent-player/actions/runs/49275569853/artifacts/16746226496), expires 2026-12-28 11:37:47 UTC. Owner reports playback is now smooth and the recurrent startup stall no longer occurs in tested playback. Treat the reported regression as resolved on the tested device, not a universal guarantee; broader provider, quality, autoplay, lifecycle and torrent regression checks remain open. Proceed with v152 Playlist development per the established roadmap, retaining the v151 playback changes.

## v152 — owner-approved cinematic fullscreen UI (2026-12-14)

Owner explicitly changed priority: fullscreen polish before playlists; approved transparent gradient controls, previous/next and ±10s/play, compact timeline, safe drawing insets, More/Quick Queue, Fit → Fill → Zoom cycle on fullscreen button without popup, center video swipe up to enter and down to exit, separate left/right brightness/volume and horizontal seek, screen lock and 3s auto-hide. Portrait watch-page layout remains intact; portrait Fit tile retains its existing menu, and gesture hint is updated. Screen lock is an in-player interaction lock (not an OS kiosk); visible unlock button and system Back unlock, with autoplay remaining active. Queue menu selects existing upcoming items and controls autoplay/shuffle/repeat; does not add named playlists. Existing player and orientation callbacks used, no new Media3 source or queue backend code. Existing portrait double tap and side seek gestures retained. Fullscreen gesture requires clearly vertical displacement of at least 48dp after drag recognition; controls remain separately clickable. No new dependencies. Only four app files changed: OnlinePlayerScreen, OnlineFullscreenGestures, its unit test, and versionCode 152. Exact policy blob c869ea7c9ea1aed3c671c41a75285523b49fefab matched local git hash, compiled with kotlinc and executed 16 standalone checks successfully. Full Compose compilation, signing and real-device touch/rotation/cutout/lock/queue/playback tests pending. App commit [b342294](https://github.com/RosendoGaylord/torrent-player/commit/b342294644ced713c18e54f5d88a18969abe4e6c); [CI #55](https://github.com/RosendoGaylord/torrent-player/actions/runs/49297286116) successful. Preserve v151 segmented playback and signing. Next milestones provisionally v153 Advanced Playlist System (existing draft branch stays separate), v154 verified extractor update, v155 playback compatibility. No public release approval.

## v152 verification — 2026-12-14

CI #55 (49297286116) completed successfully for b342294644ced713c18e54f5d88a18969abe4e6c, including release compilation and signing. Signed artifact [16756996393](https://github.com/RosendoGaylord/torrent-player/actions/runs/49297286116/artifacts/16756996393), 22.69 MiB archive, expires 2026-12-28 13:37:29 UTC. Original signing certificate matches. Owner device testing of fullscreen controls, rotation, Fit cycling, lock, gestures and playback continuity remains pending. v153 playlist integration follows owner acceptance.

## v153 — adaptive online player and unified cinema UI (2026-12-14)

Owner reports v152 completed and prefers existing Torrent Player fullscreen appearance, and supplies screenshots showing the rest of the app in light mode while Online Player stays dark. Owner explicitly approved fixing both together before playlist integration. Confirmed OnlinePlaybackActivity previously hardcoded dark=true; now observes state.darkTheme via the existing session UI flow, retaining Liquid Glass theme and its configuration. OnlinePlayerScreen has an adaptive palette for page background, glass panels, tiles, labels, icons, queue, and portrait seek bar; dialogs inherit the active Material scheme. Fullscreen uses theme-independent white foreground, plain side controls, a translucent black play/pause circle, slim top/bottom gradients, quality/audio/queue controls above (audio/queue in More on narrow widths), Fit cycle and exit at bottom right, white seek bar and actual buffered-ahead time. Speed remains available in More options. Explicitly restore light/dark system-bar appearance on fullscreen exit; keep cinema bars black. Retain v152 screen lock, auto-hide, swipe directions, previous/next, queue and all playback callbacks. No new dependencies or torrent player modifications. Only three app files changed; OnlinePlaybackActivity changes confined to imports/theme/system bar setup, all playback functions from transition onward compared byte-for-byte unchanged. Reviewed both existing Liquid Glass schemes and Torrent Player overlay reference; numerical contrast audit of 36 selected foreground/background color pairs passed 4.5:1 (minimum light 4.91, dark 5.18). This is a static palette calculation, not a rendered UI/accessibility or Kotlin compilation test. Android CI and real-device checks pending. App commit [50c07d4](https://github.com/RosendoGaylord/torrent-player/commit/50c07d4409fbc32ea39c96859bcd26d9195145ad); [CI #56](https://github.com/RosendoGaylord/torrent-player/actions/runs/49306302176) in_progress. Owner should verify both themes, dialogs and status bar, portrait/fullscreen transitions, gestures, controls, queue and uninterrupted playback. Next milestones provisional v154 Advanced Playlist System, v155 verified extractor update, v156 playback compatibility. Existing playlist draft branch remains unchanged. Public release not authorized.

## v154 — Online Playback Diagnostics (2026-12-14)

Owner accepts v153 visual refinement, reports occasional lag on some online videos and explicitly confirms torrent playback is smooth. Owner approved diagnostic instrumentation before any optimization; no root cause established. v153 CI #56 succeeded, signed artifact [16761689791](https://github.com/RosendoGaylord/torrent-player/actions/runs/49306302176/artifacts/16761689791), expires 2026-12-28 14:24:28 UTC; original signing certificate 0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4 and v2/v3 verified. v154 adds an adaptive-theme read-only Playback Diagnostics dialog from the portrait Playback details info icon, fullscreen info icon and More on narrow layouts. Actual Media3 analytics/format/counters report decoder name, OS-classified hardware/software when available (API 29+), source codec, actual resolution, FPS when declared, dropped/rendered frames and ratio for active renderer, declared bitrate, buffered duration, estimated bandwidth and age, delivery mode, and active source-attempt startup/seek/stall counts/times. Timings use monotonic player-state events; not extraction or first-frame timings; reset on source replacement. OS data sampled on IO only while the dialog is open, about once per second: whole-process CPU (one core=100%), native/Java heap, available RAM, low-memory status and thermal status where supported. No private URL or credentials, disk logs, network capture, extra dependencies, decoder tuning, load control changes or torrent modifications. Diagnostic observer attaches before prepare, detaches before release, failures do not prevent playback. Reviewed exact pinned Media3 1.6.1 AnalyticsListener callbacks, ExoPlayer format/counter APIs, DecoderCounters.ensureUpdated, Player event and buffer APIs and Format metadata. Compiled exact OnlinePlaybackTiming.kt source (blob f64f7d8e0315e2c000018267d5f6fe9ae2ad3d80) with local kotlinc and executed 18 assertions successfully. Added JUnit tests; Android compile, signing, runtime UI/metric accuracy and live lag diagnosis remain pending. App commit [2560dd4](https://github.com/RosendoGaylord/torrent-player/commit/2560dd432d0003735614d68eae2b99c1197fd462); [CI #57](https://github.com/RosendoGaylord/torrent-player/actions/runs/49319474699) in_progress. Test a lagging video and a smooth video, compare decoder, source FPS, dropped-frame growth, buffered duration, bandwidth age, stalls and thermal status. Keep v151 segmented playback and existing torrent engine unchanged. Next milestones provisional v155 playlist, v156 verified extractor update, v157 playback compatibility; any targeted lag fix is evidence-gated. Public release not authorized.
