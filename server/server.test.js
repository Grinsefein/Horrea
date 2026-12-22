import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import http2 from 'node:http2';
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
        req.originalUrl = req.url;
        req.query = Object.fromEntries(parsedUrl.searchParams.entries());
        req.params = {};
        req.protocol = 'http';

        res.status = (code) => { res.statusCode = code; return res; };
        res.setHeader = res.setHeader.bind(res);
        res.redirect = (statusOrUrl, maybeUrl) => {
          const code = typeof statusOrUrl === 'number' ? statusOrUrl : 302;
          const target = typeof statusOrUrl === 'number' ? maybeUrl : statusOrUrl;
          res.statusCode = code;
          if (!res.headersSent) res.setHeader('Location', String(target || '/'));
          res.end();
        };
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

test('storage breakdown endpoint groups categories and extensions and dashboard includes Recharts', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const aliceHeaders = { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'application/json' };
  const userId = aliceLogin.user.id;
  const now = Date.now();

  const insertFile = db.prepare(`
    INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, is_starred, is_spam, is_trashed, version, created_at, updated_at)
    VALUES (?, ?, NULL, ?, 0, ?, ?, 0, ?, ?, 1, ?, ?)
  `);
  insertFile.run('bd-img-1', userId, 'sunset.jpg', 'image/jpeg', 2000, 0, 0, now, now);
  insertFile.run('bd-pdf-1', userId, 'contract.pdf', 'application/pdf', 3000, 0, 0, now, now);
  insertFile.run('bd-vid-1', userId, 'clip.mp4', 'video/mp4', 5000, 0, 0, now, now);
  insertFile.run('bd-trash-1', userId, 'old.jpg', 'image/jpeg', 1500, 0, 1, now, now);
  insertFile.run('bd-spam-1', userId, 'junk.zip', 'application/zip', 500, 1, 0, now, now);

  const bdRes = await fetch(`${baseUrl}/api/storage/breakdown`, { headers: aliceHeaders });
  assert.equal(bdRes.status, 200);
  const bd = await bdRes.json();

  const byKey = Object.fromEntries(bd.categories.map((c) => [c.key, c]));
  assert.ok(byKey.images.bytes >= 2000);
  assert.ok(byKey.pdfs.bytes >= 3000);
  assert.ok(byKey.videos.bytes >= 5000);
  assert.ok(bd.trashedBytes >= 1500);
  assert.ok(bd.spamBytes >= 500);
  assert.ok(Array.isArray(bd.byFileType) && bd.byFileType.some((t) => t.label === '.MP4'));
  assert.ok(bd.byFileType.some((t) => t.label === '.PDF'));

  const pageRes = await fetch(`${baseUrl}/`);
  assert.equal(pageRes.status, 200);
  const html = await pageRes.text();
  assert.match(html, /recharts@2\.12\.7/);
  assert.match(html, /PieChart/);
  assert.match(html, /BarChart/);
  assert.match(html, /\/api\/storage\/breakdown/);
});

