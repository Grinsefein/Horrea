import crypto from 'node:crypto';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { config } from '../config.ts';
import { db } from '../db/database.ts';
import { filesRepo } from '../repositories/files.repository.ts';
import { uploadsRepo } from '../repositories/shares.repository.ts';
import { escapeLikePattern, sanitizeFileName } from '../utils/files.ts';
import {
  collectSubtreeIds,
  deleteFileTree,
  getQuotaForUser,
  invalidateQuotaCache,
  isDescendantFolder,
  moveFileSafe,
  purgeExpiredTrashAndSpamDetailed,
  resolveUserStoragePath,
  runWithUploadLock,
  setFolderTreeSpamState,
  setFolderTreeTrashState,
  snapshotFileVersion,
} from './storage.service.ts';
import type { FileRow } from '../types.ts';

export interface ServiceResult {
  status: number;
  body: unknown;
}

export interface UploadedTempFile {
  path: string;
  size: number;
  originalname: string;
  mimetype: string;
}

export function serializeFileRow(row: FileRow, baseUrl: string): Record<string, unknown> {
  const share = filesRepo.getShareByFileId(row.id, Date.now());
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
    shareUrl: share ? `${baseUrl}/s/${share.token}` : null,
  };
}

export function listFiles(
  userId: string,
  query: Record<string, any>,
  baseUrl: string,
): Record<string, unknown> {
  const parentId = query.parentId ? String(query.parentId) : null;
  const starred = query.starred === 'true';
  const spam = query.spam === 'true';
  const trashed = query.trashed === 'true';
  const shared = query.shared === 'true';
  const recent = query.recent === 'true';
  const all = query.all === 'true';
  const search = String(query.search || '').trim();
  const mimePrefix = String(query.mimePrefix || '').trim();
  const since = Number.parseInt(String(query.since || '0'), 10) || 0;
  const limit = Math.min(Math.max(Number.parseInt(String(query.limit || '500'), 10) || 500, 1), 2000);
  const offset = Math.max(Number.parseInt(String(query.offset || '0'), 10) || 0, 0);

  let sql = 'SELECT f.* FROM files f WHERE f.user_id = ?';
  const params: unknown[] = [userId];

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
  if (shared) {
    sql +=
      ' AND EXISTS (SELECT 1 FROM shares s WHERE s.file_id = f.id AND (s.expires_at IS NULL OR s.expires_at > ?))';
    params.push(Date.now());
  }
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

  const rows = db.all<FileRow>(sql, params);
  return {
    items: rows.map((r) => serializeFileRow(r, baseUrl)),
    serverTime: Date.now(),
  };
}

export function createFolder(userId: string, body: Record<string, any>, baseUrl: string): ServiceResult {
  const id = body?.id ? String(body.id) : crypto.randomUUID();
  const name = sanitizeFileName(body?.name || 'Untitled folder');
  const parentId = body?.parentId ? String(body.parentId) : null;

  if (parentId === id) {
    return { status: 400, body: { error: 'Folder cannot be its own parent.' } };
  }
  if (parentId && !filesRepo.getActiveFolderByIdUser(parentId, userId)) {
    return { status: 404, body: { error: 'Parent folder not found.' } };
  }

  const anyOwner = filesRepo.getByIdAnyUser(id);
  if (anyOwner && anyOwner.user_id !== userId) {
    return { status: 409, body: { error: 'Item identifier belongs to another account.' } };
  }

  const existing = filesRepo.getByIdUser(id, userId);
  if (existing) {
    return { status: 200, body: serializeFileRow(existing, baseUrl) };
  }

  const now = Date.now();
  db.run(
    `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, is_starred, is_trashed, version, created_at, updated_at)
     VALUES (?, ?, ?, ?, 1, 'inode/directory', 0, 0, 0, 1, ?, ?)`,
    [id, userId, parentId, name, now, now],
  );

  invalidateQuotaCache(userId);
  const created = filesRepo.getByIdUser(id, userId) as FileRow;
  return { status: 201, body: serializeFileRow(created, baseUrl) };
}

