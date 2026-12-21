import crypto from 'node:crypto';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import path from 'node:path';
import type { Express, NextFunction, Request, Response } from 'express';
import { config } from '../config.ts';
import { db } from '../db/database.ts';
import { filesRepo } from '../repositories/files.repository.ts';
import { verifyPassword, verifySessionToken } from '../services/auth.ts';
import { sanitizeFileName } from '../utils/files.ts';
import {
  getQuotaForUser,
  invalidateQuotaCache,
  isDescendantFolder,
  moveFileSafe,
  resolveUserStoragePath,
  setFolderTreeTrashState,
  snapshotFileVersion,
} from '../services/storage.service.ts';
import { streamFileWithRange } from '../services/stream.service.ts';
import type { FileRow } from '../types.ts';

interface AuthUser {
  id: string;
  username: string;
  name: string;
  role: string;
  quota_bytes: number;
}

const WEBDAV_PREFIX = '/webdav';
const WEBDAV_ALLOW = 'OPTIONS, GET, HEAD, PUT, DELETE, MKCOL, MOVE, COPY, PROPFIND, PROPPATCH, LOCK, UNLOCK';
const MAX_INFINITY_ITEMS = 2000;
const LOCK_TTL_MS = 30 * 60 * 1000;

const activeLocks = new Map<string, { token: string; userId: string; path: string; expiresAt: number }>();

const MIME_BY_EXT: Record<string, string> = {
  '.pdf': 'application/pdf',
  '.txt': 'text/plain; charset=utf-8',
  '.md': 'text/markdown; charset=utf-8',
  '.csv': 'text/csv; charset=utf-8',
  '.json': 'application/json',
  '.xml': 'application/xml',
  '.html': 'text/html; charset=utf-8',
  '.htm': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.webp': 'image/webp',
  '.gif': 'image/gif',
  '.svg': 'image/svg+xml',
  '.mp4': 'video/mp4',
  '.mov': 'video/quicktime',
  '.webm': 'video/webm',
  '.mp3': 'audio/mpeg',
  '.wav': 'audio/wav',
  '.flac': 'audio/flac',
  '.m4a': 'audio/mp4',
  '.zip': 'application/zip',
  '.gz': 'application/gzip',
  '.tar': 'application/x-tar',
  '.doc': 'application/msword',
  '.docx': 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  '.xls': 'application/vnd.ms-excel',
  '.xlsx': 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  '.ppt': 'application/vnd.ms-powerpoint',
  '.pptx': 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
};

function guessMimeType(name: string, headerMime?: string): string {
  const cleanHeader = String(headerMime || '').split(';')[0].trim().toLowerCase();
  if (cleanHeader && cleanHeader !== 'application/octet-stream') return cleanHeader;
  const ext = path.extname(name).toLowerCase();
  return MIME_BY_EXT[ext] || 'application/octet-stream';
}

