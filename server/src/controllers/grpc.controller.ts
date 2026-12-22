import crypto from 'node:crypto';
import http2 from 'node:http2';
import type { Express, NextFunction, Request, Response } from 'express';
import { db } from '../db/database.ts';
import { verifySessionToken } from '../services/auth.ts';
import {
  GRPC_CONTENT_TYPE,
  GRPC_METHOD_PING,
  GRPC_METHOD_STATUS,
  GRPC_METHOD_SYNC_STREAM,
  GRPC_SERVICE_PREFIX,
  GRPC_WEB_CONTENT_TYPE,
  GrpcFrameDecoder,
  decodePingRequest,
  decodeSyncClientFrame,
  encodeGrpcFrame,
  encodeGrpcWebTrailersFrame,
  encodePingResponse,
  encodeStatusResponse,
  encodeSyncServerFrame,
  type FileDelta,
} from '../grpc/protocol.ts';

interface StreamPeer {
  streamId: string;
  userId: string;
  clientId: string;
  send: (payload: Buffer) => void;
  close: () => void;
}

interface SseListener {
  id: string;
  res: Response;
}

const activeStreams = new Map<string, StreamPeer>();
const sseListeners = new Map<string, SseListener>();

let grpcServer: http2.Http2Server | null = null;
let boundGrpcPort = Number.parseInt(process.env.GRPC_PORT || '50051', 10);
let totalFramesIn = 0;
let totalFramesOut = 0;
let totalSyncEvents = 0;
let latestCursor = 0;
let lastEventAtMs = 0;
let latencySumMs = 0;
let latencySamples = 0;
let broadcastDebounceTimer: NodeJS.Timeout | null = null;

function sanitizeDeltaName(name: unknown): string {
  const raw = String(name || 'Untitled').replace(/[\r\n\0/\\]/g, '_').trim();
  return !raw || raw === '.' || raw === '..' ? 'Untitled' : raw.slice(0, 200);
}

export function getGrpcStatusSnapshot() {
  const userIds = new Set<string>();
  for (const peer of activeStreams.values()) userIds.add(peer.userId);
  const now = Date.now();
  const isStreaming = activeStreams.size > 0;
  const recentlyActive = lastEventAtMs > 0 && now - lastEventAtMs < 5_000;
  const state = !grpcServer
    ? 'ready'
    : isStreaming
      ? recentlyActive
        ? 'streaming'
        : 'connected'
      : 'idle';

  return {
    enabled: true,
    state,
    grpcPort: boundGrpcPort,
    endpoint: `grpc://0.0.0.0:${boundGrpcPort}`,
    protocol: 'gRPC/HTTP2',
    transport: grpcServer ? 'h2c' : 'grpc-web-bridge',
    activeStreams: activeStreams.size,
    connectedClients: userIds.size,
    totalFramesIn,
    totalFramesOut,
    totalSyncEvents,
    latestCursor,
    lastEventAtMs,
    avgLatencyMs: latencySamples > 0 ? Math.round((latencySumMs / latencySamples) * 10) / 10 : 0,
    uptimeSec: Math.round(process.uptime()),
  };
}

function notifyDashboardListeners(immediate = false): void {
  const flush = () => {
    broadcastDebounceTimer = null;
    const payload = `event: grpc-status\ndata: ${JSON.stringify(getGrpcStatusSnapshot())}\n\n`;
    for (const [id, listener] of sseListeners.entries()) {
      try {
        if (!listener.res.writableEnded) listener.res.write(payload);
        else sseListeners.delete(id);
      } catch {
        sseListeners.delete(id);
      }
    }
  };
  if (immediate) {
    if (broadcastDebounceTimer) {
      clearTimeout(broadcastDebounceTimer);
      broadcastDebounceTimer = null;
    }
    flush();
    return;
  }
  if (!broadcastDebounceTimer) {
    broadcastDebounceTimer = setTimeout(flush, 80);
  }
}

function recordLatency(clientSentMs: number): void {
  if (clientSentMs > 0) {
    const rtt = Math.max(0, Date.now() - clientSentMs);
    if (rtt < 60_000) {
      latencySumMs += rtt;
      latencySamples += 1;
    }
  }
}

function nextCursor(ts = Date.now()): number {
  latestCursor = Math.max(latestCursor + 1, ts);
  lastEventAtMs = Date.now();
  return latestCursor;
}