export async function uploadSingle(
  userId: string,
  file: UploadedTempFile | undefined,
  body: Record<string, any>,
  baseUrl: string,
): Promise<ServiceResult> {
  if (!file) {
    return { status: 400, body: { error: 'No file uploaded.' } };
  }
  const cleanupTemp = async () => {
    await fsp.unlink(file.path).catch(() => {});
  };

  try {
    const id = body?.id ? String(body.id) : crypto.randomUUID();
    const anyOwner = filesRepo.getByIdAnyUser(id);
    if (anyOwner && anyOwner.user_id !== userId) {
      await cleanupTemp();
      return { status: 409, body: { error: 'Item identifier belongs to another account.' } };
    }
    const existing = filesRepo.getByIdUser(id, userId);
    if (existing?.is_folder === 1) {
      await cleanupTemp();
      return { status: 400, body: { error: 'Cannot overwrite a folder with a file.' } };
    }

    invalidateQuotaCache(userId);
    const quota = getQuotaForUser(userId);
    const replacedBytes = existing ? existing.size_bytes : 0;
    if (quota.usedBytes - replacedBytes + file.size > quota.totalBytes) {
      await cleanupTemp();
      return { status: 507, body: { error: 'Storage quota exceeded.' } };
    }

    const name = sanitizeFileName(body?.name || file.originalname || 'Uploaded file');
    const parentId = body?.parentId ? String(body.parentId) : null;
    const mimeType = String(body?.mimeType || file.mimetype || 'application/octet-stream').slice(0, 128);

    if (parentId && !filesRepo.getActiveFolderByIdUser(parentId, userId)) {
      await cleanupTemp();
      return { status: 404, body: { error: 'Parent folder not found.' } };
    }

    const storageKey = existing?.storage_key || `${id}.bin`;
    const destPath = await resolveUserStoragePath(userId, storageKey);
    await moveFileSafe(file.path, destPath);

    const now = Date.now();
    if (existing) {
      db.run(
        `UPDATE files SET name = ?, mime_type = ?, size_bytes = ?, storage_key = ?, version = version + 1, updated_at = ?
         WHERE id = ? AND user_id = ?`,
        [name, mimeType, file.size, storageKey, now, id, userId],
      );
    } else {
      db.run(
        `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
         VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 0, 1, ?, ?)`,
        [id, userId, parentId, name, mimeType, file.size, storageKey, now, now],
      );
    }

    invalidateQuotaCache(userId);
    const row = filesRepo.getByIdUser(id, userId) as FileRow;
    return { status: 201, body: serializeFileRow(row, baseUrl) };
  } catch (err: any) {
    await cleanupTemp();
    return { status: 500, body: { error: err?.message || 'Upload failed.' } };
  }
}

export async function uploadInit(userId: string, body: Record<string, any>): Promise<ServiceResult> {
  const fileId = body?.id ? String(body.id) : crypto.randomUUID();
  const anyOwner = filesRepo.getByIdAnyUser(fileId);
  if (anyOwner && anyOwner.user_id !== userId) {
    return { status: 409, body: { error: 'Item identifier belongs to another account.' } };
  }
  const existing = filesRepo.getByIdUser(fileId, userId);
  if (existing?.is_folder === 1) {
    return { status: 400, body: { error: 'Cannot overwrite a folder with a file.' } };
  }

  const name = sanitizeFileName(body?.name || 'Uploaded file');
  const parentId = body?.parentId ? String(body.parentId) : null;
  const mimeType = String(body?.mimeType || 'application/octet-stream').slice(0, 128);
  const totalBytes = Number(body?.totalBytes || 0);
  if (!Number.isFinite(totalBytes) || totalBytes < 0) {
    return { status: 400, body: { error: 'Invalid totalBytes.' } };
  }

  invalidateQuotaCache(userId);
  const quota = getQuotaForUser(userId);
  const replacedBytes = existing ? existing.size_bytes : 0;
  if (quota.usedBytes - replacedBytes + totalBytes > quota.totalBytes) {
    return { status: 507, body: { error: 'Storage quota exceeded.' } };
  }
  if (parentId && !filesRepo.getActiveFolderByIdUser(parentId, userId)) {
    return { status: 404, body: { error: 'Parent folder not found.' } };
  }

  const uploadId = crypto.randomUUID();
  const tempPath = path.join(config.tempUploadDir, `${uploadId}.chunked`);
  await fsp.writeFile(tempPath, Buffer.alloc(0));

  uploadsRepo.create({
    id: uploadId,
    user_id: userId,
    file_id: fileId,
    parent_id: parentId,
    name,
    mime_type: mimeType,
    total_bytes: totalBytes,
    received_bytes: 0,
    temp_path: tempPath,
    created_at: Date.now(),
  });

  return { status: 201, body: { uploadId, fileId, receivedBytes: 0 } };
}

