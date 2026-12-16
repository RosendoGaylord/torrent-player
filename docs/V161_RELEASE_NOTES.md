# CineTor Full v161 · Archived release notes

For the current release and download links see [Full v179](v179/README.md).

CineTor Full brings online search and playback to the same Android app as your torrent library. The existing Rust torrent engine and mpv player continue to handle torrents. Online video and audio use a separate Media3 player.

## Highlights

- Discover media from Online Home, search supported services or open a supported link directly.
- Save Favorites, organize local playlists and manage Up Next. Play in order, shuffle or turn on autoplay.
- Choose video quality, use fullscreen gestures and inspect playback diagnostics while watching.
- Turn on background playback to keep listening with the screen off. It starts off by default.
- v161 improves online rendering with a native video surface on supported devices, decoder fallback and recovery when optional hardware tunneling fails. Eligible background sessions can switch to an audio-only stream.

## Installation and compatibility

Use `CineTor-v161.apk` on **ARM64 Android 8.0 or newer**. Android identifies this build as `webtor.app`, version `2.7.2-search` (161).

Full shares Classic’s package and signing certificate. Installing Full over Classic updates the same app. To stay torrent-only, keep [Classic v144](https://github.com/RosendoGaylord/torrent-player/releases/tag/v144). Android normally blocks downgrades. Back up important data before uninstalling, which can erase app data.

Online availability and quality depend on the provider and device. Some phones switch to a lower display refresh rate in fullscreen. Display refresh rate and video frame rate can differ.

## Verify your download

- APK SHA-256 — `ded684888d53cdb64d3e174e8ea761bcf21bf450845d770060ee35278dcbae63`
- Signing certificate SHA-256 — `0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4`
- [Android build #64](https://github.com/RosendoGaylord/torrent-player/actions/runs/49389931123) · [Exact source archive](https://github.com/RosendoGaylord/torrent-player/archive/ccb485b076b8a3b1c362b3815e1ceb835743026f.zip)

## License and source

CineTor Full combines Torrent Player (© 2026 karmugilen), changes by CineTor contributors through 15 December 2026, and [NewPipeExtractor v0.27.1](https://github.com/TeamNewPipe/NewPipeExtractor/tree/6ce85c1af05bbb854bae73f8936fd9f75bb8f9e1) (© its contributors). You may redistribute and modify the combined work under the [GNU GPL version 3 or later](https://github.com/RosendoGaylord/torrent-player/blob/ccb485b076b8a3b1c362b3815e1ceb835743026f/licenses/NewPipeExtractor-GPL-3.0.txt). It comes without warranty to the extent permitted by law. Individual components retain their respective notices and licenses.

[Source locations, build instructions and component notices](https://github.com/RosendoGaylord/torrent-player/blob/karmugilen/rust-engine/docs/V161_SOURCE.md)
