import express from 'express';
import multer from 'multer';
import QRCode from 'qrcode';
import crypto from 'node:crypto';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';
import { DatabaseSync } from 'node:sqlite';
import { fileURLToPath } from 'node:url';

const PORT = Number.parseInt(process.env.PORT || '8443', 10);
const DATA_DIR = path.resolve(process.env.DATA_DIR || path.join(process.cwd(), 'data'));
const STORAGE_ROOT = path.join(DATA_DIR, 'storage');
const DB_DIR = path.join(DATA_DIR, 'db');
const TEMP_UPLOAD_DIR = path.join(DATA_DIR, 'tmp');
const VARIANT_CACHE_DIR = path.join(DATA_DIR, 'variant-cache');
const DEFAULT_QUOTA_BYTES = Number.parseInt(process.env.DEFAULT_QUOTA_BYTES || String(10 * 1024 * 1024 * 1024), 10);
const TOKEN_SECRET = process.env.SESSION_SECRET || crypto.randomBytes(32).toString('hex');
const ENV_ADMIN_PASSCODE = (process.env.ADMIN_PASSCODE || '').trim();
const PUBLIC_URL = (process.env.PUBLIC_URL || '').trim().replace(/\/+$/, '');
const AUTO_PURGE_DAYS = Number.parseInt(process.env.AUTO_PURGE_DAYS || '30', 10);

fs.mkdirSync(STORAGE_ROOT, { recursive: true });
fs.mkdirSync(DB_DIR, { recursive: true });
fs.mkdirSync(TEMP_UPLOAD_DIR, { recursive: true });
fs.mkdirSync(VARIANT_CACHE_DIR, { recursive: true });

// Optional sharp loader for true wire-level image resizing on ARM64 / x64 Linux
let _sharpLoadAttempted = false;
let _sharpLib = null;
async function getSharpIfAvailable() {
  if (_sharpLoadAttempted) return _sharpLib;
  _sharpLoadAttempted = true;
  try {
    const mod = await import('sharp');
    _sharpLib = mod.default || mod;
  } catch {
    _sharpLib = null;
  }
  return _sharpLib;
}

// High-performance SQLite configuration (WAL + Normal sync + 16MB page cache + busy timeout)
const db = new DatabaseSync(path.join(DB_DIR, 'pocketdrive.sqlite'));
db.exec(`
  PRAGMA journal_mode = WAL;
  PRAGMA synchronous = NORMAL;
  PRAGMA temp_store = MEMORY;
  PRAGMA cache_size = -16000;
  PRAGMA busy_timeout = 5000;
  PRAGMA foreign_keys = ON;
`);

db.exec(`
  CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    username TEXT NOT NULL UNIQUE,
    display_name TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    role TEXT NOT NULL DEFAULT 'user',
    quota_bytes INTEGER NOT NULL,
    created_at INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS files (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    parent_id TEXT,
    name TEXT NOT NULL,
    is_folder INTEGER NOT NULL DEFAULT 0,
    mime_type TEXT NOT NULL DEFAULT 'application/octet-stream',
    size_bytes INTEGER NOT NULL DEFAULT 0,
    storage_key TEXT,
    is_starred INTEGER NOT NULL DEFAULT 0,
    is_spam INTEGER NOT NULL DEFAULT 0,
    spam_at INTEGER,
    is_trashed INTEGER NOT NULL DEFAULT 0,
    trashed_at INTEGER,
    version INTEGER NOT NULL DEFAULT 1,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
  );

  CREATE INDEX IF NOT EXISTS idx_files_user_parent ON files(user_id, parent_id, is_trashed);
  CREATE INDEX IF NOT EXISTS idx_files_user_updated ON files(user_id, updated_at DESC);
  CREATE INDEX IF NOT EXISTS idx_files_user_starred ON files(user_id, is_starred, is_trashed);

  CREATE TABLE IF NOT EXISTS shares (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    file_id TEXT NOT NULL,
    token TEXT NOT NULL UNIQUE,
    expires_at INTEGER,
    created_at INTEGER NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (file_id) REFERENCES files(id) ON DELETE CASCADE
  );

  CREATE INDEX IF NOT EXISTS idx_shares_file ON shares(file_id);

  CREATE TABLE IF NOT EXISTS pair_codes (
    code TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
  );

  CREATE TABLE IF NOT EXISTS upload_sessions (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    file_id TEXT NOT NULL,
    parent_id TEXT,
    name TEXT NOT NULL,
    mime_type TEXT NOT NULL,
    total_bytes INTEGER NOT NULL,
    received_bytes INTEGER NOT NULL DEFAULT 0,
    temp_path TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
  );
  CREATE TABLE IF NOT EXISTS file_versions (
    id TEXT PRIMARY KEY,
    file_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    version INTEGER NOT NULL,
    storage_key TEXT NOT NULL,
    size_bytes INTEGER NOT NULL DEFAULT 0,
    mime_type TEXT NOT NULL DEFAULT 'application/octet-stream',
    created_at INTEGER NOT NULL,
    FOREIGN KEY (file_id) REFERENCES files(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
  );

  CREATE INDEX IF NOT EXISTS idx_file_versions_file ON file_versions(file_id, version DESC);
`);

// Safe additive migration for pre-existing databases lacking spam or share password columns
const fileColumns = new Set(db.prepare('PRAGMA table_info(files)').all().map((c) => c.name));
if (!fileColumns.has('is_spam')) {
  db.exec('ALTER TABLE files ADD COLUMN is_spam INTEGER NOT NULL DEFAULT 0;');
}
if (!fileColumns.has('spam_at')) {
  db.exec('ALTER TABLE files ADD COLUMN spam_at INTEGER;');
}
db.exec('CREATE INDEX IF NOT EXISTS idx_files_user_spam ON files(user_id, is_spam, is_trashed);');

const shareColumns = new Set(db.prepare('PRAGMA table_info(shares)').all().map((c) => c.name));
if (!shareColumns.has('password_hash')) {
  db.exec('ALTER TABLE shares ADD COLUMN password_hash TEXT;');
}

// Prepared statement cache for hot-path zero-overhead execution
const stmts = {
  getUserById: db.prepare('SELECT id, username, display_name, role, quota_bytes FROM users WHERE id = ?'),
  getUserByUsername: db.prepare('SELECT * FROM users WHERE username = ?'),
  getAdminCount: db.prepare("SELECT COUNT(*) AS cnt FROM users WHERE role = 'admin'"),
  insertUser: db.prepare(`
    INSERT INTO users (id, username, display_name, password_hash, role, quota_bytes, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `),
  getFileByIdUser: db.prepare('SELECT * FROM files WHERE id = ? AND user_id = ?'),
  getFileByIdAnyUser: db.prepare('SELECT id, user_id FROM files WHERE id = ?'),
  getFolderByIdUser: db.prepare('SELECT id, is_trashed FROM files WHERE id = ? AND user_id = ? AND is_folder = 1'),
  getActiveFolderByIdUser: db.prepare('SELECT id FROM files WHERE id = ? AND user_id = ? AND is_folder = 1 AND is_trashed = 0'),
  getShareByFileId: db.prepare('SELECT id, token, expires_at, created_at FROM shares WHERE file_id = ? AND (expires_at IS NULL OR expires_at > ?)'),
  getShareByToken: db.prepare('SELECT * FROM shares WHERE token = ?'),
  getQuotaStats: db.prepare(`
    SELECT
      COALESCE(SUM(CASE WHEN is_folder = 0 THEN size_bytes ELSE 0 END), 0) AS used_bytes,
      COALESCE(SUM(CASE WHEN is_folder = 0 THEN 1 ELSE 0 END), 0) AS file_count,
      COALESCE(SUM(CASE WHEN is_folder = 1 THEN 1 ELSE 0 END), 0) AS folder_count
    FROM files
    WHERE user_id = ?
  `),
  getChildrenIds: db.prepare('SELECT id FROM files WHERE parent_id = ? AND user_id = ?'),
  deleteFileByIdUser: db.prepare('DELETE FROM files WHERE id = ? AND user_id = ?'),
  getParentId: db.prepare('SELECT parent_id FROM files WHERE id = ? AND user_id = ?'),
  updateUserDisplayName: db.prepare('UPDATE users SET display_name = ? WHERE id = ?')
};

// Per-upload-session async lock so concurrent chunks never interleave append + DB byte counter
const uploadSessionLocks = new Map();
function runWithUploadLock(uploadId, fn) {
  const prev = uploadSessionLocks.get(uploadId) || Promise.resolve();
  const next = prev.then(fn, fn);
  const cleanup = next.finally(() => {
    if (uploadSessionLocks.get(uploadId) === cleanup) {
      uploadSessionLocks.delete(uploadId);
    }
  });
  uploadSessionLocks.set(uploadId, cleanup);
  return next;
}

async function moveFileSafe(srcPath, destPath) {
  try {
    await fsp.rename(srcPath, destPath);
  } catch (err) {
    if (err && err.code === 'EXDEV') {
      await fsp.copyFile(srcPath, destPath);
      await fsp.unlink(srcPath).catch(() => {});
    } else {
      throw err;
    }
  }
}

async function cleanupStaleTempAndCodes(maxAgeMs = 6 * 60 * 60 * 1000) {
  const now = Date.now();
  const cutoff = now - maxAgeMs;
  try {
    db.prepare('DELETE FROM pair_codes WHERE expires_at < ?').run(now);
    const staleSessions = db.prepare('SELECT id, temp_path FROM upload_sessions WHERE created_at < ?').all(cutoff);
    for (const sess of staleSessions) {
      await fsp.unlink(sess.temp_path).catch(() => {});
      db.prepare('DELETE FROM upload_sessions WHERE id = ?').run(sess.id);
    }
    const tmpEntries = await fsp.readdir(TEMP_UPLOAD_DIR).catch(() => []);
    for (const name of tmpEntries) {
      const fullPath = path.join(TEMP_UPLOAD_DIR, name);
      const st = await fsp.stat(fullPath).catch(() => null);
      if (st && st.mtimeMs < cutoff) {
        await fsp.unlink(fullPath).catch(() => {});
      }
    }
  } catch {
    // non-fatal background cleanup
  }
}

// In-memory O(1) quota cache (invalidated on write/delete)
const quotaCache = new Map();
function invalidateQuotaCache(userId) {
  quotaCache.delete(userId);
}

function getQuotaForUser(userId) {
  const cached = quotaCache.get(userId);
  if (cached && Date.now() - cached.cachedAt < 30_000) {
    return cached.data;
  }
  const user = stmts.getUserById.get(userId);
  const stats = stmts.getQuotaStats.get(userId);
  const data = {
    usedBytes: stats.used_bytes || 0,
    totalBytes: user?.quota_bytes || DEFAULT_QUOTA_BYTES,
    fileCount: stats.file_count || 0,
    folderCount: stats.folder_count || 0
  };
  quotaCache.set(userId, { data, cachedAt: Date.now() });
  return data;
}

