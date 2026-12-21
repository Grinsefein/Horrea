import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { app } from './src/app.ts';
import { db } from './src/db/database.ts';
import { startServer } from './src/main.ts';
import {
  hashPassword,
  signSessionToken,
  verifyPassword,
  verifySessionToken,
} from './src/services/auth.ts';
import {
  cleanupStaleTempAndCodes,
  getQuotaForUser,
  invalidateQuotaCache,
  isDescendantFolder,
  purgeExpiredTrashAndSpam,
  resolveUserStoragePath,
  runWithUploadLock,
  setFolderTreeSpamState,
  setFolderTreeTrashState,
} from './src/services/storage.service.ts';
import { escapeHtml, escapeLikePattern, sanitizeFileName } from './src/utils/files.ts';

export {
  app,
  db,
  sanitizeFileName,
  escapeLikePattern,
  escapeHtml,
  hashPassword,
  verifyPassword,
  signSessionToken,
  verifySessionToken,
  resolveUserStoragePath,
  isDescendantFolder,
  setFolderTreeTrashState,
  setFolderTreeSpamState,
  runWithUploadLock,
  cleanupStaleTempAndCodes,
  purgeExpiredTrashAndSpam,
  invalidateQuotaCache,
  getQuotaForUser,
};

const isMainEntry = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMainEntry) {
  startServer();
}
