import { db } from '../db/database.ts';
import type { PairCodeRow, ShareRow, UploadSessionRow } from '../types.ts';

export class SharesRepository {
  private readonly getByTokenStmt = db.prepare('SELECT * FROM shares WHERE token = ?');

  getByToken(token: string): ShareRow | undefined {
    return this.getByTokenStmt.get(token) as unknown as ShareRow | undefined;
  }

  getByFileAndUser(fileId: string, userId: string): ShareRow | undefined {
    return db.get<ShareRow>('SELECT * FROM shares WHERE file_id = ? AND user_id = ?', [fileId, userId]);
  }

  deleteById(id: string): void {
    db.run('DELETE FROM shares WHERE id = ?', [id]);
  }

  deleteByFileOrId(userId: string, fileIdOrId: string): void {
    db.run('DELETE FROM shares WHERE (file_id = ? OR id = ?) AND user_id = ?', [
      fileIdOrId,
      fileIdOrId,
      userId,
    ]);
  }

  insert(share: ShareRow): void {
    db.run(
      `INSERT INTO shares (id, user_id, file_id, token, expires_at, password_hash, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)`,
      [
        share.id,
        share.user_id,
        share.file_id,
        share.token,
        share.expires_at,
        share.password_hash ?? null,
        share.created_at,
      ],
    );
  }

  updateExpiresAt(id: string, expiresAt: number | null): void {
    db.run('UPDATE shares SET expires_at = ? WHERE id = ?', [expiresAt, id]);
  }

  updatePasswordHash(id: string, passwordHash: string | null): void {
    db.run('UPDATE shares SET password_hash = ? WHERE id = ?', [passwordHash, id]);
  }

  listActiveByUser(userId: string, now: number): Array<Record<string, any>> {
    return db.all(
      `SELECT s.*, f.name AS file_name, f.mime_type, f.is_folder, f.size_bytes
       FROM shares s
       JOIN files f ON f.id = s.file_id
       WHERE s.user_id = ? AND f.is_trashed = 0 AND (s.expires_at IS NULL OR s.expires_at > ?)
       ORDER BY s.created_at DESC`,
      [userId, now],
    );
  }
}

export const sharesRepo = new SharesRepository();

export class PairCodesRepository {
  deleteExpired(now: number): void {
    db.run('DELETE FROM pair_codes WHERE expires_at < ?', [now]);
  }

  insert(code: string, userId: string, expiresAt: number): void {
    db.run('INSERT INTO pair_codes (code, user_id, expires_at) VALUES (?, ?, ?)', [
      code,
      userId,
      expiresAt,
    ]);
  }

  /** Atomically consumes a pair code; returns it only when it existed and was unexpired. */
  redeem(code: string, now: number): PairCodeRow | null {
    return db.transaction(() => {
      const record = db.get<PairCodeRow>('SELECT * FROM pair_codes WHERE code = ?', [code]);
      if (!record) return null;
      db.run('DELETE FROM pair_codes WHERE code = ?', [code]);
      return record.expires_at >= now ? record : null;
    });
  }
}

export const pairCodesRepo = new PairCodesRepository();

export class UploadsRepository {
  create(session: UploadSessionRow): void {
    db.run(
      `INSERT INTO upload_sessions (id, user_id, file_id, parent_id, name, mime_type, total_bytes, received_bytes, temp_path, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?)`,
      [
        session.id,
        session.user_id,
        session.file_id,
        session.parent_id,
        session.name,
        session.mime_type,
        session.total_bytes,
        session.temp_path,
        session.created_at,
      ],
    );
  }

  getByIdAndUser(uploadId: string, userId: string): UploadSessionRow | undefined {
    return db.get<UploadSessionRow>('SELECT * FROM upload_sessions WHERE id = ? AND user_id = ?', [
      uploadId,
      userId,
    ]);
  }

  appendBytes(uploadId: string, length: number): void {
    db.run('UPDATE upload_sessions SET received_bytes = received_bytes + ? WHERE id = ?', [length, uploadId]);
  }

  getReceivedBytes(uploadId: string): number {
    const row = db.get<{ received_bytes: number }>(
      'SELECT received_bytes FROM upload_sessions WHERE id = ?',
      [uploadId],
    );
    return Number(row?.received_bytes ?? 0);
  }

  /** Atomically claims (selects + deletes) an upload session so only one completion wins. */
  claim(uploadId: string, userId: string): UploadSessionRow | null {
    return db.transaction(() => {
      const session = db.get<UploadSessionRow>(
        'SELECT * FROM upload_sessions WHERE id = ? AND user_id = ?',
        [uploadId, userId],
      );
      if (!session) return null;
      db.run('DELETE FROM upload_sessions WHERE id = ?', [session.id]);
      return session;
    });
  }

  listStale(cutoff: number): Array<{ id: string; temp_path: string }> {
    return db.all<{ id: string; temp_path: string }>(
      'SELECT id, temp_path FROM upload_sessions WHERE created_at < ?',
      [cutoff],
    );
  }

  deleteById(id: string): void {
    db.run('DELETE FROM upload_sessions WHERE id = ?', [id]);
  }
}

export const uploadsRepo = new UploadsRepository();
