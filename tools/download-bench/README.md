# Reproduce the download audit on Linux

Run from the repository root. Use JDK 21, Kotlin CLI 2.0.21, Python 3.11+ and the same dependency versions as the host measurements. Set TEST_CP to an absolute, colon-separated classpath of JUnit 4.13.2, hamcrest-core 1.3, okhttp 4.12.0, okio-jvm 3.6.0, kotlinx-coroutines-core-jvm 1.8.0 and kotlin-stdlib 2.0.21. Use official Maven artifacts or the Gradle cache. The host compiler uses the actual Java scheduler, Kotlin transfer, catalog, queue, policy and runner sources. Host.kt replaces Android DNS configuration and the user agent. Bench.kt maps one test URL onto loopback before network I/O. Neither file enters the APK.

Check out TeamNewPipe/NewPipe at 8e15d04efea1285839c9e1f9fcd0792d8476770b and yt-dlp/yt-dlp at 86991dfea6bcfd83eb25c29579026f60460aed13 from GitHub. Use clean checkouts and a clean Python environment.

```bash
export NEWPIPE=/absolute/path/to/NewPipe
export PYTHONPATH=/absolute/path/to/yt-dlp
python3 -m yt_dlp --version  # 2026.12.12
BASELINE=e2813689ae01d50d7b57205f61e42613d369fe1b bash tools/download-bench/host.sh fresh shared
bash tools/download-bench/host.sh fresh single yt giga kill
# Optional directory of synthetic MP4, M4A and WebM files from the integration workflow
MEDIA_DIR=/absolute/path/to/cinetor-mux bash tools/download-bench/host.sh fresh single yt giga
```

Use the four FFmpeg commands in .github/workflows/v169-download-check.yml and its mux test and verification steps to create the seven media inputs. For the host-only mux test compile the six app org/schabi/newpipe/streams Java sources with androidx.annotation annotation-jvm 1.8.1, compile NewPipeDownloadMuxer.kt and NewPipeDownloadMuxerTest.kt together with the host sources, and run JUnitCore with CINETOR_MUX_FIXTURES set to that directory. All files are temporary. Use only synthetic inputs.

The server uses HTTP/1.1 and delays socket setup by 30 ms and each request by 25 ms. Each client gets identical bytes and fresh processes. The 12 and 48 MiB bodies repeat bytes 0 to 250. Modes exercise a strong entity tag, a qualifying modification date, missing validators and ignored Range. Media rows use filenames in the size column. Every successful row requires exact byte equality.

- fresh supplies a distinct DNS wrapper on each client factory invocation, matching the ordinary unbound path. shared supplies one client. single forces CineTor sequential. kill halts a JVM after at least 5 MiB progress, then requires nonzero request offsets and fewer bytes in a new JVM.
- giga compiles the pinned unmodified GPL NewPipe DownloadRunnable with a three-thread host mission and file adapter. It excludes Android, discovery, journal and postprocessing. It skips ignored ranges because the upstream fallback needs the full mission.
- yt runs the upstream CLI with a generic direct URL and its initial extraction request. No remote provider, JS, credentials or media extraction service is used.

Wall time includes startup. MB/s is decimal useful bytes divided by time. The kill row measures only recovery using remaining body bytes. CPU is user plus system seconds from wait4. Peak RSS samples /proc every 10 ms. Disk KiB uses Linux output blocks divided by two, excluding reads and potentially delayed writeback. Server counters measure requests, accepted sockets, peak simultaneous handlers and body bytes accepted by writes, including redundant data. They exclude headers, TLS and any failed partial write. Retries count CineTor retry events only. Other engines have no instrumented retry counter. These are cold-process diagnostics, unsuitable for predicting phone throughput or CPU use.

before.txt, base1.txt and base2.txt use e281368. after.txt uses 81fc3aa. run1.txt and run2.txt repeat that implementation. final.txt and media.txt use 08862e7. See [audit](../../docs/DOWNLOAD_AUDIT.md).

The adaptive1 through adaptive3 rows use f25efc6. adaptive-media repeats CineTor with that selector on the initial mux fixtures. Set REQUEST_MS=250 TAG_ONLY=1 for latency.txt. verified-media.txt compares all four clients on the corrected db9cb8f fixture outputs. For the baselines the Kotlin classes use the original one-block requests. Repeat runs used the same host classpath with the updated Java scheduler in its default one-block mode. Use BASELINE for a fully isolated original checkout.

Run `bash tools/download-bench/host.sh tls` on the audit branch with Node.js 24 and JDK keytool to reproduce tls.txt. This uses two loopback-only Node servers and a temporary localhost keystore trusted by the test JVM alone. Hostname and certificate checking remain enabled. Each 12 MiB output must equal its input and negotiate the expected protocol. Server counts track TLS sockets and concurrent handlers separately from OkHttp calls. isolated.txt is a separate verification with the full e281368 tree selected through BASELINE.
