import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadEnvFiles, parseBaseEnv } from './shared/index.ts';
import { DEFAULT_HOST, DEFAULT_PORT } from './constants.ts';

const moduleDir = path.dirname(fileURLToPath(import.meta.url));
export const serverRoot = path.resolve(moduleDir, '..');

export interface AppConfig {
  port: number;
  host: string;
  dataDir: string;
  dbPath: string;
  storageRoot: string;
  dbDir: string;
  tempUploadDir: string;
  variantCacheDir: string;
  defaultQuotaBytes: number;
  autoPurgeDays: number;
  adminPasscode: string;
  publicUrl: string;
  jwtSecret: string;
  tokenTtlDays: number;
  allowRegistration: boolean;
}

function intEnv(raw: string | undefined, fallback: number): number {
  const parsed = Number.parseInt(String(raw ?? ''), 10);
  return Number.isFinite(parsed) ? parsed : fallback;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): AppConfig {
  // Support running from the repo root, server/ directly, or inside Docker (/app).
  loadEnvFiles([path.join(serverRoot, '.env'), path.join(process.cwd(), '.env')]);
  const base = parseBaseEnv(env);
  const dataDir = path.resolve(env.DATA_DIR || path.join(process.cwd(), 'data'));
  const dbPath = env.DB_PATH ? path.resolve(env.DB_PATH) : path.join(dataDir, 'db', 'pocketdrive.sqlite');
  return {
    port: base.port ?? DEFAULT_PORT,
    host: base.host || DEFAULT_HOST,
    dataDir,
    dbPath,
    storageRoot: path.join(dataDir, 'storage'),
    dbDir: path.join(dataDir, 'db'),
    tempUploadDir: path.join(dataDir, 'tmp'),
    variantCacheDir: path.join(dataDir, 'variant-cache'),
    defaultQuotaBytes: intEnv(env.DEFAULT_QUOTA_BYTES, 10 * 1024 * 1024 * 1024),
    autoPurgeDays: intEnv(env.AUTO_PURGE_DAYS, 30),
    adminPasscode: (env.ADMIN_PASSCODE || '').trim(),
    publicUrl: (env.PUBLIC_URL || '').trim().replace(/\/+$/, ''),
    jwtSecret: base.jwtSecret,
    tokenTtlDays: base.tokenTtlDays,
    allowRegistration: base.allowRegistration,
  };
}

export const config: AppConfig = loadConfig();
