// Автоматическая синхронизация через облако (Firebase) со сквозным шифрованием.
// Записи шифруются на устройстве ключом из пароля пользователя (PBKDF2 → AES-GCM).
// В облаке хранятся только шифр, время изменения и признак удаления; названия
// разделов и номера записей скрыты (идентификатор документа — HMAC).
// Без интернета приложение работает как обычно; изменения ждут в очереди.
import { CLOUD_CONFIG } from './cloud-config.js';
import { mergeSync } from './logic.js';

const FB_VER = '10.14.1';
const FB = `https://www.gstatic.com/firebasejs/${FB_VER}/`;
const STORES = ['tasks', 'purchases', 'notes', 'vacations', 'birthdays', 'noteFolders', 'cycle'];
const PBKDF2_ITER = 310000;
const CHECK_TEXT = 'planner-cloud-ok';
const LS_STATE = 'planner.cloud';
const LS_OUTBOX = 'planner.cloudOutbox';
const META_KEY = 'cloudKey';

const enc = new TextEncoder();
const dec = new TextDecoder();
const b64 = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf)));
const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
const hex = (buf) => [...new Uint8Array(buf)].map((x) => x.toString(16).padStart(2, '0')).join('');

/* ---------- Шифрование ---------- */

async function deriveKeys(password, saltB64) {
  const base = await crypto.subtle.importKey('raw', enc.encode(password), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', salt: unb64(saltB64), iterations: PBKDF2_ITER, hash: 'SHA-256' }, base, 512);
  const raw = new Uint8Array(bits);
  const aes = await crypto.subtle.importKey('raw', raw.slice(0, 32), 'AES-GCM', false, ['encrypt', 'decrypt']);
  const mac = await crypto.subtle.importKey('raw', raw.slice(32), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return { aes, mac };
}

async function encryptJson(keys, obj) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, keys.aes, enc.encode(JSON.stringify(obj)));
  return { iv: b64(iv), d: b64(ct) };
}

async function decryptJson(keys, { iv, d }) {
  const pt = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(iv) }, keys.aes, unb64(d));
  return JSON.parse(dec.decode(pt));
}

async function docIdFor(keys, store, id) {
  const sig = await crypto.subtle.sign('HMAC', keys.mac, enc.encode(store + '\u0000' + id));
  return hex(sig).slice(0, 40);
}

/* ---------- Firebase (загружается только при включённом облаке) ---------- */

async function loadFirebase(config) {
  const [appM, authM, fsM] = await Promise.all([
    import(FB + 'firebase-app.js'),
    import(FB + 'firebase-auth.js'),
    import(FB + 'firebase-firestore.js'),
  ]);
  const app = appM.getApps().length ? appM.getApp() : appM.initializeApp(config);
  const auth = authM.getAuth(app);
  try { await authM.setPersistence(auth, authM.browserLocalPersistence); } catch {}
  const fs = fsM.initializeFirestore(app, { localCache: fsM.memoryLocalCache() });
  const items = (uid) => fsM.collection(fs, 'users', uid, 'items');
  const metaRef = (uid) => fsM.doc(fs, 'users', uid, 'meta', 'crypto');
  return {
    onUser(cb) { return authM.onAuthStateChanged(auth, (u) => cb(u ? { uid: u.uid, email: u.email || '' } : null)); },
    async signIn() {
      const provider = new authM.GoogleAuthProvider();
      provider.setCustomParameters({ prompt: 'select_account' });
      try {
        const r = await authM.signInWithPopup(auth, provider);
        return { uid: r.user.uid, email: r.user.email || '' };
      } catch (e) {
        if (e && /popup-blocked|operation-not-supported/.test(e.code || '')) {
          await authM.signInWithRedirect(auth, provider);
          return null;
        }
        throw e;
      }
    },
    async signOut() { await authM.signOut(auth); },
    async getMeta(uid) {
      const s = await fsM.getDoc(metaRef(uid));
      return s.exists() ? s.data() : null;
    },
    async setMeta(uid, meta) { await fsM.setDoc(metaRef(uid), meta); },
    async getAll(uid) {
      const s = await fsM.getDocs(items(uid));
      return s.docs.map((d) => ({ docId: d.id, ...d.data(), upd: d.data().upd?.toMillis?.() || 0 }));
    },
    async write(uid, docs) {
      for (let i = 0; i < docs.length; i += 400) {
        const b = fsM.writeBatch(fs);
        for (const x of docs.slice(i, i + 400)) {
          const { docId, ...rest } = x;
          b.set(fsM.doc(items(uid), docId), { ...rest, upd: fsM.serverTimestamp() });
        }
        await b.commit();
      }
    },
    subscribe(uid, sinceMs, onDocs, onError) {
      const q = fsM.query(items(uid), fsM.where('upd', '>', fsM.Timestamp.fromMillis(sinceMs)));
      return fsM.onSnapshot(q, { includeMetadataChanges: false }, (snap) => {
        const list = snap.docChanges()
          .filter((c) => c.type !== 'removed' && !c.doc.metadata.hasPendingWrites)
          .map((c) => ({ docId: c.doc.id, ...c.doc.data(), upd: c.doc.data().upd?.toMillis?.() || 0 }));
        if (list.length) onDocs(list);
      }, onError);
    },
    async deleteAll(uid) {
      const s = await fsM.getDocs(items(uid));
      const refs = s.docs.map((d) => d.ref);
      for (let i = 0; i < refs.length; i += 400) {
        const b = fsM.writeBatch(fs);
        refs.slice(i, i + 400).forEach((r) => b.delete(r));
        await b.commit();
      }
      await fsM.deleteDoc(metaRef(uid));
    },
  };
}

