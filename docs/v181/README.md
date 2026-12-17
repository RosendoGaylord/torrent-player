# CineTor Full v181 · 18 December 2026

[Signed ARM64 APK](https://github.com/RosendoGaylord/torrent-player/releases/download/v181/CineTor-v181.apk) · [Source kit](https://github.com/RosendoGaylord/torrent-player/releases/download/v181/CineTor-v181-source.zip) · [Checksums](https://github.com/RosendoGaylord/torrent-player/releases/download/v181/SHA256SUMS) · [Release verification](https://github.com/RosendoGaylord/torrent-player/actions/runs/50178906868)

Full v181 uses the signed APK from [build #85](https://github.com/RosendoGaylord/torrent-player/actions/runs/50172149582), commit `8f155af733615e12d871329f4723ced9c1fae885`, package `webtor.app`, version `2.7.2-search` (181), Android 8.0 or newer. Install over an earlier Full version to keep local data. Classic v144 is available separately.

Verified APK signatures v2 and v3. Certificate SHA-256 `0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4`.

    1e7af2a5a05e2739207563827d129f7107df06446d7d474849059fd6c5ead44b  CineTor-v181.apk
    5131fcd9604e92b7c9e7ecf9a78b19af1002c81f31a4acec70510d877d35d816  CineTor-v181-source.zip

## Build and relink

Read README.txt inside the source kit. Use CineTor-v181-project.zip and [the build guide](../v162/BUILD.md) with the v181 commit above. The nested v162 archive contains matching shared dependency sources. Use evidence/native.tar.gz for relinking. The release job verified the Gradle records, Cargo.lock and native inputs.
