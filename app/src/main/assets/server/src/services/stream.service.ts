import fs from 'node:fs';
import fsp from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';
import type { Request, Response } from 'express';
import { config } from '../config.ts';
import type { FileRow } from '../types.ts';

// Optional sharp loader for true wire-level image resizing on ARM64 / x64 Linux.
let _sharpLoadAttempted = false;
let _sharpLib: any = null;
async function getSharpIfAvailable(): Promise<any> {
  if (_sharpLoadAttempted) return _sharpLib;
  _sharpLoadAttempted = true;
  try {
    const mod: any = await import('sharp');
    _sharpLib = mod.default || mod;
  } catch {
    _sharpLib = null;
  }
  return _sharpLib;
}

interface RequestedQuality {
  quality: string;
  maxDim: number | null;
}

export function parseRequestedQuality(req: Request): RequestedQuality {
  const raw = String(req.query?.quality || 'original').toLowerCase().trim();
  const quality = raw === 'high' || raw === 'medium' || raw === 'low' ? raw : 'original';
  const maxDimRaw = Number.parseInt(String(req.query?.maxDim || ''), 10);
  const maxDim = Number.isFinite(maxDimRaw) && maxDimRaw > 0 ? Math.min(maxDimRaw, 8192) : null;
  return { quality, maxDim };
}

function isResizableImageMime(mimeType: unknown): boolean {
  const m = String(mimeType || '').toLowerCase();
  return m === 'image/jpeg' || m === 'image/jpg' || m === 'image/png' || m === 'image/webp';
}

function qualityDefaults(quality: string): { maxDim: number | null; jpegQuality: number } {
  if (quality === 'low') return { maxDim: 800, jpegQuality: 62 };
  if (quality === 'medium') return { maxDim: 1280, jpegQuality: 74 };
  if (quality === 'high') return { maxDim: 2048, jpegQuality: 86 };
  return { maxDim: null, jpegQuality: 100 };
}

async function resolveAdaptiveVariantPath(
  diskPath: string,
  item: FileRow,
  quality: string,
  maxDim: number | null,
): Promise<{ streamPath: string; contentType: string; resized: boolean; cacheStatus: string }> {
  if (quality === 'original' || !isResizableImageMime(item.mime_type)) {
    return {
      streamPath: diskPath,
      contentType: item.mime_type || 'application/octet-stream',
      resized: false,
      cacheStatus: 'bypass',
    };
  }
  const sharp = await getSharpIfAvailable();
  if (!sharp) {
    return {
      streamPath: diskPath,
      contentType: item.mime_type || 'application/octet-stream',
      resized: false,
      cacheStatus: 'unavailable',
    };
  }
  const preset = qualityDefaults(quality);
  const targetDim = maxDim || preset.maxDim || 1280;
  const userCacheDir = path.join(config.variantCacheDir, item.user_id);
  await fsp.mkdir(userCacheDir, { recursive: true });
  const cacheFile = path.join(userCacheDir, `${item.id}_${quality}_${targetDim}_v${item.version}.jpg`);
  try {
    await fsp.access(cacheFile);
    return { streamPath: cacheFile, contentType: 'image/jpeg', resized: true, cacheStatus: 'hit' };
  } catch {
    // Cache miss — generate resized JPEG variant atomically
  }
  const tempFile = `${cacheFile}.${crypto.randomUUID().slice(0, 8)}.tmp`;
  try {
    await sharp(diskPath)
      .rotate()
      .resize({ width: targetDim, height: targetDim, fit: 'inside', withoutEnlargement: true })
      .jpeg({ quality: preset.jpegQuality, mozjpeg: true })
      .toFile(tempFile);
    await fsp.rename(tempFile, cacheFile);
    return { streamPath: cacheFile, contentType: 'image/jpeg', resized: true, cacheStatus: 'miss' };
  } catch {
    await fsp.unlink(tempFile).catch(() => {});
    return {
      streamPath: diskPath,
      contentType: item.mime_type || 'application/octet-stream',
      resized: false,
      cacheStatus: 'error',
    };
  }
}

