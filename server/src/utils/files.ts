export function sanitizeFileName(name: unknown): string {
  const raw = String(name || 'Untitled')
    .replace(/[\r\n\0/\\]/g, '_')
    .trim();
  if (!raw || raw === '.' || raw === '..') return 'Untitled';
  if (raw.length <= 200) return raw;
  const extIdx = raw.lastIndexOf('.');
  if (extIdx > 0 && raw.length - extIdx <= 16) {
    const ext = raw.slice(extIdx);
    return raw.slice(0, 200 - ext.length) + ext;
  }
  return raw.slice(0, 200);
}

export function escapeLikePattern(term: unknown): string {
  return String(term).replace(/[\\%_]/g, (ch) => `\\${ch}`);
}

export function escapeHtml(text: unknown): string {
  return String(text || '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}
