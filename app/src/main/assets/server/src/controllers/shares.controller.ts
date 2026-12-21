import type { Express } from 'express';
import { asyncHandler } from '../shared/index.ts';
import { getBaseUrl } from '../utils/http.ts';
import { streamFileWithRange } from '../services/stream.service.ts';
import {
  getPublicDownload,
  getPublicShare,
  listShares,
  renderPublicSharePage,
  revokeShare,
  upsertShare,
} from '../services/shares.service.ts';
import type { RequestHandler } from 'express';

export function registerSharesRoutes(app: Express, requireAuth: RequestHandler): void {
  app.get('/api/shares', requireAuth, (req, res) => {
    const result = listShares(req.user!.id, getBaseUrl(req));
    res.status(result.status).json(result.body);
  });

  app.post('/api/shares', requireAuth, (req, res) => {
    const result = upsertShare(req.user!.id, req.body ?? {}, getBaseUrl(req));
    res.status(result.status).json(result.body);
  });

  app.delete('/api/shares/:fileId', requireAuth, (req, res) => {
    const result = revokeShare(req.user!.id, String(req.params.fileId));
    res.status(result.status).json(result.body);
  });

  app.get('/api/public/:token', (req, res) => {
    const result = getPublicShare(
      String(req.params.token),
      req.query?.folderId,
      req,
      getBaseUrl(req),
    );
    res.status(result.status).json(result.body);
  });

  app.get(
    '/api/public/:token/download',
    asyncHandler(async (req, res) => {
      const result = await getPublicDownload(String(req.params.token), req.query?.fileId, req);
      if (result.error) {
        res.status(result.error.status).json(result.error.body);
        return;
      }
      await streamFileWithRange(
        req,
        res,
        result.diskPath!,
        result.targetFile!,
        req.query.download !== '1',
      );
    }),
  );

  app.get('/s/:token', (req, res) => {
    const page = renderPublicSharePage(String(req.params.token), req.query?.folderId, req);
    if (page.status !== 200) {
      res.status(page.status).send(page.html);
      return;
    }
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.send(page.html);
  });
}
