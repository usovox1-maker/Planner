// Локальная база IndexedDB с миграциями. Данные не покидают устройство.

const DB_NAME = 'planner';
export const DB_VERSION = 6;

/** Все известные хранилища и их ключи. Используется для страховочного досоздания. */
const KNOWN_STORES = {
  purchases: 'id', notes: 'id', meta: 'key', tasks: 'id', vacations: 'id',
  cycle: 'id', birthdays: 'id', noteFolders: 'id',
  recipes: 'id', movies: 'id', movieGenres: 'id', media: 'id',
};
const DATE_INDEXED = ['tasks', 'purchases'];

/**
 * Миграции: ключ — версия, до которой обновляемся.
 * Новые версии добавляются сюда; существующие записи не удаляются.
 */
const MIGRATIONS = {
  1(db) {
    const p = db.createObjectStore('purchases', { keyPath: 'id' });
    p.createIndex('by_date', 'date', { unique: false });
    db.createObjectStore('notes', { keyPath: 'id' });
    db.createObjectStore('meta', { keyPath: 'key' });
  },
  // v2: дела плана. Покупки и заметки не затрагиваются.
  2(db) {
    if (!db.objectStoreNames.contains('tasks')) {
      const t = db.createObjectStore('tasks', { keyPath: 'id' });
      t.createIndex('by_date', 'date', { unique: false });
    }
  },
  // v3: отпуска. Остальные данные не затрагиваются.
  3(db) {
    if (!db.objectStoreNames.contains('vacations')) db.createObjectStore('vacations', { keyPath: 'id' });
  },
  // v4: раздел «Цикл» — записи по дням (id = дата). Остальные данные не затрагиваются.
  4(db) {
    if (!db.objectStoreNames.contains('cycle')) db.createObjectStore('cycle', { keyPath: 'id' });
  },
  // v5: раздел «Дни рождения» и папки заметок. Остальные данные не затрагиваются.
  5(db) {
    if (!db.objectStoreNames.contains('birthdays')) db.createObjectStore('birthdays', { keyPath: 'id' });
    // папки заметок
    if (!db.objectStoreNames.contains('noteFolders')) db.createObjectStore('noteFolders', { keyPath: 'id' });
  },
  // v6: рецепты, фильмы, пользовательские жанры фильмов и локальные медиа (фото, постеры).
  6(db) {
    if (!db.objectStoreNames.contains('recipes')) db.createObjectStore('recipes', { keyPath: 'id' });
    if (!db.objectStoreNames.contains('movies')) db.createObjectStore('movies', { keyPath: 'id' });
    if (!db.objectStoreNames.contains('movieGenres')) db.createObjectStore('movieGenres', { keyPath: 'id' });
    if (!db.objectStoreNames.contains('media')) db.createObjectStore('media', { keyPath: 'id' });
  },
};

/**
 * Страховка: на устройстве может быть база с другой историей версий
 * (например, без хранилища cycle при той же версии схемы). Досоздаём
 * отсутствующие хранилища и индексы, ничего не удаляя.
 */
function ensureStores(db, transaction) {
  for (const [name, keyPath] of Object.entries(KNOWN_STORES)) {
    if (!db.objectStoreNames.contains(name)) {
      const os = db.createObjectStore(name, { keyPath });
      if (DATE_INDEXED.includes(name)) os.createIndex('by_date', 'date', { unique: false });
    }
  }
  for (const name of DATE_INDEXED) {
    const os = transaction.objectStore(name);
    if (!os.indexNames.contains('by_date')) os.createIndex('by_date', 'date', { unique: false });
  }
}

let dbPromise = null;
let memoryMode = false;
const mem = {}; for (const s of Object.keys(KNOWN_STORES)) mem[s] = new Map();

export function isMemoryMode() {
  return memoryMode;
}

