# CineTor Full v179

[CineTor Full v179](https://github.com/RosendoGaylord/torrent-player/releases/tag/v179) was published as Latest stable on 2026-12-16 using signed build #83 at `d5b89f59bb1a6e6865278bf602c8aef3eafa35e8`. Classic v144 remains available. Full v162 is archived as a Git tag. [Release verification](https://github.com/RosendoGaylord/torrent-player/actions/runs/49729793139) confirmed public downloads and checksums.

[Signed APK](https://github.com/RosendoGaylord/torrent-player/releases/download/v179/CineTor-v179.apk) · [Corresponding source](https://github.com/RosendoGaylord/torrent-player/releases/download/v179/CineTor-v179-source.zip) · [SHA256SUMS](https://github.com/RosendoGaylord/torrent-player/releases/download/v179/SHA256SUMS)

The release uses the owner-tested ARM64 APK from [build #83](https://github.com/RosendoGaylord/torrent-player/actions/runs/49725954066), artifact 16965778303, without rebuilding or signing again. Package webtor.app, 2.7.2-search (179). Verified v2 and v3 signatures with certificate SHA-256 `0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4`.

```
4ab4d6428e97ae7027b8a954eb4dc4f2a5a247291f6a527dd1a856818a962767  CineTor-v179.apk
d16d9c1cea8686a6feb673da4d71bd53e7e770f30b06cfb53ecc95fe04ab4ab1  CineTor-v179-source.zip
```

## Building and relinking

Extract the full source asset and start with README.txt. Use CineTor-v179-project.zip for the app, including the vendored NewPipe download code, adaptation notes and licenses. Follow [build instructions](../v162/BUILD.md) using the v179 commit above. Use evidence/native.tar.gz for native relinking. The kit includes build #83 dependency evidence (artifact 16966528340) and the checksum-verified v162 source archive for shared dependency sources. The sorted Gradle records matched, Cargo.lock matched the project and the native build inputs were unchanged. Use the v179 project in place of the older app snapshot. Keep the full source asset available alongside the APK.