function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const derived = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${derived}`;
}

function verifyPassword(password, storedHash) {
  const parts = String(storedHash).split(':');
  if (parts.length !== 2) return false;
  const [salt, expectedHex] = parts;
  const derived = crypto.scryptSync(password, salt, 64);
  const expected = Buffer.from(expectedHex, 'hex');
  if (derived.length !== expected.length) return false;
  return crypto.timingSafeEqual(derived, expected);
}

function signSessionToken(user) {
  const payload = Buffer.from(
    JSON.stringify({
      sub: user.id,
      username: user.username,
      role: user.role,
      exp: Date.now() + 30 * 24 * 60 * 60 * 1000
    })
  ).toString('base64url');
  const sig = crypto.createHmac('sha256', TOKEN_SECRET).update(payload).digest('base64url');
  return `${payload}.${sig}`;
}

function verifySessionToken(token) {
  if (!token || typeof token !== 'string') return null;
  const dotIdx = token.indexOf('.');
  if (dotIdx <= 0) return null;
  const payload = token.slice(0, dotIdx);
  const sig = token.slice(dotIdx + 1);
  const expectedSig = crypto.createHmac('sha256', TOKEN_SECRET).update(payload).digest('base64url');
  const sigBuf = Buffer.from(sig);
  const expectedBuf = Buffer.from(expectedSig);
  if (sigBuf.length !== expectedBuf.length || !crypto.timingSafeEqual(sigBuf, expectedBuf)) {
    return null;
  }
  try {
    const parsed = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    if (!parsed.sub || typeof parsed.exp !== 'number' || parsed.exp < Date.now()) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

async function resolveUserStoragePath(userId, storageKey) {
  const safeUserId = String(userId).replace(/[^a-zA-Z0-9_-]/g, '');
  const userBase = path.resolve(STORAGE_ROOT, safeUserId);
  await fsp.mkdir(userBase, { recursive: true });
  const safeKey = path.basename(String(storageKey));
  if (!safeKey || safeKey === '.' || safeKey === '..') {
    throw new Error('Invalid storage key');
  }
  const resolved = path.resolve(userBase, safeKey);
  if (!resolved.startsWith(userBase + path.sep)) {
    throw new Error('Path traversal rejected');
  }
  return resolved;
}

function sanitizeFileName(name) {
  const raw = String(name || 'Untitled')
    .replace(/[\r\n\0/\\]/g, '_')
    .trim();
  if (!raw || raw === '.' || raw === '..') return 'Untitled';
  if (raw.length <= 200) return raw;
  const extIdx = raw.lastIndexOf('.');
  if (extIdx > 0 && raw.length - extIdx <= 16) {
    const ext = raw.slice(extIdx);
    return raw.slice(0, 200 - ext.length) + ext;
  }
  return raw.slice(0, 200);
}

function escapeLikePattern(term) {
  return String(term).replace(/[\\%_]/g, (ch) => `\\${ch}`);
}

function escapeHtml(text) {
  return String(text || '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function getBaseUrl(req) {
  if (PUBLIC_URL) return PUBLIC_URL;
  const proto = req.headers['x-forwarded-proto'] || req.protocol || 'http';
  const host = req.headers['x-forwarded-host'] || req.headers.host || `localhost:${PORT}`;
  return `${proto}://${host}`;
}

function serializeFileRow(row, req) {
  const share = stmts.getShareByFileId.get(row.id, Date.now());
  return {
    id: row.id,
    parentId: row.parent_id,
    name: row.name,
    isFolder: row.is_folder === 1,
    mimeType: row.mime_type,
    sizeBytes: row.size_bytes,
    isStarred: row.is_starred === 1,
    isSpam: row.is_spam === 1,
    spamAt: row.spam_at ?? null,
    isTrashed: row.is_trashed === 1,
    trashedAt: row.trashed_at,
    version: row.version,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    shareToken: share ? share.token : null,
    shareUrl: share ? `${getBaseUrl(req)}/s/${share.token}` : null
  };
}

function requireAuth(req, res, next) {
  const authHeader = req.headers.authorization || '';
  const token = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
  const session = verifySessionToken(token);
  if (!session) {
    return res.status(401).json({ error: 'Unauthorized' });
  }
  const user = stmts.getUserById.get(session.sub);
  if (!user) {
    return res.status(401).json({ error: 'User not found' });
  }
  req.user = user;
  next();
}

function isDescendantFolder(userId, targetFolderId, sourceFolderId) {
  let cursor = targetFolderId;
  const visited = new Set();
  while (cursor) {
    if (cursor === sourceFolderId) return true;
    if (visited.has(cursor)) break;
    visited.add(cursor);
    const row = stmts.getParentId.get(cursor, userId);
    cursor = row?.parent_id || null;
  }
  return false;
}

async function deleteFileTree(userId, fileId) {
  const item = stmts.getFileByIdUser.get(fileId, userId);
  if (!item) return;
  if (item.is_folder === 1) {
    const children = stmts.getChildrenIds.all(fileId, userId);
    for (const child of children) {
      await deleteFileTree(userId, child.id);
    }
  } else if (item.storage_key) {
    try {
      const diskPath = await resolveUserStoragePath(userId, item.storage_key);
      await fsp.unlink(diskPath).catch(() => {});
    } catch {
      // ignore missing file cleanup
    }
  }
  stmts.deleteFileByIdUser.run(fileId, userId);
}

function collectSubtreeIds(userId, rootId) {
  const ids = [];
  const queue = [rootId];
  const seen = new Set();
  while (queue.length > 0) {
    const current = queue.shift();
    if (!current || seen.has(current)) continue;
    seen.add(current);
    ids.push(current);
    const children = stmts.getChildrenIds.all(current, userId);
    for (const c of children) {
      queue.push(c.id);
    }
  }
  return ids;
}

function setFolderTreeTrashState(userId, itemId, trashed, now) {
  const item = stmts.getFileByIdUser.get(itemId, userId);
  if (!item) return;
  if (trashed) {
    const subtreeIds = item.is_folder === 1 ? collectSubtreeIds(userId, itemId) : [itemId];
    for (const id of subtreeIds) {
      db.prepare(`
        UPDATE files
        SET is_trashed = 1,
            trashed_at = COALESCE(trashed_at, ?),
            version = version + 1,
            updated_at = ?
        WHERE id = ? AND user_id = ?
      `).run(now, now, id, userId);
    }
  } else {
    // If restoring an item whose parent is still trashed, move it to Root so it remains reachable
    let nextParentId = item.parent_id;
    if (nextParentId) {
      const parent = stmts.getFileByIdUser.get(nextParentId, userId);
      if (!parent || parent.is_trashed === 1) {
        nextParentId = null;
      }
    }
    db.prepare(`
      UPDATE files
      SET is_trashed = 0,
          trashed_at = NULL,
          parent_id = ?,
          version = version + 1,
          updated_at = ?
      WHERE id = ? AND user_id = ?
    `).run(nextParentId, now, itemId, userId);

    if (item.is_folder === 1) {
      const descendants = collectSubtreeIds(userId, itemId).slice(1);
      for (const id of descendants) {
        db.prepare(`
          UPDATE files
          SET is_trashed = 0,
              trashed_at = NULL,
              version = version + 1,
              updated_at = ?
          WHERE id = ? AND user_id = ?
        `).run(now, id, userId);
      }
    }
  }
}

function setFolderTreeSpamState(userId, itemId, spam, now) {
  const item = stmts.getFileByIdUser.get(itemId, userId);
  if (!item) return;
  if (spam) {
    const subtreeIds = item.is_folder === 1 ? collectSubtreeIds(userId, itemId) : [itemId];
    for (const id of subtreeIds) {
      db.prepare(`
        UPDATE files
        SET is_spam = 1,
            spam_at = COALESCE(spam_at, ?),
            is_trashed = 0,
            trashed_at = NULL,
            version = version + 1,
            updated_at = ?
        WHERE id = ? AND user_id = ?
      `).run(now, now, id, userId);
    }
  } else {
    let nextParentId = item.parent_id;
    if (nextParentId) {
      const parent = stmts.getFileByIdUser.get(nextParentId, userId);
      if (!parent || parent.is_trashed === 1 || parent.is_spam === 1) {
        nextParentId = null;
      }
    }
    db.prepare(`
      UPDATE files
      SET is_spam = 0,
          spam_at = NULL,
          parent_id = ?,
          version = version + 1,
          updated_at = ?
      WHERE id = ? AND user_id = ?
    `).run(nextParentId, now, itemId, userId);

    if (item.is_folder === 1) {
      const descendants = collectSubtreeIds(userId, itemId).slice(1);
      for (const id of descendants) {
        db.prepare(`
          UPDATE files
          SET is_spam = 0,
              spam_at = NULL,
              version = version + 1,
              updated_at = ?
          WHERE id = ? AND user_id = ?
        `).run(now, id, userId);
      }
    }
  }
}

const app = express();
app.set('trust proxy', 1);
app.disable('x-powered-by');

// Lightweight built-in gzip response helper for JSON/text/HTML payloads
function sendCompressedJson(req, res, statusCode, payload) {
  const json = JSON.stringify(payload);
  res.status(statusCode);
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  const accept = String(req.headers['accept-encoding'] || '');
  if (json.length > 1024 && accept.includes('gzip')) {
    zlib.gzip(json, (err, compressed) => {
      if (res.writableEnded) return;
      if (err) {
        return res.send(json);
      }
      res.setHeader('Content-Encoding', 'gzip');
      res.setHeader('Vary', 'Accept-Encoding');
      res.send(compressed);
    });
  } else {
    res.send(json);
  }
}

app.use(express.json({ limit: '10mb' }));
app.use(express.text({ type: ['text/*', 'application/json', 'application/javascript'], limit: '10mb' }));

const upload = multer({
  storage: multer.diskStorage({
    destination: (_req, _file, cb) => cb(null, TEMP_UPLOAD_DIR),
    filename: (_req, _file, cb) => cb(null, `${crypto.randomUUID()}.part`)
  }),
  limits: {
    fileSize: 1024 * 1024 * 1024 // 1 GB per upload
  }
});

// Health & Server Diagnostics
app.get('/api/health', (_req, res) => {
  res.json({
    ok: true,
    name: 'PocketDrive Server',
    version: '1.1.0',
    engine: 'node:sqlite-wal',
    uptimeSec: Math.round(process.uptime())
  });
});

