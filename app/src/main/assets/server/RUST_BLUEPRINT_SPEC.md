# PocketDrive Rust Monolith Backend & Web Drive Specification

> **Status:** Complete Implementation Specification (Blueprint Only).  
> The runnable, tested reference server shipped in this directory remains **Node.js + SQLite WAL (`server.js`)** until the Rust monolith is built and verified outside this Android workspace.

---

## 1. Goals & Scope

This specification defines the production **Rust `drive` monolith** serving both the **Android app** (first) and an **authenticated Web Drive SPA** (second), while preserving PocketDrive's extras (Spam folder, adaptive network image sizing, Markdown notes, device folder auto-backup, Local Vault compatibility).

### Release Scope
- **v1 (Must Ship):** Browse folders, resumable `tus` uploads, Range/ETag downloads, previews (image, PDF, video, text/Markdown), rename, move, copy (chunk-refcount only), trash & restore (30-day auto-purge), spam & restore, star, FTS5 search, share by link (role + optional Argon2id password + expiry), share with users/groups, offline pinning (Android), details panel.
- **v2:** Version history (keep last 100 or 30 days unless `keep_forever`), activity feed, Shared Drives (team-owned roots), comments, shortcuts, document scanner, bulk actions, storage quotas & usage breakdown.
- **Out of Scope:** Collaborative Office document editing, desktop sync client, full server-side photo library transcoding pipeline (beyond thumbnails/adaptive previews).

---

## 2. Recommended Rust Stack & Module Layout

| Concern | Recommended Crate / Tool | Rationale |
| :--- | :--- | :--- |
| Async runtime | `tokio` (multi-thread) | High-concurrency streaming I/O on ARM64 & x64 Linux |
| HTTP & WebSocket | `axum` + `tower` + `tower-http` | Ergonomic extractors, streaming bodies, CSP/CORS, WS upgrade |
| Metadata DB | `rusqlite` (bundled SQLite + WAL + FTS5) or `sqlx` | Zero external DB service; predictable sub-100ms queries for 10k+ rows |
| IDs | `uuid` (`v7`) | Time-sortable UUIDv7 `BLOB(16)`; safe for offline client generation |
| Chunking & Hashing | `fastcdc` + `blake3` | Content-defined 256 KiB–4 MiB chunks with SIMD-fast deduplication |
| Passwords | `argon2` (Argon2id) | Memory-hard hashing for account & share-link passwords |
| Optional E2EE | `chacha20poly1305` (XChaCha20-Poly1305) | Per-folder wrapped file keys |
| MIME sniffing | `infer` (magic-byte check) | Never trust client-supplied `Content-Type` |
| Signed URLs & Auth | `hmac` + `sha2` + `subtle` | Constant-time HMAC verification & 5-minute signed download URLs |
| Rate limiting | `tower_governor` or sliding-window SQLite/memory limiter | Protect auth, uploads, and share-link guessing |
| Media jobs | `libvips` (`vipsthumbnail`), `ffmpeg`, `pdftoppm` (`poppler-utils`) | Fast low-RAM image, video poster, and PDF page-1 thumbnails |
| Malware scan | `clamd` TCP/UNIX socket | Isolated process; quarantines infected files and notifies owner |

### Logical Modules Inside the `drive` Crate
- `config` — env loading, separate `FILES_ORIGIN_URL`, quotas, rate limits, purge intervals.
- `db` — SQLite WAL pool, migrations, `node_fts` triggers, transaction helpers.
- `auth` — Argon2id login/register, session tokens, single-use QR pairing codes, middleware.
- `blob` — FastCDC chunker, BLAKE3 content-addressed store (`chunks/ab/cd/<hash>`), refcount manager, 24h GC.
- `nodes` — CRUD, cycle detection, materialized `path` updates, copy, trash/spam, shortcuts.
- `acl` — Ancestor-path role resolution (`owner > editor > commenter > viewer`), Shared Drives, link shares.
- `uploads` — `tus` v1.0.0 resumable upload sessions, whole-file instant dedup check.
- `sync` — Monotonic `change` sequence feed, 30-day tombstones, WebSocket `/api/events` broadcaster, `Idempotency-Key` store.
- `collab` — Comments, server-side `activity` log, notifications.
- `jobs` — SQLite-backed worker queue (thumbnails, text extraction, ClamAV, trash/spam purge, version pruning, chunk GC).
- `security` — Signed URL generator/verifier, MIME sniffer, sandbox CSP headers, access audit log, rate limiter.
- `web` — Static serving of the authenticated Web Drive SPA (separate from `FILES_ORIGIN_URL`).

