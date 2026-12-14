// Тесты миграций IndexedDB (fake-indexeddb). Запуск: npm test
import { test, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { IDBFactory } from 'fake-indexeddb';

const ALL = ['purchases', 'notes', 'meta', 'tasks', 'vacations', 'cycle', 'birthdays', 'noteFolders', 'recipes', 'movies', 'movieGenres', 'media'];

let db;
async function freshDb() {
  globalThis.self = globalThis;
  globalThis.indexedDB = new IDBFactory();
  // navigator в Node 26 уже есть (только для чтения); storage в нём нет — db.js это допускает
  globalThis.location = { reload() {} };
  db = await import(`../db.js?case=${Date.now()}-${Math.random()}`);
  return db;
}

/** Создать базу старой версии с заданными хранилищами и данными */
async function seedOld(version, stores, data = {}) {
  await new Promise((resolve, reject) => {
    const req = indexedDB.open('planner', version);
    req.onupgradeneeded = () => {
      const d = req.result;
      for (const [name, keyPath] of Object.entries(stores)) {
        if (d.objectStoreNames.contains(name)) continue;
        const os = d.createObjectStore(name, { keyPath });
        if (name === 'tasks' || name === 'purchases') os.createIndex('by_date', 'date');
        for (const rec of data[name] || []) os.put(rec);
      }
    };
    req.onsuccess = () => { req.result.close(); resolve(); };
    req.onerror = () => reject(req.error);
  });
}

async function storeNames() {
  const raw = await new Promise((res, rej) => {
    const r = indexedDB.open('planner'); // без версии — какая есть
    r.onsuccess = () => res(r.result);
    r.onerror = () => rej(r.error);
  });
  const names = [...raw.objectStoreNames];
  const ver = raw.version;
  raw.close();
  return { names, ver };
}

test('миграция: чистая установка создаёт все хранилища, включая cycle', async () => {
  await freshDb();
  assert.equal(await db.init(), true);
  assert.equal(db.DB_VERSION, 6);
  const { names, ver } = await storeNames();
  assert.equal(ver, 6);
  for (const s of ALL) assert.ok(names.includes(s), `нет хранилища ${s}`);
});

test('миграция из v3 (2026-10-27): записи на месте, новые хранилища добавлены', async () => {
  await freshDb();
  await seedOld(3, { purchases: 'id', notes: 'id', meta: 'key', tasks: 'id', vacations: 'id' }, {
    tasks: [{ id: 't1', date: '2026-10-26', title: 'Старое дело', done: true }],
    notes: [{ id: 'n1', text: 'Старая заметка' }],
  });
  assert.equal(await db.init(), true);
  assert.deepEqual((await db.getAll('tasks')).map((t) => t.id), ['t1']);
  assert.deepEqual((await db.getAll('notes')).map((n) => n.id), ['n1']);
  const { names, ver } = await storeNames();
  assert.equal(ver, 6);
  for (const s of ALL) assert.ok(names.includes(s), `нет хранилища ${s}`);
});

test('миграция из базы «образца» (v5 без cycle): cycle досоздаётся, ДР не теряются', async () => {
  await freshDb();
  await seedOld(5, { tasks: 'id', purchases: 'id', notes: 'id', noteFolders: 'id', birthdays: 'id', vacations: 'id', meta: 'key' }, {
    birthdays: [{ id: 'b1', name: 'Тест', date: '1988-05-03' }],
  });
  assert.equal(await db.init(), true);
  const { names, ver } = await storeNames();
  assert.equal(ver, 6);
  for (const s of ALL) assert.ok(names.includes(s), `нет хранилища ${s}`);
  assert.deepEqual((await db.getAll('birthdays')).map((b) => b.id), ['b1']);
  assert.deepEqual(await db.getAll('cycle'), []);
});

test('миграция из эталона v5: данные цикла не тронуты, появляются recipes/movies/movieGenres/media', async () => {
  await freshDb();
  await seedOld(5, { purchases: 'id', notes: 'id', meta: 'key', tasks: 'id', vacations: 'id', cycle: 'id', birthdays: 'id', noteFolders: 'id' }, {
    cycle: [{ id: '2026-10-01', date: '2026-10-01', period: true }],
    meta: [{ key: 'cycleSettings', value: { cycleLen: 29 } }],
  });
  assert.equal(await db.init(), true);
  assert.deepEqual((await db.getAll('cycle')).map((r) => r.id), ['2026-10-01']);
  assert.equal((await db.getAll('meta'))[0].value.cycleLen, 29);
  const { names } = await storeNames();
  for (const s of ['recipes', 'movies', 'movieGenres', 'media']) assert.ok(names.includes(s), `нет хранилища ${s}`);
});

test('повторный запуск миграции: ничего не дублируется и не падает', async () => {
  await freshDb();
  assert.equal(await db.init(), true);
  db = await import(`../db.js?again=${Date.now()}`);
  assert.equal(await db.init(), true);
  const { names, ver } = await storeNames();
  assert.equal(ver, 6);
  assert.equal(new Set(names).size, names.length);
});

test('запись и чтение новых хранилищ работают (рецепт с медиа)', async () => {
  await freshDb();
  assert.equal(await db.init(), true);
  await db.put('media', { id: 'm1', blob: null, mime: 'image/webp', size: 0, createdAt: 1, checksum: 'x' });
  await db.put('recipes', { id: 'r1', title: 'Тест', photoMediaId: 'm1', ingredients: [], steps: [], groups: [] });
  assert.equal((await db.getAll('recipes'))[0].photoMediaId, 'm1');
  assert.equal((await db.getAll('media'))[0].mime, 'image/webp');
});

test('медиа: экспорт/импорт с контрольной суммой; битая сумма отклоняется', async () => {
  await freshDb();
  assert.equal(await db.init(), true);
  const media = await import(`../media.js?case=${Date.now()}`);
  // Сохраняем «фото» напрямую
  await db.put('media', { id: 'ph1', blob: new Blob(['abc'], { type: 'text/plain' }), mime: 'image/jpeg', size: 3, width: 1, height: 1, checksum: '', createdAt: 1 });
  const [rec] = await media.exportMedia(['ph1']);
  assert.equal(rec.b64, 'YWJj');
  // Импорт с правильной суммой — восстанавливается
  const good = await media.importMedia([{ id: 'ph2', mime: 'image/jpeg', b64: 'AQID', checksum: '039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81', size: 3 }]);
  assert.deepEqual(good, { ok: 1, bad: 0 });
  assert.equal((await db.get('media', 'ph2')).id, 'ph2');
  // Импорт с битой суммой — отклоняется
  const bad = await media.importMedia([{ id: 'ph3', mime: 'image/jpeg', b64: 'AQID', checksum: '0000' }]);
  assert.deepEqual(bad, { ok: 0, bad: 1 });
  assert.equal(await db.get('media', 'ph3'), undefined);
});