function openDb() {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve, reject) => {
    let req;
    try {
      req = indexedDB.open(DB_NAME, DB_VERSION);
    } catch (e) {
      reject(e);
      return;
    }
    req.onupgradeneeded = (ev) => {
      const db = req.result;
      for (let v = ev.oldVersion + 1; v <= DB_VERSION; v++) {
        MIGRATIONS[v]?.(db, req.transaction);
      }
      ensureStores(db, req.transaction);
    };
    req.onsuccess = () => {
      const db = req.result;
      // Новая версия приложения открыта в другой вкладке: закрываем базу и перезагружаемся,
      // иначе эта вкладка молча перестанет сохранять. Черновик заметки восстановится.
      db.onversionchange = () => {
        db.close();
        dbPromise = null;
        try { location.reload(); } catch {}
      };
      resolve(db);
    };
    req.onerror = () => reject(req.error);
    // Старая вкладка ещё держит базу — ждём, пока она закроется (см. onversionchange выше),
    // а не переходим в режим «без сохранения».
    req.onblocked = () => {};
  });
  return dbPromise;
}

export async function init() {
  try {
    if (!('indexedDB' in self)) throw new Error('no idb');
    // Если база заблокирована дольше 10 с, работаем без сохранения и показываем предупреждение
    await Promise.race([openDb(), new Promise((_, rej) => setTimeout(() => rej(new Error('timeout')), 10000))]);
    try {
      // Просим браузер не очищать данные при нехватке места
      await navigator.storage?.persist?.();
    } catch {}
    return true;
  } catch (e) {
    memoryMode = true;
    dbPromise = null;
    return false;
  }
}

function reqP(r) {
  return new Promise((res, rej) => {
    r.onsuccess = () => res(r.result);
    r.onerror = () => rej(r.error);
  });
}

async function tx(store, mode, fn) {
  if (memoryMode) return fn(null);
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const t = db.transaction(store, mode);
    let result;
    Promise.resolve(fn(t.objectStore(store))).then((r) => (result = r), reject);
    t.oncomplete = () => resolve(result);
    t.onerror = () => reject(t.error);
    t.onabort = () => reject(t.error || new Error('abort'));
  });
}

const clone = (o) => (o ? JSON.parse(JSON.stringify(o)) : o);

export async function getAll(store) {
  if (memoryMode) return [...mem[store].values()].map(clone);
  return tx(store, 'readonly', (s) => reqP(s.getAll()));
}

export async function get(store, key) {
  if (memoryMode) { const r = mem[store].get(key); return r ? clone(r) : undefined; }
  return tx(store, 'readonly', (s) => reqP(s.get(key)));
}

/* ---------- Синхронизация: время изменения и журнал удалений ---------- */

/** Хранилища, записи которых синхронизируются между устройствами */
export const SYNC_STORES = ['tasks', 'purchases', 'notes', 'vacations', 'birthdays', 'noteFolders', 'cycle'];
const TOMB_KEY = 'syncDeleted';
const TOMB_KEEP_MS = 400 * 86400000; // помним удаления больше года

/** Каждая изменённая запись получает отметку времени _mt — по ней решается, какая правка новее */
const changeListeners = new Set();
/** Подписка на локальные изменения синхронизируемых записей: fn(store, ids) */
export function onLocalChange(fn) { changeListeners.add(fn); return () => changeListeners.delete(fn); }
function notify(store, ids) {
  if (!SYNC_STORES.includes(store) || !ids.length) return;
  for (const fn of changeListeners) { try { fn(store, ids); } catch {} }
}

function stamp(store, values) {
  if (!SYNC_STORES.includes(store)) return;
  const now = Date.now();
  for (const v of values) if (v && typeof v === 'object') v._mt = now;
}

async function rememberDeleted(store, ids) {
  if (!SYNC_STORES.includes(store) || !ids.length) return;
  try {
    const now = Date.now();
    const list = (await getTombstones()).filter((t) => !(t.s === store && ids.includes(t.id)));
    ids.forEach((id) => list.push({ s: store, id, at: now }));
    await putRaw('meta', { key: TOMB_KEY, list });
  } catch {}
}