---

## 3. SQLite Schema (WAL Mode + FTS5)

```sql
PRAGMA journal_mode = WAL;
PRAGMA synchronous = NORMAL;
PRAGMA foreign_keys = ON;

-- Team-owned Shared Drives
CREATE TABLE drive (
  id         BLOB PRIMARY KEY,            -- UUIDv7 (16 bytes)
  name       TEXT NOT NULL,
  quota_bytes INTEGER,
  created_by BLOB NOT NULL,
  created_at INTEGER NOT NULL,
  modified_at INTEGER NOT NULL
);

-- Unified file / folder / shortcut tree
CREATE TABLE node (
  id              BLOB PRIMARY KEY,       -- UUIDv7
  parent_id       BLOB REFERENCES node(id),
  drive_id        BLOB REFERENCES drive(id), -- NULL = personal drive
  owner_id        BLOB NOT NULL,
  kind            TEXT NOT NULL CHECK (kind IN ('folder','file','shortcut')),
  name            TEXT NOT NULL,          -- duplicates allowed (Google Drive semantics)
  path            TEXT NOT NULL,          -- materialized ancestor IDs: '/rootHex/aHex/bHex/'
  mime            TEXT,
  size            INTEGER NOT NULL DEFAULT 0,
  current_version BLOB,
  target_id       BLOB REFERENCES node(id), -- populated when kind = 'shortcut'
  is_spam         INTEGER NOT NULL DEFAULT 0,
  spam_at         INTEGER,
  trashed_at      INTEGER,
  quarantined_at  INTEGER,                -- set by ClamAV job if infected
  e2ee_wrapped_key BLOB,                  -- optional XChaCha20-Poly1305 wrapped key
  created_at      INTEGER NOT NULL,
  modified_at     INTEGER NOT NULL,
  modified_by     BLOB
);
CREATE INDEX node_parent ON node(parent_id, trashed_at, is_spam);
CREATE INDEX node_path   ON node(path);
CREATE INDEX node_drive  ON node(drive_id, parent_id);

-- Content-addressed chunk deduplication layer
CREATE TABLE chunk (
  hash       BLOB PRIMARY KEY,            -- BLAKE3 (32 bytes)
  size       INTEGER NOT NULL,
  refcount   INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);

CREATE TABLE version (
  id           BLOB PRIMARY KEY,          -- UUIDv7
  node_id      BLOB NOT NULL REFERENCES node(id),
  size         INTEGER NOT NULL,
  root_hash    BLOB NOT NULL,             -- whole-file BLAKE3 hash (instant dedup)
  created_by   BLOB,
  created_at   INTEGER NOT NULL,
  keep_forever INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX version_node ON version(node_id, created_at DESC);

CREATE TABLE version_chunk (
  version_id BLOB NOT NULL REFERENCES version(id) ON DELETE CASCADE,
  idx        INTEGER NOT NULL,
  hash       BLOB NOT NULL REFERENCES chunk(hash),
  offset     INTEGER NOT NULL,
  PRIMARY KEY (version_id, idx)
);

-- ACL permissions (owner is stored on node.owner_id, never as a permission row)
CREATE TABLE permission (
  node_id        BLOB NOT NULL REFERENCES node(id) ON DELETE CASCADE,
  principal_kind TEXT NOT NULL CHECK (principal_kind IN ('user','group')),
  principal_id   BLOB NOT NULL,
  role           TEXT NOT NULL CHECK (role IN ('viewer','commenter','editor')),
  created_by     BLOB,
  created_at     INTEGER NOT NULL,
  PRIMARY KEY (node_id, principal_kind, principal_id)
);

-- Public link shares (128-bit random token, Argon2id optional password)
CREATE TABLE link_share (
  token         TEXT PRIMARY KEY,
  node_id       BLOB NOT NULL REFERENCES node(id) ON DELETE CASCADE,
  role          TEXT NOT NULL CHECK (role IN ('viewer','commenter','editor')),
  password_hash TEXT,
  expires_at    INTEGER,
  created_by    BLOB NOT NULL,
  created_at    INTEGER NOT NULL
);

CREATE TABLE star (
  user_id BLOB NOT NULL,
  node_id BLOB NOT NULL REFERENCES node(id) ON DELETE CASCADE,
  PRIMARY KEY (user_id, node_id)
);

CREATE TABLE comment (
  id          BLOB PRIMARY KEY,
  node_id     BLOB NOT NULL REFERENCES node(id) ON DELETE CASCADE,
  author_id   BLOB NOT NULL,
  author_name TEXT NOT NULL,
  body        TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  updated_at  INTEGER NOT NULL
);
CREATE INDEX comment_node ON comment(node_id, created_at ASC);

CREATE TABLE change (
  seq     INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id BLOB NOT NULL,
  drive_id BLOB,
  kind    TEXT NOT NULL,                  -- upsert | tombstone | drive_upsert | acl_change
  actor   BLOB,
  ts      INTEGER NOT NULL
);

CREATE TABLE activity (
  id      BLOB PRIMARY KEY,
  node_id BLOB NOT NULL,
  actor   BLOB,
  kind    TEXT NOT NULL,
  meta    TEXT,                           -- JSON payload
  ts      INTEGER NOT NULL
);
CREATE INDEX activity_node ON activity(node_id, ts DESC);

-- Idempotency keys for flaky mobile writes (TTL 24h)
CREATE TABLE idempotency_key (
  user_id    BLOB NOT NULL,
  key        TEXT NOT NULL,
  status     INTEGER NOT NULL,
  body_json  TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, key)
);

-- Background job queue
CREATE TABLE job_queue (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  kind        TEXT NOT NULL,              -- thumb | extract_text | av_scan | purge_trash | prune_versions | chunk_gc
  payload_json TEXT NOT NULL,
  status      TEXT NOT NULL DEFAULT 'queued',
  attempts    INTEGER NOT NULL DEFAULT 0,
  run_after   INTEGER NOT NULL,
  last_error  TEXT
);
CREATE INDEX job_ready ON job_queue(status, run_after);

-- Full-text search index (name + extracted text)
CREATE VIRTUAL TABLE node_fts USING fts5(
  node_id UNINDEXED,
  name,
  extracted_text,
  tokenize = 'unicode61'
);

CREATE TRIGGER node_fts_ai AFTER INSERT ON node BEGIN
  INSERT INTO node_fts(node_id, name, extracted_text) VALUES (hex(new.id), new.name, '');
END;
CREATE TRIGGER node_fts_au AFTER UPDATE OF name ON node BEGIN
  UPDATE node_fts SET name = new.name WHERE node_id = hex(new.id);
END;
CREATE TRIGGER node_fts_ad AFTER DELETE ON node BEGIN
  DELETE FROM node_fts WHERE node_id = hex(old.id);
END;
```

