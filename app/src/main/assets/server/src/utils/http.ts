import zlib from 'node:zlib';
import type { Request, Response } from 'express';
import { config } from '../config.ts';

export function getBaseUrl(req: Request): string {
  if (config.publicUrl) return config.publicUrl;
  const proto = (req.headers['x-forwarded-proto'] as string) || req.protocol || 'http';
  const host = (req.headers['x-forwarded-host'] as string) || req.headers.host || `localhost:${config.port}`;
  return `${proto}://${host}`;
}

/** Lightweight built-in gzip response helper for JSON/text/HTML payloads. */
export function sendCompressedJson(req: Request, res: Response, statusCode: number, payload: unknown): void {
  const json = JSON.stringify(payload);
  res.status(statusCode);
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  const accept = String(req.headers['accept-encoding'] || '');
  if (json.length > 1024 && accept.includes('gzip')) {
    zlib.gzip(json, (err, compressed) => {
      if (res.writableEnded) return;
      if (err) {
        res.send(json);
        return;
      }
      res.setHeader('Content-Encoding', 'gzip');
      res.setHeader('Vary', 'Accept-Encoding');
      res.send(compressed);
    });
  } else {
    res.send(json);
  }
}
