// media.js — локальные изображения (фото рецептов, постеры фильмов).
// Хранятся в IndexedDB (хранилище media): Blob + MIME + размер + контрольная сумма.
// Медиа не удаляется, пока на него есть ссылки (проверка isUsed снаружи).
import * as db from './db.js';

const MAX_SIDE = 1600; // px, большая сторона после уменьшения
const JPEG_QUALITY = 0.85;

const urlCache = new Map(); // id → objectURL

/** SHA-256 содержимого, hex */
async function checksum(buf) {
  const h = await crypto.subtle.digest('SHA-256', buf);
  return [...new Uint8Array(h)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** Уменьшить слишком большое изображение (без ухудшения читаемости) */
async function downscale(file) {
  let bitmap;
  try {
    bitmap = await createImageBitmap(file);
  } catch {
    return { blob: file, width: 0, height: 0 }; // неизвестный формат — сохраняем как есть
  }
  const { width, height } = bitmap;
  const scale = Math.min(1, MAX_SIDE / Math.max(width, height));
  if (scale >= 1) { bitmap.close(); return { blob: file, width, height }; }
  const w = Math.round(width * scale), h = Math.round(height * scale);
  const canvas = document.createElement('canvas');
  canvas.width = w; canvas.height = h;
  canvas.getContext('2d').drawImage(bitmap, 0, 0, w, h);
  bitmap.close();
  const blob = await new Promise((res) => canvas.toBlob(res, 'image/jpeg', JPEG_QUALITY));
  return { blob: blob || file, width: w, height: h };
}

/**
 * Сохранить файл изображения в media. Возвращает запись { id, mime, size, width, height, checksum, createdAt }.
 * При ошибке бросает исключение — вызывающий показывает понятное сообщение.
 */
export async function saveImageFile(file) {
  const { blob, width, height } = await downscale(file);
  const buf = await blob.arrayBuffer();
  const rec = {
    id: db.uid(),
    blob,
    mime: blob.type || 'image/jpeg',
    size: buf.byteLength,
    width, height,
    checksum: await checksum(buf),
    createdAt: Date.now(),
  };
  await db.put('media', rec);
  return rec;
}

/** URL для показа изображения (objectURL, кэшируется). null, если записи нет. */
export async function mediaUrl(id) {
  if (!id) return null;
  if (urlCache.has(id)) return urlCache.get(id);
  const rec = await db.get('media', id).catch(() => null);
  if (!rec || !rec.blob) return null;
  const url = URL.createObjectURL(rec.blob);
  urlCache.set(id, url);
  return url;
}

/** Достать Blob изображения (для «Поделиться» и резервной копии) */
export async function getMediaBlob(id) {
  if (!id) return null;
  const rec = await db.get('media', id).catch(() => null);
  return rec && rec.blob ? rec.blob : null;
}

/** Удалить медиа, только если на него больше нет ссылок. Возвращает true, если удалено. */
export async function deleteMediaIfUnused(id, isUsed) {
  if (!id) return false;
  if (await isUsed(id)) return false;
  await db.del('media', id);
  if (urlCache.has(id)) { URL.revokeObjectURL(urlCache.get(id)); urlCache.delete(id); }
  return true;
}

/** Записи для резервной копии: метаданные + Base64 */
export async function exportMedia(ids) {
  const out = [];
  for (const id of ids) {
    const rec = await db.get('media', id).catch(() => null);
    if (!rec || !rec.blob) continue;
    const buf = await rec.blob.arrayBuffer();
    let bin = '';
    const bytes = new Uint8Array(buf);
    const CHUNK = 0x8000;
    for (let i = 0; i < bytes.length; i += CHUNK) bin += String.fromCharCode(...bytes.subarray(i, i + CHUNK));
    out.push({ id: rec.id, mime: rec.mime, size: rec.size, width: rec.width, height: rec.height, checksum: rec.checksum, createdAt: rec.createdAt, b64: btoa(bin) });
  }
  return out;
}

/** Восстановить медиа из резервной копии с проверкой контрольной суммы. Возвращает { ok, bad }. */
export async function importMedia(list) {
  let ok = 0, bad = 0;
  for (const m of list || []) {
    try {
      if (!m || typeof m.id !== 'string' || typeof m.b64 !== 'string') { bad++; continue; }
      const bin = atob(m.b64);
      const bytes = Uint8Array.from(bin, (c) => c.charCodeAt(0));
      if (m.checksum && (await checksum(bytes.buffer)) !== m.checksum) { bad++; continue; }
      const blob = new Blob([bytes], { type: m.mime || 'image/jpeg' });
      await db.put('media', { id: m.id, blob, mime: m.mime || 'image/jpeg', size: bytes.length, width: m.width || 0, height: m.height || 0, checksum: m.checksum || '', createdAt: m.createdAt || Date.now() });
      ok++;
    } catch { bad++; }
  }
  return { ok, bad };
}