function rowToDelta(row: Record<string, any>): FileDelta {
  return {
    id: String(row.id || ''),
    parentId: row.parent_id ? String(row.parent_id) : '',
    name: String(row.name || ''),
    isFolder: Number(row.is_folder) === 1,
    mimeType: String(row.mime_type || 'application/octet-stream'),
    sizeBytes: Math.max(0, Number(row.size_bytes) || 0),
    version: Number(row.version) || 1,
    isTrashed: Number(row.is_trashed) === 1,
    isStarred: Number(row.is_starred) === 1,
    updatedAtMs: Number(row.updated_at) || 0,
  };
}

export function broadcastGrpcDelta(userId: string, delta: FileDelta, excludeStreamId?: string): void {
  const cursor = nextCursor(delta.updatedAtMs || Date.now());
  totalSyncEvents += 1;
  const payload = encodeSyncServerFrame({
    serverCursor: cursor,
    sentAtMs: Date.now(),
    eventType: 'DELTA',
    activeStreams: activeStreams.size,
    delta,
    message: 'SYNC_BROADCAST',
  });
  for (const peer of activeStreams.values()) {
    if (peer.userId === userId && peer.streamId !== excludeStreamId) {
      try {
        peer.send(payload);
        totalFramesOut += 1;
      } catch {
        activeStreams.delete(peer.streamId);
      }
    }
  }
  notifyDashboardListeners();
}

function listDeltasSince(userId: string, sinceCursor: number): FileDelta[] {
  const rows = db.all<Record<string, any>>(
    `SELECT id, parent_id, name, is_folder, mime_type, size_bytes, version, is_trashed, is_starred, updated_at
     FROM files
     WHERE user_id = ? AND updated_at > ?
     ORDER BY updated_at ASC
     LIMIT 500`,
    [userId, Math.max(0, sinceCursor)],
  );
  return rows.map(rowToDelta);
}

function applyClientDelta(userId: string, eventType: string, delta: FileDelta): FileDelta {
  const now = Date.now();
  const id = delta.id || crypto.randomUUID();
  const existing = db.get<Record<string, any>>(
    'SELECT * FROM files WHERE id = ? AND user_id = ?',
    [id, userId],
  );
  const safeName = sanitizeDeltaName(delta.name || existing?.name || 'Untitled');
  const parentId = delta.parentId ? delta.parentId : null;

  if (eventType === 'DELETE') {
    if (existing) {
      db.run(
        `UPDATE files SET is_trashed = 1, trashed_at = COALESCE(trashed_at, ?), version = version + 1, updated_at = ?
         WHERE id = ? AND user_id = ?`,
        [now, now, id, userId],
      );
      const updated = db.get<Record<string, any>>('SELECT * FROM files WHERE id = ? AND user_id = ?', [id, userId]);
      return updated ? rowToDelta(updated) : { ...delta, id, isTrashed: true, updatedAtMs: now };
    }
    return { ...delta, id, isTrashed: true, updatedAtMs: now };
  }

  if (existing) {
    db.run(
      `UPDATE files
       SET name = ?, parent_id = ?, is_starred = ?, is_trashed = ?, version = version + 1, updated_at = ?
       WHERE id = ? AND user_id = ?`,
      [safeName, parentId, delta.isStarred ? 1 : 0, delta.isTrashed ? 1 : 0, now, id, userId],
    );
  } else {
    db.run(
      `INSERT INTO files (id, user_id, parent_id, name, is_folder, mime_type, size_bytes, storage_key, is_starred, is_trashed, version, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, 1, ?, ?)`,
      [
        id,
        userId,
        parentId,
        safeName,
        delta.isFolder ? 1 : 0,
        delta.mimeType || (delta.isFolder ? 'inode/directory' : 'application/octet-stream'),
        Math.max(0, delta.sizeBytes || 0),
        delta.isStarred ? 1 : 0,
        delta.isTrashed ? 1 : 0,
        now,
        now,
      ],
    );
  }
  const saved = db.get<Record<string, any>>('SELECT * FROM files WHERE id = ? AND user_id = ?', [id, userId]);
  return saved ? rowToDelta(saved) : { ...delta, id, name: safeName, updatedAtMs: now };
}

function verifyBearer(authHeader: string | string[] | undefined): string | null {
  const raw = Array.isArray(authHeader) ? authHeader[0] : String(authHeader || '');
  if (!raw.startsWith('Bearer ')) return null;
  const session = verifySessionToken(raw.slice(7).trim());
  return session?.sub || null;
}