test('trash status, restore endpoints, freedBytes, and 30-day purge remove version snapshot files', async () => {
  const aliceLogin = await (await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'alice', password: 'password123' })
  })).json();
  const aliceHeaders = { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'application/json' };
  const userId = aliceLogin.user.id;
  const now = Date.now();

  // Create a trashed folder with a nested child, and another child whose parent stays trashed
  const fA = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Restore Tree Parent' })
  })).json();
  const fAChild = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Restore Tree Child', parentId: fA.id })
  })).json();
  await fetch(`${baseUrl}/api/files/${fA.id}`, {
    method: 'PATCH',
    headers: aliceHeaders,
    body: JSON.stringify({ isTrashed: true })
  });

  // Upload a versioned file into Trash and create a .ver snapshot on disk
  const boundary = '----TrashVersionBoundary';
  const uploadBody = Buffer.from(
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="id"\r\n\r\ntrash-ver-file-1\r\n` +
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="name"\r\n\r\ntrash-ver.txt\r\n` +
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="mimeType"\r\n\r\ntext/plain\r\n` +
    `--${boundary}\r\n` +
    `Content-Disposition: form-data; name="file"; filename="trash-ver.txt"\r\n` +
    `Content-Type: text/plain\r\n\r\nVersion One Body\r\n` +
    `--${boundary}--\r\n`
  );
  const upRes = await fetch(`${baseUrl}/api/files/upload`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${aliceLogin.token}`,
      'Content-Type': `multipart/form-data; boundary=${boundary}`
    },
    body: uploadBody
  });
  assert.equal(upRes.status, 201);

  // Trigger a content update so a .ver snapshot file is written to disk and indexed in file_versions
  const updRes = await fetch(`${baseUrl}/api/files/trash-ver-file-1/content`, {
    method: 'PUT',
    headers: { Authorization: `Bearer ${aliceLogin.token}`, 'Content-Type': 'text/plain' },
    body: 'Version Two Body Longer Text'
  });
  assert.equal(updRes.status, 200);
  const verRow = db.prepare('SELECT storage_key FROM file_versions WHERE file_id = ?').get('trash-ver-file-1');
  assert.ok(verRow && verRow.storage_key);
  const verDiskPath = path.join(tmpDataDir, 'storage', userId, verRow.storage_key);
  assert.equal(fs.existsSync(verDiskPath), true);

  // Trash the versioned file and backdate by 35 days so it's expiring soon & purgeable
  await fetch(`${baseUrl}/api/files/trash-ver-file-1`, {
    method: 'PATCH',
    headers: aliceHeaders,
    body: JSON.stringify({ isTrashed: true })
  });
  const thirtyFiveDaysAgo = now - 35 * 24 * 60 * 60 * 1000;
  db.prepare('UPDATE files SET trashed_at = ? WHERE id = ?').run(thirtyFiveDaysAgo, 'trash-ver-file-1');

  // Check GET /api/trash/status
  const statusRes = await fetch(`${baseUrl}/api/trash/status`, { headers: aliceHeaders });
  assert.equal(statusRes.status, 200);
  const status = await statusRes.json();
  assert.ok(status.count >= 3);
  assert.ok(status.totalBytes >= 28);
  assert.equal(status.retentionDays, 30);
  assert.ok(status.expiringSoonCount >= 1);
  assert.ok(typeof status.nextPurgeAt === 'number');

  // Restore single child whose parent is still trashed -> restoredToRoot: true
  const singleRestoreRes = await fetch(`${baseUrl}/api/files/${fAChild.id}/restore`, {
    method: 'POST',
    headers: aliceHeaders
  });
  assert.equal(singleRestoreRes.status, 200);
  const singleRestore = await singleRestoreRes.json();
  assert.equal(singleRestore.restoredToRoot, true);
  assert.equal(singleRestore.item.parentId, null);

  // Create a fresh folder + child and trash the folder so both are trashed together
  const fB = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Restore All Parent' })
  })).json();
  const fBChild = await (await fetch(`${baseUrl}/api/folders`, {
    method: 'POST',
    headers: aliceHeaders,
    body: JSON.stringify({ name: 'Restore All Child', parentId: fB.id })
  })).json();
  const trashBRes = await fetch(`${baseUrl}/api/files/${fB.id}`, {
    method: 'PATCH',
    headers: aliceHeaders,
    body: JSON.stringify({ isTrashed: true })
  });
  assert.equal(trashBRes.status, 200);

  // Purge expired first -> should delete trash-ver-file-1 and unlink its .ver snapshot file
  const purgeRes = await fetch(`${baseUrl}/api/trash/expired?days=30`, {
    method: 'DELETE',
    headers: aliceHeaders
  });
  assert.equal(purgeRes.status, 200);
  const purgeBody = await purgeRes.json();
  assert.ok(purgeBody.purged >= 1);
  assert.ok(purgeBody.freedBytes >= 28);
  assert.equal(purgeBody.retentionDays, 30);
  assert.equal(fs.existsSync(verDiskPath), false);
  assert.equal(db.prepare('SELECT id FROM file_versions WHERE file_id = ?').get('trash-ver-file-1'), undefined);

  // Restore all remaining trashed items -> fBChild stays inside fB
  const restoreAllRes = await fetch(`${baseUrl}/api/trash/restore-all`, {
    method: 'POST',
    headers: aliceHeaders
  });
  assert.equal(restoreAllRes.status, 200);
  const restoreAllBody = await restoreAllRes.json();
  assert.ok(restoreAllBody.restored >= 3);
  const restoredChildRow = db.prepare('SELECT parent_id, is_trashed FROM files WHERE id = ?').get(fBChild.id);
  assert.equal(restoredChildRow.is_trashed, 0);
  assert.equal(restoredChildRow.parent_id, fB.id);

  // Empty trash reports freedBytes
  const emptyRes = await fetch(`${baseUrl}/api/trash`, {
    method: 'DELETE',
    headers: aliceHeaders
  });
  assert.equal(emptyRes.status, 200);
  const emptyBody = await emptyRes.json();
  assert.equal(typeof emptyBody.emptied, 'number');
  assert.equal(typeof emptyBody.freedBytes, 'number');
});

