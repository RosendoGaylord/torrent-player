# CineTor — Online Playlist, Queue and Up Next implementation plan

Prepared 2026-12-14. **Design only; no application changes authorized by this planning task.** Begin implementation after v148 is signed and owner device testing confirms the watch-page baseline. Review proposed new UI with owner before implementing; existing approval applies to the video-first player direction, not unrelated screens. Version allocations below are provisional.

## 1. Evidence and baseline

CineTor baseline: v148, application ID webtor.app, Media3 1.6.1, NewPipeExtractor v0.27.1. Reviewed actual source on branch karmugilen/rust-engine at e39ce80e8aafb606d2db282e357999871c0ddea5.

- NewPipeMediaProvider.kt exposes first-page search and single-stream resolve only. StreamInfo is already obtained once in resolve; retain bounded related item metadata from that object, not a second extraction solely for suggestions. Existing mutex serializes extractor access; blocking I/O runs on Dispatchers.IO. Keep this safety boundary.
- OnlineMediaPolicy.kt defines stable DTOs OnlineResult, OnlineTrack, OnlineCandidate and OnlineResolved; current queue in OnlinePlaybackActivity is a list of *alternative sources for one video*, NOT a playlist queue. Preserve and rename internally when implementing to avoid mixing responsibilities.
- OnlineMediaActivity.kt passes one page and maxHeight through Intent; results are capped at 80 and not paginated. Need a bounded queue session ID launch path with compatibility for existing individual links. Do not serialize large lists or CDN URLs into Intents.
- OnlinePlaybackActivity.kt uses one foreground player, generation guards, refresh-once and candidate fallback. STATE_ENDED currently has no next-item transition. onStop releases player and cancels resolution; saved state stores current position and controls but not a playlist identity. Preserve foreground-only behavior; background playback/notification/PiP are not part of this milestone.
- Gradle has no Room dependency; Android platform SQLite or small bounded AtomicFile JSON are options. Prefer platform SQLiteOpenHelper for transactional durable playlists, ordered entries and history without new libraries. Use existing coroutines and StateFlow; no server required.
- CineArtwork.kt caches bitmap artwork; ThumbnailRepository.kt serves local torrent frame previews. Keep torrent thumbnail path unchanged. Inspect CineArtwork exact HTTP/size/redirect policy before reuse; use a separate bounded online-artwork adapter if incompatible. AppDns.onlineClient() remains the network path.

## 2. Exact pinned upstream API audit

Source: [NewPipeExtractor v0.27.1](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.1). Static inspection, not live extraction testing.

| Capability | Evidence / proposed adapter |
| --- | --- |
| Playlist first page | [PlaylistInfo.java](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/playlist/PlaylistInfo.java): getInfo(service,url), relatedItems, nextPage, name, streamCount, thumbnails, uploaderName |
| Playlist pagination | PlaylistInfo.getMoreItems(service,url,page), [ListInfo](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/ListInfo.java), [ListExtractor](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/ListExtractor.java) InfoItemsPage.getItems/getNextPage/hasNextPage |
| Recommendations | [StreamInfo](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/stream/StreamInfo.java) getRelatedItems(): List<InfoItem>; filter StreamInfoItem only for playable suggestions, optionally show related albums as separate containers later |
| Item metadata | [InfoItem](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/InfoItem.java), [StreamInfoItem](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/stream/StreamInfoItem.java), [Image](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/Image.java): URL, serviceId, title, duration, uploader, thumbnail sizes/URL |
| Search pagination | [SearchInfo](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/search/SearchInfo.java) getMoreItems(service,queryHandler,page); optional follow-up, not needed for first queue build |
| URL classification | [StreamingService](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/StreamingService.java) getLinkTypeByUrl checks STREAM before CHANNEL before PLAYLIST. Explicit YouTube watch?v=...&list=... is ambiguous: preserve single-video default, offer explicit playlist import based on validated list ID. Never treat channel URLs as stream. |
| YouTube | [Playlist extractor](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/YoutubePlaylistExtractor.java) first page + continuation; [stream extractor](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/YoutubeStreamExtractor.java) related stream items, may return null for age-limited content |
| SoundCloud | [Playlist extractor](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/services/soundcloud/extractors/SoundcloudPlaylistExtractor.java) playlist pagination; [stream extractor](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/services/soundcloud/extractors/SoundcloudStreamExtractor.java) related tracks |
| Bandcamp | [Playlist extractor](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/services/bandcamp/extractors/BandcampPlaylistExtractor.java) album items, paid content can fail; [stream extractor](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/services/bandcamp/extractors/BandcampStreamExtractor.java) related albums (PlaylistInfoItemsCollector), not direct related tracks |
| media.ccc.de | [MediaCCCService](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.1/extractor/src/main/java/org/schabi/newpipe/extractor/services/media_ccc/MediaCCCService.java) returns null playlist factory/extractor; inspected stream extractor has no related-item override. Custom local queues of individual playable items still possible. |

