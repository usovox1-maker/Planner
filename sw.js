// Service worker: кэширует оболочку приложения для работы без интернета.
// Пользовательские записи хранятся в IndexedDB и этим файлом не затрагиваются.
const VERSION = '2026.11.02-dr22';
const CACHE = 'planner-shell-' + VERSION;
const ASSETS = [
  "./",
  "./app.js",
  "./birthdays.js",
  "./cycle.js",
  "./db.js",
  "./fonts.css",
  "./fonts/golos-cyrillic.woff2",
  "./fonts/golos-latin.woff2",
  "./icons/apple-touch-icon.png",
  "./icons/favicon-48.png",
  "./icons/icon-192.png",
  "./icons/icon-512.png",
  "./icons/maskable-512.png",
  "./index.html",
  "./logic.js",
  "./media.js",
  "./recipes.js",
  "./movies.js",
  "./importer.js",
  "./manifest.webmanifest",
  "./styles.css"
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE).then((cache) =>
      Promise.all(ASSETS.map(async (u) => {
        const res = await fetch(new Request(u, { cache: 'reload' }));
        if (!res.ok) throw new Error('Не удалось загрузить ' + u);
        // Ответ после перенаправления нельзя отдавать на навигацию — сохраняем «чистую» копию
        const clean = res.redirected ? new Response(await res.blob(), { status: 200, headers: res.headers }) : res;
        await cache.put(u, clean);
      }))
    )
  );
  // Первая установка активируется сразу; обновления ждут подтверждения пользователя
});

self.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'SKIP_WAITING') self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k.startsWith('planner-shell-') && k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;

  if (req.mode === 'navigate') {
    event.respondWith(
      caches.open(CACHE).then(async (cache) => {
        const cached = (await cache.match('./')) || (await cache.match('./index.html'));
        if (cached) return cached;
        try {
          return await fetch(req);
        } catch {
          return new Response('<h1>Нет соединения</h1><p>Откройте приложение, когда появится интернет.</p>', { headers: { 'Content-Type': 'text/html; charset=utf-8' } });
        }
      })
    );
    return;
  }

  event.respondWith(
    caches.open(CACHE).then(async (cache) => {
      const cached = await cache.match(req, { ignoreSearch: true });
      if (cached) return cached;
      const res = await fetch(req);
      if (res.ok && res.type === 'basic') cache.put(req, res.clone());
      return res;
    })
  );
});

// Нажатие на уведомление-напоминание открывает приложение
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const c of all) { if ('focus' in c) return c.focus(); }
    return self.clients.openWindow('./');
  })());
});
