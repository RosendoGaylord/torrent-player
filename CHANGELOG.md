# CineTor — Changelog

Last reconciled: 2026-12-14. Build numbers refer to Android versionCode, not versionName. A Git commit records implementation, not necessarily successful compilation or on-device testing.

## Release and build verification

| Build | Verification |
| --- | --- |
| 149 | [dee78e8](https://github.com/RosendoGaylord/torrent-player/commit/dee78e83f8e520ffbe8ec986c70d789331d7dbca); [CI #52](https://github.com/RosendoGaylord/torrent-player/actions/runs/49262402511) successful; 43 host Kotlin checks passed; device tests pending. |
| 148 (fix) | [5ee8edd](https://github.com/RosendoGaylord/torrent-player/commit/5ee8edd7a5453ff5765ea996dc70e4daa0cde405); [CI #51](https://github.com/RosendoGaylord/torrent-player/actions/runs/49255035598) successful; device testing pending. |
| 148 | [6cf9061](https://github.com/RosendoGaylord/torrent-player/commit/6cf9061f3156f42be13300f29e5112ec7bc5bddb); [CI #50](https://github.com/RosendoGaylord/torrent-player/actions/runs/49253393629); failed Kotlin compilation, signing skipped. Device testing pending. |
| 147 | [8b5d283](https://github.com/RosendoGaylord/torrent-player/commit/8b5d2834becd03125710632d187d68287b9b8d4b); [CI #49](https://github.com/RosendoGaylord/torrent-player/actions/runs/49238519049) successful; signed APK artifact 16727794618. 14 local JVM policy checks passed; device testing pending. |
| 146 | [7b3da70](https://github.com/RosendoGaylord/torrent-player/commit/7b3da702a7b76b39d7d3026cb17be98db59fdb14); [CI #48](https://github.com/RosendoGaylord/torrent-player/actions/runs/49174162017) — successful; signed APK 16701089009; owner screenshots confirm new dock and playback. |
| 145 | Initial CI #45 failed at Gradle configuration; regex corrected in [6214d3a](https://github.com/RosendoGaylord/torrent-player/commit/6214d3a5691f2a1cd936c38f497e9962c8bdb975); [CI #46](https://github.com/RosendoGaylord/torrent-player/actions/runs/49170068960) failed at release minification; signing skipped. Targeted fix in [27a0585](https://github.com/RosendoGaylord/torrent-player/commit/27a058570434839472c9cdbdcc2e379c77286331); CI #47 successful, signed APK verified. |
| 144 | CI #44 successful, signed APK generated; Classic release reported published by owner. |
| 143 | CI #43 successful. |
| 142 | CI #42 successful. |
| Earlier builds | Commit history recovered; individual CI results not reverified for this document. |

## Recovered implementation history

Newest first, derived from the repository commit messages. Intermediate commits without explicit version numbers are not assigned guessed build numbers.

| Build | Commit | Change |
| --- | --- | --- |
| 149 | [dee78e8](https://github.com/RosendoGaylord/torrent-player/commit/dee78e83f8e520ffbe8ec986c70d789331d7dbca) | Online queue, related media, autoplay, manual priority/reorder, repeat/shuffle, resume snapshot and portrait Up Next. |
| 148 | [6cf9061](https://github.com/RosendoGaylord/torrent-player/commit/6cf9061f3156f42be13300f29e5112ec7bc5bddb) | Video-first portrait watch page, expandable title, persistent transport, circular buffered seek slider, glass option tiles and actual playback details. Existing fullscreen and playback engine preserved. |
| 147 | [8b5d283](https://github.com/RosendoGaylord/torrent-player/commit/8b5d2834becd03125710632d187d68287b9b8d4b) | Owner-approved Online Player redesign; actual quality options, adaptive track selection, safe insets, glass controls, fullscreen, seek/volume/brightness gestures, speed, audio, fit/fill/zoom and buffered seek bar. Existing engine/signing unchanged. |
| 146 | [7b3da70](https://github.com/RosendoGaylord/torrent-player/commit/7b3da702a7b76b39d7d3026cb17be98db59fdb14) | Owner-approved fourth Online tab, animated dock width for four items, existing Liquid Glass search controls/result cards, remove duplicate search button; versionCode 146. No playback/dependency/signing changes. |
| 145 | [27a0585](https://github.com/RosendoGaylord/torrent-player/commit/27a058570434839472c9cdbdcc2e379c77286331) | Add scoped Rhino desktop-only missing-class rules and preserve extractor time-ago patterns; keep R8 enabled. CI #47 successful; same signing certificate as v144, artifact 16699634200. Device tests pending. |
| 145 | [6214d3a](https://github.com/RosendoGaylord/torrent-player/commit/6214d3a5691f2a1cd936c38f497e9962c8bdb975) | Correct over-escaped stable-tag regex, preserve pinned extractor version and strict validation; CI #46 passed configuration but failed at release minification. |
| — | [1e769dc](https://github.com/RosendoGaylord/torrent-player/commit/1e769dc934cc2c1572fc950d49ce887dfb5b47a6) | docs: showcase CineTor with adaptive icon, glass hero and custom download link |
| — | [f981b78](https://github.com/RosendoGaylord/torrent-player/commit/f981b785d80fa9bc9c12f493ca842647544c9d1f) | docs: add matching CineTor Classic download button |
| — | [c67cc0d](https://github.com/RosendoGaylord/torrent-player/commit/c67cc0d3085f94b19e276bec40e198604578bf2f) | docs: add CineTor glass banner using actual adaptive launcher icon |
| — | [6ef572e](https://github.com/RosendoGaylord/torrent-player/commit/6ef572e657d3c9b7b8a3cf1fbb787f59d371c343) | docs: polish CineTor README with edition cards and feature showcase |
| 144 | [7831f9f](https://github.com/RosendoGaylord/torrent-player/commit/7831f9f385c976c63872c5439222587d9683232a) | docs: rebrand README for CineTor and document Classic v144 release |
| 145 | [8939fd0](https://github.com/RosendoGaylord/torrent-player/commit/8939fd0ece0510a54cd56b1e32da119d9d9c6f50) | CineTor v145: isolated pinned NewPipe online search and HTTPS playback foundation |
| 144 | [37825da](https://github.com/RosendoGaylord/torrent-player/commit/37825da7153a7c32342479deff64f0cb6e3f59b6) | CineTor v144: timed adaptive buffering and delivery-pressure recovery |
| 143 | [4ae40b0](https://github.com/RosendoGaylord/torrent-player/commit/4ae40b0075d1aa05212d924360b9b879bd3eb0b2) | CineTor v143: bounded latest-target predictive seek prefetch |
| 142 | [266b446](https://github.com/RosendoGaylord/torrent-player/commit/266b446ec5616fb4d968468a7ecacf985186f969) | CineTor v142: predictive profile-aware Auto RAM with pressure hysteresis |
| 141 | [99b07f5](https://github.com/RosendoGaylord/torrent-player/commit/99b07f552fe16547c8f93768a0ae1a7b4d804bf1) | CineTor v141: live backdrop lens, responsive glass controls and library-only layout action |
| 140 | [d092e9e](https://github.com/RosendoGaylord/torrent-player/commit/d092e9e3e5a08b17a6f66c1e4f0ed4474b25b8b3) | CineTor v140: DNS scope for TMDB artwork and app HTTPS clients |
| 140 | [ca3c32f](https://github.com/RosendoGaylord/torrent-player/commit/ca3c32f79dff039bd9595cab5eb00bb8b00f7391) | Draft CineTor v140: API 33 GPU backdrop lens and glass rendering controls |
| 139 | [aebe9aa](https://github.com/RosendoGaylord/torrent-player/commit/aebe9aaa53b7dccda1e00cdac4b8111146e5f938) | CineTor v139: compact swarm pills and settings touch feedback |
| 138 | [78e6f2b](https://github.com/RosendoGaylord/torrent-player/commit/78e6f2b6fb51d01e488fe15cf3449b2f29b8ec7b) | CineTor v138: match Performance settings to Liquid Glass palette pills |
| 137 | [db40c9e](https://github.com/RosendoGaylord/torrent-player/commit/db40c9e3d509e505c64dd51ae73adbfd7c07f58a) | CineTor v137: optional tracker DNS and experimental TCP compatibility |
| 136 | [3078083](https://github.com/RosendoGaylord/torrent-player/commit/30780836de8209f77681c0083428af81a0d8cccf) | CineTor v136: selectable Classic and Smart swarm algorithms |
| 136 | [6fcab60](https://github.com/RosendoGaylord/torrent-player/commit/6fcab609b9a8dbb9a237a23b03d6d45cfda8eb45) | CineTor v136: restore v134 swarm selection and discovery for performance recovery |
| 135 | [aa1d6b1](https://github.com/RosendoGaylord/torrent-player/commit/aa1d6b1ef91be4bee7b44ab8e94b52c8c11455dc) | CineTor v135: adaptive swarm ranking and TMDB credential setup |
| 134 | [3054bd2](https://github.com/RosendoGaylord/torrent-player/commit/3054bd2a1c9d10926643aa8d99551fdace662d6e) | CineTor v134: performance profiles, thermal-aware discovery and secure updater |
| 133 | [f384cc5](https://github.com/RosendoGaylord/torrent-player/commit/f384cc5cace637b36e3c7b1705d4b15d5db7fa58) | CineTor v133: playback performance profiling and device telemetry |
| 132 | [d68055b](https://github.com/RosendoGaylord/torrent-player/commit/d68055bd2374ba618c9fa8ebcf25c2d3600e0a21) | CineTor v132: verified in-app CI update manager |
| — | [bc06836](https://github.com/RosendoGaylord/torrent-player/commit/bc0683661d1f366feaeae8a1fed2f5141158fb3b) | CI: support Build Tools 37 signing certificate output |
| — | [bd4dd6b](https://github.com/RosendoGaylord/torrent-player/commit/bd4dd6b23c02acedf1c52959e22fde267e0597b9) | CI: sign CineTor APK in restricted signing environment |
| 131 | [69daeeb](https://github.com/RosendoGaylord/torrent-player/commit/69daeebfd99ec10de0a187ff57ff0ba963c48665) | CineTor v131: catalog details, automatic carousel and playback diagnostics |
| 130 | [73efac0](https://github.com/RosendoGaylord/torrent-player/commit/73efac0da78b34189e69cef1876b8394309c626e) | CineTor v130: cinematic carousel, artwork cache, glass dock and compact controls |
| 129 | [304daa8](https://github.com/RosendoGaylord/torrent-player/commit/304daa834cdc5f9853d450c05ade5c4f9e6a4db4) | CineTor v129: refine Liquid Glass, featured movies and poster loading |
| — | [6439575](https://github.com/RosendoGaylord/torrent-player/commit/6439575d0ec18db8485d6300171187f30b62f308) | CI: Verify automatic build trigger |
| — | [0ae1ebe](https://github.com/RosendoGaylord/torrent-player/commit/0ae1ebe61cd9bb2e6889f7ca7c9288c9b2b9aa34) | CI: Enable automatic Android build on push |
| 128 | [e59744d](https://github.com/RosendoGaylord/torrent-player/commit/e59744de334d5471002a2d9517fa83abfbab4006) | CineTor v128: Liquid Glass 2.0 UI refinement |
| 127 | [f78a34d](https://github.com/RosendoGaylord/torrent-player/commit/f78a34de18566c80346ca86c621c458d0448bebd) | CineTor v127: Liquid Glass UI overhaul |
| 126 | [9b0aabc](https://github.com/RosendoGaylord/torrent-player/commit/9b0aabcc221215ef703bb59837d4e85f2a97f623) | ui: Liquid Glass AddSheet with reordered Direct Play layout (v126) |
| 125 | [d14a550](https://github.com/RosendoGaylord/torrent-player/commit/d14a5501100610c2ebffef98c2424ef115f4154a) | ui: Liquid Glass SearchScreen, glowing floating search pill, spring animations, transparent TopAppBar (v125) |
| — | [29ddbe7](https://github.com/RosendoGaylord/torrent-player/commit/29ddbe79767218842a7f031a3b2cd10dc8c2e4cc) | fix: add missing Surface import in SettingsScreen |
| — | [88e5204](https://github.com/RosendoGaylord/torrent-player/commit/88e5204d31916b31cfc5f4c95c12e61e6ce9527b) | Step 1: Luminous Liquid Glass theme, specular cards, and glowing purple pills & switches |
| — | [9120959](https://github.com/RosendoGaylord/torrent-player/commit/9120959f26a9196301f5312616a93c19c99cb9b4) | Add Haze 1.1.0 real-time Liquid Glass backdrop blur and floating bottom nav pill |
| — | [c6c6f1a](https://github.com/RosendoGaylord/torrent-player/commit/c6c6f1ad91a46d6bb534a4fedfa55ecf66ddbcc4) | Add separate GPU-blurred ambient layer and fix remaining light mode text colors |
| — | [317379a](https://github.com/RosendoGaylord/torrent-player/commit/317379aabb5783391b52a9fc96de07d3d99f294b) | Unblock ambient glowing orbs in MainActivity and add Dark/Light Frosted Glassmorphism |
| — | [58fa4c4](https://github.com/RosendoGaylord/torrent-player/commit/58fa4c422991806459d8ea14f05cb5105fa5173d) | Upgrade to real Frosted Glassmorphism with ambient glowing orbs and transparent Scaffolds |
| — | [49eac5c](https://github.com/RosendoGaylord/torrent-player/commit/49eac5c3fecdfc697616c7dc3c4cccc9205950a0) | Fix missing BorderStroke import in SettingsScreen.kt |
| — | [2049975](https://github.com/RosendoGaylord/torrent-player/commit/2049975f0351cdd1036105d53783337451b3c754) | Add infinite horizontal scroll, 12h local cache, and 18+ Mature toggle |
| — | [cbe4653](https://github.com/RosendoGaylord/torrent-player/commit/cbe4653dff7922073874b6e746ae55f7493f301b) | Add Smart Glassmorphism, infinite horizontal scroll, 12h cache, and 18+ Mature toggle |
| — | [cbdb51e](https://github.com/RosendoGaylord/torrent-player/commit/cbdb51e1806ca7a3c935d097118b21c2ed4bf959) | Rebrand to CineTor, add About/Credit/Coffee card, expand to 14 genres + TMDB Anime |
| — | [29eb9d7](https://github.com/RosendoGaylord/torrent-player/commit/29eb9d7633f5a51621f3431ad2285f2d044050d6) | Fix infinite spinner with progressive supervisorScope loading, 8s timeout, and URL encoding |
| — | [5e74bb5](https://github.com/RosendoGaylord/torrent-player/commit/5e74bb5f4fde7a55fe393a88dd9c856450e1c077) | Add scrollable discovery genres, optional TMDB key support, clean titles, and hide FAB on Search tab |
| — | [56534de](https://github.com/RosendoGaylord/torrent-player/commit/56534de34056bfc36ce22e6e3c5f161c4a145303) | Wire 2-tab purple UI and stream mode into LibraryScreen |
| — | [ee02464](https://github.com/RosendoGaylord/torrent-player/commit/ee024643d125e899f1026e9221d865efeef7c925) | Add 2-tab purple UI, trending posters, Emberglow search, filters, health dots, and stream mode |
| — | [8ecb25c](https://github.com/RosendoGaylord/torrent-player/commit/8ecb25c59e7a8accc646beefb7015ca9ce6b5df9) | Fix Repo URL replacement order in fdroid-release.sh |
| 114 | [2fa622f](https://github.com/RosendoGaylord/torrent-player/commit/2fa622f8a1a807c1b0272a1ff85117502f00a3cf) | Bump versionCode to 114 and build from fork |
| — | [afefd85](https://github.com/RosendoGaylord/torrent-player/commit/afefd85b8bc52a331d82d7bbdcf5f84ba7f6f656) | Add built-in torrent search screen |

The upstream history is available in [Git commits](https://github.com/RosendoGaylord/torrent-player/commits/karmugilen/rust-engine/).

## Maintenance rule

For each later app build, add its versionCode, date, summary, commit, CI URL and result, signed APK/release status, and device-test result if actually tested. Keep documentation-only commits separate from application builds. Never turn a failed build into a successful entry without verifying a new run.

CI #51 successful; signed artifact 16736460899 (22.66 MiB ZIP), expires 2026-12-28 09:40:36 UTC; owner device acceptance pending.

- v149: CI #52 completed successfully, including signing and verification. [Signed artifact 16738888476](https://github.com/RosendoGaylord/torrent-player/actions/runs/49262402511/artifacts/16738888476), 22.68 MiB, expires 2026-12-28 10:24:12 UTC. Owner device testing remains pending.

## v150 — Startup buffering hotfix

Owner confirmed v149 autoplay works but reports recurrent online video buffering around 3–4 seconds after starting many (not necessarily all) items, including new items reached by autoplay. A manual +10s seek restores uninterrupted playback for the rest of the affected item. No failing URL, device log or network trace collected; root cause not confirmed. Exact Media3 1.6.1 DefaultLoadControl, ExoPlayer builder, Player seekable/position APIs and OkHttpDataSource inspected; default initial playback threshold is 1s, existing player only recovers on explicit errors. Upstream NewPipe uses service-specific data-source behavior, but no URL rewriting or unverified range-query changes included. v150 is a narrow startup-stall hotfix ([44263bf](https://github.com/RosendoGaylord/torrent-player/commit/44263bf9a01f640e99178949f7aabf555bff609c)); [CI #53](https://github.com/RosendoGaylord/torrent-player/actions/runs/49269917265) in_progress. For non-live paired progressive audio/video, initial playback buffer increased to 4.5s and post-rebuffer threshold to 3s while retaining default 50s min/max and allocation behavior. One startup watchdog per current player: position 1–12s, active/seekable/foreground BUFFERING, no position or meaningful buffered progress for 8s -> reopen same candidate at exact current position, once per item (manual Retry resets). No forward skip, no live recovery, no auto-skip unavailable content, no changed dependencies, UI, signing or torrent path. Existing error/refresh/candidate fallback unchanged. Watcher cancelled on release/lifecycle/transition. Exact detector blob 1ea836e7922e23aeb0752eb1dcb60df1dd802478 compiled under local Kotlin/JVM; 16 standalone checks passed. JUnit cases added; Android compilation, device behavior and regression tests pending. Startup may take slightly longer on paired progressive streams. Recovery is a mitigation, not proof of root cause or guaranteed fix. Test affected titles from start and autoplay without touching seek, and pause/quality/rotation/normal playback. If still occurs collect affected public URL, quality, stall duration and redacted logcat. To allow in-place signed update, hotfix consumes versionCode 150; prior playlist work remains on cinetor/v150-playlist-dev and becomes provisional v151, verified extractor update v152, fullscreen v153, compatibility investigation v154. No feature dropped.
