# Third-party notices

Torrent Player's own code is under the [MIT License](LICENSE). The torrent engine in `engine-rs/` is under the
[Mozilla Public License 2.0](engine-rs/LICENSE); see [engine-rs/NOTICE.md](engine-rs/NOTICE.md). The Rust crates
linked into the engine are listed in [rust-dependencies.txt](android/app/src/main/assets/licenses/rust-dependencies.txt),
and the peer map data in [peer-map-data.txt](android/app/src/main/assets/licenses/peer-map-data.txt).

## Built-in video player

Since 2.4.4 the APK includes native libraries that [android/mpv/build.sh](android/mpv/build.sh) builds from
source at the tags below. mpv is built with `-Dgpl=false` and FFmpeg without `--enable-gpl` or
`--enable-version3`, so every library is under a license that allows linking from MIT code. Each is a separate
shared library (`lib/arm64-v8a/*.so`) that can be replaced.

| Project | Version | License | Source |
| --- | --- | --- | --- |
| mpv (`libmpv.so`) | v0.39.0 | LGPL-2.1-or-later | https://github.com/mpv-player/mpv |
| FFmpeg (`libavcodec`, `libavformat`, `libavutil`, `libavfilter`, `libavdevice`, `libswscale`, `libswresample`) | n7.1 | LGPL-2.1-or-later | https://github.com/FFmpeg/FFmpeg |
| libplacebo (static, in `libmpv.so`) | v7.349.0 | LGPL-2.1-or-later | https://code.videolan.org/videolan/libplacebo |
| FriBidi (static, in `libmpv.so`) | v1.0.16 | LGPL-2.1-or-later | https://github.com/fribidi/fribidi |
| libass (static, in `libmpv.so`) | 0.17.3 | ISC | https://github.com/libass/libass |
| FreeType (static, in `libmpv.so`) | 2.13.3 | FreeType License (FTL) | https://gitlab.freedesktop.org/freetype/freetype |
| HarfBuzz (static, in `libmpv.so`) | 10.0.1 | MIT ("Old MIT") | https://github.com/harfbuzz/harfbuzz |
| dav1d (static, in `libavcodec.so`) | 1.4.3 | BSD-2-Clause | https://code.videolan.org/videolan/dav1d |
| JNI wrapper (`libplayer.so`, `dev.jdtech.mpv.MPVLib`) | libmpv-android 0.4.1 | MIT | https://github.com/jarnedemeulemeester/libmpv-android, license in [android/mpv/LICENSE.libmpv-android](android/mpv/LICENSE.libmpv-android) |
| LLVM libc++ (`libc++_shared.so`) | Android NDK r26b | Apache-2.0 WITH LLVM-exception | https://github.com/llvm/llvm-project |

The LGPL libraries are unmodified. To rebuild them, or to build the app with modified versions, run
`android/mpv/build.sh` (it fetches the tags above into `android/mpv/deps/`, or uses what is already there) and
then build the APK as described in the README.

License texts: [LGPL-2.1](https://www.gnu.org/licenses/old-licenses/lgpl-2.1.txt),
[FreeType License](https://gitlab.freedesktop.org/freetype/freetype/-/blob/master/docs/FTL.TXT),
[Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0.txt).

## CineTor Full v179

CineTor Full v179 continues the Full v162 application under [GNU GPL version 3 or later](licenses/NewPipeExtractor-GPL-3.0.txt). The [v179 source record](docs/v179/README.md) links the complete source kit, build instructions and verification evidence for this release. The earlier notices below document the origins of the combined work. Individual component licenses remain in force.

## CineTor Full v161

The MIT grant above covers original app code. Full integrates NewPipeExtractor v0.27.1 (© Team NewPipe contributors, GPL-3.0-or-later) in the Android app and AndroidX Media3 1.6.1 (Apache-2.0). Distribution of the combined Full work must account for the [GNU GPL version 3 or later](licenses/NewPipeExtractor-GPL-3.0.txt), including redistribution and modification rights, notices, absence of warranty and corresponding source. See the [source and distribution review](docs/V161_SOURCE.md). Individual component licenses and Classic v144 remain unchanged.

## CineTor Full v162 · Original compliance update

Copyright © 2026 karmugilen and respective CineTor and third-party contributors. The 15 December 2026 compliance update corrects the notice and links. You may modify and redistribute Full under [GNU GPL version 3 or later](licenses/NewPipeExtractor-GPL-3.0.txt). There is no warranty to the extent permitted by law. Component terms remain in force. See the [exact build and source manifest](docs/v162/README.md) and [instructions for modification and relinking](docs/v162/BUILD.md).

CineTor v168 development: NewPipe v0.29.3 (Team NewPipe/Giga contributors, GPLv3), pinned commit 8e15d04efea1285839c9e1f9fcd0792d8476770b. Original media stream parsers/writers and SharpStream are reused; CineTor's NewPipeDownloadMuxer adapter supplies bounded private storage and cancellation. Source, GPL text, upstream blob manifest and changes: https://github.com/RosendoGaylord/torrent-player/tree/v179/third_party/newpipe-download/v0.29.3 ; upstream: https://github.com/TeamNewPipe/NewPipe/tree/8e15d04efea1285839c9e1f9fcd0792d8476770b . No warranty; full corresponding source required for distribution.

The [download audit](docs/DOWNLOAD_AUDIT.md) records further GPLv3 modifications on 15 December 2026 to the NewPipe/Giga mission and MP4 writer, copyright Team NewPipe/Giga and CineTor contributors. See the [source manifest and changes](third_party/newpipe-download/v0.29.3/CINETOR_PORT.md) and [license](third_party/newpipe-download/v0.29.3/LICENSE). Host benchmark peers are separate from the Android application.
