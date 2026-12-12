# Arc Download Manager

Advanced native Android download manager with an integrated browser, a multi-segment download
engine, and session-aware (cookie-preserving) downloads. Built with Kotlin, Jetpack Compose and
Material Design 3.

[![CI](https://github.com/SecretArrow/Arc-Download-Manager/actions/workflows/ci.yml/badge.svg)](https://github.com/SecretArrow/Arc-Download-Manager/actions/workflows/ci.yml)
[![E2E](https://github.com/SecretArrow/Arc-Download-Manager/actions/workflows/e2e.yml/badge.svg)](https://github.com/SecretArrow/Arc-Download-Manager/actions/workflows/e2e.yml)
[![Auto fix](https://github.com/SecretArrow/Arc-Download-Manager/actions/workflows/autofix.yml/badge.svg)](https://github.com/SecretArrow/Arc-Download-Manager/actions/workflows/autofix.yml)
[![Release](https://github.com/SecretArrow/Arc-Download-Manager/actions/workflows/release.yml/badge.svg)](https://github.com/SecretArrow/Arc-Download-Manager/releases)
[![Latest release](https://img.shields.io/github/v/release/SecretArrow/Arc-Download-Manager?include_prereleases&label=APK)](https://github.com/SecretArrow/Arc-Download-Manager/releases/latest)

<p align="center">
  <img src="store/feature-graphic.png" alt="Arc Download Manager" width="640" />
</p>

## Features

### All internet protocols
Arc downloads over **HTTPS, HTTP, FTP, FTPS, SFTP, magnet (BitTorrent)** and `content://` URIs:

| Protocol | Transport | Highlights |
|----------|-----------|------------|
| HTTPS / HTTP | OkHttp | HTTP/2 on TLS, up to 16 parallel range segments, redirect chains, signed-CDN refresh, cookie scoping |
| FTP | Apache Commons Net | Passive mode, binary transfer, `REST`-based resume, anonymous or `ftp://user:pass@host` credentials |
| FTPS (explicit TLS) | Apache Commons Net | `AUTH TLS` + encrypted data channel (`PROT P`), self-signed home/NAS servers accepted |
| SFTP | JSch (mwiede fork) | Modern SSH key exchange (works with current OpenSSH), `user:pass@host` credentials, resume via local offset skip |
| Magnet (BitTorrent) | jlibtorrent (libtorrent 2.0) | DHT + tracker peer discovery, v1 & hybrid v1/v2 magnets, live peers/seeds in the detail screen |
| content:// | ContentResolver | Copies any local content-provider document into your library |

**BitTorrent notes:** magnet tasks run on a native libtorrent 2.0 session (arm64-v8a,
armeabi-v7a and x86_64 are bundled; that is what grows the APK to ~40 MB).
Files are assembled per-task, then promoted into `Downloads/Arc/` (single file) or
`Downloads/Arc/<torrent name>/` (multi-file). Seeding is disabled by design: the torrent is
paused the moment its payload completes. If no peers answer the magnet, the task fails after a
3-minute metadata window with an actionable message. Other niche schemes (ed2k, rtmp ...) still
fail fast with a clear "protocol not supported" message. The Add-download sheet shows a live
protocol badge for the URL you type, and private-server links (FTP/FTPS/SFTP) accept credentials
inline (`sftp://user:pass@host/path`).

### Download engine
- Persistent state machine: Queued → Connecting → Downloading → Merging → Verifying → Completed
  (plus Paused, Failed, Canceled, Waiting-for-network, Waiting-for-storage, Auth-required).
- **Multi-segment downloads**: large files are split into up to 16 parallel byte-range connections
  and merged into one verified file. Auto mode picks the best count based on server support.
- **Live progress everywhere**: multi-segment byte counts are aggregated into the task row on a
  500 ms cadence, so the list, detail screen, hero card, notification and widget all update in
  real time — live per-task speed, smoothed ETA and total throughput included.
- **Reliable pause/resume** backed by Room — survives process death, network loss and app restarts.
- **Configurable auto-retry (v2.1)**: recoverable failures are retried automatically with a 30 s
  cool-down between attempts (switch in Settings, on by default; attempt count 0–20, default 5).
  Only when every attempt is exhausted is the task marked Failed — permanent errors (auth,
  page links, unsupported protocols) still fail fast. Sign-in-required tasks are never retried
  blindly.
- **Auto-recovery on reconnect (v3.0)**: when the internet comes back, offline-parked tasks wake
  and resume by themselves — even if Android killed the app while it waited (a WorkManager
  worker with a connectivity constraint relaunches the engine). With auto-resume switched off,
  network-lost tasks pause instead and carry the reason in the UI. Metered detection now uses
  the platform's billing-aware flag, so the cellular speed limit applies on metered Wi-Fi
  hotspots too.
- **Robust starts**: connectivity is re-read live on every scheduler tick (and relaxed to the
  INTERNET capability instead of Android's lagging VALIDATED flag), so newly added tasks start
  immediately — no more stranded "waiting for network" until you toggle Wi-Fi.
- **Works on any network (v2.2)**: cellular included. When the default route is missing or
  stale (a real quirk on some ROMs mid Wi-Fi↔data handoff), connectivity now falls back to
  scanning every known network — downloads no longer appear "Wi-Fi only" while the Wi-Fi-only
  switch is off. Tasks genuinely held by the Wi-Fi-only switch now say "Waiting for Wi-Fi"
  instead of the misleading "Waiting for network".
- **Share & paste (v2.3)**: "Share to Arc" from any app's share sheet plus a Paste & download
  quick action on Home; per-task User-Agent presets (Desktop/Android/iPhone/custom).
- **Dependable notifications, no duplicates (v3.0)**: completion/failure alerts are derived from
  real status transitions (never replayed from history), auto-dismiss when a task is deleted,
  retried or resolved, and both alert types have their own Settings switch. The live progress
  notification updates at most once per second, stays truthful while tasks merge/verify
  ("Finishing…" instead of a fake "0 B/s"), and notification permission is asked for exactly
  once — with a repair banner in Settings that deep-links to the system toggle.
- **Filename collisions, one honest policy (v2.8)**: the Settings radio governs every collision —
  **Rename** (default) never destroys anything and silently saves "name (1).ext"; **Replace**
  overwrites the old artifact only after the new download actually finishes; **Skip** ignores
  re-added URLs and asks per task when a finished name is taken (conflict dialog: overwrite /
  save a fresh copy / move the old file aside).
- **Encrypted Vault (v2.5)**: a private safe for your files — AES-256-GCM encryption before
  anything touches disk, invisible to the gallery and other apps. Password/PIN with a one-time
  recovery key (no escrow — lose both and the data is gone), optional biometric unlock, auto-lock
  on background/idle, brute-force throttling, "Save to Vault" on finished downloads and files,
  open/export/delete/rename with search & sort, and password change without re-encrypting files.
- **HLS / m3u8 downloads (v2.4 upgrade)**: best-variant selection, 3-way parallel segment
  download, transparent **AES-128 decryption** (IV attribute or sequence-derived), per-segment
  resume, fMP4 (EXT-X-MAP) support and ordered merge into a playable `.ts`/`.mp4`. Live
  playlists are rejected honestly ("Arc can only download finished streams").
- **Torrent file selection (v2.3)**: list a magnet's files once metadata arrives and
  include/exclude each one via priorities.
- **Browser media capture (v2.3)**: detected page media (video/audio/direct links) appears
  as a badge; one tap adds it as a session-aware download.
- **Update checker (v2.3)**: compares GitHub Releases with the installed version and links
  straight to the release page; task-list export/import (JSON) for device migration.
- **In-app update download (v2.6)**: the update banner can enqueue the latest signed APK
  directly into Arc's own download queue (permanent "latest" URL, correct installer MIME) —
  install it right from the Files screen or the notification.
- **Per-ABI APK releases (v2.6)**: every release ships `arm64-v8a`, `armeabi-v7a`, `x86_64`,
  `x86` and `universal` APKs — pick the one matching your phone (arm64-v8a for most phones
  since 2016) for a much smaller download; each asset's SHA-256 is published in the release
  notes.
- **Security & network (v2.3)**: optional biometric App lock (auto-relock after 30 s in
  background), per-network speed limits (separate mobile-data cap), and a full Statistics
  screen (7-day chart, top hosts, all-time totals).
- **Scheduled downloads (v2.4)**: restrict automatic starts to a time window — e.g. 22:00-06:00
  overnight on an unmetered line. Tasks held outside the window show "Waiting for schedule" and
  wake within seconds of the window opening (midnight-wrapping windows supported).
- **25 languages (v2.4)**: English, Indonesian, Spanish, Portuguese, French, Italian, German,
  Dutch, Polish, Russian, Ukrainian, Simplified & Traditional Chinese, Japanese, Korean,
  Vietnamese, Thai, Turkish, Malay, Arabic, Hindi, Bengali, Urdu, Tamil and Persian — with full
  right-to-left support for Arabic, Urdu and Persian.
- Automatic retry with exponential backoff + jitter, `Retry-After` awareness and adaptive
  parallelism when servers rate-limit (HTTP 429/503).
- **Large-file safe**: the whole pipeline is streaming — bounded 128 KiB network buffers, a
  streamed multi-part merge with a 512 KiB copy buffer, and streaming SHA-256 — with 64-bit byte
  math everywhere, so files of any size (multi-GB) never load into RAM and never crash from OOM.
- **Storage safety**: pre-flight free-space check (2× file-size headroom for staging + final copy),
  live free-space monitoring that auto-pauses into a "waiting for storage" state, part files
  deleted immediately after merge, and orphaned temp cleanup on boot.
- Range/ETag validation: resumed downloads verify `Content-Range` and use `If-Range`, so a changed
  file is detected and restarted instead of corrupted.
- SHA-256 checksum verification (user-supplied or computed after completion).
- Real bytes-based progress, live speed and ETA, throttled DB writes to save battery.
- **Signed CDN links handled end-to-end** (e.g. GitHub release assets): the redirect chain is
  re-resolved automatically when the signed link expires mid-download; session cookies are never
  forwarded to the cross-host asset CDN; pasting a release *page* URL fails fast with a clear
  message instead of saving a junk HTML file; pasted URLs tolerate stray spaces/unicode.

### Background execution
- Foreground service (`dataSync`) with aggregate progress notification and Pause all / Resume all /
  Cancel all actions.
- Boot receiver + WorkManager recovery worker reconcile temp segment files with the database.
- Handles Doze, battery restrictions and Android 13+ notification permission.
- **Android 15+ 6-hour dataSync quota handled end-to-end**: the service implements
  `Service.onTimeout()` (pauses the queue, notifies, stops within the deadline), every
  foreground-service start is guarded against `ForegroundServiceStartNotAllowedException`,
  downloads paused by the timeout auto-resume when the app is next opened (the platform resets
  the timer on foreground), and Quick Settings / widget resume actions degrade gracefully
  while the budget is exhausted.

### Integrated browser
- Full WebView browser: address bar, tabs, bookmarks, history, desktop-site toggle, private mode,
  share/copy link, long-press link menu, clear browsing data.
- **Session-aware downloads**: cookies are captured from `CookieManager` per-origin and forwarded
  only to the same host — never across cross-origin redirects or scheme downgrades — so login-
  protected files download exactly as they would in the browser.
- 401/403 responses surface a "Sign-in required" state instead of silently corrupting files.

### Files & UI
- **Modern Material 3 redesign (v2.0)**: brand-gradient hero card with glass stat chips and
  decorative depth, gradient progress bars on every download row, a premium About card with
  developer credit, icon-led settings sections, smooth tab transitions, a tighter editorial
  type scale, dynamic color, a **System/Light/Dark theme switch** whose status-bar styling
  follows the chosen mode (v3.0), a three-way **Detailed / Compact / Minimal list
  density** for the downloads list (v3.1 — minimal rows are single-line with a thin progress
  bar; the choice is shared between Home and Settings), and an adaptive layout (NavigationBar
  on phones, NavigationRail on tablets).
- **Full task management (v3.1)**: the Edit-task sheet edits the filename, the per-task
  **Wi-Fi policy (Auto / Wi-Fi only / Any network)**, the parallel-connection count and the
  queue priority — all applicable **while the task is running** (a running task parks itself
  in "Waiting for Wi-Fi" the moment its policy is violated, and wakes when the network
  matches again). URL edits stay available for paused/failed tasks (validated per protocol;
  URL changes discard partial progress safely). A manually renamed task never gets its name
  reverted by a server's Content-Disposition. Delete tasks with an optional "also delete the
  downloaded file" step, and **archive** finished or paused tasks out of the queue.
- **Bulk actions**: long-press to enter selection mode, then select-all, archive/restore and
  delete (with optional file cleanup) in one go, plus one-tap "Clear finished".
- **Search, filters and sorting**: instant search over filenames and URLs, status filter chips
  (All / Running / Done / Failed / Archive) with live counts, and sorting by date, name or size.
- **True edge-to-edge**: content is inset exactly once against the Android status bar (top) and
  the gesture-navigation bar (bottom) on every screen — nothing collides with system UI, and
  input screens (browser address bar, add-download sheet) lift above the keyboard via IME insets.
- Per-category accent colors — images, video, audio, documents, archives and apps each get a
  distinct icon + hue in the download list and file library (color always paired with an icon).
- Branded launcher experience: the **“Arc Orbit” mark (v3.0)** — a bold ring with a download
  arrow — ships as an adaptive icon with a **monochrome (themed) layer** for Android 13+
  Material You and a matching splash on Android 12+. **Six icon styles (v3.1)** — Orbit,
  Nebula, Ocean, Sunset, Emerald and Graphite — are switchable live from Settings via
  activity-alias switching, with real previews in the picker.
- **One consistent icon language (v3.0)**: icon-only actions and menus use the outlined set,
  labeled buttons use the filled set, and the notification/widget actions carry custom marks
  that match — no more mixed filled/outlined styles on the same screen.
- **Home-screen widget** with live queue status and pause/resume/add quick controls.
- **Quick Settings tile** to pause or resume all downloads from the notification shade.
- File library with categories (images, video, audio, documents, archives, apps), search,
  open/share/rename/delete.
- **Unified, honest file opening (v3.0)**: every Open/Share path (detail screen, file library,
  vault, browser links) shares one intent builder with the extension-derived MIME chain — and
  tells you when no app can handle the file instead of silently doing nothing.
- Files land in `Downloads/Arc` (MediaStore on Android 10+, legacy storage before that) or any
  SAF folder the user picks.
- Duplicate detection with Skip / New copy / Replace choices.

## Screenshots

Captured automatically by the E2E pipeline (instrumented test on an API 30 emulator pulls them
from the device and commits them back to this repository on every green run).

| Home | Browser |
|---|---|
| ![Home](screenshots/home.png) | ![Browser](screenshots/browser.png) |

| Files | Settings |
|---|---|
| ![Files](screenshots/files.png) | ![Settings](screenshots/settings.png) |

## Tech stack

| Layer | Choice |
|---|---|
| Language | Kotlin 2.0, coroutines, Flow |
| UI | Jetpack Compose + Material 3 |
| Architecture | MVVM + clean data/domain/engine separation |
| DI | Hilt |
| Persistence | Room + DataStore |
| Networking | OkHttp (manual redirect handling, range requests) |
| Background | Foreground Service + WorkManager |
| Testing | JUnit, MockWebServer, Compose UI tests, Hilt instrumentation |

## CI/CD

| Workflow | Purpose |
|---|---|
| `ci.yml` | Secret scan → assembleDebug → unit tests → Android lint → ktlint → **auto-release on main** |
| `e2e.yml` | Instrumented tests on an API 30 emulator (KVM accelerated) |
| `autofix.yml` | Runs `ktlintFormat` and commits fixes back to `main` automatically |
| `release.yml` | Builds a **signed release APK** and publishes a GitHub Release when the version bumps |

**Auto-release flow:** bump `versionName` in `app/build.gradle.kts`, push to `main`; when CI is
green, a signed APK is attached to a `v<version>` GitHub release automatically. Manual runs via
`workflow_dispatch` or by pushing a `v*` tag.

Signing: the release keystore is stored as the `ARC_KEYSTORE_B64` Actions secret and decoded at
build time — it is never committed.

## Play Store assets

`store/` contains Play-ready art generated by `tools/gen_play_assets.py` (pure Pillow):

- `icon-512.png` — 512×512 full-bleed listing icon.
- `feature-graphic.png` — 1024×500 feature banner (also used as the README hero).

Regenerate after branding changes with:

```bash
python3 tools/gen_play_assets.py
```

## Building locally

```bash
./gradlew :app:assembleDebug      # debug APK
./gradlew :app:testDebugUnitTest  # JVM unit tests
./gradlew :app:ktlintFormat       # auto-format
```

Requirements: JDK 17, Android SDK 35.

## Known platform limitations

- Starting a `dataSync` foreground service directly from `BOOT_COMPLETED` is restricted by
  Android; interrupted downloads are requeued on boot and resume when the app is opened.
- **Android 15+ stops `dataSync` foreground services after 6 hours of runtime in any 24-hour
  window** (shared by all of an app's dataSync services; the budget only resets when the app is
  brought to the foreground). When the budget runs out Arc pauses the queue, posts a
  "Downloads paused" notification, and resumes automatically the next time you open the app —
  resuming from a widget or Quick Settings tile while the budget is exhausted asks you to open
  the app instead of failing silently. See the official
  [foreground service timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout)
  documentation. To verify the behavior on a device:

  ```bash
  adb shell am compat enable FGS_INTRODUCE_TIME_LIMITS com.arc.downloadmanager
  adb shell device_config put activity_manager data_sync_fgs_timeout_duration 60000  # 1 min for testing
  ```
- WebView `blob:` URLs and POST-based one-time-token flows cannot be replayed by a plain HTTP
  client; use the long-press "Download linked file" action after the page resolves the real URL.
- Private browsing mode isolates history recording and clears session cookies on exit; full
  per-tab cookie isolation would require a separate WebView data directory (Android 9+ API
  constraints apply).

## License

All rights reserved by the repository owner.