test('gRPC protobuf codec and GrpcFrameDecoder handle round-trips and fragmented chunks', () => {
  const sampleDelta = {
    id: 'file-123',
    parentId: 'folder-abc',
    name: 'Quarterly Report.pdf',
    isFolder: false,
    mimeType: 'application/pdf',
    sizeBytes: 40960,
    version: 3,
    isTrashed: false,
    isStarred: true,
    updatedAtMs: 1734000000123
  };
  const encodedClient = srvMod.encodeSyncClientFrame({
    clientId: 'android-test',
    sinceCursor: 1733999000000,
    sentAtMs: 1734000000999,
    eventType: 'UPSERT',
    delta: sampleDelta
  });
  const decodedClient = srvMod.decodeSyncClientFrame(encodedClient);
  assert.equal(decodedClient.clientId, 'android-test');
  assert.equal(decodedClient.sinceCursor, 1733999000000);
  assert.equal(decodedClient.eventType, 'UPSERT');
  assert.deepEqual(decodedClient.delta, sampleDelta);

  const f1 = srvMod.encodeGrpcFrame(encodedClient);
  const f2 = srvMod.encodeGrpcFrame(
    srvMod.encodeSyncServerFrame({
      serverCursor: 1734000001234,
      sentAtMs: 1734000001234,
      eventType: 'WELCOME',
      activeStreams: 2,
      message: 'ready'
    })
  );
  const combined = Buffer.concat([f1, f2]);
  const decoder = new srvMod.GrpcFrameDecoder();
  const decodedFrames = [];
  // Feed 3 bytes at a time to simulate arbitrary TCP/HTTP2 chunk fragmentation
  for (let i = 0; i < combined.length; i += 3) {
    decodedFrames.push(...decoder.push(combined.subarray(i, Math.min(i + 3, combined.length))));
  }
  assert.equal(decodedFrames.length, 2);
  assert.equal(srvMod.decodeSyncClientFrame(decodedFrames[0].payload).delta.name, 'Quarterly Report.pdf');
  const sf = srvMod.decodeSyncServerFrame(decodedFrames[1].payload);
  assert.equal(sf.eventType, 'WELCOME');
  assert.equal(sf.activeStreams, 2);
});