function processClientFrame(
  userId: string,
  streamId: string,
  payload: Buffer,
  send: (out: Buffer) => void,
): void {
  const frame = decodeSyncClientFrame(payload);
  totalFramesIn += 1;
  recordLatency(frame.sentAtMs);
  const eventType = String(frame.eventType || 'HEARTBEAT').toUpperCase();

  if (eventType === 'HELLO') {
    const cursor = nextCursor();
    send(
      encodeSyncServerFrame({
        serverCursor: cursor,
        sentAtMs: Date.now(),
        eventType: 'WELCOME',
        activeStreams: activeStreams.size,
        message: 'gRPC bidirectional sync ready',
      }),
    );
    totalFramesOut += 1;
    const missed = listDeltasSince(userId, frame.sinceCursor);
    for (const delta of missed) {
      send(
        encodeSyncServerFrame({
          serverCursor: Math.max(cursor, delta.updatedAtMs),
          sentAtMs: Date.now(),
          eventType: 'DELTA',
          activeStreams: activeStreams.size,
          delta,
          message: 'REPLAY',
        }),
      );
      totalFramesOut += 1;
    }
    notifyDashboardListeners(true);
    return;
  }

  if (eventType === 'HEARTBEAT' || eventType === 'PING') {
    send(
      encodeSyncServerFrame({
        serverCursor: latestCursor || Date.now(),
        sentAtMs: Date.now(),
        eventType: eventType === 'PING' ? 'PONG' : 'HEARTBEAT',
        activeStreams: activeStreams.size,
        message: 'OK',
      }),
    );
    totalFramesOut += 1;
    lastEventAtMs = Date.now();
    notifyDashboardListeners();
    return;
  }

  if ((eventType === 'UPSERT' || eventType === 'DELETE') && frame.delta) {
    const saved = applyClientDelta(userId, eventType, frame.delta);
    const cursor = nextCursor(saved.updatedAtMs);
    totalSyncEvents += 1;
    send(
      encodeSyncServerFrame({
        serverCursor: cursor,
        sentAtMs: Date.now(),
        eventType: 'ACK',
        activeStreams: activeStreams.size,
        delta: saved,
        message: 'APPLIED',
      }),
    );
    totalFramesOut += 1;
    broadcastGrpcDelta(userId, saved, streamId);
  }
}

