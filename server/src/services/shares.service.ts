import crypto from 'node:crypto';
import fsp from 'node:fs/promises';
import type { Request } from 'express';
import { hashPassword, verifyPassword } from '../shared/index.ts';
import { db } from '../db/database.ts';
import { filesRepo } from '../repositories/files.repository.ts';
import { sharesRepo } from '../repositories/shares.repository.ts';
import { escapeHtml } from '../utils/files.ts';
import { resolveUserStoragePath } from './storage.service.ts';
import type { ServiceResult } from './files.service.ts';
import type { FileRow, ShareRow } from '../types.ts';

export function listShares(userId: string, baseUrl: string): ServiceResult {
  const rows = sharesRepo.listActiveByUser(userId, Date.now());
  return {
    status: 200,
    body: {
      shares: rows.map((r) => ({
        id: r.id,
        fileId: r.file_id,
        fileName: r.file_name,
        mimeType: r.mime_type,
        isFolder: r.is_folder === 1,
        sizeBytes: r.size_bytes,
        token: r.token,
        publicUrl: `${baseUrl}/s/${r.token}`,
        expiresAt: r.expires_at,
        passwordProtected: Boolean(r.password_hash),
        createdAt: r.created_at,
      })),
    },
  };
}

export function upsertShare(userId: string, body: Record<string, any>, baseUrl: string): ServiceResult {
  const fileId = String(body?.fileId || '');
  const item = filesRepo.getByIdUser(fileId, userId);
  if (!item || item.is_trashed === 1) return { status: 404, body: { error: 'File not found.' } };

  const rawHours = body?.expiresInHours;
  const expiresInHours = rawHours === null || rawHours === undefined ? 0 : Number(rawHours);
  const expiresAt =
    Number.isFinite(expiresInHours) && expiresInHours > 0
      ? Date.now() + expiresInHours * 3600 * 1000
      : null;

  const rawPassword = typeof body?.password === 'string' ? body.password.trim() : null;
  const shouldSetPassword = Object.hasOwn(body || {}, 'password');
  const passwordHash = rawPassword && rawPassword.length > 0 ? hashPassword(rawPassword) : null;

  const existing = sharesRepo.getByFileAndUser(fileId, userId);
  if (existing) {
    if (existing.expires_at && existing.expires_at < Date.now()) {
      sharesRepo.deleteById(existing.id);
    } else {
      if (expiresAt !== null || rawHours === null) {
        sharesRepo.updateExpiresAt(existing.id, expiresAt);
      }
      if (shouldSetPassword) {
        sharesRepo.updatePasswordHash(existing.id, passwordHash);
      }
      const hasPassword = shouldSetPassword ? Boolean(passwordHash) : Boolean(existing.password_hash);
      return {
        status: 200,
        body: {
          id: existing.id,
          fileId,
          token: existing.token,
          publicUrl: `${baseUrl}/s/${existing.token}`,
          expiresAt: rawHours === null ? null : (expiresAt ?? existing.expires_at),
          passwordProtected: hasPassword,
          createdAt: existing.created_at,
        },
      };
    }
  }

  const share: ShareRow = {
    id: crypto.randomUUID(),
    user_id: userId,
    file_id: fileId,
    token: crypto.randomBytes(18).toString('base64url'),
    expires_at: expiresAt,
    password_hash: passwordHash,
    created_at: Date.now(),
  };
  sharesRepo.insert(share);

  return {
    status: 201,
    body: {
      id: share.id,
      fileId: share.file_id,
      token: share.token,
      publicUrl: `${baseUrl}/s/${share.token}`,
      expiresAt: share.expires_at,
      passwordProtected: Boolean(share.password_hash),
      createdAt: share.created_at,
    },
  };
}

export function revokeShare(userId: string, fileIdOrId: string): ServiceResult {
  sharesRepo.deleteByFileOrId(userId, fileIdOrId);
  return { status: 200, body: { revoked: true } };
}

export function isActiveSubtreeMember(ownerUserId: string, sharedRootId: string, targetId: string): boolean {
  let cursor: string | null = targetId;
  const visited = new Set<string>();
  while (cursor) {
    const row = filesRepo.getByIdUser(cursor, ownerUserId);
    if (!row || row.is_trashed === 1) return false;
    if (row.id === sharedRootId) return true;
    if (visited.has(cursor)) return false;
    visited.add(cursor);
    cursor = row.parent_id || null;
  }
  return false;
}

export function buildPublicBreadcrumbs(
  ownerUserId: string,
  sharedRoot: FileRow,
  currentFolder: FileRow,
): Array<{ id: string; name: string }> {
  const crumbs: Array<{ id: string; name: string }> = [];
  let cursor: FileRow | undefined = currentFolder;
  const visited = new Set<string>();
  while (cursor && !visited.has(cursor.id)) {
    visited.add(cursor.id);
    crumbs.unshift({ id: cursor.id, name: cursor.name });
    if (cursor.id === sharedRoot.id || !cursor.parent_id) break;
    cursor = filesRepo.getByIdUser(cursor.parent_id, ownerUserId);
  }
  return crumbs;
}

