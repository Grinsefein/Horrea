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

CREATE TABLE drive (
  id          BLOB PRIMARY KEY,
  name        TEXT NOT NULL,
  quota_bytes INTEGER,
  created_by  BLOB NOT NULL,
  created_at  INTEGER NOT NULL,
  modified_at INTEGER NOT NULL
);

CREATE TABLE node (
  id               BLOB PRIMARY KEY,
  parent_id        BLOB REFERENCES node(id),
  drive_id         BLOB REFERENCES drive(id),
  owner_id         BLOB NOT NULL,
  kind             TEXT NOT NULL CHECK (kind IN ('folder','file','shortcut')),
  name             TEXT NOT NULL,
  path             TEXT NOT NULL,
  mime             TEXT,
  size             INTEGER NOT NULL DEFAULT 0,
  current_version  BLOB,
  target_id        BLOB REFERENCES node(id),
  is_spam          INTEGER NOT NULL DEFAULT 0,
  spam_at          INTEGER,
  trashed_at       INTEGER,
  quarantined_at   INTEGER,
  e2ee_wrapped_key BLOB,
  created_at       INTEGER NOT NULL,
  modified_at      INTEGER NOT NULL,
  modified_by      BLOB
);
CREATE INDEX node_parent ON node(parent_id, trashed_at, is_spam);
CREATE INDEX node_path   ON node(path);
CREATE INDEX node_drive  ON node(drive_id, parent_id);

CREATE TABLE chunk (
  hash       BLOB PRIMARY KEY,
  size       INTEGER NOT NULL,
  refcount   INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);

CREATE TABLE version (
  id           BLOB PRIMARY KEY,
  node_id      BLOB NOT NULL REFERENCES node(id),
  size         INTEGER NOT NULL,
  root_hash    BLOB NOT NULL,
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

CREATE TABLE permission (
  node_id        BLOB NOT NULL REFERENCES node(id) ON DELETE CASCADE,
  principal_kind TEXT NOT NULL CHECK (principal_kind IN ('user','group')),
  principal_id   BLOB NOT NULL,
  role           TEXT NOT NULL CHECK (role IN ('viewer','commenter','editor')),
  created_by     BLOB,
  created_at     INTEGER NOT NULL,
  PRIMARY KEY (node_id, principal_kind, principal_id)
);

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
  seq      INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id  BLOB NOT NULL,
  drive_id BLOB,
  kind     TEXT NOT NULL,
  actor    BLOB,
  ts       INTEGER NOT NULL
);

CREATE TABLE activity (
  id      BLOB PRIMARY KEY,
  node_id BLOB NOT NULL,
  actor   BLOB,
  kind    TEXT NOT NULL,
  meta    TEXT,
  ts      INTEGER NOT NULL
);
CREATE INDEX activity_node ON activity(node_id, ts DESC);

CREATE TABLE idempotency_key (
  user_id    BLOB NOT NULL,
  key        TEXT NOT NULL,
  status     INTEGER NOT NULL,
  body_json  TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, key)
);

CREATE TABLE job_queue (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  kind         TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  status       TEXT NOT NULL DEFAULT 'queued',
  attempts     INTEGER NOT NULL DEFAULT 0,
  run_after    INTEGER NOT NULL,
  last_error   TEXT
);
CREATE INDEX job_ready ON job_queue(status, run_after);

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

Every error uses `{ "code", "message", "details" }`; every write accepts `Idempotency-Key`.

- `GET /api/drive/nodes?parent=&driveId=&q=&type=&status=&sort=&cursor=`
- `GET /api/drive/nodes/{id}`
- `POST /api/drive/nodes` (folder or shortcut)
- `PATCH /api/drive/nodes/{id}` (rename, move, star, spam, trash, restore)
- `POST /api/drive/nodes/{id}/copy` (chunk-refcount copy)
- `DELETE /api/drive/nodes/{id}` (permanent delete from trash/spam)
- `POST / HEAD / PATCH /api/drive/uploads` (`tus` resumable + BLAKE3 instant dedup)
- `GET /api/drive/files/{id}/content` (Range via `version_chunk.offset` + ETag)
- `GET /api/drive/files/{id}/signed-url` (5-min HMAC on `FILES_ORIGIN_URL`)
- `GET /api/drive/files/{id}/thumb?w=` (`libvips` / `ffmpeg` / `poppler`)
- `GET / POST /api/drive/nodes/{id}/versions` (keep 100 or 30d unless `keep_forever`)
- `GET / PUT /api/drive/nodes/{id}/shares` (ACLs + inheritance)
- `PUT /api/drive/nodes/{id}/link` (Argon2id password + role + expiry)
- `GET / POST /api/drive/drives` (Shared Drives)
- `GET / POST /api/drive/nodes/{id}/comments`
- `GET /api/drive/nodes/{id}/activity`
- `GET /api/drive/changes?cursor=` + `WS /api/events`

---

## 5. Security, Web Drive SPA & Deployment

- **Files Origin:** `FILES_ORIGIN_URL` serves user content with `Content-Security-Policy: default-src 'none'; sandbox`, `X-Content-Type-Options: nosniff`, and magic-byte MIME sniffing (`infer`).
- **Rate Limiting & Audit:** Token buckets on auth, uploads, and link password guesses; link access logs.
- **Optional Per-Folder E2EE:** `XChaCha20-Poly1305` wrapped keys (disables server FTS5 & thumbnails inside encrypted folders).
- **Web Drive SPA (`/drive/*`):** Home, My Drive/Folders, Shared Drives, Shared/Recent/Starred/Spam/Trash, FTS5 Search, Preview overlay; virtualized 10k-row table (60 fps, `<100ms`), drag-and-drop, keyboard navigation, bottom-right `tus` upload tray, undo snackbars.
- **ARM64 & x64 Linux:** Multi-stage Cargo build + optional `clamd` sidecar + persistent `/data` volume + Caddy/Nginx TLS split between `drive.example.com` and `files.example.com`.
