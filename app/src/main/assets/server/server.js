import express from 'express';
import multer from 'multer';
import QRCode from 'qrcode';
import crypto from 'node:crypto';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';
import http2 from 'node:http2';
import { DatabaseSync } from 'node:sqlite';
import { fileURLToPath } from 'node:url';

const PORT = Number.parseInt(process.env.PORT || '8443', 10);
const GRPC_PORT = Number.parseInt(process.env.GRPC_PORT || '50051', 10);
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

const userColumns = new Set(db.prepare('PRAGMA table_info(users)').all().map((c) => c.name));
if (!userColumns.has('email')) {
  db.exec('ALTER TABLE users ADD COLUMN email TEXT;');
}
db.exec('CREATE UNIQUE INDEX IF NOT EXISTS idx_users_email_unique ON users(email) WHERE email IS NOT NULL;');

const pairCodeColumns = new Set(db.prepare('PRAGMA table_info(pair_codes)').all().map((c) => c.name));
if (!pairCodeColumns.has('display_code')) {
  db.exec('ALTER TABLE pair_codes ADD COLUMN display_code TEXT;');
}

db.exec(`
  CREATE TABLE IF NOT EXISTS auth_challenges (
    code TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    code_challenge TEXT NOT NULL,
    state TEXT NOT NULL,
    display_code TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
  );
  CREATE INDEX IF NOT EXISTS idx_auth_challenges_display ON auth_challenges(display_code);

  CREATE TABLE IF NOT EXISTS revoked_tokens (
    jti TEXT PRIMARY KEY,
    expires_at INTEGER NOT NULL
  );
`);

