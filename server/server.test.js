import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import { registerHooks } from 'node:module';

// Provide lightweight functional shims when running outside an npm-installed node_modules tree
function installOfflineShimsIfNeeded() {
  const hasNodeModules = fs.existsSync(new URL('./node_modules/express/package.json', import.meta.url));
  if (hasNodeModules) return;

  const expressShim = `
    import http from 'node:http';
    import { EventEmitter } from 'node:events';

    function matchPath(pattern, actualPath) {
      const pParts = pattern.split('/').filter(Boolean);
      const aParts = actualPath.split('/').filter(Boolean);
      if (pParts.length !== aParts.length) return null;
      const params = {};
      for (let i = 0; i < pParts.length; i++) {
        if (pParts[i].startsWith(':')) {
          params[pParts[i].slice(1)] = decodeURIComponent(aParts[i]);
        } else if (pParts[i] !== aParts[i]) {
          return null;
        }
      }
      return params;
    }

    function readBody(req) {
      return new Promise((resolve, reject) => {
        const chunks = [];
        req.on('data', (c) => chunks.push(c));
        req.on('end', () => resolve(Buffer.concat(chunks)));
        req.on('error', reject);
      });
    }

    export default function express() {
      const routes = [];
      const middlewares = [];
      const errorHandlers = [];
      const settings = {};

      const app = (req, res) => {
        const parsedUrl = new URL(req.url, 'http://localhost');
        req.path = parsedUrl.pathname;
        req.query = Object.fromEntries(parsedUrl.searchParams.entries());
        req.params = {};
        req.protocol = 'http';

        res.status = (code) => { res.statusCode = code; return res; };
        res.setHeader = res.setHeader.bind(res);
        res.json = (data) => {
          if (!res.headersSent) res.setHeader('Content-Type', 'application/json; charset=utf-8');
          res.end(JSON.stringify(data));
        };
        res.send = (body) => {
          if (Buffer.isBuffer(body) || typeof body === 'string') res.end(body);
          else res.end(String(body ?? ''));
        };

        const runError = (err) => {
          if (errorHandlers.length > 0) {
            let idx = 0;
            const next = (e) => {
              const fn = errorHandlers[idx++];
              if (fn) fn(e, req, res, next);
            };
            next(err);
          } else {
            res.statusCode = err?.status || 500;
            res.end(JSON.stringify({ error: err?.message || 'Error' }));
          }
        };

        let mIdx = 0;
        const runMw = () => {
          if (mIdx < middlewares.length) {
            const mw = middlewares[mIdx++];
            try {
              mw(req, res, (err) => (err ? runError(err) : runMw()));
            } catch (e) { runError(e); }
            return;
          }
          for (const r of routes) {
            if (r.method !== req.method) continue;
            const params = matchPath(r.path, req.path);
            if (!params) continue;
            req.params = params;
            let hIdx = 0;
            const next = (err) => {
              if (err) return runError(err);
              const fn = r.handlers[hIdx++];
              if (!fn) return;
              try {
                const out = fn(req, res, next);
                if (out && typeof out.catch === 'function') out.catch(runError);
              } catch (e) { runError(e); }
            };
            next();
            return;
          }
          res.statusCode = 404;
          res.json({ error: 'Not found' });
        };
        runMw();
      };

      app.set = (k, v) => { settings[k] = v; };
      app.disable = () => {};
      app.use = (fn) => {
        if (fn.length === 4) errorHandlers.push(fn);
        else middlewares.push(fn);
      };
      for (const m of ['get', 'post', 'put', 'patch', 'delete']) {
        app[m] = (p, ...handlers) => routes.push({ method: m.toUpperCase(), path: p, handlers });
      }
      app.listen = (port, host, cb) => {
        const srv = http.createServer(app);
        return srv.listen(port, host, cb);
      };
      return app;
    }

    express.json = () => async (req, _res, next) => {
      const ct = String(req.headers['content-type'] || '');
      if (!ct.includes('application/json')) return next();
      const buf = await readBody(req);
      req._rawRead = true;
      if (buf.length === 0) { req.body = {}; return next(); }
      try {
        req.body = JSON.parse(buf.toString('utf8'));
        next();
      } catch (e) {
        e.type = 'entity.parse.failed';
        next(e);
      }
    };

    express.text = (opts = {}) => async (req, _res, next) => {
      if (req._rawRead || Buffer.isBuffer(req.body)) return next();
      const ct = String(req.headers['content-type'] || '');
      if (!ct.startsWith('text/')) return next();
      const buf = await readBody(req);
      req._rawRead = true;
      req.body = buf.toString('utf8');
      next();
    };

    express.raw = (opts = {}) => async (req, _res, next) => {
      const buf = await readBody(req);
      req._rawRead = true;
      req.body = buf;
      next();
    };
  `;

  const multerShim = `
    import fs from 'node:fs';
    import path from 'node:path';
    import crypto from 'node:crypto';

    function parseMultipart(buffer, boundary) {
      const fields = {};
      let filePart = null;
      const delim = Buffer.from('--' + boundary);
      let start = buffer.indexOf(delim);
      while (start !== -1) {
        const next = buffer.indexOf(delim, start + delim.length);
        if (next === -1) break;
        const part = buffer.subarray(start + delim.length + 2, next - 2);
        const headerEnd = part.indexOf(Buffer.from('\\r\\n\\r\\n'));
        if (headerEnd !== -1) {
          const headerText = part.subarray(0, headerEnd).toString('utf8');
          const content = part.subarray(headerEnd + 4);
          const nameMatch = /name="([^"]+)"/.exec(headerText);
          const fileMatch = /filename="([^"]*)"/.exec(headerText);
          const typeMatch = /Content-Type:\\s*([^\\r\\n]+)/i.exec(headerText);
          if (nameMatch) {
            if (fileMatch) {
              filePart = {
                fieldname: nameMatch[1],
                originalname: fileMatch[1],
                mimetype: typeMatch ? typeMatch[1].trim() : 'application/octet-stream',
                buffer: content
              };
            } else {
              fields[nameMatch[1]] = content.toString('utf8');
            }
          }
        }
        start = next;
      }
      return { fields, filePart };
    }

    export default function multer(opts) {
      return {
        single: () => (req, _res, next) => {
          const ct = String(req.headers['content-type'] || '');
          const bMatch = /boundary=([^;\\s]+)/.exec(ct);
          if (!bMatch) return next();
          const chunks = [];
          req.on('data', (c) => chunks.push(c));
          req.on('end', () => {
            const full = Buffer.concat(chunks);
            const { fields, filePart } = parseMultipart(full, bMatch[1].replace(/^"|"$/g, ''));
            req.body = fields;
            if (filePart) {
              opts.storage.getDestination(req, filePart, (_e1, dest) => {
                opts.storage.getFilename(req, filePart, (_e2, fname) => {
                  const fullPath = path.join(dest, fname);
                  fs.writeFileSync(fullPath, filePart.buffer);
                  req.file = {
                    ...filePart,
                    path: fullPath,
                    size: filePart.buffer.length
                  };
                  next();
                });
              });
            } else {
              next();
            }
          });
        }
      };
    }
    multer.diskStorage = (cfg) => ({
      getDestination: cfg.destination,
      getFilename: cfg.filename
    });
  `;

  const qrcodeShim = `
    export default {
      async toDataURL(text) {
        return 'data:image/png;base64,' + Buffer.from(text).toString('base64');
      }
    };
  `;

  const shims = {
    express: expressShim,
    multer: multerShim,
    qrcode: qrcodeShim
  };

  registerHooks({
    resolve(specifier, context, nextResolve) {
      if (Object.hasOwn(shims, specifier)) {
        return { shortCircuit: true, url: `shim:///${specifier}` };
      }
      return nextResolve(specifier, context);
    },
    load(url, context, nextLoad) {
      if (url.startsWith('shim:///')) {
        const key = url.slice('shim:///'.length);
        return { shortCircuit: true, format: 'module', source: shims[key] };
      }
      return nextLoad(url, context);
    }
  });
}