export async function uploadChunk(userId: string, uploadId: string, chunk: Buffer): Promise<ServiceResult> {
  try {
    return await runWithUploadLock(uploadId, async () => {
      const session = uploadsRepo.getByIdAndUser(uploadId, userId);
      if (!session) return { status: 404, body: { error: 'Upload session not found.' } };

      invalidateQuotaCache(userId);
      const quota = getQuotaForUser(userId);
      const existing = filesRepo.getByIdUser(session.file_id, userId);
      const replacedBytes = existing ? existing.size_bytes : 0;
      const projectedTotal = session.received_bytes + chunk.length;
      if (quota.usedBytes - replacedBytes + projectedTotal > quota.totalBytes) {
        return { status: 507, body: { error: 'Storage quota exceeded.' } };
      }

      await fsp.appendFile(session.temp_path, chunk);
      uploadsRepo.appendBytes(session.id, chunk.length);
      const received = uploadsRepo.getReceivedBytes(session.id);
      return {
        status: 200,
        body: { uploadId: session.id, fileId: session.file_id, receivedBytes: received || projectedTotal },
      };
    });
  } catch (err: any) {
    return { status: 500, body: { error: err?.message || 'Chunk append failed.' } };
  }
}

export async function uploadComplete(userId: string, uploadId: string, baseUrl: string): Promise<ServiceResult> {
  try {
    return await runWithUploadLock(uploadId, async () => {
      const session = uploadsRepo.claim(uploadId, userId);
      if (!session) return { status: 404, body: { error: 'Upload session not found.' } };

      const stat = await fsp.stat(session.temp_path).catch(() => null);
      if (!stat) return { status: 404, body: { error: 'Upload temporary data missing.' } };

      const existing = filesRepo.getByIdUser(session.file_id, userId);
      if (existing?.is_folder === 1) {
        await fsp.unlink(session.temp_path).catch(() => {});
        return { status: 400, body: { error: 'Cannot overwrite a folder with a file.' } };
      }

      invalidateQuotaCache(userId);
      const quota = getQuotaForUser(userId);
      const replacedBytes = existing ? existing.size_bytes : 0;
      if (quota.usedBytes - replacedBytes + stat.size > quota.totalBytes) {
        await fsp.unlink(session.temp_path).catch(() => {});
        return { status: 507, body: { error: 'Storage quota exceeded.' } };
      }

      const storageKey = existing?.storage_key || `${session.file_id}.bin`;
      const destPath = await resolveUserStoragePath(userId, storageKey);
      await moveFileSafe(session.temp_path, destPath);

      const now = Date.now();
      if (existing) {
        db.run(
          `UPDATE files SET name = ?, mime_type = ?, size_bytes = ?, storage_key = ?, version = version + 1, updated_at = ?
           WHERE id = ? AND user_id = ?`,
          [session.name, session.mime_type, stat.size, storageKey, now, session.file_id, userId],
        );
      } else {
        db.run(
          `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
           VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 0, 1, ?, ?)`,
          [
            session.file_id,
            userId,
            session.parent_id,
            session.name,
            session.mime_type,
            stat.size,
            storageKey,
            now,
            now,
          ],
        );
      }

      invalidateQuotaCache(userId);
      const row = filesRepo.getByIdUser(session.file_id, userId) as FileRow;
      return { status: 201, body: serializeFileRow(row, baseUrl) };
    });
  } catch (err: any) {
    return { status: 500, body: { error: err?.message || 'Upload completion failed.' } };
  }
}

export async function updateContent(
  userId: string,
  id: string,
  body: unknown,
  baseVersionRaw: unknown,
  baseUrl: string,
): Promise<ServiceResult> {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item || item.is_folder === 1) return { status: 404, body: { error: 'File not found.' } };

  if (baseVersionRaw !== undefined && baseVersionRaw !== '') {
    const cleaned = Number.parseInt(String(baseVersionRaw).replace(/[^0-9]/g, ''), 10);
    if (Number.isFinite(cleaned) && cleaned !== item.version) {
      return {
        status: 409,
        body: {
          error: 'Version conflict detected on server.',
          conflict: true,
          serverVersion: item.version,
          serverItem: serializeFileRow(item, baseUrl),
        },
      };
    }
  }

  await snapshotFileVersion(item);

  const contentText = typeof body === 'string' ? body : JSON.stringify(body || {});
  const storageKey = item.storage_key || `${item.id}.bin`;
  const destPath = await resolveUserStoragePath(userId, storageKey);
  const buf = Buffer.from(contentText, 'utf8');
  await fsp.writeFile(destPath, buf);

  db.run(
    `UPDATE files SET size_bytes = ?, storage_key = ?, version = version + 1, updated_at = ?
     WHERE id = ? AND user_id = ?`,
    [buf.length, storageKey, Date.now(), item.id, userId],
  );

  invalidateQuotaCache(userId);
  const updated = filesRepo.getByIdUser(item.id, userId) as FileRow;
  return { status: 200, body: serializeFileRow(updated, baseUrl) };
}