export function serializePublicItem(row: FileRow, token: string, baseUrl: string): Record<string, unknown> {
  return {
    id: row.id,
    parentId: row.parent_id,
    name: row.name,
    isFolder: row.is_folder === 1,
    mimeType: row.mime_type,
    sizeBytes: row.size_bytes,
    updatedAt: row.updated_at,
    downloadUrl:
      row.is_folder === 1
        ? null
        : `${baseUrl}/api/public/${encodeURIComponent(token)}/download?fileId=${encodeURIComponent(row.id)}`,
  };
}

export function resolvePublicShare(token: string): { share: ShareRow; rootItem: FileRow } | null {
  const share = sharesRepo.getByToken(token);
  if (!share || (share.expires_at && share.expires_at < Date.now())) {
    return null;
  }
  const rootItem = filesRepo.getByIdUser(share.file_id, share.user_id);
  if (!rootItem || rootItem.is_trashed === 1) {
    return null;
  }
  if (!isActiveSubtreeMember(rootItem.user_id, rootItem.id, rootItem.id)) {
    return null;
  }
  // Also make sure none of rootItem's ancestors are trashed
  let ancestorId = rootItem.parent_id;
  const seen = new Set<string>();
  while (ancestorId && !seen.has(ancestorId)) {
    seen.add(ancestorId);
    const anc = filesRepo.getByIdUser(ancestorId, rootItem.user_id);
    if (!anc || anc.is_trashed === 1) return null;
    ancestorId = anc.parent_id;
  }
  return { share, rootItem };
}

export function extractSharePassword(req: Request): string {
  const fromHeader = req.headers['x-share-password'];
  if (typeof fromHeader === 'string' && fromHeader.length > 0) return fromHeader;
  const fromQuery = req.query?.password;
  if (typeof fromQuery === 'string' && fromQuery.length > 0) return fromQuery;
  return '';
}

export type SharePasswordAccess =
  | { ok: true }
  | { ok: false; status: number; error: string };

export function checkSharePasswordAccess(share: ShareRow, req: Request): SharePasswordAccess {
  if (!share.password_hash) return { ok: true };
  const supplied = extractSharePassword(req);
  if (!supplied) return { ok: false, status: 401, error: 'Password required to access this shared link.' };
  if (!verifyPassword(supplied, share.password_hash)) {
    return { ok: false, status: 403, error: 'Incorrect share password.' };
  }
  return { ok: true };
}

export function getPublicShare(
  token: string,
  folderIdRaw: unknown,
  req: Request,
  baseUrl: string,
): ServiceResult {
  const resolved = resolvePublicShare(token);
  if (!resolved) {
    return { status: 404, body: { error: 'Share link expired or invalid.' } };
  }
  const { share, rootItem } = resolved;
  const access = checkSharePasswordAccess(share, req);
  if (!access.ok) {
    return { status: access.status, body: { error: access.error, passwordRequired: true } };
  }
  const owner = filesRepo.getUserById(share.user_id);
  const requestedFolderId = folderIdRaw ? String(folderIdRaw) : null;

  let activeFolder: FileRow | null = null;
  if (rootItem.is_folder === 1) {
    if (!requestedFolderId || requestedFolderId === rootItem.id) {
      activeFolder = rootItem;
    } else {
      const candidate = filesRepo.getByIdUser(requestedFolderId, rootItem.user_id);
      if (
        !candidate ||
        candidate.is_folder !== 1 ||
        candidate.is_trashed === 1 ||
        !isActiveSubtreeMember(rootItem.user_id, rootItem.id, candidate.id)
      ) {
        return { status: 404, body: { error: 'Shared folder not found.' } };
      }
      activeFolder = candidate;
    }
  } else if (requestedFolderId) {
    return { status: 400, body: { error: 'Shared item is not a folder.' } };
  }

  const children = activeFolder
    ? db
        .all<FileRow>(
          `SELECT * FROM files
           WHERE user_id = ? AND parent_id = ? AND is_trashed = 0
           ORDER BY is_folder DESC, name COLLATE NOCASE ASC`,
          [rootItem.user_id, activeFolder.id],
        )
        .map((r) => serializePublicItem(r, share.token, baseUrl))
    : [];

  return {
    status: 200,
    body: {
      token: share.token,
      shareUrl: `${baseUrl}/s/${share.token}`,
      ownerDisplayName: owner?.name || owner?.username || 'PocketDrive User',
      expiresAt: share.expires_at,
      passwordProtected: Boolean(share.password_hash),
      rootItem: serializePublicItem(rootItem, share.token, baseUrl),
      currentFolder: activeFolder ? serializePublicItem(activeFolder, share.token, baseUrl) : null,
      breadcrumbs: activeFolder ? buildPublicBreadcrumbs(rootItem.user_id, rootItem, activeFolder) : [],
      children,
    },
  };
}