installOfflineShimsIfNeeded();

const tmpDataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pocketdrive-test-'));
process.env.DATA_DIR = tmpDataDir;
process.env.DEFAULT_QUOTA_BYTES = String(50 * 1024); // 50 KB quota for strict quota tests
process.env.SESSION_SECRET = 'test-session-secret-only';

const srvMod = await import('./server.js');
const {
  app,
  db,
  sanitizeFileName,
  escapeLikePattern,
  hashPassword,
  verifyPassword,
  signSessionToken,
  verifySessionToken,
  resolveUserStoragePath,
  cleanupStaleTempAndCodes,
  invalidateQuotaCache
} = srvMod;

let server;
let baseUrl;

test.before(async () => {
  await new Promise((resolve) => {
    server = app.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      baseUrl = `http://127.0.0.1:${addr.port}`;
      resolve();
    });
  });
});

test.after(async () => {
  if (server) {
    await new Promise((resolve) => server.close(resolve));
  }
  fs.rmSync(tmpDataDir, { recursive: true, force: true });
});

test('pure helpers sanitize filenames, escape LIKE wildcards, and reject path traversal', async () => {
  assert.equal(sanitizeFileName('..'), 'Untitled');
  assert.equal(sanitizeFileName('.'), 'Untitled');
  assert.equal(sanitizeFileName('../a/b\\c\n.txt'), '.._a_b_c_.txt');
  assert.equal(escapeLikePattern('100%_done\\now'), '100\\%\\_done\\\\now');

  const hash = hashPassword('secret123');
  assert.equal(verifyPassword('secret123', hash), true);
  assert.equal(verifyPassword('wrongpass', hash), false);

  const tok = signSessionToken({ id: 'u1', username: 'alex', role: 'admin' });
  assert.equal(verifySessionToken(tok)?.sub, 'u1');
  assert.equal(verifySessionToken(tok + 'tamper'), null);

  await assert.rejects(() => resolveUserStoragePath('u1', '..'), /Invalid storage key|Path traversal/);
  const safePath = await resolveUserStoragePath('u1', '../../evil.bin');
  assert.ok(safePath.endsWith(path.join('u1', 'evil.bin')));
});