export function listVersions(userId: string, id: string): ServiceResult {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item || item.is_folder === 1) return { status: 404, body: { error: 'File not found.' } };
  const rows = db.all<Record<string, any>>(
    `SELECT id, file_id, version, size_bytes, mime_type, created_at
     FROM file_versions
     WHERE file_id = ? AND user_id = ?
     ORDER BY version DESC, created_at DESC`,
    [item.id, userId],
  );
  return {
    status: 200,
    body: {
      fileId: item.id,
      currentVersion: item.version,
      versions: rows.map((r) => ({
        id: r.id,
        fileId: r.file_id,
        version: r.version,
        sizeBytes: r.size_bytes,
        mimeType: r.mime_type,
        createdAt: r.created_at,
      })),
    },
  };
}

export async function restoreVersion(
  userId: string,
  id: string,
  versionId: string,
  baseUrl: string,
): Promise<ServiceResult> {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item || item.is_folder === 1) return { status: 404, body: { error: 'File not found.' } };

  const ver = db.get<Record<string, any>>(
    'SELECT * FROM file_versions WHERE id = ? AND file_id = ? AND user_id = ?',
    [versionId, item.id, userId],
  );
  if (!ver) return { status: 404, body: { error: 'Version not found.' } };

  const verPath = await resolveUserStoragePath(userId, String(ver.storage_key));
  try {
    await fsp.access(verPath);
  } catch {
    return { status: 404, body: { error: 'Version data missing on disk.' } };
  }

  await snapshotFileVersion(item);

  const storageKey = item.storage_key || `${item.id}.bin`;
  const destPath = await resolveUserStoragePath(userId, storageKey);
  await fsp.copyFile(verPath, destPath);
  const stat = await fsp.stat(destPath);

  db.run(
    `UPDATE files SET size_bytes = ?, mime_type = ?, storage_key = ?, version = version + 1, updated_at = ?
     WHERE id = ? AND user_id = ?`,
    [stat.size, ver.mime_type, storageKey, Date.now(), item.id, userId],
  );

  invalidateQuotaCache(userId);
  const updated = filesRepo.getByIdUser(item.id, userId) as FileRow;
  return { status: 200, body: serializeFileRow(updated, baseUrl) };
}

export async function copyFile(
  userId: string,
  id: string,
  body: Record<string, any>,
  baseUrl: string,
): Promise<ServiceResult> {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item || item.is_folder === 1 || !item.storage_key) {
    return { status: 404, body: { error: 'File not found.' } };
  }
  const quota = getQuotaForUser(userId);
  if (quota.usedBytes + item.size_bytes > quota.totalBytes) {
    return { status: 507, body: { error: 'Storage quota exceeded.' } };
  }
  const copyId = body?.id ? String(body.id) : crypto.randomUUID();
  const anyOwner = filesRepo.getByIdAnyUser(copyId);
  if (anyOwner) {
    return { status: 409, body: { error: 'Copy identifier already exists.' } };
  }
  const copyName = sanitizeFileName(body?.name || `Copy of ${item.name}`);
  const srcPath = await resolveUserStoragePath(userId, item.storage_key);
  const copyKey = `${copyId}.bin`;
  const destPath = await resolveUserStoragePath(userId, copyKey);
  await fsp.copyFile(srcPath, destPath);

  const now = Date.now();
  db.run(
    `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
     VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 0, 1, ?, ?)`,
    [copyId, userId, item.parent_id, copyName, item.mime_type, item.size_bytes, copyKey, now, now],
  );

  invalidateQuotaCache(userId);
  const created = filesRepo.getByIdUser(copyId, userId) as FileRow;
  return { status: 201, body: serializeFileRow(created, baseUrl) };
}