// Prepared statement cache for hot-path zero-overhead execution
const stmts = {
  getUserById: db.prepare('SELECT id, username, email, display_name, role, quota_bytes FROM users WHERE id = ?'),
  getUserByUsername: db.prepare('SELECT * FROM users WHERE username = ?'),
  getUserByEmail: db.prepare('SELECT * FROM users WHERE lower(email) = lower(?)'),
  getAdminCount: db.prepare("SELECT COUNT(*) AS cnt FROM users WHERE role = 'admin'"),
  insertUser: db.prepare(`
    INSERT INTO users (id, username, display_name, email, password_hash, role, quota_bytes, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
  `),
  isTokenRevoked: db.prepare('SELECT 1 AS hit FROM revoked_tokens WHERE jti = ?'),
  revokeToken: db.prepare('INSERT OR REPLACE INTO revoked_tokens (jti, expires_at) VALUES (?, ?)'),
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
  updateUserDisplayName: db.prepare('UPDATE users SET display_name = ? WHERE id = ?'),
  listFilesForBreakdown: db.prepare(`
    SELECT name, mime_type, size_bytes, is_trashed, is_spam
    FROM files
    WHERE user_id = ? AND is_folder = 0
  `)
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
    db.prepare('DELETE FROM auth_challenges WHERE expires_at < ?').run(now);
    db.prepare('DELETE FROM revoked_tokens WHERE expires_at < ?').run(now);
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

const STORAGE_CATEGORY_META = {
  images: { label: 'Images', color: '#7e57c2' },
  videos: { label: 'Videos', color: '#f9a825' },
  pdfs: { label: 'PDF Documents', color: '#d93025' },
  audio: { label: 'Audio', color: '#1e8e3e' },
  documents: { label: 'Docs & Text', color: '#1a73e8' },
  archives: { label: 'Archives', color: '#e8710a' },
  other: { label: 'Other', color: '#5f6368' }
};

function classifyStorageCategory(name, mimeType) {
  const mime = String(mimeType || '').toLowerCase();
  const ext = path.extname(String(name || '')).toLowerCase();
  if (mime.startsWith('image/') || ['.png', '.jpg', '.jpeg', '.webp', '.gif', '.svg', '.heic'].includes(ext)) {
    return 'images';
  }
  if (mime.startsWith('video/') || ['.mp4', '.mov', '.mkv', '.webm', '.avi'].includes(ext)) {
    return 'videos';
  }
  if (mime === 'application/pdf' || ext === '.pdf') {
    return 'pdfs';
  }
  if (mime.startsWith('audio/') || ['.mp3', '.wav', '.flac', '.m4a', '.ogg', '.aac'].includes(ext)) {
    return 'audio';
  }
  if (
    mime.includes('zip') || mime.includes('tar') || mime.includes('gzip') || mime.includes('7z') || mime.includes('rar') ||
    ['.zip', '.tar', '.gz', '.tgz', '.7z', '.rar'].includes(ext)
  ) {
    return 'archives';
  }
  if (
    mime.startsWith('text/') || mime.includes('json') || mime.includes('xml') || mime.includes('document') ||
    mime.includes('spreadsheet') || mime.includes('presentation') ||
    ['.txt', '.md', '.doc', '.docx', '.xls', '.xlsx', '.csv', '.ppt', '.pptx', '.json', '.xml', '.html'].includes(ext)
  ) {
    return 'documents';
  }
  return 'other';
}

function getStorageBreakdownForUser(userId) {
  const quota = getQuotaForUser(userId);
  const rows = stmts.listFilesForBreakdown.all(userId);
  const categoryTotals = new Map();
  for (const key of Object.keys(STORAGE_CATEGORY_META)) {
    categoryTotals.set(key, { bytes: 0, fileCount: 0 });
  }
  const typeTotals = new Map();
  let activeUsedBytes = 0;
  let trashedBytes = 0;
  let trashedCount = 0;
  let spamBytes = 0;
  let spamCount = 0;

  for (const row of rows) {
    const size = Math.max(0, Number(row.size_bytes) || 0);
    if (Number(row.is_trashed) === 1) {
      trashedBytes += size;
      trashedCount += 1;
      continue;
    }
    if (Number(row.is_spam) === 1) {
      spamBytes += size;
      spamCount += 1;
      continue;
    }
    activeUsedBytes += size;
    const category = classifyStorageCategory(row.name, row.mime_type);
    const catEntry = categoryTotals.get(category);
    catEntry.bytes += size;
    catEntry.fileCount += 1;

    const rawExt = path.extname(String(row.name || '')).toLowerCase();
    const typeKey = rawExt && rawExt.length <= 8 ? rawExt : 'no-ext';
    const typeLabel = rawExt && rawExt.length <= 8 ? rawExt.toUpperCase() : 'NO EXT';
    const prevType = typeTotals.get(typeKey);
    if (prevType) {
      prevType.bytes += size;
      prevType.fileCount += 1;
    } else {
      typeTotals.set(typeKey, { label: typeLabel, category, bytes: size, fileCount: 1 });
    }
  }

  const denominator = activeUsedBytes > 0 ? activeUsedBytes : 1;
  const categories = Object.keys(STORAGE_CATEGORY_META)
    .map((key) => {
      const totals = categoryTotals.get(key);
      return {
        key,
        label: STORAGE_CATEGORY_META[key].label,
        color: STORAGE_CATEGORY_META[key].color,
        bytes: totals.bytes,
        fileCount: totals.fileCount,
        percent: activeUsedBytes > 0 ? Number(((totals.bytes / denominator) * 100).toFixed(1)) : 0
      };
    })
    .sort((a, b) => b.bytes - a.bytes || b.fileCount - a.fileCount);

  const sortedTypes = Array.from(typeTotals.entries())
    .map(([key, value]) => ({
      key,
      label: value.label,
      category: value.category,
      color: STORAGE_CATEGORY_META[value.category].color,
      bytes: value.bytes,
      fileCount: value.fileCount,
      percent: activeUsedBytes > 0 ? Number(((value.bytes / denominator) * 100).toFixed(1)) : 0
    }))
    .sort((a, b) => b.bytes - a.bytes || b.fileCount - a.fileCount);

  const byFileType = sortedTypes.slice(0, 8);
  if (sortedTypes.length > 8) {
    const rest = sortedTypes.slice(8);
    const restBytes = rest.reduce((acc, item) => acc + item.bytes, 0);
    const restCount = rest.reduce((acc, item) => acc + item.fileCount, 0);
    byFileType.push({
      key: 'other-types',
      label: 'OTHER',
      category: 'other',
      color: STORAGE_CATEGORY_META.other.color,
      bytes: restBytes,
      fileCount: restCount,
      percent: activeUsedBytes > 0 ? Number(((restBytes / denominator) * 100).toFixed(1)) : 0
    });
  }

  return {
    usedBytes: quota.usedBytes,
    activeUsedBytes,
    totalBytes: quota.totalBytes,
    freeBytes: Math.max(0, quota.totalBytes - quota.usedBytes),
    fileCount: quota.fileCount,
    folderCount: quota.folderCount,
    trashedBytes,
    trashedCount,
    spamBytes,
    spamCount,
    categories,
    byFileType
  };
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

// In-memory brute-force protection for password login attempts
const loginFailureBuckets = new Map();
const LOGIN_RATE_WINDOW_MS = 5 * 60 * 1000;
const LOGIN_RATE_MAX_ATTEMPTS = 10;

function getLoginRateKey(req, identifier) {
  const ip = String(req.ip || req.socket?.remoteAddress || 'unknown');
  return `${ip}:${String(identifier || '').toLowerCase()}`;
}

function isLoginRateLimited(key) {
  const entry = loginFailureBuckets.get(key);
  if (!entry) return false;
  if (Date.now() - entry.firstAt > LOGIN_RATE_WINDOW_MS) {
    loginFailureBuckets.delete(key);
    return false;
  }
  return entry.count >= LOGIN_RATE_MAX_ATTEMPTS;
}

function recordLoginFailure(key) {
  const now = Date.now();
  const entry = loginFailureBuckets.get(key);
  if (!entry || now - entry.firstAt > LOGIN_RATE_WINDOW_MS) {
    loginFailureBuckets.set(key, { count: 1, firstAt: now });
  } else {
    entry.count += 1;
  }
}

function clearLoginFailure(key) {
  loginFailureBuckets.delete(key);
}

function generateShortDisplayCode() {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const bytes = crypto.randomBytes(8);
  let raw = '';
  for (let i = 0; i < 8; i++) {
    raw += alphabet[bytes[i] % alphabet.length];
  }
  return `${raw.slice(0, 4)}-${raw.slice(4)}`;
}

function normalizeDisplayCode(raw) {
  return String(raw || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
}

function verifyPkceS256(verifier, expectedChallenge) {
  if (!verifier || !expectedChallenge) return false;
  const computed = crypto.createHash('sha256').update(String(verifier)).digest('base64url');
  const a = Buffer.from(computed);
  const b = Buffer.from(String(expectedChallenge));
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function serializeUser(user) {
  return {
    id: user.id,
    username: user.username,
    email: user.email || null,
    displayName: user.display_name,
    role: user.role
  };
}

function signSessionToken(user) {
  const now = Date.now();
  const payload = Buffer.from(
    JSON.stringify({
      sub: user.id,
      jti: crypto.randomUUID(),
      username: user.username,
      email: user.email || null,
      role: user.role,
      iat: now,
      exp: now + 30 * 24 * 60 * 60 * 1000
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
    if (parsed.jti && stmts.isTokenRevoked.get(parsed.jti)) {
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
  req.session = session;
  next();
}

function isSameOriginBrowserRequest(req) {
  const clientHeader = String(req.headers['x-pocketdrive-client'] || '').trim().toLowerCase();
  if (clientHeader && clientHeader !== 'web') {
    return false;
  }
  const origin = req.headers.origin;
  if (origin) {
    try {
      const originHost = new URL(String(origin)).host.toLowerCase();
      const requestHost = String(req.headers['x-forwarded-host'] || req.headers.host || '').split(',')[0].trim().toLowerCase();
      if (requestHost && originHost !== requestHost) {
        return false;
      }
    } catch {
      return false;
    }
  }
  return true;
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
  } else {
    if (item.storage_key) {
      try {
        const diskPath = await resolveUserStoragePath(userId, item.storage_key);
        await fsp.unlink(diskPath).catch(() => {});
      } catch {
        // ignore missing file cleanup
      }
    }
    const versions = db
      .prepare('SELECT storage_key FROM file_versions WHERE file_id = ? AND user_id = ?')
      .all(fileId, userId);
    for (const ver of versions) {
      if (!ver.storage_key) continue;
      try {
        const verPath = await resolveUserStoragePath(userId, ver.storage_key);
        await fsp.unlink(verPath).catch(() => {});
      } catch {
        // ignore missing version snapshot cleanup
      }
    }
    try {
      const userVariantDir = path.join(VARIANT_CACHE_DIR, userId);
      const cacheEntries = await fsp.readdir(userVariantDir);
      const prefixUnderscore = `${fileId}_`;
      const prefixDot = `${fileId}.`;
      for (const entry of cacheEntries) {
        if (entry.startsWith(prefixUnderscore) || entry.startsWith(prefixDot)) {
          await fsp.unlink(path.join(userVariantDir, entry)).catch(() => {});
        }
      }
    } catch {
      // variant cache dir may not exist yet
    }
  }
  db.prepare('DELETE FROM file_versions WHERE file_id = ? AND user_id = ?').run(fileId, userId);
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
      if (!parent || parent.is_trashed === 1 || parent.is_spam === 1) {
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

// ============================================================
// Built-in gRPC Bidirectional Sync Server (HTTP/2 h2c + Protobuf v3)
// + HTTP/1.1 gRPC-Web bridge & real-time SSE telemetry for dashboard.
// ============================================================
const GRPC_SERVICE_PREFIX = '/pocketdrive.sync.v1.DriveSyncService';
const GRPC_METHOD_SYNC_STREAM = `${GRPC_SERVICE_PREFIX}/SyncStream`;
const GRPC_METHOD_PING = `${GRPC_SERVICE_PREFIX}/Ping`;
const GRPC_METHOD_STATUS = `${GRPC_SERVICE_PREFIX}/GetSyncStatus`;
const GRPC_CONTENT_TYPE = 'application/grpc+proto';
const GRPC_WEB_CONTENT_TYPE = 'application/grpc-web+proto';

function encodeVarint(value) {
  let n = BigInt.asUintN(64, BigInt(Math.trunc(Number(value))));
  const bytes = [];
  while (n >= 0x80n) {
    bytes.push(Number((n & 0x7fn) | 0x80n));
    n >>= 7n;
  }
  bytes.push(Number(n));
  return Buffer.from(bytes);
}

function decodeVarint(buf, offset) {
  let result = 0n;
  let shift = 0n;
  let pos = offset;
  while (pos < buf.length) {
    const byte = BigInt(buf[pos++]);
    result |= (byte & 0x7fn) << shift;
    if ((byte & 0x80n) === 0n) {
      return { value: result, offset: pos };
    }
    shift += 7n;
    if (shift >= 70n) {
      throw new Error('Malformed protobuf varint');
    }
  }
  throw new Error('Truncated protobuf varint');
}

function encodeTag(fieldNumber, wireType) {
  return encodeVarint((fieldNumber << 3) | wireType);
}

function encodeString(fieldNumber, value) {
  const str = String(value ?? '');
  if (!str) return Buffer.alloc(0);
  const data = Buffer.from(str, 'utf8');
  return Buffer.concat([encodeTag(fieldNumber, 2), encodeVarint(data.length), data]);
}

function encodeInt64(fieldNumber, value) {
  const num = Number(value || 0);
  if (!Number.isFinite(num) || num === 0) return Buffer.alloc(0);
  return Buffer.concat([encodeTag(fieldNumber, 0), encodeVarint(Math.trunc(num))]);
}

function encodeBool(fieldNumber, value) {
  if (!value) return Buffer.alloc(0);
  return Buffer.concat([encodeTag(fieldNumber, 0), encodeVarint(1)]);
}

function encodeMessage(fieldNumber, payload) {
  if (payload.length === 0) return Buffer.alloc(0);
  return Buffer.concat([encodeTag(fieldNumber, 2), encodeVarint(payload.length), payload]);
}

function skipField(buf, offset, wireType) {
  if (wireType === 0) return decodeVarint(buf, offset).offset;
  if (wireType === 1) return offset + 8;
  if (wireType === 2) {
    const len = decodeVarint(buf, offset);
    return len.offset + Number(len.value);
  }
  if (wireType === 5) return offset + 4;
  throw new Error(`Unsupported protobuf wire type: ${wireType}`);
}

function encodeFileDelta(delta) {
  if (!delta) return Buffer.alloc(0);
  return Buffer.concat([
    encodeString(1, delta.id),
    encodeString(2, delta.parentId),
    encodeString(3, delta.name),
    encodeBool(4, delta.isFolder),
    encodeString(5, delta.mimeType),
    encodeInt64(6, delta.sizeBytes),
    encodeInt64(7, delta.version),
    encodeBool(8, delta.isTrashed),
    encodeBool(9, delta.isStarred),
    encodeInt64(10, delta.updatedAtMs)
  ]);
}

function decodeFileDelta(buf) {
  const out = {
    id: '',
    parentId: '',
    name: '',
    isFolder: false,
    mimeType: '',
    sizeBytes: 0,
    version: 0,
    isTrashed: false,
    isStarred: false,
    updatedAtMs: 0
  };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    switch (fieldNumber) {
      case 1:
      case 2:
      case 3:
      case 5: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        const val = buf.subarray(len.offset, end).toString('utf8');
        pos = end;
        if (fieldNumber === 1) out.id = val;
        else if (fieldNumber === 2) out.parentId = val;
        else if (fieldNumber === 3) out.name = val;
        else out.mimeType = val;
        break;
      }
      case 4:
      case 6:
      case 7:
      case 8:
      case 9:
      case 10: {
        const v = decodeVarint(buf, pos);
        pos = v.offset;
        if (fieldNumber === 4) out.isFolder = v.value !== 0n;
        else if (fieldNumber === 6) out.sizeBytes = Number(v.value);
        else if (fieldNumber === 7) out.version = Number(v.value);
        else if (fieldNumber === 8) out.isTrashed = v.value !== 0n;
        else if (fieldNumber === 9) out.isStarred = v.value !== 0n;
        else out.updatedAtMs = Number(v.value);
        break;
      }
      default:
        pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

function encodeSyncClientFrame(frame) {
  return Buffer.concat([
    encodeString(1, frame.clientId),
    encodeInt64(2, frame.sinceCursor),
    encodeInt64(3, frame.sentAtMs),
    encodeString(4, frame.eventType),
    frame.delta ? encodeMessage(5, encodeFileDelta(frame.delta)) : Buffer.alloc(0)
  ]);
}

function decodeSyncClientFrame(buf) {
  const out = { clientId: '', sinceCursor: 0, sentAtMs: 0, eventType: '', delta: null };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    switch (fieldNumber) {
      case 1:
      case 4: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        const val = buf.subarray(len.offset, end).toString('utf8');
        pos = end;
        if (fieldNumber === 1) out.clientId = val;
        else out.eventType = val;
        break;
      }
      case 2:
      case 3: {
        const v = decodeVarint(buf, pos);
        pos = v.offset;
        if (fieldNumber === 2) out.sinceCursor = Number(v.value);
        else out.sentAtMs = Number(v.value);
        break;
      }
      case 5: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        out.delta = decodeFileDelta(buf.subarray(len.offset, end));
        pos = end;
        break;
      }
      default:
        pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

function encodeSyncServerFrame(frame) {
  return Buffer.concat([
    encodeInt64(1, frame.serverCursor),
    encodeInt64(2, frame.sentAtMs),
    encodeString(3, frame.eventType),
    encodeInt64(4, frame.activeStreams),
    frame.delta ? encodeMessage(5, encodeFileDelta(frame.delta)) : Buffer.alloc(0),
    encodeString(6, frame.message)
  ]);
}

function decodeSyncServerFrame(buf) {
  const out = { serverCursor: 0, sentAtMs: 0, eventType: '', activeStreams: 0, delta: null, message: '' };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    switch (fieldNumber) {
      case 1:
      case 2:
      case 4: {
        const v = decodeVarint(buf, pos);
        pos = v.offset;
        if (fieldNumber === 1) out.serverCursor = Number(v.value);
        else if (fieldNumber === 2) out.sentAtMs = Number(v.value);
        else out.activeStreams = Number(v.value);
        break;
      }
      case 3:
      case 6: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        const val = buf.subarray(len.offset, end).toString('utf8');
        pos = end;
        if (fieldNumber === 3) out.eventType = val;
        else out.message = val;
        break;
      }
      case 5: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        out.delta = decodeFileDelta(buf.subarray(len.offset, end));
        pos = end;
        break;
      }
      default:
        pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

function encodePingRequest(req) {
  return Buffer.concat([
    encodeInt64(1, req.clientSentMs),
    encodeString(2, req.clientId)
  ]);
}

function decodePingRequest(buf) {
  const out = { clientSentMs: 0, clientId: '' };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    if (fieldNumber === 1) {
      const v = decodeVarint(buf, pos);
      pos = v.offset;
      out.clientSentMs = Number(v.value);
    } else if (fieldNumber === 2) {
      const len = decodeVarint(buf, pos);
      const end = len.offset + Number(len.value);
      out.clientId = buf.subarray(len.offset, end).toString('utf8');
      pos = end;
    } else {
      pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

function encodePingResponse(res) {
  return Buffer.concat([
    encodeInt64(1, res.clientSentMs),
    encodeInt64(2, res.serverTimeMs),
    encodeInt64(3, res.activeStreams),
    encodeString(4, res.protocol),
    encodeInt64(5, res.latestCursor)
  ]);
}

function encodeStatusResponse(st) {
  return Buffer.concat([
    encodeString(1, st.state),
    encodeInt64(2, st.activeStreams),
    encodeInt64(3, st.connectedClients),
    encodeInt64(4, st.totalFramesIn),
    encodeInt64(5, st.totalFramesOut),
    encodeInt64(6, st.latestCursor),
    encodeInt64(7, st.lastEventAtMs),
    encodeInt64(8, st.grpcPort),
    encodeString(9, st.protocol),
    encodeInt64(10, st.uptimeSec)
  ]);
}

function encodeGrpcFrame(payload, flags = 0) {
  const header = Buffer.allocUnsafe(5);
  header.writeUInt8(flags & 0xff, 0);
  header.writeUInt32BE(payload.length, 1);
  return Buffer.concat([header, payload]);
}

function encodeGrpcWebTrailersFrame(grpcStatus = 0, grpcMessage = '') {
  const lines = [`grpc-status: ${grpcStatus}`];
  if (grpcMessage) lines.push(`grpc-message: ${encodeURIComponent(grpcMessage)}`);
  const body = Buffer.from(lines.join('\r\n') + '\r\n', 'utf8');
  return encodeGrpcFrame(body, 0x80);
}

class GrpcFrameDecoder {
  constructor() {
    this.buffer = Buffer.alloc(0);
  }
  push(chunk) {
    this.buffer = this.buffer.length === 0 ? Buffer.from(chunk) : Buffer.concat([this.buffer, chunk]);
    const frames = [];
    while (this.buffer.length >= 5) {
      const flags = this.buffer.readUInt8(0);
      const length = this.buffer.readUInt32BE(1);
      if (this.buffer.length < 5 + length) break;
      const payload = Buffer.from(this.buffer.subarray(5, 5 + length));
      this.buffer = this.buffer.subarray(5 + length);
      frames.push({ flags, payload });
    }
    return frames;
  }
}

const activeGrpcStreams = new Map();
const grpcSseListeners = new Map();
let grpcServer = null;
let boundGrpcPort = GRPC_PORT;
let grpcTotalFramesIn = 0;
let grpcTotalFramesOut = 0;
let grpcTotalSyncEvents = 0;
let grpcLatestCursor = 0;
let grpcLastEventAtMs = 0;
let grpcLatencySumMs = 0;
let grpcLatencySamples = 0;
let grpcBroadcastDebounceTimer = null;

function sanitizeDeltaName(name) {
  const raw = String(name || 'Untitled').replace(/[\r\n\0/\\]/g, '_').trim();
  return !raw || raw === '.' || raw === '..' ? 'Untitled' : raw.slice(0, 200);
}

function getGrpcStatusSnapshot() {
  const userIds = new Set();
  for (const peer of activeGrpcStreams.values()) userIds.add(peer.userId);
  const now = Date.now();
  const isStreaming = activeGrpcStreams.size > 0;
  const recentlyActive = grpcLastEventAtMs > 0 && now - grpcLastEventAtMs < 5_000;
  const state = !grpcServer
    ? 'ready'
    : isStreaming
      ? recentlyActive
        ? 'streaming'
        : 'connected'
      : 'idle';

  return {
    enabled: true,
    state,
    grpcPort: boundGrpcPort,
    endpoint: `grpc://0.0.0.0:${boundGrpcPort}`,
    protocol: 'gRPC/HTTP2',
    transport: grpcServer ? 'h2c' : 'grpc-web-bridge',
    activeStreams: activeGrpcStreams.size,
    connectedClients: userIds.size,
    totalFramesIn: grpcTotalFramesIn,
    totalFramesOut: grpcTotalFramesOut,
    totalSyncEvents: grpcTotalSyncEvents,
    latestCursor: grpcLatestCursor,
    lastEventAtMs: grpcLastEventAtMs,
    avgLatencyMs: grpcLatencySamples > 0 ? Math.round((grpcLatencySumMs / grpcLatencySamples) * 10) / 10 : 0,
    uptimeSec: Math.round(process.uptime())
  };
}

function notifyGrpcDashboardListeners(immediate = false) {
  const flush = () => {
    grpcBroadcastDebounceTimer = null;
    const payload = `event: grpc-status\ndata: ${JSON.stringify(getGrpcStatusSnapshot())}\n\n`;
    for (const [id, listener] of grpcSseListeners.entries()) {
      try {
        if (!listener.res.writableEnded) listener.res.write(payload);
        else grpcSseListeners.delete(id);
      } catch {
        grpcSseListeners.delete(id);
      }
    }
  };
  if (immediate) {
    if (grpcBroadcastDebounceTimer) {
      clearTimeout(grpcBroadcastDebounceTimer);
      grpcBroadcastDebounceTimer = null;
    }
    flush();
    return;
  }
  if (!grpcBroadcastDebounceTimer) {
    grpcBroadcastDebounceTimer = setTimeout(flush, 80);
  }
}

function recordGrpcLatency(clientSentMs) {
  if (clientSentMs > 0) {
    const rtt = Math.max(0, Date.now() - clientSentMs);
    if (rtt < 60_000) {
      grpcLatencySumMs += rtt;
      grpcLatencySamples += 1;
    }
  }
}

function nextGrpcCursor(ts = Date.now()) {
  grpcLatestCursor = Math.max(grpcLatestCursor + 1, ts);
  grpcLastEventAtMs = Date.now();
  return grpcLatestCursor;
}

function rowToGrpcDelta(row) {
  return {
    id: String(row.id || ''),
    parentId: row.parent_id ? String(row.parent_id) : '',
    name: String(row.name || ''),
    isFolder: Number(row.is_folder) === 1,
    mimeType: String(row.mime_type || 'application/octet-stream'),
    sizeBytes: Math.max(0, Number(row.size_bytes) || 0),
    version: Number(row.version) || 1,
    isTrashed: Number(row.is_trashed) === 1,
    isStarred: Number(row.is_starred) === 1,
    updatedAtMs: Number(row.updated_at) || 0
  };
}

function broadcastGrpcDelta(userId, delta, excludeStreamId) {
  const cursor = nextGrpcCursor(delta.updatedAtMs || Date.now());
  grpcTotalSyncEvents += 1;
  const payload = encodeSyncServerFrame({
    serverCursor: cursor,
    sentAtMs: Date.now(),
    eventType: 'DELTA',
    activeStreams: activeGrpcStreams.size,
    delta,
    message: 'SYNC_BROADCAST'
  });
  for (const peer of activeGrpcStreams.values()) {
    if (peer.userId === userId && peer.streamId !== excludeStreamId) {
      try {
        peer.send(payload);
        grpcTotalFramesOut += 1;
      } catch {
        activeGrpcStreams.delete(peer.streamId);
      }
    }
  }
  notifyGrpcDashboardListeners();
}

function listGrpcDeltasSince(userId, sinceCursor) {
  const rows = db.prepare(
    `SELECT id, parent_id, name, is_folder, mime_type, size_bytes, version, is_trashed, is_starred, updated_at
     FROM files
     WHERE user_id = ? AND updated_at > ?
     ORDER BY updated_at ASC
     LIMIT 500`
  ).all(userId, Math.max(0, sinceCursor));
  return rows.map(rowToGrpcDelta);
}

function applyGrpcClientDelta(userId, eventType, delta) {
  const now = Date.now();
  const id = delta.id || crypto.randomUUID();
  const existing = stmts.getFileByIdUser.get(id, userId);
  const safeName = sanitizeDeltaName(delta.name || existing?.name || 'Untitled');
  const parentId = delta.parentId ? delta.parentId : null;

  if (eventType === 'DELETE') {
    if (existing) {
      db.prepare(
        `UPDATE files SET is_trashed = 1, trashed_at = COALESCE(trashed_at, ?), version = version + 1, updated_at = ?
         WHERE id = ? AND user_id = ?`
      ).run(now, now, id, userId);
      invalidateQuotaCache(userId);
      const updated = stmts.getFileByIdUser.get(id, userId);
      return updated ? rowToGrpcDelta(updated) : { ...delta, id, isTrashed: true, updatedAtMs: now };
    }
    return { ...delta, id, isTrashed: true, updatedAtMs: now };
  }

  if (existing) {
    db.prepare(
      `UPDATE files
       SET name = ?, parent_id = ?, is_starred = ?, is_trashed = ?, version = version + 1, updated_at = ?
       WHERE id = ? AND user_id = ?`
    ).run(safeName, parentId, delta.isStarred ? 1 : 0, delta.isTrashed ? 1 : 0, now, id, userId);
  } else {
    db.prepare(
      `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, 1, ?, ?)`
    ).run(
      id,
      userId,
      parentId,
      safeName,
      delta.isFolder ? 1 : 0,
      delta.mimeType || (delta.isFolder ? 'inode/directory' : 'application/octet-stream'),
      Math.max(0, delta.sizeBytes || 0),
      delta.isStarred ? 1 : 0,
      delta.isTrashed ? 1 : 0,
      now,
      now
    );
  }
  invalidateQuotaCache(userId);
  const saved = stmts.getFileByIdUser.get(id, userId);
  return saved ? rowToGrpcDelta(saved) : { ...delta, id, name: safeName, updatedAtMs: now };
}

function verifyGrpcBearer(authHeader) {
  const raw = Array.isArray(authHeader) ? authHeader[0] : String(authHeader || '');
  if (!raw.startsWith('Bearer ')) return null;
  const session = verifySessionToken(raw.slice(7).trim());
  return session?.sub || null;
}

function processGrpcClientFrame(userId, streamId, payload, send) {
  const frame = decodeSyncClientFrame(payload);
  grpcTotalFramesIn += 1;
  recordGrpcLatency(frame.sentAtMs);
  const eventType = String(frame.eventType || 'HEARTBEAT').toUpperCase();

  if (eventType === 'HELLO') {
    const cursor = nextGrpcCursor();
    send(encodeSyncServerFrame({
      serverCursor: cursor,
      sentAtMs: Date.now(),
      eventType: 'WELCOME',
      activeStreams: activeGrpcStreams.size,
      message: 'gRPC bidirectional sync ready'
    }));
    grpcTotalFramesOut += 1;
    const missed = listGrpcDeltasSince(userId, frame.sinceCursor);
    for (const delta of missed) {
      send(encodeSyncServerFrame({
        serverCursor: Math.max(cursor, delta.updatedAtMs),
        sentAtMs: Date.now(),
        eventType: 'DELTA',
        activeStreams: activeGrpcStreams.size,
        delta,
        message: 'REPLAY'
      }));
      grpcTotalFramesOut += 1;
    }
    notifyGrpcDashboardListeners(true);
    return;
  }

  if (eventType === 'HEARTBEAT' || eventType === 'PING') {
    send(encodeSyncServerFrame({
      serverCursor: grpcLatestCursor || Date.now(),
      sentAtMs: Date.now(),
      eventType: eventType === 'PING' ? 'PONG' : 'HEARTBEAT',
      activeStreams: activeGrpcStreams.size,
      message: 'OK'
    }));
    grpcTotalFramesOut += 1;
    grpcLastEventAtMs = Date.now();
    notifyGrpcDashboardListeners();
    return;
  }

  if ((eventType === 'UPSERT' || eventType === 'DELETE') && frame.delta) {
    const saved = applyGrpcClientDelta(userId, eventType, frame.delta);
    const cursor = nextGrpcCursor(saved.updatedAtMs);
    grpcTotalSyncEvents += 1;
    send(encodeSyncServerFrame({
      serverCursor: cursor,
      sentAtMs: Date.now(),
      eventType: 'ACK',
      activeStreams: activeGrpcStreams.size,
      delta: saved,
      message: 'APPLIED'
    }));
    grpcTotalFramesOut += 1;
    broadcastGrpcDelta(userId, saved, streamId);
  }
}

function startGrpcServer(port = boundGrpcPort) {
  if (grpcServer) return Promise.resolve(grpcServer);
  return new Promise((resolve, reject) => {
    const server = http2.createServer();
    server.on('stream', (stream, headers) => {
      const methodPath = String(headers[':path'] || '');
      const contentType = String(headers['content-type'] || '');
      const isGrpcWeb = contentType.includes('grpc-web');
      const replyContentType = isGrpcWeb ? GRPC_WEB_CONTENT_TYPE : GRPC_CONTENT_TYPE;

      const sendTrailers = (status, message = '') => {
        if (stream.closed || stream.destroyed) return;
        if (isGrpcWeb) {
          stream.write(encodeGrpcWebTrailersFrame(status, message));
          stream.end();
        } else {
          const trailers = { 'grpc-status': String(status) };
          if (message) trailers['grpc-message'] = encodeURIComponent(message);
          pendingTrailers = trailers;
          stream.end();
        }
      };

      let pendingTrailers = { 'grpc-status': '0' };
      if (!isGrpcWeb) {
        stream.on('wantTrailers', () => {
          if (!stream.closed && !stream.destroyed) {
            stream.sendTrailers(pendingTrailers);
          }
        });
      }

      if (methodPath === GRPC_METHOD_PING) {
        const decoder = new GrpcFrameDecoder();
        stream.respond({ ':status': 200, 'content-type': replyContentType }, isGrpcWeb ? undefined : { waitForTrailers: true });
        stream.on('data', (chunk) => {
          for (const frame of decoder.push(chunk)) {
            grpcTotalFramesIn += 1;
            const req = decodePingRequest(frame.payload);
            recordGrpcLatency(req.clientSentMs);
            const resPayload = encodePingResponse({
              clientSentMs: req.clientSentMs,
              serverTimeMs: Date.now(),
              activeStreams: activeGrpcStreams.size,
              protocol: 'gRPC/HTTP2',
              latestCursor: grpcLatestCursor
            });
            stream.write(encodeGrpcFrame(resPayload));
            grpcTotalFramesOut += 1;
          }
        });
        stream.on('end', () => sendTrailers(0));
        return;
      }

      if (methodPath === GRPC_METHOD_STATUS) {
        stream.respond({ ':status': 200, 'content-type': replyContentType }, isGrpcWeb ? undefined : { waitForTrailers: true });
        stream.on('data', () => {});
        stream.on('end', () => {
          const st = getGrpcStatusSnapshot();
          stream.write(encodeGrpcFrame(encodeStatusResponse({
            state: st.state,
            activeStreams: st.activeStreams,
            connectedClients: st.connectedClients,
            totalFramesIn: st.totalFramesIn,
            totalFramesOut: st.totalFramesOut,
            latestCursor: st.latestCursor,
            lastEventAtMs: st.lastEventAtMs,
            grpcPort: st.grpcPort,
            protocol: st.protocol,
            uptimeSec: st.uptimeSec
          })));
          grpcTotalFramesOut += 1;
          sendTrailers(0);
        });
        return;
      }

      if (methodPath === GRPC_METHOD_SYNC_STREAM) {
        const userId = verifyGrpcBearer(headers.authorization);
        if (!userId) {
          stream.respond({
            ':status': 200,
            'content-type': replyContentType,
            'grpc-status': '16',
            'grpc-message': 'Authentication%20required'
          });
          stream.end();
          return;
        }

        const streamId = crypto.randomUUID();
        const clientId = String(headers['x-client-id'] || streamId.slice(0, 8));
        const sendPayload = (payload) => {
          if (!stream.closed && !stream.destroyed) {
            stream.write(encodeGrpcFrame(payload));
          }
        };

        stream.respond({
          ':status': 200,
          'content-type': replyContentType,
          'x-pocketdrive-protocol': 'grpc-h2-bidi'
        }, isGrpcWeb ? undefined : { waitForTrailers: true });

        activeGrpcStreams.set(streamId, {
          streamId,
          userId,
          clientId,
          send: sendPayload,
          close: () => {
            if (!stream.closed) stream.close();
          }
        });
        notifyGrpcDashboardListeners(true);

        const decoder = new GrpcFrameDecoder();
        stream.on('data', (chunk) => {
          try {
            for (const frame of decoder.push(chunk)) {
              processGrpcClientFrame(userId, streamId, frame.payload, sendPayload);
            }
          } catch (err) {
            sendPayload(encodeSyncServerFrame({
              serverCursor: grpcLatestCursor,
              sentAtMs: Date.now(),
              eventType: 'ERROR',
              activeStreams: activeGrpcStreams.size,
              message: err?.message || 'Malformed gRPC frame'
            }));
          }
        });

        const cleanup = () => {
          if (activeGrpcStreams.delete(streamId)) {
            notifyGrpcDashboardListeners(true);
          }
        };
        stream.on('close', cleanup);
        stream.on('error', cleanup);
        stream.on('end', () => sendTrailers(0));
        return;
      }

      stream.respond({
        ':status': 200,
        'content-type': replyContentType,
        'grpc-status': '12',
        'grpc-message': 'Method%20not%20implemented'
      });
      stream.end();
    });

    server.on('error', reject);
    server.listen(port, '0.0.0.0', () => {
      const addr = server.address();
      if (addr && typeof addr === 'object') boundGrpcPort = addr.port;
      grpcServer = server;
      notifyGrpcDashboardListeners(true);
      resolve(server);
    });
  });
}

function stopGrpcServer() {
  if (!grpcServer) return Promise.resolve();
  for (const peer of activeGrpcStreams.values()) {
    try { peer.close(); } catch {}
  }
  activeGrpcStreams.clear();
  for (const listener of grpcSseListeners.values()) {
    try { listener.res.end(); } catch {}
  }
  grpcSseListeners.clear();
  const srv = grpcServer;
  grpcServer = null;
  return new Promise((resolve) => srv.close(() => resolve()));
}

function readRawGrpcBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

// Real-time JSON snapshot for dashboard header badge & Android clients
app.get('/api/grpc/status', (_req, res) => {
  res.json(getGrpcStatusSnapshot());
});

// Server-Sent Events pushing real-time gRPC telemetry to the dashboard header badge
app.get('/api/grpc/stream', (req, res) => {
  res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
  res.setHeader('Cache-Control', 'no-cache, no-transform');
  res.setHeader('Connection', 'keep-alive');
  res.setHeader('X-Accel-Buffering', 'no');
  if (typeof res.flushHeaders === 'function') res.flushHeaders();

  const id = crypto.randomUUID();
  grpcSseListeners.set(id, { id, res });
  res.write(`event: grpc-status\ndata: ${JSON.stringify(getGrpcStatusSnapshot())}\n\n`);

  const keepAlive = setInterval(() => {
    if (res.writableEnded) {
      clearInterval(keepAlive);
      grpcSseListeners.delete(id);
      return;
    }
    res.write(`: heartbeat ${Date.now()}\n\n`);
  }, 5_000);
  keepAlive.unref();

  req.on('close', () => {
    clearInterval(keepAlive);
    grpcSseListeners.delete(id);
  });
});

// HTTP/1.1 gRPC-Web bridge so proxies without h2c can speak identical binary protobuf frames
app.use((req, res, next) => {
  if (!req.path.startsWith(`${GRPC_SERVICE_PREFIX}/`)) return next();
  if (req.method !== 'POST') {
    res.status(405).send('gRPC endpoints require POST');
    return;
  }

  (async () => {
    const body = await readRawGrpcBody(req);
    const decoder = new GrpcFrameDecoder();
    const frames = decoder.push(body);
    res.setHeader('Content-Type', GRPC_WEB_CONTENT_TYPE);
    res.setHeader('X-PocketDrive-Protocol', 'grpc-web-bridge');

    if (req.path === GRPC_METHOD_PING) {
      const outChunks = [];
      const pingReq = frames[0] ? decodePingRequest(frames[0].payload) : { clientSentMs: Date.now(), clientId: '' };
      grpcTotalFramesIn += Math.max(1, frames.length);
      recordGrpcLatency(pingReq.clientSentMs);
      outChunks.push(encodeGrpcFrame(encodePingResponse({
        clientSentMs: pingReq.clientSentMs,
        serverTimeMs: Date.now(),
        activeStreams: activeGrpcStreams.size,
        protocol: 'gRPC/HTTP2',
        latestCursor: grpcLatestCursor
      })));
      grpcTotalFramesOut += 1;
      outChunks.push(encodeGrpcWebTrailersFrame(0));
      res.status(200).send(Buffer.concat(outChunks));
      notifyGrpcDashboardListeners();
      return;
    }

    if (req.path === GRPC_METHOD_STATUS) {
      const st = getGrpcStatusSnapshot();
      const out = Buffer.concat([
        encodeGrpcFrame(encodeStatusResponse({
          state: st.state,
          activeStreams: st.activeStreams,
          connectedClients: st.connectedClients,
          totalFramesIn: st.totalFramesIn,
          totalFramesOut: st.totalFramesOut,
          latestCursor: st.latestCursor,
          lastEventAtMs: st.lastEventAtMs,
          grpcPort: st.grpcPort,
          protocol: st.protocol,
          uptimeSec: st.uptimeSec
        })),
        encodeGrpcWebTrailersFrame(0)
      ]);
      grpcTotalFramesOut += 1;
      res.status(200).send(out);
      return;
    }

    if (req.path === GRPC_METHOD_SYNC_STREAM) {
      const userId = verifyGrpcBearer(req.headers.authorization);
      if (!userId) {
        res.status(200).send(encodeGrpcWebTrailersFrame(16, 'Authentication required'));
        return;
      }
      const outChunks = [];
      const tempStreamId = `bridge-${crypto.randomUUID().slice(0, 8)}`;
      const send = (payload) => outChunks.push(encodeGrpcFrame(payload));
      for (const frame of frames) {
        processGrpcClientFrame(userId, tempStreamId, frame.payload, send);
      }
      outChunks.push(encodeGrpcWebTrailersFrame(0));
      res.status(200).send(Buffer.concat(outChunks));
      return;
    }

    res.status(200).send(encodeGrpcWebTrailersFrame(12, 'Method not implemented'));
  })().catch((err) => {
    if (!res.headersSent) {
      res.status(200).send(encodeGrpcWebTrailersFrame(13, err?.message || 'Internal gRPC error'));
    }
  });
});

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

// Health & Server Diagnostics (supports both /api/* and /api/v1/*)
function handleHealth(_req, res) {
  res.json({
    ok: true,
    name: 'PocketDrive Server',
    version: '1.2.0',
    engine: 'node:sqlite-wal',
    uptimeSec: Math.round(process.uptime())
  });
}
app.get('/api/health', handleHealth);
app.get('/api/v1/health', handleHealth);

function handleAuthStatus(req, res) {
  const adminCount = stmts.getAdminCount.get().cnt;
  const baseUrl = getBaseUrl(req);
  res.json({
    needsAdminSetup: adminCount === 0 && ENV_ADMIN_PASSCODE.length === 0,
    passcodeConfigured: ENV_ADMIN_PASSCODE.length > 0,
    registrationMode: 'browser_only',
    browserAuthUrl: `${baseUrl}/auth/app`
  });
}
app.get('/api/auth/status', handleAuthStatus);
app.get('/api/v1/auth/status', handleAuthStatus);

function handleRegister(req, res, minPasswordLen = 6) {
  if (!isSameOriginBrowserRequest(req)) {
    return res.status(403).json({
      error: 'Account registration is only available in your web browser. Open PocketDrive Web to create an account.',
      registrationMode: 'browser_only',
      browserAuthUrl: `${getBaseUrl(req)}/auth/app`
    });
  }

  const rawEmail = String(req.body?.email || '').trim().toLowerCase();
  let username = String(req.body?.username || '').trim().toLowerCase();
  if (!username && rawEmail) {
    username = rawEmail.split('@')[0].replace(/[^a-z0-9_.-]/g, '').slice(0, 32);
  }
  const email = rawEmail && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(rawEmail)
    ? rawEmail
    : (username.includes('@') && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(username) ? username : null);
  const cleanUsername = username.includes('@')
    ? username.split('@')[0].replace(/[^a-z0-9_.-]/g, '').slice(0, 32)
    : username;

  const displayName = String(req.body?.displayName || cleanUsername).trim();
  const password = String(req.body?.password || '');
  const adminPasscode = String(req.body?.adminPasscode || '');

  if (!/^[a-z0-9_.-]{3,32}$/.test(cleanUsername)) {
    return res.status(400).json({ error: 'Username must be 3-32 characters (letters, numbers, _, ., -).' });
  }
  if (rawEmail && !email) {
    return res.status(400).json({ error: 'Enter a valid email address.' });
  }
  if (password.length < minPasswordLen) {
    return res.status(400).json({ error: `Password must be at least ${minPasswordLen} characters.` });
  }

  const passwordHash = hashPassword(password);
  const createdAt = Date.now();
  const userId = crypto.randomUUID();
  let createdRole = 'user';

  db.exec('BEGIN IMMEDIATE');
  try {
    const existing = stmts.getUserByUsername.get(cleanUsername);
    if (existing) {
      db.exec('ROLLBACK');
      return res.status(409).json({ error: 'Username already exists.' });
    }
    if (email && stmts.getUserByEmail.get(email)) {
      db.exec('ROLLBACK');
      return res.status(409).json({ error: 'Email is already registered.' });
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
      cleanUsername,
      displayName || cleanUsername,
      email,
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
    username: cleanUsername,
    email,
    display_name: displayName || cleanUsername,
    role: createdRole
  };

  const token = signSessionToken(user);
  res.status(201).json({
    token,
    user: serializeUser(user)
  });
}
app.post('/api/auth/register', (req, res) => handleRegister(req, res, 6));
app.post('/api/v1/auth/register', (req, res) => handleRegister(req, res, 8));

function handleLogin(req, res) {
  const identifier = String(req.body?.identifier || req.body?.username || req.body?.email || '').trim().toLowerCase();
  const password = String(req.body?.password || '');
  const rateKey = getLoginRateKey(req, identifier);
  if (isLoginRateLimited(rateKey)) {
    return res.status(429).json({ error: 'Too many failed sign-in attempts. Please wait a few minutes and try again.' });
  }
  const user = identifier.includes('@')
    ? (stmts.getUserByEmail.get(identifier) || stmts.getUserByUsername.get(identifier))
    : stmts.getUserByUsername.get(identifier);
  if (!user || !verifyPassword(password, user.password_hash)) {
    recordLoginFailure(rateKey);
    return res.status(401).json({ error: 'Invalid email/username or password.' });
  }
  clearLoginFailure(rateKey);
  const token = signSessionToken(user);
  res.json({
    token,
    user: serializeUser(user)
  });
}
app.post('/api/auth/login', handleLogin);
app.post('/api/v1/auth/login', handleLogin);

function handleMe(req, res) {
  res.json({ user: serializeUser(req.user) });
}
app.get('/api/auth/me', requireAuth, handleMe);
app.get('/api/v1/auth/me', requireAuth, handleMe);

function handleLogout(req, res) {
  if (req.session?.jti) {
    stmts.revokeToken.run(req.session.jti, req.session.exp || (Date.now() + 30 * 24 * 60 * 60 * 1000));
  }
  res.json({ ok: true });
}
app.post('/api/auth/logout', requireAuth, handleLogout);
app.post('/api/v1/auth/logout', requireAuth, handleLogout);

async function handlePairToken(req, res) {
  db.prepare('DELETE FROM pair_codes WHERE expires_at < ?').run(Date.now());
  const code = crypto.randomBytes(20).toString('base64url');
  const displayCode = generateShortDisplayCode();
  const expiresAt = Date.now() + 5 * 60 * 1000;
  db.prepare('INSERT INTO pair_codes (code, user_id, expires_at, display_code) VALUES (?, ?, ?, ?)')
    .run(code, req.user.id, expiresAt, normalizeDisplayCode(displayCode));

  const payload = JSON.stringify({
    type: 'pocketdrive_pair',
    url: getBaseUrl(req),
    pairCode: code,
    displayCode
  });
  const deepLink = `pocketdrive://auth/callback?pairCode=${encodeURIComponent(code)}`;
  const qrDataUrl = await QRCode.toDataURL(payload, { margin: 2, width: 260 });
  res.json({ pairCode: code, displayCode, deepLink, expiresAt, payload, qrDataUrl });
}
app.post('/api/auth/pair-token', requireAuth, handlePairToken);
app.post('/api/v1/auth/pair-token', requireAuth, handlePairToken);

function handlePairExchange(req, res) {
  const rawPairCode = String(req.body?.pairCode || req.body?.code || '').trim();
  const normalizedShort = normalizeDisplayCode(rawPairCode);
  if (!rawPairCode) {
    return res.status(401).json({ error: 'Sign-in code expired or invalid.' });
  }
  const now = Date.now();
  let redeemed = null;
  db.exec('BEGIN IMMEDIATE');
  try {
    let record = db.prepare('SELECT * FROM pair_codes WHERE code = ?').get(rawPairCode);
    if (!record && normalizedShort.length >= 6) {
      record = db.prepare('SELECT * FROM pair_codes WHERE display_code = ?').get(normalizedShort);
    }
    if (record) {
      db.prepare('DELETE FROM pair_codes WHERE code = ?').run(record.code);
      if (record.expires_at >= now) {
        redeemed = record;
      }
    }
    db.exec('COMMIT');
  } catch (err) {
    try { db.exec('ROLLBACK'); } catch {}
    return res.status(500).json({ error: err.message || 'Sign-in code exchange failed.' });
  }
  if (!redeemed) {
    return res.status(401).json({ error: 'Sign-in code expired or invalid.' });
  }
  const user = stmts.getUserById.get(redeemed.user_id);
  if (!user) {
    return res.status(404).json({ error: 'User not found.' });
  }
  const token = signSessionToken(user);
  res.json({
    token,
    user: serializeUser(user)
  });
}
app.post('/api/auth/pair-exchange', handlePairExchange);
app.post('/api/v1/auth/pair-exchange', handlePairExchange);

// PKCE browser-to-app challenge flow (create/sign in in browser -> approve -> deep link or short code back to Android)
async function handleAppChallengeApprove(req, res) {
  const codeChallenge = String(req.body?.codeChallenge || req.body?.code_challenge || '').trim();
  const state = String(req.body?.state || '').trim();
  if (!codeChallenge || !/^[A-Za-z0-9_-]{32,128}$/.test(codeChallenge)) {
    return res.status(400).json({ error: 'Invalid authentication challenge.' });
  }
  if (!state || state.length > 128) {
    return res.status(400).json({ error: 'Invalid authentication state.' });
  }
  db.prepare('DELETE FROM auth_challenges WHERE expires_at < ?').run(Date.now());
  const code = crypto.randomBytes(24).toString('base64url');
  const displayCode = generateShortDisplayCode();
  const expiresAt = Date.now() + 5 * 60 * 1000;
  db.prepare(
    'INSERT INTO auth_challenges (code, user_id, code_challenge, state, display_code, expires_at) VALUES (?, ?, ?, ?, ?, ?)'
  ).run(code, req.user.id, codeChallenge, state, normalizeDisplayCode(displayCode), expiresAt);

  const deepLink = `pocketdrive://auth/callback?code=${encodeURIComponent(code)}&state=${encodeURIComponent(state)}`;
  const qrPayload = JSON.stringify({
    type: 'pocketdrive_pair',
    url: getBaseUrl(req),
    pairCode: code,
    displayCode
  });
  // Also allow QR scanning the one-time code directly via pair_codes mirror
  db.prepare('INSERT INTO pair_codes (code, user_id, expires_at, display_code) VALUES (?, ?, ?, ?)')
    .run(code, req.user.id, expiresAt, normalizeDisplayCode(displayCode));
  const qrDataUrl = await QRCode.toDataURL(qrPayload, { margin: 2, width: 240 });

  res.status(201).json({
    code,
    displayCode,
    state,
    expiresAt,
    deepLink,
    qrDataUrl
  });
}
app.post('/api/auth/app-challenge/approve', requireAuth, handleAppChallengeApprove);
app.post('/api/v1/auth/app-challenge/approve', requireAuth, handleAppChallengeApprove);

function handleAppChallengeExchange(req, res) {
  const code = String(req.body?.code || '').trim();
  const codeVerifier = String(req.body?.codeVerifier || req.body?.code_verifier || '').trim();
  if (!code || !codeVerifier) {
    return res.status(400).json({ error: 'Authorization code and verifier are required.' });
  }
  const now = Date.now();
  let redeemed = null;
  db.exec('BEGIN IMMEDIATE');
  try {
    const record = db.prepare('SELECT * FROM auth_challenges WHERE code = ?').get(code);
    if (record) {
      db.prepare('DELETE FROM auth_challenges WHERE code = ?').run(record.code);
      db.prepare('DELETE FROM pair_codes WHERE code = ?').run(record.code);
      if (record.expires_at >= now && verifyPkceS256(codeVerifier, record.code_challenge)) {
        redeemed = record;
      }
    }
    db.exec('COMMIT');
  } catch (err) {
    try { db.exec('ROLLBACK'); } catch {}
    return res.status(500).json({ error: err.message || 'Challenge exchange failed.' });
  }
  if (!redeemed) {
    return res.status(401).json({ error: 'Authorization expired or verification failed.' });
  }
  const user = stmts.getUserById.get(redeemed.user_id);
  if (!user) {
    return res.status(404).json({ error: 'User not found.' });
  }
  const token = signSessionToken(user);
  res.json({
    token,
    user: serializeUser(user)
  });
}
app.post('/api/auth/app-challenge/exchange', handleAppChallengeExchange);
app.post('/api/v1/auth/app-challenge/exchange', handleAppChallengeExchange);

app.get('/api/quota', requireAuth, (req, res) => {
  res.json(getQuotaForUser(req.user.id));
});

app.get('/api/storage/breakdown', requireAuth, (req, res) => {
  res.json(getStorageBreakdownForUser(req.user.id));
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

function getTrashStatusForUser(userId, retentionDays = AUTO_PURGE_DAYS) {
  const safeDays = Number.isFinite(retentionDays) && retentionDays > 0 ? retentionDays : AUTO_PURGE_DAYS;
  const rows = db
    .prepare('SELECT is_folder, size_bytes, trashed_at, updated_at FROM files WHERE user_id = ? AND is_trashed = 1')
    .all(userId);
  const now = Date.now();
  const retentionMs = safeDays * 24 * 60 * 60 * 1000;
  const warnWindowMs = 3 * 24 * 60 * 60 * 1000;
  let totalBytes = 0;
  let oldestTrashedAt = null;
  let expiringSoonCount = 0;
  for (const row of rows) {
    if (row.is_folder !== 1) totalBytes += Number(row.size_bytes || 0);
    const ts = Number(row.trashed_at ?? row.updated_at ?? now);
    if (oldestTrashedAt === null || ts < oldestTrashedAt) oldestTrashedAt = ts;
    if (now - ts >= Math.max(0, retentionMs - warnWindowMs)) expiringSoonCount++;
  }
  return {
    count: rows.length,
    totalBytes,
    retentionDays: safeDays,
    oldestTrashedAt,
    expiringSoonCount,
    nextPurgeAt: oldestTrashedAt !== null ? oldestTrashedAt + retentionMs : null,
  };
}

app.get('/api/trash/status', requireAuth, (req, res) => {
  const rawDays = Number.parseInt(String(req.query?.days ?? ''), 10);
  const days = Number.isFinite(rawDays) && rawDays > 0 ? Math.min(rawDays, 365) : undefined;
  res.json(getTrashStatusForUser(req.user.id, days));
});

app.post('/api/files/:id/restore', requireAuth, (req, res) => {
  const item = stmts.getFileByIdUser.get(req.params.id, req.user.id);
  if (!item) return res.status(404).json({ error: 'Item not found.' });
  let restoredToRoot = false;
  if (item.parent_id) {
    const parent = stmts.getFileByIdUser.get(item.parent_id, req.user.id);
    if (!parent || parent.is_trashed === 1 || parent.is_spam === 1) {
      restoredToRoot = true;
    }
  }
  setFolderTreeTrashState(req.user.id, item.id, false, Date.now());
  const updated = stmts.getFileByIdUser.get(item.id, req.user.id);
  res.json({
    item: updated ? serializeFileRow(updated, getBaseUrl(req)) : null,
    restoredToRoot,
  });
});

app.post('/api/trash/restore-all', requireAuth, (req, res) => {
  const trashed = db
    .prepare('SELECT id, parent_id FROM files WHERE user_id = ? AND is_trashed = 1')
    .all(req.user.id);
  if (trashed.length === 0) return res.json({ restored: 0, restoredToRootCount: 0 });
  const trashedIds = new Set(trashed.map((r) => r.id));
  const roots = trashed.filter((r) => !r.parent_id || !trashedIds.has(r.parent_id));
  const now = Date.now();
  let restoredToRootCount = 0;
  for (const root of roots) {
    if (root.parent_id) {
      const parent = stmts.getFileByIdUser.get(root.parent_id, req.user.id);
      if (!parent || parent.is_trashed === 1 || parent.is_spam === 1) restoredToRootCount++;
    }
    setFolderTreeTrashState(req.user.id, root.id, false, now);
  }
  res.json({ restored: trashed.length, restoredToRootCount });
});

app.delete('/api/trash', requireAuth, async (req, res) => {
  const trashed = db.prepare('SELECT id FROM files WHERE user_id = ? AND is_trashed = 1').all(req.user.id);
  let emptied = 0;
  let freedBytes = 0;
  for (const row of trashed) {
    const existing = stmts.getFileByIdUser.get(row.id, req.user.id);
    if (existing) {
      if (existing.is_folder === 1) {
        for (const sid of collectSubtreeIds(req.user.id, row.id)) {
          const sub = stmts.getFileByIdUser.get(sid, req.user.id);
          if (sub && sub.is_folder !== 1) freedBytes += Number(sub.size_bytes || 0);
        }
      } else {
        freedBytes += Number(existing.size_bytes || 0);
      }
      await deleteFileTree(req.user.id, row.id);
      emptied++;
    }
  }
  invalidateQuotaCache(req.user.id);
  res.json({ emptied, freedBytes });
});

async function purgeExpiredTrashAndSpamDetailed(maxAgeDays = AUTO_PURGE_DAYS, userId = null) {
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
  let freedBytes = 0;
  for (const row of rows) {
    const existing = stmts.getFileByIdUser.get(row.id, row.user_id);
    if (existing) {
      if (existing.is_folder === 1) {
        for (const sid of collectSubtreeIds(row.user_id, row.id)) {
          const sub = stmts.getFileByIdUser.get(sid, row.user_id);
          if (sub && sub.is_folder !== 1) freedBytes += Number(sub.size_bytes || 0);
        }
      } else {
        freedBytes += Number(existing.size_bytes || 0);
      }
      await deleteFileTree(row.user_id, row.id);
      invalidateQuotaCache(row.user_id);
      purged++;
    }
  }
  return { purged, freedBytes };
}

async function purgeExpiredTrashAndSpam(maxAgeDays = AUTO_PURGE_DAYS, userId = null) {
  const result = await purgeExpiredTrashAndSpamDetailed(maxAgeDays, userId);
  return result.purged;
}

app.delete('/api/trash/expired', requireAuth, async (req, res) => {
  const days = Number.parseInt(String(req.query?.days || AUTO_PURGE_DAYS), 10);
  const retentionDays = Number.isFinite(days) && days > 0 ? days : AUTO_PURGE_DAYS;
  const result = await purgeExpiredTrashAndSpamDetailed(retentionDays, req.user.id);
  res.json({ purged: result.purged, freedBytes: result.freedBytes, retentionDays });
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

// Self-Hosted Web Dashboard & QR Pairing (with Recharts Storage Breakdown)
app.get('/', (_req, res) => {
  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  res.send(`<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>PocketDrive Self-Hosted Server</title>
  <style>
    :root {
      --bg: #f0f4f9;
      --surface: #ffffff;
      --surface-alt: #f8fafd;
      --border: #dfe3e8;
      --text: #1f1f1f;
      --muted: #5f6368;
      --primary: #0b57d0;
      --primary-soft: #e8f0fe;
      --danger: #b3261e;
      --radius: 22px;
    }
    * { box-sizing: border-box; }
    body {
      font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      background: radial-gradient(circle at top left, #e8f0fe 0%, var(--bg) 42%, #eef2f7 100%);
      color: var(--text); margin: 0; min-height: 100vh; padding: 24px 16px 40px;
      display: flex; justify-content: center; align-items: flex-start;
    }
    .auth-shell {
      max-width: 480px; width: 100%; margin-top: 40px; background: var(--surface);
      border-radius: 26px; padding: 30px; box-shadow: 0 14px 40px rgba(11,87,208,0.09);
      border: 1px solid rgba(11,87,208,0.08);
    }
    .dash-shell { max-width: 1120px; width: 100%; display: flex; flex-direction: column; gap: 20px; }
    .topbar {
      background: var(--surface); border-radius: var(--radius); padding: 18px 22px;
      display: flex; flex-wrap: wrap; gap: 12px; align-items: center; justify-content: space-between;
      box-shadow: 0 6px 24px rgba(15,23,42,0.05); border: 1px solid var(--border);
    }
    .brand { display: flex; align-items: center; gap: 12px; }
    .brand-dot {
      width: 38px; height: 38px; border-radius: 12px;
      background: linear-gradient(135deg, #0b57d0, #4285f4); color: #fff;
      font-weight: 800; font-size: 16px; display: grid; place-items: center;
    }
    h1 { margin: 0; font-size: 20px; color: var(--primary); }
    h2 { margin: 0; font-size: 16px; font-weight: 700; }
    p { color: var(--muted); font-size: 14px; line-height: 1.5; margin: 6px 0 0; }
    .subtitle { font-size: 13px; color: var(--muted); margin-top: 2px; }
    .grid { display: grid; grid-template-columns: minmax(0, 1.65fr) minmax(300px, 1fr); gap: 20px; align-items: start; }
    @media (max-width: 880px) { .grid { grid-template-columns: 1fr; } }
    .card {
      background: var(--surface); border-radius: var(--radius); padding: 22px;
      border: 1px solid var(--border); box-shadow: 0 8px 28px rgba(15,23,42,0.045);
    }
    label { display: block; font-size: 13px; font-weight: 600; margin-top: 14px; }
    input { width: 100%; padding: 10px 12px; border: 1px solid #c4c7c5; border-radius: 12px; margin-top: 6px; font-size: 14px; outline: none; }
    button { background: var(--primary); color: #fff; border: 0; border-radius: 999px; padding: 10px 18px; font-size: 13px; font-weight: 600; cursor: pointer; }
    button.secondary { background: #e9eef6; color: #001d35; }
    button.chip { padding: 6px 12px; font-size: 12px; background: var(--surface-alt); color: var(--muted); border: 1px solid var(--border); }
    button.chip.active { background: var(--primary-soft); color: var(--primary); border-color: rgba(11,87,208,0.3); }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    .auth-actions { margin-top: 18px; display: flex; flex-wrap: wrap; gap: 8px; }
    .qr-box { margin-top: 14px; padding: 18px; border-radius: 16px; background: var(--surface-alt); border: 1px solid var(--border); text-align: center; }
    .qr-box img { border-radius: 12px; background: #fff; padding: 8px; border: 1px solid var(--border); }
    .hidden { display: none !important; }
    .msg { margin-top: 12px; font-size: 13px; color: var(--danger); }
    .kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin: 16px 0; }
    @media (max-width: 560px) { .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
    .kpi { background: var(--surface-alt); border: 1px solid var(--border); border-radius: 14px; padding: 12px; }
    .kpi-label { font-size: 11px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.04em; font-weight: 600; }
    .kpi-val { font-size: 18px; font-weight: 700; margin-top: 4px; }
    .quota-track { width: 100%; height: 10px; border-radius: 999px; background: #e8edf4; overflow: hidden; margin: 6px 0 18px; }
    .quota-fill { height: 100%; border-radius: 999px; background: linear-gradient(90deg, #0b57d0, #4285f4); transition: width 0.45s cubic-bezier(0.22,1,0.36,1); }
    .charts-row { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
    .charts-row.single { grid-template-columns: 1fr; }
    @media (max-width: 680px) { .charts-row { grid-template-columns: 1fr; } }
    .chart-panel { background: var(--surface-alt); border: 1px solid var(--border); border-radius: 16px; padding: 14px; min-height: 290px; display: flex; flex-direction: column; }
    .chart-title { font-size: 13px; font-weight: 700; margin-bottom: 6px; }
    .legend-list { margin-top: 14px; display: flex; flex-direction: column; gap: 6px; }
    .legend-row { display: flex; align-items: center; justify-content: space-between; padding: 8px 12px; border-radius: 12px; border: 1px solid transparent; cursor: pointer; font-size: 13px; }
    .legend-row:hover { background: #f3f6fb; }
    .legend-row.selected { background: var(--primary-soft); border-color: rgba(11,87,208,0.28); }
    .legend-left { display: flex; align-items: center; gap: 10px; }
    .swatch { width: 10px; height: 10px; border-radius: 999px; display: inline-block; }
    .mono { font-variant-numeric: tabular-nums; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }
    .pill-row { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 14px; }
    .pill { font-size: 12px; color: var(--muted); background: var(--surface-alt); border: 1px solid var(--border); border-radius: 999px; padding: 5px 12px; }
    .fallback-bar-wrap { margin-top: 8px; display: flex; flex-direction: column; gap: 10px; }
    .fallback-bar-track { height: 8px; border-radius: 999px; background: #e8edf4; overflow: hidden; margin-top: 4px; }
    .fallback-bar-fill { height: 100%; border-radius: 999px; }
    .empty-chart { flex: 1; display: grid; place-items: center; text-align: center; color: var(--muted); font-size: 13px; padding: 24px; }
    .grpc-badge {
      display: inline-flex; align-items: center; gap: 8px; padding: 7px 14px; border-radius: 999px;
      border: 1px solid var(--border); background: var(--surface-alt); color: var(--text);
      font-size: 12px; font-weight: 600; cursor: pointer; transition: all 0.2s ease;
    }
    .grpc-badge:hover { transform: translateY(-1px); box-shadow: 0 4px 14px rgba(11,87,208,0.12); }
    .grpc-badge.live { background: #e6f4ea; border-color: #a8dab5; color: #137333; }
    .grpc-badge.streaming { background: #e8f0fe; border-color: #aecbfa; color: #0b57d0; }
    .grpc-badge.connecting { background: #fef7e0; border-color: #fde293; color: #b06000; }
    .grpc-badge.offline { background: #fce8e6; border-color: #f6aea9; color: #b3261e; }
    .grpc-dot { width: 9px; height: 9px; border-radius: 999px; background: #5f6368; flex: 0 0 auto; }
    .grpc-badge.live .grpc-dot { background: #1e8e3e; animation: grpcPulse 2s ease-in-out infinite; }
    .grpc-badge.streaming .grpc-dot { background: #0b57d0; animation: grpcPulseFast 1s ease-in-out infinite; }
    .grpc-badge.connecting .grpc-dot { background: #f9ab00; animation: grpcPulseFast 1.2s ease-in-out infinite; }
    .grpc-badge.offline .grpc-dot { background: #d93025; }
    @keyframes grpcPulse { 0%,100% { box-shadow: 0 0 0 0 rgba(30,142,62,0.45); } 50% { box-shadow: 0 0 0 6px rgba(30,142,62,0); } }
    @keyframes grpcPulseFast { 0%,100% { box-shadow: 0 0 0 0 rgba(11,87,208,0.5); transform: scale(1); } 50% { box-shadow: 0 0 0 7px rgba(11,87,208,0); transform: scale(1.12); } }
    .grpc-meta { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin-top: 10px; }
    .grpc-stat { background: var(--surface-alt); border: 1px solid var(--border); border-radius: 10px; padding: 8px 10px; }
    .grpc-stat-label { font-size: 10px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.04em; }
    .grpc-stat-val { font-size: 13px; font-weight: 700; margin-top: 2px; font-variant-numeric: tabular-nums; }
  </style>
</head>
<body>
  <div id="authSection" class="auth-shell">
    <h1>PocketDrive</h1>
    <p id="authSubtitle">Sign in or create your account in the browser. New accounts are always created here on PocketDrive Web.</p>
    <div id="appAuthBanner" class="hidden" style="margin-top:12px;padding:10px 12px;border-radius:12px;background:var(--primary-soft);color:var(--primary);font-size:13px;font-weight:600;">
      Sign in or create an account to link your PocketDrive Android app.
    </div>
    <label>Email or username</label>
    <input id="username" placeholder="alex or alex@example.com" autocomplete="username" />
    <label>Password</label>
    <input id="password" type="password" placeholder="At least 8 characters" autocomplete="current-password" />
    <div id="passcodeWrap" class="hidden">
      <label>Admin Setup Passcode (from server env)</label>
      <input id="adminPasscode" type="password" placeholder="ADMIN_PASSCODE" />
    </div>
    <div class="auth-actions">
      <button id="loginBtn">Sign In</button>
      <button id="registerBtn" class="secondary">Create Account</button>
    </div>
    <div id="authMsg" class="msg"></div>
  </div>

  <div id="appApproveSection" class="auth-shell hidden">
    <h1>Link PocketDrive App</h1>
    <p id="approveSubtitle">You are signed in. Tap below to authorize your Android app or enter this one-time code.</p>
    <div class="qr-box">
      <div style="font-size:11px;font-weight:700;color:var(--muted);letter-spacing:0.06em;text-transform:uppercase;">One-time sign-in code</div>
      <div id="approveCode" class="mono" style="font-size:26px;font-weight:800;letter-spacing:0.12em;margin:8px 0 12px;color:var(--primary);">&mdash;</div>
      <img id="approveQrImg" alt="App Sign-In QR Code" width="190" height="190" />
      <div style="margin-top:14px;display:flex;flex-wrap:wrap;gap:8px;justify-content:center;">
        <a id="openAppBtn" href="#" style="text-decoration:none;"><button type="button">Open PocketDrive App</button></a>
        <button id="copyCodeBtn" class="secondary" type="button">Copy Code</button>
      </div>
      <div style="margin-top:10px;">
        <button id="continueToWebBtn" class="secondary" type="button">Open Web Dashboard</button>
      </div>
    </div>
    <div id="approveMsg" class="msg"></div>
  </div>

  <div id="dashboardSection" class="dash-shell hidden">
    <div class="topbar">
      <div class="brand">
        <div class="brand-dot">PD</div>
        <div>
          <h1>PocketDrive Server Dashboard</h1>
          <div id="welcomeText" class="subtitle">Signed in</div>
        </div>
      </div>
      <div class="actions">
        <button id="grpcHeaderBadge" class="grpc-badge connecting" type="button" title="Click to send live gRPC Ping probe">
          <span class="grpc-dot"></span>
          <span id="grpcBadgeText">gRPC H2 &middot; Connecting&hellip;</span>
        </button>
        <button id="refreshAllBtn" class="secondary">Refresh Stats</button>
        <button id="logoutBtn" class="secondary">Sign Out</button>
      </div>
    </div>
    <div class="grid">
      <div class="card">
        <div style="display:flex;flex-wrap:wrap;gap:10px;justify-content:space-between;align-items:center;">
          <div>
            <h2>Storage Breakdown</h2>
            <p class="subtitle">Live usage by category and file type powered by Recharts</p>
          </div>
          <div id="chartMountControls" class="actions"></div>
        </div>
        <div id="storageChartRoot"><p class="subtitle" style="margin-top:16px;">Loading storage analytics&hellip;</p></div>
      </div>
      <div class="card">
        <h2>Android Quick-Connect</h2>
        <p class="subtitle">Open PocketDrive on Android &rarr; Scan Server QR to pair instantly.</p>
        <div class="qr-box">
          <img id="qrImg" alt="Server QR Pairing Code" width="220" height="220" />
          <div style="margin-top:14px;"><button id="refreshQrBtn">Refresh QR Code</button></div>
        </div>
        <div style="margin-top:18px;padding-top:16px;border-top:1px solid var(--border);">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
            <h2>gRPC Bidirectional Sync</h2>
            <span id="grpcCardStatePill" class="pill" style="font-size:11px;">HTTP/2</span>
          </div>
          <p class="subtitle">Full-duplex HTTP/2 Protobuf streaming for instant cross-device delta sync.</p>
          <div id="grpcEndpointBox" class="mono" style="margin-top:10px;padding:10px 12px;border-radius:12px;background:var(--surface-alt);border:1px solid var(--border);word-break:break-all;">grpc://localhost:50051</div>
          <div class="grpc-meta">
            <div class="grpc-stat"><div class="grpc-stat-label">Active Streams</div><div id="grpcActiveStreams" class="grpc-stat-val">0</div></div>
            <div class="grpc-stat"><div class="grpc-stat-label">RTT Latency</div><div id="grpcLatency" class="grpc-stat-val">&mdash;</div></div>
            <div class="grpc-stat"><div class="grpc-stat-label">Frames In / Out</div><div id="grpcFrames" class="grpc-stat-val">0 / 0</div></div>
            <div class="grpc-stat"><div class="grpc-stat-label">Sync Cursor</div><div id="grpcCursor" class="grpc-stat-val">0</div></div>
          </div>
          <div style="margin-top:10px;display:flex;gap:8px;align-items:center;">
            <button id="grpcPingBtn" class="secondary" type="button">Test gRPC Ping</button>
            <span id="grpcPingMsg" class="subtitle" style="margin:0;font-size:12px;"></span>
          </div>
        </div>
      </div>
    </div>
  </div>

  <script crossorigin src="https://unpkg.com/react@18.3.1/umd/react.production.min.js"></script>
  <script crossorigin src="https://unpkg.com/react-dom@18.3.1/umd/react-dom.production.min.js"></script>
  <script crossorigin src="https://unpkg.com/prop-types@15.8.1/prop-types.min.js"></script>
  <script crossorigin src="https://unpkg.com/recharts@2.12.7/umd/Recharts.js"></script>
  <script>
    let sessionToken = null;
    let breakdownRoot = null;
    let grpcEventSource = null;
    let grpcPollTimer = null;
    const authSection = document.getElementById('authSection');
    const dashboardSection = document.getElementById('dashboardSection');
    const passcodeWrap = document.getElementById('passcodeWrap');
    const authMsg = document.getElementById('authMsg');

    function updateGrpcUi(st) {
      const badge = document.getElementById('grpcHeaderBadge');
      const badgeText = document.getElementById('grpcBadgeText');
      const endpointBox = document.getElementById('grpcEndpointBox');
      const cardPill = document.getElementById('grpcCardStatePill');
      if (!badge || !badgeText || !st) return;
      const streams = Number(st.activeStreams) || 0;
      const lat = Number(st.avgLatencyMs) || 0;
      const isStreaming = st.state === 'streaming' || streams > 0;
      const isReady = st.enabled && st.state !== 'offline';
      badge.className = 'grpc-badge ' + (isStreaming ? 'streaming' : isReady ? 'live' : 'offline');
      badgeText.textContent = isStreaming
        ? 'gRPC H2 · ' + streams + ' active' + (lat > 0 ? ' · ' + lat + ' ms' : '')
        : isReady
          ? 'gRPC H2 · Ready' + (lat > 0 ? ' · ' + lat + ' ms' : '')
          : 'gRPC · Offline';
      if (endpointBox) endpointBox.textContent = 'grpc://' + window.location.hostname + ':' + (st.grpcPort || 50051);
      if (cardPill) cardPill.textContent = (st.transport || 'h2c').toUpperCase();
      const sEl = document.getElementById('grpcActiveStreams');
      const lEl = document.getElementById('grpcLatency');
      const fEl = document.getElementById('grpcFrames');
      const cEl = document.getElementById('grpcCursor');
      if (sEl) sEl.textContent = String(streams);
      if (lEl) lEl.textContent = lat > 0 ? lat + ' ms' : '—';
      if (fEl) fEl.textContent = (st.totalFramesIn || 0) + ' / ' + (st.totalFramesOut || 0);
      if (cEl) cEl.textContent = String(st.latestCursor || 0);
    }

    async function fetchGrpcStatus() {
      try {
        const res = await fetch('/api/grpc/status');
        if (!res.ok) throw new Error('HTTP ' + res.status);
        updateGrpcUi(await res.json());
      } catch {
        const badge = document.getElementById('grpcHeaderBadge');
        const badgeText = document.getElementById('grpcBadgeText');
        if (badge) badge.className = 'grpc-badge offline';
        if (badgeText) badgeText.textContent = 'gRPC · Reconnecting…';
      }
    }

    function connectGrpcLiveStream() {
      if (grpcEventSource) { try { grpcEventSource.close(); } catch {} grpcEventSource = null; }
      if (grpcPollTimer) { clearInterval(grpcPollTimer); grpcPollTimer = null; }
      fetchGrpcStatus();
      if (window.EventSource) {
        grpcEventSource = new EventSource('/api/grpc/stream');
        grpcEventSource.addEventListener('grpc-status', (ev) => {
          try { updateGrpcUi(JSON.parse(ev.data)); } catch {}
        });
        grpcEventSource.onerror = () => {
          if (!grpcPollTimer) grpcPollTimer = setInterval(fetchGrpcStatus, 4000);
        };
      } else {
        grpcPollTimer = setInterval(fetchGrpcStatus, 4000);
      }
    }

    async function sendGrpcBinaryPing() {
      const msgEl = document.getElementById('grpcPingMsg');
      if (msgEl) msgEl.textContent = 'Pinging…';
      const t0 = performance.now();
      try {
        let v = BigInt(Date.now());
        const payload = [0x08];
        while (v >= 0x80n) { payload.push(Number((v & 0x7fn) | 0x80n)); v >>= 7n; }
        payload.push(Number(v));
        const len = payload.length;
        const frame = new Uint8Array([0, (len >>> 24) & 255, (len >>> 16) & 255, (len >>> 8) & 255, len & 255, ...payload]);
        const res = await fetch('/pocketdrive.sync.v1.DriveSyncService/Ping', {
          method: 'POST',
          headers: { 'Content-Type': 'application/grpc-web+proto' },
          body: frame
        });
        if (!res.ok) throw new Error('HTTP ' + res.status);
        await res.arrayBuffer();
        const rtt = Math.max(0.1, performance.now() - t0).toFixed(1);
        if (msgEl) msgEl.textContent = 'Pong · ' + rtt + ' ms';
        await fetchGrpcStatus();
      } catch {
        if (msgEl) msgEl.textContent = 'Ping failed';
      }
    }

    function formatBytes(bytes) {
      const val = Math.max(0, Number(bytes) || 0);
      if (val < 1024) return val + ' B';
      if (val < 1024 * 1024) return (val / 1024).toFixed(1) + ' KB';
      if (val < 1024 * 1024 * 1024) return (val / (1024 * 1024)).toFixed(1) + ' MB';
      return (val / (1024 * 1024 * 1024)).toFixed(2) + ' GB';
    }

    fetch('/api/auth/status').then(r => r.json()).then(st => {
      if (st.passcodeConfigured) passcodeWrap.classList.remove('hidden');
    }).catch(() => {});

    function renderFallbackBreakdown(container, data) {
      const cats = Array.isArray(data.categories) ? data.categories : [];
      const usedPct = data.totalBytes > 0 ? Math.min(100, (data.usedBytes / data.totalBytes) * 100) : 0;
      container.innerHTML =
        '<div class="kpi-grid">' +
          '<div class="kpi"><div class="kpi-label">Used</div><div class="kpi-val">' + formatBytes(data.usedBytes) + '</div></div>' +
          '<div class="kpi"><div class="kpi-label">Free</div><div class="kpi-val">' + formatBytes(data.freeBytes) + '</div></div>' +
          '<div class="kpi"><div class="kpi-label">Files</div><div class="kpi-val">' + (data.fileCount || 0) + '</div></div>' +
          '<div class="kpi"><div class="kpi-label">Folders</div><div class="kpi-val">' + (data.folderCount || 0) + '</div></div>' +
        '</div>' +
        '<div class="quota-track"><div class="quota-fill" style="width:' + usedPct.toFixed(1) + '%"></div></div>' +
        '<div class="fallback-bar-wrap">' +
          cats.map(c =>
            '<div><div style="display:flex;justify-content:space-between;font-size:13px;">' +
            '<span><span class="swatch" style="margin-right:8px;background:' + c.color + '"></span>' + c.label + ' (' + c.fileCount + ')</span>' +
            '<span class="mono">' + formatBytes(c.bytes) + ' &middot; ' + c.percent + '%</span></div>' +
            '<div class="fallback-bar-track"><div class="fallback-bar-fill" style="width:' + Math.max(0, Math.min(100, c.percent)) + '%;background:' + c.color + '"></div></div></div>'
          ).join('') +
        '</div>';
    }

    function StorageDashboardApp({ data }) {
      const h = React.createElement;
      const [mode, setMode] = React.useState('both');
      const [selectedCategory, setSelectedCategory] = React.useState(null);
      const R = window.Recharts;
      const categories = Array.isArray(data.categories) ? data.categories : [];
      const nonZeroCats = categories.filter(c => c.bytes > 0);
      const fileTypes = Array.isArray(data.byFileType) ? data.byFileType.filter(t => t.bytes > 0) : [];
      const usedPct = data.totalBytes > 0 ? Math.min(100, (data.usedBytes / data.totalBytes) * 100) : 0;
      const activeCategoryObj = selectedCategory ? categories.find(c => c.key === selectedCategory) : null;
      const filteredTypes = selectedCategory ? fileTypes.filter(t => t.category === selectedCategory) : fileTypes;
      const controlsMount = document.getElementById('chartMountControls');
      const modeButtons = [['both', 'Overview'], ['category', 'By Category'], ['type', 'By File Type']].map(([key, label]) =>
        h('button', { key, className: 'chip' + (mode === key ? ' active' : ''), onClick: () => setMode(key) }, label)
      );
      const controlsPortal = controlsMount && window.ReactDOM.createPortal ? ReactDOM.createPortal(modeButtons, controlsMount) : null;
      const tip = ({ active, payload }) => {
        if (!active || !payload || !payload.length) return null;
        const item = payload[0].payload;
        return h('div', { style: { background: '#fff', border: '1px solid #dfe3e8', borderRadius: 12, padding: '8px 12px', fontSize: 12 } },
          h('div', { style: { fontWeight: 700 } }, item.label),
          h('div', { className: 'mono' }, formatBytes(item.bytes) + ' (' + item.percent + '%)'),
          h('div', { style: { color: '#5f6368' } }, item.fileCount + (item.fileCount === 1 ? ' file' : ' files'))
        );
      };
      const donutPanel = h('div', { className: 'chart-panel', key: 'donut' },
        h('div', { className: 'chart-title' }, activeCategoryObj ? ('Category · ' + activeCategoryObj.label) : 'Used space by category'),
        nonZeroCats.length === 0
          ? h('div', { className: 'empty-chart' }, 'No active files yet — upload from PocketDrive Android to see live charts.')
          : h('div', { style: { width: '100%', height: 240 } },
              h(R.ResponsiveContainer, { width: '100%', height: '100%' },
                h(R.PieChart, null,
                  h(R.Pie, {
                    data: nonZeroCats, dataKey: 'bytes', nameKey: 'label', cx: '50%', cy: '50%',
                    innerRadius: 58, outerRadius: 90, paddingAngle: 2, stroke: '#fff', strokeWidth: 2,
                    onClick: (entry) => setSelectedCategory(prev => prev === entry.key ? null : entry.key)
                  }, nonZeroCats.map(entry => h(R.Cell, { key: entry.key, fill: entry.color, fillOpacity: !selectedCategory || selectedCategory === entry.key ? 1 : 0.28 }))),
                  h(R.Tooltip, { content: tip })
                )
              )
            )
      );
      const barPanel = h('div', { className: 'chart-panel', key: 'bar' },
        h('div', { className: 'chart-title' }, activeCategoryObj ? ('File types in ' + activeCategoryObj.label) : 'Top file types by space'),
        filteredTypes.length === 0
          ? h('div', { className: 'empty-chart' }, 'No files in this selection yet.')
          : h('div', { style: { width: '100%', height: 240 } },
              h(R.ResponsiveContainer, { width: '100%', height: '100%' },
                h(R.BarChart, { data: filteredTypes, margin: { top: 8, right: 8, left: 0, bottom: 8 } },
                  h(R.CartesianGrid, { strokeDasharray: '3 3', stroke: '#e5e9f0', vertical: false }),
                  h(R.XAxis, { dataKey: 'label', tick: { fontSize: 11, fill: '#5f6368' }, axisLine: false, tickLine: false }),
                  h(R.YAxis, { tickFormatter: formatBytes, tick: { fontSize: 11, fill: '#5f6368' }, axisLine: false, tickLine: false, width: 64 }),
                  h(R.Tooltip, { content: tip, cursor: { fill: 'rgba(11,87,208,0.06)' } }),
                  h(R.Bar, { dataKey: 'bytes', radius: [8, 8, 0, 0], maxBarSize: 42 },
                    filteredTypes.map(entry => h(R.Cell, { key: entry.key, fill: entry.color }))
                  )
                )
              )
            )
      );
      const panels = mode === 'category' ? [donutPanel] : mode === 'type' ? [barPanel] : [donutPanel, barPanel];
      return h(React.Fragment, null,
        controlsPortal,
        h('div', { className: 'kpi-grid' },
          h('div', { className: 'kpi' }, h('div', { className: 'kpi-label' }, 'Used Space'), h('div', { className: 'kpi-val' }, formatBytes(data.usedBytes))),
          h('div', { className: 'kpi' }, h('div', { className: 'kpi-label' }, 'Available'), h('div', { className: 'kpi-val' }, formatBytes(data.freeBytes))),
          h('div', { className: 'kpi' }, h('div', { className: 'kpi-label' }, 'Active Files'), h('div', { className: 'kpi-val' }, String(data.fileCount || 0))),
          h('div', { className: 'kpi' }, h('div', { className: 'kpi-label' }, 'Quota Used'), h('div', { className: 'kpi-val' }, usedPct.toFixed(1) + '%'))
        ),
        h('div', { className: 'quota-track' }, h('div', { className: 'quota-fill', style: { width: usedPct.toFixed(1) + '%' } })),
        h('div', { className: 'charts-row' + (mode !== 'both' ? ' single' : '') }, panels),
        h('div', { className: 'legend-list' }, categories.map(cat =>
          h('div', {
            key: cat.key,
            className: 'legend-row' + (selectedCategory === cat.key ? ' selected' : ''),
            onClick: () => setSelectedCategory(prev => prev === cat.key ? null : cat.key)
          },
            h('div', { className: 'legend-left' },
              h('span', { className: 'swatch', style: { background: cat.color } }),
              h('strong', { style: { fontWeight: 600 } }, cat.label),
              h('span', { style: { color: '#5f6368', fontSize: 12 } }, cat.fileCount + (cat.fileCount === 1 ? ' file' : ' files'))
            ),
            h('div', { className: 'mono' }, formatBytes(cat.bytes) + ' · ' + cat.percent + '%')
          )
        )),
        h('div', { className: 'pill-row' },
          h('span', { className: 'pill' }, 'Folders: ' + (data.folderCount || 0)),
          h('span', { className: 'pill' }, 'Trash: ' + formatBytes(data.trashedBytes || 0) + ' (' + (data.trashedCount || 0) + ')'),
          h('span', { className: 'pill' }, 'Spam: ' + formatBytes(data.spamBytes || 0) + ' (' + (data.spamCount || 0) + ')'),
          h('span', { className: 'pill' }, 'Total Quota: ' + formatBytes(data.totalBytes || 0))
        )
      );
    }

    async function loadStorageBreakdown() {
      const container = document.getElementById('storageChartRoot');
      if (!sessionToken) return;
      try {
        const res = await fetch('/api/storage/breakdown', { headers: { 'Authorization': 'Bearer ' + sessionToken } });
        if (!res.ok) throw new Error('HTTP ' + res.status);
        const data = await res.json();
        if (window.React && window.ReactDOM && window.Recharts) {
          if (!breakdownRoot && window.ReactDOM.createRoot) breakdownRoot = window.ReactDOM.createRoot(container);
          if (breakdownRoot) breakdownRoot.render(React.createElement(StorageDashboardApp, { data }));
          else window.ReactDOM.render(React.createElement(StorageDashboardApp, { data }), container);
        } else {
          renderFallbackBreakdown(container, data);
        }
      } catch (err) {
        container.innerHTML = '<p class="msg">Unable to load storage breakdown.</p>';
      }
    }

    const urlParams = new URLSearchParams(window.location.search);
    const challengeParam = urlParams.get('code_challenge') || '';
    const stateParam = urlParams.get('state') || '';
    const hasAppChallenge = Boolean(challengeParam && stateParam);
    if (hasAppChallenge) {
      const banner = document.getElementById('appAuthBanner');
      if (banner) banner.classList.remove('hidden');
    }

    async function showAppApproval() {
      const approveSection = document.getElementById('appApproveSection');
      const approveMsg = document.getElementById('approveMsg');
      authSection.classList.add('hidden');
      dashboardSection.classList.add('hidden');
      approveSection.classList.remove('hidden');
      try {
        const res = await fetch('/api/v1/auth/app-challenge/approve', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'Authorization': 'Bearer ' + sessionToken,
            'X-PocketDrive-Client': 'web'
          },
          body: JSON.stringify({ codeChallenge: challengeParam, state: stateParam })
        });
        const data = await res.json();
        if (!res.ok) throw new Error(data.error || 'Could not authorize app');
        document.getElementById('approveCode').textContent = data.displayCode;
        document.getElementById('approveQrImg').src = data.qrDataUrl;
        const openBtn = document.getElementById('openAppBtn');
        openBtn.href = data.deepLink;
        document.getElementById('copyCodeBtn').onclick = () => {
          if (navigator.clipboard) navigator.clipboard.writeText(data.displayCode).catch(() => {});
          approveMsg.style.color = '#137333';
          approveMsg.textContent = 'Copied ' + data.displayCode;
        };
      } catch (err) {
        approveMsg.textContent = err && err.message ? err.message : 'Authorization failed';
      }
    }

    const continueToWebBtn = document.getElementById('continueToWebBtn');
    if (continueToWebBtn) {
      continueToWebBtn.onclick = async () => {
        document.getElementById('appApproveSection').classList.add('hidden');
        dashboardSection.classList.remove('hidden');
        connectGrpcLiveStream();
        await Promise.all([loadQr(), loadStorageBreakdown()]);
      };
    }

    async function authenticate(endpoint) {
      authMsg.textContent = '';
      const identifier = document.getElementById('username').value.trim();
      const password = document.getElementById('password').value;
      const adminPasscode = document.getElementById('adminPasscode').value;
      const payload = endpoint.endsWith('/register')
        ? {
            username: identifier.includes('@') ? '' : identifier,
            email: identifier.includes('@') ? identifier : '',
            password,
            adminPasscode
          }
        : { identifier, username: identifier, password };
      const res = await fetch(endpoint, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-PocketDrive-Client': 'web'
        },
        body: JSON.stringify(payload)
      });
      const data = await res.json();
      if (!res.ok) {
        authMsg.textContent = data.error || 'Authentication failed';
        return;
      }
      sessionToken = data.token;
      document.getElementById('welcomeText').textContent = 'Signed in as ' + (data.user.displayName || data.user.username);
      if (hasAppChallenge) {
        await showAppApproval();
        return;
      }
      authSection.classList.add('hidden');
      dashboardSection.classList.remove('hidden');
      connectGrpcLiveStream();
      await Promise.all([loadQr(), loadStorageBreakdown()]);
    }

    async function loadQr() {
      if (!sessionToken) return;
      const res = await fetch('/api/v1/auth/pair-token', {
        method: 'POST',
        headers: { 'Authorization': 'Bearer ' + sessionToken }
      });
      if (!res.ok) return;
      const data = await res.json();
      document.getElementById('qrImg').src = data.qrDataUrl;
    }

    document.getElementById('loginBtn').onclick = () => authenticate('/api/v1/auth/login');
    document.getElementById('registerBtn').onclick = () => authenticate('/api/v1/auth/register');
    document.getElementById('refreshQrBtn').onclick = loadQr;
    document.getElementById('refreshAllBtn').onclick = () => Promise.all([loadQr(), loadStorageBreakdown(), fetchGrpcStatus()]);
    const grpcHeaderBadge = document.getElementById('grpcHeaderBadge');
    if (grpcHeaderBadge) grpcHeaderBadge.onclick = sendGrpcBinaryPing;
    const grpcPingBtn = document.getElementById('grpcPingBtn');
    if (grpcPingBtn) grpcPingBtn.onclick = sendGrpcBinaryPing;
    document.getElementById('logoutBtn').onclick = () => {
      const tok = sessionToken;
      if (tok) {
        fetch('/api/v1/auth/logout', { method: 'POST', headers: { 'Authorization': 'Bearer ' + tok } }).catch(() => {});
      }
      if (grpcEventSource) { try { grpcEventSource.close(); } catch {} grpcEventSource = null; }
      if (grpcPollTimer) { clearInterval(grpcPollTimer); grpcPollTimer = null; }
      sessionToken = null;
      dashboardSection.classList.add('hidden');
      document.getElementById('appApproveSection').classList.add('hidden');
      authSection.classList.remove('hidden');
    };
  </script>
</body>
</html>`);
});

app.get('/auth/app', (_req, res) => {
  res.redirect(302, '/' + (_req.originalUrl.includes('?') ? _req.originalUrl.slice(_req.originalUrl.indexOf('?')) : '?mode=register'));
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
  getQuotaForUser,
  getStorageBreakdownForUser,
  startGrpcServer,
  stopGrpcServer,
  broadcastGrpcDelta,
  getGrpcStatusSnapshot,
  encodeSyncClientFrame,
  decodeSyncClientFrame,
  encodeSyncServerFrame,
  decodeSyncServerFrame,
  encodePingRequest,
  encodeGrpcFrame,
  GrpcFrameDecoder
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

  startGrpcServer(GRPC_PORT).then(() => {
    console.log(`PocketDrive gRPC Sync (HTTP/2 h2c) listening on grpc://0.0.0.0:${boundGrpcPort}`);
  }).catch((err) => {
    console.warn(`PocketDrive gRPC HTTP/2 port unavailable (${err?.message}); falling back to gRPC-Web bridge.`);
  });

  const shutdown = (signal) => {
    console.log(`Received ${signal}, shutting down cleanly...`);
    clearInterval(cleanupTimer);
    stopGrpcServer().catch(() => {});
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
