import crypto from 'node:crypto';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { config } from '../config.ts';
import { db } from '../db/database.ts';
import { filesRepo } from '../repositories/files.repository.ts';
import { uploadsRepo } from '../repositories/shares.repository.ts';
import type { FileRow, QuotaInfo } from '../types.ts';

// Per-upload-session async lock so concurrent chunks never interleave append + DB byte counter.
const uploadSessionLocks = new Map<string, Promise<unknown>>();

export function runWithUploadLock<T>(uploadId: string, fn: () => Promise<T>): Promise<T> {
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

export async function moveFileSafe(srcPath: string, destPath: string): Promise<void> {
  try {
    await fsp.rename(srcPath, destPath);
  } catch (err: any) {
    if (err && err.code === 'EXDEV') {
      await fsp.copyFile(srcPath, destPath);
      await fsp.unlink(srcPath).catch(() => {});
    } else {
      throw err;
    }
  }
}

export async function cleanupStaleTempAndCodes(maxAgeMs = 6 * 60 * 60 * 1000): Promise<void> {
  const now = Date.now();
  const cutoff = now - maxAgeMs;
  try {
    db.run('DELETE FROM pair_codes WHERE expires_at < ?', [now]);
    const staleSessions = uploadsRepo.listStale(cutoff);
    for (const sess of staleSessions) {
      await fsp.unlink(sess.temp_path).catch(() => {});
      uploadsRepo.deleteById(sess.id);
    }
    const tmpEntries = await fsp.readdir(config.tempUploadDir).catch(() => [] as string[]);
    for (const name of tmpEntries) {
      const fullPath = path.join(config.tempUploadDir, name);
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
const quotaCache = new Map<string, { data: QuotaInfo; cachedAt: number }>();

export function invalidateQuotaCache(userId: string): void {
  quotaCache.delete(userId);
}

export function getQuotaForUser(userId: string): QuotaInfo {
  const cached = quotaCache.get(userId);
  if (cached && Date.now() - cached.cachedAt < 30_000) {
    return cached.data;
  }
  const user = filesRepo.getUserById(userId);
  const stats = filesRepo.getQuotaStats(userId);
  const data: QuotaInfo = {
    usedBytes: Number(stats.used_bytes) || 0,
    totalBytes: Number(user?.quota_bytes) || config.defaultQuotaBytes,
    fileCount: Number(stats.file_count) || 0,
    folderCount: Number(stats.folder_count) || 0,
  };
  quotaCache.set(userId, { data, cachedAt: Date.now() });
  return data;
}

export async function resolveUserStoragePath(userId: string, storageKey: string): Promise<string> {
  const safeUserId = String(userId).replace(/[^a-zA-Z0-9_-]/g, '');
  const userBase = path.resolve(config.storageRoot, safeUserId);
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

export function isDescendantFolder(userId: string, targetFolderId: string, sourceFolderId: string): boolean {
  let cursor: string | null = targetFolderId;
  const visited = new Set<string>();
  while (cursor) {
    if (cursor === sourceFolderId) return true;
    if (visited.has(cursor)) break;
    visited.add(cursor);
    const row = filesRepo.getParentId(cursor, userId);
    cursor = row?.parent_id || null;
  }
  return false;
}

export async function deleteFileTree(userId: string, fileId: string): Promise<void> {
  const item = filesRepo.getByIdUser(fileId, userId);
  if (!item) return;
  if (item.is_folder === 1) {
    const children = filesRepo.getChildrenIds(fileId, userId);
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
  filesRepo.deleteByIdUser(fileId, userId);
}

export function collectSubtreeIds(userId: string, rootId: string): string[] {
  const ids: string[] = [];
  const queue = [rootId];
  const seen = new Set<string>();
  while (queue.length > 0) {
    const current = queue.shift();
    if (!current || seen.has(current)) continue;
    seen.add(current);
    ids.push(current);
    const children = filesRepo.getChildrenIds(current, userId);
    for (const c of children) {
      queue.push(c.id);
    }
  }
  return ids;
}

export function setFolderTreeTrashState(userId: string, itemId: string, trashed: boolean, now: number): void {
  const item = filesRepo.getByIdUser(itemId, userId);
  if (!item) return;
  if (trashed) {
    const subtreeIds = item.is_folder === 1 ? collectSubtreeIds(userId, itemId) : [itemId];
    for (const id of subtreeIds) {
      db.run(
        `UPDATE files
         SET is_trashed = 1,
             trashed_at = COALESCE(trashed_at, ?),
             version = version + 1,
             updated_at = ?
         WHERE id = ? AND user_id = ?`,
        [now, now, id, userId],
      );
    }
  } else {
    // If restoring an item whose parent is still trashed, move it to Root so it remains reachable
    let nextParentId: string | null = item.parent_id;
    if (nextParentId) {
      const parent = filesRepo.getByIdUser(nextParentId, userId);
      if (!parent || parent.is_trashed === 1) {
        nextParentId = null;
      }
    }
    db.run(
      `UPDATE files
       SET is_trashed = 0,
           trashed_at = NULL,
           parent_id = ?,
           version = version + 1,
           updated_at = ?
       WHERE id = ? AND user_id = ?`,
      [nextParentId, now, itemId, userId],
    );

    if (item.is_folder === 1) {
      const descendants = collectSubtreeIds(userId, itemId).slice(1);
      for (const id of descendants) {
        db.run(
          `UPDATE files
           SET is_trashed = 0,
               trashed_at = NULL,
               version = version + 1,
               updated_at = ?
           WHERE id = ? AND user_id = ?`,
          [now, id, userId],
        );
      }
    }
  }
}

export function setFolderTreeSpamState(userId: string, itemId: string, spam: boolean, now: number): void {
  const item = filesRepo.getByIdUser(itemId, userId);
  if (!item) return;
  if (spam) {
    const subtreeIds = item.is_folder === 1 ? collectSubtreeIds(userId, itemId) : [itemId];
    for (const id of subtreeIds) {
      db.run(
        `UPDATE files
         SET is_spam = 1,
             spam_at = COALESCE(spam_at, ?),
             is_trashed = 0,
             trashed_at = NULL,
             version = version + 1,
             updated_at = ?
         WHERE id = ? AND user_id = ?`,
        [now, now, id, userId],
      );
    }
  } else {
    let nextParentId: string | null = item.parent_id;
    if (nextParentId) {
      const parent = filesRepo.getByIdUser(nextParentId, userId);
      if (!parent || parent.is_trashed === 1 || parent.is_spam === 1) {
        nextParentId = null;
      }
    }
    db.run(
      `UPDATE files
       SET is_spam = 0,
           spam_at = NULL,
           parent_id = ?,
           version = version + 1,
           updated_at = ?
       WHERE id = ? AND user_id = ?`,
      [nextParentId, now, itemId, userId],
    );

    if (item.is_folder === 1) {
      const descendants = collectSubtreeIds(userId, itemId).slice(1);
      for (const id of descendants) {
        db.run(
          `UPDATE files
           SET is_spam = 0,
               spam_at = NULL,
               version = version + 1,
               updated_at = ?
           WHERE id = ? AND user_id = ?`,
          [now, id, userId],
        );
      }
    }
  }
}

/** Snapshot current file content into file_versions before overwriting (keeps latest 10 versions). */
export async function snapshotFileVersion(item: FileRow | undefined): Promise<string | null> {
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
  db.run(
    `INSERT INTO file_versions (id, file_id, user_id, version, storage_key, size_bytes, mime_type, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    [versionId, item.id, item.user_id, item.version, versionKey, item.size_bytes, item.mime_type, Date.now()],
  );

  const oldVersions = db.all<{ id: string; storage_key: string }>(
    `SELECT id, storage_key FROM file_versions
     WHERE file_id = ? AND user_id = ?
     ORDER BY version DESC, created_at DESC
     LIMIT -1 OFFSET 10`,
    [item.id, item.user_id],
  );
  for (const old of oldVersions) {
    try {
      const p = await resolveUserStoragePath(item.user_id, old.storage_key);
      await fsp.unlink(p).catch(() => {});
    } catch {
      // ignore cleanup errors
    }
    db.run('DELETE FROM file_versions WHERE id = ?', [old.id]);
  }
  return versionId;
}

export async function purgeExpiredTrashAndSpam(
  maxAgeDays: number = config.autoPurgeDays,
  userId: string | null = null,
): Promise<number> {
  const cutoff = Date.now() - Math.max(1, maxAgeDays) * 24 * 60 * 60 * 1000;
  const rows = userId
    ? db.all<{ id: string; user_id: string }>(
        `SELECT id, user_id FROM files
         WHERE user_id = ? AND ((is_trashed = 1 AND trashed_at IS NOT NULL AND trashed_at < ?)
            OR (is_spam = 1 AND spam_at IS NOT NULL AND spam_at < ?))`,
        [userId, cutoff, cutoff],
      )
    : db.all<{ id: string; user_id: string }>(
        `SELECT id, user_id FROM files
         WHERE (is_trashed = 1 AND trashed_at IS NOT NULL AND trashed_at < ?)
            OR (is_spam = 1 AND spam_at IS NOT NULL AND spam_at < ?)`,
        [cutoff, cutoff],
      );
  let purged = 0;
  for (const row of rows) {
    if (filesRepo.getByIdUser(row.id, row.user_id)) {
      await deleteFileTree(row.user_id, row.id);
      invalidateQuotaCache(row.user_id);
      purged++;
    }
  }
  return purged;
}