export async function prepareDownload(
  userId: string,
  id: string,
): Promise<{ error?: ServiceResult; item?: FileRow; diskPath?: string }> {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item || item.is_folder === 1 || !item.storage_key) {
    return { error: { status: 404, body: { error: 'File not found.' } } };
  }
  const diskPath = await resolveUserStoragePath(userId, item.storage_key);
  try {
    await fsp.access(diskPath);
  } catch {
    return { error: { status: 404, body: { error: 'Stored blob not found.' } } };
  }
  return { item, diskPath };
}

export function patchFile(
  userId: string,
  id: string,
  body: Record<string, any>,
  baseUrl: string,
): ServiceResult {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item) return { status: 404, body: { error: 'Item not found.' } };

  const updates: string[] = [];
  const params: unknown[] = [];

  if (typeof body?.name === 'string') {
    updates.push('name = ?');
    params.push(sanitizeFileName(body.name));
  }
  if (body?.parentId !== undefined) {
    const newParentId = body.parentId ? String(body.parentId) : null;
    if (newParentId) {
      if (!filesRepo.getActiveFolderByIdUser(newParentId, userId)) {
        return { status: 404, body: { error: 'Destination folder not found.' } };
      }
      if (item.is_folder === 1 && isDescendantFolder(userId, newParentId, item.id)) {
        return { status: 400, body: { error: 'Cannot move a folder into itself or a subfolder.' } };
      }
    }
    updates.push('parent_id = ?');
    params.push(newParentId);
  }
  if (typeof body?.isStarred === 'boolean') {
    updates.push('is_starred = ?');
    params.push(body.isStarred ? 1 : 0);
  }

  const now = Date.now();
  try {
    db.transaction(() => {
      if (updates.length > 0) {
        updates.push('version = version + 1', 'updated_at = ?');
        params.push(now, item.id, userId);
        db.run(`UPDATE files SET ${updates.join(', ')} WHERE id = ? AND user_id = ?`, params);
      }
      if (typeof body?.isTrashed === 'boolean') {
        setFolderTreeTrashState(userId, item.id, body.isTrashed, now);
      }
      if (typeof body?.isSpam === 'boolean') {
        setFolderTreeSpamState(userId, item.id, body.isSpam, now);
      }
    });
  } catch (err: any) {
    return { status: 500, body: { error: err?.message || 'Update failed.' } };
  }

  const updated = filesRepo.getByIdUser(item.id, userId) as FileRow;
  return { status: 200, body: serializeFileRow(updated, baseUrl) };
}

export async function batch(
  userId: string,
  body: Record<string, any>,
): Promise<ServiceResult> {
  const ids = Array.isArray(body?.ids) ? [...new Set(body.ids.map(String))] : [];
  const action = String(body?.action || '');
  const targetParentId = body?.parentId ? String(body.parentId) : null;

  if (ids.length === 0) return { status: 400, body: { error: 'No item IDs provided.' } };

  if (action === 'move' && targetParentId && !filesRepo.getActiveFolderByIdUser(targetParentId, userId)) {
    return { status: 404, body: { error: 'Destination folder not found.' } };
  }

  const now = Date.now();
  let processed = 0;

  if (action === 'delete') {
    for (const id of ids) {
      const exists = filesRepo.getByIdUser(id, userId);
      if (!exists) continue;
      await deleteFileTree(userId, id);
      processed++;
    }
    invalidateQuotaCache(userId);
    return { status: 200, body: { processed } };
  }

  try {
    db.transaction(() => {
      for (const id of ids) {
        const item = filesRepo.getByIdUser(id, userId);
        if (!item) continue;
        if (action === 'star') {
          db.run(
            'UPDATE files SET is_starred = 1, version = version + 1, updated_at = ? WHERE id = ? AND user_id = ?',
            [now, id, userId],
          );
        } else if (action === 'unstar') {
          db.run(
            'UPDATE files SET is_starred = 0, version = version + 1, updated_at = ? WHERE id = ? AND user_id = ?',
            [now, id, userId],
          );
        } else if (action === 'trash') {
          setFolderTreeTrashState(userId, id, true, now);
        } else if (action === 'restore') {
          setFolderTreeTrashState(userId, id, false, now);
        } else if (action === 'spam') {
          setFolderTreeSpamState(userId, id, true, now);
        } else if (action === 'unspam') {
          setFolderTreeSpamState(userId, id, false, now);
        } else if (action === 'move') {
          if (!(item.is_folder === 1 && targetParentId && isDescendantFolder(userId, targetParentId, id))) {
            db.run(
              'UPDATE files SET parent_id = ?, version = version + 1, updated_at = ? WHERE id = ? AND user_id = ?',
              [targetParentId, now, id, userId],
            );
          } else {
            continue;
          }
        } else {
          continue;
        }
        processed++;
      }
    });
  } catch (err: any) {
    return { status: 500, body: { error: err?.message || 'Batch action failed.' } };
  }

  return { status: 200, body: { processed } };
}

