# NewPipe download subsystem — exact upstream source snapshot

Source: TeamNewPipe/NewPipe v0.29.3, commit 8e15d04efea1285839c9e1f9fcd0792d8476770b.
https://github.com/TeamNewPipe/NewPipe/tree/8e15d04efea1285839c9e1f9fcd0792d8476770b

Original copyright belongs to NewPipe/Giga contributors. Original files and paths are preserved byte-for-byte. See LICENSE (GPL version 3 text), upstream history and per-file notices. Any adapted code must preserve attribution, document modifications and comply with applicable GPL terms including corresponding source. This snapshot is not itself a complete distribution source kit.

Scope: all files under upstream us/shandian/giga/{get,io,postprocessing,service,util} and org/schabi/newpipe/{streams,download}, including the matching stream test, plus LICENSE. Outside Gradle source sets: a vendored reference snapshot, NOT yet a compiled or working port. Original NewPipe UI is included only for reference; CineTor's Liquid Glass UI is unchanged.

Integration gates: mission/block scheduling and recovery; safe migration of existing CineTor private queue; Android foreground service API 26–36 and network/pacing policy; file storage and SAF; MP4/M4A/WebM postprocessing; progress and failure reporting. Upstream app-specific resources, settings, activity, LockManager, network and other dependencies need adapters. Preserve TLS/DNS/public-address checks, provider authorization and representation validation; never bypass service denial or rate limits. Do not introduce untrusted Java deserialization. Version remains 167 pending actual integration and testing. No public release authorization.

Manifest (upstream path, Git blob SHA, byte size):
LICENSE	f288702d2fa16d3cdf0035b15a9fcbc552cd88e7	35149
app/src/main/java/org/schabi/newpipe/download/DownloadActivity.java	33702a6a3d4ece7031a0926322acc5010fe16066	3055
app/src/main/java/org/schabi/newpipe/download/DownloadDialog.java	627e85fe130aaff79a01ffc1f4ba05cdd5feda5a	48168
app/src/main/java/org/schabi/newpipe/download/LoadingDialog.java	9e6861908f02aece2a56d9b78444912e3335c7d3	2886
app/src/main/java/org/schabi/newpipe/streams/DataReader.java	68225fbab5799ccd69050103c2ecd99bdce0fbba	7449
app/src/main/java/org/schabi/newpipe/streams/Mp4DashReader.java	de327fba153c59131dfdfb8f4331424f36dc512b	27028
app/src/main/java/org/schabi/newpipe/streams/Mp4FromDashWriter.java	807f190b4ad7b46023b91e3f2e04d70dc1f4ceb5	30615
app/src/main/java/org/schabi/newpipe/streams/OggFromWebMWriter.java	7cdc84e2227e750ede9159c3a61fc4fe00a76652	16684
app/src/main/java/org/schabi/newpipe/streams/SrtFromTtmlWriter.java	8c8dc175b0c851215e50cb5e069a8c4b6a9b1d37	13061
app/src/main/java/org/schabi/newpipe/streams/WebMReader.java	678974ccebd8e8237fc901e579991f99d2b71e7d	17069
app/src/main/java/org/schabi/newpipe/streams/WebMWriter.java	530959d96895148b5265f3137027cdea2df26733	25180
app/src/main/java/org/schabi/newpipe/streams/io/NoFileManagerSafeGuard.java	df43c34c1447695b804de38f553d01c8446600f1	2573
app/src/main/java/org/schabi/newpipe/streams/io/SharpInputStream.java	956e9865cef5cff48d2c05a92f9efe327b4c830d	1304
app/src/main/java/org/schabi/newpipe/streams/io/SharpOutputStream.java	76e3943123bd7538ebc0d7a502a8eea0fa0ee9db	1132
app/src/main/java/org/schabi/newpipe/streams/io/SharpStream.java	849c7c05104a6340de8167765cad62264ac5bcce	2239
app/src/main/java/org/schabi/newpipe/streams/io/StoredDirectoryHelper.java	bb47a4b9116c0f55ea46a89d3dac8419a2877a0b	14470
app/src/main/java/org/schabi/newpipe/streams/io/StoredFileHelper.java	1e2c178bff03fbbc23975e3fe99624ce0efbce81	19939
app/src/main/java/us/shandian/giga/get/DownloadInitializer.java	84e968b43bbae171377ff2c0a2815cdeefb2747f	8261
app/src/main/java/us/shandian/giga/get/DownloadMission.java	54340ce5dca9d70f180dfa32ef51e54c5f7ab924	25315
app/src/main/java/us/shandian/giga/get/DownloadMissionRecover.java	d3c007bb22a35768f8578a44d1bd19794b221706	10667
app/src/main/java/us/shandian/giga/get/DownloadRunnable.java	6f504cea3b1178e4a536713fb8e7cda728349fce	6023
app/src/main/java/us/shandian/giga/get/DownloadRunnableFallback.java	b79ff59c35cb77a29915e679fcac588b90d214ae	4531
app/src/main/java/us/shandian/giga/get/FinishedMission.java	29f3c62968d3fdf986dbe23d6a9ca93bb9e206c3	395
app/src/main/java/us/shandian/giga/get/Mission.java	77b9c1e33977ba45b33b888078321f9663a2c4fd	1479
app/src/main/java/us/shandian/giga/get/MissionRecoveryInfo.kt	f704666f8ec4414937efa9584a5a4ec69664ff6f	2263
app/src/main/java/us/shandian/giga/get/sqlite/FinishedMissionStore.java	215a6553b2f9dad8f77fa8229afb01e08c62973c	8805
app/src/main/java/us/shandian/giga/io/ChunkFileInputStream.java	f7edf3975742ea557bf42eac06853fce0ebddc3b	3326
app/src/main/java/us/shandian/giga/io/CircularFileWriter.java	4473fa7f9539b97acd283ade31295fc4e1894073	12940
app/src/main/java/us/shandian/giga/io/FileStream.java	bbc56b20c21c83bad851f9161128ff8d8ef80b3d	2719
app/src/main/java/us/shandian/giga/io/FileStreamSAF.java	b7dd0a103e4fa9e5b72f31934c5fa3ee2eb41ddf	3537
app/src/main/java/us/shandian/giga/io/ProgressReport.java	e382747f6b344e03f51f5cca381c176cabdbed71	196
app/src/main/java/us/shandian/giga/postprocessing/M4aNoDash.java	aa5170908124861c7fa8e7a98c25ed9c1bd88840	1113
app/src/main/java/us/shandian/giga/postprocessing/Mp4FromDashMuxer.java	74cb4311607a39415fc80a9e67089b4877faaf91	626
app/src/main/java/us/shandian/giga/postprocessing/OggFromWebmDemuxer.java	badb5f7edde14ab89a7f72225d74330dad2454f3	1318
app/src/main/java/us/shandian/giga/postprocessing/Postprocessing.java	1c9143252bbfc39ebf9a24a2e46e4dd0f0203013	9110
app/src/main/java/us/shandian/giga/postprocessing/TtmlConverter.java	d723bfb4561b64aa7107e531cdc50124ae8533ce	1757
app/src/main/java/us/shandian/giga/postprocessing/WebMMuxer.java	ea1676482553ea6a6088e5c5d6429aba4f157f9e	1203
app/src/main/java/us/shandian/giga/service/DownloadManager.java	7a2055aaac537aa2959f98d565208919a9115a56	25812
app/src/main/java/us/shandian/giga/service/DownloadManagerService.java	76da18b2df06e5a10fe47131983939e7d298aadf	24103
app/src/main/java/us/shandian/giga/service/MissionState.java	2d7802ff58f3b06a388f09cdf39d02e4011c8f11	108
app/src/main/java/us/shandian/giga/util/Utility.java	86a08c57f8a0882e113bfd4a0eca3eb47eead505	8590
app/src/test/java/org/schabi/newpipe/streams/SrtFromTtmlWriterTest.java	755724f68a687c7ad887a5658596ea920019c289	12218