test('concurrent first-run register grants admin to exactly one user and rejects duplicates', async () => {
  const responses = await Promise.all([
    fetch(`${baseUrl}/api/auth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: 'alice', password: 'password123' })
    }),
    fetch(`${baseUrl}/api/auth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: 'bob', password: 'password123' })
    }),
    fetch(`${baseUrl}/api/auth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: 'alice', password: 'password123' })
    })
  ]);

  const payloads = await Promise.all(responses.map(async (r) => ({ status: r.status, body: await r.json() })));
  const created = payloads.filter((p) => p.status === 201);
  const admins = created.filter((p) => p.body.user.role === 'admin');
  const conflicts = payloads.filter((p) => p.status === 409);

  assert.equal(created.length, 2);
  assert.equal(admins.length, 1);
  assert.equal(conflicts.length, 1);
});

test('single-use pair-code prevents concurrent double redemption', async () => {
  const loginRes = await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  });
  const { token } = await loginRes.json();

  const pairRes = await fetch(`${baseUrl}/api/auth/pair-token`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` }
  });
  const { pairCode } = await pairRes.json();

  const exchanges = await Promise.all([
    fetch(`${baseUrl}/api/auth/pair-exchange`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pairCode })
    }),
    fetch(`${baseUrl}/api/auth/pair-exchange`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pairCode })
    })
  ]);

  const statuses = exchanges.map((r) => r.status).sort();
  assert.deepEqual(statuses, [200, 401]);
});

