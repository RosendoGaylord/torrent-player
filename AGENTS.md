# CineTor (webtor.app) — Agent instructions

## Start every new development session here

This repository is the durable project memory. Before modifying anything, read:

1. [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md) — current state and next action.
2. [ROADMAP.md](ROADMAP.md) — milestones, owner choices and skipped work.
3. [KNOWN_ISSUES.md](KNOWN_ISSUES.md) — blockers and outstanding tests.
4. [CHANGELOG.md](CHANGELOG.md) — implementation and release history.

Reconcile those files with the actual default branch, versionCode, commit history, CI runs and artifacts. Old chats and docs may be stale. Do not guess missing project context, claim access that is unavailable, or confuse a pushed commit with a successful build or device test.

## CineTor owner requirements

- CineTor is an Android-first fork. Kotlin/Compose UI, native Rust torrent engine, mpv/FFmpeg torrent player, and separately isolated NewPipe/Media3 online-media development.
- **UI is accepted and complete.** Preserve the Liquid Glass interface, purple/blue/white identity and adaptive dark/light design. Before any visible UI/UX change, including a regression fix that changes appearance or interaction, explain the proposed change briefly and obtain the owner's explicit permission. Do not implement it before approval.
- **Stability and backward compatibility first.** Preserve existing library data, settings, torrent playback, Direct Play, signing and updater behavior.
- Skip further CPU/thermal optimization, advanced decoding changes and download manager upgrades unless the owner explicitly reopens them. Existing implementations must keep working.
- Classic v144 is the torrent-only baseline. Preserve its tag and signed release asset; never retag or overwrite it for Full.
- Full v145+ is separate online-media development. Keep failures in the online path isolated from the torrent engine/player.
- v145 and v146 CI succeeded and owner has reported playback. v147–148 are the explicitly approved Online Player redesign and video-first portrait refinement only. Isolated backend preparation may run before v148 owner device acceptance; after acceptance and reconciliation, follow [ONLINE_QUEUE_PLAN.md](docs/ONLINE_QUEUE_PLAN.md) for Queue & Up Next / Playlist management (provisionally v149–150). Review new visible UI with owner before implementation. Verified extractor updates are deferred (provisionally v151). Use pinned extractor dependencies and a reviewed, tested, signed APK update pipeline. No remote executable JAR/DEX loading.
- Never silently change application ID, signing keys, dependency security checks or release compatibility. Never commit tokens, secrets, private logs or credentials.
- Make the smallest justified changes. Do not add unrelated features. Publish releases only with owner approval and verified assets.

## Owner communication and delegated autonomy

- The owner does not want routine technical explanations of bugs, root causes, error logs or implementation fixes. By default, report only concise outcome/status, build/signing verification and any action genuinely needed from the owner. Ask whether the owner wants technical details; provide them only if the owner says yes or explicitly asks for them.
- Keep complete technical diagnostics in KNOWN_ISSUES.md, DEVELOPMENT_STATUS.md and CHANGELOG.md as appropriate, even when not presenting them in chat.
- The owner delegates routine non-UI engineering decisions, fixes, refactoring, tests and stability improvements within the agreed roadmap. Proceed independently without asking for approval on every technical change. Preserve existing owner restrictions (skipped milestones, release approval, signing/application identity, Classic baseline, security and backward compatibility).
- If a proposed UI change needs approval, ask first; do not bundle it silently into an otherwise authorized technical fix. Communicate material unresolved blockers, risks and required user actions concisely without unnecessary technical details.

## Mandatory pre-build compatibility review

Before introducing or upgrading an external library, or pushing a fix that triggers a full build:

- Inspect the exact pinned upstream tag, release notes, breaking changes, upstream app integration, dependency manifests and relevant known issues. Do not assume latest means compatible.
- Compare Android min/target/compile SDK, Java/Kotlin/Gradle/AGP, desugaring, transitive dependency resolution, repository availability, native ABIs, packaging and R8/ProGuard requirements. Check the actual upstream APIs against local call sites.
- Review license compatibility, required notices and corresponding source/distribution obligations before publishing an APK. In particular NewPipeExtractor is GPL-3.0-or-later; Classic's existing MIT/MPL notices alone do not establish compliance for Full.
- Review the entire relevant change and potential regressions, not just the first failing line. Run targeted checks (dependency resolution, compilation, unit tests, release shrinking and device smoke tests as available) before triggering an expensive signed build. Do not claim tests were run if the environment cannot run them. Use CI for checks that cannot run locally and record limitations.
- Do not blindly retry a failed build or suppress errors globally; establish the concrete diagnostic and check related failure modes. Keep existing features and UI unchanged unless the owner expressly approves UI changes.
- Record the compatibility findings, tests, unresolved risks and build outcome in the handoff documents. A successful CI build alone is not proof of runtime compatibility or release readiness.