export function startGrpcServer(port = boundGrpcPort): Promise<http2.Http2Server> {
  if (grpcServer) return Promise.resolve(grpcServer);
  return new Promise((resolve, reject) => {
    const server = http2.createServer();
    server.on('stream', (stream, headers) => {
      const methodPath = String(headers[':path'] || '');
      const contentType = String(headers['content-type'] || '');
      const isGrpcWeb = contentType.includes('grpc-web');
      const replyContentType = isGrpcWeb ? GRPC_WEB_CONTENT_TYPE : GRPC_CONTENT_TYPE;

      let pendingTrailers: Record<string, string> = { 'grpc-status': '0' };
      if (!isGrpcWeb) {
        stream.on('wantTrailers', () => {
          if (!stream.closed && !stream.destroyed) {
            stream.sendTrailers(pendingTrailers);
          }
        });
      }

      const sendTrailers = (status: number, message = '') => {
        if (stream.closed || stream.destroyed) return;
        if (isGrpcWeb) {
          stream.write(encodeGrpcWebTrailersFrame(status, message));
          stream.end();
        } else {
          pendingTrailers = {
            'grpc-status': String(status),
            ...(message ? { 'grpc-message': encodeURIComponent(message) } : {}),
          };
          stream.end();
        }
      };

      if (methodPath === GRPC_METHOD_PING) {
        const decoder = new GrpcFrameDecoder();
        stream.respond({ ':status': 200, 'content-type': replyContentType }, isGrpcWeb ? undefined : { waitForTrailers: true });
        stream.on('data', (chunk: Buffer) => {
          for (const frame of decoder.push(chunk)) {
            totalFramesIn += 1;
            const req = decodePingRequest(frame.payload);
            recordLatency(req.clientSentMs);
            const resPayload = encodePingResponse({
              clientSentMs: req.clientSentMs,
              serverTimeMs: Date.now(),
              activeStreams: activeStreams.size,
              protocol: 'gRPC/HTTP2',
              latestCursor,
            });
            stream.write(encodeGrpcFrame(resPayload));
            totalFramesOut += 1;
          }
        });
        stream.on('end', () => sendTrailers(0));
        return;
      }

      if (methodPath === GRPC_METHOD_STATUS) {
        stream.respond({ ':status': 200, 'content-type': replyContentType }, isGrpcWeb ? undefined : { waitForTrailers: true });
        stream.on('data', () => {});
        stream.on('end', () => {
          const st = getGrpcStatusSnapshot();
          stream.write(
            encodeGrpcFrame(
              encodeStatusResponse({
                state: st.state,
                activeStreams: st.activeStreams,
                connectedClients: st.connectedClients,
                totalFramesIn: st.totalFramesIn,
                totalFramesOut: st.totalFramesOut,
                latestCursor: st.latestCursor,
                lastEventAtMs: st.lastEventAtMs,
                grpcPort: st.grpcPort,
                protocol: st.protocol,
                uptimeSec: st.uptimeSec,
              }),
            ),
          );
          totalFramesOut += 1;
          sendTrailers(0);
        });
        return;
      }

      if (methodPath === GRPC_METHOD_SYNC_STREAM) {
        const userId = verifyBearer(headers.authorization);
        if (!userId) {
          stream.respond({
            ':status': 200,
            'content-type': replyContentType,
            'grpc-status': '16',
            'grpc-message': 'Authentication%20required',
          });
          stream.end();
          return;
        }

        const streamId = crypto.randomUUID();
        const clientId = String(headers['x-client-id'] || streamId.slice(0, 8));
        const sendPayload = (payload: Buffer) => {
          if (!stream.closed && !stream.destroyed) {
            stream.write(encodeGrpcFrame(payload));
          }
        };

        stream.respond({
          ':status': 200,
          'content-type': replyContentType,
          'x-pocketdrive-protocol': 'grpc-h2-bidi',
        }, isGrpcWeb ? undefined : { waitForTrailers: true });

        activeStreams.set(streamId, {
          streamId,
          userId,
          clientId,
          send: sendPayload,
          close: () => {
            if (!stream.closed) stream.close();
          },
        });
        notifyDashboardListeners(true);

        const decoder = new GrpcFrameDecoder();
        stream.on('data', (chunk: Buffer) => {
          try {
            for (const frame of decoder.push(chunk)) {
              processClientFrame(userId, streamId, frame.payload, sendPayload);
            }
          } catch (err: any) {
            sendPayload(
              encodeSyncServerFrame({
                serverCursor: latestCursor,
                sentAtMs: Date.now(),
                eventType: 'ERROR',
                activeStreams: activeStreams.size,
                message: err?.message || 'Malformed gRPC frame',
              }),
            );
          }
        });

        const cleanup = () => {
          if (activeStreams.delete(streamId)) {
            notifyDashboardListeners(true);
          }
        };
        stream.on('close', cleanup);
        stream.on('error', cleanup);
        stream.on('end', () => sendTrailers(0));
        return;
      }

      stream.respond({
        ':status': 200,
        'content-type': replyContentType,
        'grpc-status': '12',
        'grpc-message': 'Method%20not%20implemented',
      });
      stream.end();
    });

    server.on('error', reject);
    server.listen(port, '0.0.0.0', () => {
      const addr = server.address();
      if (addr && typeof addr === 'object') boundGrpcPort = addr.port;
      grpcServer = server;
      notifyDashboardListeners(true);
      resolve(server);
    });
  });
}

export function stopGrpcServer(): Promise<void> {
  if (!grpcServer) return Promise.resolve();
  for (const peer of activeStreams.values()) {
    try {
      peer.close();
    } catch {}
  }
  activeStreams.clear();
  for (const listener of sseListeners.values()) {
    try {
      listener.res.end();
    } catch {}
  }
  sseListeners.clear();
  const srv = grpcServer;
  grpcServer = null;
  return new Promise((resolve) => srv.close(() => resolve()));
}

function readRawBody(req: Request): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    req.on('data', (c: Buffer) => chunks.push(c));
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

