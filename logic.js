// Чистые функции без доступа к DOM и хранилищу — покрыты автотестами.

export const MONTHS_NOM = ['Январь', 'Февраль', 'Март', 'Апрель', 'Май', 'Июнь', 'Июль', 'Август', 'Сентябрь', 'Октябрь', 'Ноябрь', 'Декабрь'];
export const MONTHS_GEN = ['января', 'февраля', 'марта', 'апреля', 'мая', 'июня', 'июля', 'августа', 'сентября', 'октября', 'ноября', 'декабря'];
export const MONTHS_SHORT = ['янв', 'фев', 'мар', 'апр', 'мая', 'июн', 'июл', 'авг', 'сен', 'окт', 'ноя', 'дек'];
export const WEEKDAYS = ['Понедельник', 'Вторник', 'Среда', 'Четверг', 'Пятница', 'Суббота', 'Воскресенье'];
export const WEEKDAYS_SHORT = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Вс'];

const pad = (n) => String(n).padStart(2, '0');

/** Date -> 'YYYY-MM-DD' по местному времени */
export function toKey(d) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** 'YYYY-MM-DD' -> Date (местная полночь). Неверная строка -> null */
export function fromKey(key) {
  if (typeof key !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(key)) return null;
  const [y, m, d] = key.split('-').map(Number);
  const date = new Date(y, m - 1, d);
  if (date.getFullYear() !== y || date.getMonth() !== m - 1 || date.getDate() !== d) return null;
  return date;
}

export function todayKey(now = new Date()) {
  return toKey(now);
}

export function addDays(key, n) {
  const d = fromKey(key);
  d.setDate(d.getDate() + n);
  return toKey(d);
}

/** Сдвиг на n месяцев с сохранением числа, насколько возможно (31 янв + 1 мес = 28/29 фев) */
export function addMonths(key, n) {
  const d = fromKey(key);
  const day = d.getDate();
  const target = new Date(d.getFullYear(), d.getMonth() + n, 1);
  const last = new Date(target.getFullYear(), target.getMonth() + 1, 0).getDate();
  target.setDate(Math.min(day, last));
  return toKey(target);
}

/** Индекс дня недели, где понедельник = 0 */
export function weekdayIndex(key) {
  return (fromKey(key).getDay() + 6) % 7;
}

/** Понедельник недели, в которую входит дата */
export function weekStart(key) {
  return addDays(key, -weekdayIndex(key));
}

export function weekDays(key) {
  const start = weekStart(key);
  return Array.from({ length: 7 }, (_, i) => addDays(start, i));
}

/** Сетка месяца: массив недель, в каждой 7 ключей дат (включая дни соседних месяцев) */
export function monthGrid(key) {
  const d = fromKey(key);
  const first = toKey(new Date(d.getFullYear(), d.getMonth(), 1));
  const lastDay = new Date(d.getFullYear(), d.getMonth() + 1, 0);
  const last = toKey(lastDay);
  let cur = weekStart(first);
  const weeks = [];
  while (cur <= last) {
    const week = [];
    for (let i = 0; i < 7; i++) {
      week.push(cur);
      cur = addDays(cur, 1);
    }
    weeks.push(week);
  }
  return weeks;
}

export function sameMonth(a, b) {
  return a.slice(0, 7) === b.slice(0, 7);
}

export function shiftPeriod(key, mode, dir) {
  if (mode === 'week') return addDays(key, 7 * dir);
  if (mode === 'month') return addMonths(key, dir);
  return addDays(key, dir);
}

/** «26 октября 2026» */
export function formatLong(key) {
  const d = fromKey(key);
  return `${d.getDate()} ${MONTHS_GEN[d.getMonth()]} ${d.getFullYear()}`;
}

/** «Понедельник, 26 октября» (+ год, если не текущий) */
export function formatDayTitle(key, now = new Date()) {
  const d = fromKey(key);
  const wd = WEEKDAYS[weekdayIndex(key)];
  const year = d.getFullYear() !== now.getFullYear() ? ` ${d.getFullYear()}` : '';
  return `${wd}, ${d.getDate()} ${MONTHS_GEN[d.getMonth()]}${year}`;
}

/** «26 окт – 1 ноя 2026» */
export function formatWeekTitle(key) {
  const days = weekDays(key);
  const a = fromKey(days[0]);
  const b = fromKey(days[6]);
  const left = a.getMonth() === b.getMonth() ? `${a.getDate()}` : `${a.getDate()} ${MONTHS_SHORT[a.getMonth()]}`;
  const leftYear = a.getFullYear() !== b.getFullYear() ? ` ${a.getFullYear()}` : '';
  return `${left}${leftYear} – ${b.getDate()} ${MONTHS_SHORT[b.getMonth()]} ${b.getFullYear()}`;
}

export function formatMonthTitle(key) {
  const d = fromKey(key);
  return `${MONTHS_NOM[d.getMonth()]} ${d.getFullYear()}`;
}

export function relativeLabel(key, now = new Date()) {
  const t = todayKey(now);
  if (key === t) return 'Сегодня';
  if (key === addDays(t, 1)) return 'Завтра';
  if (key === addDays(t, -1)) return 'Вчера';
  return '';
}

/** Склонение: plural(3, ['покупка','покупки','покупок']) */
export function plural(n, forms) {
  const a = Math.abs(n) % 100;
  const b = a % 10;
  if (a > 10 && a < 20) return forms[2];
  if (b > 1 && b < 5) return forms[1];
  if (b === 1) return forms[0];
  return forms[2];
}

/* ---------- Покупки ---------- */

/** Некупленные сверху, купленные внизу; внутри групп — порядок добавления */
export function sortPurchases(items) {
  return [...items].sort((x, y) => {
    if (!!x.bought !== !!y.bought) return x.bought ? 1 : -1;
    return x.seq - y.seq;
  });
}

export function normalizeTitle(s) {
  return String(s ?? '').replace(/\s+/g, ' ').trim();
}

/* ---------- Заметки ---------- */

/** Закреплённые сверху; внутри групп — ручной порядок (order по возрастанию) */
export function sortNotes(notes) {
  return [...notes].sort((a, b) => {
    if (!!a.pinned !== !!b.pinned) return a.pinned ? -1 : 1;
    return a.order - b.order;
  });
}

/** Порядок для новой заметки: сразу под закреплёнными = перед первой обычной */
export function orderForNewNote(notes) {
  const regular = notes.filter((n) => !n.pinned);
  if (!regular.length) return 0;
  return Math.min(...regular.map((n) => n.order)) - 1;
}

/** Порядок при переходе в группу (закрепление/открепление): в начало целевой группы */
export function orderForGroupTop(notes, pinned) {
  const group = notes.filter((n) => !!n.pinned === pinned);
  if (!group.length) return 0;
  return Math.min(...group.map((n) => n.order)) - 1;
}

/**
 * Перемещение внутри группы. Возвращает массив изменённых заметок {id, order}
 * или пустой массив, если двигать некуда.
 */
export function moveNote(notes, id, dir) {
  const target = notes.find((n) => n.id === id);
  if (!target) return [];
  const group = sortNotes(notes.filter((n) => !!n.pinned === !!target.pinned));
  const i = group.findIndex((n) => n.id === id);
  const j = i + dir;
  if (j < 0 || j >= group.length) return [];
  const other = group[j];
  let a = target.order;
  let b = other.order;
  if (a === b) {
    // На случай совпадения порядков перенумеровываем группу
    group.forEach((n, k) => (n.order = k));
    a = group[i].order;
    b = group[j].order;
    const renum = group.map((n) => ({ id: n.id, order: n.order }));
    const ti = renum.findIndex((n) => n.id === target.id);
    const oi = renum.findIndex((n) => n.id === other.id);
    renum[ti].order = b;
    renum[oi].order = a;
    return renum;
  }
  return [
    { id: target.id, order: b },
    { id: other.id, order: a },
  ];
}

export function filterNotes(notes, query) {
  const q = normalizeTitle(query).toLocaleLowerCase('ru');
  if (!q) return notes;
  return notes.filter((n) => n.text.toLocaleLowerCase('ru').includes(q));
}

/** Первая непустая строка для карточки + остальной текст */
export function notePreview(text) {
  return String(text ?? '').replace(/\s+$/, '');
}

/** Компоновка по доступной ширине в rem (rem = основной размер текста) */
export function layoutFor(widthPx, remPx, minRem = 30) {
  return widthPx / remPx >= minRem ? 'wide' : 'narrow';
}

/* ===== Дела ===== */

/** Получасовые промежутки дневной сетки: 09:00 … 19:00 */
export const DAY_START_MIN = 9 * 60;
export const DAY_END_MIN = 19 * 60;
export const SLOT_MIN = 30;