app.get('/api/auth/status', (_req, res) => {
  const adminCount = stmts.getAdminCount.get().cnt;
  res.json({
    needsAdminSetup: adminCount === 0 && ENV_ADMIN_PASSCODE.length === 0,
    passcodeConfigured: ENV_ADMIN_PASSCODE.length > 0
  });
});

app.post('/api/auth/register', (req, res) => {
  const username = String(req.body?.username || '').trim().toLowerCase();
  const displayName = String(req.body?.displayName || username).trim();
  const password = String(req.body?.password || '');
  const adminPasscode = String(req.body?.adminPasscode || '');

  if (!/^[a-z0-9_.-]{3,32}$/.test(username)) {
    return res.status(400).json({ error: 'Username must be 3-32 characters (letters, numbers, _, ., -).' });
  }
  if (password.length < 6) {
    return res.status(400).json({ error: 'Password must be at least 6 characters.' });
  }

  const passwordHash = hashPassword(password);
  const createdAt = Date.now();
  const userId = crypto.randomUUID();
  let createdRole = 'user';

  db.exec('BEGIN IMMEDIATE');
  try {
    const existing = stmts.getUserByUsername.get(username);
    if (existing) {
      db.exec('ROLLBACK');
      return res.status(409).json({ error: 'Username already exists.' });
    }

    const adminCount = stmts.getAdminCount.get().cnt;
    if (adminCount === 0) {
      if (ENV_ADMIN_PASSCODE && adminPasscode !== ENV_ADMIN_PASSCODE) {
        db.exec('ROLLBACK');
        return res.status(403).json({ error: 'Valid ADMIN_PASSCODE is required to claim the admin account.' });
      }
      createdRole = 'admin';
    }

    stmts.insertUser.run(
      userId,
      username,
      displayName || username,
      passwordHash,
      createdRole,
      DEFAULT_QUOTA_BYTES,
      createdAt
    );
    db.exec('COMMIT');
  } catch (err) {
    try { db.exec('ROLLBACK'); } catch {}
    return res.status(500).json({ error: err.message || 'Registration failed.' });
  }

  const user = {
    id: userId,
    username,
    display_name: displayName || username,
    role: createdRole
  };

  const token = signSessionToken(user);
  res.status(201).json({
    token,
    user: {
      id: user.id,
      username: user.username,
      displayName: user.display_name,
      role: user.role
    }
  });
});

app.post('/api/auth/login', (req, res) => {
  const username = String(req.body?.username || '').trim().toLowerCase();
  const password = String(req.body?.password || '');
  const user = stmts.getUserByUsername.get(username);
  if (!user || !verifyPassword(password, user.password_hash)) {
    return res.status(401).json({ error: 'Invalid username or password.' });
  }
  const token = signSessionToken(user);
  res.json({
    token,
    user: {
      id: user.id,
      username: user.username,
      displayName: user.display_name,
      role: user.role
    }
  });
});

app.post('/api/auth/pair-token', requireAuth, async (req, res) => {
  db.prepare('DELETE FROM pair_codes WHERE expires_at < ?').run(Date.now());
  const code = crypto.randomBytes(20).toString('base64url');
  const expiresAt = Date.now() + 5 * 60 * 1000;
  db.prepare('INSERT INTO pair_codes (code, user_id, expires_at) VALUES (?, ?, ?)').run(code, req.user.id, expiresAt);

  const payload = JSON.stringify({
    type: 'pocketdrive_pair',
    url: getBaseUrl(req),
    pairCode: code
  });
  const qrDataUrl = await QRCode.toDataURL(payload, { margin: 2, width: 260 });
  res.json({ pairCode: code, expiresAt, payload, qrDataUrl });
});

app.post('/api/auth/pair-exchange', (req, res) => {
  const pairCode = String(req.body?.pairCode || '').trim();
  if (!pairCode) {
    return res.status(401).json({ error: 'Pairing code expired or invalid.' });
  }
  const now = Date.now();
  let redeemed = null;
  db.exec('BEGIN IMMEDIATE');
  try {
    const record = db.prepare('SELECT * FROM pair_codes WHERE code = ?').get(pairCode);
    if (record) {
      db.prepare('DELETE FROM pair_codes WHERE code = ?').run(pairCode);
      if (record.expires_at >= now) {
        redeemed = record;
      }
    }
    db.exec('COMMIT');
  } catch (err) {
    try { db.exec('ROLLBACK'); } catch {}
    return res.status(500).json({ error: err.message || 'Pair exchange failed.' });
  }
  if (!redeemed) {
    return res.status(401).json({ error: 'Pairing code expired or invalid.' });
  }
  const user = stmts.getUserById.get(redeemed.user_id);
  if (!user) {
    return res.status(404).json({ error: 'User not found.' });
  }
  const token = signSessionToken(user);
  res.json({
    token,
    user: {
      id: user.id,
      username: user.username,
      displayName: user.display_name,
      role: user.role
    }
  });
});

app.get('/api/quota', requireAuth, (req, res) => {
  res.json(getQuotaForUser(req.user.id));
});

app.get('/api/users/me', requireAuth, (req, res) => {
  res.json({
    id: req.user.id,
    username: req.user.username,
    displayName: req.user.display_name,
    role: req.user.role,
    quota: getQuotaForUser(req.user.id)
  });
});

app.patch('/api/users/me', requireAuth, (req, res) => {
  const displayName = String(req.body?.displayName || '').trim().slice(0, 64);
  if (displayName.length < 2) {
    return res.status(400).json({ error: 'Display name must be at least 2 characters.' });
  }
  stmts.updateUserDisplayName.run(displayName, req.user.id);
  const updated = stmts.getUserById.get(req.user.id);
  res.json({
    id: updated.id,
    username: updated.username,
    displayName: updated.display_name,
    role: updated.role
  });
});

// High-performance file listing with optional delta sync (`since`) and pagination (`limit`, `offset`)
app.get('/api/files', requireAuth, (req, res) => {
  const parentId = req.query.parentId ? String(req.query.parentId) : null;
  const starred = req.query.starred === 'true';
  const spam = req.query.spam === 'true';
  const trashed = req.query.trashed === 'true';
  const shared = req.query.shared === 'true';
  const recent = req.query.recent === 'true';
  const all = req.query.all === 'true';
  const search = String(req.query.search || '').trim();
  const mimePrefix = String(req.query.mimePrefix || '').trim();
  const since = Number.parseInt(String(req.query.since || '0'), 10) || 0;
  const limit = Math.min(Math.max(Number.parseInt(String(req.query.limit || '500'), 10) || 500, 1), 2000);
  const offset = Math.max(Number.parseInt(String(req.query.offset || '0'), 10) || 0, 0);

  let sql = 'SELECT f.* FROM files f WHERE f.user_id = ?';
  const params = [req.user.id];

  if (since > 0) {
    sql += ' AND f.updated_at >= ?';
    params.push(since);
  }
  if (spam) {
    sql += ' AND f.is_spam = 1 AND f.is_trashed = 0';
  } else if (trashed) {
    sql += ' AND f.is_trashed = 1';
  } else if (!all) {
    sql += ' AND f.is_trashed = 0 AND f.is_spam = 0';
  }

  if (starred) sql += ' AND f.is_starred = 1';
  if (shared) sql += ' AND EXISTS (SELECT 1 FROM shares s WHERE s.file_id = f.id AND (s.expires_at IS NULL OR s.expires_at > ?))';
  if (shared) params.push(Date.now());
  if (!all && !starred && !spam && !trashed && !shared && !recent && !search && !mimePrefix) {
    if (parentId === null) {
      sql += ' AND f.parent_id IS NULL';
    } else {
      sql += ' AND f.parent_id = ?';
      params.push(parentId);
    }
  } else if (parentId !== null && !all && !search) {
    sql += ' AND f.parent_id = ?';
    params.push(parentId);
  }

  if (search) {
    sql += " AND LOWER(f.name) LIKE ? ESCAPE '\\'";
    params.push(`%${escapeLikePattern(search.toLowerCase())}%`);
  }
  if (mimePrefix) {
    if (mimePrefix === 'folder') {
      sql += ' AND f.is_folder = 1';
    } else {
      sql += " AND f.is_folder = 0 AND f.mime_type LIKE ? ESCAPE '\\'";
      params.push(`${escapeLikePattern(mimePrefix)}%`);
    }
  }

  sql += recent
    ? ' ORDER BY f.updated_at DESC LIMIT ? OFFSET ?'
    : ' ORDER BY f.is_folder DESC, f.updated_at DESC LIMIT ? OFFSET ?';
  params.push(limit, offset);

  const rows = db.prepare(sql).all(...params);
  sendCompressedJson(req, res, 200, {
    items: rows.map((r) => serializeFileRow(r, req)),
    serverTime: Date.now()
  });
});

app.post('/api/folders', requireAuth, (req, res) => {
  const id = req.body?.id ? String(req.body.id) : crypto.randomUUID();
  const name = sanitizeFileName(req.body?.name || 'Untitled folder');
  const parentId = req.body?.parentId ? String(req.body.parentId) : null;

  if (parentId === id) {
    return res.status(400).json({ error: 'Folder cannot be its own parent.' });
  }
  if (parentId && !stmts.getActiveFolderByIdUser.get(parentId, req.user.id)) {
    return res.status(404).json({ error: 'Parent folder not found.' });
  }

  const anyOwner = stmts.getFileByIdAnyUser.get(id);
  if (anyOwner && anyOwner.user_id !== req.user.id) {
    return res.status(409).json({ error: 'Item identifier belongs to another account.' });
  }

  const existing = stmts.getFileByIdUser.get(id, req.user.id);
  if (existing) {
    return res.json(serializeFileRow(existing, req));
  }

  const now = Date.now();
  db.prepare(`
    INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, is_starred, is_trashed, version, created_at, updated_at)
    VALUES (?, ?, ?, ?, 1, 'inode/directory', 0, 0, 0, 1, ?, ?)
  `).run(id, req.user.id, parentId, name, now, now);

  invalidateQuotaCache(req.user.id);
  const created = stmts.getFileByIdUser.get(id, req.user.id);
  res.status(201).json(serializeFileRow(created, req));
});