export async function deleteFile(userId: string, id: string): Promise<ServiceResult> {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item) return { status: 404, body: { error: 'Item not found.' } };
  await deleteFileTree(userId, item.id);
  invalidateQuotaCache(userId);
  return { status: 200, body: { deleted: true, id: item.id } };
}

export function restoreFile(userId: string, id: string, baseUrl: string): ServiceResult {
  const item = filesRepo.getByIdUser(id, userId);
  if (!item) return { status: 404, body: { error: 'Item not found.' } };
  let restoredToRoot = false;
  if (item.parent_id) {
    const parent = filesRepo.getByIdUser(item.parent_id, userId);
    if (!parent || parent.is_trashed === 1 || parent.is_spam === 1) {
      restoredToRoot = true;
    }
  }
  setFolderTreeTrashState(userId, item.id, false, Date.now());
  const updated = filesRepo.getByIdUser(item.id, userId);
  return {
    status: 200,
    body: {
      item: updated ? serializeFileRow(updated, baseUrl) : null,
      restoredToRoot,
    },
  };
}

export function restoreAllTrash(userId: string): ServiceResult {
  const trashed = db.all<{ id: string; parent_id: string | null }>(
    'SELECT id, parent_id FROM files WHERE user_id = ? AND is_trashed = 1',
    [userId],
  );
  if (trashed.length === 0) {
    return { status: 200, body: { restored: 0, restoredToRootCount: 0 } };
  }
  const trashedIds = new Set(trashed.map((r) => r.id));
  const roots = trashed.filter((r) => !r.parent_id || !trashedIds.has(r.parent_id));
  const now = Date.now();
  let restoredToRootCount = 0;
  for (const root of roots) {
    if (root.parent_id) {
      const parent = filesRepo.getByIdUser(root.parent_id, userId);
      if (!parent || parent.is_trashed === 1 || parent.is_spam === 1) {
        restoredToRootCount++;
      }
    }
    setFolderTreeTrashState(userId, root.id, false, now);
  }
  return { status: 200, body: { restored: trashed.length, restoredToRootCount } };
}

export async function emptyTrash(userId: string): Promise<ServiceResult> {
  const trashed = db.all<{ id: string }>(
    'SELECT id FROM files WHERE user_id = ? AND is_trashed = 1',
    [userId],
  );
  let emptied = 0;
  let freedBytes = 0;
  for (const row of trashed) {
    const existing = filesRepo.getByIdUser(row.id, userId);
    if (existing) {
      if (existing.is_folder === 1) {
        for (const sid of collectSubtreeIds(userId, row.id)) {
          const sub = filesRepo.getByIdUser(sid, userId);
          if (sub && sub.is_folder !== 1) freedBytes += Number(sub.size_bytes || 0);
        }
      } else {
        freedBytes += Number(existing.size_bytes || 0);
      }
      await deleteFileTree(userId, row.id);
      emptied++;
    }
  }
  invalidateQuotaCache(userId);
  return { status: 200, body: { emptied, freedBytes } };
}

export async function purgeExpired(userId: string, daysRaw: unknown): Promise<ServiceResult> {
  const days = Number.parseInt(String(daysRaw || config.autoPurgeDays), 10);
  const retentionDays = Number.isFinite(days) && days > 0 ? days : config.autoPurgeDays;
  const result = await purgeExpiredTrashAndSpamDetailed(retentionDays, userId);
  return {
    status: 200,
    body: { purged: result.purged, freedBytes: result.freedBytes, retentionDays },
  };
}

export async function emptySpam(userId: string): Promise<ServiceResult> {
  const spamRows = db.all<{ id: string }>(
    'SELECT id FROM files WHERE user_id = ? AND is_spam = 1',
    [userId],
  );
  let emptied = 0;
  for (const row of spamRows) {
    if (filesRepo.getByIdUser(row.id, userId)) {
      await deleteFileTree(userId, row.id);
      emptied++;
    }
  }
  invalidateQuotaCache(userId);
  return { status: 200, body: { emptied } };
}