No official API key or paid recommendation service required for these existing extractor capabilities. Respect access restrictions, rate limits, unavailable/private/paid items; never attempt to bypass them. Provider behavior may change. Validate each service with permitted public media.

## 3. Architecture and data contracts

UI -> OnlineQueueController (single serialized event reducer, StateFlow) -> OnlineMediaProvider adapter (pinned extractor, IO) -> existing OnlinePlaybackActivity source-resolution/retry layer -> single Media3 player.
Separate OnlinePlaylistStore for durable data; no linkage to torrent library/Rust engine.

Proposed source files (not yet created):
- OnlineQueuePolicy.kt: pure Kotlin reducer / next-item selection / repeat / shuffle / dedupe.
- OnlineQueueController.kt: session generation, asynchronous work, play events, bounded pagination, current entry and recommendation state.
- OnlinePlaylistStore.kt: SQLiteOpenHelper and repository interface; tests with fake repository and Android DB.
- Extend OnlineMediaPolicy.kt: OnlineMediaRef(service, canonicalPage, providerId, title, uploader, durationSeconds, optional HTTPS thumbnail, mediaKind); OnlinePlaylistPage(id,title,items,estimatedCount,hasMore), link classification and capability.
- Extend NewPipeMediaProvider.kt: loadPlaylist, loadMorePlaylist, classify, mapStreamItem; capture related results in OnlineResolved. No extractor objects or continuation tokens cross adapter boundary. Opaque app-owned cursor handle scoped to service/playlist/generation, bounded in-memory Page registry, expire on session end; after process death re-fetch first page, not serialized upstream Page.
- Extend OnlinePlaybackActivity.kt / OnlineMediaActivity.kt only for queue launch, entry transition, restoration and explicit playlist browsing. Existing signed updater and Torrent Player untouched.

## 4. Persistent storage design

App-private DB online_media.db, schemaVersion 1. Tables:
- media_ref(media_key PK, service, canonical_page, title, uploader, duration_seconds nullable, thumbnail nullable, kind, updated_at).
- playlist(playlist_id PK, name, source_kind LOCAL/IMPORTED, source_page nullable, created_at, modified_at).
- playlist_entry(entry_id PK, playlist_id FK ON DELETE CASCADE, media_key FK, sort_order); index(playlist_id,sort_order), transactional reorder. Separate entry IDs permit intentional repeats in imported/manual playlists; do not dedupe those.
- queue_session(session_id PK, current_entry_id, repeat_mode, shuffle_seed/order, autoplay_enabled, updated_at); queue_entry(session_id, entry_id, media_key, order, origin USER/PLAYLIST/RELATED). Persist bounded active explicit queue and current position; transient recommendations can be refetched.
- playback_history(media_key PK, position_ms, duration_ms, last_played_at, completed) only if history enabled; provide clear/delete, cap history (initial 500), never upload history. On-demand position restore only for same media ID; live edge default. User can replay from start.
- Settings for autoplay default OFF, repeat OFF, shuffle OFF. Persist small preferences separately. DB writes on IO with transactions and foreign keys enabled; schema migrations tested, no destructive fallback on update. If storage fails, keep active session usable and report persistence failure.
- Store canonical HTTPS page and metadata only; never CDN URLs, credentials, signed headers or raw extractor objects. Size and text length validation; app-owned stable media key derived from service and canonical provider ID or normalized page, not URL string alone. Thumbnail URL treated as untrusted; no private/local network destination or downgrade, bounded response/decode, no credential forwarding. Review redirects/DNS safety, including loopback/private IPv4/IPv6 and redirect target. No extra permissions.

## 5. Playback state and ordering