// Single-request streaming multipart upload (async disk move)
app.post('/api/files/upload', requireAuth, upload.single('file'), async (req, res) => {
  if (!req.file) {
    return res.status(400).json({ error: 'No file uploaded.' });
  }

  const cleanupTemp = async () => {
    await fsp.unlink(req.file.path).catch(() => {});
  };

  try {
    const id = req.body?.id ? String(req.body.id) : crypto.randomUUID();
    const anyOwner = stmts.getFileByIdAnyUser.get(id);
    if (anyOwner && anyOwner.user_id !== req.user.id) {
      await cleanupTemp();
      return res.status(409).json({ error: 'Item identifier belongs to another account.' });
    }
    const existing = stmts.getFileByIdUser.get(id, req.user.id);
    if (existing?.is_folder === 1) {
      await cleanupTemp();
      return res.status(400).json({ error: 'Cannot overwrite a folder with a file.' });
    }

    invalidateQuotaCache(req.user.id);
    const quota = getQuotaForUser(req.user.id);
    const replacedBytes = existing ? existing.size_bytes : 0;
    if (quota.usedBytes - replacedBytes + req.file.size > quota.totalBytes) {
      await cleanupTemp();
      return res.status(507).json({ error: 'Storage quota exceeded.' });
    }

    const name = sanitizeFileName(req.body?.name || req.file.originalname || 'Uploaded file');
    const parentId = req.body?.parentId ? String(req.body.parentId) : null;
    const mimeType = String(req.body?.mimeType || req.file.mimetype || 'application/octet-stream').slice(0, 128);

    if (parentId && !stmts.getActiveFolderByIdUser.get(parentId, req.user.id)) {
      await cleanupTemp();
      return res.status(404).json({ error: 'Parent folder not found.' });
    }

    const storageKey = existing?.storage_key || `${id}.bin`;
    const destPath = await resolveUserStoragePath(req.user.id, storageKey);
    await moveFileSafe(req.file.path, destPath);

    const now = Date.now();
    if (existing) {
      db.prepare(`
        UPDATE files SET name = ?, mime_type = ?, size_bytes = ?, storage_key = ?, version = version + 1, updated_at = ?
        WHERE id = ? AND user_id = ?
      `).run(name, mimeType, req.file.size, storageKey, now, id, req.user.id);
    } else {
      db.prepare(`
        INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
        VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 0, 1, ?, ?)
      `).run(id, req.user.id, parentId, name, mimeType, req.file.size, storageKey, now, now);
    }

    invalidateQuotaCache(req.user.id);
    const row = stmts.getFileByIdUser.get(id, req.user.id);
    res.status(201).json(serializeFileRow(row, req));
  } catch (err) {
    await cleanupTemp();
    res.status(500).json({ error: err.message || 'Upload failed.' });
  }
});

// Resumable chunked upload endpoints for large files
app.post('/api/files/upload-init', requireAuth, async (req, res) => {
  const fileId = req.body?.id ? String(req.body.id) : crypto.randomUUID();
  const anyOwner = stmts.getFileByIdAnyUser.get(fileId);
  if (anyOwner && anyOwner.user_id !== req.user.id) {
    return res.status(409).json({ error: 'Item identifier belongs to another account.' });
  }
  const existing = stmts.getFileByIdUser.get(fileId, req.user.id);
  if (existing?.is_folder === 1) {
    return res.status(400).json({ error: 'Cannot overwrite a folder with a file.' });
  }

  const name = sanitizeFileName(req.body?.name || 'Uploaded file');
  const parentId = req.body?.parentId ? String(req.body.parentId) : null;
  const mimeType = String(req.body?.mimeType || 'application/octet-stream').slice(0, 128);
  const totalBytes = Number(req.body?.totalBytes || 0);
  if (!Number.isFinite(totalBytes) || totalBytes < 0) {
    return res.status(400).json({ error: 'Invalid totalBytes.' });
  }

  invalidateQuotaCache(req.user.id);
  const quota = getQuotaForUser(req.user.id);
  const replacedBytes = existing ? existing.size_bytes : 0;
  if (quota.usedBytes - replacedBytes + totalBytes > quota.totalBytes) {
    return res.status(507).json({ error: 'Storage quota exceeded.' });
  }
  if (parentId && !stmts.getActiveFolderByIdUser.get(parentId, req.user.id)) {
    return res.status(404).json({ error: 'Parent folder not found.' });
  }

  const uploadId = crypto.randomUUID();
  const tempPath = path.join(TEMP_UPLOAD_DIR, `${uploadId}.chunked`);
  await fsp.writeFile(tempPath, Buffer.alloc(0));

  db.prepare(`
    INSERT INTO upload_sessions (id, user_id, file_id, parent_id, name, mime_type, total_bytes, received_bytes, temp_path, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
  `).run(uploadId, req.user.id, fileId, parentId, name, mimeType, totalBytes, tempPath, Date.now());

  res.status(201).json({ uploadId, fileId, receivedBytes: 0 });
});

app.put(
  '/api/files/upload-chunk/:uploadId',
  requireAuth,
  express.raw({ type: 'application/octet-stream', limit: '32mb' }),
  async (req, res) => {
    const uploadId = req.params.uploadId;
    try {
      const result = await runWithUploadLock(uploadId, async () => {
        const session = db.prepare('SELECT * FROM upload_sessions WHERE id = ? AND user_id = ?').get(uploadId, req.user.id);
        if (!session) return { status: 404, body: { error: 'Upload session not found.' } };
        const chunk = Buffer.isBuffer(req.body) ? req.body : Buffer.alloc(0);

        invalidateQuotaCache(req.user.id);
        const quota = getQuotaForUser(req.user.id);
        const existing = stmts.getFileByIdUser.get(session.file_id, req.user.id);
        const replacedBytes = existing ? existing.size_bytes : 0;
        const projectedTotal = session.received_bytes + chunk.length;
        if (quota.usedBytes - replacedBytes + projectedTotal > quota.totalBytes) {
          return { status: 507, body: { error: 'Storage quota exceeded.' } };
        }

        await fsp.appendFile(session.temp_path, chunk);
        db.prepare('UPDATE upload_sessions SET received_bytes = received_bytes + ? WHERE id = ?').run(chunk.length, session.id);
        const updated = db.prepare('SELECT received_bytes FROM upload_sessions WHERE id = ?').get(session.id);
        return { status: 200, body: { uploadId: session.id, fileId: session.file_id, receivedBytes: updated?.received_bytes ?? projectedTotal } };
      });
      res.status(result.status).json(result.body);
    } catch (err) {
      res.status(500).json({ error: err.message || 'Chunk append failed.' });
    }
  }
);

app.post('/api/files/upload-complete/:uploadId', requireAuth, async (req, res) => {
  const uploadId = req.params.uploadId;
  try {
    const result = await runWithUploadLock(uploadId, async () => {
      let session = null;
      db.exec('BEGIN IMMEDIATE');
      try {
        session = db.prepare('SELECT * FROM upload_sessions WHERE id = ? AND user_id = ?').get(uploadId, req.user.id);
        if (session) {
          db.prepare('DELETE FROM upload_sessions WHERE id = ?').run(session.id);
        }
        db.exec('COMMIT');
      } catch (e) {
        try { db.exec('ROLLBACK'); } catch {}
        throw e;
      }

      if (!session) return { status: 404, body: { error: 'Upload session not found.' } };

      const stat = await fsp.stat(session.temp_path).catch(() => null);
      if (!stat) return { status: 404, body: { error: 'Upload temporary data missing.' } };

      const existing = stmts.getFileByIdUser.get(session.file_id, req.user.id);
      if (existing?.is_folder === 1) {
        await fsp.unlink(session.temp_path).catch(() => {});
        return { status: 400, body: { error: 'Cannot overwrite a folder with a file.' } };
      }

      invalidateQuotaCache(req.user.id);
      const quota = getQuotaForUser(req.user.id);
      const replacedBytes = existing ? existing.size_bytes : 0;
      if (quota.usedBytes - replacedBytes + stat.size > quota.totalBytes) {
        await fsp.unlink(session.temp_path).catch(() => {});
        return { status: 507, body: { error: 'Storage quota exceeded.' } };
      }

      const storageKey = existing?.storage_key || `${session.file_id}.bin`;
      const destPath = await resolveUserStoragePath(req.user.id, storageKey);
      await moveFileSafe(session.temp_path, destPath);

      const now = Date.now();
      if (existing) {
        db.prepare(`
          UPDATE files SET name = ?, mime_type = ?, size_bytes = ?, storage_key = ?, version = version + 1, updated_at = ?
          WHERE id = ? AND user_id = ?
        `).run(session.name, session.mime_type, stat.size, storageKey, now, session.file_id, req.user.id);
      } else {
        db.prepare(`
          INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
          VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 0, 1, ?, ?)
        `).run(session.file_id, req.user.id, session.parent_id, session.name, session.mime_type, stat.size, storageKey, now, now);
      }

      invalidateQuotaCache(req.user.id);
      const row = stmts.getFileByIdUser.get(session.file_id, req.user.id);
      return { status: 201, body: serializeFileRow(row, req) };
    });
    res.status(result.status).json(result.body);
  } catch (err) {
    res.status(500).json({ error: err.message || 'Upload completion failed.' });
  }
});

// Snapshot current file content into file_versions before overwriting (keeps latest 10 versions)
async function snapshotFileVersion(item) {
  if (!item || item.is_folder === 1 || !item.storage_key) return null;
  const srcPath = await resolveUserStoragePath(item.user_id, item.storage_key);
  try {
    await fsp.access(srcPath);
  } catch {
    return null;
  }
  const versionId = crypto.randomUUID();
  const versionKey = `${item.id}_v${item.version}_${versionId.slice(0, 8)}.ver`;
  const destPath = await resolveUserStoragePath(item.user_id, versionKey);
  await fsp.copyFile(srcPath, destPath);
  db.prepare(`
    INSERT INTO file_versions (id, file_id, user_id, version, storage_key, size_bytes, mime_type, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
  `).run(versionId, item.id, item.user_id, item.version, versionKey, item.size_bytes, item.mime_type, Date.now());

  const oldVersions = db.prepare(`
    SELECT id, storage_key FROM file_versions
    WHERE file_id = ? AND user_id = ?
    ORDER BY version DESC, created_at DESC
    LIMIT -1 OFFSET 10
  `).all(item.id, item.user_id);
  for (const old of oldVersions) {
    try {
      const p = await resolveUserStoragePath(item.user_id, old.storage_key);
      await fsp.unlink(p).catch(() => {});
    } catch { /* ignore */ }
    db.prepare('DELETE FROM file_versions WHERE id = ?').run(old.id);
  }
  return versionId;
}