test('gRPC HTTP/2 server, bidi SyncStream, gRPC-Web bridge, and dashboard badge replace WebDAV', async () => {
  // Verify WebDAV endpoint is removed
  const davRes = await fetch(`${baseUrl}/webdav/`, { method: 'OPTIONS' });
  assert.equal(davRes.status, 404);

  // Verify dashboard serves live gRPC header badge & telemetry card without WebDAV references
  const htmlRes = await fetch(`${baseUrl}/`);
  assert.equal(htmlRes.status, 200);
  const html = await htmlRes.text();
  assert.ok(html.includes('id="grpcHeaderBadge"'));
  assert.ok(html.includes('/api/grpc/stream'));
  assert.ok(html.includes('gRPC Bidirectional Sync'));
  assert.ok(!html.includes('Desktop WebDAV Mount'));
  assert.ok(!html.includes('/webdav'));

  // Register a test user
  const reg = await fetch(`${baseUrl}/api/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'grpc_alice', password: 'password-alice-123' })
  });
  assert.equal(reg.status, 201);
  const alice = await reg.json();

  // Start real HTTP/2 h2c gRPC server on an ephemeral port
  const grpcSrv = await srvMod.startGrpcServer(0);
  const grpcPort = grpcSrv.address().port;
  const h2Client = http2.connect(`http://127.0.0.1:${grpcPort}`);

  try {
    // 1) Unary Ping over HTTP/2 h2c
    const pingRes = await new Promise((resolve, reject) => {
      const stream = h2Client.request({
        ':method': 'POST',
        ':path': '/pocketdrive.sync.v1.DriveSyncService/Ping',
        'content-type': 'application/grpc+proto',
        te: 'trailers'
      });
      const chunks = [];
      let trailers = {};
      stream.on('data', (c) => chunks.push(c));
      stream.on('trailers', (t) => { trailers = t; });
      stream.on('end', () => resolve({ body: Buffer.concat(chunks), trailers }));
      stream.on('error', reject);
      stream.end(srvMod.encodeGrpcFrame(srvMod.encodePingRequest({ clientSentMs: Date.now() - 5, clientId: 'test-cli' })));
    });
    assert.equal(pingRes.trailers['grpc-status'], '0');
    const pingFrames = new srvMod.GrpcFrameDecoder().push(pingRes.body);
    assert.equal(pingFrames.length, 1);

    // 2) Unary GetSyncStatus over HTTP/2 h2c
    const statusRes = await new Promise((resolve, reject) => {
      const stream = h2Client.request({
        ':method': 'POST',
        ':path': '/pocketdrive.sync.v1.DriveSyncService/GetSyncStatus',
        'content-type': 'application/grpc+proto',
        te: 'trailers'
      });
      const chunks = [];
      let trailers = {};
      stream.on('data', (c) => chunks.push(c));
      stream.on('trailers', (t) => { trailers = t; });
      stream.on('end', () => resolve({ body: Buffer.concat(chunks), trailers }));
      stream.on('error', reject);
      stream.end();
    });
    assert.equal(statusRes.trailers['grpc-status'], '0');
    assert.ok(new srvMod.GrpcFrameDecoder().push(statusRes.body).length === 1);

    // 3) Unauthenticated SyncStream rejected with grpc-status: 16
    const unauthHeaders = await new Promise((resolve, reject) => {
      const stream = h2Client.request({
        ':method': 'POST',
        ':path': '/pocketdrive.sync.v1.DriveSyncService/SyncStream',
        'content-type': 'application/grpc+proto'
      });
      stream.on('response', resolve);
      stream.on('error', reject);
      stream.resume();
    });
    assert.equal(unauthHeaders['grpc-status'], '16');

    // 4) Two concurrent bidirectional streams verify HELLO->WELCOME, UPSERT->ACK, and cross-stream DELTA broadcast
    const openBidi = (clientId) => {
      const stream = h2Client.request({
        ':method': 'POST',
        ':path': '/pocketdrive.sync.v1.DriveSyncService/SyncStream',
        'content-type': 'application/grpc+proto',
        authorization: `Bearer ${alice.token}`,
        'x-client-id': clientId
      });
      const decoder = new srvMod.GrpcFrameDecoder();
      const received = [];
      const waiters = [];
      stream.on('data', (chunk) => {
        for (const frame of decoder.push(chunk)) {
          const decoded = srvMod.decodeSyncServerFrame(frame.payload);
          received.push(decoded);
          while (waiters.length > 0 && waiters[0].pred(received)) {
            waiters.shift().resolve();
          }
        }
      });
      return {
        stream,
        received,
        waitFor: (pred, label) => new Promise((resolve, reject) => {
          if (pred(received)) return resolve();
          const timer = setTimeout(() => reject(new Error(`Timed out waiting for ${label}; got ${JSON.stringify(received)}`)), 3000);
          waiters.push({
            pred,
            resolve: () => { clearTimeout(timer); resolve(); }
          });
        })
      };
    };

    const peerA = openBidi('peer-a');
    const peerB = openBidi('peer-b');
    peerA.stream.write(srvMod.encodeGrpcFrame(srvMod.encodeSyncClientFrame({ clientId: 'peer-a', eventType: 'HELLO' })));
    peerB.stream.write(srvMod.encodeGrpcFrame(srvMod.encodeSyncClientFrame({ clientId: 'peer-b', eventType: 'HELLO' })));

    await peerA.waitFor((r) => r.some((f) => f.eventType === 'WELCOME'), 'peerA WELCOME');
    await peerB.waitFor((r) => r.some((f) => f.eventType === 'WELCOME'), 'peerB WELCOME');

    // Check /api/grpc/status reports 2 live streams
    const liveStatusRes = await fetch(`${baseUrl}/api/grpc/status`);
    assert.equal(liveStatusRes.status, 200);
    const liveStatus = await liveStatusRes.json();
    assert.equal(liveStatus.enabled, true);
    assert.equal(liveStatus.activeStreams, 2);
    assert.equal(liveStatus.transport, 'h2c');

    // Peer A sends UPSERT -> Peer A gets ACK, Peer B gets real-time DELTA broadcast
    peerA.stream.write(
      srvMod.encodeGrpcFrame(
        srvMod.encodeSyncClientFrame({
          clientId: 'peer-a',
          eventType: 'UPSERT',
          delta: {
            id: 'grpc-file-1',
            name: 'SyncedViaGrpc.md',
            mimeType: 'text/markdown',
            sizeBytes: 512
          }
        })
      )
    );
    await peerA.waitFor((r) => r.some((f) => f.eventType === 'ACK' && f.delta?.id === 'grpc-file-1'), 'peerA ACK');
    await peerB.waitFor((r) => r.some((f) => f.eventType === 'DELTA' && f.delta?.name === 'SyncedViaGrpc.md'), 'peerB DELTA');

    // Heartbeat returns HEARTBEAT
    peerA.stream.write(srvMod.encodeGrpcFrame(srvMod.encodeSyncClientFrame({ clientId: 'peer-a', eventType: 'HEARTBEAT' })));
    await peerA.waitFor((r) => r.some((f) => f.eventType === 'HEARTBEAT'), 'peerA HEARTBEAT');

    // Clean close sends grpc-status: 0 trailer
    const closeTrailersA = new Promise((resolve) => peerA.stream.on('trailers', resolve));
    peerA.stream.end();
    peerB.stream.end();
    const tA = await closeTrailersA;
    assert.equal(tA['grpc-status'], '0');

    // 5) HTTP/1.1 gRPC-Web bridge works identically for Ping & SyncStream
    const bridgePingRes = await fetch(`${baseUrl}/pocketdrive.sync.v1.DriveSyncService/Ping`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/grpc-web+proto' },
      body: srvMod.encodeGrpcFrame(srvMod.encodePingRequest({ clientSentMs: Date.now(), clientId: 'web-badge' }))
    });
    assert.equal(bridgePingRes.status, 200);
    assert.ok(String(bridgePingRes.headers.get('content-type')).includes('grpc-web'));
    const bridgeBytes = Buffer.from(await bridgePingRes.arrayBuffer());
    const bridgeFrames = new srvMod.GrpcFrameDecoder().push(bridgeBytes);
    assert.equal(bridgeFrames.length, 2);
    assert.equal(bridgeFrames[1].flags, 0x80);
    assert.ok(bridgeFrames[1].payload.toString('utf8').includes('grpc-status: 0'));
  } finally {
    h2Client.close();
    await srvMod.stopGrpcServer();
  }
});