test('folders, move cycles, LIKE escaping, cascading trash, and restore-to-root behave accurately', async () => {
  const loginRes = await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  });
  const { token } = await loginRes.json();
  const headers = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' };

  const f1 = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers,
    body: JSON.stringify({ name: 'Parent' })
  })).json();
  const f2 = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers,
    body: JSON.stringify({ name: 'Child_100%', parentId: f1.id })
  })).json();

  // Moving folder into its own descendant must be rejected with 400
  const cycleRes = await fetch(`${baseUrl}/api/files/${f1.id}`, {
    method: 'PATCH',
    headers,
    body: JSON.stringify({ parentId: f2.id })
  });
  assert.equal(cycleRes.status, 400);

  // LIKE wildcard escaping: searching '%' should match 'Child_100%' only, not 'Parent'
  const searchPct = await (await fetch(`${baseUrl}/api/files?search=${encodeURIComponent('%')}`, { headers })).json();
  assert.equal(searchPct.items.length, 1);
  assert.equal(searchPct.items[0].id, f2.id);

  // Trashing Parent cascades to Child_100%
  await fetch(`${baseUrl}/api/files/${f1.id}`, {
    method: 'PATCH',
    headers,
    body: JSON.stringify({ isTrashed: true })
  });
  const activeSearch = await (await fetch(`${baseUrl}/api/files?search=Child`, { headers })).json();
  assert.equal(activeSearch.items.length, 0);

  // Restoring child while parent is still trashed promotes child to Root (parentId = null)
  const restoredChild = await (await fetch(`${baseUrl}/api/files/${f2.id}`, {
    method: 'PATCH',
    headers,
    body: JSON.stringify({ isTrashed: false })
  })).json();
  assert.equal(restoredChild.isTrashed, false);
  assert.equal(restoredChild.parentId, null);

  // Malformed JSON returns clean 400 JSON instead of HTML
  const badJsonRes = await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers,
    body: '{not-valid-json'
  });
  assert.equal(badJsonRes.status, 400);
  const badJson = await badJsonRes.json();
  assert.ok(badJson.error);
});

test('concurrent chunked uploads, single-claim completion, quota enforcement, and RFC 9110 Range streaming', async () => {
  const loginRes = await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'bob', password: 'password123' })
  });
  const { token } = await loginRes.json();

  const initRes = await fetch(`${baseUrl}/api/files/upload-init`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ id: 'chunk-file-1', name: 'video.bin', mimeType: 'application/octet-stream', totalBytes: 20 })
  });
  assert.equal(initRes.status, 201);
  const { uploadId } = await initRes.json();

  // Fire two chunks concurrently — upload lock must serialize both cleanly to 20 bytes total
  const [c1, c2] = await Promise.all([
    fetch(`${baseUrl}/api/files/upload-chunk/${uploadId}`, {
      method: 'PUT',
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/octet-stream' },
      body: Buffer.from('0123456789')
    }),
    fetch(`${baseUrl}/api/files/upload-chunk/${uploadId}`, {
      method: 'PUT',
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/octet-stream' },
      body: Buffer.from('ABCDEFGHIJ')
    })
  ]);
  assert.equal(c1.status, 200);
  assert.equal(c2.status, 200);

  // Exceeding 50 KB quota mid-chunk must fail with 507
  const tooBigChunk = await fetch(`${baseUrl}/api/files/upload-chunk/${uploadId}`, {
    method: 'PUT',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/octet-stream' },
    body: Buffer.alloc(60 * 1024, 0x78)
  });
  assert.equal(tooBigChunk.status, 507);

  // Concurrent upload-complete race: only ONE succeeds (201), duplicate returns 404
  const [comp1, comp2] = await Promise.all([
    fetch(`${baseUrl}/api/files/upload-complete/${uploadId}`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${token}` }
    }),
    fetch(`${baseUrl}/api/files/upload-complete/${uploadId}`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${token}` }
    })
  ]);
  const compStatuses = [comp1.status, comp2.status].sort();
  assert.deepEqual(compStatuses, [201, 404]);

  // Verify Range requests (clamped end, suffix range, ETag 304, invalid 416)
  const fullRes = await fetch(`${baseUrl}/api/files/chunk-file-1/download`, {
    headers: { Authorization: `Bearer ${token}` }
  });
  assert.equal(fullRes.status, 200);
  const etag = fullRes.headers.get('etag');
  const fullText = await fullRes.text();
  assert.equal(fullText.length, 20);

  const cached304 = await fetch(`${baseUrl}/api/files/chunk-file-1/download`, {
    headers: { Authorization: `Bearer ${token}`, 'If-None-Match': etag }
  });
  assert.equal(cached304.status, 304);

  const clampedRange = await fetch(`${baseUrl}/api/files/chunk-file-1/download`, {
    headers: { Authorization: `Bearer ${token}`, Range: 'bytes=15-9999' }
  });
  assert.equal(clampedRange.status, 206);
  assert.equal(clampedRange.headers.get('content-range'), 'bytes 15-19/20');
  assert.equal((await clampedRange.text()).length, 5);

  const suffixRange = await fetch(`${baseUrl}/api/files/chunk-file-1/download`, {
    headers: { Authorization: `Bearer ${token}`, Range: 'bytes=-4' }
  });
  assert.equal(suffixRange.status, 206);
  assert.equal(suffixRange.headers.get('content-range'), 'bytes 16-19/20');

  const invalidRange = await fetch(`${baseUrl}/api/files/chunk-file-1/download`, {
    headers: { Authorization: `Bearer ${token}`, Range: 'bytes=50-60' }
  });
  assert.equal(invalidRange.status, 416);

  // Share creation, public download, and revocation
  const shareRes = await fetch(`${baseUrl}/api/shares`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ fileId: 'chunk-file-1', expiresInHours: 1 })
  });
  assert.equal(shareRes.status, 201);
  const share = await shareRes.json();

  const pubDl = await fetch(`${baseUrl}/api/public/${share.token}/download`);
  assert.equal(pubDl.status, 200);

  await fetch(`${baseUrl}/api/shares/chunk-file-1`, {
    method: 'DELETE',
    headers: { Authorization: `Bearer ${token}` }
  });
  const pubAfterRevoke = await fetch(`${baseUrl}/api/public/${share.token}/download`);
  assert.equal(pubAfterRevoke.status, 404);
});

