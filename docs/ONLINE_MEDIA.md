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