// Update text/note content (async write with optional optimistic-concurrency baseVersion & version snapshot)
app.put('/api/files/:id/content', requireAuth, async (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item || item.is_folder === 1) return res.status(404).json({ error: 'File not found.' });

  const baseVersionHeader = req.headers['if-match'] || req.query?.baseVersion;
  if (baseVersionHeader !== undefined && baseVersionHeader !== '') {
    const cleaned = Number.parseInt(String(baseVersionHeader).replace(/[^0-9]/g, ''), 10);
    if (Number.isFinite(cleaned) && cleaned !== item.version) {
      return res.status(409).json({
        error: 'Version conflict detected on server.',
        conflict: true,
        serverVersion: item.version,
        serverItem: serializeFileRow(item, req)
      });
    }
  }

  await snapshotFileVersion(item);

  const contentText = typeof req.body === 'string' ? req.body : JSON.stringify(req.body || {});
  const storageKey = item.storage_key || `${item.id}.bin`;
  const destPath = await resolveUserStoragePath(req.user.id, storageKey);
  const buf = Buffer.from(contentText, 'utf8');
  await fsp.writeFile(destPath, buf);

  db.prepare(`
    UPDATE files SET size_bytes = ?, storage_key = ?, version = version + 1, updated_at = ?
    WHERE id = ? AND user_id = ?
  `).run(buf.length, storageKey, Date.now(), item.id, req.user.id);

  invalidateQuotaCache(req.user.id);
  const updated = stmts.getFileByIdUser.get(item.id, req.user.id);
  res.json(serializeFileRow(updated, req));
});

// List saved versions for a file
app.get('/api/files/:id/versions', requireAuth, (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item || item.is_folder === 1) return res.status(404).json({ error: 'File not found.' });
  const rows = db.prepare(`
    SELECT id, file_id, version, size_bytes, mime_type, created_at
    FROM file_versions
    WHERE file_id = ? AND user_id = ?
    ORDER BY version DESC, created_at DESC
  `).all(item.id, req.user.id);
  res.json({
    fileId: item.id,
    currentVersion: item.version,
    versions: rows.map((r) => ({
      id: r.id,
      fileId: r.file_id,
      version: r.version,
      sizeBytes: r.size_bytes,
      mimeType: r.mime_type,
      createdAt: r.created_at
    }))
  });
});

// Restore an older version (snapshots current version first so restores are non-destructive)
app.post('/api/files/:id/versions/:versionId/restore', requireAuth, async (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item || item.is_folder === 1) return res.status(404).json({ error: 'File not found.' });

  const ver = db.prepare(`
    SELECT * FROM file_versions WHERE id = ? AND file_id = ? AND user_id = ?
  `).get(req.params.versionId, item.id, req.user.id);
  if (!ver) return res.status(404).json({ error: 'Version not found.' });

  const verPath = await resolveUserStoragePath(req.user.id, ver.storage_key);
  try {
    await fsp.access(verPath);
  } catch {
    return res.status(404).json({ error: 'Version data missing on disk.' });
  }

  await snapshotFileVersion(item);

  const storageKey = item.storage_key || `${item.id}.bin`;
  const destPath = await resolveUserStoragePath(req.user.id, storageKey);
  await fsp.copyFile(verPath, destPath);
  const stat = await fsp.stat(destPath);

  db.prepare(`
    UPDATE files SET size_bytes = ?, mime_type = ?, storage_key = ?, version = version + 1, updated_at = ?
    WHERE id = ? AND user_id = ?
  `).run(stat.size, ver.mime_type, storageKey, Date.now(), item.id, req.user.id);

  invalidateQuotaCache(req.user.id);
  const updated = stmts.getFileByIdUser.get(item.id, req.user.id);
  res.json(serializeFileRow(updated, req));
});

// Duplicate / Make a copy
app.post('/api/files/:id/copy', requireAuth, async (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item || item.is_folder === 1 || !item.storage_key) {
    return res.status(404).json({ error: 'File not found.' });
  }
  const quota = getQuotaForUser(req.user.id);
  if (quota.usedBytes + item.size_bytes > quota.totalBytes) {
    return res.status(507).json({ error: 'Storage quota exceeded.' });
  }
  const copyId = req.body?.id ? String(req.body.id) : crypto.randomUUID();
  const anyOwner = stmts.getFileByIdAnyUser.get(copyId);
  if (anyOwner) {
    return res.status(409).json({ error: 'Copy identifier already exists.' });
  }
  const copyName = sanitizeFileName(req.body?.name || `Copy of ${item.name}`);
  const srcPath = await resolveUserStoragePath(req.user.id, item.storage_key);
  const copyKey = `${copyId}.bin`;
  const destPath = await resolveUserStoragePath(req.user.id, copyKey);
  await fsp.copyFile(srcPath, destPath);

  const now = Date.now();
  db.prepare(`
    INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
    VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 0, 1, ?, ?)
  `).run(copyId, req.user.id, item.parent_id, copyName, item.mime_type, item.size_bytes, copyKey, now, now);

  invalidateQuotaCache(req.user.id);
  const created = stmts.getFileByIdUser.get(copyId, req.user.id);
  res.status(201).json(serializeFileRow(created, req));
});

function parseRequestedQuality(req) {
  const raw = String(req.query?.quality || 'original').toLowerCase().trim();
  const quality = raw === 'high' || raw === 'medium' || raw === 'low' ? raw : 'original';
  const maxDimRaw = Number.parseInt(String(req.query?.maxDim || ''), 10);
  const maxDim = Number.isFinite(maxDimRaw) && maxDimRaw > 0 ? Math.min(maxDimRaw, 8192) : null;
  return { quality, maxDim };
}

function isResizableImageMime(mimeType) {
  const m = String(mimeType || '').toLowerCase();
  return m === 'image/jpeg' || m === 'image/jpg' || m === 'image/png' || m === 'image/webp';
}

function qualityDefaults(quality) {
  if (quality === 'low') return { maxDim: 800, jpegQuality: 62 };
  if (quality === 'medium') return { maxDim: 1280, jpegQuality: 74 };
  if (quality === 'high') return { maxDim: 2048, jpegQuality: 86 };
  return { maxDim: null, jpegQuality: 100 };
}

async function resolveAdaptiveVariantPath(diskPath, item, quality, maxDim) {
  if (quality === 'original' || !isResizableImageMime(item.mime_type)) {
    return { streamPath: diskPath, contentType: item.mime_type || 'application/octet-stream', resized: false, cacheStatus: 'bypass' };
  }
  const sharp = await getSharpIfAvailable();
  if (!sharp) {
    return { streamPath: diskPath, contentType: item.mime_type || 'application/octet-stream', resized: false, cacheStatus: 'unavailable' };
  }
  const preset = qualityDefaults(quality);
  const targetDim = maxDim || preset.maxDim || 1280;
  const userCacheDir = path.join(VARIANT_CACHE_DIR, item.user_id);
  await fsp.mkdir(userCacheDir, { recursive: true });
  const cacheFile = path.join(userCacheDir, `${item.id}_${quality}_${targetDim}_v${item.version}.jpg`);
  try {
    await fsp.access(cacheFile);
    return { streamPath: cacheFile, contentType: 'image/jpeg', resized: true, cacheStatus: 'hit' };
  } catch {
    // Cache miss — generate resized JPEG variant atomically
  }
  const tempFile = `${cacheFile}.${crypto.randomUUID().slice(0, 8)}.tmp`;
  try {
    await sharp(diskPath)
      .rotate()
      .resize({ width: targetDim, height: targetDim, fit: 'inside', withoutEnlargement: true })
      .jpeg({ quality: preset.jpegQuality, mozjpeg: true })
      .toFile(tempFile);
    await fsp.rename(tempFile, cacheFile);
    return { streamPath: cacheFile, contentType: 'image/jpeg', resized: true, cacheStatus: 'miss' };
  } catch {
    await fsp.unlink(tempFile).catch(() => {});
    return { streamPath: diskPath, contentType: item.mime_type || 'application/octet-stream', resized: false, cacheStatus: 'error' };
  }
}

async function streamFileWithRange(req, res, diskPath, item, inline = true) {
  const { quality, maxDim } = parseRequestedQuality(req);
  const variant = await resolveAdaptiveVariantPath(diskPath, item, quality, maxDim);
  const activePath = variant.streamPath;
  const stat = await fsp.stat(activePath);
  const fileSize = stat.size;
  const qualityTag = maxDim ? `${quality}-${maxDim}` : quality;
  const etag = `W/"${item.id}-v${item.version}-${fileSize}-${qualityTag}"`;

  res.setHeader('ETag', etag);
  res.setHeader('Cache-Control', 'private, max-age=300');
  res.setHeader('X-PocketDrive-Quality', quality);
  res.setHeader('X-PocketDrive-Resized', String(variant.resized));
  res.setHeader('X-PocketDrive-Variant-Cache', variant.cacheStatus);
  if (maxDim) {
    res.setHeader('X-PocketDrive-Requested-MaxDim', String(maxDim));
  }
  if (req.headers['if-none-match'] === etag && !req.headers.range) {
    return res.status(304).end();
  }

  const range = req.headers.range;
  res.setHeader('Accept-Ranges', 'bytes');
  res.setHeader('Content-Type', variant.contentType);
  res.setHeader('X-Content-Type-Options', 'nosniff');
  const disposition = inline ? 'inline' : 'attachment';
  const asciiName = item.name.replace(/[^\x20-\x7E]/g, '_').replace(/["\\]/g, '_');
  res.setHeader('Content-Disposition', `${disposition}; filename="${asciiName}"; filename*=UTF-8''${encodeURIComponent(item.name)}`);

  if (range) {
    if (fileSize === 0) {
      return res.status(416).setHeader('Content-Range', 'bytes */0').end();
    }
    const match = /^bytes=(\d*)-(\d*)$/.exec(String(range).trim());
    if (!match || (match[1] === '' && match[2] === '')) {
      return res.status(416).setHeader('Content-Range', `bytes */${fileSize}`).end();
    }
    let start;
    let end;
    if (match[1] === '') {
      // Suffix byte range: bytes=-N
      const suffix = Number.parseInt(match[2], 10);
      if (!Number.isFinite(suffix) || suffix <= 0) {
        return res.status(416).setHeader('Content-Range', `bytes */${fileSize}`).end();
      }
      start = Math.max(0, fileSize - suffix);
      end = fileSize - 1;
    } else {
      start = Number.parseInt(match[1], 10);
      end = match[2] !== '' ? Math.min(Number.parseInt(match[2], 10), fileSize - 1) : fileSize - 1;
    }
    if (!Number.isFinite(start) || !Number.isFinite(end) || start < 0 || start >= fileSize || start > end) {
      return res.status(416).setHeader('Content-Range', `bytes */${fileSize}`).end();
    }
    const chunkSize = end - start + 1;
    res.status(206);
    res.setHeader('Content-Range', `bytes ${start}-${end}/${fileSize}`);
    res.setHeader('Content-Length', chunkSize);
    const readStream = fs.createReadStream(activePath, { start, end, highWaterMark: 128 * 1024 });
    readStream.on('error', () => {
      if (!res.headersSent) res.status(500).end();
      else res.destroy();
    });
    res.on('close', () => readStream.destroy());
    readStream.pipe(res);
  } else {
    res.setHeader('Content-Length', fileSize);
    const readStream = fs.createReadStream(activePath, { highWaterMark: 128 * 1024 });
    readStream.on('error', () => {
      if (!res.headersSent) res.status(500).end();
      else res.destroy();
    });
    res.on('close', () => readStream.destroy());
    readStream.pipe(res);
  }
}

app.get('/api/files/:id/download', requireAuth, async (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item || item.is_folder === 1 || !item.storage_key) {
    return res.status(404).json({ error: 'File not found.' });
  }
  const diskPath = await resolveUserStoragePath(req.user.id, item.storage_key);
  try {
    await fsp.access(diskPath);
  } catch {
    return res.status(404).json({ error: 'Stored blob not found.' });
  }
  const inline = req.query.download !== '1';
  await streamFileWithRange(req, res, diskPath, item, inline);
});

app.patch('/api/files/:id', requireAuth, (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item) return res.status(404).json({ error: 'Item not found.' });

  const updates = [];
  const params = [];

  if (typeof req.body?.name === 'string') {
    updates.push('name = ?');
    params.push(sanitizeFileName(req.body.name));
  }
  if (req.body?.parentId !== undefined) {
    const newParentId = req.body.parentId ? String(req.body.parentId) : null;
    if (newParentId) {
      if (!stmts.getActiveFolderByIdUser.get(newParentId, req.user.id)) {
        return res.status(404).json({ error: 'Destination folder not found.' });
      }
      if (item.is_folder === 1 && isDescendantFolder(req.user.id, newParentId, item.id)) {
        return res.status(400).json({ error: 'Cannot move a folder into itself or a subfolder.' });
      }
    }
    updates.push('parent_id = ?');
    params.push(newParentId);
  }
  if (typeof req.body?.isStarred === 'boolean') {
    updates.push('is_starred = ?');
    params.push(req.body.isStarred ? 1 : 0);
  }

  const now = Date.now();
  db.exec('BEGIN IMMEDIATE');
  try {
    if (updates.length > 0) {
      updates.push('version = version + 1', 'updated_at = ?');
      params.push(now, item.id, req.user.id);
      db.prepare(`UPDATE files SET ${updates.join(', ')} WHERE id = ? AND user_id = ?`).run(...params);
    }
    if (typeof req.body?.isTrashed === 'boolean') {
      setFolderTreeTrashState(req.user.id, item.id, req.body.isTrashed, now);
    }
    if (typeof req.body?.isSpam === 'boolean') {
      setFolderTreeSpamState(req.user.id, item.id, req.body.isSpam, now);
    }
    db.exec('COMMIT');
  } catch (err) {
    try { db.exec('ROLLBACK'); } catch {}
    return res.status(500).json({ error: err.message || 'Update failed.' });
  }

  const updated = stmts.getFileByIdUser.get(item.id, req.user.id);
  res.json(serializeFileRow(updated, req));
});