test('batch transactions and stale upload cleanup work cleanly', async () => {
  await cleanupStaleTempAndCodes(0);
  const staleCount = db.prepare('SELECT COUNT(*) AS cnt FROM upload_sessions').get().cnt;
  assert.equal(staleCount, 0);
  invalidateQuotaCache('nonexistent');
});

test('multi-user isolation prevents cross-account reads, mutations, ID collisions, and supports profile updates', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const bobLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'bob', password: 'password123' })
  })).json();

  const aliceHeaders = { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'application/json' };
  const bobHeaders = { Authorization: `Bearer ${bobLogin.token}`, 'Content-Type': 'application/json' };

  // Update Alice's displayName via PATCH /api/users/me
  const patchMeRes = await fetch(`${baseUrl}/api/users/me`, {
    method: 'PATCH',
    headers: aliceHeaders,
    body: JSON.stringify({ displayName: 'Alice Wonderland' })
  });
  assert.equal(patchMeRes.status, 200);
  const patchedMe = await patchMeRes.json();
  assert.equal(patchedMe.displayName, 'Alice Wonderland');

  // Alice creates a private folder with explicit ID
  const aliceFolderRes = await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ id: 'alice-private-folder', name: 'Alice Secrets' })
  });
  assert.equal(aliceFolderRes.status, 201);

  // Bob cannot list, patch, share, delete, or reuse Alice's item ID
  const bobList = await (await fetch(`${baseUrl}/api/files?all=true`, { headers: bobHeaders })).json();
  assert.equal(bobList.items.some((i) => i.id === 'alice-private-folder'), false);

  const bobPatchAlice = await fetch(`${baseUrl}/api/files/alice-private-folder`, {
    method: 'PATCH',
    headers: bobHeaders,
    body: JSON.stringify({ name: 'Hacked' })
  });
  assert.equal(bobPatchAlice.status, 404);

  const bobShareAlice = await fetch(`${baseUrl}/api/shares`, {
    method: 'POST',
    headers: bobHeaders,
    body: JSON.stringify({ fileId: 'alice-private-folder' })
  });
  assert.equal(bobShareAlice.status, 404);

  const bobCollideId = await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: bobHeaders,
    body: JSON.stringify({ id: 'alice-private-folder', name: 'Collision Test' })
  });
  assert.equal(bobCollideId.status, 409);
});