test('browser-only registration, email/username login, logout revocation, rate limit, and PKCE app challenge', async () => {
  // 1) Status advertises browser_only mode
  const statusRes = await fetch(`${baseUrl}/api/v1/auth/status`);
  assert.equal(statusRes.status, 200);
  const statusJson = await statusRes.json();
  assert.equal(statusJson.registrationMode, 'browser_only');
  assert.ok(String(statusJson.browserAuthUrl).endsWith('/auth/app'));

  // 2) Android client header is blocked from direct registration
  const androidReg = await fetch(`${baseUrl}/api/v1/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-PocketDrive-Client': 'android' },
    body: JSON.stringify({ username: 'blocked_app_user', password: 'strong-password-123' })
  });
  assert.equal(androidReg.status, 403);

  // 3) Browser redirect for /auth/app preserves query params
  const authRedirect = await fetch(`${baseUrl}/auth/app?code_challenge=abc&state=xyz`, { redirect: 'manual' });
  assert.equal(authRedirect.status, 302);
  assert.equal(authRedirect.headers.get('location'), '/?code_challenge=abc&state=xyz');

  // 4) Browser registration with email succeeds on /api/v1/auth/register
  const webReg = await fetch(`${baseUrl}/api/v1/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-PocketDrive-Client': 'web' },
    body: JSON.stringify({ email: 'maya@example.com', password: 'strong-password-123' })
  });
  assert.equal(webReg.status, 201);
  const webUser = await webReg.json();
  assert.equal(webUser.user.email, 'maya@example.com');

  // 5) Login works via email and /api/v1/auth/me returns the user
  const loginRes = await fetch(`${baseUrl}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-PocketDrive-Client': 'android' },
    body: JSON.stringify({ identifier: 'maya@example.com', password: 'strong-password-123' })
  });
  assert.equal(loginRes.status, 200);
  const loginJson = await loginRes.json();
  const meRes = await fetch(`${baseUrl}/api/v1/auth/me`, {
    headers: { Authorization: `Bearer ${loginJson.token}` }
  });
  assert.equal(meRes.status, 200);
  assert.equal((await meRes.json()).user.email, 'maya@example.com');

  // 6) Logout revokes token immediately
  const logoutRes = await fetch(`${baseUrl}/api/v1/auth/logout`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${loginJson.token}` }
  });
  assert.equal(logoutRes.status, 200);
  const meAfterLogout = await fetch(`${baseUrl}/api/v1/auth/me`, {
    headers: { Authorization: `Bearer ${loginJson.token}` }
  });
  assert.equal(meAfterLogout.status, 401);

  // 7) PKCE app challenge approve -> wrong verifier rejected -> valid verifier succeeds -> replay rejected
  const cryptoMod = await import('node:crypto');
  const verifier = cryptoMod.randomBytes(32).toString('base64url');
  const challenge = cryptoMod.createHash('sha256').update(verifier).digest('base64url');
  const state = cryptoMod.randomBytes(16).toString('base64url');

  const approveRes = await fetch(`${baseUrl}/api/v1/auth/app-challenge/approve`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${webUser.token}`,
      'X-PocketDrive-Client': 'web'
    },
    body: JSON.stringify({ codeChallenge: challenge, state })
  });
  assert.equal(approveRes.status, 201);
  const approved = await approveRes.json();
  assert.ok(approved.deepLink.startsWith('pocketdrive://auth/callback?'));
  assert.match(approved.displayCode, /^[A-Z0-9]{4}-[A-Z0-9]{4}$/);

  const wrongVerifier = await fetch(`${baseUrl}/api/v1/auth/app-challenge/exchange`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-PocketDrive-Client': 'android' },
    body: JSON.stringify({ code: approved.code, codeVerifier: 'wrong-verifier-value', state })
  });
  assert.equal(wrongVerifier.status, 401);

  // Fresh challenge for valid PKCE exchange + replay protection
  const approveRes2 = await fetch(`${baseUrl}/api/v1/auth/app-challenge/approve`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${webUser.token}`,
      'X-PocketDrive-Client': 'web'
    },
    body: JSON.stringify({ codeChallenge: challenge, state })
  });
  assert.equal(approveRes2.status, 201);
  const approved2 = await approveRes2.json();

  const okExchange = await fetch(`${baseUrl}/api/v1/auth/app-challenge/exchange`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-PocketDrive-Client': 'android' },
    body: JSON.stringify({ code: approved2.code, codeVerifier: verifier, state })
  });
  assert.equal(okExchange.status, 200);
  const exchangedJson = await okExchange.json();
  assert.equal(exchangedJson.user.email, 'maya@example.com');

  const replayExchange = await fetch(`${baseUrl}/api/v1/auth/app-challenge/exchange`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-PocketDrive-Client': 'android' },
    body: JSON.stringify({ code: approved2.code, codeVerifier: verifier, state })
  });
  assert.equal(replayExchange.status, 401);

  // 8) Short displayCode redemption works via pair-exchange
  const pairTokenRes = await fetch(`${baseUrl}/api/v1/auth/pair-token`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${webUser.token}` }
  });
  assert.equal(pairTokenRes.status, 200);
  const pairToken = await pairTokenRes.json();
  assert.match(pairToken.displayCode, /^[A-Z0-9]{4}-[A-Z0-9]{4}$/);
  const shortExchange = await fetch(`${baseUrl}/api/v1/auth/pair-exchange`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-PocketDrive-Client': 'android' },
    body: JSON.stringify({ pairCode: pairToken.displayCode.toLowerCase() })
  });
  assert.equal(shortExchange.status, 200);
  assert.equal((await shortExchange.json()).user.email, 'maya@example.com');

  // 9) Login brute-force rate limit triggers 429 after repeated failures
  let lastStatus = 0;
  for (let i = 0; i < 11; i++) {
    const bad = await fetch(`${baseUrl}/api/v1/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ identifier: 'maya@example.com', password: 'wrong-password' })
    });
    lastStatus = bad.status;
  }
  assert.equal(lastStatus, 429);
});




