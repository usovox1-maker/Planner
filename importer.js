// importer.js — импорт рецептов и фильмов по ссылке.
// Только явное действие пользователя, только http/https, лимиты размера и времени.
// HTML разбирается без выполнения скриптов: JSON-LD → Open Graph/микроразметка → безопасные правила.
// После импорта всегда показывается форма проверки — ничего не сохраняется молча.
import { validateImportUrl, jsonLdBlocks, recipeFromJsonLd, movieFromJsonLd, openGraphTags, movieFromOpenGraph, sanitizeText } from './logic.js';
import { saveImageFile } from './media.js';

const TIMEOUT_MS = 15000;
const MAX_HTML_BYTES = 2_000_000;
const MAX_IMAGE_BYTES = 8_000_000;

const ERR = {
  'bad-url': 'Это не похоже на ссылку. Скопируйте адрес страницы из браузера.',
  offline: 'Нет интернета. Проверьте соединение и попробуйте снова.',
  timeout: 'Сайт долго не отвечает. Попробуйте позже или заполните вручную.',
  cors: 'Сайт не разрешает прямую загрузку из браузера. Заполните вручную — это займёт пару минут.',
  http: 'Сайт не отдал страницу (запретил доступ или её нет). Заполните вручную.',
  'not-html': 'По ссылке не страница с рецептом или фильмом. Проверьте адрес.',
  'too-big': 'Страница слишком большая. Заполните вручную.',
  'no-markup': 'Не нашла на странице рецепт или фильм. Проверьте данные и заполните вручную.',
  image: 'Картинку скачать не удалось — рецепт сохранится без неё.',
};

export function importErrorText(code) {
  return ERR[code] || 'Не удалось загрузить. Заполните вручную.';
}

function nativeHttp() {
  const C = window.Capacitor;
  return (C && C.isNativePlatform && C.isNativePlatform() && C.Plugins && C.Plugins.CapacitorHttp) || null;
}

async function fetchWithTimeout(url, opts = {}) {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), TIMEOUT_MS);
  try {
    return await fetch(url, { ...opts, signal: ctrl.signal, redirect: 'follow', credentials: 'omit' });
  } finally {
    clearTimeout(timer);
  }
}

/** Скачать HTML страницы с лимитами. Возвращает { html } или { code }. */
export async function fetchHtml(input) {
  const url = validateImportUrl(input);
  if (!url) return { code: 'bad-url' };
  const Http = nativeHttp();
  try {
    if (Http) {
      const res = await Http.request({ method: 'GET', url, params: {}, headers: { Accept: 'text/html' }, connectTimeout: TIMEOUT_MS, readTimeout: TIMEOUT_MS, responseType: 'text' });
      if (res.status >= 400) return { code: 'http' };
      const ct = String(res.headers?.['content-type'] || res.headers?.['Content-Type'] || '');
      if (ct && !/text\/html|application\/xhtml/i.test(ct)) return { code: 'not-html' };
      const html = String(res.data || '');
      if (!html) return { code: 'http' };
      if (html.length > MAX_HTML_BYTES) return { code: 'too-big' };
      return { html };
    }
    let res;
    try {
      res = await fetchWithTimeout(url, { headers: { Accept: 'text/html' } });
    } catch (e) {
      if (e && e.name === 'AbortError') return { code: 'timeout' };
      if (!navigator.onLine) return { code: 'offline' };
      return { code: 'cors' };
    }
    if (!res.ok) return { code: 'http' };
    const ct = res.headers.get('content-type') || '';
    if (ct && !/text\/html|application\/xhtml/i.test(ct)) return { code: 'not-html' };
    const len = Number(res.headers.get('content-length') || 0);
    if (len > MAX_HTML_BYTES) return { code: 'too-big' };
    let html;
    try {
      html = await res.text();
    } catch (e) {
      if (e && e.name === 'AbortError') return { code: 'timeout' };
      return { code: 'cors' };
    }
    if (html.length > MAX_HTML_BYTES) return { code: 'too-big' };
    return { html };
  } catch (e) {
    if (e && e.name === 'AbortError') return { code: 'timeout' };
    return { code: 'cors' };
  }
}

/** Скачать изображение и сохранить локально (уменьшение — в media). null при неудаче. */
export async function importImage(imageUrl) {
  const url = validateImportUrl(imageUrl);
  if (!url) return null;
  const Http = nativeHttp();
  try {
    let blob;
    if (Http) {
      const res = await Http.request({ method: 'GET', url, connectTimeout: TIMEOUT_MS, readTimeout: TIMEOUT_MS, responseType: 'blob' });
      if (res.status >= 400 || !res.data) return null;
      blob = res.data instanceof Blob ? res.data : new Blob([res.data], { type: 'image/jpeg' });
    } else {
      let res;
      try {
        res = await fetchWithTimeout(url);
      } catch { return null; }
      if (!res.ok) return null;
      const ct = res.headers.get('content-type') || '';
      if (ct && !ct.startsWith('image/')) return null;
      const len = Number(res.headers.get('content-length') || 0);
      if (len > MAX_IMAGE_BYTES) return null;
      blob = await res.blob();
    }
    if (!blob.type.startsWith('image/')) blob = new Blob([blob], { type: 'image/jpeg' });
    return await saveImageFile(blob);
  } catch { return null; }
}