test('guest public share supports folder browsing, subtree containment, and file downloads', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const aliceHeaders = { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'application/json' };

  // Create shared folder + subfolder + file, plus an unshared sibling folder
  const sharedRoot = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Public Press Kit' })
  })).json();
  const subFolder = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Logos', parentId: sharedRoot.id })
  })).json();
  const privateSibling = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Private Tax Docs' })
  })).json();

  // Upload a text file inside Logos via multipart upload
  const boundary = '----PocketDriveTestBoundary';
  const multipartBody = Buffer.from(
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="id"\r\n\r\nlogo-readme-1\r\n` +
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="name"\r\n\r\nbrand-guide.txt\r\n` +
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="parentId"\r\n\r\n${subFolder.id}\r\n` +
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="mimeType"\r\n\r\ntext/plain\r\n` +
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="file"; filename="brand-guide.txt"\r\n` +
    `Content-Type: text/plain\r\n\r\nPocketDrive Brand Guidelines\r\n` +
    `--${boundary}--\r\n`
  );
  const uploadRes = await fetch(`${baseUrl}/api/files/upload`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${aliceLogin.token}`,
      'Content-Type': `multipart/form-data; boundary=${boundary}`
    },
    body: multipartBody
  });
  assert.equal(uploadRes.status, 201);

  // Share the Public Press Kit folder
  const shareRes = await fetch(`${baseUrl}/api/shares`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ fileId: sharedRoot.id })
  });
  assert.equal(shareRes.status, 201);
  const share = await shareRes.json();

  // Guest fetches root share JSON without any Authorization header
  const guestRoot = await (await fetch(`${baseUrl}/api/public/${share.token}`)).json();
  assert.equal(guestRoot.rootItem.name, 'Public Press Kit');
  assert.equal(guestRoot.rootItem.isFolder, true);
  assert.equal(guestRoot.ownerDisplayName, 'Alice Wonderland');
  assert.equal(guestRoot.children.length, 1);
  assert.equal(guestRoot.children[0].id, subFolder.id);

  // Guest navigates into Logos subfolder
  const guestSub = await (await fetch(`${baseUrl}/api/public/${share.token}?folderId=${subFolder.id}`)).json();
  assert.equal(guestSub.currentFolder.id, subFolder.id);
  assert.equal(guestSub.breadcrumbs.length, 2);
  assert.equal(guestSub.children[0].id, 'logo-readme-1');

  // Guest CANNOT escape into Alice's unshared Private Tax Docs folder
  const escapeAttempt = await fetch(`${baseUrl}/api/public/${share.token}?folderId=${privateSibling.id}`);
  assert.equal(escapeAttempt.status, 404);

  // Guest downloads file inside shared folder without logging in
  const guestDl = await fetch(`${baseUrl}/api/public/${share.token}/download?fileId=logo-readme-1&download=1`);
  assert.equal(guestDl.status, 200);
  assert.equal(await guestDl.text(), 'PocketDrive Brand Guidelines');

  // Guest HTML portal renders folder list safely
  const htmlRes = await fetch(`${baseUrl}/s/${share.token}`);
  assert.equal(htmlRes.status, 200);
  const html = await htmlRes.text();
  assert.ok(html.includes('Public Press Kit'));
  assert.ok(html.includes('Logos'));
});