function escapeXml(value: string): string {
  return String(value ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&apos;');
}

function encodeDavHref(segments: string[], isCollection: boolean): string {
  const encoded = segments.map((s) => encodeURIComponent(s)).join('/');
  if (!encoded) return `${WEBDAV_PREFIX}/`;
  return isCollection ? `${WEBDAV_PREFIX}/${encoded}/` : `${WEBDAV_PREFIX}/${encoded}`;
}

function parseDavPath(rawPathname: string): string[] | null {
  const rel = rawPathname === WEBDAV_PREFIX ? '' : rawPathname.slice(WEBDAV_PREFIX.length);
  const rawSegments = rel.split('/').filter((s) => s.length > 0);
  const decoded: string[] = [];
  for (const seg of rawSegments) {
    let val: string;
    try {
      val = decodeURIComponent(seg);
    } catch {
      return null;
    }
    if (!val || val === '.' || val === '..' || val.includes('\0') || val.includes('/') || val.includes('\\')) {
      return null;
    }
    decoded.push(val);
  }
  return decoded;
}

function extractDavPathFromDestination(destHeader: string): string[] | null {
  const raw = String(destHeader || '').trim();
  if (!raw) return null;
  let pathname: string;
  try {
    pathname = raw.startsWith('http://') || raw.startsWith('https://')
      ? new URL(raw).pathname
      : raw.split('?')[0];
  } catch {
    return null;
  }
  if (pathname !== WEBDAV_PREFIX && !pathname.startsWith(`${WEBDAV_PREFIX}/`)) {
    return null;
  }
  return parseDavPath(pathname);
}

function getChildByName(userId: string, parentId: string | null, name: string): FileRow | undefined {
  if (parentId === null) {
    return db.get(
      `SELECT * FROM files
       WHERE user_id = ? AND parent_id IS NULL AND name = ? AND is_trashed = 0 AND is_spam = 0
       ORDER BY is_folder DESC, updated_at DESC LIMIT 1`,
      [userId, name],
    ) as unknown as FileRow | undefined;
  }
  return db.get(
    `SELECT * FROM files
     WHERE user_id = ? AND parent_id = ? AND name = ? AND is_trashed = 0 AND is_spam = 0
     ORDER BY is_folder DESC, updated_at DESC LIMIT 1`,
    [userId, parentId, name],
  ) as unknown as FileRow | undefined;
}

function listActiveChildren(userId: string, parentId: string | null): FileRow[] {
  if (parentId === null) {
    return db.all(
      `SELECT * FROM files
       WHERE user_id = ? AND parent_id IS NULL AND is_trashed = 0 AND is_spam = 0
       ORDER BY is_folder DESC, name COLLATE NOCASE ASC`,
      [userId],
    ) as unknown as FileRow[];
  }
  return db.all(
    `SELECT * FROM files
     WHERE user_id = ? AND parent_id = ? AND is_trashed = 0 AND is_spam = 0
     ORDER BY is_folder DESC, name COLLATE NOCASE ASC`,
    [userId, parentId],
  ) as unknown as FileRow[];
}

function resolveItemBySegments(
  userId: string,
  segments: string[],
): { item: FileRow | null; isRoot: boolean } | null {
  if (segments.length === 0) return { item: null, isRoot: true };
  let parentId: string | null = null;
  let current: FileRow | undefined;
  for (let i = 0; i < segments.length; i++) {
    const seg = segments[i];
    current = getChildByName(userId, parentId, seg);
    if (!current) return null;
    if (i < segments.length - 1 && current.is_folder !== 1) return null;
    parentId = current.id;
  }
  return { item: current!, isRoot: false };
}

function buildPropResponseXml(href: string, displayName: string, item: FileRow | null): string {
  const isCollection = item === null || item.is_folder === 1;
  const createdMs = Number(item?.created_at || Date.now());
  const updatedMs = Number(item?.updated_at || Date.now());
  const etag = item
    ? `W/"${item.id}-v${item.version}-${item.size_bytes}"`
    : `W/"root-${updatedMs}"`;

  const sizeProps = isCollection
    ? ''
    : `<D:getcontentlength>${Math.max(0, Number(item?.size_bytes) || 0)}</D:getcontentlength>` +
      `<D:getcontenttype>${escapeXml(item?.mime_type || 'application/octet-stream')}</D:getcontenttype>`;

  return (
    `<D:response>` +
      `<D:href>${escapeXml(href)}</D:href>` +
      `<D:propstat>` +
        `<D:prop>` +
          `<D:displayname>${escapeXml(displayName)}</D:displayname>` +
          `<D:resourcetype>${isCollection ? '<D:collection/>' : ''}</D:resourcetype>` +
          `<D:creationdate>${new Date(createdMs).toISOString()}</D:creationdate>` +
          `<D:getlastmodified>${new Date(updatedMs).toUTCString()}</D:getlastmodified>` +
          `<D:getetag>${escapeXml(etag)}</D:getetag>` +
          sizeProps +
          `<D:supportedlock>` +
            `<D:lockentry><D:lockscope><D:exclusive/></D:lockscope><D:locktype><D:write/></D:locktype></D:lockentry>` +
          `</D:supportedlock>` +
        `</D:prop>` +
        `<D:status>HTTP/1.1 200 OK</D:status>` +
      `</D:propstat>` +
    `</D:response>`
  );
}

async function authenticateWebDav(req: Request): Promise<AuthUser | null> {
  const authHeader = String(req.headers.authorization || '').trim();
  if (!authHeader) return null;

  if (authHeader.startsWith('Bearer ')) {
    const token = authHeader.slice(7).trim();
    const session = verifySessionToken(token);
    if (!session) return null;
    const row = filesRepo.getUserById(session.sub);
    if (!row) return null;
    return {
      id: row.id,
      username: row.username || row.email || row.name,
      name: row.name,
      role: row.role,
      quota_bytes: Number(row.quota_bytes) || config.defaultQuotaBytes,
    };
  }

  if (authHeader.startsWith('Basic ')) {
    let decoded: string;
    try {
      decoded = Buffer.from(authHeader.slice(6).trim(), 'base64').toString('utf8');
    } catch {
      return null;
    }
    const colon = decoded.indexOf(':');
    if (colon <= 0) return null;
    const identifier = decoded.slice(0, colon).trim();
    const password = decoded.slice(colon + 1);
    if (!identifier || !password) return null;

    const row = db.get<{
      id: string;
      username: string | null;
      email: string | null;
      name: string;
      password_hash: string | null;
      role: string;
      quota_bytes: number;
    }>(
      `SELECT id, username, email, name, password_hash, role, quota_bytes
       FROM users
       WHERE LOWER(username) = LOWER(?) OR LOWER(email) = LOWER(?)
       LIMIT 1`,
      [identifier, identifier],
    );
    if (!row || !row.password_hash) return null;
    const ok = await verifyPassword(password, row.password_hash);
    if (!ok) return null;
    return {
      id: row.id,
      username: row.username || row.email || row.name,
      name: row.name,
      role: row.role,
      quota_bytes: Number(row.quota_bytes) || config.defaultQuotaBytes,
    };
  }

  return null;
}

function drainRequestStream(req: Request): Promise<void> {
  return new Promise((resolve) => {
    if (req.readableEnded) return resolve();
    req.resume();
    req.on('end', resolve);
    req.on('error', resolve);
  });
}

async function copyFileTree(
  userId: string,
  src: FileRow,
  destParentId: string | null,
  destName: string,
  now: number,
): Promise<FileRow> {
  const newId = crypto.randomUUID();
  if (src.is_folder === 1) {
    db.run(
      `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, version, created_at, updated_at)
       VALUES (?, ?, ?, ?, 1, 'inode/directory', 0, NULL, 1, ?, ?)`,
      [newId, userId, destParentId, destName, now, now],
    );
    const children = listActiveChildren(userId, src.id);
    for (const child of children) {
      await copyFileTree(userId, child, newId, child.name, now);
    }
  } else {
    let newStorageKey: string | null = null;
    if (src.storage_key) {
      const srcPath = await resolveUserStoragePath(userId, src.storage_key);
      const ext = path.extname(destName).slice(0, 12).replace(/[^a-zA-Z0-9.]/g, '');
      newStorageKey = `${newId}${ext}`;
      const destPath = await resolveUserStoragePath(userId, newStorageKey);
      await fsp.copyFile(srcPath, destPath);
    }
    db.run(
      `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, version, created_at, updated_at)
       VALUES (?, ?, ?, ?, 0, ?, ?, ?, 1, ?, ?)`,
      [newId, userId, destParentId, destName, src.mime_type, src.size_bytes, newStorageKey, now, now],
    );
  }
  return filesRepo.getByIdUser(newId, userId)!;
}

function measureTreeBytes(userId: string, item: FileRow): number {
  if (item.is_folder !== 1) return Math.max(0, Number(item.size_bytes) || 0);
  let total = 0;
  for (const child of listActiveChildren(userId, item.id)) {
    total += measureTreeBytes(userId, child);
  }
  return total;
}

function sendDavChallenge(res: Response): void {
  res.setHeader('WWW-Authenticate', 'Basic realm="PocketDrive WebDAV", charset="UTF-8"');
  res.setHeader('DAV', '1, 2');
  res.status(401).send('Authentication required for PocketDrive WebDAV mount.');
}

async function handleWebDavRequest(req: Request, res: Response): Promise<void> {
  res.setHeader('DAV', '1, 2');
  res.setHeader('MS-Author-Via', 'DAV');
  res.setHeader('X-PocketDrive-Protocol', 'webdav-desktop-mount');

  const method = String(req.method || '').toUpperCase();
  if (method === 'OPTIONS') {
    res.setHeader('Allow', WEBDAV_ALLOW);
    res.setHeader('Content-Length', '0');
    res.status(200).end();
    return;
  }

  const user = await authenticateWebDav(req);
  if (!user) {
    sendDavChallenge(res);
    return;
  }

  const segments = parseDavPath(req.path);
  if (segments === null) {
    res.status(400).send('Invalid WebDAV path.');
    return;
  }

  // Sweep expired locks opportunistically
  const now = Date.now();
  for (const [k, v] of activeLocks.entries()) {
    if (v.expiresAt < now) activeLocks.delete(k);
  }

  if (method === 'PROPFIND') {
    await drainRequestStream(req);
    const resolved = resolveItemBySegments(user.id, segments);
    if (!resolved) {
      res.status(404).send('Not Found');
      return;
    }
    const rawDepth = String(req.headers.depth ?? '1').trim().toLowerCase();
    const depth = rawDepth === '0' ? 0 : rawDepth === 'infinity' ? 99 : 1;

    const responses: string[] = [];
    const appendTree = (item: FileRow | null, segs: string[], remainingDepth: number) => {
      if (responses.length >= MAX_INFINITY_ITEMS) return;
      const isCol = item === null || item.is_folder === 1;
      const displayName = item ? item.name : 'PocketDrive';
      responses.push(buildPropResponseXml(encodeDavHref(segs, isCol), displayName, item));
      if (isCol && remainingDepth > 0) {
        const children = listActiveChildren(user.id, item ? item.id : null);
        for (const child of children) {
          if (responses.length >= MAX_INFINITY_ITEMS) break;
          appendTree(child, [...segs, child.name], remainingDepth - 1);
        }
      }
    };
    appendTree(resolved.item, segments, depth);

    const xml =
      `<?xml version="1.0" encoding="utf-8"?>` +
      `<D:multistatus xmlns:D="DAV:">` +
      responses.join('') +
      `</D:multistatus>`;
    res.setHeader('Content-Type', 'application/xml; charset=utf-8');
    res.status(207).send(xml);
    return;
  }

  if (method === 'PROPPATCH') {
    await drainRequestStream(req);
    const resolved = resolveItemBySegments(user.id, segments);
    if (!resolved) {
      res.status(404).send('Not Found');
      return;
    }
    const isCol = resolved.item === null || resolved.item.is_folder === 1;
    const xml =
      `<?xml version="1.0" encoding="utf-8"?>` +
      `<D:multistatus xmlns:D="DAV:">` +
        `<D:response>` +
          `<D:href>${escapeXml(encodeDavHref(segments, isCol))}</D:href>` +
          `<D:propstat><D:prop/><D:status>HTTP/1.1 200 OK</D:status></D:propstat>` +
        `</D:response>` +
      `</D:multistatus>`;
    res.setHeader('Content-Type', 'application/xml; charset=utf-8');
    res.status(207).send(xml);
    return;
  }

  if (method === 'GET' || method === 'HEAD') {
    const resolved = resolveItemBySegments(user.id, segments);
    if (!resolved || !resolved.item) {
      res.status(404).send('Not Found');
      return;
    }
    if (resolved.item.is_folder === 1) {
      res.setHeader('Content-Type', 'text/plain; charset=utf-8');
      res.status(200).send('PocketDrive WebDAV collection. Use PROPFIND to list contents.');
      return;
    }
    if (!resolved.item.storage_key) {
      res.status(404).send('File content missing.');
      return;
    }
    const diskPath = await resolveUserStoragePath(user.id, resolved.item.storage_key);
    try {
      await fsp.access(diskPath);
    } catch {
      res.status(404).send('File content missing.');
      return;
    }
    if (method === 'HEAD') {
      const stat = await fsp.stat(diskPath);
      res.setHeader('ETag', `W/"${resolved.item.id}-v${resolved.item.version}-${stat.size}"`);
      res.setHeader('Last-Modified', new Date(Number(resolved.item.updated_at || now)).toUTCString());
      res.setHeader('Content-Type', resolved.item.mime_type || 'application/octet-stream');
      res.setHeader('Content-Length', String(stat.size));
      res.setHeader('Accept-Ranges', 'bytes');
      res.status(200).end();
      return;
    }
    await streamFileWithRange(req, res, diskPath, resolved.item, false);
    return;
  }

  if (method === 'MKCOL') {
    await drainRequestStream(req);
    if (segments.length === 0) {
      res.status(405).send('Root collection already exists.');
      return;
    }
    const parentSegments = segments.slice(0, -1);
    const parentResolved = resolveItemBySegments(user.id, parentSegments);
    if (!parentResolved || (parentResolved.item && parentResolved.item.is_folder !== 1)) {
      res.status(409).send('Parent collection does not exist.');
      return;
    }
    const folderName = sanitizeFileName(segments[segments.length - 1]);
    const parentId = parentResolved.item ? parentResolved.item.id : null;
    if (getChildByName(user.id, parentId, folderName)) {
      res.status(405).send('Collection or file already exists.');
      return;
    }
    const id = crypto.randomUUID();
    db.run(
      `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, version, created_at, updated_at)
       VALUES (?, ?, ?, ?, 1, 'inode/directory', 0, NULL, 1, ?, ?)`,
      [id, user.id, parentId, folderName, now, now],
    );
    invalidateQuotaCache(user.id);
    res.status(201).end();
    return;
  }

  if (method === 'PUT') {
    if (segments.length === 0) {
      await drainRequestStream(req);
      res.status(405).send('Cannot overwrite root collection.');
      return;
    }
    const parentSegments = segments.slice(0, -1);
    const parentResolved = resolveItemBySegments(user.id, parentSegments);
    if (!parentResolved || (parentResolved.item && parentResolved.item.is_folder !== 1)) {
      await drainRequestStream(req);
      res.status(409).send('Parent collection does not exist.');
      return;
    }
    const parentId = parentResolved.item ? parentResolved.item.id : null;
    const fileName = sanitizeFileName(segments[segments.length - 1]);
    const existing = getChildByName(user.id, parentId, fileName);
    if (existing && existing.is_folder === 1) {
      await drainRequestStream(req);
      res.status(409).send('Target path is a collection.');
      return;
    }

    const tempPath = path.join(config.tempUploadDir, `webdav_${crypto.randomUUID()}.part`);
    let writtenBytes = 0;
    try {
      await new Promise<void>((resolve, reject) => {
        const ws = fs.createWriteStream(tempPath);
        req.on('data', (chunk: Buffer) => {
          writtenBytes += chunk.length;
        });
        req.on('error', reject);
        ws.on('error', reject);
        ws.on('finish', resolve);
        req.pipe(ws);
      });
    } catch {
      await fsp.unlink(tempPath).catch(() => {});
      res.status(500).send('Failed to write uploaded file.');
      return;
    }

    const quota = getQuotaForUser(user.id);
    const prevSize = existing ? Number(existing.size_bytes) || 0 : 0;
    if (quota.usedBytes - prevSize + writtenBytes > quota.totalBytes) {
      await fsp.unlink(tempPath).catch(() => {});
      res.status(507).send('Insufficient storage quota.');
      return;
    }

    const mimeType = guessMimeType(fileName, req.headers['content-type']);
    const ext = path.extname(fileName).slice(0, 12).replace(/[^a-zA-Z0-9.]/g, '');

    if (existing) {
      await snapshotFileVersion(existing);
      const storageKey = existing.storage_key || `${existing.id}${ext}`;
      const destPath = await resolveUserStoragePath(user.id, storageKey);
      await moveFileSafe(tempPath, destPath);
      db.run(
        `UPDATE files
         SET storage_key = ?, mime_type = ?, size_bytes = ?, version = version + 1, updated_at = ?
         WHERE id = ? AND user_id = ?`,
        [storageKey, mimeType, writtenBytes, now, existing.id, user.id],
      );
      invalidateQuotaCache(user.id);
      res.setHeader('ETag', `W/"${existing.id}-v${existing.version + 1}-${writtenBytes}"`);
      res.status(204).end();
      return;
    }

    const id = crypto.randomUUID();
    const storageKey = `${id}${ext}`;
    const destPath = await resolveUserStoragePath(user.id, storageKey);
    await moveFileSafe(tempPath, destPath);
    db.run(
      `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, version, created_at, updated_at)
       VALUES (?, ?, ?, ?, 0, ?, ?, ?, 1, ?, ?)`,
      [id, user.id, parentId, fileName, mimeType, writtenBytes, storageKey, now, now],
    );
    invalidateQuotaCache(user.id);
    res.setHeader('ETag', `W/"${id}-v1-${writtenBytes}"`);
    res.status(201).end();
    return;
  }

  if (method === 'DELETE') {
    await drainRequestStream(req);
    if (segments.length === 0) {
      res.status(403).send('Cannot delete root collection.');
      return;
    }
    const resolved = resolveItemBySegments(user.id, segments);
    if (!resolved || !resolved.item) {
      res.status(404).send('Not Found');
      return;
    }
    // Move to Trash so desktop deletions stay recoverable inside PocketDrive
    setFolderTreeTrashState(user.id, resolved.item.id, true, now);
    invalidateQuotaCache(user.id);
    res.status(204).end();
    return;
  }

  if (method === 'MOVE' || method === 'COPY') {
    await drainRequestStream(req);
    if (segments.length === 0) {
      res.status(403).send('Cannot move or copy root collection.');
      return;
    }
    const srcResolved = resolveItemBySegments(user.id, segments);
    if (!srcResolved || !srcResolved.item) {
      res.status(404).send('Source not found.');
      return;
    }
    const destSegments = extractDavPathFromDestination(String(req.headers.destination || ''));
    if (!destSegments || destSegments.length === 0) {
      res.status(400).send('Invalid Destination header.');
      return;
    }
    const destParentResolved = resolveItemBySegments(user.id, destSegments.slice(0, -1));
    if (!destParentResolved || (destParentResolved.item && destParentResolved.item.is_folder !== 1)) {
      res.status(409).send('Destination parent collection does not exist.');
      return;
    }
    const destParentId = destParentResolved.item ? destParentResolved.item.id : null;
    const destName = sanitizeFileName(destSegments[destSegments.length - 1]);

    if (
      srcResolved.item.is_folder === 1 &&
      destParentId &&
      isDescendantFolder(user.id, destParentId, srcResolved.item.id)
    ) {
      res.status(403).send('Cannot move or copy a folder into itself.');
      return;
    }

    const overwrite = String(req.headers.overwrite || 'T').trim().toUpperCase() !== 'F';
    const existingDest = getChildByName(user.id, destParentId, destName);
    if (existingDest && existingDest.id !== srcResolved.item.id) {
      if (!overwrite) {
        res.status(412).send('Destination already exists.');
        return;
      }
      setFolderTreeTrashState(user.id, existingDest.id, true, now);
    }

    if (method === 'MOVE') {
      db.run(
        `UPDATE files
         SET parent_id = ?, name = ?, version = version + 1, updated_at = ?
         WHERE id = ? AND user_id = ?`,
        [destParentId, destName, now, srcResolved.item.id, user.id],
      );
      invalidateQuotaCache(user.id);
      res.status(existingDest ? 204 : 201).end();
      return;
    }

    // COPY: verify quota before cloning tree
    const needed = measureTreeBytes(user.id, srcResolved.item);
    const quota = getQuotaForUser(user.id);
    if (quota.usedBytes + needed > quota.totalBytes) {
      res.status(507).send('Insufficient storage quota.');
      return;
    }
    await copyFileTree(user.id, srcResolved.item, destParentId, destName, now);
    invalidateQuotaCache(user.id);
    res.status(existingDest ? 204 : 201).end();
    return;
  }

  if (method === 'LOCK') {
    await drainRequestStream(req);
    const lockToken = `opaquelocktoken:${crypto.randomUUID()}`;
    const lockKey = `${user.id}:${req.path}`;
    activeLocks.set(lockKey, { token: lockToken, userId: user.id, path: req.path, expiresAt: now + LOCK_TTL_MS });
    const xml =
      `<?xml version="1.0" encoding="utf-8"?>` +
      `<D:prop xmlns:D="DAV:">` +
        `<D:lockdiscovery>` +
          `<D:activelock>` +
            `<D:locktype><D:write/></D:locktype>` +
            `<D:lockscope><D:exclusive/></D:lockscope>` +
            `<D:depth>0</D:depth>` +
            `<D:owner><D:href>${escapeXml(user.username)}</D:href></D:owner>` +
            `<D:timeout>Second-1800</D:timeout>` +
            `<D:locktoken><D:href>${escapeXml(lockToken)}</D:href></D:locktoken>` +
          `</D:activelock>` +
        `</D:lockdiscovery>` +
      `</D:prop>`;
    res.setHeader('Content-Type', 'application/xml; charset=utf-8');
    res.setHeader('Lock-Token', `<${lockToken}>`);
    res.status(200).send(xml);
    return;
  }

  if (method === 'UNLOCK') {
    await drainRequestStream(req);
    activeLocks.delete(`${user.id}:${req.path}`);
    res.status(204).end();
    return;
  }

  res.setHeader('Allow', WEBDAV_ALLOW);
  res.status(405).send('Method Not Allowed');
}

export function registerWebDavRoutes(app: Express): void {
  // Mounted before global JSON/text parsers so binary PUT bodies stream untouched
  app.use((req: Request, res: Response, next: NextFunction) => {
    if (req.path === WEBDAV_PREFIX || req.path.startsWith(`${WEBDAV_PREFIX}/`)) {
      handleWebDavRequest(req, res).catch((err) => {
        if (!res.headersSent) {
          res.status(500).send(err?.message || 'WebDAV server error');
        } else {
          res.destroy();
        }
      });
      return;
    }
    next();
  });
}