// Transactional batch operations for instant multi-select actions
app.post('/api/files/batch', requireAuth, async (req, res) => {
  const ids = Array.isArray(req.body?.ids) ? [...new Set(req.body.ids.map(String))] : [];
  const action = String(req.body?.action || '');
  const targetParentId = req.body?.parentId ? String(req.body.parentId) : null;

  if (ids.length === 0) return res.status(400).json({ error: 'No item IDs provided.' });

  if (action === 'move' && targetParentId && !stmts.getActiveFolderByIdUser.get(targetParentId, req.user.id)) {
    return res.status(404).json({ error: 'Destination folder not found.' });
  }

  const now = Date.now();
  let processed = 0;

  if (action === 'delete') {
    for (const id of ids) {
      const exists = stmts.getFileByIdUser.get(id, req.user.id);
      if (!exists) continue;
      await deleteFileTree(req.user.id, id);
      processed++;
    }
    invalidateQuotaCache(req.user.id);
    return res.json({ processed });
  }

  db.exec('BEGIN IMMEDIATE');
  try {
    for (const id of ids) {
      const item = stmts.getFileByIdUser.get(id, req.user.id);
      if (!item) continue;
      if (action === 'star') {
        db.prepare('UPDATE files SET is_starred = 1, version = version + 1, updated_at = ? WHERE id = ? AND user_id = ?').run(now, id, req.user.id);
      } else if (action === 'unstar') {
        db.prepare('UPDATE files SET is_starred = 0, version = version + 1, updated_at = ? WHERE id = ? AND user_id = ?').run(now, id, req.user.id);
      } else if (action === 'trash') {
        setFolderTreeTrashState(req.user.id, id, true, now);
      } else if (action === 'restore') {
        setFolderTreeTrashState(req.user.id, id, false, now);
      } else if (action === 'spam') {
        setFolderTreeSpamState(req.user.id, id, true, now);
      } else if (action === 'unspam') {
        setFolderTreeSpamState(req.user.id, id, false, now);
      } else if (action === 'move') {
        if (!(item.is_folder === 1 && targetParentId && isDescendantFolder(req.user.id, targetParentId, id))) {
          db.prepare('UPDATE files SET parent_id = ?, version = version + 1, updated_at = ? WHERE id = ? AND user_id = ?').run(targetParentId, now, id, req.user.id);
        } else {
          continue;
        }
      } else {
        continue;
      }
      processed++;
    }
    db.exec('COMMIT');
  } catch (err) {
    try { db.exec('ROLLBACK'); } catch {}
    return res.status(500).json({ error: err.message || 'Batch action failed.' });
  }

  res.json({ processed });
});

app.delete('/api/files/:id', requireAuth, async (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item) return res.status(404).json({ error: 'Item not found.' });
  await deleteFileTree(req.user.id, item.id);
  invalidateQuotaCache(req.user.id);
  res.json({ deleted: true, id: item.id });
});

app.delete('/api/trash', requireAuth, async (req, res) => {
  const trashed = db.prepare('SELECT id FROM files WHERE user_id = ? AND is_trashed = 1').all(req.user.id);
  let emptied = 0;
  for (const row of trashed) {
    if (stmts.getFileByIdUser.get(row.id, req.user.id)) {
      await deleteFileTree(req.user.id, row.id);
      emptied++;
    }
  }
  invalidateQuotaCache(req.user.id);
  res.json({ emptied });
});

async function purgeExpiredTrashAndSpam(maxAgeDays = AUTO_PURGE_DAYS, userId = null) {
  const cutoff = Date.now() - Math.max(1, maxAgeDays) * 24 * 60 * 60 * 1000;
  const rows = userId
    ? db.prepare(`
        SELECT id, user_id FROM files
        WHERE user_id = ? AND ((is_trashed = 1 AND trashed_at IS NOT NULL AND trashed_at < ?)
           OR (is_spam = 1 AND spam_at IS NOT NULL AND spam_at < ?))
      `).all(userId, cutoff, cutoff)
    : db.prepare(`
        SELECT id, user_id FROM files
        WHERE (is_trashed = 1 AND trashed_at IS NOT NULL AND trashed_at < ?)
           OR (is_spam = 1 AND spam_at IS NOT NULL AND spam_at < ?)
      `).all(cutoff, cutoff);
  let purged = 0;
  for (const row of rows) {
    if (stmts.getFileByIdUser.get(row.id, row.user_id)) {
      await deleteFileTree(row.user_id, row.id);
      invalidateQuotaCache(row.user_id);
      purged++;
    }
  }
  return purged;
}

app.delete('/api/trash/expired', requireAuth, async (req, res) => {
  const days = Number.parseInt(String(req.query?.days || AUTO_PURGE_DAYS), 10);
  const purged = await purgeExpiredTrashAndSpam(Number.isFinite(days) && days > 0 ? days : AUTO_PURGE_DAYS, req.user.id);
  res.json({ purged });
});

app.delete('/api/spam', requireAuth, async (req, res) => {
  const spamRows = db.prepare('SELECT id FROM files WHERE user_id = ? AND is_spam = 1').all(req.user.id);
  let emptied = 0;
  for (const row of spamRows) {
    if (stmts.getFileByIdUser.get(row.id, req.user.id)) {
      await deleteFileTree(req.user.id, row.id);
      emptied++;
    }
  }
  invalidateQuotaCache(req.user.id);
  res.json({ emptied });
});

app.get('/api/shares', requireAuth, (req, res) => {
  const rows = db.prepare(`
    SELECT s.*, f.name AS file_name, f.mime_type, f.is_folder, f.size_bytes
    FROM shares s
    JOIN files f ON f.id = s.file_id
    WHERE s.user_id = ? AND f.is_trashed = 0 AND (s.expires_at IS NULL OR s.expires_at > ?)
    ORDER BY s.created_at DESC
  `).all(req.user.id, Date.now());
  res.json({
    shares: rows.map((r) => ({
      id: r.id,
      fileId: r.file_id,
      fileName: r.file_name,
      mimeType: r.mime_type,
      isFolder: r.is_folder === 1,
      sizeBytes: r.size_bytes,
      token: r.token,
      publicUrl: `${getBaseUrl(req)}/s/${r.token}`,
      expiresAt: r.expires_at,
      passwordProtected: Boolean(r.password_hash),
      createdAt: r.created_at
    }))
  });
});

