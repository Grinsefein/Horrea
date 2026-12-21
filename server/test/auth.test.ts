import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const tmpDataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pocketdrive-auth-test-'));
process.env.DATA_DIR = tmpDataDir;
process.env.DEFAULT_QUOTA_BYTES = String(10 * 1024 * 1024);
process.env.SESSION_SECRET = 'horrea-auth-test-secret';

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

async function request(method: string, urlPath: string, token: string | null, body?: unknown) {
  const res = await fetch(baseUrl + urlPath, {
    method,
    headers: {
      Connection: 'close',
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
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
  return { status: res.status, json, text };
}

test('canonical health and auth endpoints work alongside legacy routes', async () => {
  for (const p of ['/api/health', '/api/v1/health']) {
    const res = await request('GET', p, null);
    assert.equal(res.status, 200);
    assert.equal(res.json.ok, true);
    assert.equal(res.json.app, 'horrea');
    assert.equal(res.json.service, 'pocketdrive-server');
    assert.equal(res.json.name, 'PocketDrive Server');
    assert.equal(res.json.sso.enabled, false);
  }

  const status = await request('GET', '/api/v1/auth/status', null);
  assert.equal(status.status, 200);
  assert.equal(status.json.allowRegistration, true);
  assert.equal(status.json.passcodeConfigured, false);
  assert.equal(status.json.needsAdminSetup, true);
  assert.deepEqual(status.json.sso, { enabled: false, providers: [] });

  const legacyStatus = await request('GET', '/api/auth/status', null);
  assert.equal(legacyStatus.status, 200);
  assert.equal(legacyStatus.json.needsAdminSetup, true);
});

test('normalization, nullable email/username, and email-or-username login', async () => {
  // Username-only legacy registration keeps email NULL.
  const regUser = await request('POST', '/api/auth/register', null, {
    username: '  Alice ',
    password: 'password123',
  });
  assert.equal(regUser.status, 201);
  assert.equal(regUser.json.user.username, 'alice');
  assert.equal(regUser.json.user.email, null);
  assert.equal(regUser.json.user.displayName, 'alice');
  assert.equal(regUser.json.user.role, 'admin');

  // Email-only legacy registration derives username from the email local part.
  const regEmail = await request('POST', '/api/auth/register', null, {
    email: '  Bob.Smith@Example.COM ',
    password: 'password123',
    displayName: 'Bob',
  });
  assert.equal(regEmail.status, 201);
  assert.equal(regEmail.json.user.email, 'bob.smith@example.com');
  assert.equal(regEmail.json.user.username, 'bob.smith');
  assert.equal(regEmail.json.user.displayName, 'Bob');

  // Legacy login accepts either identifier; canonical login accepts identifier too.
  const loginByUsername = await request('POST', '/api/auth/login', null, {
    username: 'ALICE',
    password: 'password123',
  });
  assert.equal(loginByUsername.status, 200);
  const loginByEmail = await request('POST', '/api/auth/login', null, {
    username: 'BOB.SMITH@example.com',
    password: 'password123',
  });
  assert.equal(loginByEmail.status, 200);

  const canonicalLogin = await request('POST', '/api/v1/auth/login', null, {
    identifier: 'alice',
    password: 'password123',
  });
  assert.equal(canonicalLogin.status, 200);
  const token = canonicalLogin.json.token;

  const me = await request('GET', '/api/v1/auth/me', token);
  assert.equal(me.status, 200);
  assert.equal(me.json.user.username, 'alice');
  assert.equal(me.json.user.email, null);
  assert.equal(me.json.user.displayName, 'alice');

  // Empty strings normalize to NULL.
  const regCanonical = await request('POST', '/api/v1/auth/register', null, {
    username: 'carol',
    email: '',
    password: 'password123',
  });
  assert.equal(regCanonical.status, 201);
  assert.equal(regCanonical.json.user.email, null);
  assert.equal(regCanonical.json.user.username, 'carol');

  const regEmailOnly = await request('POST', '/api/v1/auth/register', null, {
    email: 'dave@example.com',
    username: '',
    password: 'password123',
  });
  assert.equal(regEmailOnly.status, 201);
  assert.equal(regEmailOnly.json.user.username, null);
  assert.equal(regEmailOnly.json.user.email, 'dave@example.com');
});

test('duplicate identifiers return contract error codes', async () => {
  const dupUsername = await request('POST', '/api/v1/auth/register', null, {
    username: 'alice',
    email: 'other@example.com',
    password: 'password123',
  });
  assert.equal(dupUsername.status, 409);
  assert.equal(dupUsername.json.code, 'USERNAME_TAKEN');

  const dupEmail = await request('POST', '/api/v1/auth/register', null, {
    username: 'other-user',
    email: 'BOB.SMITH@example.com',
    password: 'password123',
  });
  assert.equal(dupEmail.status, 409);
  assert.equal(dupEmail.json.code, 'EMAIL_TAKEN');

  const legacyDup = await request('POST', '/api/auth/register', null, {
    username: 'alice',
    password: 'password123',
  });
  assert.equal(legacyDup.status, 409);

  const shortPassword = await request('POST', '/api/v1/auth/register', null, {
    username: 'shorty',
    password: 'short',
  });
  assert.equal(shortPassword.status, 400);
  assert.equal(shortPassword.json.code, 'INVALID_INPUT');
});

test('logout is idempotent 204', async () => {
  const res = await request('POST', '/api/v1/auth/logout', null, {});
  assert.equal(res.status, 204);
});
