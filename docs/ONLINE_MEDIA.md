# Online media integration (CineTor v145)

Optional online search/playback is isolated from the Rust torrent engine, library,
existing MPV player and torrent performance profiles. v145 uses NewPipeExtractor
v0.27.1, pinned in android/gradle.properties, with Android Media3 1.6.1 and normal
HTTPS certificate verification. The upstream Java API is contained in
NewPipeMediaProvider; app-owned DTOs and the OnlineMediaProvider interface remain
independent of upstream types. No arbitrary plugin code or dynamic DEX is loaded.

Initial scope: individual videos/audio and first-page text search for YouTube,
SoundCloud, media.ccc.de and Bandcamp; paste supported HTTPS page URL. PeerTube
instance selection, channel/playlist browsing, pagination and offline media
download are not included in v145. Only compatible HTTPS progressive/HLS/DASH URL
streams are used; extractor-specific inline manifests and restricted content may
not play. Actual quality depends on formats exposed by the site and device codec
support. The online player uses separate audio/video sources where compatible,
re-resolves the original page once on a player error, then tries a bounded list
of alternative candidates. No signed CDN URL is saved. Online player releases the media pipeline on
leaving the foreground, retaining position only; it resolves again on return. The existing torrent policy and MPV code remain untouched.

Future verified extractor update milestone (provisionally v151): check official stable releases, pin exact reviewed version, build and
run unit/integration checks in CI, then use CineTor's existing signature-checked
APK update path. Never silently install remote executable JAR/DEX or unreviewed
snapshot. Failed build or extraction regression must not promote the candidate.
An extractor version bump alone is not proof of live playback compatibility.
No upstream API availability or perpetual playback can be guaranteed.

## v147 Advanced Online Player

Owner approved complete Online Video Player redesign after v146 screenshots. v147 adds dark translucent glass controls, safe-inset title, portrait/landscape fullscreen, auto-hide, actual available resolution selection, Media3 adaptive tracks where present, position/play state/speed preservation on source rebuild, volume/brightness/seek gestures, double tap, audio tracks, fit/fill/zoom, buffered seek bar. No dependency bump, signing change or Torrent Player changes.

Auto quality retains the chosen search-page cap and supports adaptive HLS/DASH when the current stream exposes supported adaptive tracks. Progressive files are not adaptive: manual choices use actual resolved candidate heights and can reopen a media source, retaining position/play state/speed for on-demand video. Actual rendered resolution is displayed separately. Available formats depend on service/device. Audio selection uses current Media3 track groups and is not guaranteed to survive source replacement. Live stream replacement may return to live edge. The player uses dark translucent glass overlays; there is no decoded-video blur. Device tests pending.

## v148 video-first watch page

Owner screenshot confirms v147 portrait player renders and plays at 1080p. Owner approved video-first mockup, then delegated implementation of its Online Player layout. v148 retains one Media3 PlayerView and existing playback callbacks; portrait video is top 16:9, followed by expandable title, real resolution/duration, persistent seek/transport controls, Quality/Speed/Audio/Fit/Fullscreen tiles and live playback details. Fullscreen/landscape retains immersive controls and gestures. Rounded buffered seek bar and dark purple glass panels. No mock playlist, autoplay, captions or related results; these require separate implementation. Static source/diff review only; Android SDK unavailable locally. CI and real-device visual/gesture/rotation/quality checks pending. Torrent engine, other UI, dependencies, signing and updater untouched.

## Planned Playlist and Up Next

See [backend and delivery plan](ONLINE_QUEUE_PLAN.md). Design only until v148 owner testing. No functionality added yet.

## Licensing

NewPipeExtractor is GPL-3.0-or-later, copyright its upstream contributors.
See [upstream source at v0.27.1](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.1)
and [GPL text](../licenses/NewPipeExtractor-GPL-3.0.txt). Existing MIT notices
remain intact. Distribution of a combined Android app with the GPL library
must meet GPL-3.0-or-later obligations, including corresponding source and
build instructions; the MIT notice does not waive those obligations. Do not
publish the APK publicly until distribution compliance has been reviewed.
Media3 is Apache-2.0. Upstream version pins and build configuration are in
the Android Gradle files. No endorsement by Team NewPipe is implied.

## v152 — owner-approved cinematic fullscreen UI (2026-12-14)