export async function getPublicDownload(
  token: string,
  fileIdRaw: unknown,
  req: Request,
): Promise<{ error?: ServiceResult; targetFile?: FileRow; diskPath?: string }> {
  const resolved = resolvePublicShare(token);
  if (!resolved) {
    return { error: { status: 404, body: { error: 'Share link expired or invalid.' } } };
  }
  const { share, rootItem } = resolved;
  const access = checkSharePasswordAccess(share, req);
  if (!access.ok) {
    return {
      error: { status: access.status, body: { error: access.error, passwordRequired: true } },
    };
  }
  const requestedFileId = fileIdRaw ? String(fileIdRaw) : null;

  let targetFile: FileRow = rootItem;
  if (requestedFileId && requestedFileId !== rootItem.id) {
    if (rootItem.is_folder !== 1) {
      return { error: { status: 404, body: { error: 'Shared file unavailable.' } } };
    }
    const candidate = filesRepo.getByIdUser(requestedFileId, rootItem.user_id);
    if (!candidate || !isActiveSubtreeMember(rootItem.user_id, rootItem.id, candidate.id)) {
      return { error: { status: 404, body: { error: 'Shared file unavailable.' } } };
    }
    targetFile = candidate;
  }

  if (!targetFile || targetFile.is_trashed === 1 || targetFile.is_folder === 1 || !targetFile.storage_key) {
    return { error: { status: 404, body: { error: 'Shared file unavailable.' } } };
  }
  const diskPath = await resolveUserStoragePath(targetFile.user_id, targetFile.storage_key);
  try {
    await fsp.access(diskPath);
  } catch {
    return { error: { status: 404, body: { error: 'File missing on disk.' } } };
  }
  return { targetFile, diskPath };
}

export function renderPublicSharePage(
  token: string,
  folderIdRaw: unknown,
  req: Request,
): { status: number; html: string } {
  const resolved = resolvePublicShare(token);
  if (!resolved) {
    return { status: 404, html: '<h1>Share link expired or not found</h1>' };
  }
  const { share, rootItem } = resolved;
  const access = checkSharePasswordAccess(share, req);
  if (!access.ok) {
    const errMsg =
      access.status === 403 ? '<p style="color:#b3261e">Incorrect password. Please try again.</p>' : '';
    return {
      status: access.status,
      html: `<!doctype html><html><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/><title>Protected Share - PocketDrive</title></head><body style="font-family:system-ui,sans-serif;max-width:420px;margin:72px auto;padding:24px;border:1px solid #e0e3e7;border-radius:20px"><h2>Password required</h2><p>This PocketDrive link is protected by a password.</p>${errMsg}<form method="GET" action="/s/${encodeURIComponent(share.token)}"><input type="password" name="password" placeholder="Enter password" required style="width:100%;padding:12px;border:1px solid #c4c7c5;border-radius:10px;box-sizing:border-box;margin-bottom:12px"/><button type="submit" style="width:100%;padding:12px;border:none;border-radius:999px;background:#0b57d0;color:#fff;font-weight:600;cursor:pointer">Unlock</button></form></body></html>`,
    };
  }
  const owner = filesRepo.getUserById(share.user_id);
  const safeOwner = escapeHtml(owner?.name || owner?.username || 'PocketDrive User');
  const safeToken = encodeURIComponent(share.token);

  let currentFolder: FileRow | null = rootItem.is_folder === 1 ? rootItem : null;
  const requestedFolderId = folderIdRaw ? String(folderIdRaw) : null;
  if (currentFolder && requestedFolderId && requestedFolderId !== rootItem.id) {
    const candidate = filesRepo.getByIdUser(requestedFolderId, rootItem.user_id);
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
  const sizeLabel =
    displayItem.is_folder === 1
      ? 'Shared Folder'
      : `${(displayItem.size_bytes / (1024 * 1024)).toFixed(2)} MB`;

  let bodyHtml = '';
  if (currentFolder) {
    const children = db.all<FileRow>(
      `SELECT * FROM files
       WHERE user_id = ? AND parent_id = ? AND is_trashed = 0
       ORDER BY is_folder DESC, name COLLATE NOCASE ASC`,
      [rootItem.user_id, currentFolder.id],
    );
    const crumbs = buildPublicBreadcrumbs(rootItem.user_id, rootItem, currentFolder)
      .map(
        (c) =>
          `<a class="crumb" href="/s/${safeToken}?folderId=${encodeURIComponent(c.id)}">${escapeHtml(c.name)}</a>`,
      )
      .join(' / ');
    const listHtml =
      children.length === 0
        ? '<p class="meta">This folder is empty.</p>'
        : `<ul class="list">${children
            .map((c) => {
              const cName = escapeHtml(c.name);
              if (c.is_folder === 1) {
                return `<li><a href="/s/${safeToken}?folderId=${encodeURIComponent(c.id)}">📁 ${cName}</a></li>`;
              }
              const cKb = Math.max(1, Math.round(c.size_bytes / 1024));
              return `<li><span>📄 ${cName} (${cKb} KB)</span><a class="mini-btn" href="/api/public/${safeToken}/download?fileId=${encodeURIComponent(c.id)}&download=1">Download</a></li>`;
            })
            .join('')}</ul>`;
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

  return {
    status: 200,
    html: `<!doctype html>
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
</html>`,
  };
}
