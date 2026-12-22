/**
 * Zero-dependency canonical Protobuf v3 wire codec + gRPC 5-byte
 * Length-Prefixed-Message framing for pocketdrive.sync.v1.DriveSyncService.
 */

export const GRPC_SERVICE_PREFIX = '/pocketdrive.sync.v1.DriveSyncService';
export const GRPC_METHOD_SYNC_STREAM = `${GRPC_SERVICE_PREFIX}/SyncStream`;
export const GRPC_METHOD_PING = `${GRPC_SERVICE_PREFIX}/Ping`;
export const GRPC_METHOD_STATUS = `${GRPC_SERVICE_PREFIX}/GetSyncStatus`;
export const GRPC_CONTENT_TYPE = 'application/grpc+proto';
export const GRPC_WEB_CONTENT_TYPE = 'application/grpc-web+proto';

export function encodeVarint(value: number | bigint): Buffer {
  let n = BigInt.asUintN(64, BigInt(Math.trunc(Number(value))));
  const bytes: number[] = [];
  while (n >= 0x80n) {
    bytes.push(Number((n & 0x7fn) | 0x80n));
    n >>= 7n;
  }
  bytes.push(Number(n));
  return Buffer.from(bytes);
}

export function decodeVarint(buf: Buffer, offset: number): { value: bigint; offset: number } {
  let result = 0n;
  let shift = 0n;
  let pos = offset;
  while (pos < buf.length) {
    const byte = BigInt(buf[pos++]);
    result |= (byte & 0x7fn) << shift;
    if ((byte & 0x80n) === 0n) {
      return { value: result, offset: pos };
    }
    shift += 7n;
    if (shift >= 70n) {
      throw new Error('Malformed protobuf varint');
    }
  }
  throw new Error('Truncated protobuf varint');
}

function encodeTag(fieldNumber: number, wireType: number): Buffer {
  return encodeVarint((fieldNumber << 3) | wireType);
}

function encodeString(fieldNumber: number, value: unknown): Buffer {
  const str = String(value ?? '');
  if (!str) return Buffer.alloc(0);
  const data = Buffer.from(str, 'utf8');
  return Buffer.concat([encodeTag(fieldNumber, 2), encodeVarint(data.length), data]);
}

function encodeInt64(fieldNumber: number, value: unknown): Buffer {
  const num = Number(value || 0);
  if (!Number.isFinite(num) || num === 0) return Buffer.alloc(0);
  return Buffer.concat([encodeTag(fieldNumber, 0), encodeVarint(Math.trunc(num))]);
}

function encodeBool(fieldNumber: number, value: unknown): Buffer {
  if (!value) return Buffer.alloc(0);
  return Buffer.concat([encodeTag(fieldNumber, 0), encodeVarint(1)]);
}

function encodeMessage(fieldNumber: number, payload: Buffer): Buffer {
  if (payload.length === 0) return Buffer.alloc(0);
  return Buffer.concat([encodeTag(fieldNumber, 2), encodeVarint(payload.length), payload]);
}

function skipField(buf: Buffer, offset: number, wireType: number): number {
  if (wireType === 0) return decodeVarint(buf, offset).offset;
  if (wireType === 1) return offset + 8;
  if (wireType === 2) {
    const len = decodeVarint(buf, offset);
    return len.offset + Number(len.value);
  }
  if (wireType === 5) return offset + 4;
  throw new Error(`Unsupported protobuf wire type: ${wireType}`);
}

export interface FileDelta {
  id: string;
  parentId: string;
  name: string;
  isFolder: boolean;
  mimeType: string;
  sizeBytes: number;
  version: number;
  isTrashed: boolean;
  isStarred: boolean;
  updatedAtMs: number;
}

export interface SyncClientFrame {
  clientId: string;
  sinceCursor: number;
  sentAtMs: number;
  eventType: string;
  delta?: FileDelta | null;
}

export interface SyncServerFrame {
  serverCursor: number;
  sentAtMs: number;
  eventType: string;
  activeStreams: number;
  delta?: FileDelta | null;
  message: string;
}

export interface PingRequest {
  clientSentMs: number;
  clientId: string;
}

export interface PingResponse {
  clientSentMs: number;
  serverTimeMs: number;
  activeStreams: number;
  protocol: string;
  latestCursor: number;
}