/* ---------- Модуль ---------- */

export function createCloud(ctx) {
  const { db, data, ls, onRemoteChange, onStatus } = ctx;

  let fb = null;
  let user = null;
  let keys = null;
  let unsub = null;
  let pushTimer = null;
  let pushing = null;
  let applyingRemote = false;
  const status = { state: 'off', text: '', email: '', mode: null, lastSync: 0 };

  const configured = () => !!(CLOUD_CONFIG && CLOUD_CONFIG.apiKey && CLOUD_CONFIG.projectId) || !!window.__plannerFakeCloud;
  const readState = () => { try { return JSON.parse(ls.get(LS_STATE) || '{}') || {}; } catch { return {}; } };
  const writeState = (patch) => ls.set(LS_STATE, JSON.stringify({ ...readState(), ...patch }));
  const readOutbox = () => { try { return new Set(JSON.parse(ls.get(LS_OUTBOX) || '[]')); } catch { return new Set(); } };
  const writeOutbox = (set) => ls.set(LS_OUTBOX, JSON.stringify([...set]));

  function setStatus(patch) {
    Object.assign(status, patch);
    try { onStatus({ ...status }); } catch {}
  }

  async function ensureFb() {
    if (fb) return fb;
    if (window.__plannerFakeCloud) { fb = window.__plannerFakeCloud; return fb; }
    // Если серверы Google не отвечают, не ждём бесконечно
    fb = await Promise.race([
      loadFirebase(CLOUD_CONFIG),
      new Promise((_, rej) => setTimeout(() => rej(Object.assign(new Error('fetch timeout'), { code: 'unavailable' })), 20000)),
    ]);
    return fb;
  }

  async function saveKeys(uid) {
    await db.putRaw('meta', { key: META_KEY, uid, aes: keys.aes, mac: keys.mac });
  }
  async function loadKeys(uid) {
    try {
      const all = await db.getAll('meta');
      const rec = all.find((m) => m.key === META_KEY);
      if (rec && rec.uid === uid && rec.aes && rec.mac) return { aes: rec.aes, mac: rec.mac };
    } catch {}
    return null;
  }

  /* ----- Очередь отправки ----- */

  function markDirty(store, ids) {
    if (applyingRemote || !readState().enabled) return;
    const box = readOutbox();
    ids.forEach((id) => box.add(store + '\u0000' + id));
    writeOutbox(box);
    schedulePush();
  }

  function schedulePush(delay = 1500) {
    clearTimeout(pushTimer);
    pushTimer = setTimeout(() => push().catch(() => {}), delay);
  }

  async function docFor(store, id, tombs) {
    const rec = (data[store] || []).find((r) => r.id === id);
    if (rec) {
      const payload = await encryptJson(keys, { s: store, id, r: rec });
      return { docId: await docIdFor(keys, store, id), mt: Number(rec._mt) || 0, del: false, ...payload };
    }
    const t = tombs.find((x) => x.s === store && x.id === id);
    const payload = await encryptJson(keys, { s: store, id });
    return { docId: await docIdFor(keys, store, id), mt: t ? t.at : Date.now(), del: true, ...payload };
  }

  async function push() {
    if (!keys || !user) return;
    if (pushing) { await pushing; }
    const box = readOutbox();
    if (!box.size) return;
    pushing = (async () => {
      const tombs = await db.getTombstones().catch(() => []);
      const entries = [...box];
      const docs = [];
      for (const e of entries) {
        const [s, id] = e.split('\u0000');
        if (STORES.includes(s)) docs.push(await docFor(s, id, tombs));
      }
      try {
        if (!navigator.onLine) throw Object.assign(new Error('offline'), { offline: true });
        await fb.write(user.uid, docs);
        const left = readOutbox();
        entries.forEach((e) => left.delete(e));
        writeOutbox(left);
        setStatus({ state: 'on', text: '', lastSync: Date.now() });
      } catch (e) {
        setStatus({ state: 'on', text: e.offline ? 'offline' : 'error' });
        schedulePush(e.offline ? 15000 : 30000);
      }
    })();
    try { await pushing; } finally { pushing = null; }
  }

  /* ----- Приём ----- */

  async function decodeDocs(docs) {
    const remote = {};
    const tombs = [];
    let maxUpd = 0;
    for (const d of docs) {
      maxUpd = Math.max(maxUpd, d.upd || 0);
      let p;
      try { p = await decryptJson(keys, d); } catch { continue; }
      if (!p || !STORES.includes(p.s)) continue;
      if (d.del) tombs.push({ s: p.s, id: p.id, at: Number(d.mt) || 0 });
      else if (p.r && p.r.id === p.id) (remote[p.s] ||= []).push(p.r);
    }
    return { remote, tombs, maxUpd };
  }

  async function applyRemote(remote, remoteTombs) {
    const localTombs = await db.getTombstones().catch(() => []);
    // Хранилища, которых нет во входящих данных, сравниваем с пустым списком только по удалениям
    const rem = {};
    for (const s of STORES) rem[s] = remote[s] || [];
    const local = {};
    for (const s of STORES) {
      const ids = new Set([...(remote[s] || []).map((r) => r.id), ...remoteTombs.filter((t) => t.s === s).map((t) => t.id)]);
      local[s] = (data[s] || []).filter((r) => ids.has(r.id));
    }
    const m = mergeSync({ local, localTombs, remote: rem, remoteTombs, stores: STORES });
    // Записи, которых нет в облаке, не трогаем: mergeSync видит только пересечение
    const changed = m.stats.added + m.stats.updated + m.stats.removed;
    if (changed) {
      applyingRemote = true;
      try {
        await db.applySync(m.puts, m.dels);
        for (const s of STORES) if (m.puts[s] || m.dels[s]) data[s] = await db.getAll(s);
      } finally { applyingRemote = false; }
    }
    await db.setTombstones(m.tombs).catch(() => {});
    if (changed) onRemoteChange(m.stats);
    return m.stats;
  }

  /** Полная сверка: принять всё из облака, затем отправить то, что здесь новее */
  async function reconcile() {
    const all = await fb.getAll(user.uid);
    const { remote, tombs, maxUpd } = await decodeDocs(all);
    await applyRemote(remote, tombs);
    // Что отправить: локальные записи новее облачных и локальные удаления новее облачных
    const remoteMt = new Map();
    for (const s of STORES) for (const r of remote[s] || []) remoteMt.set(s + '\u0000' + r.id, Number(r._mt) || 0);
    for (const t of tombs) remoteMt.set(t.s + '\u0000' + t.id, Math.max(remoteMt.get(t.s + '\u0000' + t.id) ?? -1, t.at));
    const box = readOutbox();
    for (const s of STORES) for (const r of data[s] || []) {
      const k = s + '\u0000' + r.id;
      if (!remoteMt.has(k) || (Number(r._mt) || 0) > remoteMt.get(k)) box.add(k);
    }
    const localTombs = await db.getTombstones().catch(() => []);
    for (const t of localTombs) {
      if (!STORES.includes(t.s)) continue;
      const k = t.s + '\u0000' + t.id;
      if ((data[t.s] || []).some((r) => r.id === t.id)) continue;
      if (remoteMt.has(k) && t.at > remoteMt.get(k)) box.add(k);
    }
    writeOutbox(box);
    writeState({ lastPull: Math.max(readState().lastPull || 0, maxUpd) });
    await push();
    setStatus({ state: 'on', text: status.text === 'error' ? 'error' : '', lastSync: Date.now() });
  }

  function subscribe() {
    if (unsub) unsub();
    const since = readState().lastPull || 0;
    unsub = fb.subscribe(user.uid, since, async (docs) => {
      const { remote, tombs, maxUpd } = await decodeDocs(docs);
      await applyRemote(remote, tombs);
      writeState({ lastPull: Math.max(readState().lastPull || 0, maxUpd) });
      setStatus({ state: 'on', text: '', lastSync: Date.now() });
    }, () => setStatus({ state: 'on', text: 'error' }));
  }

  async function connect() {
    setStatus({ state: 'on', email: user.email, mode: null });
    try {
      await reconcile();
      subscribe();
    } catch (e) {
      setStatus({ state: 'on', text: navigator.onLine ? 'error' : 'offline' });
      setTimeout(() => { if (keys && user) connect(); }, 30000);
    }
  }

  /* ----- Публичные действия ----- */

  async function start() {
    const st = readState();
    if (!configured() || !st.enabled) { setStatus({ state: 'off' }); return; }
    setStatus({ state: 'on', email: st.email || '', text: navigator.onLine ? 'connecting' : 'offline' });
    try {
      await ensureFb();
    } catch {
      setStatus({ state: 'on', text: 'offline' });
      const retry = () => { window.removeEventListener('online', retry); start(); };
      window.addEventListener('online', retry);
      return;
    }
    fb.onUser(async (u) => {
      if (!u || u.uid !== st.uid) {
        setStatus({ state: 'off', text: 'signed-out' });
        return;
      }
      user = u;
      keys = await loadKeys(u.uid);
      if (!keys) { setStatus({ state: 'password', mode: 'enter', email: u.email }); return; }
      connect();
    });
  }

  /** Войти через Google. Возвращает режим пароля: 'create' | 'enter' */
  async function signIn() {
    await ensureFb();
    const u = await fb.signIn();
    if (!u) return null; // перенаправление на страницу входа
    user = u;
    writeState({ uid: u.uid, email: u.email, enabled: false });
    const meta = await fb.getMeta(u.uid);
    const mode = meta ? 'enter' : 'create';
    setStatus({ state: 'password', mode, email: u.email });
    return mode;
  }

  /** Задать (create) или ввести (enter) пароль шифрования и включить синхронизацию */
  async function usePassword(password, mode) {
    if (!user) throw new Error('not-signed-in');
    if (mode === 'create') {
      const salt = b64(crypto.getRandomValues(new Uint8Array(16)));
      keys = await deriveKeys(password, salt);
      const check = await encryptJson(keys, { t: CHECK_TEXT });
      await fb.setMeta(user.uid, { v: 1, salt, iter: PBKDF2_ITER, check, created: Date.now() });
    } else {
      const meta = await fb.getMeta(user.uid);
      if (!meta) throw new Error('no-meta');
      const k = await deriveKeys(password, meta.salt);
      try {
        const c = await decryptJson(k, meta.check);
        if (c.t !== CHECK_TEXT) throw new Error();
      } catch { throw Object.assign(new Error('wrong-password'), { wrong: true }); }
      keys = k;
    }
    await saveKeys(user.uid);
    writeState({ enabled: true, uid: user.uid, email: user.email, lastPull: 0 });
    writeOutbox(new Set());
    await connect();
  }

  /** Отключить облако на этом устройстве (записи здесь и в облаке остаются) */
  async function disconnect() {
    if (unsub) { unsub(); unsub = null; }
    clearTimeout(pushTimer);
    keys = null;
    try { await db.delMany('meta', [META_KEY]); } catch {}
    ls.del(LS_STATE);
    ls.del(LS_OUTBOX);
    try { await fb?.signOut(); } catch {}
    user = null;
    setStatus({ state: 'off', text: '', email: '', mode: null });
  }

  /** Забыли пароль: стереть облачную копию и задать новый пароль. Записи на устройстве остаются. */
  async function resetCloud(newPassword) {
    if (!user) throw new Error('not-signed-in');
    await fb.deleteAll(user.uid);
    await usePassword(newPassword, 'create');
  }

  async function syncNow() {
    if (!keys || !user) return;
    setStatus({ text: 'connecting' });
    try { await reconcile(); subscribe(); } catch { setStatus({ text: navigator.onLine ? 'error' : 'offline' }); }
  }

  db.onLocalChange(markDirty);
  window.addEventListener('online', () => { if (keys && user) syncNow(); });
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && keys && user) push().catch(() => {}); });

  return {
    configured, start, signIn, usePassword, disconnect, resetCloud, syncNow,
    /** Принудительно сверить всё (после восстановления из копии или из файла) */
    resync: () => { if (keys && user) syncNow(); },
    status: () => ({ ...status }),
    pending: () => readOutbox().size,
  };
}
