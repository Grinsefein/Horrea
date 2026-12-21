# PocketDrive

> **Repository independence:** Horrea is its own git repository. It is not part of a monorepo and must not be merged with Fasti or Instrumenta. Shared backend auth/contract files are vendored byte-identically under `server/src/shared/` (see `AGENTS.md` and `server/README.md`).

A full-stack, self-hosted cloud drive modeled closely after the native **Google Drive Android** experience — combining a **Kotlin + Jetpack Compose (Material 3 Expressive)** mobile client with a high-performance **Node.js 24 LTS + SQLite WAL + Docker** server running natively on **Linux ARM64 (`aarch64`)** and **Linux x64 (`x86_64`)**.

---

## Features

- **Google-Style Account Switcher & Multi-Account Support**:
  - Tap the top-right profile avatar to open the floating **Google Account Switcher** overlay with active account summary, **Manage your Account**, saved account switching, **Local Vault** mode toggle, **Release storage** (safely frees synced offline & temp caches without touching unsynced uploads), and quick access to **Guest Share Viewer** & **Settings**.
  - Strict multi-user isolation on the backend (per-user storage roots, hashed `scrypt` passwords, HMAC-signed Bearer tokens).
- **Categorized Material 3 Expressive Settings**:
  - **Account**: Profile display name editor, saved account switcher, sign out.
  - **Sync, Backup & Access**: Live **Sync status** indicator, **Automatic backup** (`WorkManager` periodic scheduler), **Network usage** (`Wi-Fi only` / `Wi-Fi & mobile data`), and **Read-only mode** (pulls metadata & allows offline downloads/previews while blocking all server writes and hiding upload/edit controls).
  - **Personalization & Quality**: **App language** (`System default`, `English`, `Deutsch`, `Español`, `Français`), **Theme** (`Auto`, `Light`, `Dark`), **Primary & secondary color presets** (including Wallpaper Dynamic on Android 12+), **Haptic feedback** toggle, and **Quality for sharing** (`Original`, `High 2048px`, `Data saver 1280px` image optimization).
  - **Notifications**: Independent notification channels & toggles for **Sync & Backup**, **Sharing & Guest Links**, and **Storage & Quota Alerts** (with Android 13+ runtime `POST_NOTIFICATIONS` permission flow).
  - **Storage & Sharing** and **Server & Administration**: Quota visualization, **Release storage**, **Open shared link as Guest**, **Self-Host Server Hub**, **Sync Queue**, and **Download Server Bundle (ZIP)**.
- **Google Drive Browser, Search, & Interactive Storage Chart**:
  - Bottom Navigation (`Home`, `Starred`, `Shared`, `Files`) on phones and `NavigationRail` on tablets/foldables.
  - Pill search bar with MIME filter chips, grid/list layout toggle, sort menu, multi-select batch toolbar, cycle-safe Move, Rename, Copy, Star, Trash/Restore, and custom Compose `Canvas` donut chart breaking down storage by file category.
- **Resilient Background Sync & Guest Folder Browser**:
  - Room local cache + `sync_ops` queue drained sequentially by `DriveSyncWorker` with a concurrency `Mutex`, 2 MB chunked uploads (> 4 MB), single-part uploads, and stale op recovery.
  - Browse public shared links & entire shared folder trees as a **Guest** (unauthenticated) with in-app previews and one-tap **Save to My Drive**.

---

## Backend Language & Performance Architecture

- **Language & Runtime**: **Node.js 24 LTS + TypeScript** (ESM TypeScript run directly via Node native type stripping on C++ V8 & libuv) — chosen for high-throughput asynchronous I/O, zero-compile multi-arch portability, and tiny container/memory footprint (~35–60 MB RAM idle on Raspberry Pi).
- **Zero-Compile Embedded Database**: Uses Node's built-in **C SQLite (`node:sqlite`)** directly in-process with:
  - `PRAGMA journal_mode = WAL` + `PRAGMA synchronous = NORMAL` for non-blocking concurrent reads alongside writes
  - `PRAGMA cache_size = -16000` (16 MB page cache), `temp_store = MEMORY`, and `busy_timeout = 5000`
  - Precompiled prepared statements & per-user quota caching
  - **No `node-gyp` / native C++ compilation required**, so the exact same code runs reliably out of the box on both **Linux ARM64 (`aarch64`)** and **Linux x64 (`x86_64`)**.