export interface StatusResponse {
  state: string;
  activeStreams: number;
  connectedClients: number;
  totalFramesIn: number;
  totalFramesOut: number;
  latestCursor: number;
  lastEventAtMs: number;
  grpcPort: number;
  protocol: string;
  uptimeSec: number;
}

export function encodeFileDelta(delta?: Partial<FileDelta> | null): Buffer {
  if (!delta) return Buffer.alloc(0);
  return Buffer.concat([
    encodeString(1, delta.id),
    encodeString(2, delta.parentId),
    encodeString(3, delta.name),
    encodeBool(4, delta.isFolder),
    encodeString(5, delta.mimeType),
    encodeInt64(6, delta.sizeBytes),
    encodeInt64(7, delta.version),
    encodeBool(8, delta.isTrashed),
    encodeBool(9, delta.isStarred),
    encodeInt64(10, delta.updatedAtMs),
  ]);
}

export function decodeFileDelta(buf: Buffer): FileDelta {
  const out: FileDelta = {
    id: '',
    parentId: '',
    name: '',
    isFolder: false,
    mimeType: '',
    sizeBytes: 0,
    version: 0,
    isTrashed: false,
    isStarred: false,
    updatedAtMs: 0,
  };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    switch (fieldNumber) {
      case 1:
      case 2:
      case 3:
      case 5: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        const val = buf.subarray(len.offset, end).toString('utf8');
        pos = end;
        if (fieldNumber === 1) out.id = val;
        else if (fieldNumber === 2) out.parentId = val;
        else if (fieldNumber === 3) out.name = val;
        else out.mimeType = val;
        break;
      }
      case 4:
      case 6:
      case 7:
      case 8:
      case 9:
      case 10: {
        const v = decodeVarint(buf, pos);
        pos = v.offset;
        if (fieldNumber === 4) out.isFolder = v.value !== 0n;
        else if (fieldNumber === 6) out.sizeBytes = Number(v.value);
        else if (fieldNumber === 7) out.version = Number(v.value);
        else if (fieldNumber === 8) out.isTrashed = v.value !== 0n;
        else if (fieldNumber === 9) out.isStarred = v.value !== 0n;
        else out.updatedAtMs = Number(v.value);
        break;
      }
      default:
        pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

export function encodeSyncClientFrame(frame: Partial<SyncClientFrame>): Buffer {
  return Buffer.concat([
    encodeString(1, frame.clientId),
    encodeInt64(2, frame.sinceCursor),
    encodeInt64(3, frame.sentAtMs),
    encodeString(4, frame.eventType),
    frame.delta ? encodeMessage(5, encodeFileDelta(frame.delta)) : Buffer.alloc(0),
  ]);
}

export function decodeSyncClientFrame(buf: Buffer): SyncClientFrame {
  const out: SyncClientFrame = {
    clientId: '',
    sinceCursor: 0,
    sentAtMs: 0,
    eventType: '',
    delta: null,
  };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    switch (fieldNumber) {
      case 1:
      case 4: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        const val = buf.subarray(len.offset, end).toString('utf8');
        pos = end;
        if (fieldNumber === 1) out.clientId = val;
        else out.eventType = val;
        break;
      }
      case 2:
      case 3: {
        const v = decodeVarint(buf, pos);
        pos = v.offset;
        if (fieldNumber === 2) out.sinceCursor = Number(v.value);
        else out.sentAtMs = Number(v.value);
        break;
      }
      case 5: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        out.delta = decodeFileDelta(buf.subarray(len.offset, end));
        pos = end;
        break;
      }
      default:
        pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

export function encodeSyncServerFrame(frame: Partial<SyncServerFrame>): Buffer {
  return Buffer.concat([
    encodeInt64(1, frame.serverCursor),
    encodeInt64(2, frame.sentAtMs),
    encodeString(3, frame.eventType),
    encodeInt64(4, frame.activeStreams),
    frame.delta ? encodeMessage(5, encodeFileDelta(frame.delta)) : Buffer.alloc(0),
    encodeString(6, frame.message),
  ]);
}

export function decodeSyncServerFrame(buf: Buffer): SyncServerFrame {
  const out: SyncServerFrame = {
    serverCursor: 0,
    sentAtMs: 0,
    eventType: '',
    activeStreams: 0,
    delta: null,
    message: '',
  };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    switch (fieldNumber) {
      case 1:
      case 2:
      case 4: {
        const v = decodeVarint(buf, pos);
        pos = v.offset;
        if (fieldNumber === 1) out.serverCursor = Number(v.value);
        else if (fieldNumber === 2) out.sentAtMs = Number(v.value);
        else out.activeStreams = Number(v.value);
        break;
      }
      case 3:
      case 6: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        const val = buf.subarray(len.offset, end).toString('utf8');
        pos = end;
        if (fieldNumber === 3) out.eventType = val;
        else out.message = val;
        break;
      }
      case 5: {
        const len = decodeVarint(buf, pos);
        const end = len.offset + Number(len.value);
        out.delta = decodeFileDelta(buf.subarray(len.offset, end));
        pos = end;
        break;
      }
      default:
        pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

export function encodePingRequest(req: Partial<PingRequest>): Buffer {
  return Buffer.concat([
    encodeInt64(1, req.clientSentMs),
    encodeString(2, req.clientId),
  ]);
}

export function decodePingRequest(buf: Buffer): PingRequest {
  const out: PingRequest = { clientSentMs: 0, clientId: '' };
  let pos = 0;
  while (pos < buf.length) {
    const tag = decodeVarint(buf, pos);
    pos = tag.offset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    if (fieldNumber === 1) {
      const v = decodeVarint(buf, pos);
      pos = v.offset;
      out.clientSentMs = Number(v.value);
    } else if (fieldNumber === 2) {
      const len = decodeVarint(buf, pos);
      const end = len.offset + Number(len.value);
      out.clientId = buf.subarray(len.offset, end).toString('utf8');
      pos = end;
    } else {
      pos = skipField(buf, pos, wireType);
    }
  }
  return out;
}

export function encodePingResponse(res: Partial<PingResponse>): Buffer {
  return Buffer.concat([
    encodeInt64(1, res.clientSentMs),
    encodeInt64(2, res.serverTimeMs),
    encodeInt64(3, res.activeStreams),
    encodeString(4, res.protocol),
    encodeInt64(5, res.latestCursor),
  ]);
}

export function encodeStatusResponse(st: Partial<StatusResponse>): Buffer {
  return Buffer.concat([
    encodeString(1, st.state),
    encodeInt64(2, st.activeStreams),
    encodeInt64(3, st.connectedClients),
    encodeInt64(4, st.totalFramesIn),
    encodeInt64(5, st.totalFramesOut),
    encodeInt64(6, st.latestCursor),
    encodeInt64(7, st.lastEventAtMs),
    encodeInt64(8, st.grpcPort),
    encodeString(9, st.protocol),
    encodeInt64(10, st.uptimeSec),
  ]);
}

/** Wrap a serialized protobuf message in the standard 5-byte gRPC Length-Prefixed-Message frame. */
export function encodeGrpcFrame(payload: Buffer, flags = 0): Buffer {
  const header = Buffer.allocUnsafe(5);
  header.writeUInt8(flags & 0xff, 0);
  header.writeUInt32BE(payload.length, 1);
  return Buffer.concat([header, payload]);
}

/** Encode a gRPC-Web trailers frame (flags byte = 0x80). */
export function encodeGrpcWebTrailersFrame(grpcStatus = 0, grpcMessage = ''): Buffer {
  const lines = [`grpc-status: ${grpcStatus}`];
  if (grpcMessage) lines.push(`grpc-message: ${encodeURIComponent(grpcMessage)}`);
  const body = Buffer.from(lines.join('\r\n') + '\r\n', 'utf8');
  return encodeGrpcFrame(body, 0x80);
}

/** Stateful streaming decoder for 5-byte gRPC Length-Prefixed-Message frames. */
export class GrpcFrameDecoder {
  private buffer: Buffer = Buffer.alloc(0);

  push(chunk: Buffer): Array<{ flags: number; payload: Buffer }> {
    this.buffer = this.buffer.length === 0 ? Buffer.from(chunk) : Buffer.concat([this.buffer, chunk]);
    const frames: Array<{ flags: number; payload: Buffer }> = [];
    while (this.buffer.length >= 5) {
      const flags = this.buffer.readUInt8(0);
      const length = this.buffer.readUInt32BE(1);
      if (this.buffer.length < 5 + length) break;
      const payload = Buffer.from(this.buffer.subarray(5, 5 + length));
      this.buffer = this.buffer.subarray(5 + length);
      frames.push({ flags, payload });
    }
    return frames;
  }
}