app.post('/api/shares', requireAuth, (req, res) => {
  const fileId = String(req.body?.fileId || '');
  const item = stmts.getFileByIdUser.get(fileId, req.user.id);
  if (!item || item.is_trashed === 1) return res.status(404).json({ error: 'File not found.' });

  const rawHours = req.body?.expiresInHours;
  const expiresInHours = rawHours === null || rawHours === undefined ? 0 : Number(rawHours);
  const expiresAt = Number.isFinite(expiresInHours) && expiresInHours > 0
    ? Date.now() + expiresInHours * 3600 * 1000
    : null;

  const rawPassword = typeof req.body?.password === 'string' ? req.body.password.trim() : null;
  const shouldSetPassword = Object.hasOwn(req.body || {}, 'password');
  const passwordHash = rawPassword && rawPassword.length > 0 ? hashPassword(rawPassword) : null;

  const existing = db.prepare('SELECT * FROM shares WHERE file_id = ? AND user_id = ?').get(fileId, req.user.id);
  if (existing) {
    if (existing.expires_at && existing.expires_at < Date.now()) {
      db.prepare('DELETE FROM shares WHERE id = ?').run(existing.id);
    } else {
      if (expiresAt !== null || rawHours === null) {
        db.prepare('UPDATE shares SET expires_at = ? WHERE id = ?').run(expiresAt, existing.id);
      }
      if (shouldSetPassword) {
        db.prepare('UPDATE shares SET password_hash = ? WHERE id = ?').run(passwordHash, existing.id);
      }
      const hasPassword = shouldSetPassword ? Boolean(passwordHash) : Boolean(existing.password_hash);
      return res.json({
        id: existing.id,
        fileId,
        token: existing.token,
        publicUrl: `${getBaseUrl(req)}/s/${existing.token}`,
        expiresAt: rawHours === null ? null : (expiresAt ?? existing.expires_at),
        passwordProtected: hasPassword,
        createdAt: existing.created_at
      });
    }
  }

  const share = {
    id: crypto.randomUUID(),
    user_id: req.user.id,
    file_id: fileId,
    token: crypto.randomBytes(18).toString('base64url'),
    expires_at: expiresAt,
    password_hash: passwordHash,
    created_at: Date.now()
  };
  db.prepare(`
    INSERT INTO shares (id, user_id, file_id, token, expires_at, password_hash, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(share.id, share.user_id, share.file_id, share.token, share.expires_at, share.password_hash, share.created_at);

  res.status(201).json({
    id: share.id,
    fileId: share.file_id,
    token: share.token,
    publicUrl: `${getBaseUrl(req)}/s/${share.token}`,
    expiresAt: share.expires_at,
    passwordProtected: Boolean(share.password_hash),
    createdAt: share.created_at
  });
});

app.delete('/api/shares/:fileId', requireAuth, (req, res) => {
  db.prepare('DELETE FROM shares WHERE (file_id = ? OR id = ?) AND user_id = ?').run(req.params.fileId, req.params.fileId, req.user.id);
  res.json({ revoked: true });
});

function isActiveSubtreeMember(ownerUserId, sharedRootId, targetId) {
  let cursor = targetId;
  const visited = new Set();
  while (cursor) {
    const row = stmts.getFileByIdUser.get(cursor, ownerUserId);
    if (!row || row.is_trashed === 1) return false;
    if (row.id === sharedRootId) return true;
    if (visited.has(cursor)) return false;
    visited.add(cursor);
    cursor = row.parent_id || null;
  }
  return false;
}

function buildPublicBreadcrumbs(ownerUserId, sharedRoot, currentFolder) {
  const crumbs = [];
  let cursor = currentFolder;
  const visited = new Set();
  while (cursor && !visited.has(cursor.id)) {
    visited.add(cursor.id);
    crumbs.unshift({ id: cursor.id, name: cursor.name });
    if (cursor.id === sharedRoot.id || !cursor.parent_id) break;
    cursor = stmts.getFileByIdUser.get(cursor.parent_id, ownerUserId);
  }
  return crumbs;
}

function serializePublicItem(row, token, req) {
  return {
    id: row.id,
    parentId: row.parent_id,
    name: row.name,
    isFolder: row.is_folder === 1,
    mimeType: row.mime_type,
    sizeBytes: row.size_bytes,
    updatedAt: row.updated_at,
    downloadUrl: row.is_folder === 1
      ? null
      : `${getBaseUrl(req)}/api/public/${encodeURIComponent(token)}/download?fileId=${encodeURIComponent(row.id)}`
  };
}

function resolvePublicShare(token) {
  const share = stmts.getShareByToken.get(token);
  if (!share || (share.expires_at && share.expires_at < Date.now())) {
    return null;
  }
  const rootItem = stmts.getFileByIdUser.get(share.file_id, share.user_id);
  if (!rootItem || rootItem.is_trashed === 1) {
    return null;
  }
  if (!isActiveSubtreeMember(rootItem.user_id, rootItem.id, rootItem.id)) {
    return null;
  }
  // Also make sure none of rootItem's ancestors are trashed
  let ancestorId = rootItem.parent_id;
  const seen = new Set();
  while (ancestorId && !seen.has(ancestorId)) {
    seen.add(ancestorId);
    const anc = stmts.getFileByIdUser.get(ancestorId, rootItem.user_id);
    if (!anc || anc.is_trashed === 1) return null;
    ancestorId = anc.parent_id;
  }
  return { share, rootItem };
}

function extractSharePassword(req) {
  const fromHeader = req.headers['x-share-password'];
  if (typeof fromHeader === 'string' && fromHeader.length > 0) return fromHeader;
  const fromQuery = req.query?.password;
  if (typeof fromQuery === 'string' && fromQuery.length > 0) return fromQuery;
  return '';
}

function checkSharePasswordAccess(share, req) {
  if (!share.password_hash) return { ok: true };
  const supplied = extractSharePassword(req);
  if (!supplied) return { ok: false, status: 401, error: 'Password required to access this shared link.' };
  if (!verifyPassword(supplied, share.password_hash)) {
    return { ok: false, status: 403, error: 'Incorrect share password.' };
  }
  return { ok: true };
}

app.get('/api/public/:token', (req, res) => {
  const resolved = resolvePublicShare(req.params.token);
  if (!resolved) {
    return res.status(404).json({ error: 'Share link expired or invalid.' });
  }
  const { share, rootItem } = resolved;
  const access = checkSharePasswordAccess(share, req);
  if (!access.ok) {
    return res.status(access.status).json({ error: access.error, passwordRequired: true });
  }
  const owner = stmts.getUserById.get(share.user_id);
  const requestedFolderId = req.query.folderId ? String(req.query.folderId) : null;

  let activeFolder = null;
  if (rootItem.is_folder === 1) {
    if (!requestedFolderId || requestedFolderId === rootItem.id) {
      activeFolder = rootItem;
    } else {
      const candidate = stmts.getFileByIdUser.get(requestedFolderId, rootItem.user_id);
      if (
        !candidate ||
        candidate.is_folder !== 1 ||
        candidate.is_trashed === 1 ||
        !isActiveSubtreeMember(rootItem.user_id, rootItem.id, candidate.id)
      ) {
        return res.status(404).json({ error: 'Shared folder not found.' });
      }
      activeFolder = candidate;
    }
  } else if (requestedFolderId) {
    return res.status(400).json({ error: 'Shared item is not a folder.' });
  }

  const children = activeFolder
    ? db.prepare(`
        SELECT * FROM files
        WHERE user_id = ? AND parent_id = ? AND is_trashed = 0
        ORDER BY is_folder DESC, name COLLATE NOCASE ASC
      `).all(rootItem.user_id, activeFolder.id).map((r) => serializePublicItem(r, share.token, req))
    : [];

  res.json({
    token: share.token,
    shareUrl: `${getBaseUrl(req)}/s/${share.token}`,
    ownerDisplayName: owner?.display_name || owner?.username || 'PocketDrive User',
    expiresAt: share.expires_at,
    passwordProtected: Boolean(share.password_hash),
    rootItem: serializePublicItem(rootItem, share.token, req),
    currentFolder: activeFolder ? serializePublicItem(activeFolder, share.token, req) : null,
    breadcrumbs: activeFolder ? buildPublicBreadcrumbs(rootItem.user_id, rootItem, activeFolder) : [],
    children
  });
});

app.get('/api/public/:token/download', async (req, res) => {
  const resolved = resolvePublicShare(req.params.token);
  if (!resolved) {
    return res.status(404).json({ error: 'Share link expired or invalid.' });
  }
  const { share, rootItem } = resolved;
  const access = checkSharePasswordAccess(share, req);
  if (!access.ok) {
    return res.status(access.status).json({ error: access.error, passwordRequired: true });
  }
  const requestedFileId = req.query.fileId ? String(req.query.fileId) : null;

  let targetFile = rootItem;
  if (requestedFileId && requestedFileId !== rootItem.id) {
    if (rootItem.is_folder !== 1) {
      return res.status(404).json({ error: 'Shared file unavailable.' });
    }
    const candidate = stmts.getFileByIdUser.get(requestedFileId, rootItem.user_id);
    if (!candidate || !isActiveSubtreeMember(rootItem.user_id, rootItem.id, candidate.id)) {
      return res.status(404).json({ error: 'Shared file unavailable.' });
    }
    targetFile = candidate;
  }

  if (!targetFile || targetFile.is_trashed === 1 || targetFile.is_folder === 1 || !targetFile.storage_key) {
    return res.status(404).json({ error: 'Shared file unavailable.' });
  }
  const diskPath = await resolveUserStoragePath(targetFile.user_id, targetFile.storage_key);
  try {
    await fsp.access(diskPath);
  } catch {
    return res.status(404).json({ error: 'File missing on disk.' });
  }
  await streamFileWithRange(req, res, diskPath, targetFile, req.query.download !== '1');
});

app.get('/s/:token', (req, res) => {
  const resolved = resolvePublicShare(req.params.token);
  if (!resolved) {
    return res.status(404).send('<h1>Share link expired or not found</h1>');
  }
  const { share, rootItem } = resolved;
  const access = checkSharePasswordAccess(share, req);
  if (!access.ok) {
    const errMsg = access.status === 403 ? '<p style="color:#b3261e">Incorrect password. Please try again.</p>' : '';
    return res.status(access.status).send(`<!doctype html><html><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/><title>Protected Share - PocketDrive</title></head><body style="font-family:system-ui,sans-serif;max-width:420px;margin:72px auto;padding:24px;border:1px solid #e0e3e7;border-radius:20px"><h2>Password required</h2><p>This PocketDrive link is protected by a password.</p>${errMsg}<form method="GET" action="/s/${encodeURIComponent(share.token)}"><input type="password" name="password" placeholder="Enter password" required style="width:100%;padding:12px;border:1px solid #c4c7c5;border-radius:10px;box-sizing:border-box;margin-bottom:12px"/><button type="submit" style="width:100%;padding:12px;border:none;border-radius:999px;background:#0b57d0;color:#fff;font-weight:600;cursor:pointer">Unlock</button></form></body></html>`);
  }
  const owner = stmts.getUserById.get(share.user_id);
  const safeOwner = escapeHtml(owner?.display_name || owner?.username || 'PocketDrive User');
  const safeToken = encodeURIComponent(share.token);

  let currentFolder = rootItem.is_folder === 1 ? rootItem : null;
  const requestedFolderId = req.query.folderId ? String(req.query.folderId) : null;
  if (currentFolder && requestedFolderId && requestedFolderId !== rootItem.id) {
    const candidate = stmts.getFileByIdUser.get(requestedFolderId, rootItem.user_id);
    if (
      candidate &&
      candidate.is_folder === 1 &&
      candidate.is_trashed === 0 &&
      isActiveSubtreeMember(rootItem.user_id, rootItem.id, candidate.id)
    ) {
      currentFolder = candidate;
    }
  }

  const displayItem = currentFolder || rootItem;
  const safeName = escapeHtml(displayItem.name);
  const sizeLabel = displayItem.is_folder === 1
    ? 'Shared Folder'
    : `${(displayItem.size_bytes / (1024 * 1024)).toFixed(2)} MB`;

  let bodyHtml = '';
  if (currentFolder) {
    const children = db.prepare(`
      SELECT * FROM files
      WHERE user_id = ? AND parent_id = ? AND is_trashed = 0
      ORDER BY is_folder DESC, name COLLATE NOCASE ASC
    `).all(rootItem.user_id, currentFolder.id);
    const crumbs = buildPublicBreadcrumbs(rootItem.user_id, rootItem, currentFolder)
      .map((c) => `<a class="crumb" href="/s/${safeToken}?folderId=${encodeURIComponent(c.id)}">${escapeHtml(c.name)}</a>`)
      .join(' / ');
    const listHtml = children.length === 0
      ? '<p class="meta">This folder is empty.</p>'
      : `<ul class="list">${children.map((c) => {
          const cName = escapeHtml(c.name);
          if (c.is_folder === 1) {
            return `<li><a href="/s/${safeToken}?folderId=${encodeURIComponent(c.id)}">📁 ${cName}</a></li>`;
          }
          const cKb = Math.max(1, Math.round(c.size_bytes / 1024));
          return `<li><span>📄 ${cName} (${cKb} KB)</span><a class="mini-btn" href="/api/public/${safeToken}/download?fileId=${encodeURIComponent(c.id)}&download=1">Download</a></li>`;
        }).join('')}</ul>`;
    bodyHtml = `<div class="crumbs">${crumbs}</div>${listHtml}`;
  } else {
    const mime = String(rootItem.mime_type || '').toLowerCase();
    const inlineUrl = `/api/public/${safeToken}/download`;
    let previewHtml = '';
    if (mime.startsWith('image/')) {
      previewHtml = `<img class="preview" src="${inlineUrl}" alt="${safeName}" />`;
    } else if (mime.startsWith('video/')) {
      previewHtml = `<video class="preview" controls src="${inlineUrl}"></video>`;
    } else if (mime.startsWith('audio/')) {
      previewHtml = `<audio style="width:100%;margin-top:16px" controls src="${inlineUrl}"></audio>`;
    }
    bodyHtml = `${previewHtml}<div><a class="btn" href="${inlineUrl}?download=1">Download File</a></div>`;
  }

  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  res.send(`<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>${safeName} — PocketDrive Share</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; background: #f8fafd; color: #1f1f1f; display: grid; place-items: center; min-height: 100vh; margin: 0; padding: 16px; }
    .card { background: #fff; border: 1px solid #e1e3e1; border-radius: 24px; padding: 28px; max-width: 560px; width: 100%; box-shadow: 0 8px 30px rgba(0,0,0,0.06); text-align: center; box-sizing: border-box; }
    .btn { display: inline-block; margin-top: 20px; background: #0b57d0; color: #fff; text-decoration: none; padding: 12px 24px; border-radius: 999px; font-weight: 600; }
    .meta { color: #444746; font-size: 14px; margin-top: 6px; }
    .preview { max-width: 100%; max-height: 360px; border-radius: 16px; margin-top: 16px; object-fit: contain; }
    .crumbs { text-align: left; font-size: 13px; margin-top: 16px; color: #444746; }
    .crumb { color: #0b57d0; text-decoration: none; font-weight: 600; }
    .list { list-style: none; padding: 0; margin: 14px 0 0; text-align: left; }
    .list li { display: flex; justify-content: space-between; align-items: center; padding: 10px 12px; border-radius: 12px; border: 1px solid #eceff4; margin-bottom: 8px; gap: 10px; }
    .list a { color: #0b57d0; text-decoration: none; font-weight: 500; }
    .mini-btn { background: #e9eef6; padding: 6px 12px; border-radius: 999px; font-size: 13px; white-space: nowrap; }
  </style>
</head>
<body>
  <div class="card">
    <h2>${safeName}</h2>
    <div class="meta">Shared by ${safeOwner} · ${escapeHtml(displayItem.mime_type)} · ${sizeLabel}</div>
    ${bodyHtml}
  </div>
</body>
</html>`);
});

// Self-Hosted Web Pairing Dashboard
app.get('/', (_req, res) => {
  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  res.send(`<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>PocketDrive Self-Hosted Server</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; background: #f0f4f9; color: #1f1f1f; margin: 0; padding: 24px; display: flex; justify-content: center; }
    .shell { max-width: 520px; width: 100%; background: #fff; border-radius: 24px; padding: 28px; box-shadow: 0 8px 32px rgba(11,87,208,0.08); }
    h1 { margin: 0 0 6px; font-size: 22px; color: #0b57d0; }
    p { color: #444746; font-size: 14px; line-height: 1.5; }
    label { display: block; font-size: 13px; font-weight: 600; margin-top: 14px; }
    input { width: 100%; box-sizing: border-box; padding: 10px 12px; border: 1px solid #c4c7c5; border-radius: 12px; margin-top: 6px; font-size: 14px; }
    button { margin-top: 16px; background: #0b57d0; color: #fff; border: 0; border-radius: 999px; padding: 11px 20px; font-weight: 600; cursor: pointer; }
    button.secondary { background: #e9eef6; color: #001d35; margin-left: 8px; }
    .qr-box { margin-top: 20px; padding: 18px; border-radius: 16px; background: #f8fafd; border: 1px solid #e1e3e1; text-align: center; }
    .hidden { display: none; }
    .msg { margin-top: 12px; font-size: 13px; color: #b3261e; }
  </style>
</head>
<body>
  <div class="shell">
    <h1>PocketDrive Server</h1>
    <p>Sign in or claim your admin account to generate a QR quick-connect code for the PocketDrive Android app.</p>

    <div id="authSection">
      <label>Username</label>
      <input id="username" placeholder="alex" autocomplete="username" />
      <label>Password</label>
      <input id="password" type="password" placeholder="At least 6 characters" autocomplete="current-password" />
      <div id="passcodeWrap" class="hidden">
        <label>Admin Setup Passcode (from server env)</label>
        <input id="adminPasscode" type="password" placeholder="ADMIN_PASSCODE" />
      </div>
      <div>
        <button id="loginBtn">Sign In</button>
        <button id="registerBtn" class="secondary">Create / Claim Account</button>
      </div>
      <div id="authMsg" class="msg"></div>
    </div>

    <div id="pairSection" class="qr-box hidden">
      <strong id="welcomeText"></strong>
      <p>Open PocketDrive on Android &rarr; Scan Server QR</p>
      <img id="qrImg" alt="Server QR Pairing Code" width="240" height="240" />
      <div>
        <button id="refreshQrBtn">Refresh QR Code</button>
        <button id="logoutBtn" class="secondary">Sign Out</button>
      </div>
    </div>
  </div>
  <script>
    let sessionToken = null;
    const authSection = document.getElementById('authSection');
    const pairSection = document.getElementById('pairSection');
    const passcodeWrap = document.getElementById('passcodeWrap');
    const authMsg = document.getElementById('authMsg');

    fetch('/api/auth/status').then(r => r.json()).then(st => {
      if (st.passcodeConfigured) passcodeWrap.classList.remove('hidden');
    });

    async function authenticate(endpoint) {
      authMsg.textContent = '';
      const username = document.getElementById('username').value.trim();
      const password = document.getElementById('password').value;
      const adminPasscode = document.getElementById('adminPasscode').value;
      const res = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, password, adminPasscode })
      });
      const data = await res.json();
      if (!res.ok) {
        authMsg.textContent = data.error || 'Authentication failed';
        return;
      }
      sessionToken = data.token;
      document.getElementById('welcomeText').textContent = 'Signed in as ' + data.user.username;
      authSection.classList.add('hidden');
      pairSection.classList.remove('hidden');
      await loadQr();
    }

    async function loadQr() {
      const res = await fetch('/api/auth/pair-token', {
        method: 'POST',
        headers: { 'Authorization': 'Bearer ' + sessionToken }
      });
      if (!res.ok) return;
      const data = await res.json();
      document.getElementById('qrImg').src = data.qrDataUrl;
    }

    document.getElementById('loginBtn').onclick = () => authenticate('/api/auth/login');
    document.getElementById('registerBtn').onclick = () => authenticate('/api/auth/register');
    document.getElementById('refreshQrBtn').onclick = loadQr;
    document.getElementById('logoutBtn').onclick = () => {
      sessionToken = null;
      pairSection.classList.add('hidden');
      authSection.classList.remove('hidden');
    };
  </script>
</body>
</html>`);
});

// Consistent JSON error handling for malformed JSON payloads / upload size limits
app.use((err, _req, res, _next) => {
  if (err && err.type === 'entity.parse.failed') {
    return res.status(400).json({ error: 'Invalid JSON request body.' });
  }
  if (err && err.code === 'LIMIT_FILE_SIZE') {
    return res.status(413).json({ error: 'Uploaded file exceeds maximum allowed size.' });
  }
  return res.status(err?.status || 500).json({ error: err?.message || 'Internal server error.' });
});

export {
  app,
  db,
  sanitizeFileName,
  escapeLikePattern,
  hashPassword,
  verifyPassword,
  signSessionToken,
  verifySessionToken,
  resolveUserStoragePath,
  isDescendantFolder,
  setFolderTreeTrashState,
  setFolderTreeSpamState,
  runWithUploadLock,
  cleanupStaleTempAndCodes,
  purgeExpiredTrashAndSpam,
  invalidateQuotaCache,
  getQuotaForUser
};

const isMainEntry = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMainEntry) {
  cleanupStaleTempAndCodes();
  purgeExpiredTrashAndSpam().catch(() => {});
  const cleanupTimer = setInterval(() => {
    cleanupStaleTempAndCodes();
    purgeExpiredTrashAndSpam().catch(() => {});
  }, 30 * 60 * 1000);
  cleanupTimer.unref();

  const server = app.listen(PORT, '0.0.0.0', () => {
    console.log(
      `PocketDrive server listening on http://0.0.0.0:${PORT} (${os.platform()} ${os.arch()}, Node ${process.version})`
    );
  });
  server.keepAliveTimeout = 65_000;
  server.headersTimeout = 66_000;

  const shutdown = (signal) => {
    console.log(`Received ${signal}, shutting down cleanly...`);
    clearInterval(cleanupTimer);
    server.close(() => {
      try {
        db.exec('PRAGMA wal_checkpoint(TRUNCATE);');
        db.close();
      } catch {}
      process.exit(0);
    });
    setTimeout(() => process.exit(0), 5000).unref();
  };

  process.on('SIGTERM', () => shutdown('SIGTERM'));
  process.on('SIGINT', () => shutdown('SIGINT'));
}
