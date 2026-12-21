import { ensureAuthTables, type SqliteDatabase } from '../shared/index.ts';
import type { AppConfig } from '../config.ts';

const CANONICAL_USERS_WITH_QUOTA_SQL = `
  CREATE TABLE users_migrated (
    id TEXT PRIMARY KEY,
    email TEXT,
    username TEXT,
    name TEXT NOT NULL,
    password_hash TEXT,
    role TEXT NOT NULL DEFAULT 'user',
    quota_bytes INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
  );
`;

/**
 * Rebuilds the legacy Horrea `users` table (display_name, no email/updated_at)
 * into the canonical shape while preserving `quota_bytes` and all rows.
 * Foreign keys are temporarily disabled so dropping the old table does not
 * cascade-delete files owned by existing users.
 */
function migrateLegacyUsersTable(db: SqliteDatabase, defaultQuotaBytes: number): void {
  if (!db.tableExists('users')) return;
  const cols = new Set(db.tableColumns('users'));
  if (!cols.has('display_name') && cols.has('name')) return;

  db.exec('PRAGMA foreign_keys = OFF;');
  try {
    db.exec('BEGIN IMMEDIATE');
    db.exec(CANONICAL_USERS_WITH_QUOTA_SQL);
    const nameExpr = cols.has('name') ? 'name' : cols.has('display_name') ? 'display_name' : "'User'";
    const emailExpr = cols.has('email') ? 'email' : 'NULL';
    const usernameExpr = cols.has('username') ? 'username' : 'NULL';
    const passwordExpr = cols.has('password_hash') ? 'password_hash' : 'NULL';
    const roleExpr = cols.has('role') ? "COALESCE(role, 'user')" : "'user'";
    const quotaExpr = cols.has('quota_bytes') ? 'COALESCE(quota_bytes, 0)' : String(defaultQuotaBytes);
    const createdAtExpr = cols.has('created_at') ? 'created_at' : '0';
    const updatedAtExpr = cols.has('updated_at') ? 'updated_at' : createdAtExpr;
    db.exec(`
      INSERT INTO users_migrated (id, email, username, name, password_hash, role, quota_bytes, created_at, updated_at)
      SELECT id, ${emailExpr}, ${usernameExpr}, ${nameExpr}, ${passwordExpr}, ${roleExpr}, ${quotaExpr}, ${createdAtExpr}, ${updatedAtExpr}
      FROM users
    `);
    db.exec('DROP TABLE users');
    db.exec('ALTER TABLE users_migrated RENAME TO users');
    db.exec('COMMIT');
  } catch (err) {
    try {
      db.exec('ROLLBACK');
    } catch {
      // ignore rollback failure
    }
    throw err;
  } finally {
    db.exec('PRAGMA foreign_keys = ON;');
  }
}

export function initializeSchema(db: SqliteDatabase, appConfig: AppConfig): void {
  migrateLegacyUsersTable(db, appConfig.defaultQuotaBytes);
  ensureAuthTables(db);

  const userColumns = new Set(db.tableColumns('users'));
  if (!userColumns.has('quota_bytes')) {
    db.exec(`ALTER TABLE users ADD COLUMN quota_bytes INTEGER NOT NULL DEFAULT ${Math.trunc(appConfig.defaultQuotaBytes)};`);
  }

  db.exec(`
    CREATE TABLE IF NOT EXISTS files (
      id TEXT PRIMARY KEY,
      user_id TEXT NOT NULL,
      parent_id TEXT,
      name TEXT NOT NULL,
      is_folder INTEGER NOT NULL DEFAULT 0,
      mime_type TEXT NOT NULL DEFAULT 'application/octet-stream',
      size_bytes INTEGER NOT NULL DEFAULT 0,
      storage_key TEXT,
      is_starred INTEGER NOT NULL DEFAULT 0,
      is_spam INTEGER NOT NULL DEFAULT 0,
      spam_at INTEGER,
      is_trashed INTEGER NOT NULL DEFAULT 0,
      trashed_at INTEGER,
      version INTEGER NOT NULL DEFAULT 1,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_files_user_parent ON files(user_id, parent_id, is_trashed);
    CREATE INDEX IF NOT EXISTS idx_files_user_updated ON files(user_id, updated_at DESC);
    CREATE INDEX IF NOT EXISTS idx_files_user_starred ON files(user_id, is_starred, is_trashed);

    CREATE TABLE IF NOT EXISTS shares (
      id TEXT PRIMARY KEY,
      user_id TEXT NOT NULL,
      file_id TEXT NOT NULL,
      token TEXT NOT NULL UNIQUE,
      expires_at INTEGER,
      created_at INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
      FOREIGN KEY (file_id) REFERENCES files(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_shares_file ON shares(file_id);

    CREATE TABLE IF NOT EXISTS pair_codes (
      code TEXT PRIMARY KEY,
      user_id TEXT NOT NULL,
      expires_at INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS upload_sessions (
      id TEXT PRIMARY KEY,
      user_id TEXT NOT NULL,
      file_id TEXT NOT NULL,
      parent_id TEXT,
      name TEXT NOT NULL,
      mime_type TEXT NOT NULL,
      total_bytes INTEGER NOT NULL,
      received_bytes INTEGER NOT NULL DEFAULT 0,
      temp_path TEXT NOT NULL,
      created_at INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS file_versions (
      id TEXT PRIMARY KEY,
      file_id TEXT NOT NULL,
      user_id TEXT NOT NULL,
      version INTEGER NOT NULL,
      storage_key TEXT NOT NULL,
      size_bytes INTEGER NOT NULL DEFAULT 0,
      mime_type TEXT NOT NULL DEFAULT 'application/octet-stream',
      created_at INTEGER NOT NULL,
      FOREIGN KEY (file_id) REFERENCES files(id) ON DELETE CASCADE,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_file_versions_file ON file_versions(file_id, version DESC);
  `);

  // Safe additive migrations for pre-existing databases.
  const fileColumns = new Set(db.tableColumns('files'));
  if (!fileColumns.has('is_spam')) {
    db.exec('ALTER TABLE files ADD COLUMN is_spam INTEGER NOT NULL DEFAULT 0;');
  }
  if (!fileColumns.has('spam_at')) {
    db.exec('ALTER TABLE files ADD COLUMN spam_at INTEGER;');
  }
  db.exec('CREATE INDEX IF NOT EXISTS idx_files_user_spam ON files(user_id, is_spam, is_trashed);');

  const shareColumns = new Set(db.tableColumns('shares'));
  if (!shareColumns.has('password_hash')) {
    db.exec('ALTER TABLE shares ADD COLUMN password_hash TEXT;');
  }
}