- **Streaming File I/O**: Downloads & media playback use `128 KB` `fs.createReadStream` pipelines with `RFC 9110` HTTP Byte-Range seeking (`206 Partial Content`), ETag validation, and immediate descriptor cleanup when clients disconnect.

---

## Running the Self-Hosted Server (Linux ARM64 & x64)

PocketDrive server works identically on **Raspberry Pi 4/5**, **Oracle Cloud Ampere (`arm64`)**, home NAS boxes, and standard **x86_64 Linux VPS** hosts.

### Option 1: Docker Compose (Recommended — Multi-Arch ARM64 + x64)

```bash
cd server
cp .env.example .env
docker compose up -d
```

Optional multi-arch `buildx` build for both architectures:

```bash
docker buildx build --platform linux/amd64,linux/arm64 -t pocketdrive-server:latest server/
```

Open `http://<your-server-ip>:8443` in a browser to claim your admin account and scan the **QR Quick-Connect** code from PocketDrive Android.

### Option 2: Bare-Metal Linux + `systemd` (`arm64` & `x64`)

Install **Node.js 24 LTS** (or `>= 22.13`), then run directly or install the included `server/pocketdrive.service`:

```bash
cd server
npm install --omit=dev
npm start
```

See [`server/README.md`](server/README.md) for the complete step-by-step `systemd` installation guide.

---

## Project Structure

```text
.
├── app/
│   └── src/
│       ├── main/
│       │   ├── assets/server/               # Bundled ARM64/x64 server files packaged into pocketdrive-server.zip
│       │   └── java/com/example/
│       │       ├── data/
│       │       │   ├── local/               # Room database, DAOs, entities, DataStore preferences
│       │       │   ├── notifications/       # Categorized NotificationChannels & runtime checks
│       │       │   ├── remote/              # Retrofit + Moshi + OkHttp DriveApiService & models
│       │       │   ├── repository/          # DriveRepository (read-only guard, share resize, release cache, sync)
│       │       │   └── sync/                # DriveSyncWorker & DriveSyncScheduler (Wi-Fi/auto backup WorkManager)
│       │       └── ui/
│       │           ├── components/          # Top bar, nav rail/bar, browser, account overlay, dialogs & sheets
│       │           ├── screens/             # Settings, ServerHub, StorageQuota (Canvas chart), GuestShare, FilePreview, QR
│       │           ├── theme/               # Material 3 Light/Dark + Color Presets, Haptics, & AppStrings i18n
│       │           ├── DriveViewModel.kt    # Reactive StateFlow UI state & actions
│       │           └── PocketDriveApp.kt    # Adaptive Compose root shell
│       └── test/java/com/example/
│           ├── DriveApiServiceTest.kt               # JUnit + HttpServer tests for API serialization & headers
│           ├── DriveLogicAndEdgeCasesTest.kt        # Pure unit tests for sanitization, cycles & formatters
│           ├── DriveRepositoryAndSyncTest.kt        # Robolectric integration tests (Room, chunked sync, ZIP)
│           ├── DriveWorkerAndRepositoryEdgeTest.kt  # Robolectric tests for Worker, read-only, cache release & pins
│           ├── PocketDriveUiTest.kt                 # Compose UI tests for Drive, overlay, Settings & Storage chart
│           ├── ExampleRobolectricTest.kt
│           └── ExampleUnitTest.kt
└── server/
    ├── server.js            # Node.js 24 + built-in SQLite WAL server (Linux arm64 & x64)
    ├── server.test.js       # node:test integration suite (concurrency, range streaming, trash, shares)
    ├── pocketdrive.service  # Systemd service template for bare-metal Linux servers
    ├── package.json
    ├── Dockerfile           # Multi-arch linux/amd64 & linux/arm64 container definition
    ├── docker-compose.yml
    ├── .env.example
    └── README.md
```

---

## Building & Running Tests

### Android Unit, Integration & Compose UI Tests (JUnit + Robolectric)

```bash
./gradlew :app:testDebugUnitTest
```

### Backend Server Tests (Node.js)

```bash
node --test server/server.test.js
```

### Android Debug APK Build

```bash
./gradlew :app:assembleDebug
```