Current entry is separate from candidate stream queue. Commands: StartSession, PlayEntry, Enqueue, PlayNext, Move, Remove, Next, Previous, Ended, SetAutoplay, SetRepeat, SetShuffle, PageLoaded, RelatedLoaded, Error, Stop.
- Use deterministic reducer + per-entry playback generation. Only current foreground player and generation may dispatch one Ended transition. Distinguish quality/retry/seek completion from genuine natural end.
- Natural end with autoplay OFF stops, showing next entry. Autoplay ON: repeat-one repeats current; otherwise explicit Play Next priority, remaining manual/active playlist order, repeat-all wraps finite explicit queue, then provider-related if enabled. Explicit Next/Previous works independent of autoplay and repeat-one. Previous uses actual traversal history; if position > 3s restart current first (proposed UX). Shuffle stable seeded order, not random every recomposition. No implicit wrap for related list.
- Related videos: same supported service and appropriate media kind, valid canonical pages, exclude current, recent visited IDs and duplicates, preserve provider rank. Max 20 visible, no fabricated titles or recommendations. Bandcamp album suggestions not auto-converted into streams. If none, show empty state; never silently run an unrelated search.
- On item transition: capture old media position keyed by media ID, invalidate generation, cancel pending requests, clear old track/quality overrides/title/error, reset per-item retry and resume position; carry global preferred cap/speed/fit if appropriate; resolve fresh source. Reuse existing Media3 player where safe or its existing release/rebuild boundary; never two active players or separate persistent CDN playlist. Reset audio track selection to Auto for new item. Preserve same-item position on quality switch/retry. Pause on background; no autoplay in background.
- If candidate fails, preserve existing one refresh and bounded alternate-source attempts. For autoplay failures, skip only explicitly opted-in unavailable item, at most 3 consecutive item failures then stop with Retry/Skip. No infinite retry or rate-limit bypass. Manual selection errors do not silently skip.
- Saved queue restore: validate stable IDs, current entry and position, do not auto-start merely restoring app after process death; no stale asynchronous result may replace current page. Orientation change retains queue/player and UI state.

## 6. Resource limits and pagination

Initial proposals to validate: first page up to 50 rendered/loaded rows; continuation on demand, one outstanding page request, cap remote imported entries at 500 per import (explicit continuation/import-more UX beyond that); active queue max 500; related max 20; thumbnail cache bounded. Preserve upstream order and intentional repeats; detect repeated cursor / no progress with stable page fingerprints and stop. Never eagerly resolve every playlist video or fetch all pages. Large playlists show loaded count vs known total; partial import clearly labeled. Keep all extractor work serialized with existing mutex initially; foreground resolve has priority, no speculative heavy calls. Optional next-item metadata/pre-resolution experiment only after measurement, at most one item, cancel on user action/stop, no media downloading, respect metered data. Existing blocking request timeout/cancellation limitation must be considered: stale results suppressed, no unbounded launch; add cooperative cancellation/OkHttp call cancellation only if tested. No auto retry on CAPTCHA/rate limit.

## 7. UI plan (owner review before implementation)

Keep approved v148 video-first portrait structure. Under working controls add queue/playlist actions, Up Next list with actual thumbnails/title/uploader/duration and Autoplay toggle OFF by default. Current item visibly selected. Play Next / Add to Queue / Save to Playlist, reorder, remove, next/previous, shuffle/repeat. Remote playlist import preview and local playlist management stay inside online feature, not torrent Library without approval. Loading/empty/error/unsupported states, pagination footer, large-text/accessibility labels, dark/light and narrow width. No fake counts, thumbnails or captions; captions are separate milestone. Existing landscape immersive player stays unchanged except approved next/previous affordance. No new UI implemented now.

## 8. Delivery order (provisional)

- Gate 0: v148 signed build and owner acceptance; confirm quality, seek, rotation, pause, existing torrent regression.
- v149: Online Queue + Up Next foundation — single-item/search-result session, manual queue, next/previous, provider related metadata, opt-in autoplay, repeat/shuffle, bounded lifecycle and persistent queue. Review UI before coding. Unit tests and signed build; owner test.
- v150: Playlist management + import — local named lists, reorder/delete/save, YouTube/SoundCloud public playlists, Bandcamp supported albums, pagination, restoration/migration, artwork and error states. Unsupported remote services clearly indicated. Signed build and owner test.
- v151 (provisional): deferred verified extractor update milestone (previously planned v149). Preserve existing pinned APK update approach; no downloaded executable code. Optional improvements only after measured performance and owner approval.

## 9. Test and release gates

Pure Kotlin tests: queue order and Play Next priority, autoplay off, repeat one/all, shuffle seed, intentional duplicates vs related dedupe, previous history, empty/deleted current, repeated cursor, stale events and one Ended transition, bounded failure chain, URL validation and per-media resume. Fake provider tests for pagination, cancellation/generation, partial errors/rate limit, service capabilities, unsupported related items, and no eager resolve. DB tests for transaction/reorder/delete, migration, process death, corruption handling, large list limits and preserved user data.
Device matrix: single link vs playlist, search-result queue, next/previous during buffering, autoplay on/off, repeated end callback, quality changes during transition, live/unavailable/private content, offline/metered and network recovery, rotate/back/background/restore, Audio-only and Bandcamp album, large playlists and thumbnails, v148->new signed APK update with torrent data unchanged. Confirm stable memory/network use and no concurrent players.
Before build: review exact pinned APIs and R8 rules, dependency resolution, focused unit tests and source diff. Use existing signed CI workflow, confirm certificate/package/version/artifact. Public Full release remains gated by GPL licensing review and owner approval. Document evidence and remaining device tests.