Owner explicitly changed priority: fullscreen polish before playlists; approved transparent gradient controls, previous/next and ±10s/play, compact timeline, safe drawing insets, More/Quick Queue, Fit → Fill → Zoom cycle on fullscreen button without popup, center video swipe up to enter and down to exit, separate left/right brightness/volume and horizontal seek, screen lock and 3s auto-hide. Portrait watch-page layout remains intact; portrait Fit tile retains its existing menu, and gesture hint is updated. Screen lock is an in-player interaction lock (not an OS kiosk); visible unlock button and system Back unlock, with autoplay remaining active. Queue menu selects existing upcoming items and controls autoplay/shuffle/repeat; does not add named playlists. Existing player and orientation callbacks used, no new Media3 source or queue backend code. Existing portrait double tap and side seek gestures retained. Fullscreen gesture requires clearly vertical displacement of at least 48dp after drag recognition; controls remain separately clickable. No new dependencies. Only four app files changed: OnlinePlayerScreen, OnlineFullscreenGestures, its unit test, and versionCode 152. Exact policy blob c869ea7c9ea1aed3c671c41a75285523b49fefab matched local git hash, compiled with kotlinc and executed 16 standalone checks successfully. Full Compose compilation, signing and real-device touch/rotation/cutout/lock/queue/playback tests pending. App commit [b342294](https://github.com/RosendoGaylord/torrent-player/commit/b342294644ced713c18e54f5d88a18969abe4e6c); [CI #55](https://github.com/RosendoGaylord/torrent-player/actions/runs/49297286116) in_progress. Preserve v151 segmented playback and signing. Next milestones provisionally v153 Advanced Playlist System (existing draft branch stays separate), v154 verified extractor update, v155 playback compatibility. No public release approval.

## v153 — adaptive online player and unified cinema UI (2026-12-14)

Owner reports v152 completed and prefers existing Torrent Player fullscreen appearance, and supplies screenshots showing the rest of the app in light mode while Online Player stays dark. Owner explicitly approved fixing both together before playlist integration. Confirmed OnlinePlaybackActivity previously hardcoded dark=true; now observes state.darkTheme via the existing session UI flow, retaining Liquid Glass theme and its configuration. OnlinePlayerScreen has an adaptive palette for page background, glass panels, tiles, labels, icons, queue, and portrait seek bar; dialogs inherit the active Material scheme. Fullscreen uses theme-independent white foreground, plain side controls, a translucent black play/pause circle, slim top/bottom gradients, quality/audio/queue controls above (audio/queue in More on narrow widths), Fit cycle and exit at bottom right, white seek bar and actual buffered-ahead time. Speed remains available in More options. Explicitly restore light/dark system-bar appearance on fullscreen exit; keep cinema bars black. Retain v152 screen lock, auto-hide, swipe directions, previous/next, queue and all playback callbacks. No new dependencies or torrent player modifications. Only three app files changed; OnlinePlaybackActivity changes confined to imports/theme/system bar setup, all playback functions from transition onward compared byte-for-byte unchanged. Reviewed both existing Liquid Glass schemes and Torrent Player overlay reference; numerical contrast audit of 36 selected foreground/background color pairs passed 4.5:1 (minimum light 4.91, dark 5.18). This is a static palette calculation, not a rendered UI/accessibility or Kotlin compilation test. Android CI and real-device checks pending. App commit [50c07d4](https://github.com/RosendoGaylord/torrent-player/commit/50c07d4409fbc32ea39c96859bcd26d9195145ad); [CI #56](https://github.com/RosendoGaylord/torrent-player/actions/runs/49306302176) in_progress. Owner should verify both themes, dialogs and status bar, portrait/fullscreen transitions, gestures, controls, queue and uninterrupted playback. Next milestones provisional v154 Advanced Playlist System, v155 verified extractor update, v156 playback compatibility. Existing playlist draft branch remains unchanged. Public release not authorized.

## v154 — Online Playback Diagnostics (2026-12-14)

Owner accepts v153 visual refinement, reports occasional lag on some online videos and explicitly confirms torrent playback is smooth. Owner approved diagnostic instrumentation before any optimization; no root cause established. v153 CI #56 succeeded, signed artifact [16761689791](https://github.com/RosendoGaylord/torrent-player/actions/runs/49306302176/artifacts/16761689791), expires 2026-12-28 14:24:28 UTC; original signing certificate 0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4 and v2/v3 verified. v154 adds an adaptive-theme read-only Playback Diagnostics dialog from the portrait Playback details info icon, fullscreen info icon and More on narrow layouts. Actual Media3 analytics/format/counters report decoder name, OS-classified hardware/software when available (API 29+), source codec, actual resolution, FPS when declared, dropped/rendered frames and ratio for active renderer, declared bitrate, buffered duration, estimated bandwidth and age, delivery mode, and active source-attempt startup/seek/stall counts/times. Timings use monotonic player-state events; not extraction or first-frame timings; reset on source replacement. OS data sampled on IO only while the dialog is open, about once per second: whole-process CPU (one core=100%), native/Java heap, available RAM, low-memory status and thermal status where supported. No private URL or credentials, disk logs, network capture, extra dependencies, decoder tuning, load control changes or torrent modifications. Diagnostic observer attaches before prepare, detaches before release, failures do not prevent playback. Reviewed exact pinned Media3 1.6.1 AnalyticsListener callbacks, ExoPlayer format/counter APIs, DecoderCounters.ensureUpdated, Player event and buffer APIs and Format metadata. Compiled exact OnlinePlaybackTiming.kt source (blob f64f7d8e0315e2c000018267d5f6fe9ae2ad3d80) with local kotlinc and executed 18 assertions successfully. Added JUnit tests; Android compile, signing, runtime UI/metric accuracy and live lag diagnosis remain pending. App commit [2560dd4](https://github.com/RosendoGaylord/torrent-player/commit/2560dd432d0003735614d68eae2b99c1197fd462); [CI #57](https://github.com/RosendoGaylord/torrent-player/actions/runs/49319474699) in_progress. Test a lagging video and a smooth video, compare decoder, source FPS, dropped-frame growth, buffered duration, bandwidth age, stalls and thermal status. Keep v151 segmented playback and existing torrent engine unchanged. Next milestones provisional v155 playlist, v156 verified extractor update, v157 playback compatibility; any targeted lag fix is evidence-gated. Public release not authorized.