---

## 4. API Contract (`/api/drive/*`)

### Standard Error Shape & Idempotency
Every error returns:
```json
{ "code": "version_conflict", "message": "File was modified on another device.", "details": { "currentVersion": "..." } }
```
Every mutating request accepts `Idempotency-Key: <uuid>`; duplicate keys within 24h replay the exact stored response code and body without re-executing.

### Endpoints

| Method & Path | Purpose |
| :--- | :--- |
| `GET /api/drive/nodes?parent=&driveId=&q=&type=&status=&sort=&cursor=` | List or FTS5 search; keyset cursor pagination (50/page) |
| `GET /api/drive/nodes/{id}` | Single node with owner, size, `effectiveRole`, inherited source |
| `POST /api/drive/nodes` | Create folder or shortcut (`kind`, `name`, `parentId`, `driveId`, `targetId`) |
| `PATCH /api/drive/nodes/{id}` | Rename, move (`parentId`), star, spam, trash, restore |
| `POST /api/drive/nodes/{id}/copy` | Copy file (creates new `version` referencing existing `chunk` hashes) |
| `DELETE /api/drive/nodes/{id}` | Permanent delete (only allowed when trashed or spam) |
| `POST /api/drive/uploads` | `tus` create upload (`name`, `parentId`, `size`, optional `blake3`) — instant dedup if `root_hash` exists |
| `HEAD / PATCH /api/drive/uploads/{id}` | `tus` offset check and resumable 4–8 MiB chunk append |
| `GET /api/drive/files/{id}/content` | Download with RFC 9110 `Range` (via `version_chunk.offset`) and `ETag` |
| `GET /api/drive/files/{id}/signed-url` | Issue 5-min HMAC-signed URL targeting `FILES_ORIGIN_URL` |
| `GET /api/drive/files/{id}/thumb?w=` | Cached thumbnail (`libvips`/`ffmpeg`/`poppler`) keyed by `(version, width)` |
| `GET /api/drive/nodes/{id}/versions` | Version history list |
| `POST /api/drive/nodes/{id}/versions/{vid}/restore` | Non-destructive version restore (snapshots current first) |
| `GET / PUT /api/drive/nodes/{id}/shares` | List or set per-user/group ACL grants with inherited role display |
| `PUT /api/drive/nodes/{id}/link` | Create, update role/password/expiry, or remove link share |
| `GET / POST /api/drive/drives` | List or create team-owned Shared Drives |
| `GET / POST /api/drive/nodes/{id}/comments` | List or add comments (requires `commenter+`) |
| `GET /api/drive/nodes/{id}/activity` | Chronological activity feed for a node |
| `GET /api/drive/changes?cursor=` | Change feed (upserts & tombstones; 30-day retention) |
| `WS /api/events` | Push hint (`changes_available`, `upload_progress`, `job_status`) |

