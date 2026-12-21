import crypto from 'node:crypto';
import multer from 'multer';
import { config } from '../config.ts';

export const upload = multer({
  storage: multer.diskStorage({
    destination: (_req, _file, cb) => cb(null, config.tempUploadDir),
    filename: (_req, _file, cb) => cb(null, `${crypto.randomUUID()}.part`),
  }),
  limits: {
    fileSize: 1024 * 1024 * 1024, // 1 GB per upload
  },
});
