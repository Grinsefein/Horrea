import crypto from 'node:crypto';
import QRCode from 'qrcode';
import type { Express, RequestHandler } from 'express';
import { ERROR_CODES, HttpError } from '../shared/index.ts';
import { authService, deriveUsernameFromEmail } from '../services/auth.ts';
import { pairCodesRepo } from '../repositories/shares.repository.ts';
import { getBaseUrl } from '../utils/http.ts';

/**
 * Legacy Horrea `/api/auth/*` endpoints backed by the shared AuthService.
 * The canonical `/api/v1/auth/*` router is mounted separately in app.ts.
 */
export function registerLegacyAuthRoutes(app: Express, requireAuth: RequestHandler): void {
  app.get('/api/auth/status', (_req, res) => {
    res.json(authService.status());
  });

  app.post('/api/auth/register', async (req, res, next) => {
    try {
      const body = (req.body ?? {}) as Record<string, any>;
      const email = typeof body.email === 'string' && body.email.trim() ? body.email : undefined;
      let username = typeof body.username === 'string' && body.username.trim() ? body.username : undefined;
      if (!username && email) {
        username = deriveUsernameFromEmail(email);
      }
      const displayName =
        typeof body.displayName === 'string' && body.displayName.trim()
          ? body.displayName
          : typeof body.name === 'string' && body.name.trim()
            ? body.name
            : undefined;
      const result = await authService.register({
        email,
        username,
        password: typeof body.password === 'string' ? body.password : '',
        name: displayName,
        adminPasscode: typeof body.adminPasscode === 'string' ? body.adminPasscode : undefined,
      });
      res.status(201).json(result);
    } catch (err) {
      next(err);
    }
  });

  app.post('/api/auth/login', async (req, res, next) => {
    try {
      const body = (req.body ?? {}) as Record<string, any>;
      const identifier = body.identifier || body.username || body.email || '';
      const result = await authService.login({
        identifier: String(identifier),
        password: typeof body.password === 'string' ? body.password : '',
      });
      res.json(result);
    } catch (err) {
      if (err instanceof HttpError && err.code === ERROR_CODES.INVALID_CREDENTIALS) {
        res.status(401).json({ error: 'Invalid username or password.' });
        return;
      }
      next(err);
    }
  });

  app.post('/api/auth/pair-token', requireAuth, async (req, res, next) => {
    try {
      pairCodesRepo.deleteExpired(Date.now());
      const code = crypto.randomBytes(20).toString('base64url');
      const expiresAt = Date.now() + 5 * 60 * 1000;
      pairCodesRepo.insert(code, req.user!.id, expiresAt);

      const payload = JSON.stringify({
        type: 'pocketdrive_pair',
        url: getBaseUrl(req),
        pairCode: code,
      });
      const qrDataUrl = await QRCode.toDataURL(payload, { margin: 2, width: 260 });
      res.json({ pairCode: code, expiresAt, payload, qrDataUrl });
    } catch (err) {
      next(err);
    }
  });

  app.post('/api/auth/pair-exchange', async (req, res, next) => {
    try {
      const body = (req.body ?? {}) as Record<string, any>;
      const pairCode = String(body.pairCode || '').trim();
      if (!pairCode) {
        res.status(401).json({ error: 'Pairing code expired or invalid.' });
        return;
      }
      const redeemed = pairCodesRepo.redeem(pairCode, Date.now());
      if (!redeemed) {
        res.status(401).json({ error: 'Pairing code expired or invalid.' });
        return;
      }
      try {
        const result = await authService.issueTokenForUser(redeemed.user_id);
        res.json(result);
      } catch (err) {
        if (err instanceof HttpError && err.status === 404) {
          res.status(404).json({ error: 'User not found.' });
          return;
        }
        throw err;
      }
    } catch (err) {
      next(err);
    }
  });

  app.post('/api/auth/logout', (_req, res) => {
    res.status(204).end();
  });
}