test('spam lifecycle, cascading folder spam, empty spam, and adaptive download quality headers/ETags', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const aliceHeaders = { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'application/json' };

  const spamParent = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Suspicious Folder' })
  })).json();
  const spamChild = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Suspicious Child', parentId: spamParent.id })
  })).json();

  // Marking parent as spam cascades to child and excludes both from active list
  const markRes = await fetch(`${baseUrl}/api/files/${spamParent.id}`, {
    method: 'PATCH',
    headers: aliceHeaders,
    body: JSON.stringify({ isSpam: true })
  });
  assert.equal(markRes.status, 200);
  assert.equal((await markRes.json()).isSpam, true);

  const activeList = await (await fetch(`${baseUrl}/api/files?search=Suspicious`, { headers: aliceHeaders })).json();
  assert.equal(activeList.items.length, 0);

  const spamList = await (await fetch(`${baseUrl}/api/files?spam=true`, { headers: aliceHeaders })).json();
  const spamIds = spamList.items.map((i) => i.id);
  assert.ok(spamIds.includes(spamParent.id));
  assert.ok(spamIds.includes(spamChild.id));

  // Unspamming child while parent stays spam promotes child to root
  const unspamChild = await (await fetch(`${baseUrl}/api/files/${spamChild.id}`, {
    method: 'PATCH',
    headers: aliceHeaders,
    body: JSON.stringify({ isSpam: false })
  })).json();
  assert.equal(unspamChild.isSpam, false);
  assert.equal(unspamChild.parentId, null);

  // Empty spam removes remaining spamParent while keeping unspammed child
  const emptyRes = await fetch(`${baseUrl}/api/spam`, {
    method: 'DELETE',
    headers: aliceHeaders
  });
  assert.equal(emptyRes.status, 200);
  const spamAfterEmpty = await (await fetch(`${baseUrl}/api/files?spam=true`, { headers: aliceHeaders })).json();
  assert.equal(spamAfterEmpty.items.length, 0);

  // Adaptive download quality headers and distinct ETags for low vs original
  const bobLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'bob', password: 'password123' })
  })).json();
  const bobAuth = { Authorization: `Bearer ${bobLogin.token}` };

  const lowRes = await fetch(`${baseUrl}/api/files/chunk-file-1/download?quality=low&maxDim=800`, { headers: bobAuth });
  assert.equal(lowRes.status, 200);
  assert.equal(lowRes.headers.get('x-pocketdrive-quality'), 'low');
  assert.equal(lowRes.headers.get('x-pocketdrive-requested-maxdim'), '800');
  const lowEtag = lowRes.headers.get('etag');

  const origRes = await fetch(`${baseUrl}/api/files/chunk-file-1/download?quality=original`, { headers: bobAuth });
  assert.equal(origRes.status, 200);
  assert.equal(origRes.headers.get('x-pocketdrive-quality'), 'original');
  const origEtag = origRes.headers.get('etag');

  assert.ok(lowEtag && origEtag);
  assert.notEqual(lowEtag, origEtag);
});

test('password-protected share enforces 401/403/200 on API, download, and HTML unlock portal', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const aliceHeaders = { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'application/json' };

  const shareRes = await fetch(`${baseUrl}/api/shares`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ fileId: 'logo-readme-1', password: 'top-secret-password' })
  });
  assert.equal(shareRes.status, 201);
  const share = await shareRes.json();
  assert.equal(share.passwordProtected, true);

  // Missing password -> 401 passwordRequired
  const noPass = await fetch(`${baseUrl}/api/public/${share.token}`);
  assert.equal(noPass.status, 401);
  assert.equal((await noPass.json()).passwordRequired, true);

  // Wrong password -> 403 passwordRequired
  const badPass = await fetch(`${baseUrl}/api/public/${share.token}`, {
    headers: { 'X-Share-Password': 'wrong-password' }
  });
  assert.equal(badPass.status, 403);
  assert.equal((await badPass.json()).passwordRequired, true);

  // Correct password -> 200 on metadata & download
  const okInfo = await fetch(`${baseUrl}/api/public/${share.token}`, {
    headers: { 'X-Share-Password': 'top-secret-password' }
  });
  assert.equal(okInfo.status, 200);
  const okBody = await okInfo.json();
  assert.equal(okBody.passwordProtected, true);
  assert.equal(okBody.rootItem.id, 'logo-readme-1');

  const okDl = await fetch(`${baseUrl}/api/public/${share.token}/download`, {
    headers: { 'X-Share-Password': 'top-secret-password' }
  });
  assert.equal(okDl.status, 200);
  assert.equal(await okDl.text(), 'PocketDrive Brand Guidelines');

  // HTML portal shows unlock form without password
  const lockedHtml = await (await fetch(`${baseUrl}/s/${share.token}`)).text();
  assert.ok(lockedHtml.includes('type="password"'));
});

