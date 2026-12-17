<div align="center">

<img src="docs/images/cinetor-banner.svg" alt="CineTor — Stream smarter. Watch sooner." width="960">

<p>
  <a href="https://github.com/RosendoGaylord/torrent-player/releases/tag/v181"><img src="docs/images/cinetor-download-full.svg" width="304" alt="Download Full v181 — Torrent + Online"></a>&nbsp;
  <a href="https://github.com/RosendoGaylord/torrent-player/releases/tag/v144"><img src="docs/images/cinetor-download.svg" width="304" alt="Download Classic v144 — Torrent only"></a>
</p>

**Android 8.0+ &nbsp; · &nbsp; ARM64 &nbsp; · &nbsp; Signed APKs**

[Editions](#editions) &nbsp; · &nbsp; [Features](#features) &nbsp; · &nbsp; [Install](#installation) &nbsp; · &nbsp; [Build](#building-from-source) &nbsp; · &nbsp; [Support](https://github.com/RosendoGaylord/torrent-player/issues)

</div>

---

**CineTor** lets you start watching a torrent while it downloads. Choose individual files, jump to a scene or save a video for offline playback. Full also lets you find online media, build playlists and download audio or video.

## Editions

| Feature | [Full v181](https://github.com/RosendoGaylord/torrent-player/releases/tag/v181) | [Classic v144](https://github.com/RosendoGaylord/torrent-player/releases/tag/v144) |
| :--- | :---: | :---: |
| Release | **Latest stable** | Stable |
| Torrent streaming and downloads | ✓ | ✓ |
| Liquid Glass interface | ✓ | ✓ |
| Adaptive buffering | ✓ | ✓ |
| Online search and playback | ✓ | — |
| Online playlists and mini player | ✓ | — |
| Simultaneous online downloads | ✓ | — |

Already using an earlier Full version? Install the signed v181 APK over it to update the same app. Keep your existing installation and data. [See what changed](CHANGELOG.md).

**Full v181** &nbsp; [Direct APK](https://github.com/RosendoGaylord/torrent-player/releases/download/v181/CineTor-v181.apk) · [Checksums](https://github.com/RosendoGaylord/torrent-player/releases/download/v181/SHA256SUMS) · [Source kit](https://github.com/RosendoGaylord/torrent-player/releases/download/v181/CineTor-v181-source.zip)

**Classic v144** &nbsp; [APK under Assets](https://github.com/RosendoGaylord/torrent-player/releases/tag/v144) · [Source snapshot](https://github.com/RosendoGaylord/torrent-player/tree/37825da7153a7c32342479deff64f0cb6e3f59b6) · [Build record](https://github.com/RosendoGaylord/torrent-player/actions/runs/49133530049)

## Features

- **Direct Play** — Start streaming from the swarm. When you seek, CineTor prioritizes the pieces near the new playback position.
- **Playback controls** — Switch audio tracks, select subtitles or use picture-in-picture in the torrent player.
- **Liquid Glass** — Browse your library with translucent controls, purple accents and adaptive light and dark themes.
- **Online playback in Full** — Keep watching in the mini player while browsing, or switch to background audio.
- **Online downloads in Full** — Compare file sizes, select a format and run multiple downloads. After reopening the app, transfers can resume when the server confirms the same file.

<details>
<summary><strong>Explore the complete feature list</strong></summary>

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

</details>

---

## Installation

1. Select **Download Full** or **Download Classic** above.
2. On the release page, open **Assets** and download the signed `.apk`.
3. Open the file on your Android device and confirm installation.

> [!NOTE]
> Both editions use `webtor.app` and the same signing certificate. Installing Full over Classic updates the existing app. Android normally blocks downgrades to Classic. Back up your data before uninstalling.

<details>
<summary><strong>Compatibility and ADB installation</strong></summary>

Android 8.0 or newer (API 26), ARM64 (`arm64-v8a`). No root required.

```bash
adb install -r <path-to-cinetor-apk>
```

Use this repository’s [signed releases](https://github.com/RosendoGaylord/torrent-player/releases). Signing compatibility with upstream Torrent Player is unverified. No CineTor F-Droid listing is claimed.

</details>

## Quick start

**Torrents** · Add a magnet link or torrent file, choose the files and select **Direct Play** or **Download**. Manage transfers and seeding in the library.

**Online · Full only** · Find a video in **Online**, open its menu and select **Download**. Choose your format, then follow progress in **Library → Online downloads**.

---

## Development milestones

| Build | Changes |
| --- | --- |
| 141 | Liquid Glass UI refinements, live backdrop lens and responsive controls |
| 142 | Predictive, profile-aware Auto RAM with pressure hysteresis |
| 143 | Bounded latest-target predictive seek prefetch |
| **144** | **Classic release** — timed adaptive buffering and delivery-pressure recovery |
| **145** | **Full development** — isolated NewPipe online search and HTTPS playback foundation |
| **181** | **Latest Full stable release** — progressive torrent search, up to 500 results and a two-minute cache |
| **179** | Online downloads, simultaneous transfers and resume after reopening |

See [commit history](https://github.com/RosendoGaylord/torrent-player/commits/karmugilen/rust-engine/) and [releases](https://github.com/RosendoGaylord/torrent-player/releases) for updates.

---

## Under the hood

<div align="center">

**Kotlin & Jetpack Compose** · **Rust** · **mpv / FFmpeg**

</div>

- **Android:** Kotlin, Jetpack Compose, JNI, foreground transfer service and storage management in `android/app` and `android/core`.
- **Torrent engine:** native Rust shared library in `engine-rs/`, with verified piece delivery, playhead-first scheduling and peer discovery.
- **Player:** mpv and FFmpeg native libraries, with a loopback stream or file-proxy delivery for supported players.
- **Online media (Full):** NewPipeExtractor and an isolated Media3 HTTPS playback path, separate from the torrent engine.

Technical documentation: [Direct Play](docs/DIRECT_PLAY.md) · [Signing](docs/SIGNING.md) · [Privacy](PRIVACY.md) · [Android engine build](engine-rs/docs/ANDROID_BUILD.md).

## Building from source

<details>
<summary><strong>Developer setup, build commands and tests</strong></summary>

For Classic, use the [v144 source snapshot](https://github.com/RosendoGaylord/torrent-player/tree/37825da7153a7c32342479deff64f0cb6e3f59b6). For Full, follow the [v181 build and relinking guide](docs/v181/README.md). Start with README.txt in the source kit. Use the v181 app project and the nested v162 archive for shared dependency sources.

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

</details>

---

## Contributing and support

- Report issues or request features in [CineTor Issues](https://github.com/RosendoGaylord/torrent-player/issues).
- Include the build code, Android version, device model, and steps to reproduce. Use lawful test torrents and remove private information from logs.
- Contributions are welcome. Check the repository's build and testing instructions before submitting changes.

## Credits and license

CineTor is an independent Android fork of [Torrent Player by karmugilen](https://github.com/karmugilen/torrent-player). Thanks to the upstream contributors and the open-source projects that make it possible.

- Original app code: [MIT License](LICENSE).
- Native torrent engine: [Mozilla Public License 2.0](engine-rs/LICENSE), derived from [anacrolix/torrent](https://github.com/anacrolix/torrent); see [engine-rs/NOTICE.md](engine-rs/NOTICE.md).
- mpv, FFmpeg and other bundled dependencies: see [NOTICE.md](NOTICE.md) for versions and license information.
- Full v181 integrates [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) under GPL-3.0-or-later. See the [release and corresponding source record](docs/v181/README.md).

CineTor does not host media or torrent catalogs. Only download, stream or share content that you have the right to access and distribute.

---

<p align="center"><strong>CineTor for Android</strong></p>
<p align="center">
  <a href="https://github.com/RosendoGaylord/torrent-player">Back to repository</a> ·
  <a href="https://github.com/RosendoGaylord/torrent-player/releases">All releases</a> ·
  <a href="https://github.com/RosendoGaylord/torrent-player/issues">Support</a>
</p>