export function timeSlots() {
  const out = [];
  for (let m = DAY_START_MIN; m <= DAY_END_MIN; m += SLOT_MIN) out.push(minToTime(m));
  return out;
}

export function minToTime(m) {
  return `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
}

/** 'ЧЧ:ММ' → минуты; иначе null */
export function timeToMin(t) {
  const m = /^(\d{2}):(\d{2})$/.exec(String(t ?? ''));
  if (!m) return null;
  const h = +m[1], mm = +m[2];
  if (h > 23 || mm > 59) return null;
  return h * 60 + mm;
}

/** Время входит в дневную сетку 9:00–19:00 */
export function isValidSlot(t) {
  return timeSlots().includes(t);
}

/** Допустимое время дела: любое получасовое 'ЧЧ:ММ' (в том числе вне сетки — для ранее созданных дел) */
export function isTaskTime(t) {
  const m = timeToMin(t);
  return m !== null && m % SLOT_MIN === 0;
}

/** Строки сетки: 9:00–19:00 плюс время дел вне этого диапазона */
export function gridSlots(times = []) {
  const set = new Set(timeSlots());
  for (const t of times) if (isTaskTime(t)) set.add(t);
  return [...set].sort((a, b) => timeToMin(a) - timeToMin(b));
}

/** Дела: сначала без времени (по порядку добавления), затем по времени */
export function sortTasks(tasks) {
  return [...tasks].sort((a, b) => {
    const ta = a.time ? timeToMin(a.time) : -1;
    const tb = b.time ? timeToMin(b.time) : -1;
    if (ta !== tb) return ta - tb;
    return (a.seq || 0) - (b.seq || 0);
  });
}

/** Промежуток сетки, к которому относится текущее время (для прокрутки) */
export function currentSlot(now = new Date()) {
  const m = now.getHours() * 60 + now.getMinutes();
  // Вне 9:00–19:29 метки «сейчас» нет
  if (m < DAY_START_MIN || m >= DAY_END_MIN + SLOT_MIN) return null;
  return minToTime(m - ((m - DAY_START_MIN) % SLOT_MIN));
}

/* ===== Повторы, отпуск, просроченные дела ===== */

export const REPEAT_KINDS = ['daily', 'weekdays', 'days', 'monthly'];

/** Происходит ли дело в эту дату (с учётом повтора, даты окончания и пропусков) */
export function occursOn(task, key) {
  if (!task || !task.date) return false;
  const r = task.repeat;
  if (!r || !REPEAT_KINDS.includes(r.kind)) return task.date === key;
  if (key < task.date) return false;
  if (r.until && key > r.until) return false;
  if (Array.isArray(task.skip) && task.skip.includes(key)) return false;
  const wd = weekdayIndex(key);
  switch (r.kind) {
    case 'daily': return true;
    case 'weekdays': return wd < 5;
    case 'days': return Array.isArray(r.days) && r.days.includes(wd);
    // Каждый месяц тем же числом. Если такого числа в месяце нет — месяц пропускается.
    case 'monthly': return fromKey(key).getDate() === fromKey(task.date).getDate();
  }
  return false;
}

export function isDoneOn(task, key) {
  if (task.repeat) return Array.isArray(task.doneDates) && task.doneDates.includes(key);
  return !!task.done;
}

/** Невыполненное дело просрочено: прошедший день или сегодня после 20:00 */
export const EVENING_HOUR = 20;
export function isOverdue(task, key, now = new Date()) {
  if (isDoneOn(task, key)) return false;
  const today = todayKey(now);
  if (key < today) return true;
  return key === today && now.getHours() >= EVENING_HOUR;
}

/** Отпуск, в который попадает дата */
export function vacationOn(vacations, key) {
  return vacations.find((v) => v.start <= key && key <= v.end) || null;
}

export function sortVacations(vacations) {
  return [...vacations].sort((a, b) => (a.start < b.start ? -1 : a.start > b.start ? 1 : 0));
}

/** Пересекаются ли отпуска (кроме исключаемого id) */
export function vacationOverlaps(vacations, start, end, exceptId = null) {
  return vacations.some((v) => v.id !== exceptId && v.start <= end && start <= v.end);
}

export function repeatLabel(repeat, startKey) {
  if (!repeat) return '';
  let s;
  switch (repeat.kind) {
    case 'daily': s = 'Каждый день'; break;
    case 'weekdays': s = 'По будням'; break;
    case 'days': s = (repeat.days || []).slice().sort((a, b) => a - b).map((d) => WEEKDAYS_SHORT[d]).join(', '); break;
    case 'monthly': s = `Каждый месяц, ${fromKey(startKey).getDate()}-го`; break;
    default: return '';
  }
  if (repeat.until) s += ` до ${formatLong(repeat.until)}`;
  return s;
}

/** Короткий период: «1–14 июля 2026», «28 июня – 5 июля 2026» */
export function formatRange(a, b) {
  const da = fromKey(a), db = fromKey(b);
  if (a === b) return formatLong(a);
  if (da.getFullYear() === db.getFullYear()) {
    if (da.getMonth() === db.getMonth()) return `${da.getDate()}–${db.getDate()} ${MONTHS_GEN[db.getMonth()]} ${db.getFullYear()}`;
    return `${da.getDate()} ${MONTHS_GEN[da.getMonth()]} – ${db.getDate()} ${MONTHS_GEN[db.getMonth()]} ${db.getFullYear()}`;
  }
  return `${formatLong(a)} – ${formatLong(b)}`;
}

export function daysBetween(a, b) {
  return Math.round((fromKey(b) - fromKey(a)) / 86400000);
}

/* ================= Напоминания ================= */

/** За сколько минут до начала напоминать */
export const REMIND_BEFORE_MIN = 15;

/** Ключ напоминания: одно срабатывание на дело, дату и время */
export function reminderKey(task, key) {
  return `${task.id}|${key}|${task.time}`;
}

/**
 * Дела, о которых пора напомнить сейчас: с отметкой «напомнить», со временем,
 * на эту дату, не выполненные, в окне [начало − 15 мин; начало).
 * fired — множество уже сработавших ключей; isVisible(task) — дело не скрыто (например, отпуском).
 */
export function dueReminders(tasks, now, fired = new Set(), isVisible = () => true) {
  const key = toKey(now);
  const m = now.getHours() * 60 + now.getMinutes();
  return tasks.filter((t) => {
    if (!t.remind || !t.date) return false;
    const start = timeToMin(t.time);
    if (start === null) return false;
    if (m < start - REMIND_BEFORE_MIN || m >= start) return false;
    if (!occursOn(t, key) || isDoneOn(t, key)) return false;
    if (fired.has(reminderKey(t, key))) return false;
    return isVisible(t);
  }).sort((a, b) => timeToMin(a.time) - timeToMin(b.time));
}

/* ===== Перенос ===== */

/**
 * Куда переносить невыполненное дело или некупленную покупку с даты key:
 * с прошедшего дня — на сегодня, иначе — на следующий день.
 */
export function moveTarget(key, now = new Date()) {
  const today = todayKey(now);
  return key < today ? today : addDays(key, 1);
}

/** «на сегодня» / «на завтра» / «на 29 октября» */
export function moveTargetLabel(target, now = new Date()) {
  const today = todayKey(now);
  if (target === today) return 'на сегодня';
  if (target === addDays(today, 1)) return 'на завтра';
  return `на ${formatLong(target).replace(` ${fromKey(today).getFullYear()}`, '')}`;
}

/**
 * План переноса дел. pairs — [[дело, дата, с которой переносим], …].
 * Разовое дело меняет дату. У повторяющегося исходный день пропускается,
 * а на новую дату создаётся разовая копия — если только этот повтор
 * уже не стоит на новой дате (тогда копия не нужна, чтобы дело не задвоилось).
 * tasks — все дела (для проверки уже перенесённых копий).
 * Возвращает { changed, created, targets, merged } — merged: сколько дел
 * не потребовали копии, потому что уже есть на новой дате.
 */
export function planTaskMove(pairs, tasks, now = new Date(), makeCopy = (t, target) => ({ date: target, title: t.title, time: t.time || null, done: false, movedFrom: t.id })) {
  const changedById = new Map();
  const created = [];
  const targets = new Set();
  let merged = 0;
  for (const [t, date] of pairs) {
    const target = moveTarget(date, now);
    targets.add(target);
    if (!t.repeat) {
      changedById.set(t.id, { ...(changedById.get(t.id) || t), date: target, done: false });
      continue;
    }
    const cur = changedById.get(t.id) || t;
    const next = { ...cur, skip: [...new Set([...(cur.skip || []), date])].sort() };
    changedById.set(t.id, next);
    const already = occursOn(next, target)
      || tasks.some((x) => x.movedFrom === t.id && x.date === target && !x.done)
      || created.some((x) => x.movedFrom === t.id && x.date === target);
    if (already) merged++;
    else created.push(makeCopy(t, target));
  }
  return { changed: [...changedById.values()], created, targets, merged };
}

/* ===== Резервная копия ===== */

export const BACKUP_FORMAT = 'planner-backup';
export const BACKUP_VERSION = 2;
export const BACKUP_STORES = ['tasks', 'purchases', 'notes', 'vacations'];

/**
 * Копия всех записей (формат v2): дела, покупки (со снимками источников ингредиентов),
 * заметки и папки, дни рождения, отпуска, рецепты, фильмы, пользовательские жанры,
 * медиа (Base64 + контрольные суммы). withCycle — включить данные цикла
 * (сами отметки и настройки раздела; код раздела в копию не попадает никогда).
 */
export function makeBackup(data, now = new Date(), { withCycle = false, cycleSettings = null, deleted = null, device = '', media = null, appVersion = '' } = {}) {
  const out = { format: BACKUP_FORMAT, version: BACKUP_VERSION, exportedAt: now.toISOString(), data: {} };
  if (appVersion) out.appVersion = appVersion;
  out.includeCycle = withCycle === true;
  if (deleted) out.deleted = withCycle ? deleted : deleted.filter((t) => t.s !== 'cycle');
  if (device) out.device = device;
  for (const s of BACKUP_STORES) out.data[s] = Array.isArray(data[s]) ? data[s] : [];
  out.data.birthdays = Array.isArray(data.birthdays) ? data.birthdays : [];
  out.data.noteFolders = Array.isArray(data.noteFolders) ? data.noteFolders : [];
  out.data.recipes = Array.isArray(data.recipes) ? data.recipes : [];
  out.data.movies = Array.isArray(data.movies) ? data.movies : [];
  out.data.movieGenres = Array.isArray(data.movieGenres) ? data.movieGenres : [];
  if (withCycle) {
    out.data.cycle = Array.isArray(data.cycle) ? data.cycle : [];
    out.data.cycleSettings = normalizeCycleSettings(cycleSettings || {});
  }
  if (Array.isArray(media)) out.media = media;
  return out;
}

const isStr = (v) => typeof v === 'string';
const VALIDATORS = {
  tasks: (t) => isStr(t.title) && (t.date === null || fromKey(t.date) !== null),
  purchases: (p) => isStr(p.title) && fromKey(p.date) !== null,
  notes: (n) => isStr(n.text),
  vacations: (v) => fromKey(v.start) !== null && fromKey(v.end) !== null && v.start <= v.end,
  recipes: (r) => isStr(r.title) && Array.isArray(r.ingredients) && Array.isArray(r.steps),
  movies: (m) => isStr(m.title) && (m.status === 'want' || m.status === 'watched'),
  movieGenres: (g) => isStr(g.name),
};

/** День рождения из копии образца { date: 'YYYY-MM-DD' } → формат эталона { day, month, year } */
function normalizeBirthdayAny(r) {
  if (validBirthdayRecord(r)) return normalizeBirthday(r);
  if (r && isStr(r.id) && r.id && isStr(r.date) && fromKey(r.date) !== null) {
    const d = fromKey(r.date);
    return {
      id: r.id, name: normalizeTitle(String(r.name || 'Без имени')) || 'Без имени',
      day: d.getDate(), month: d.getMonth() + 1, year: d.getFullYear(),
      note: isStr(r.note) ? r.note.trim() : '', remind: r.remind === true, createdAt: Number(r.createdAt) || 0,
      ...(Number(r._mt) > 0 ? { _mt: Number(r._mt) } : {}),
    };
  }
  return null;
}

/**
 * Разбор файла копии (v1 и v2). Возвращает { data, deleted, device, skipped, skippedMedia, media, exportedAt, version } или { error }.
 * Повреждённые записи и дубли по id пропускаются со счётчиком, остальные восстанавливаются.
 */
export function parseBackup(text) {
  let obj;
  try { obj = JSON.parse(text); } catch { return { error: 'Это не файл резервной копии планировщика.' }; }
  if (!obj || obj.format !== BACKUP_FORMAT || !obj.data || typeof obj.data !== 'object') {
    return { error: 'Это не файл резервной копии планировщика.' };
  }
  if (Number(obj.version) > BACKUP_VERSION) return { error: 'Копия сделана более новой версией приложения. Обновите приложение и попробуйте снова.' };
  const data = {};
  let skipped = 0;
  for (const s of BACKUP_STORES) {
    const arr = Array.isArray(obj.data[s]) ? obj.data[s] : [];
    const seen = new Set();
    data[s] = arr.filter((r) => {
      const ok = r && typeof r === 'object' && isStr(r.id) && r.id && VALIDATORS[s](r) && !seen.has(r.id);
      if (!ok) { skipped++; return false; }
      seen.add(r.id);
      return true;
    });
  }
  // Данные цикла — только если они есть в файле; иначе текущие данные цикла не трогаются
  if (Array.isArray(obj.data.cycle)) {
    const seen = new Set();
    data.cycle = obj.data.cycle.filter((r) => {
      const ok = r && typeof r === 'object' && isStr(r.date) && fromKey(r.date) !== null && r.id === r.date && !seen.has(r.date);
      if (!ok) { skipped++; return false; }
      seen.add(r.date);
      return true;
    }).map((r) => ({
      ...(Number(r._mt) > 0 ? { _mt: Number(r._mt) } : {}),
      id: r.date, date: r.date, period: r.period === true,
      flow: CYCLE_FLOWS[r.flow] ? r.flow : null,
      symptoms: Array.isArray(r.symptoms) ? r.symptoms.filter((x) => CYCLE_SYMPTOMS[x]) : [],
      mood: CYCLE_MOODS[r.mood] ? r.mood : null,
      note: isStr(r.note) ? r.note : '',
    }));
    data.cycleSettings = normalizeCycleSettings(obj.data.cycleSettings);
  }
  // Дни рождения — только если они есть в файле (в старых копиях их нет — текущие не трогаются)
  if (Array.isArray(obj.data.birthdays)) {
    const seen = new Set();
    const list = [];
    for (const r of obj.data.birthdays) {
      const n = normalizeBirthdayAny(r);
      if (!n || seen.has(n.id)) { skipped++; continue; }
      seen.add(n.id);
      list.push(n);
    }
    data.birthdays = list;
  }
  // Папки заметок — только если они есть в файле
  if (Array.isArray(obj.data.noteFolders)) {
    const seen = new Set();
    data.noteFolders = obj.data.noteFolders.filter((r) => {
      const ok = r && typeof r === 'object' && isStr(r.id) && r.id && isStr(r.name) && normalizeTitle(r.name) !== '' && !seen.has(r.id);
      if (!ok) { skipped++; return false; }
      seen.add(r.id);
      return true;
    }).map((r) => ({ id: r.id, name: normalizeTitle(r.name), order: Number(r.order) || 0, createdAt: Number(r.createdAt) || 0, ...(Number(r._mt) > 0 ? { _mt: Number(r._mt) } : {}) }));
  }
  // Рецепты, фильмы, жанры (v2 и копии эталона с особо размеченными заметками — отдельные хранилища)
  for (const s of ['recipes', 'movies', 'movieGenres']) {
    if (!Array.isArray(obj.data[s])) continue;
    const seen = new Set();
    data[s] = obj.data[s].filter((r) => {
      const ok = r && typeof r === 'object' && isStr(r.id) && r.id && VALIDATORS[s](r) && !seen.has(r.id);
      if (!ok) { skipped++; return false; }
      seen.add(r.id);
      return true;
    });
  }
  // Журнал удалений (для синхронизации)
  const deleted = Array.isArray(obj.deleted)
    ? obj.deleted.filter((t) => t && isStr(t.s) && isStr(t.id) && Number(t.at) > 0).map((t) => ({ s: t.s, id: t.id, at: Number(t.at) }))
    : [];
  // Медиа (v2): метаданные + Base64; битые записи считаются
  const media = [];
  let skippedMedia = 0;
  if (Array.isArray(obj.media)) {
    for (const m of obj.media) {
      if (m && typeof m === 'object' && isStr(m.id) && isStr(m.b64) && m.b64.length > 0) media.push(m);
      else skippedMedia++;
    }
  }
  return { data, deleted, device: isStr(obj.device) ? obj.device : '', skipped, media, skippedMedia, exportedAt: isStr(obj.exportedAt) ? obj.exportedAt : null };
}

/** Нужно ли напомнить о резервной копии: есть записи и копии не было 30 дней */
export const BACKUP_REMIND_DAYS = 30;
export function backupDue({ hasData, lastBackup, snoozedUntil }, nowMs = Date.now()) {
  if (!hasData) return false;
  if (snoozedUntil && nowMs < snoozedUntil) return false;
  if (!lastBackup) return true;
  return nowMs - lastBackup >= BACKUP_REMIND_DAYS * 86400000;
}

/* ================= Цикл ================= */

export const CYCLE_DEFAULTS = { cycleLen: 28, periodLen: 5, remindDays: 2, planMarks: false };
export const CYCLE_HISTORY_N = 6; // по скольким последним циклам считать среднее
export const CYCLE_HORIZON_DAYS = 92; // прогноз примерно на 3 месяца
export const CYCLE_FLOWS = { light: 'Слабо', medium: 'Средне', heavy: 'Сильно' };
export const CYCLE_SYMPTOMS = { pain: 'Боль', fatigue: 'Усталость', headache: 'Головная боль' };
export const CYCLE_MOODS = { good: 'Хорошее', normal: 'Обычное', bad: 'Плохое' };

const clampInt = (v, lo, hi, def) => {
  const n = Math.round(Number(v));
  return Number.isFinite(n) && n >= lo && n <= hi ? n : def;
};

export function normalizeCycleSettings(s = {}) {
  const o = s && typeof s === 'object' ? s : {};
  return {
    cycleLen: clampInt(o.cycleLen, 20, 45, CYCLE_DEFAULTS.cycleLen),
    periodLen: clampInt(o.periodLen, 2, 10, CYCLE_DEFAULTS.periodLen),
    remindDays: [0, 1, 2, 3].includes(Number(o.remindDays)) ? Number(o.remindDays) : CYCLE_DEFAULTS.remindDays,
    planMarks: o.planMarks === true,
  };
}

/** Запись дня пуста — её можно удалить */
export function isEmptyCycleDay(r) {
  return !r || (!r.period && !r.flow && !(r.symptoms && r.symptoms.length) && !r.mood && !(r.note && r.note.trim()));
}

/** Отмеченные дни → эпизоды месячных [{ start, end, len }] по возрастанию */
export function periodEpisodes(days) {
  const keys = days.filter((d) => d && d.period && fromKey(d.date)).map((d) => d.date).sort();
  const out = [];
  for (const k of keys) {
    const last = out[out.length - 1];
    if (last && daysBetween(last.end, k) === 1) { last.end = k; last.len++; }
    else if (!last || last.end !== k) out.push({ start: k, end: k, len: 1 });
  }
  return out;
}

/**
 * Средние длины цикла и месячных по последним циклам.
 * Пока измеренных циклов меньше двух — значения из настроек.
 */
export function cycleStats(episodes, settings, today) {
  const st = normalizeCycleSettings(settings);
  const past = episodes.filter((e) => e.start <= today);
  const lengths = [];
  for (let i = 1; i < past.length; i++) {
    const n = daysBetween(past[i - 1].start, past[i].start);
    if (n >= 15 && n <= 60) lengths.push(n);
  }
  const lastLens = lengths.slice(-CYCLE_HISTORY_N);
  const periods = past.slice(-CYCLE_HISTORY_N).map((e) => e.len);
  const avg = (a) => Math.round(a.reduce((x, y) => x + y, 0) / a.length);
  const fromData = lastLens.length >= 2;
  return {
    cycleLen: fromData ? avg(lastLens) : st.cycleLen,
    periodLen: periods.length >= 2 ? Math.min(10, Math.max(1, avg(periods))) : st.periodLen,
    fromData,
    measured: lastLens.length,
  };
}

/**
 * Прогноз от последних месячных: день цикла, ожидаемые месячные,
 * фертильные дни и овуляция (за 14 дней до следующих месячных) — примерно.
 */
export function cycleForecast(days, settings, today, horizon = CYCLE_HORIZON_DAYS) {
  const episodes = periodEpisodes(days);
  const stats = cycleStats(episodes, settings, today);
  const empty = { episodes, stats, last: null, cycleDay: null, next: null, lateDays: 0, expected: new Set(), fertile: new Set(), ovulation: new Set() };
  const last = [...episodes].reverse().find((e) => e.start <= today);
  if (!last) return empty;
  const { cycleLen, periodLen } = stats;
  const limit = addDays(today, horizon);
  const marked = new Set(days.filter((d) => d.period).map((d) => d.date));
  const expected = new Set();
  const fertile = new Set();
  const ovulation = new Set();
  const starts = [];
  for (let k = 1; k < 40; k++) {
    const s = addDays(last.start, k * cycleLen);
    if (s > limit) break;
    starts.push(s);
  }
  const firstStart = starts[0] || addDays(last.start, cycleLen);
  const lateDays = Math.max(0, daysBetween(firstStart, today));
  for (const s of starts) {
    for (let i = 0; i < periodLen; i++) {
      const d = addDays(s, i);
      if (d >= today && d <= limit && !marked.has(d)) expected.add(d);
    }
  }
  // Фертильные дни — для текущего и будущих циклов
  for (const s of [firstStart, ...starts.slice(1), addDays(starts[starts.length - 1] || firstStart, cycleLen)]) {
    const ov = addDays(s, -14);
    if (ov <= last.end) continue;
    for (let i = -5; i <= 1; i++) {
      const d = addDays(ov, i);
      if (d > last.end && d <= limit && !marked.has(d) && !expected.has(d)) (i === 0 ? ovulation : fertile).add(d);
    }
  }
  const next = starts.find((s) => s >= today) || null;
  return {
    episodes, stats, last,
    cycleDay: daysBetween(last.start, today) + 1,
    next: lateDays > 0 ? firstStart : next,
    lateDays,
    expected, fertile, ovulation,
  };
}

/** История циклов, новые сверху: начало, конец, длительность месячных и длина цикла */
export function cycleHistory(episodes) {
  return episodes.map((e, i) => ({
    ...e,
    cycleLen: i + 1 < episodes.length ? daysBetween(e.start, episodes[i + 1].start) : null,
  })).reverse();
}

const cycleDay = (map, date) => map.get(date) || { id: date, date, period: false, symptoms: [] };

/**
 * Изменения отметок. map — Map(date → запись дня). Возвращает { put: [...], del: [ids] }
 * или { error }. Исходные записи не меняются.
 */
export function cycleMarkStart(map, date, periodLen) {
  const put = [];
  for (let i = 0; i < periodLen; i++) {
    const d = addDays(date, i);
    const r = cycleDay(map, d);
    if (!r.period) put.push({ ...r, period: true });
  }
  return { put, del: [] };
}

export function cycleMarkEnd(map, date) {
  const marked = [...map.values()].filter((r) => r.period).map((r) => r.date).sort();
  const eps = periodEpisodes([...map.values()]);
  const inside = eps.find((e) => e.start <= date && date <= e.end);
  const put = [];
  const del = [];
  if (inside) {
    for (let d = addDays(date, 1); d <= inside.end; d = addDays(d, 1)) {
      const r = { ...map.get(d), period: false, flow: null };
      if (isEmptyCycleDay(r)) del.push(d); else put.push(r);
    }
    return { put, del };
  }
  const before = [...eps].reverse().find((e) => e.end < date && daysBetween(e.start, date) <= 14);
  if (!before) return { error: marked.length ? 'Рядом нет отмеченного начала. Сначала нажмите «Начались».' : 'Сначала отметьте день начала — «Начались».' };
  for (let d = addDays(before.end, 1); d <= date; d = addDays(d, 1)) put.push({ ...cycleDay(map, d), period: true });
  return { put, del };
}

export function cycleToggleDay(map, date) {
  const r = cycleDay(map, date);
  const next = r.period ? { ...r, period: false, flow: null } : { ...r, period: true };
  return isEmptyCycleDay(next) ? { put: [], del: map.has(date) ? [date] : [] } : { put: [next], del: [] };
}

/**
 * Пора ли напомнить о месячных: за remindDays дней (1–3) до ожидаемого начала, один раз.
 * Возвращает дату ожидаемого начала или null.
 */
export function cycleReminderDue(forecast, settings, today, firedFor = null) {
  const st = normalizeCycleSettings(settings);
  if (!st.remindDays || !forecast.next || forecast.lateDays > 0) return null;
  const left = daysBetween(today, forecast.next);
  if (left < 1 || left > st.remindDays) return null;
  return firedFor === forecast.next ? null : forecast.next;
}

/** Ограничение попыток кода: после 5 неверных — пауза 1 минута */
export const PIN_MAX_FAILS = 5;
export const PIN_LOCK_MS = 60_000;
export function pinAfterFail(state, nowMs) {
  const fails = (state?.fails || 0) + 1;
  return fails >= PIN_MAX_FAILS ? { fails: 0, until: nowMs + PIN_LOCK_MS } : { fails, until: state?.until || 0 };
}
export function pinLockedFor(state, nowMs) {
  return state?.until && nowMs < state.until ? Math.ceil((state.until - nowMs) / 1000) : 0;
}

/* ================= Дни рождения ================= */

export const BIRTHDAY_REMIND_MIN = 9 * 60; // напоминание в 09:00 (или при первом открытии позже)
const MONTH_DAYS = [31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];

export function isLeapYear(y) {
  return (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0;
}

/** Есть ли такое число в месяце (29 февраля допустимо — оно бывает) */
export function isValidBirthDay(day, month) {
  const d = Number(day), m = Number(month);
  if (!Number.isInteger(d) || !Number.isInteger(m) || m < 1 || m > 12) return false;
  return d >= 1 && d <= MONTH_DAYS[m - 1];
}

/**
 * Проверка записи. Возвращает текст ошибки или ''.
 * Год необязателен; если указан — 1900…текущий и согласован с 29 февраля.
 */
export function birthdayError({ name, day, month, year }, now = new Date()) {
  if (!normalizeTitle(name)) return 'Введите имя.';
  if (!isValidBirthDay(day, month)) return `В ${MONTHS_PREP[Number(month) - 1] || 'этом месяце'} нет ${Number(day)}-го числа.`;
  if (year !== null && year !== undefined && year !== '') {
    const y = Number(year);
    if (!Number.isInteger(y) || y < 1900 || y > now.getFullYear()) return `Год рождения — от 1900 до ${now.getFullYear()}.`;
    if (Number(month) === 2 && Number(day) === 29 && !isLeapYear(y)) return `${y} год не високосный: 29 февраля в нём не было.`;
  }
  return '';
}

export const MONTHS_PREP = ['январе', 'феврале', 'марте', 'апреле', 'мае', 'июне', 'июле', 'августе', 'сентябре', 'октябре', 'ноябре', 'декабре'];

/**
 * Приходится ли день рождения на дату key.
 * Повтор каждый год; 29 февраля в невисокосный год отмечается 28 февраля.
 */
export function birthdayOn(b, key) {
  const d = fromKey(key);
  if (!b || !d) return false;
  const m = d.getMonth() + 1, day = d.getDate();
  if (Number(b.month) !== m) return false;
  if (Number(b.day) === day) return true;
  return m === 2 && Number(b.day) === 29 && day === 28 && !isLeapYear(d.getFullYear());
}

/** Дни рождения на дату, по имени */
export function birthdaysOn(list, key) {
  return sortBirthdaysByName(list.filter((b) => birthdayOn(b, key)));
}

export function sortBirthdaysByName(list) {
  return [...list].sort((a, b) => a.name.localeCompare(b.name, 'ru'));
}

/** Группы по месяцам: январь → декабрь, внутри — по числу, затем по имени. Пустые месяцы пропускаются. */
export function groupBirthdaysByMonth(list) {
  const groups = [];
  for (let m = 1; m <= 12; m++) {
    const items = list.filter((b) => Number(b.month) === m)
      .sort((a, b) => (a.day - b.day) || a.name.localeCompare(b.name, 'ru'));
    if (items.length) groups.push({ month: m, title: MONTHS_NOM[m - 1], items });
  }
  return groups;
}

/** «12 марта» */
export function formatBirthDate(b) {
  return `${Number(b.day)} ${MONTHS_GEN[Number(b.month) - 1]}`;
}

/** Ключ отметки «напоминание показано» */
export function birthdayReminderKey(b, kind, key) {
  return `bd:${b.id}:${kind}:${key}`;
}

/**
 * Напоминания о днях рождения, которые пора показать: с 09:00 (или при первом открытии позже)
 * — «завтра» за день до события и «сегодня» в сам день. Только записи с галочкой.
 */
export function dueBirthdayReminders(list, now = new Date(), fired = new Set()) {
  if (now.getHours() * 60 + now.getMinutes() < BIRTHDAY_REMIND_MIN) return [];
  const today = toKey(now);
  const tomorrow = addDays(today, 1);
  const out = [];
  for (const b of list) {
    if (!b.remind) continue;
    if (birthdayOn(b, today) && !fired.has(birthdayReminderKey(b, 'today', today))) out.push({ b, kind: 'today' });
    if (birthdayOn(b, tomorrow) && !fired.has(birthdayReminderKey(b, 'tomorrow', today))) out.push({ b, kind: 'tomorrow' });
  }
  return out.sort((x, y) => (x.kind === y.kind ? x.b.name.localeCompare(y.b.name, 'ru') : x.kind === 'today' ? -1 : 1));
}

/** Проверка записи из файла копии */
export function validBirthdayRecord(r) {
  return !!r && typeof r === 'object' && typeof r.id === 'string' && r.id
    && typeof r.name === 'string' && normalizeTitle(r.name) !== ''
    && isValidBirthDay(r.day, r.month);
}

/** Привести запись из файла к виду хранилища */
export function normalizeBirthday(r) {
  const y = Number(r.year);
  return {
    id: r.id,
    name: normalizeTitle(r.name),
    day: Number(r.day),
    month: Number(r.month),
    year: Number.isInteger(y) && y >= 1900 && y <= 2100 ? y : null,
    note: typeof r.note === 'string' ? r.note.trim() : '',
    remind: r.remind === true,
    createdAt: Number(r.createdAt) || 0,
    ...(Number(r._mt) > 0 ? { _mt: Number(r._mt) } : {}),
  };
}

/* ================= Папки заметок ================= */

export function sortFolders(folders) {
  return [...folders].sort((a, b) => (a.order - b.order) || a.name.localeCompare(b.name, 'ru'));
}

/** Заметки выбранной папки: 'all' — все, 'none' — без папки, иначе id папки */
export function notesInFolder(notes, folder, folders = []) {
  const ids = new Set(folders.map((f) => f.id));
  // «Все» — заметки, которые не лежат ни в одной папке
  if (!folder || folder === 'all' || folder === 'none') return notes.filter((n) => !n.folderId || !ids.has(n.folderId));
  return notes.filter((n) => n.folderId === folder);
}

export function folderNameError(name, folders, exceptId = null) {
  const v = normalizeTitle(name);
  if (!v) return 'Введите название папки.';
  if (folders.some((f) => f.id !== exceptId && f.name.toLocaleLowerCase('ru') === v.toLocaleLowerCase('ru'))) return 'Папка с таким названием уже есть.';
  return '';
}

/* ================= Производственный календарь (Республика Татарстан) ================= */
// Источники: постановления Правительства РФ о переносе выходных на 2026 и 2027 годы
// (на 2027 — № 1187 от 17.09.2026), Указ Раиса РТ от 17.01.2026 № 17 (даты Ураза- и Курбан-байрама 2026),
// закон РТ о праздничных днях (День Республики — 30 августа, День Конституции РТ — 6 ноября).
// kind: 'holiday' — праздник, 'off' — выходной по переносу, 'work' — рабочая суббота/воскресенье.
// rt: true — республиканский праздник Татарстана.
const NY = (y) => Object.fromEntries([1, 2, 3, 4, 5, 6, 7, 8].map((d) => [`${y}-01-0${d}`,
  { kind: 'holiday', name: d === 1 ? 'Новый год' : d === 7 ? 'Рождество Христово' : 'Новогодние каникулы' }]));
export const PROD_CALENDAR = {
  ...NY(2026),
  '2026-01-09': { kind: 'off', name: 'Выходной день', note: 'перенос с 3 января' },
  '2026-02-23': { kind: 'holiday', name: 'День защитника Отечества' },
  '2026-03-08': { kind: 'holiday', name: 'Международный женский день' },
  '2026-03-09': { kind: 'off', name: 'Выходной день', note: 'перенос с 8 марта' },
  '2026-03-20': { kind: 'holiday', name: 'Ураза-байрам', rt: true },
  '2026-05-01': { kind: 'holiday', name: 'Праздник Весны и Труда' },
  '2026-05-09': { kind: 'holiday', name: 'День Победы' },
  '2026-05-11': { kind: 'off', name: 'Выходной день', note: 'перенос с 9 мая' },
  '2026-05-27': { kind: 'holiday', name: 'Курбан-байрам', rt: true },
  '2026-06-12': { kind: 'holiday', name: 'День России' },
  '2026-08-30': { kind: 'holiday', name: 'День Республики Татарстан', rt: true },
  '2026-11-04': { kind: 'holiday', name: 'День народного единства' },
  '2026-11-06': { kind: 'holiday', name: 'День Конституции Республики Татарстан', rt: true },
  '2026-12-31': { kind: 'off', name: 'Выходной день', note: 'перенос с 4 января' },
  ...NY(2027),
  '2027-02-20': { kind: 'work', name: 'Рабочая суббота', note: 'выходной перенесён на 22 февраля' },
  '2027-02-22': { kind: 'off', name: 'Выходной день', note: 'перенос с 20 февраля' },
  '2027-02-23': { kind: 'holiday', name: 'День защитника Отечества' },
  '2027-03-08': { kind: 'holiday', name: 'Международный женский день' },
  // Даты на 2027 — по таблице владельца (см. переданные материалы проекта)
  '2027-03-09': { kind: 'holiday', name: 'Ураза-байрам', rt: true },
  '2027-05-01': { kind: 'holiday', name: 'Праздник Весны и Труда' },
  '2027-05-03': { kind: 'off', name: 'Выходной день', note: 'перенос с 1 мая' },
  '2027-05-09': { kind: 'holiday', name: 'День Победы' },
  '2027-05-10': { kind: 'off', name: 'Выходной день', note: 'перенос с 9 мая' },
  '2027-05-16': { kind: 'holiday', name: 'Курбан-байрам', rt: true },
  '2027-06-12': { kind: 'holiday', name: 'День России' },
  '2027-06-14': { kind: 'off', name: 'Выходной день', note: 'перенос с 12 июня' },
  '2027-08-30': { kind: 'holiday', name: 'День Республики Татарстан', rt: true },
  '2027-11-04': { kind: 'holiday', name: 'День народного единства' },
  '2027-11-05': { kind: 'off', name: 'Выходной день', note: 'перенос со 2 января' },
  '2027-11-06': { kind: 'holiday', name: 'День Конституции Республики Татарстан', rt: true },
  '2027-12-31': { kind: 'off', name: 'Выходной день', note: 'перенос с 3 января' },
};

/* ---------- Годы без официальных данных ---------- */
// Официально внесённые годы (с переносами по постановлениям Правительства РФ и указам Раиса РТ).
// Для остальных лет — только праздники с постоянной датой по закону; переносы и даты
// Ураза- и Курбан-байрама добавляются после официального утверждения.
export const PROD_OFFICIAL_YEARS = [2026, 2027];

export function fixedProdYear(y) {
  const out = { ...NY(y) };
  const fed = [['02-23', 'День защитника Отечества'], ['03-08', 'Международный женский день'], ['05-01', 'Праздник Весны и Труда'],
    ['05-09', 'День Победы'], ['06-12', 'День России'], ['11-04', 'День народного единства']];
  for (const [md, name] of fed) out[`${y}-${md}`] = { kind: 'holiday', name };
  out[`${y}-08-30`] = { kind: 'holiday', name: 'День Республики Татарстан', rt: true };
  out[`${y}-11-06`] = { kind: 'holiday', name: 'День Конституции Республики Татарстан', rt: true };
  return out;
}

const prodCache = new Map();
function prodYear(y) {
  if (!prodCache.has(y)) {
    prodCache.set(y, PROD_OFFICIAL_YEARS.includes(y)
      ? Object.fromEntries(Object.entries(PROD_CALENDAR).filter(([k]) => k.startsWith(y + '-')))
      : fixedProdYear(y));
  }
  return prodCache.get(y);
}

/** День по производственному календарю: { off: нерабочий ли, entry: запись календаря или null } */
export function prodDay(key) {
  const entry = prodYear(Number(key.slice(0, 4)))[key] || null;
  const weekend = weekdayIndex(key) >= 5;
  const off = entry ? entry.kind !== 'work' : weekend;
  return { off, entry };
}

/* ================= Поля заметок по виду папки ================= */
export const NOTE_KINDS = {
  movie: { label: 'Фильм', fields: [['title', 'Название фильма', 'line'], ['desc', 'Описание', 'area']] },
  recipe: { label: 'Рецепт', fields: [['title', 'Название', 'line'], ['products', 'Продукты', 'area'], ['recipe', 'Рецепт', 'area'], ['url', 'Ссылка на сайт рецепта', 'url']] },
};

/** Вид папки: заданный явно или по названию («Фильмы», «Кино», «Рецепты») */
export function folderKind(folder) {
  if (!folder) return null;
  if (folder.kind === 'plain') return null;
  if (NOTE_KINDS[folder.kind]) return folder.kind;
  const n = String(folder.name || '').toLocaleLowerCase('ru');
  if (/фильм|кино|сериал/.test(n)) return 'movie';
  if (/рецеп/.test(n)) return 'recipe';
  return null;
}

/** Текст заметки из полей — его видят поиск, список и старые версии приложения */
export function composeNoteText(kind, f = {}) {
  const v = (k) => String(f[k] || '').trim();
  if (kind === 'movie') return [v('title'), v('desc')].filter(Boolean).join('\n');
  if (kind === 'recipe') {
    const parts = [v('title')];
    if (v('products')) parts.push('Продукты:\n' + v('products'));
    if (v('recipe')) parts.push('Рецепт:\n' + v('recipe'));
    if (v('url')) parts.push('Ссылка: ' + v('url'));
    return parts.filter(Boolean).join('\n');
  }
  return v('text');
}

/** Поля из обычного текста (для заметок, написанных до появления полей) */
export function parseNoteFields(kind, text = '') {
  const t = String(text).replace(/\r/g, '');
  const [first, ...restLines] = t.split('\n');
  const rest = restLines.join('\n').trim();
  if (kind === 'movie') return { title: (first || '').trim(), desc: rest };
  if (kind === 'recipe') {
    const out = { title: (first || '').trim(), products: '', recipe: '', url: '' };
    let body = rest;
    const um = body.match(/(?:^|\n)Ссылка:\s*(\S+)\s*$/);
    if (um) { out.url = um[1]; body = body.slice(0, um.index).trim(); }
    else { const bare = body.match(/(?:^|\n)(https?:\/\/\S+)\s*$/); if (bare) { out.url = bare[1]; body = body.slice(0, bare.index).trim(); } }
    const pm = body.match(/^Продукты:\n?([\s\S]*?)(?:\nРецепт:\n?([\s\S]*))?$/);
    if (pm) { out.products = (pm[1] || '').trim(); out.recipe = (pm[2] || '').trim(); }
    else { const rm = body.match(/^Рецепт:\n?([\s\S]*)$/); out.recipe = (rm ? rm[1] : body).trim(); }
    return out;
  }
  return { text: t };
}

/** Адрес ссылки: без протокола добавляем https:// */
export function normalizeUrl(u) {
  const s = String(u || '').trim();
  if (!s) return '';
  return /^https?:\/\//i.test(s) ? s : 'https://' + s;
}

/* ================= Рецепты ================= */

/** Согласованный набор групп рецептов (встроенный справочник, порядок важен) */
export const RECIPE_GROUPS = ['Супы', 'Салаты и закуски', 'Блюда из мяса и птицы', 'Блюда из рыбы и морепродуктов', 'Выпечка', 'Десерты', 'Завтраки', 'Гарниры и овощные блюда', 'Напитки'];

/** Нормализация поискового запроса: лишние пробелы и регистр */
export function normalizeQuery(s) {
  return String(s || '').trim().replace(/\s+/g, ' ').toLocaleLowerCase('ru');
}

/**
 * Поиск и фильтр рецептов. Ищется только название (подстрока, без регистра).
 * group — группа или 'all'. Поиск сочетается с группой.
 */
export function filterRecipes(recipes, query, group = 'all') {
  const q = normalizeQuery(query);
  return recipes.filter((r) => {
    if (group !== 'all' && !(r.groups || []).includes(group)) return false;
    return !q || normalizeQuery(r.title).includes(q);
  });
}

/** Непустые группы в порядке справочника (пустые группы в ленте фильтров не показываются) */
export function usedRecipeGroups(recipes) {
  const used = new Set(recipes.flatMap((r) => r.groups || []));
  return RECIPE_GROUPS.filter((g) => used.has(g));
}

/** Проверка записи рецепта. Возвращает текст ошибки или ''. */
export function recipeError({ title }) {
  if (!normalizeTitle(title)) return 'Введите название рецепта.';
  return '';
}

/**
 * Разбор строк ингредиентов из редактора: каждая строка «Название — количество».
 * Количество сохраняется исходной строкой (originalAmount); числовой разбор — при добавлении в покупки.
 */
export function parseIngredientsText(text) {
  return String(text || '').split('\n')
    .map((line) => line.trim())
    .filter(Boolean)
    .map((line) => {
      const m = line.match(/^(.*?)\s+[—–-]\s+(.+)$/);
      return m
        ? { name: m[1].trim(), originalAmount: m[2].trim() }
        : { name: line, originalAmount: '' };
    });
}

/** Сроки жизни записи рецепта: новые сверху */
export function sortRecipes(recipes) {
  return [...recipes].sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
}

/* ================= Ингредиенты → покупки ================= */

/**
 * Разбор строки количества: «500 г», «1,5 кг», «2 шт.», «100 мл», «3 ст. л.».
 * Возвращает { normalizedQty, normalizedUnit } или null для неточных («по вкусу», «щепотка»).
 * normalizedUnit: 'г' | 'мл' | 'шт' | прочая строка единицы в нижнем регистре.
 * Граммы и миллилитры — в базовых единицах (кг → г × 1000, л → мл × 1000).
 */
export function parseAmount(original) {
  const s = String(original || '').trim().replace(/\s+/g, ' ');
  if (!s) return null;
  const m = s.match(/^(\d+(?:[.,]\d+)?)\s*(.*)$/);
  if (!m) return null;
  const qty = Number(m[1].replace(',', '.'));
  if (!Number.isFinite(qty) || qty <= 0) return null;
  const unitRaw = m[2].trim().toLocaleLowerCase('ru');
  const unit = unitRaw.replace(/\.$/, '');
  if (['г', 'гр', 'грамм', 'грамма'].includes(unit)) return { normalizedQty: Math.round(qty), normalizedUnit: 'г' };
  if (['кг', 'килограмм', 'килограмма'].includes(unit)) return { normalizedQty: Math.round(qty * 1000), normalizedUnit: 'г' };
  if (['мл'].includes(unit)) return { normalizedQty: Math.round(qty), normalizedUnit: 'мл' };
  if (['л', 'литр', 'литра'].includes(unit)) return { normalizedQty: Math.round(qty * 1000), normalizedUnit: 'мл' };
  if (['шт', 'штук', 'штука', 'штуки'].includes(unit)) return { normalizedQty: qty, normalizedUnit: 'шт' };
  if (!unit) return { normalizedQty: qty, normalizedUnit: 'шт' }; // «2» — две штуки
  return { normalizedQty: qty, normalizedUnit: unit }; // «ст. л.», «пучок» — своя единица, складываем только с такой же
}

/** Нормализация названия продукта для объединения: регистр и лишние пробелы */
export function normalizeProductName(name) {
  return normalizeQuery(name);
}

/** Красивое количество без ошибок двоичного округления: 1500 г → «1,5 кг», 250 г → «250 г» */
export function formatAmount(qty, unit) {
  if (unit === 'г' && qty >= 1000) return `${String(qty / 1000).replace('.', ',')} кг`;
  if (unit === 'мл' && qty >= 1000) return `${String(qty / 1000).replace('.', ',')} л`;
  const n = String(Number.isInteger(qty) ? qty : String(qty).replace('.', ','));
  return `${n} ${unit}`;
}

/**
 * Объединение ингредиентов выбранных рецептов в позиции покупок.
 * Складываются только совместимые единицы; несовместимые остаются отдельными частями
 * одной позиции; неточные («по вкусу») не складываются. Разбивка по блюдам сохраняется
 * в recipeSources каждой позиции (снимок — дальнейшие правки рецепта её не меняют).
 * Возвращает [{ name, amount, recipeSources }].
 */
export function mergeRecipeIngredients(recipes, date, makeId) {
  const byProduct = new Map(); // normName → позиция
  for (const r of recipes) {
    for (const ing of r.ingredients || []) {
      const norm = normalizeProductName(ing.name);
      if (!norm) continue;
      if (!byProduct.has(norm)) {
        byProduct.set(norm, { name: ing.name.trim(), date, parts: new Map(), recipeSources: [] });
      }
      const pos = byProduct.get(norm);
      const src = {
        recipeId: r.id,
        recipeTitleSnapshot: r.title,
        ingredientNameSnapshot: ing.name,
        originalAmount: ing.originalAmount || '',
        normalizedQuantity: null,
        normalizedUnit: null,
      };
      const parsed = parseAmount(ing.originalAmount);
      if (parsed) {
        src.normalizedQuantity = parsed.normalizedQty;
        src.normalizedUnit = parsed.normalizedUnit;
        const key = parsed.normalizedUnit;
        const part = pos.parts.get(key) || { unit: key, qty: 0, count: 0 };
        part.qty = Math.round((part.qty + parsed.normalizedQty) * 1000) / 1000;
        part.count++;
        pos.parts.set(key, part);
      }
      pos.recipeSources.push(src);
    }
  }
  const out = [];
  for (const pos of byProduct.values()) {
    const amountParts = [...pos.parts.values()].map((p) => formatAmount(p.qty, p.unit));
    const fuzzyCount = pos.recipeSources.filter((s) => s.normalizedQuantity === null).length;
    if (fuzzyCount) amountParts.push([...new Set(pos.recipeSources.filter((s) => s.normalizedQuantity === null).map((s) => s.originalAmount || 'по вкусу'))].join(' + '));
    out.push({ id: makeId(), name: pos.name, amount: amountParts.join(' + '), date: pos.date, recipeSources: pos.recipeSources });
  }
  return out;
}

/** Пересчитать отображаемое количество позиции покупки по снимкам источников (после слияния) */
export function amountFromSources(recipeSources, date = null, makeId = () => 'x') {
  const byRecipe = new Map();
  for (const s of recipeSources) {
    if (!byRecipe.has(s.recipeId)) byRecipe.set(s.recipeId, { id: s.recipeId, title: s.recipeTitleSnapshot, ingredients: [] });
    byRecipe.get(s.recipeId).ingredients.push({ name: s.ingredientNameSnapshot, originalAmount: s.originalAmount });
  }
  const [pos] = mergeRecipeIngredients([...byRecipe.values()], date, makeId);
  return pos ? pos.amount : '';
}

/* ================= Публикация рецепта ================= */

/** Текст рецепта для «Поделиться»: название, ингредиенты, этапы (фото идёт файлом) */
export function recipeShareText(r) {
  const parts = [r.title];
  if (r.ingredients?.length) {
    parts.push('', 'Ингредиенты:', ...r.ingredients.map((i) => `— ${i.name}${i.originalAmount ? ' — ' + i.originalAmount : ''}`));
  }
  if (r.steps?.length) {
    parts.push('', 'Приготовление:', ...r.steps.map((s, n) => `${n + 1}. ${s}`));
  }
  return parts.join('\n');
}

/* ================= Фильмы ================= */

/** Начальные жанровые группы (пользователь может добавлять свои) */
export const MOVIE_BASE_GENRES = ['Триллеры', 'Ужасы', 'Комедии'];

export const MOVIE_STATUSES = { want: 'Хочу посмотреть', watched: 'Просмотрен' };

export const MOVIE_SORTS = ['added', 'watched', 'year', 'rating', 'genre'];

/** Поиск и фильтры фильмов: название (подстрока, без регистра), жанр, статус */
export function filterMovies(movies, { query = '', genre = 'all', status = 'all' } = {}) {
  const q = normalizeQuery(query);
  return movies.filter((m) => {
    if (status !== 'all' && m.status !== status) return false;
    if (genre !== 'all' && !(m.genres || []).includes(genre)) return false;
    return !q || normalizeQuery(m.title).includes(q);
  });
}

/** Все жанры для фильтров: базовые + пользовательские + использованные в фильмах, без дублей, по алфавиту */
export function allMovieGenres(movies, userGenres = []) {
  const set = new Set([...MOVIE_BASE_GENRES, ...userGenres.map((g) => g.name), ...movies.flatMap((m) => m.genres || [])]);
  return [...set].sort((a, b) => a.localeCompare(b, 'ru'));
}

/**
 * Все пять сортировок. Отсутствие даты/оценки — не ноль и не ошибка:
 * такие записи не исчезают и предсказуемо в конце соответствующей сортировки.
 */
export function sortMovies(movies, sort = 'added') {
  const list = [...movies];
  const byTitle = (a, b) => a.title.localeCompare(b.title, 'ru');
  const tail = (v) => (v === null || v === undefined || v === '' || v === 0);
  if (sort === 'watched') {
    return list.sort((a, b) => (tail(a.watchedDate) ? 1 : tail(b.watchedDate) ? -1 : String(b.watchedDate).localeCompare(String(a.watchedDate))) || byTitle(a, b));
  }
  if (sort === 'year') {
    return list.sort((a, b) => (tail(a.year) ? 1 : tail(b.year) ? -1 : b.year - a.year) || byTitle(a, b));
  }
  if (sort === 'rating') {
    return list.sort((a, b) => (tail(a.rating) ? 1 : tail(b.rating) ? -1 : b.rating - a.rating) || byTitle(a, b));
  }
  if (sort === 'genre') {
    // положение — по первому жанру из карточки; без жанра — в конец; внутри — по названию
    return list.sort((a, b) => {
      const ga = (a.genres || [])[0] || null, gb = (b.genres || [])[0] || null;
      if (!ga) return 1; if (!gb) return -1;
      return ga.localeCompare(gb, 'ru') || byTitle(a, b);
    });
  }
  return list.sort((a, b) => (b.addedAt || 0) - (a.addedAt || 0));
}

/** Проверка записи фильма. Возвращает текст ошибки или ''. */
export function movieError({ title }) {
  if (!normalizeTitle(title)) return 'Введите название фильма.';
  return '';
}

/** Проверка названия жанра: не пустое и без дублей (без учёта регистра) */
export function genreNameError(name, existing) {
  const v = normalizeTitle(name);
  if (!v) return 'Введите название жанра.';
  if (existing.some((g) => g.toLocaleLowerCase('ru') === v.toLocaleLowerCase('ru'))) return 'Такой жанр уже есть.';
  return '';
}

/* ================= Импорт по ссылке ================= */

/**
 * Проверка и нормализация адреса для импорта.
 * Разрешены только корректные http/https; предпочтителен https.
 * Возвращает нормализованный URL или null.
 */
export function validateImportUrl(input) {
  const s = String(input || '').trim();
  if (!s || s.length > 2048 || /\s/.test(s)) return null;
  try {
    const u = new URL(/^https?:\/\//i.test(s) ? s : 'https://' + s);
    if (u.protocol !== 'http:' && u.protocol !== 'https:') return null;
    if (!u.hostname.includes('.') && u.hostname !== 'localhost') return null;
    return u.href;
  } catch { return null; }
}

/** Кандидаты JSON-LD из HTML: массив разобранных объектов (без выполнения скриптов) */
export function jsonLdBlocks(html) {
  const out = [];
  const re = /<script[^>]*type\s*=\s*["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi;
  let m;
  while ((m = re.exec(html))) {
    try {
      const parsed = JSON.parse(m[1].replace(/<!--|-->/g, '').trim());
      out.push(...(Array.isArray(parsed) ? parsed : [parsed]));
    } catch { /* битый блок — пропускаем */ }
  }
  return out;
}

/** Разворачивает @graph и массивы в плоский список сущностей */
function* flattenLd(node) {
  if (!node || typeof node !== 'object') return;
  if (Array.isArray(node)) { for (const n of node) yield* flattenLd(n); return; }
  yield node;
  if (Array.isArray(node['@graph'])) { for (const n of node['@graph']) yield* flattenLd(n); }
}

const ldType = (e) => [].concat(e && e['@type'] || []).map((t) => String(t).toLowerCase());
const ldText = (v) => (typeof v === 'string' ? v : v && typeof v === 'object' && typeof v.name === 'string' ? v.name : '');
const ldImage = (v) => {
  if (!v) return '';
  if (typeof v === 'string') return v;
  if (Array.isArray(v)) return ldImage(v[0]);
  if (typeof v === 'object') return v.url || v.contentUrl || '';
  return '';
};

/** Сущность Schema.org Recipe из набора блоков (первая подходящая) */
export function recipeFromJsonLd(blocks) {
  for (const b of blocks) {
    for (const e of flattenLd(b)) {
      if (!ldType(e).includes('recipe')) continue;
      const ingredients = [].concat(e.recipeIngredient || e.ingredients || []).map(ldText).map((s) => s.trim()).filter(Boolean);
      const steps = [];
      const instr = e.recipeInstructions;
      if (typeof instr === 'string') steps.push(...instr.split('\n').map((s) => s.trim()).filter(Boolean));
      else if (Array.isArray(instr)) {
        for (const st of instr) {
          if (typeof st === 'string') steps.push(st.trim());
          else if (st && typeof st === 'object') {
            const t = ldText(st.text) || ldText(st.name);
            if (t && t.trim()) steps.push(t.trim());
            if (Array.isArray(st.itemListElement)) for (const sub of st.itemListElement) { const t2 = ldText(sub.text) || ldText(sub.name); if (t2 && t2.trim()) steps.push(t2.trim()); }
          }
        }
      }
      return {
        title: ldText(e.name).trim(),
        ingredients: ingredients.map((line) => {
          const m = line.match(/^(.*?)\s+[—–-]\s+(.+)$/);
          return m ? { name: m[1].trim(), originalAmount: m[2].trim() } : { name: line, originalAmount: '' };
        }),
        steps,
        imageUrl: ldImage(e.image),
      };
    }
  }
  return null;
}

/** Сущность Schema.org Movie из набора блоков */
export function movieFromJsonLd(blocks) {
  for (const b of blocks) {
    for (const e of flattenLd(b)) {
      if (!ldType(e).includes('movie')) continue;
      const y = String(e.datePublished || '').slice(0, 4);
      return {
        title: ldText(e.name).trim(),
        year: /^\d{4}$/.test(y) ? Number(y) : null,
        description: ldText(e.description).trim(),
        imageUrl: ldImage(e.image),
        genres: [].concat(e.genre || []).map(ldText).map((s) => s.trim()).filter(Boolean),
      };
    }
  }
  return null;
}

/** Open Graph метатеги: { property/name → content } */
export function openGraphTags(html) {
  const out = {};
  const re = /<meta\s+[^>]*>/gi;
  let m;
  while ((m = re.exec(html))) {
    const tag = m[0];
    const prop = (tag.match(/(?:property|name)\s*=\s*["']([^"']+)["']/i) || [])[1];
    const content = (tag.match(/content\s*=\s*["']([^"']*)["']/i) || [])[1];
    if (prop && content !== undefined) out[prop.toLowerCase()] = content;
  }
  return out;
}

/** Данные фильма из Open Graph */
export function movieFromOpenGraph(tags) {
  if (!tags['og:title']) return null;
  return {
    title: String(tags['og:title'] || '').trim(),
    year: null,
    description: String(tags['og:description'] || '').trim(),
    imageUrl: tags['og:image'] || '',
    genres: [],
  };
}

/** Санитизация текста из чужой страницы: убираем теги и опасные конструкции */
export function sanitizeText(s) {
  return String(s || '')
    .replace(/<(script|style|iframe|object|embed|form)[^>]*>[\s\S]*?<\/\1>/gi, ' ')
    .replace(/<[^>]*>/g, ' ')
    .replace(/javascript\s*:/gi, '')
    .replace(/\s+/g, ' ')
    .trim();
}

/* ================= Системные напоминания (Android) ================= */

/** Устойчивый числовой id уведомления из строкового ключа (31 бит, > 0) */
export function notificationId(key) {
  let h = 2166136261;
  for (let i = 0; i < key.length; i++) { h ^= key.charCodeAt(i); h = Math.imul(h, 16777619); }
  return (h >>> 1) || 1;
}

/**
 * Ближайшие напоминания для системных уведомлений Android на days дней вперёд.
 * Дело со временем и галочкой «Напомнить» — за REMIND_BEFORE_MIN минут.
 * День рождения — накануне в 9:00 и в день в 9:00 (локальное время устройства).
 * Возвращает [{ id, key, at: Date, title, body, date }] по времени, не больше max.
 */
export function upcomingReminders(tasks, birthdays, now, { days = 21, max = 120 } = {}) {
  const out = [];
  const today = toKey(now);
  const atTime = (iso, minutes) => { const d = fromKey(iso); d.setHours(0, minutes, 0, 0); return d; };
  for (let i = 0; i <= days; i++) {
    const iso = addDays(today, i);
    for (const t of tasks) {
      if (!t.remind || !t.time || !occursOn(t, iso) || isDoneOn(t, iso)) continue;
      const start = timeToMin(t.time);
      if (start === null) continue;
      const at = new Date(atTime(iso, start).getTime() - REMIND_BEFORE_MIN * 60000);
      if (at <= now) continue;
      const key = `task:${t.id}@${iso}`;
      out.push({ id: notificationId(key), key, at, title: 'Скоро начало', body: `${t.time} — ${t.title}`, date: iso });
    }
    for (const b of birthdays) {
      if (!b.remind) continue;
      if (birthdayOn(b, iso)) {
        for (const [kind, when] of [['eve', addDays(iso, -1)], ['today', iso]]) {
          const at = atTime(when, BIRTHDAY_REMIND_MIN);
          if (at <= now) continue;
          const key = `bd:${b.id}:${kind}@${when}`;
          out.push({
            id: notificationId(key), key, at,
            title: kind === 'today' ? 'День рождения сегодня' : 'Завтра день рождения',
            body: b.name, date: iso,
          });
        }
      }
    }
  }
  return out.sort((a, b) => a.at - b.at).slice(0, max);
}