export function registerGrpcRoutes(app: Express): void {
  // Real-time JSON snapshot for dashboard header badge & Android clients
  app.get('/api/grpc/status', (_req, res) => {
    res.json(getGrpcStatusSnapshot());
  });

  // Server-Sent Events pushing real-time gRPC telemetry to the dashboard header badge
  app.get('/api/grpc/stream', (req, res) => {
    res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
    res.setHeader('Cache-Control', 'no-cache, no-transform');
    res.setHeader('Connection', 'keep-alive');
    res.setHeader('X-Accel-Buffering', 'no');
    if (typeof (res as any).flushHeaders === 'function') (res as any).flushHeaders();

    const id = crypto.randomUUID();
    sseListeners.set(id, { id, res });
    res.write(`event: grpc-status\ndata: ${JSON.stringify(getGrpcStatusSnapshot())}\n\n`);

    const keepAlive = setInterval(() => {
      if (res.writableEnded) {
        clearInterval(keepAlive);
        sseListeners.delete(id);
        return;
      }
      res.write(`: heartbeat ${Date.now()}\n\n`);
    }, 5_000);
    keepAlive.unref();

    req.on('close', () => {
      clearInterval(keepAlive);
      sseListeners.delete(id);
    });
  });

  // HTTP/1.1 gRPC-Web bridge so proxies without h2c can speak the exact same binary protobuf frames
  app.use((req: Request, res: Response, next: NextFunction) => {
    if (!req.path.startsWith(`${GRPC_SERVICE_PREFIX}/`)) return next();
    if (req.method !== 'POST') {
      res.status(405).send('gRPC endpoints require POST');
      return;
    }

    (async () => {
      const body = await readRawBody(req);
      const decoder = new GrpcFrameDecoder();
      const frames = decoder.push(body);
      res.setHeader('Content-Type', GRPC_WEB_CONTENT_TYPE);
      res.setHeader('X-PocketDrive-Protocol', 'grpc-web-bridge');

      if (req.path === GRPC_METHOD_PING) {
        const outChunks: Buffer[] = [];
        const pingReq = frames[0] ? decodePingRequest(frames[0].payload) : { clientSentMs: Date.now(), clientId: '' };
        totalFramesIn += Math.max(1, frames.length);
        recordLatency(pingReq.clientSentMs);
        outChunks.push(
          encodeGrpcFrame(
            encodePingResponse({
              clientSentMs: pingReq.clientSentMs,
              serverTimeMs: Date.now(),
              activeStreams: activeStreams.size,
              protocol: 'gRPC/HTTP2',
              latestCursor,
            }),
          ),
        );
        totalFramesOut += 1;
        outChunks.push(encodeGrpcWebTrailersFrame(0));
        res.status(200).send(Buffer.concat(outChunks));
        notifyDashboardListeners();
        return;
      }

      if (req.path === GRPC_METHOD_STATUS) {
        const st = getGrpcStatusSnapshot();
        const out = Buffer.concat([
          encodeGrpcFrame(
            encodeStatusResponse({
              state: st.state,
              activeStreams: st.activeStreams,
              connectedClients: st.connectedClients,
              totalFramesIn: st.totalFramesIn,
              totalFramesOut: st.totalFramesOut,
              latestCursor: st.latestCursor,
              lastEventAtMs: st.lastEventAtMs,
              grpcPort: st.grpcPort,
              protocol: st.protocol,
              uptimeSec: st.uptimeSec,
            }),
          ),
          encodeGrpcWebTrailersFrame(0),
        ]);
        totalFramesOut += 1;
        res.status(200).send(out);
        return;
      }

      if (req.path === GRPC_METHOD_SYNC_STREAM) {
        const userId = verifyBearer(req.headers.authorization);
        if (!userId) {
          res.status(200).send(encodeGrpcWebTrailersFrame(16, 'Authentication required'));
          return;
        }
        const outChunks: Buffer[] = [];
        const tempStreamId = `bridge-${crypto.randomUUID().slice(0, 8)}`;
        const send = (payload: Buffer) => {
          outChunks.push(encodeGrpcFrame(payload));
        };
        for (const frame of frames) {
          processClientFrame(userId, tempStreamId, frame.payload, send);
        }
        outChunks.push(encodeGrpcWebTrailersFrame(0));
        res.status(200).send(Buffer.concat(outChunks));
        return;
      }

      res.status(200).send(encodeGrpcWebTrailersFrame(12, 'Method not implemented'));
    })().catch((err) => {
      if (!res.headersSent) {
        res.status(200).send(encodeGrpcWebTrailersFrame(13, err?.message || 'Internal gRPC error'));
      }
    });
  });
}
