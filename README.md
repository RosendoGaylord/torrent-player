<h1 align="center">CineTor</h1>

<p align="center">
  <strong>Open-source torrent streaming and downloading for Android.</strong><br>
  Native Rust engine · Direct Play · Liquid Glass UI
</p>

<p align="center">
  <a href="https://github.com/RosendoGaylord/torrent-player/releases"><img src="https://img.shields.io/github/v/release/RosendoGaylord/torrent-player?style=flat-square&amp;color=8B5CF6" alt="Release"></a>
  <a href="https://github.com/RosendoGaylord/torrent-player/releases"><img src="https://img.shields.io/github/downloads/RosendoGaylord/torrent-player/total?style=flat-square" alt="Downloads"></a>
  <a href="https://github.com/RosendoGaylord/torrent-player/stargazers"><img src="https://img.shields.io/github/stars/RosendoGaylord/torrent-player?style=flat-square" alt="Stars"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&amp;logo=android" alt="Android 8.0+">
  <a href="engine-rs"><img src="https://img.shields.io/badge/Engine-Rust-B7410E?style=flat-square&amp;logo=rust" alt="Rust engine"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT%20%2B%20MPL--2.0-blue?style=flat-square" alt="MIT and MPL-2.0"></a>
</p>

<p align="center">
  <a href="#editions">Editions</a> ·
  <a href="#features">Features</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#building-from-source">Build</a> ·
  <a href="#credits-and-license">Credits</a>
</p>