/** Безопасный запасной разбор через DOMParser (скрипты не выполняются) */
function fallbackRecipe(doc, tags) {
  const title = sanitizeText(tags['og:title'] || doc.querySelector('h1')?.textContent || doc.title || '');
  if (!title) return null;
  const ingredients = [];
  const steps = [];
  const ingSel = ['[itemprop="recipeIngredient"]', '.ingredients li', '.ingredient-list li', '[class*="ingredient"] li'];
  for (const sel of ingSel) {
    const items = [...doc.querySelectorAll(sel)].map((n) => sanitizeText(n.textContent)).filter((s) => s && s.length < 200);
    if (items.length >= 2) { ingredients.push(...items); break; }
  }
  const stepSel = ['[itemprop="recipeInstructions"] li', '.instructions li', '.preparation li', '[class*="instruction"] li', '[class*="step"] li'];
  for (const sel of stepSel) {
    const items = [...doc.querySelectorAll(sel)].map((n) => sanitizeText(n.textContent)).filter((s) => s && s.length < 600);
    if (items.length >= 1) { steps.push(...items); break; }
  }
  if (!ingredients.length && !steps.length) return null;
  return {
    title,
    ingredients: ingredients.map((line) => {
      const m = line.match(/^(.*?)\s+[—–-]\s+(.+)$/);
      return m ? { name: m[1].trim(), originalAmount: m[2].trim() } : { name: line, originalAmount: '' };
    }),
    steps,
    imageUrl: tags['og:image'] || '',
  };
}

function fallbackMovie(doc, tags) {
  const title = sanitizeText(tags['og:title'] || doc.querySelector('h1')?.textContent || '');
  if (!title) return null;
  return {
    title,
    year: null,
    description: sanitizeText(tags['og:description'] || doc.querySelector('meta[name="description"]')?.content || ''),
    imageUrl: tags['og:image'] || '',
    genres: [],
  };
}

/**
 * Импорт рецепта по ссылке.
 * Возвращает { ok: true, data: { title, ingredients, steps, sourceUrl, imageMedia, imageError } } или { code }.
 */
export async function importRecipe(input) {
  const url = validateImportUrl(input);
  if (!url) return { code: 'bad-url' };
  const page = await fetchHtml(url);
  if (page.code) return page;
  let data = recipeFromJsonLd(jsonLdBlocks(page.html));
  if (!data) {
    const doc = new DOMParser().parseFromString(page.html, 'text/html');
    data = fallbackRecipe(doc, openGraphTags(page.html));
  }
  if (!data || !data.title || (!data.ingredients.length && !data.steps.length)) return { code: 'no-markup' };
  data.title = sanitizeText(data.title);
  data.ingredients = (data.ingredients || []).map((i) => ({ name: sanitizeText(i.name), originalAmount: sanitizeText(i.originalAmount) })).filter((i) => i.name);
  data.steps = (data.steps || []).map(sanitizeText).filter(Boolean);
  data.sourceUrl = url;
  data.imageMedia = data.imageUrl ? await importImage(data.imageUrl) : null;
  data.imageError = !!(data.imageUrl && !data.imageMedia);
  delete data.imageUrl;
  return { ok: true, data };
}

/** Импорт фильма по ссылке. Формат результата — как у importRecipe. */
export async function importMovie(input) {
  const url = validateImportUrl(input);
  if (!url) return { code: 'bad-url' };
  const page = await fetchHtml(url);
  if (page.code) return page;
  let data = movieFromJsonLd(jsonLdBlocks(page.html));
  if (!data) {
    const tags = openGraphTags(page.html);
    data = movieFromOpenGraph(tags) || fallbackMovie(new DOMParser().parseFromString(page.html, 'text/html'), tags);
  }
  if (!data || !data.title) return { code: 'no-markup' };
  data.title = sanitizeText(data.title);
  data.description = sanitizeText(data.description || '');
  data.genres = (data.genres || []).map(sanitizeText).filter(Boolean);
  data.sourceUrl = url;
  data.imageMedia = data.imageUrl ? await importImage(data.imageUrl) : null;
  data.imageError = !!(data.imageUrl && !data.imageMedia);
  delete data.imageUrl;
  return { ok: true, data };
}