## Workflow and verification

- Inspect the relevant files and existing tests first, respect current branch state, preserve unrelated changes, and avoid concurrent writes or force pushes.
- For app changes, record the versionCode, exact commit, build and signing results, relevant artifact, and any device-test results. For docs-only changes, do not bump app version or claim a new APK.
- Keep the repository's existing build scripts, pinned dependencies and CI conventions. Check any inherited instructions against the CineTor fork before running a release script; do not accidentally publish to upstream.
- Use the actual build logs to diagnose failures. Do not bypass checks simply to make CI green. Separate a hypothesis from a verified cause and a CI success from device validation.
- If available, run relevant unit tests and regression tests; verify signing and upgrade compatibility. If device/terminal access is absent, report exactly what remains untested.
- Before ending a development session, update DEVELOPMENT_STATUS.md, and update ROADMAP.md, CHANGELOG.md and KNOWN_ISSUES.md when relevant. Record owner decisions, blockers and next concrete steps, so a new conversation can continue without the prior transcript.
- Keep this file up to date when the owner explicitly changes standing development rules.

## Inherited upstream developer instructions

The following existing operational notes are retained for reference. Local paths/worktrees may not exist in connector-only sessions; do not claim to have checked them if inaccessible. Confirm fork-specific release policy and target before executing upstream scripts. The owner may authorize a different release schedule.

- **One session, one worktree.** Work on your own branch in your own worktree (Orca makes one). Before committing, run `git worktree list`: if another worktree has your branch checked out, stop and ask the user. To undo committed work, use `git revert`, never reset.
- **Release:** `scripts/ship.sh <x.y.z>` does everything (see `docs/PLAY_STORE.md`, Each later release).
- **Phone build:** `scripts/phone-build.sh <name>` (release key, saved in `artifacts/`, refuses while the player is open). Reinstall an old build with `scripts/install-apk.sh <name>`.
- **GitHub release branch is `karmugilen/rust-engine`** (F-Droid builds from `v*` tags). Owner explicitly allows isolated `cinetor/v149-queue-dev` and `cinetor/v150-playlist-dev` development branches during builds. Do not merge drafts, dispatch signed builds or publish from them before baseline acceptance and review. Existing one-worktree rule still applies when working locally.
- **Before a build, push or release:** read the webtor section of `~/jornalAndLog/MISTAKES.md`. Releases go out weekly on Sundays only.
- **Engine:** Rust, in `engine-rs/` (Android build: `engine-rs/docs/ANDROID_BUILD.md`). Read `docs/DIRECT_PLAY.md` before code that reads the play buffer: most buffered bytes are blocks received but not yet verified.
- **Player logs:** logcat tags `webtor-player` (app) and `webtor-mpv` (mpv warnings and errors).
- **Checks:** `.githooks/pre-commit` compiles the side you staged (Kotlin and/or Rust); enable it once per clone with `git config core.hooksPath .githooks`. Tests are not in the hook yet: 4 fail on this code (`RamCachePolicyTest` x2, `DownloadEntryTest`, Rust `test_cache_shrink_preserves_dirty_download_bytes`).

- Owner priority: complete Queue & Up Next, Playlist management and verified extractor updates before fullscreen polish and unavailable-video investigation. Owner has supplied partial v148 playback screenshots. Do not treat screenshots as a full regression pass. Continue isolated preparation; merge/build only after appropriate integration preflight. Do not introduce YouTube account sign-in or unrelated UI without owner approval.

- v149 integration is now on default branch. Verify exact CI/signing and owner device tests before integrating v150. Active queue uses bounded private JSON snapshot; named playlists retain separate SQLite plan. Do not change fullscreen appearance or investigate login as part of v149.

- Current version allocation supersedes earlier provisional numbers: v150 startup buffering hotfix; v151 playlist management (existing draft branch name unchanged); v152 extractor update; v153 fullscreen polish; v154 playback compatibility. Verify hotfix on owner device before integrating playlist. Preserve exact-position playback; never automatically skip content to recover.

- Superseding version allocation: v151 segmented playback hotfix; v152 Playlist (draft branch unchanged), v153 verified extractor update, v154 fullscreen polish, v155 playback compatibility. Verify startup stall regression on owner device before integrating Playlist. Never claim root cause proven by screenshots or CI.