## First actual app integration (v168 draft)

Six exact upstream Java classes (DataReader, Mp4DashReader, Mp4FromDashWriter, WebMReader, WebMWriter, SharpStream) copied into Android main source set at a7b0f95c9929d1bcb39434935194a7105f569014. NewPipeDownloadMuxer.kt uses these original classes via private read-only input and bounded writable staging adapter, active checks, existing Android sample verification and native mux fallback. No original source modification in those six copies. Parser memory/invalid-media review and real fixtures remain open.

CineTorDownloadMission.java and CineTorDownloadRunnable.java are adaptations, not verbatim complete upstream classes. Derived from original acquireBlock/releaseBlock and continuous block worker (upstream blobs 54340ce5dca9d70f180dfa32ef51e54c5f7ab924 / 6f504cea3b1178e4a536713fb8e7cda728349fce). Changes: single-track mission, bounded 512 KiB blocks, three workers, scan cursor, transfer interface, exact range/body and same resource validation in existing transport, synchronized file commits, only contiguous prefix is durably checkpointed, bounded retries controlled by existing transfer layer, no raw URL persistence or Java serialization. Port called from OnlineDownloadParallel.kt, with prior sequential and rate/priority fallback retained. On pause, uncommitted/out-of-order bytes can be discarded; this is not yet NewPipe's full persisted block-state or URL-recovery system. No claim of provider throughput or guaranteed resume. Original source and GPL remain intact. Added exact NewPipe GPL license asset and worker JUnit fixtures. Local javac and 11 JVM scheduler checks passed on exact Java blobs 173f63c2f2fac6ff00fb0826a38f4c51b5a6e590 and bf828273ee875e9fb8e081f351c8817180910327. No Gradle/Android build or actual media processing test run. See project status for remaining gates.

## Sparse recovery and parser hardening

Commits 298df3c and 8a17a7e adapt runtime mission state to persist verified sparse blocks and count saved bytes, using a bounded versioned private checkpoint, not upstream Java serialization. The runtime copies of Mp4DashReader.java and WebMReader.java now have CineTor modifications dated 2026-12-15: size, sample and fragment-table allocation guards and malformed MP4 box checks. The original vendor copies remain byte-for-byte unchanged. Existing Android service and queue remain adapters. All changes under applicable GPL terms; no full distribution audit yet.

## Verified timing adaptation

Runtime Mp4FromDashWriter.java changed at 16c464b209229d707ea10332723301fbd411935d: accumulates actual positive decode durations, writes bounded run-length stts and mdhd duration in media timescale, preserving upstream original source in this directory. CI 49514803797 successfully compiled Android, passed download tests, generated synthetic split MP4, M4A and WebM, verified stream types and duration and decoded with FFmpeg. Durations 4.021333, 4.021333 and 4.022 seconds respectively. No network/device test or complete distribution audit yet. Original upstream service/manager are reference; adapted workers and existing CineTor service/queue run the download path.

## Download recovery audit · 15 December 2026

The upstream snapshot and blob manifest above remain unchanged. The Android source set contains local GPL adaptations. CineTorDownloadMission now claims groups of adjacent missing blocks while preserving individual durable indices. Kotlin owns the conditional requests, streaming tail, private checkpoint proofs and recovery. Mp4FromDashWriter in the app writes both final CTTS values and uses the earliest video presentation time when an edit list is absent. See [audit and packet verification](../../../docs/DOWNLOAD_AUDIT.md). Include the modified app sources and original attribution with any future distribution.
