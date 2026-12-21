import express from 'express';
import type { Express, RequestHandler } from 'express';
import { asyncHandler } from '../shared/index.ts';
import { db } from '../db/database.ts';
import { filesRepo } from '../repositories/files.repository.ts';
import { upload } from '../middleware/upload.ts';
import { getBaseUrl, sendCompressedJson } from '../utils/http.ts';
import { getQuotaForUser, getStorageBreakdownForUser, getTrashStatusForUser } from '../services/storage.service.ts';
import { streamFileWithRange } from '../services/stream.service.ts';
import {
  batch,
  copyFile,
  createFolder,
  deleteFile,
  emptySpam,
  emptyTrash,
  listFiles,
  listVersions,
  patchFile,
  prepareDownload,
  purgeExpired,
  restoreAllTrash,
  restoreFile,
  restoreVersion,
  serializeFileRow,
  updateContent,
  uploadChunk,
  uploadComplete,
  uploadInit,
  uploadSingle,
} from '../services/files.service.ts';

function sendResult(
  res: express.Response,
  result: { status: number; body: unknown },
): void {
  res.status(result.status).json(result.body);
}

export function registerFilesRoutes(app: Express, requireAuth: RequestHandler): void {
  app.get('/api/quota', requireAuth, (req, res) => {
    res.json(getQuotaForUser(req.user!.id));
  });

  app.get('/api/storage/breakdown', requireAuth, (req, res) => {
    res.json(getStorageBreakdownForUser(req.user!.id));
  });

  app.get('/api/users/me', requireAuth, (req, res) => {
    res.json({
      id: req.user!.id,
      email: req.user!.email,
      username: req.user!.username,
      name: req.user!.name,
      displayName: req.user!.name,
      role: req.user!.role,
      quota: getQuotaForUser(req.user!.id),
    });
  });

  app.patch('/api/users/me', requireAuth, (req, res) => {
    const displayName = String(req.body?.displayName || '').trim().slice(0, 64);
    if (displayName.length < 2) {
      res.status(400).json({ error: 'Display name must be at least 2 characters.' });
      return;
    }
    filesRepo.updateUserName(req.user!.id, displayName, Date.now());
    const updated = filesRepo.getUserById(req.user!.id);
    res.json({
      id: updated!.id,
      username: updated!.username,
      name: updated!.name,
      displayName: updated!.name,
      role: updated!.role,
    });
  });

  // High-performance file listing with optional delta sync (`since`) and pagination (`limit`, `offset`)
  app.get('/api/files', requireAuth, (req, res) => {
    const payload = listFiles(req.user!.id, req.query as Record<string, any>, getBaseUrl(req));
    sendCompressedJson(req, res, 200, payload);
  });

  app.post('/api/folders', requireAuth, (req, res) => {
    sendResult(res, createFolder(req.user!.id, req.body ?? {}, getBaseUrl(req)));
  });

  // Single-request streaming multipart upload (async disk move)
  app.post(
    '/api/files/upload',
    requireAuth,
    upload.single('file'),
    asyncHandler(async (req, res) => {
      sendResult(
        res,
        await uploadSingle(
          req.user!.id,
          req.file
            ? {
                path: req.file.path,
                size: req.file.size,
                originalname: req.file.originalname,
                mimetype: req.file.mimetype,
              }
            : undefined,
          (req.body ?? {}) as Record<string, any>,
          getBaseUrl(req),
        ),
      );
    }),
  );

  // Resumable chunked upload endpoints for large files
  app.post(
    '/api/files/upload-init',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(res, await uploadInit(req.user!.id, (req.body ?? {}) as Record<string, any>));
    }),
  );

  app.put(
    '/api/files/upload-chunk/:uploadId',
    requireAuth,
    express.raw({ type: 'application/octet-stream', limit: '32mb' }),
    asyncHandler(async (req, res) => {
      const chunk = Buffer.isBuffer(req.body) ? req.body : Buffer.alloc(0);
      sendResult(res, await uploadChunk(req.user!.id, String(req.params.uploadId), chunk));
    }),
  );

  app.post(
    '/api/files/upload-complete/:uploadId',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(
        res,
        await uploadComplete(req.user!.id, String(req.params.uploadId), getBaseUrl(req)),
      );
    }),
  );

  // Update text/note content (async write with optional optimistic-concurrency baseVersion & version snapshot)
  app.put(
    '/api/files/:id/content',
    requireAuth,
    asyncHandler(async (req, res) => {
      const baseVersionRaw = req.headers['if-match'] || req.query?.baseVersion;
      sendResult(
        res,
        await updateContent(
          req.user!.id,
          String(req.params.id),
          req.body,
          baseVersionRaw,
          getBaseUrl(req),
        ),
      );
    }),
  );

  app.get('/api/files/:id/versions', requireAuth, (req, res) => {
    sendResult(res, listVersions(req.user!.id, String(req.params.id)));
  });

  app.post(
    '/api/files/:id/versions/:versionId/restore',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(
        res,
        await restoreVersion(
          req.user!.id,
          String(req.params.id),
          String(req.params.versionId),
          getBaseUrl(req),
        ),
      );
    }),
  );

  // Duplicate / Make a copy
  app.post(
    '/api/files/:id/copy',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(
        res,
        await copyFile(req.user!.id, String(req.params.id), req.body ?? {}, getBaseUrl(req)),
      );
    }),
  );

  app.get(
    '/api/files/:id/download',
    requireAuth,
    asyncHandler(async (req, res) => {
      const prepared = await prepareDownload(req.user!.id, String(req.params.id));
      if (prepared.error) {
        sendResult(res, prepared.error);
        return;
      }
      const inline = req.query.download !== '1';
      await streamFileWithRange(req, res, prepared.diskPath!, prepared.item!, inline);
    }),
  );

  app.patch('/api/files/:id', requireAuth, (req, res) => {
    sendResult(res, patchFile(req.user!.id, String(req.params.id), req.body ?? {}, getBaseUrl(req)));
  });

  // Transactional batch operations for instant multi-select actions
  app.post(
    '/api/files/batch',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(res, await batch(req.user!.id, req.body ?? {}));
    }),
  );

  app.delete(
    '/api/files/:id',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(res, await deleteFile(req.user!.id, String(req.params.id)));
    }),
  );

  app.get('/api/trash/status', requireAuth, (req, res) => {
    const rawDays = Number.parseInt(String(req.query?.days ?? ''), 10);
    const days = Number.isFinite(rawDays) && rawDays > 0 ? Math.min(rawDays, 365) : undefined;
    res.json(getTrashStatusForUser(req.user!.id, days));
  });

  app.post('/api/files/:id/restore', requireAuth, (req, res) => {
    sendResult(res, restoreFile(req.user!.id, String(req.params.id), getBaseUrl(req)));
  });

  app.post('/api/trash/restore-all', requireAuth, (req, res) => {
    sendResult(res, restoreAllTrash(req.user!.id));
  });

  app.delete(
    '/api/trash',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(res, await emptyTrash(req.user!.id));
    }),
  );

  app.delete(
    '/api/trash/expired',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(res, await purgeExpired(req.user!.id, req.query?.days));
    }),
  );

  app.delete(
    '/api/spam',
    requireAuth,
    asyncHandler(async (req, res) => {
      sendResult(res, await emptySpam(req.user!.id));
    }),
  );
}

export { serializeFileRow };
