import { db } from '../db/database.ts';
import type { FileRow } from '../types.ts';

/** Hot-path prepared statements and queries for the `files` table. */
export class FilesRepository {
  private readonly getUserByIdStmt = db.prepare(
    'SELECT id, email, username, name, role, quota_bytes, created_at, updated_at FROM users WHERE id = ?',
  );
  private readonly getFileByIdUserStmt = db.prepare('SELECT * FROM files WHERE id = ? AND user_id = ?');
  private readonly getFileByIdAnyUserStmt = db.prepare('SELECT id, user_id FROM files WHERE id = ?');
  private readonly getFolderByIdUserStmt = db.prepare(
    'SELECT id, is_trashed FROM files WHERE id = ? AND user_id = ? AND is_folder = 1',
  );
  private readonly getActiveFolderByIdUserStmt = db.prepare(
    'SELECT id FROM files WHERE id = ? AND user_id = ? AND is_folder = 1 AND is_trashed = 0',
  );
  private readonly getShareByFileIdStmt = db.prepare(
    'SELECT id, token, expires_at, created_at FROM shares WHERE file_id = ? AND (expires_at IS NULL OR expires_at > ?)',
  );
  private readonly getQuotaStatsStmt = db.prepare(`
    SELECT
      COALESCE(SUM(CASE WHEN is_folder = 0 THEN size_bytes ELSE 0 END), 0) AS used_bytes,
      COALESCE(SUM(CASE WHEN is_folder = 0 THEN 1 ELSE 0 END), 0) AS file_count,
      COALESCE(SUM(CASE WHEN is_folder = 1 THEN 1 ELSE 0 END), 0) AS folder_count
    FROM files
    WHERE user_id = ?
  `);
  private readonly getChildrenIdsStmt = db.prepare('SELECT id FROM files WHERE parent_id = ? AND user_id = ?');
  private readonly deleteFileByIdUserStmt = db.prepare('DELETE FROM files WHERE id = ? AND user_id = ?');
  private readonly getParentIdStmt = db.prepare('SELECT parent_id FROM files WHERE id = ? AND user_id = ?');
  private readonly updateUserNameStmt = db.prepare('UPDATE users SET name = ?, updated_at = ? WHERE id = ?');
  private readonly listFilesForBreakdownStmt = db.prepare(`
    SELECT name, mime_type, size_bytes, is_trashed, is_spam
    FROM files
    WHERE user_id = ? AND is_folder = 0
  `);

  getUserById(userId: string): Record<string, any> | undefined {
    return this.getUserByIdStmt.get(userId) as Record<string, any> | undefined;
  }

  getByIdUser(id: string, userId: string): FileRow | undefined {
    return this.getFileByIdUserStmt.get(id, userId) as unknown as FileRow | undefined;
  }

  getByIdAnyUser(id: string): { id: string; user_id: string } | undefined {
    return this.getFileByIdAnyUserStmt.get(id) as unknown as { id: string; user_id: string } | undefined;
  }

  getFolderByIdUser(id: string, userId: string): { id: string; is_trashed: number } | undefined {
    return this.getFolderByIdUserStmt.get(id, userId) as unknown as
      | { id: string; is_trashed: number }
      | undefined;
  }

  getActiveFolderByIdUser(id: string, userId: string): { id: string } | undefined {
    return this.getActiveFolderByIdUserStmt.get(id, userId) as unknown as { id: string } | undefined;
  }

  getShareByFileId(
    fileId: string,
    now: number,
  ): { id: string; token: string; expires_at: number | null; created_at: number } | undefined {
    return this.getShareByFileIdStmt.get(fileId, now) as unknown as
      | { id: string; token: string; expires_at: number | null; created_at: number }
      | undefined;
  }

  getQuotaStats(userId: string): { used_bytes: number; file_count: number; folder_count: number } {
    return this.getQuotaStatsStmt.get(userId) as unknown as {
      used_bytes: number;
      file_count: number;
      folder_count: number;
    };
  }

  getChildrenIds(parentId: string, userId: string): Array<{ id: string }> {
    return this.getChildrenIdsStmt.all(parentId, userId) as unknown as Array<{ id: string }>;
  }

  deleteByIdUser(id: string, userId: string): void {
    this.deleteFileByIdUserStmt.run(id, userId);
  }

  getParentId(id: string, userId: string): { parent_id: string | null } | undefined {
    return this.getParentIdStmt.get(id, userId) as unknown as { parent_id: string | null } | undefined;
  }

  updateUserName(userId: string, name: string, now: number): void {
    this.updateUserNameStmt.run(name, now, userId);
  }

  listFilesForBreakdown(userId: string): Array<{
    name: string;
    mime_type: string;
    size_bytes: number;
    is_trashed: number;
    is_spam: number;
  }> {
    return this.listFilesForBreakdownStmt.all(userId) as unknown as Array<{
      name: string;
      mime_type: string;
      size_bytes: number;
      is_trashed: number;
      is_spam: number;
    }>;
  }
}

export const filesRepo = new FilesRepository();