- Latest explicit owner priority overrides earlier allocations: v152 cinematic fullscreen UI is approved; v153 playlist, v154 extractor update, v155 compatibility. Keep all unrelated UI and v151 playback implementation intact.

## v152 — owner-approved cinematic fullscreen UI (2026-12-14)

Owner explicitly changed priority: fullscreen polish before playlists; approved transparent gradient controls, previous/next and ±10s/play, compact timeline, safe drawing insets, More/Quick Queue, Fit → Fill → Zoom cycle on fullscreen button without popup, center video swipe up to enter and down to exit, separate left/right brightness/volume and horizontal seek, screen lock and 3s auto-hide. Portrait watch-page layout remains intact; portrait Fit tile retains its existing menu, and gesture hint is updated. Screen lock is an in-player interaction lock (not an OS kiosk); visible unlock button and system Back unlock, with autoplay remaining active. Queue menu selects existing upcoming items and controls autoplay/shuffle/repeat; does not add named playlists. Existing player and orientation callbacks used, no new Media3 source or queue backend code. Existing portrait double tap and side seek gestures retained. Fullscreen gesture requires clearly vertical displacement of at least 48dp after drag recognition; controls remain separately clickable. No new dependencies. Only four app files changed: OnlinePlayerScreen, OnlineFullscreenGestures, its unit test, and versionCode 152. Exact policy blob c869ea7c9ea1aed3c671c41a75285523b49fefab matched local git hash, compiled with kotlinc and executed 16 standalone checks successfully. Full Compose compilation, signing and real-device touch/rotation/cutout/lock/queue/playback tests pending. App commit [b342294](https://github.com/RosendoGaylord/torrent-player/commit/b342294644ced713c18e54f5d88a18969abe4e6c); [CI #55](https://github.com/RosendoGaylord/torrent-player/actions/runs/49297286116) in_progress. Preserve v151 segmented playback and signing. Next milestones provisionally v153 Advanced Playlist System (existing draft branch stays separate), v154 verified extractor update, v155 playback compatibility. No public release approval.

- Latest owner priority overrides earlier allocations: v153 adaptive online player light/dark and Torrent-style fullscreen approved; v154 playlist, v155 extractor update, v156 compatibility. Preserve v151 playback path and existing torrent UI.

## v153 — adaptive online player and unified cinema UI (2026-12-14)

Owner reports v152 completed and prefers existing Torrent Player fullscreen appearance, and supplies screenshots showing the rest of the app in light mode while Online Player stays dark. Owner explicitly approved fixing both together before playlist integration. Confirmed OnlinePlaybackActivity previously hardcoded dark=true; now observes state.darkTheme via the existing session UI flow, retaining Liquid Glass theme and its configuration. OnlinePlayerScreen has an adaptive palette for page background, glass panels, tiles, labels, icons, queue, and portrait seek bar; dialogs inherit the active Material scheme. Fullscreen uses theme-independent white foreground, plain side controls, a translucent black play/pause circle, slim top/bottom gradients, quality/audio/queue controls above (audio/queue in More on narrow widths), Fit cycle and exit at bottom right, white seek bar and actual buffered-ahead time. Speed remains available in More options. Explicitly restore light/dark system-bar appearance on fullscreen exit; keep cinema bars black. Retain v152 screen lock, auto-hide, swipe directions, previous/next, queue and all playback callbacks. No new dependencies or torrent player modifications. Only three app files changed; OnlinePlaybackActivity changes confined to imports/theme/system bar setup, all playback functions from transition onward compared byte-for-byte unchanged. Reviewed both existing Liquid Glass schemes and Torrent Player overlay reference; numerical contrast audit of 36 selected foreground/background color pairs passed 4.5:1 (minimum light 4.91, dark 5.18). This is a static palette calculation, not a rendered UI/accessibility or Kotlin compilation test. Android CI and real-device checks pending. App commit [50c07d4](https://github.com/RosendoGaylord/torrent-player/commit/50c07d4409fbc32ea39c96859bcd26d9195145ad); [CI #56](https://github.com/RosendoGaylord/torrent-player/actions/runs/49306302176) in_progress. Owner should verify both themes, dialogs and status bar, portrait/fullscreen transitions, gestures, controls, queue and uninterrupted playback. Next milestones provisional v154 Advanced Playlist System, v155 verified extractor update, v156 playback compatibility. Existing playlist draft branch remains unchanged. Public release not authorized.