---

## 5. Upload, FastCDC Deduplication & Range Download Lifecycle

1. Client calls `POST /api/drive/uploads` with `{ name, parentId, size, baseVersion?, blake3? }`.
2. If `blake3` matches an existing non-quarantined `version.root_hash`, increment chunk refcounts, link a new `version` row immediately, and return `201` with `deduplicated: true` (zero bytes transferred).
3. Otherwise stream 4–8 MiB `tus` `PATCH` slices into a temp file (offset persisted in SQLite so retries survive airplane mode and restarts).
4. On completion: run **FastCDC** (min 256 KiB, avg 1 MiB, max 4 MiB), hash each chunk with **BLAKE3**, atomically write unseen chunks to `DATA_DIR/chunks/<h[0..2]>/<h[2..4]>/<hash>`, and insert `version` + `version_chunk` rows in one transaction while incrementing `chunk.refcount`.
5. **Conflict rule:** if `baseVersion` is stale, preserve both versions — save the new upload as `<stem> (conflict YYYY-MM-DD)<ext>` and emit a change event.
6. Enqueue `thumb`, `extract_text`, and `av_scan` jobs; publish `changes_available` over WebSocket.
7. **Downloads:** map HTTP `Range: bytes=start-end` directly to the starting `version_chunk.offset` via binary search and stream only the required chunk files sequentially.
8. **Chunk GC:** delete chunks with `refcount = 0` AND `created_at < now - 24h` so in-flight uploads are never collected.

---

## 6. Permissions, Inheritance & Shared Drives

- **Role Ranks:** `viewer (1) < commenter (2) < editor (3) < owner (4)`.
- **Effective Role Query:** Extract ancestor IDs from materialized `node.path`, include `node.id` (and `drive_id` root if applicable), then query `MAX(role_rank)` across `permission` rows matching the user or their groups. Owner column always evaluates to `owner`.
- **UI Rule:** Always label inherited entries `"Inherited from <Folder>"`. Moving a node across folders with different ACLs prompts the user when access widens or narrows. Only `owner`/`editor` may manage shares or links.
- **Link Shares:** 128-bit random tokens, Argon2id optional password, optional expiry; grants specified role on the target node and its subtree.

---

## 7. Security Hardening Checklist

- **Separate Files Origin:** Serve all user file downloads and previews from `FILES_ORIGIN_URL` (e.g., `https://files.example.com`) with:
  - `Content-Security-Policy: default-src 'none'; sandbox`
  - `X-Content-Type-Options: nosniff`
  - `Content-Disposition: attachment` for active content (`html`, `svg`, `js`, `xml`).
