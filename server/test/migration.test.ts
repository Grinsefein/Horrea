import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';

// Build a legacy (pre-unification) Horrea database before importing the server modules.
const tmpDataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pocketdrive-migration-test-'));
fs.mkdirSync(path.join(tmpDataDir, 'db'), { recursive: true });
const legacyDbPath = path.join(tmpDataDir, 'db', 'pocketdrive.sqlite');
const legacyDb = new DatabaseSync(legacyDbPath);
legacyDb.exec(`
  CREATE TABLE users (
    id TEXT PRIMARY KEY,
    username TEXT NOT NULL UNIQUE,
    display_name TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    role TEXT NOT NULL DEFAULT 'user',
    quota_bytes INTEGER NOT NULL,
    created_at INTEGER NOT NULL
  );
  CREATE TABLE files (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    parent_id TEXT,
    name TEXT NOT NULL,
    is_folder INTEGER NOT NULL DEFAULT 0,
    mime_type TEXT NOT NULL DEFAULT 'application/octet-stream',
    size_bytes INTEGER NOT NULL DEFAULT 0,
    storage_key TEXT,
    is_starred INTEGER NOT NULL DEFAULT 0,
    is_trashed INTEGER NOT NULL DEFAULT 0,
    version INTEGER NOT NULL DEFAULT 1,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
  );
`);
const legacySalt = crypto.randomBytes(16).toString('hex');
const legacyHash = `${legacySalt}:${crypto.scryptSync('password123', legacySalt, 64).toString('hex')}`;
legacyDb
  .prepare(
    `INSERT INTO users (id, username, display_name, password_hash, role, quota_bytes, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)`,
  )
  .run('legacy-user-1', 'legacy@example.com', 'Legacy Person', legacyHash, 'admin', 123456, 1000);
legacyDb
  .prepare(
    `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, version, created_at, updated_at)
     VALUES (?, ?, NULL, ?, 1, 'inode/directory', 0, 1, ?, ?)`,
  )
  .run('legacy-folder-1', 'legacy-user-1', 'Old Folder', 1000, 1000);
legacyDb.close();

process.env.DATA_DIR = tmpDataDir;
process.env.DEFAULT_QUOTA_BYTES = String(50 * 1024 * 1024);
process.env.SESSION_SECRET = 'horrea-migration-test-secret';

const { app } = await import('../src/app.ts');
const { db } = await import('../src/db/database.ts');

let server: import('node:http').Server;
let baseUrl = '';

test.before(async () => {
  await new Promise<void>((resolve) => {
    server = app.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      const port = typeof addr === 'object' && addr ? addr.port : 0;
      baseUrl = `http://127.0.0.1:${port}`;
      resolve();
    });
  });
});

test.after(async () => {
  if (server) {
    server.closeAllConnections?.();
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
  try {
    db.close();
  } catch {
    // ignore
  }
  fs.rmSync(tmpDataDir, { recursive: true, force: true });
});

async function request(method: string, urlPath: string, body?: unknown) {
  const res = await fetch(baseUrl + urlPath, {
    method,
    headers: {
      Connection: 'close',
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json: any = null;
  try {
    json = JSON.parse(text);
  } catch {
    // non-JSON
  }
  return { status: res.status, json };
}

test('legacy users table is rebuilt to canonical schema without losing files or quota', async () => {
  const columns = db.all<{ name: string }>('PRAGMA table_info(users)').map((c) => c.name);
  assert.ok(columns.includes('name'));
  assert.ok(columns.includes('email'));
  assert.ok(columns.includes('username'));
  assert.ok(columns.includes('updated_at'));
  assert.ok(columns.includes('quota_bytes'));
  assert.ok(!columns.includes('display_name'));

  const user = db.get<Record<string, any>>('SELECT * FROM users WHERE id = ?', ['legacy-user-1']);
  assert.equal(user?.name, 'Legacy Person');
  assert.equal(user?.username, 'legacy@example.com');
  assert.equal(user?.email, null);
  assert.equal(user?.quota_bytes, 123456);
  assert.equal(user?.updated_at, 1000);

  const folder = db.get<Record<string, any>>('SELECT * FROM files WHERE id = ?', ['legacy-folder-1']);
  assert.equal(folder?.name, 'Old Folder');

  // Legacy scrypt salt:hash password still logs in and is rehashed to the canonical format.
  const login = await request('POST', '/api/auth/login', {
    username: 'legacy@example.com',
    password: 'password123',
  });
  assert.equal(login.status, 200);
  assert.equal(login.json.user.displayName, 'Legacy Person');
  assert.equal(login.json.user.role, 'admin');
  const updated = db.get<Record<string, any>>('SELECT password_hash FROM users WHERE id = ?', [
    'legacy-user-1',
  ]);
  assert.ok(String(updated?.password_hash).startsWith('scrypt$'));
});

test('cross-field identifier collisions from legacy data return IDENTITY_CONFLICT', async () => {
  // The migrated user's username looks like an email (legacy DB had no @ restriction).
  const res = await request('POST', '/api/v1/auth/register', {
    email: 'legacy@example.com',
    password: 'password123',
  });
  assert.equal(res.status, 409);
  assert.equal(res.json.code, 'IDENTITY_CONFLICT');
});