export async function streamFileWithRange(
  req: Request,
  res: Response,
  diskPath: string,
  item: FileRow,
  inline = true,
): Promise<void> {
  const { quality, maxDim } = parseRequestedQuality(req);
  const variant = await resolveAdaptiveVariantPath(diskPath, item, quality, maxDim);
  const activePath = variant.streamPath;
  const stat = await fsp.stat(activePath);
  const fileSize = stat.size;
  const qualityTag = maxDim ? `${quality}-${maxDim}` : quality;
  const etag = `W/"${item.id}-v${item.version}-${fileSize}-${qualityTag}"`;

  res.setHeader('ETag', etag);
  res.setHeader('Cache-Control', 'private, max-age=300');
  res.setHeader('X-PocketDrive-Quality', quality);
  res.setHeader('X-PocketDrive-Resized', String(variant.resized));
  res.setHeader('X-PocketDrive-Variant-Cache', variant.cacheStatus);
  if (maxDim) {
    res.setHeader('X-PocketDrive-Requested-MaxDim', String(maxDim));
  }
  if (req.headers['if-none-match'] === etag && !req.headers.range) {
    res.status(304).end();
    return;
  }

  const range = req.headers.range;
  res.setHeader('Accept-Ranges', 'bytes');
  res.setHeader('Content-Type', variant.contentType);
  res.setHeader('X-Content-Type-Options', 'nosniff');
  const disposition = inline ? 'inline' : 'attachment';
  const asciiName = item.name.replace(/[^\x20-\x7E]/g, '_').replace(/["\\]/g, '_');
  res.setHeader(
    'Content-Disposition',
    `${disposition}; filename="${asciiName}"; filename*=UTF-8''${encodeURIComponent(item.name)}`,
  );

  if (range) {
    if (fileSize === 0) {
      res.status(416).setHeader('Content-Range', 'bytes */0').end();
      return;
    }
    const match = /^bytes=(\d*)-(\d*)$/.exec(String(range).trim());
    if (!match || (match[1] === '' && match[2] === '')) {
      res.status(416).setHeader('Content-Range', `bytes */${fileSize}`).end();
      return;
    }
    let start: number;
    let end: number;
    if (match[1] === '') {
      // Suffix byte range: bytes=-N
      const suffix = Number.parseInt(match[2], 10);
      if (!Number.isFinite(suffix) || suffix <= 0) {
        res.status(416).setHeader('Content-Range', `bytes */${fileSize}`).end();
        return;
      }
      start = Math.max(0, fileSize - suffix);
      end = fileSize - 1;
    } else {
      start = Number.parseInt(match[1], 10);
      end = match[2] !== '' ? Math.min(Number.parseInt(match[2], 10), fileSize - 1) : fileSize - 1;
    }
    if (!Number.isFinite(start) || !Number.isFinite(end) || start < 0 || start >= fileSize || start > end) {
      res.status(416).setHeader('Content-Range', `bytes */${fileSize}`).end();
      return;
    }
    const chunkSize = end - start + 1;
    res.status(206);
    res.setHeader('Content-Range', `bytes ${start}-${end}/${fileSize}`);
    res.setHeader('Content-Length', chunkSize);
    const readStream = fs.createReadStream(activePath, { start, end, highWaterMark: 128 * 1024 });
    readStream.on('error', () => {
      if (!res.headersSent) res.status(500).end();
      else res.destroy();
    });
    res.on('close', () => readStream.destroy());
    readStream.pipe(res);
  } else {
    res.setHeader('Content-Length', fileSize);
    const readStream = fs.createReadStream(activePath, { highWaterMark: 128 * 1024 });
    readStream.on('error', () => {
      if (!res.headersSent) res.status(500).end();
      else res.destroy();
    });
    res.on('close', () => readStream.destroy());
    readStream.pipe(res);
  }
}