- **Signed Download URLs:** HMAC-SHA256 signature over `(nodeId, versionId, exp, disposition)` with 5-minute TTL for any URL leaving the app origin.
- **MIME Sniffing:** Inspect leading magic bytes with `infer`; reject or downgrade unrecognized/executable payloads to `application/octet-stream`.
- **Rate Limiting & Audit Logging:** Per-IP/user token buckets on `/api/auth/*`, `/api/drive/uploads`, and `/api/public/*` (share-link password guessing). Persist link access logs (`token`, `ip_hash`, `ts`, `action`).
- **Optional Per-Folder E2EE:** `XChaCha20-Poly1305` per-file keys wrapped by a client-held folder key; disables server-side thumbnails and FTS5 extraction inside that encrypted subtree.

---

## 8. Authenticated Web Drive SPA Specification

Served directly from the Rust monolith at `/drive/*` (strictly distinct origin from `FILES_ORIGIN_URL`):

| Route | View |
| :--- | :--- |
| `/drive/home` | Suggested files/folders, activity highlights, type/status filter chips |
| `/drive/my`, `/drive/folder/:id` | Breadcrumb menu, virtualized list (48 px rows) or grid, details toggle |
| `/drive/drives`, `/drive/drive/:id` | Team-owned Shared Drives & membership manager |
| `/drive/shared`, `/drive/recent`, `/drive/starred`, `/drive/spam`, `/drive/trash` | Consistent flat table views with contextual banners |
| `/drive/search?q=` | FTS5 results with type, owner, and date filters |
| `/drive/file/:id` | Full-screen preview overlay (image, PDF, video, Markdown) with next/prev arrows |

### Key Web Components & Performance Targets
- Virtualized table (`10,000` rows scrolling at 60 fps; backend list query `< 100 ms`).
- Drag-and-drop upload overlay & drag rows onto folders.
- Multi-select (`Shift` / `Ctrl`), keyboard navigation (Arrows, `Enter`, `F2` rename, `Del` trash, `/` search).
- Bottom-right `tus` upload tray with pause/resume/cancel; snackbars with Undo; Share dialog (people, roles, inheritance tags, password link); Comments & Activity side panel.

---

## 9. Deployment Blueprint (Linux ARM64 & x64)

- Multi-stage Cargo build targeting `aarch64-unknown-linux-gnu` and `x86_64-unknown-linux-gnu` with `docker buildx`.
- Sidecar `clamd` container (optional profile) + single persistent `/data` volume containing `drive.db`, `chunks/`, `thumbs/`, and `tmp/`.
- Reverse proxy (Caddy/Nginx) terminating TLS for both `drive.example.com` (app/API/WS) and `files.example.com` (sandboxed file content origin).

---

## 10. Verification & Test Plan

- **Property & Unit Tests:** FastCDC chunk boundaries, random-tree ACL inheritance resolution, move-cycle rejection, tombstone/cursor replay, `Idempotency-Key` dedup.
- **Integration Tests:** `tus` interruption at random byte offsets, concurrent uploads of identical content (single chunk set stored), chunk GC racing an active upload, ClamAV quarantine flow, signed URL expiry.
- **End-to-End & Load:** Playwright suite on Web Drive (drag-and-drop, share dialog, keyboard actions), Compose UI tests on Android, 100,000-node SQLite benchmark verifying `< 100 ms` listing & FTS5 search.

---

## 11. Mapping from Current PocketDrive Node.js Server

| Current Node.js Endpoint | Rust Blueprint Equivalent |
| :--- | :--- |
| `GET /api/files` | `GET /api/drive/nodes` (cursor + FTS5) |
| `POST /api/files/upload-init/chunk/complete` | `POST / PATCH /api/drive/uploads` (`tus` + FastCDC) |
| `GET /api/files/:id/download?quality=&maxDim=` | `GET /api/drive/files/:id/thumb?w=` & `/content` |
| `POST /api/shares` (password-protected) | `PUT /api/drive/nodes/:id/link` (Argon2id + roles) |
| `GET /api/files/:id/versions` + `/restore` | `GET / POST /api/drive/nodes/:id/versions` |
| `DELETE /api/trash/expired` & `/api/spam` | SQLite `job_queue` purge task (30 days) |
| `/s/:token` HTML portal | Authenticated `/drive/*` SPA + public link route |