CineTor is an independent Android-focused fork of [Torrent Player](https://github.com/karmugilen/torrent-player), with a redesigned interface and playback, seeking and memory-management improvements. It streams directly from the BitTorrent swarm without requiring the entire file to be downloaded first.

## Editions

| | CineTor Classic | CineTor Full |
| --- | --- | --- |
| Version code | **144** | **145 onward** |
| Status | Released edition | In development |
| Torrent streaming and downloads | Yes | Yes |
| Liquid Glass UI | Yes | Yes |
| Adaptive RAM and buffering | Yes | Yes |
| NewPipe-powered online media search and playback | No | In development |

### CineTor Classic — Torrent Only

Build 144 is the preserved torrent-only edition, for users who prefer a dedicated BitTorrent client without online media extraction.

**[Download CineTor Classic v144 from GitHub Releases](https://github.com/RosendoGaylord/torrent-player/releases/tag/v144)** · [Classic source snapshot](https://github.com/RosendoGaylord/torrent-player/tree/37825da7153a7c32342479deff64f0cb6e3f59b6) · [Successful build](https://github.com/RosendoGaylord/torrent-player/actions/runs/49133530049)

The APK is intended to remain available as a release asset rather than relying on temporary Actions artifacts.

### CineTor Full — Torrent + Online Streaming

Development begins with build 145. The online-media foundation uses NewPipeExtractor for search and a separate HTTPS playback path. This is not a published stable Full edition yet: its initial CI build failed and compatibility testing is pending. Classic remains the recommended downloadable edition until Full is ready.

## Features

### Torrent streaming and downloads

- Add magnet links, local `.torrent` files or remote torrent-file links; choose individual files in a multi-file torrent.
- **Direct Play:** stream through a bounded RAM cache with a small verified disk cache, instead of downloading the entire video first.
- Download files to a chosen folder, including supported SD card locations; pause, resume and manage completed downloads.
- Native Rust BitTorrent engine with BitTorrent v1/v2, DHT, PEX, LSD, TCP, uTP, WebTorrent and BEP 55 hole punching.
- Adjustable connection limits, network preferences and seeding limits; live swarm statistics, peer map and piece visualization.

### Playback

- Built-in mpv/FFmpeg-based video player, with external player support (for example VLC or mpv).
- Audio and subtitle track selection, playback gestures, playback speed, aspect-ratio controls, picture-in-picture and resume positions.
- Buffered seek bar, seek-first scheduling, predictive seek prefetch and next-file prefetch.
- **Predictive Auto RAM:** profile-aware cache decisions with pressure hysteresis.
- **Intelligent Adaptive Buffering:** timed buffering and recovery under delivery pressure.

Playback start time and seeking responsiveness depend on the torrent swarm, network, device and media format.

### Liquid Glass UI

- Redesigned Jetpack Compose interface with translucent glass surfaces, purple accents, responsive controls and light/dark appearance.
- Streamlined library, search, player and settings layouts.
- Catalog, artwork and torrent search integrations, where configured.

### Privacy

No CineTor account, advertising or developer-operated analytics service is required. BitTorrent peers and external search, artwork and media services can see network and request information. Read the [privacy policy](PRIVACY.md) for the details. Classic does not include the Full edition's online-media extraction path.

## Installation

1. Open [CineTor Releases](https://github.com/RosendoGaylord/torrent-player/releases).
2. Choose [CineTor Classic v144](https://github.com/RosendoGaylord/torrent-player/releases/tag/v144) and download its signed APK under Assets.
3. Open the APK on Android and allow installation from the selected source if Android prompts you.

| Requirement | Details |
| --- | --- |
| Platform | Android 8.0+ (API 26) |
| Architecture | arm64-v8a |
| Application ID | `webtor.app` |
| Root | Not required |

Install from ADB if preferred:

```bash
adb install -r <path-to-cinetor-apk>
```

Classic and the current Full development source use the same application ID by default; they are editions, not separate side-by-side apps. Updates require a compatible signing key and version code. Android normally blocks downgrading a newer installed build to v144. Back up important data before uninstalling an existing installation; uninstalling can remove its private app data.

Use the releases in this repository, not the upstream Torrent Player download links. CineTor's own F-Droid listing and signing compatibility with upstream are not claimed.

## Quick start

1. Add a magnet link or a torrent file.
2. Choose the files you want.
3. Select **Direct Play** for streaming or **Download** for offline storage.
4. Play in CineTor or a compatible external player.
5. Manage playback, transfers, storage and seeding from the library and settings.

## Development milestones

| Build | Changes |
| --- | --- |
| 141 | Liquid Glass UI refinements, live backdrop lens and responsive controls |
| 142 | Predictive, profile-aware Auto RAM with pressure hysteresis |
| 143 | Bounded latest-target predictive seek prefetch |
| 144 | Timed adaptive buffering and delivery-pressure recovery; Classic edition |
| 145 | Isolated NewPipe online search and HTTPS playback foundation (development) |

See [commit history](https://github.com/RosendoGaylord/torrent-player/commits/karmugilen/rust-engine/) and [releases](https://github.com/RosendoGaylord/torrent-player/releases) for updates.

## Under the hood

- **Android:** Kotlin, Jetpack Compose, JNI, foreground transfer service and storage management in `android/app` and `android/core`.
- **Torrent engine:** native Rust shared library in `engine-rs/`, with verified piece delivery, playhead-first scheduling and peer discovery.
- **Player:** mpv and FFmpeg native libraries, with a loopback stream or file-proxy delivery for supported players.
- **Online media (Full development):** NewPipeExtractor and an isolated Media3 HTTPS playback path, separate from the torrent engine.

Technical documentation: [Direct Play](docs/DIRECT_PLAY.md) · [Signing](docs/SIGNING.md) · [Privacy](PRIVACY.md) · [Android engine build](engine-rs/docs/ANDROID_BUILD.md).

## Building from source

Use the Classic commit linked above to reproduce the torrent-only source; the default branch contains ongoing Full development and may not build successfully yet.

The inherited Android build setup requires Linux, Git, Rust (with the Android ARM64 target), Java 21, Android SDK platforms 34 and 36, NDK 28.2.13676358, and native build tools (meson, ninja, pkg-config, autoconf, automake and libtool). Follow the repository's pinned versions and build scripts.

```bash
cd android
JAVA_HOME=/usr/lib/jvm/java-21-openjdk \
  ANDROID_HOME=$HOME/Android/Sdk \
  ANDROID_NDK_HOME=$HOME/Android/Sdk/ndk/28.2.13676358 \
  ./gradlew :app:assembleDebug --no-daemon
```

The Gradle build compiles the Rust engine and native player libraries. The release build uses `scripts/fdroid-release.sh`; distribution and signing instructions are in [docs/SIGNING.md](docs/SIGNING.md).

Tests (some inherited tests may currently fail; see [AGENTS.md](AGENTS.md)):

```bash
cd android && ./gradlew :app:testDebugUnitTest :core:test --no-daemon -x buildRustEngine
# From the repository root:
cd engine-rs && cargo test --workspace
```

## Contributing and support

- Report issues or request features in [CineTor Issues](https://github.com/RosendoGaylord/torrent-player/issues).
- Include the build code, Android version, device model, and steps to reproduce. Use lawful test torrents and remove private information from logs.
- Contributions are welcome. Check the repository's build and testing instructions before submitting changes.

## Credits and license

CineTor is based on [Torrent Player by karmugilen](https://github.com/karmugilen/torrent-player). Thanks to the upstream contributors and the open-source projects that make it possible.

- App: [MIT License](LICENSE).
- Native torrent engine: [Mozilla Public License 2.0](engine-rs/LICENSE), derived from [anacrolix/torrent](https://github.com/anacrolix/torrent); see [engine-rs/NOTICE.md](engine-rs/NOTICE.md).
- mpv, FFmpeg and other bundled dependencies: see [NOTICE.md](NOTICE.md) for versions and license information.
- Full development additionally uses [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor), subject to its own license; see the dependency notices.

CineTor does not host media or torrent catalogs. Only download, stream or share content that you have the right to access and distribute.

<p align="center">
  <a href="https://github.com/RosendoGaylord/torrent-player">CineTor on GitHub</a> ·
  <a href="https://github.com/RosendoGaylord/torrent-player/releases">Downloads</a> ·
  <a href="https://github.com/RosendoGaylord/torrent-player/issues">Support</a>
</p>
