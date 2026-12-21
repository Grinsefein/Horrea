import crypto from 'node:crypto';
import {
  AuthService,
  ERROR_CODES,
  HttpError,
  UserRepository,
  hashPassword,
  verifyPassword,
  signSessionTokenSync,
  verifySessionTokenSync,
} from '../shared/index.ts';
import { config } from '../config.ts';
import { db } from '../db/database.ts';

export const users = new UserRepository(db, { extraColumns: ['quota_bytes'] });

export const authService = new AuthService({
  users,
  secret: config.jwtSecret,
  allowRegistration: config.allowRegistration,
  tokenTtlDays: config.tokenTtlDays,
  hooks: {
    beforeRegister(ctx) {
      const adminCount = users.countAdmins();
      let role = 'user';
      if (adminCount === 0) {
        if (config.adminPasscode && (ctx.input.adminPasscode ?? '') !== config.adminPasscode) {
          throw new HttpError(
            403,
            ERROR_CODES.ADMIN_SETUP_REQUIRED,
            'Valid ADMIN_PASSCODE is required to claim the admin account.',
          );
        }
        role = 'admin';
      }
      return { role, extras: { quota_bytes: config.defaultQuotaBytes } };
    },
    formatUser(user) {
      // Legacy Horrea/Android clients expect displayName alongside canonical fields.
      return { displayName: user.name };
    },
    statusExtras() {
      const adminCount = users.countAdmins();
      return {
        needsAdminSetup: adminCount === 0 && config.adminPasscode.length === 0,
        passcodeConfigured: config.adminPasscode.length > 0,
      };
    },
  },
});

export function deriveUsernameFromEmail(email: string): string {
  const local = String(email || '').trim().toLowerCase().split('@')[0] ?? '';
  let cleaned = local.replace(/[^a-z0-9_.-]/g, '').slice(0, 32);
  if (cleaned.length < 3) {
    cleaned = `user_${crypto.createHash('sha1').update(String(email)).digest('hex').slice(0, 8)}`;
  }
  return cleaned;
}

/** Legacy sync token helpers (Horrea test/API compatibility). */
export function signSessionToken(user: Parameters<typeof signSessionTokenSync>[0]): string {
  return signSessionTokenSync(user, { secret: config.jwtSecret, ttlDays: config.tokenTtlDays });
}

export function verifySessionToken(token: string) {
  return verifySessionTokenSync(token, config.jwtSecret);
}

export { hashPassword, verifyPassword };
