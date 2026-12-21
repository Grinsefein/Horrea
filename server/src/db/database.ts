import fs from 'node:fs';
import { openSqliteDatabase, type SqliteDatabase } from '../shared/index.ts';
import { config } from '../config.ts';
import { initializeSchema } from './migrations.ts';

for (const dir of [config.storageRoot, config.dbDir, config.tempUploadDir, config.variantCacheDir]) {
  fs.mkdirSync(dir, { recursive: true });
}

export const db: SqliteDatabase = openSqliteDatabase(config.dbPath);
db.exec('PRAGMA temp_store = MEMORY; PRAGMA cache_size = -16000;');
initializeSchema(db, config);