test('content updates create version snapshots, enforce If-Match 409 conflict, and restore older versions', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const auth = { Authorization: `Bearer ${aliceLogin.token}` };

  // Update v1 -> v2 with matching If-Match
  const update1 = await fetch(`${baseUrl}/api/files/logo-readme-1/content`, {
    method: 'PUT',
    headers: { ...auth, 'Content-Type': 'text/plain', 'If-Match': '1' },
    body: 'Revision Two Content'
  });
  assert.equal(update1.status, 200);
  const updatedRow = await update1.json();
  assert.equal(updatedRow.version, 2);

  // Stale If-Match: 1 must return HTTP 409 conflict
  const conflictRes = await fetch(`${baseUrl}/api/files/logo-readme-1/content`, {
    method: 'PUT',
    headers: { ...auth, 'Content-Type': 'text/plain', 'If-Match': '1' },
    body: 'Stale Edit'
  });
  assert.equal(conflictRes.status, 409);
  const conflictJson = await conflictRes.json();
  assert.equal(conflictJson.conflict, true);
  assert.equal(conflictJson.serverVersion, 2);

  // List saved versions -> should contain v1 snapshot
  const verListRes = await fetch(`${baseUrl}/api/files/logo-readme-1/versions`, { headers: auth });
  assert.equal(verListRes.status, 200);
  const verList = await verListRes.json();
  assert.equal(verList.currentVersion, 2);
  assert.ok(verList.versions.length >= 1);
  const v1 = verList.versions.find((v) => v.version === 1);
  assert.ok(v1);

  // Restore v1 -> bumps current version to 3 and restores original bytes
  const restoreRes = await fetch(`${baseUrl}/api/files/logo-readme-1/versions/${v1.id}/restore`, {
    method: 'POST',
    headers: auth
  });
  assert.equal(restoreRes.status, 200);
  const restored = await restoreRes.json();
  assert.equal(restored.version, 3);

  const restoredText = await (await fetch(`${baseUrl}/api/files/logo-readme-1/download`, { headers: auth })).text();
  assert.equal(restoredText, 'PocketDrive Brand Guidelines');
});

test('30-day auto-purge deletes expired trash and spam while keeping recent items', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const aliceHeaders = { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'application/json' };

  const oldTrash = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Old Trash Folder' })
  })).json();
  const oldSpam = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Old Spam Folder' })
  })).json();
  const freshTrash = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Fresh Trash Folder' })
  })).json();

  await fetch(`${baseUrl}/api/files/${oldTrash.id}`, { method: 'PATCH', headers: aliceHeaders, body: JSON.stringify({ isTrashed: true }) });
  await fetch(`${baseUrl}/api/files/${oldSpam.id}`, { method: 'PATCH', headers: aliceHeaders, body: JSON.stringify({ isSpam: true }) });
  await fetch(`${baseUrl}/api/files/${freshTrash.id}`, { method: 'PATCH', headers: aliceHeaders, body: JSON.stringify({ isTrashed: true }) });

  // Backdate oldTrash trashed_at and oldSpam spam_at by 35 days
  const thirtyFiveDaysAgo = Date.now() - (35 * 24 * 60 * 60 * 1000);
  db.prepare('UPDATE files SET trashed_at = ? WHERE id = ?').run(thirtyFiveDaysAgo, oldTrash.id);
  db.prepare('UPDATE files SET spam_at = ? WHERE id = ?').run(thirtyFiveDaysAgo, oldSpam.id);

  const purgeRes = await fetch(`${baseUrl}/api/trash/expired?days=30`, {
    method: 'DELETE',
    headers: aliceHeaders
  });
  assert.equal(purgeRes.status, 200);
  const purgeBody = await purgeRes.json();
  assert.equal(purgeBody.purged, 2);

  assert.equal(db.prepare('SELECT id FROM files WHERE id = ?').get(oldTrash.id), undefined);
  assert.equal(db.prepare('SELECT id FROM files WHERE id = ?').get(oldSpam.id), undefined);
  assert.ok(db.prepare('SELECT id FROM files WHERE id = ?').get(freshTrash.id));
});