/** Отметить записи удалёнными для синхронизации (при замене записей из копии) */
export async function markDeleted(store, ids) { await rememberDeleted(store, ids); }

/** Журнал удалений: [{ s: хранилище, id, at: время }] */
export async function getTombstones() {
  const all = await getAll('meta');
  const rec = all.find((r) => r.key === TOMB_KEY);
  const cut = Date.now() - TOMB_KEEP_MS;
  return Array.isArray(rec?.list) ? rec.list.filter((t) => t && t.at > cut) : [];
}

export async function setTombstones(list) {
  await putRaw('meta', { key: TOMB_KEY, list });
}

/** Запись без изменения отметки времени (при объединении с другим устройством) */
export async function putRaw(store, value) {
  if (memoryMode) {
    mem[store].set(value.id ?? value.key, clone(value));
    return value;
  }
  await tx(store, 'readwrite', (s) => reqP(s.put(value)));
  return value;
}

/** Применить результат объединения одной транзакцией: записать и удалить, без новых отметок */
export async function applySync(puts, dels) {
  const stores = [...new Set([...Object.keys(puts), ...Object.keys(dels)])].filter((s) => (puts[s]?.length || dels[s]?.length));
  if (!stores.length) return;
  if (memoryMode) {
    for (const s of stores) {
      (puts[s] || []).forEach((v) => mem[s].set(v.id, clone(v)));
      (dels[s] || []).forEach((id) => mem[s].delete(id));
    }
    return;
  }
  const db = await openDb();
  await new Promise((resolve, reject) => {
    const t = db.transaction(stores, 'readwrite');
    for (const s of stores) {
      const os = t.objectStore(s);
      (puts[s] || []).forEach((v) => os.put(v));
      (dels[s] || []).forEach((id) => os.delete(id));
    }
    t.oncomplete = () => resolve();
    t.onerror = () => reject(t.error);
    t.onabort = () => reject(t.error || new Error('abort'));
  });
}

export async function put(store, value) {
  stamp(store, [value]);
  if (memoryMode) {
    mem[store].set(value.id ?? value.key, clone(value));
    return value;
  }
  await tx(store, 'readwrite', (s) => reqP(s.put(value)));
  notify(store, [value.id]);
  return value;
}

export async function putMany(store, values) {
  stamp(store, values);
  if (memoryMode) {
    values.forEach((v) => mem[store].set(v.id ?? v.key, clone(v)));
    return;
  }
  await tx(store, 'readwrite', (s) => Promise.all(values.map((v) => reqP(s.put(v)))));
  notify(store, values.map((v) => v.id));
}

export async function del(store, id) {
  if (memoryMode) {
    mem[store].delete(id);
    return;
  }
  await tx(store, 'readwrite', (s) => reqP(s.delete(id)));
  await rememberDeleted(store, [id]);
  notify(store, [id]);
}

export async function delMany(store, ids) {
  if (memoryMode) {
    ids.forEach((id) => mem[store].delete(id));
    return;
  }
  await tx(store, 'readwrite', (s) => Promise.all(ids.map((id) => reqP(s.delete(id)))));
  await rememberDeleted(store, ids);
  notify(store, ids);
}

/** Заменить содержимое нескольких хранилищ одной транзакцией: всё или ничего */
export async function replaceAll(map) {
  const stores = Object.keys(map);
  if (memoryMode) {
    for (const s of stores) {
      mem[s].clear();
      map[s].forEach((v) => mem[s].set(v.id ?? v.key, clone(v)));
    }
    return;
  }
  const db = await openDb();
  await new Promise((resolve, reject) => {
    const t = db.transaction(stores, 'readwrite');
    for (const s of stores) {
      const os = t.objectStore(s);
      os.clear();
      map[s].forEach((v) => os.put(v));
    }
    t.oncomplete = () => resolve();
    t.onerror = () => reject(t.error);
    t.onabort = () => reject(t.error || new Error('abort'));
  });
}

export function uid() {
  if (crypto.randomUUID) return crypto.randomUUID();
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 10);
}
