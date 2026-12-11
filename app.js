import * as db from './db.js';
import { createCycle } from './cycle.js';
import { createBirthdays } from './birthdays.js';
import { createCloud } from './cloud.js';
import {
  todayKey, fromKey, addDays, shiftPeriod, weekDays, monthGrid, sameMonth,
  formatLong, formatDayTitle, formatWeekTitle, formatMonthTitle, relativeLabel, plural,
  sortPurchases, normalizeTitle, sortNotes, orderForNewNote, orderForGroupTop, moveNote,
  filterNotes, layoutFor, weekdayIndex, WEEKDAYS, WEEKDAYS_SHORT,
  isTaskTime, gridSlots, dueReminders, reminderKey, REMIND_BEFORE_MIN, timeToMin, sortTasks, currentSlot, addMonths,
  occursOn, isDoneOn, isOverdue, vacationOn, vacationOverlaps, sortVacations, repeatLabel, formatRange, daysBetween,
  moveTarget, moveTargetLabel, planTaskMove, makeBackup, parseBackup, backupDue, BACKUP_STORES,
  sortFolders, notesInFolder, folderNameError, mergeSync, prodDay,
  NOTE_KINDS, folderKind, composeNoteText, parseNoteFields, normalizeUrl,
} from './logic.js';

const APP_VERSION = '2026.11.02-dr22';
const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

/* ================= Состояние ================= */

const SECTION_TITLES = { plan: 'План', shop: 'Покупки', notes: 'Заметки', cycle: 'Цикл', birthdays: 'Дни рождения' };
const SCALE_STEPS = [0.5, 0.6, 0.7, 0.8, 0.9, 1, 1.1, 1.2, 1.3, 1.4, 1.5]; // 50–150% с шагом 10%

const ui = {
  section: 'plan',
  mode: 'day',
  date: todayKey(),
  openNoteId: null,
  query: '',
  folder: 'all', // папка заметок: 'all' | 'none' | id
  scroll: {},
  returnMode: null, // откуда открыт день: 'week' | 'month'
  vac: null, // null | 'list' | id отпуска
  vacTab: 'time',
  showHidden: false,
  full: false, // страница дня на весь экран
};

// Откуда открыта страница дня на весь экран (не сохраняется между запусками)
let fullFrom = null;

const data = { purchases: [], notes: [], tasks: [], vacations: [], cycle: [], birthdays: [], noteFolders: [] };

let editing = null; // { id, isNewSession, persisted }
let saveTimer = null;
let saving = null; // Promise текущего сохранения
let dirty = false;
let saveFailed = false;
let seqCounter = 0;

/* ================= Хранение состояния интерфейса ================= */

const ls = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch {} },
  del(k) { try { localStorage.removeItem(k); } catch {} },
};
const ss = {
  get(k) { try { return sessionStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { sessionStorage.setItem(k, v); } catch {} },
};

function restoreUi() {
  // Состояние живёт в пределах сеанса вкладки: при складывании/раскрытии и перезагрузке
  // оно сохраняется, а при новом запуске приложение открывается на сегодняшнем дне.
  try {
    const s = JSON.parse(ss.get('planner.ui') || 'null');
    if (s) {
      if (SECTION_TITLES[s.section]) ui.section = s.section;
      if (['day', 'week', 'month'].includes(s.mode)) ui.mode = s.mode;
      if (fromKey(s.date)) ui.date = s.date;
      ui.openNoteId = s.openNoteId || null;
      ui.query = typeof s.query === 'string' ? s.query : '';
      ui.folder = typeof s.folder === 'string' ? s.folder : 'all';
      ui.scroll = s.scroll || {};
      ui.returnMode = ['week', 'month'].includes(s.returnMode) ? s.returnMode : null;
      ui.vac = null; // раздел «Отпуск» убран
      ui.vacTab = s.vacTab === 'free' ? 'free' : 'time';
      ui.showHidden = !!s.showHidden;
    }
  } catch {}
}

function persistUi() {
  ui.scroll[ui.section] = window.scrollY;
  ss.set('planner.ui', JSON.stringify(ui));
}

/* ================= Утилиты интерфейса ================= */

let toastTimer;
/**
 * Короткое сообщение внизу экрана.
 * undo — необязательная функция «Вернуть»: тогда сообщение висит дольше и с кнопкой.
 */
function toast(msg, undo = null) {
  const t = $('#toast');
  t.replaceChildren(el('span', { text: msg }));
  if (undo) {
    const b = el('button', { type: 'button', class: 'toast-action' }, 'Вернуть');
    b.addEventListener('click', async () => {
      clearTimeout(toastTimer);
      t.hidden = true;
      try {
        await undo();
        renderAll();
        toast('Возвращено');
      } catch {
        toast('Не удалось вернуть');
      }
    }, { once: true });
    t.append(b);
  }
  t.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (t.hidden = true), undo ? 7000 : 3200);
}

const deepCopy = (o) => JSON.parse(JSON.stringify(o));

/** Вернуть записи (снимки до изменения) в базу и в память */
async function restoreRecords(store, records) {
  if (!records.length) return;
  await db.putMany(store, records);
  for (const r of records) {
    const i = data[store].findIndex((x) => x.id === r.id);
    if (i >= 0) data[store][i] = r; else data[store].push(r);
  }
}

/** Удалить записи из базы и из памяти (для отмены созданных копий) */
async function removeRecords(store, ids) {
  if (!ids.length) return;
  await db.delMany(store, ids);
  data[store] = data[store].filter((x) => !ids.includes(x.id));
}

function renderAll() {
  renderPlan();
  renderDatebars();
  renderShopAll();
  renderNotesList();
  birthdays.render();
  updateBackupBanner();
}

function icon(name) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('class', 'ic');
  svg.setAttribute('aria-hidden', 'true');
  const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
  use.setAttribute('href', '#i-' + name);
  svg.appendChild(use);
  return svg;
}

function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === null || v === undefined || v === false) continue;
    if (k === 'class') node.className = v;
    else if (k === 'text') node.textContent = v;
    else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
    else node.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) if (c != null) node.append(c);
  return node;
}

function setupDialog(dlg) {
  // Enter в текстовом поле = «Сохранить», а не первая кнопка формы («Отмена»)
  dlg.addEventListener('keydown', (e) => {
    if (e.key !== 'Enter' || e.isComposing || !e.target.matches('input[type="text"]')) return;
    const ok = dlg.querySelector('button[value="ok"]');
    if (!ok) return;
    e.preventDefault();
    ok.form.requestSubmit(ok);
  });
  dlg.addEventListener('click', (e) => {
    if (e.target === dlg) dlg.close('cancel');
    if (e.target.closest('[data-close]')) dlg.close('cancel');
  });
}

function openDialog(dlg) {
  if (dlg.open) return;
  dlg.returnValue = '';
  dlg.showModal();
}

/** Подтверждение. Возвращает Promise<boolean> */
function confirmAction({ title, text, ok = 'Удалить', safe = false }) {
  const dlg = $('#dlgConfirm');
  $('#dlgConfirmTitle').textContent = title;
  $('#dlgConfirmText').textContent = text;
  $('#dlgConfirmOk').textContent = ok;
  $('#dlgConfirmOk').className = 'btn ' + (safe ? 'btn-primary' : 'btn-danger');
  openDialog(dlg);
  $('#dlgConfirmCancel').focus();
  return new Promise((resolve) => {
    dlg.addEventListener('close', () => resolve(dlg.returnValue === 'ok'), { once: true });
  });
}

/* ================= Компоновка по ширине ================= */

let lastLayout = null;
function updateLayout() {
  const root = document.documentElement;
  // Мелкий текст не должен переключать телефон на «широкую» раскладку — считаем не меньше обычного размера
  const rem = Math.max(parseFloat(getComputedStyle(root).fontSize) || 24, 24);
  const width = root.clientWidth || window.innerWidth;
  const layout = layoutFor(width, rem, 30);
  root.dataset.xl = String(width / rem >= 46);
  if (layout === lastLayout) return;
  const active = document.activeElement;
  const ratio = document.documentElement.scrollHeight > 0 ? window.scrollY / document.documentElement.scrollHeight : 0;
  lastLayout = layout;
  root.dataset.layout = layout;
  updatePhoneButton();
  // Сохраняем видимость поля ввода или позицию прокрутки при смене компоновки
  requestAnimationFrame(() => {
    if (active && /^(INPUT|TEXTAREA)$/.test(active.tagName)) {
      active.scrollIntoView({ block: 'nearest' });
    } else {
      window.scrollTo(0, ratio * document.documentElement.scrollHeight);
    }
  });
}

let layoutRaf = 0;
function scheduleLayout() {
  cancelAnimationFrame(layoutRaf);
  layoutRaf = requestAnimationFrame(updateLayout);
}

/* ================= Масштаб текста ================= */

/** Ближайший из трёх уровней (старые настройки 85–160% приводятся к ним) */
function nearestScale(s) {
  if (!(s >= 0.45 && s < 2)) return 1;
  return SCALE_STEPS.reduce((a, b) => (Math.abs(b - s) < Math.abs(a - s) ? b : a), 1);
}

function currentScale() {
  return nearestScale(parseFloat(ls.get('planner.scale')));
}

/** Применить и сразу сохранить размер — он остаётся до следующего изменения */
function applyScale(s) {
  s = nearestScale(s);
  document.documentElement.style.setProperty('--scale', s);
  ls.set('planner.scale', String(s));
  const pct = Math.round(s * 100);
  $('#scaleValue').textContent = pct + '%';
  $('#scaleFill').style.width = ((s - 0.5) / 1) * 100 + '%';
  $('#btnSmaller').disabled = s <= SCALE_STEPS[0] + 0.001;
  $('#btnBigger').disabled = s >= SCALE_STEPS[SCALE_STEPS.length - 1] - 0.001;
  $('#btnScaleReset').disabled = pct === 100;
  scheduleLayout();
}

function stepScale(dir) {
  const i = SCALE_STEPS.findIndex((x) => Math.abs(x - currentScale()) < 0.001);
  applyScale(SCALE_STEPS[Math.min(SCALE_STEPS.length - 1, Math.max(0, (i < 0 ? 5 : i) + dir))]);
}

/* ================= Тема оформления ================= */

const THEME_COLORS = { light: '#0B4F4A', dark: '#111514' };
let themeMq = null;

function currentThemeChoice() {
  const t = ls.get('planner.theme');
  return ['light', 'dark', 'system'].includes(t) ? t : 'light';
}

/** Применить тему: 'light' | 'dark' | 'system' (как в телефоне) и сохранить выбор */
function applyTheme(choice, save = true) {
  if (save) ls.set('planner.theme', choice);
  const dark = choice === 'dark' || (choice === 'system' && !!themeMq?.matches);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  $('meta[name="theme-color"]')?.setAttribute('content', THEME_COLORS[dark ? 'dark' : 'light']);
  $$('#themeOptions [data-theme-opt]').forEach((b) => {
    const on = b.dataset.themeOpt === choice;
    b.setAttribute('aria-checked', String(on));
    $('.theme-check', b).textContent = on ? '✓ выбрано' : '';
  });
}

function setupTheme() {
  themeMq = window.matchMedia ? matchMedia('(prefers-color-scheme: dark)') : null;
  themeMq?.addEventListener?.('change', () => { if (currentThemeChoice() === 'system') applyTheme('system', false); });
  applyTheme(currentThemeChoice(), false);
  $('#menuTheme').addEventListener('click', () => { $('#dlgMenu').close(); applyTheme(currentThemeChoice(), false); openDialog($('#dlgTheme')); });
  $('#themeOptions').addEventListener('click', (e) => {
    const b = e.target.closest('[data-theme-opt]');
    if (b) applyTheme(b.dataset.themeOpt);
  });
}

/* ================= Навигация ================= */

function setSection(section) {
  if (section === ui.section) return;
  // Уходим из раздела «Цикл» — он закрывается кодом
  if (ui.section === 'cycle') cycle.lock();
  ui.scroll[ui.section] = window.scrollY;
  ui.section = section;
  renderSection();
  persistUi();
  const y = ui.scroll[section] || 0;
  requestAnimationFrame(() => window.scrollTo(0, y));
}

function renderSection() {
  $$('.nav-btn').forEach((b) => {
    if (b.dataset.section === ui.section) b.setAttribute('aria-current', 'page');
    else b.removeAttribute('aria-current');
  });
  $$('.view').forEach((v) => (v.hidden = v.dataset.view !== ui.section));
  $('#pageTitle').textContent = SECTION_TITLES[ui.section];
  document.title = SECTION_TITLES[ui.section] + ' — Планировщик';
  if (ui.section === 'notes') renderNotes();
  if (ui.section === 'cycle') cycle.render();
  if (ui.section === 'birthdays') birthdays.render();
}

function setDate(key) {
  if (!fromKey(key)) return;
  ui.date = key;
  renderPlan();
  renderShopAll();
  renderDatebars();
  persistUi();
}

function setMode(mode) {
  fullFrom = null;
  ui.full = false;
  ui.mode = mode;
  ui.returnMode = null;
  ui.vac = null;
  renderPlan();
  renderDatebars();
  persistUi();
}

/* ================= Дата: панель и выбор ================= */

function renderDatebars() {
  const today = todayKey();
  $$('[data-datebar]').forEach((bar) => {
    const kind = bar.dataset.datebar;
    const mode = kind === 'plan' ? ui.mode : 'day';
    const main = $('.datebar-main', bar);
    const sub = $('.datebar-sub', bar);
    let subText = '';
    bar.classList.toggle('is-off', mode === 'day' && prodDay(ui.date).off);
    if (mode === 'day') {
      main.textContent = formatDayTitle(ui.date);
      subText = relativeLabel(ui.date);
    } else if (mode === 'week') {
      main.textContent = formatWeekTitle(ui.date);
      subText = weekDays(ui.date).includes(today) ? 'Текущая неделя' : '';
    } else {
      main.textContent = formatMonthTitle(ui.date);
      subText = sameMonth(ui.date, today) ? 'Текущий месяц' : '';
    }
    sub.textContent = subText;
    const names = { day: ['Предыдущий день', 'Следующий день'], week: ['Предыдущая неделя', 'Следующая неделя'], month: ['Предыдущий месяц', 'Следующий месяц'] }[mode];
    $('[data-shift="-1"]', bar).setAttribute('aria-label', names[0]);
    $('[data-shift="1"]', bar).setAttribute('aria-label', names[1]);
    $('[data-pick]', bar).setAttribute('aria-label', `Выбрать дату. Сейчас: ${formatLong(ui.date)}`);

  });
}

function setupDatebars() {
  $$('[data-datebar]').forEach((bar) => {
    const kind = bar.dataset.datebar;
    bar.addEventListener('click', (e) => {
      const shift = e.target.closest('[data-shift]');
      if (shift) {
        const mode = kind === 'plan' ? ui.mode : 'day';
        setDate(shiftPeriod(ui.date, mode, Number(shift.dataset.shift)));
        return;
      }
      if (e.target.closest('[data-tomorrow]')) {
        openDay(addDays(todayKey(), 1));
        return;
      }
      if (e.target.closest('[data-today]')) {
        if (kind === 'plan') openDay(todayKey());
        else setDate(todayKey());
        return;
      }
      if (e.target.closest('[data-pick]')) pickDate();
    });
  });
}

const hiddenDate = el('input', { type: 'date', class: 'visually-hidden', tabindex: '-1', 'aria-hidden': 'true' });
hiddenDate.addEventListener('change', () => {
  if (hiddenDate.value) setDate(hiddenDate.value);
});

function pickDate() {
  hiddenDate.value = ui.date;
  try {
    if (typeof hiddenDate.showPicker !== 'function') throw new Error('no picker');
    hiddenDate.showPicker();
  } catch {
    const dlg = $('#dlgDate');
    $('#dateInput').value = ui.date;
    openDialog(dlg);
    dlg.addEventListener('close', () => {
      const v = $('#dateInput').value;
      if (dlg.returnValue === 'ok' && v) setDate(v);
    }, { once: true });
  }
}

/* ================= Покупки ================= */

function purchasesFor(date) {
  return sortPurchases(data.purchases.filter((p) => p.date === date));
}

function nextSeq() {
  const maxSeq = [...data.purchases, ...data.tasks].reduce((m, p) => Math.max(m, p.seq || 0), 0);
  seqCounter = Math.max(Date.now(), maxSeq + 1, seqCounter + 1);
  return seqCounter;
}

const shopWidgets = [];

function buildShopWidget(container) {
  const kind = container.dataset.shop;
  const titleId = `shopTitle-${kind}`;
  const inputId = `shopInput-${kind}`;
  const title = el('h2', { class: 'shop-title', id: titleId });
  const count = el('span', { class: 'shop-count' });
  const input = el('input', {
    type: 'text', id: inputId, placeholder: 'Что купить?', autocomplete: 'off', enterkeyhint: 'done', maxlength: '300',
    'aria-label': 'Новая покупка',
  });
  const addBtn = el('button', { type: 'submit', class: 'btn btn-primary', 'aria-label': 'Добавить покупку' }, icon('plus'), el('span', { class: 'add-label', text: 'Добавить' }));
  const form = el('form', { class: 'add-form', autocomplete: 'off' }, input, addBtn);
  const empty = el('p', { class: 'shop-empty', text: 'На эту дату покупок пока нет' });
  const list = el('ul', { class: 'shop-list', 'aria-labelledby': titleId });
  const finish = el('button', { type: 'button', class: 'btn btn-danger-outline shop-finish' }, icon('check'), el('span', { text: 'Покупки окончены' }));

  const section = el('section', { class: 'card shop-card', 'aria-labelledby': titleId },
    el('div', { class: 'shop-head' }, title, count), form, empty, list, finish);
  container.append(section);

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const t = normalizeTitle(input.value);
    if (!t) {
      input.focus();
      toast('Введите название покупки');
      return;
    }
    input.value = '';
    input.focus();
    const ok = await addPurchase(ui.date, t);
    if (!ok && !input.value) input.value = t;
  });

  list.addEventListener('change', (e) => {
    const cb = e.target.closest('input[type="checkbox"][data-id]');
    if (cb) toggleBought(cb.dataset.id, cb.checked);
  });
  list.addEventListener('click', (e) => {
    const b = e.target.closest('button[data-act]');
    if (!b) return;
    if (b.dataset.act === 'menu') purchaseMenu(b.dataset.id, b);
  });
  finish.addEventListener('click', finishPurchases);

  const w = { kind, title, count, empty, list, finish, input };
  shopWidgets.push(w);
  return w;
}

function renderShopWidget(w) {
  const items = purchasesFor(ui.date);
  const rel = relativeLabel(ui.date);
  w.title.textContent = w.kind === 'plan' ? 'Покупки' : `Список на ${formatLong(ui.date)}`;
  const left = items.filter((i) => !i.bought).length;
  w.count.textContent = items.length
    ? (left ? `Осталось: ${left} из ${items.length}` : `Всё куплено (${items.length})`)
    : (w.kind === 'shop' && rel ? rel : '');
  w.empty.hidden = items.length > 0;
  w.finish.hidden = items.length === 0;

  const focused = document.activeElement;
  const focusKey = focused && w.list.contains(focused) ? `${focused.dataset.act || 'cb'}:${focused.dataset.id}` : null;

  w.list.replaceChildren();
  let dividerShown = false;
  for (const p of items) {
    if (p.bought && !dividerShown && left > 0) {
      w.list.append(el('li', { class: 'shop-divider', 'aria-hidden': 'true', text: 'Куплено' }));
      dividerShown = true;
    }
    const cbId = `pc-${w.kind}-${p.id}`;
    const name = el('span', { class: 'shop-name' }, el('span', { class: 'shop-text', text: p.title }));
    if (p.bought) name.append(el('span', { class: 'bought-label', text: '✓ Куплено' }));
    const li = el('li', { class: 'shop-item' + (p.bought ? ' is-bought' : '') },
      // Отмечается только квадратик слева; нажатие на текст ничего не меняет
      el('div', { class: 'shop-row' },
        el('label', { class: 'shop-check', for: cbId },
          el('input', { type: 'checkbox', id: cbId, 'data-id': p.id, checked: p.bought, 'aria-label': `${p.title}${p.bought ? ', куплено' : ''}` }),
          el('span', { class: 'box', 'aria-hidden': 'true' }, icon('check'))),
        name),
      el('button', { type: 'button', class: 'icon-btn', 'data-act': 'menu', 'data-id': p.id, 'aria-label': `Действия: ${p.title}`, 'aria-haspopup': 'dialog' }, icon('more')),
    );
    w.list.append(li);
  }
  // Восстанавливаем фокус после перестройки списка
  if (focusKey) {
    const [act, id] = focusKey.split(':');
    const target = act === 'cb' ? w.list.querySelector(`input[data-id="${CSS.escape(id)}"]`) : w.list.querySelector(`button[data-act="${act}"][data-id="${CSS.escape(id)}"]`);
    target?.focus({ preventScroll: false });
  }
}

function renderShopAll() {
  shopWidgets.forEach(renderShopWidget);
}

function afterPurchasesChange() {
  renderShopAll();
  renderPlanIndicators();
}

async function addPurchase(date, title) {
  const item = { id: db.uid(), date, title, bought: false, seq: nextSeq(), createdAt: Date.now() };
  try {
    await db.put('purchases', item);
    data.purchases.push(item);
    afterPurchasesChange();
    return true;
  } catch {
    toast('Не удалось сохранить покупку');
    return false;
  }
}

async function toggleBought(id, bought) {
  const p = data.purchases.find((x) => x.id === id);
  if (!p) return;
  const next = { ...p, bought };
  try {
    await db.put('purchases', next);
    Object.assign(p, next);
  } catch {
    toast('Не удалось сохранить отметку');
  }
  afterPurchasesChange();
}

function purchaseMenu(id, opener) {
  const p = data.purchases.find((x) => x.id === id);
  if (!p) return;
  const dlg = $('#dlgItem');
  $('#dlgItemName').textContent = p.title;
  openDialog(dlg);
  dlg.addEventListener('close', () => {
    if (dlg.returnValue === 'edit') editPurchase(id);
    else if (dlg.returnValue === 'del') deletePurchase(id);
    else opener?.focus();
  }, { once: true });
}

function editPurchase(id) {
  const p = data.purchases.find((x) => x.id === id);
  if (!p) return;
  const dlg = $('#dlgEditPurchase');
  const input = $('#editPurchaseInput');
  const err = $('#editPurchaseError');
  input.value = p.title;
  err.hidden = true;
  openDialog(dlg);
  input.focus();
  input.select();
  const onSubmit = (e) => {
    const submitter = e.submitter;
    if (submitter && submitter.value === 'cancel') return;
    if (!normalizeTitle(input.value)) {
      e.preventDefault();
      err.hidden = false;
      input.focus();
    }
  };
  const form = $('#formEditPurchase');
  form.addEventListener('submit', onSubmit);
  dlg.addEventListener('close', async () => {
    form.removeEventListener('submit', onSubmit);
    const t = normalizeTitle(input.value);
    if (dlg.returnValue !== 'ok' || !t || t === p.title) return;
    try {
      await db.put('purchases', { ...p, title: t });
      p.title = t;
      afterPurchasesChange();
    } catch {
      toast('Не удалось сохранить название');
    }
  }, { once: true });
}

async function deletePurchase(id) {
  const p = data.purchases.find((x) => x.id === id);
  if (!p) return;
  const ok = await confirmAction({ title: 'Удалить покупку?', text: `«${p.title}» будет удалена из списка на ${formatLong(p.date)}.`, ok: 'Удалить' });
  if (!ok) return;
  const before = deepCopy(p);
  try {
    await db.del('purchases', id);
    data.purchases = data.purchases.filter((x) => x.id !== id);
    afterPurchasesChange();
    toast('Покупка удалена', () => restoreRecords('purchases', [before]));
  } catch {
    toast('Не удалось удалить покупку');
  }
}

/**
 * «Покупки окончены»: купленное удаляется, а некупленное можно перенести
 * на завтра (с прошедшего дня — на сегодня) или на выбранную дату.
 */
async function finishPurchases() {
  const date = ui.date;
  const items = data.purchases.filter((p) => p.date === date);
  if (!items.length) return;
  const left = sortPurchases(items.filter((p) => !p.bought));

  let action = 'drop';
  let target = null;
  if (!left.length) {
    const ok = await confirmAction({
      title: 'Завершить покупки?',
      text: `Всё куплено. Список за ${formatLong(date)} будет очищен.`,
      ok: 'Очистить список',
    });
    if (!ok) return;
  } else {
    const r = await finishDialog(date, left);
    if (!r) return;
    ({ action, target } = r);
  }

  const before = deepCopy(items);
  const toDelete = action === 'move' ? items.filter((p) => p.bought) : items;
  const moved = action === 'move' ? left.map((p) => ({ ...p, date: target, seq: nextSeq() })) : [];
  try {
    if (moved.length) await db.putMany('purchases', moved);
    if (toDelete.length) await db.delMany('purchases', toDelete.map((p) => p.id));
    const delIds = new Set(toDelete.map((p) => p.id));
    data.purchases = data.purchases.filter((p) => !delIds.has(p.id));
    for (const m of moved) Object.assign(data.purchases.find((p) => p.id === m.id), m);
    afterPurchasesChange();
    const undo = () => restoreRecords('purchases', before);
    if (moved.length) {
      const n = moved.length;
      toast(`${n} ${plural(n, ['покупка перенесена', 'покупки перенесены', 'покупок перенесено'])} ${moveTargetLabel(target)}`, undo);
    } else toast('Список покупок очищен', undo);
  } catch {
    toast('Не удалось завершить покупки');
  }
}

/** Диалог завершения покупок. Возвращает { action: 'move'|'drop', target } или null */
function finishDialog(date, left) {
  const dlg = $('#dlgFinish');
  const err = $('#finishError');
  const dateIn = $('#finishDate');
  const auto = moveTarget(date);
  const n = left.length;
  const names = left.slice(0, 4).map((p) => p.title).join(', ') + (n > 4 ? ` и ещё ${n - 4}` : '');
  $('#dlgFinishText').textContent = `Не ${plural(n, ['куплена', 'куплены', 'куплено'])} ${n} ${plural(n, ['покупка', 'покупки', 'покупок'])}: ${names}. Купленное будет удалено.`;
  $('#finishMove span').textContent = `Перенести некупленное ${moveTargetLabel(auto)}`;
  dateIn.value = addDays(auto, 1);
  dateIn.min = todayKey();
  err.hidden = true;
  openDialog(dlg);
  $('#finishMove').focus();

  const form = $('#formFinish');
  const checkDate = () => {
    const v = dateIn.value;
    if (!fromKey(v)) return 'Выберите дату.';
    if (v === date) return 'Выберите другую дату — покупки и так на этом дне.';
    return null;
  };
  const onSubmit = (e) => {
    if (e.submitter?.value !== 'date') return;
    const msg = checkDate();
    if (msg) { e.preventDefault(); err.textContent = msg; err.hidden = false; dateIn.focus(); }
  };
  form.addEventListener('submit', onSubmit);
  return new Promise((resolve) => {
    dlg.addEventListener('close', () => {
      form.removeEventListener('submit', onSubmit);
      const v = dlg.returnValue;
      if (v === 'move') resolve({ action: 'move', target: auto });
      else if (v === 'date' && !checkDate()) resolve({ action: 'move', target: dateIn.value });
      else if (v === 'drop') resolve({ action: 'drop' });
      else resolve(null);
    }, { once: true });
  });
}

/* ================= План ================= */

function renderPlan() {
  document.documentElement.dataset.dayfull = String(ui.full && ui.mode === 'day');
  const split = $('#planSplit');
  split.dataset.mode = ui.mode;
  $$('#modeSwitch button').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.mode === ui.mode)));
  $('#dayTasks').hidden = ui.mode !== 'day';
  $('#weekList').hidden = ui.mode !== 'week';
  $('#monthView').hidden = ui.mode !== 'month';
  const details = ui.mode !== 'day';
  $('#dayDetailsTitle').hidden = !details;
  $('#detailTasks').hidden = !details;
  if (details) {
    const rel = relativeLabel(ui.date);
    $('#dayDetailsTitle').textContent = formatDayTitle(ui.date) + (rel ? ` · ${rel}` : '');
  }
  const full = ui.full && ui.mode === 'day';
  const back = $('#btnBackPeriod');
  back.hidden = !full;
  if (full) {
    const f = fullFrom || {};
    $('span', back).textContent = f.vac ? 'Отпуск' : f.mode === 'week' ? 'Неделя' : f.mode === 'month' ? 'Месяц' : 'Назад';
    const rel = relativeLabel(ui.date);
    $('#dayTasksTitle').textContent = formatDayTitle(ui.date) + (rel ? ` · ${rel}` : '');
  } else {
    $('#dayTasksTitle').textContent = 'План на день';
  }
  renderTasks();
  renderHolStrip($('#dayHoliday'), ui.date);
  renderBdStrip($('#dayBirthdays'), ui.date);
  if (details) { renderHolStrip($('#detailHoliday'), ui.date); renderBdStrip($('#detailBirthdays'), ui.date); }
  renderPlanIndicators();
}

function summarize(date) {
  const items = purchasesFor(date);
  const d = tasksOn(date);
  return {
    items, total: items.length, bought: items.filter((i) => i.bought).length,
    tasks: d.visible, tasksDone: d.visible.filter((t) => isDoneOn(t, date)).length, vac: d.vac,
  };
}

/** Строка праздника / переноса / рабочей субботы по производственному календарю */
function holidayText(e) {
  if (!e) return null;
  const pre = '';
  if (e.kind === 'holiday') return { title: 'Праздник: ', text: e.name + (e.rt && !/Татарстан/.test(e.name) ? ' · Татарстан' : '') + pre };
  return { title: e.name, text: (e.note ? ' · ' + e.note : '') + pre };
}
function renderHolStrip(box, date) {
  const { entry } = prodDay(date);
  const t = holidayText(entry);
  box.hidden = !t;
  box.classList.toggle('is-work', entry?.kind === 'work');
  if (!t) { box.replaceChildren(); return; }
  box.replaceChildren(icon('star'), el('span', {}, el('b', { text: t.title }), t.text));
}

/** Строка «День рождения: …» для дня */
function renderBdStrip(box, date) {
  const list = birthdays.on(date);
  box.hidden = list.length === 0;
  if (!list.length) { box.replaceChildren(); return; }
  box.replaceChildren(icon('cake'), el('span', {},
    el('b', { text: list.length === 1 ? 'День рождения: ' : 'Дни рождения: ' }),
    list.map((b) => b.name).join(', ')));
}

function renderPlanIndicators() {
  if (ui.vac) return;
  if (ui.mode === 'week') renderWeek();
  if (ui.mode === 'month') renderMonth();
}

function renderWeek() {
  const list = $('#weekList');
  const today = todayKey();
  const focusedDate = list.contains(document.activeElement) ? document.activeElement.dataset.date : null;
  list.replaceChildren();
  for (const d of weekDays(ui.date)) {
    const s = summarize(d);
    const name = `${WEEKDAYS[weekdayIndex(d)]}, ${formatLong(d).replace(/ \d{4}$/, '')}`;
    const sum = el('span', { class: 'week-day-sum' });
    const pd = prodDay(d);
    const ht = holidayText(pd.entry);
    if (ht) sum.append(el('span', { class: 'week-hol' + (pd.entry.kind === 'work' ? ' is-work' : '') }, icon('star'), el('span', { text: (pd.entry.kind === 'holiday' ? pd.entry.name : ht.title + ht.text) })));
    const bds = birthdays.on(d);
    if (bds.length) sum.append(el('span', { class: 'week-bd' }, icon('cake'), el('span', { text: bds.map((b) => b.name).join(', ') })));
    // В неделе — только дела со временем; дела без времени видны в дневном плане
    const timed = importantFirst(s.tasks.filter((t) => isTaskTime(t.time)));
    if (timed.length) {
      const ul = el('span', { class: 'week-tasks' });
      for (const t of timed.slice(0, 4)) {
        const done = isDoneOn(t, d);
        const over = isOverdue(t, d);
        ul.append(el('span', { class: 'week-task' + (done ? ' is-done' : '') + (over ? ' is-overdue' : '') + (t.important ? ' is-important' : '') },
          t.important ? el('span', { class: 'imp-mark' }, icon('flag')) : null,
          el('b', { text: t.time.replace(/^0/, '') }), ' ', t.title + (done ? ' ✓' : over ? ' — не выполнено' : '')));
      }
      if (timed.length > 4) ul.append(el('span', { class: 'week-task', text: `и ещё ${timed.length - 4}` }));
      sum.append(ul);
    }
    if (s.total) {
      sum.append(el('span', { class: 'week-shop', text: `${s.total} ${plural(s.total, ['покупка', 'покупки', 'покупок'])}` + (s.bought ? `, куплено ${s.bought}` : '') }));
    }
    if (!timed.length && !s.total && !bds.length && !ht) sum.append(s.tasks.length ? 'Дела без времени — в плане дня' : 'Записей нет');
    const tags = el('span', { class: 'week-tags' });
    if (d === today) tags.append(el('span', { class: 'tag', text: 'Сегодня' }));
    if (s.vac) tags.append(el('span', { class: 'tag tag-vac', text: 'Отпуск' }));
    const btn = el('button', { type: 'button', class: 'week-day' + (s.vac ? ' is-vac' : '') + (pd.off ? ' is-off' : ''), 'data-date': d, 'aria-pressed': String(d === ui.date) },
      el('span', { class: 'week-day-name', text: name }), tags, sum);
    btn.addEventListener('click', () => openDay(d));
    list.append(btn);
  }
  if (focusedDate) list.querySelector(`[data-date="${focusedDate}"]`)?.focus();
}

function renderMonth() {
  const grid = $('#monthGrid');
  const today = todayKey();
  const marks = cycle.planMarks();
  $('#monthMarkLegend').hidden = !marks;
  const focusedDate = grid.contains(document.activeElement) ? document.activeElement.dataset.date : null;
  grid.replaceChildren();
  for (const week of monthGrid(ui.date)) {
    for (const d of week) {
      if (!sameMonth(d, ui.date)) {
        grid.append(el('span', { class: 'month-cell is-empty', 'aria-hidden': 'true' }));
        continue;
      }
      const s = summarize(d);
      const day = fromKey(d).getDate();
      const labelParts = [formatLong(d)];
      if (d === today) labelParts.push('сегодня');
      if (s.vac) labelParts.push('отпуск');
      if (s.tasks.length) labelParts.push(`выполнено ${s.tasksDone} из ${s.tasks.length} ${plural(s.tasks.length, ['дела', 'дел', 'дел'])}`);
      if (s.total) labelParts.push(`${s.total} ${plural(s.total, ['покупка', 'покупки', 'покупок'])}`);
      const bds = birthdays.on(d);
      if (bds.length) labelParts.push((bds.length === 1 ? 'день рождения: ' : 'дни рождения: ') + bds.map((b) => b.name).join(', '));
      const pd = prodDay(d);
      if (pd.entry?.kind === 'holiday') labelParts.push('праздник: ' + pd.entry.name);
      else if (pd.entry?.kind === 'off') labelParts.push('выходной, ' + pd.entry.note);
      else if (pd.entry?.kind === 'work') labelParts.push('рабочая суббота');
      else if (pd.off) labelParts.push('выходной');
      const marked = marks?.has(d);
      if (marked) labelParts.push('отмечен кружком');
      const btn = el('button', {
        type: 'button',
        class: 'month-cell' + (d === today ? ' is-today' : '') + (s.vac ? ' is-vac' : '') + (pd.off ? ' is-off' : '') + (pd.entry?.kind === 'work' ? ' is-workday' : ''),
        'data-date': d, 'aria-pressed': String(d === ui.date), 'aria-label': labelParts.join(', '),
      },
        el('span', { class: 'month-num', text: String(day) }),
        s.tasks.length ? el('span', { class: 'month-count', 'aria-hidden': 'true', text: `${s.tasksDone} из ${s.tasks.length}` }) : el('span', { class: 'month-count is-empty', 'aria-hidden': 'true' }),
        s.total ? el('span', { class: 'dot' + (s.bought === s.total ? ' is-done' : ''), 'aria-hidden': 'true' }) : el('span', { class: 'dot-space', 'aria-hidden': 'true' }),
        marked ? el('span', { class: 'plan-mark', 'aria-hidden': 'true' }) : null,
        bds.length ? el('span', { class: 'bd-mark', 'aria-hidden': 'true' }, icon('cake')) : null,
        pd.entry?.kind === 'holiday' ? el('span', { class: 'hol-mark', 'aria-hidden': 'true' }, icon('star')) : null);
      btn.addEventListener('click', () => openDay(d));
      grid.append(btn);
    }
  }
  if (focusedDate) grid.querySelector(`[data-date="${focusedDate}"]`)?.focus();
}

/* ================= Дела ================= */

/** Дела на дату: видимые и скрытые на время отпуска регулярные */
function tasksOn(date) {
  const all = data.tasks.filter((t) => t.date && occursOn(t, date));
  // Раздел «Отпуск» убран: все дела видны как обычно
  return { visible: sortTasks(all), hidden: [], vac: null };
}

function tasksFor(date) {
  return tasksOn(date).visible;
}

/** Открыть страницу дня на весь экран («Сегодня», день недели или месяца, день отпуска) */
function openDay(date) {
  // День открывается обычным экраном «День» (дата, кнопки, план и покупки).
  // Если пришли из недели или месяца — системная кнопка «Назад» вернёт туда.
  if (ui.mode !== 'day') {
    fullFrom = { mode: ui.mode, scroll: window.scrollY };
    try { history.pushState({ plannerDay: true }, ''); } catch {}
  }
  ui.full = false;
  ui.vac = null;
  ui.mode = 'day';
  ui.returnMode = null;
  gridRenderedFor = null;
  setDate(date);
  requestAnimationFrame(() => window.scrollTo(0, 0));
}

/** Вернуться из дня в неделю или месяц, откуда он открыт (системная кнопка «Назад») */
function closeDay() {
  if (!fullFrom) return;
  const from = fullFrom;
  fullFrom = null;
  ui.full = false;
  ui.mode = from.mode;
  renderPlan();
  renderDatebars();
  persistUi();
  requestAnimationFrame(() => window.scrollTo(0, from.scroll || 0));
}

function leaveDay() {
  if (history.state && history.state.plannerDay) history.back(); // закроется в popstate
  else closeDay();
}

let gridRenderedFor = null;

function taskItem(t, date, prefix) {
  const cbId = `tc-${prefix}-${t.id}-${date || 'free'}`;
  const done = date ? isDoneOn(t, date) : !!t.done;
  const over = date ? isOverdue(t, date) : false;
  const showTime = prefix === 'l' && t.time;
  const name = el('span', { class: 'shop-name' },
    t.important ? el('span', { class: 'imp-mark', title: 'Важное' }, icon('flag')) : null,
    showTime ? el('span', { class: 'task-time-chip', text: t.time.replace(/^0/, '') }) : null,
    el('span', { class: 'shop-text', text: t.title }));
  if (t.repeat) name.append(el('span', { class: 'task-meta', text: '↻ ' + repeatLabel(t.repeat, t.date) }));
  if (t.remind && t.time && !done) name.append(el('span', { class: 'task-remind' }, icon('bell'), el('span', { text: `Напомнить за ${REMIND_BEFORE_MIN} мин` })));
  if (done) name.append(el('span', { class: 'bought-label', text: '✓ Выполнено' }));
  else if (over) name.append(el('span', { class: 'overdue-label', text: '! Не выполнено' }));
  const aria = `${t.important ? 'Важное: ' : ''}${t.time ? t.time + ', ' : ''}${t.title}${done ? ', выполнено' : over ? ', не выполнено' : ''}${t.remind && t.time && !done ? ', с напоминанием' : ''}`;
  return el('li', { class: 'shop-item task-item' + (done ? ' is-bought' : '') + (over ? ' is-overdue' : '') + (t.important ? ' is-important' : '') },
    // Отмечается только квадратик слева; нажатие на текст ничего не меняет
    el('div', { class: 'shop-row' },
      el('label', { class: 'shop-check', for: cbId },
        el('input', { type: 'checkbox', id: cbId, 'data-task': t.id, 'data-date': date || '', checked: done, 'aria-label': aria }),
        el('span', { class: 'box', 'aria-hidden': 'true' }, icon('check'))),
      name),
    el('button', { type: 'button', class: 'icon-btn', 'data-task-menu': t.id, 'data-date': date || '', 'aria-label': `Действия: ${t.title}`, 'aria-haspopup': 'dialog' }, icon('more')),
  );
}

function focusKeyOf(root) {
  const f = document.activeElement;
  if (!f || !root.contains(f)) return null;
  if (f.dataset.task) return `[data-task="${CSS.escape(f.dataset.task)}"][data-date="${CSS.escape(f.dataset.date || '')}"]`;
  if (f.dataset.taskMenu) return `[data-task-menu="${CSS.escape(f.dataset.taskMenu)}"][data-date="${CSS.escape(f.dataset.date || '')}"]`;
  return f.id ? `#${CSS.escape(f.id)}` : null;
}

function scrollGridTo(slot) {
  const grid = $('#timeGrid');
  const row = slot ? grid.querySelector(`[data-slot="${slot}"]`) : null;
  if (!row) return false;
  if (!$('#dlgGrid').open) return false;
  requestAnimationFrame(() => { grid.scrollTop = Math.max(0, row.offsetTop - grid.offsetTop - 8); });
  return true;
}

/** Выезжающая панель «По часам»: сетка дня 9:00–19:00 */
function openGrid() {
  const dlg = $('#dlgGrid');
  const rel = relativeLabel(ui.date);
  $('#gridSub').textContent = formatDayTitle(ui.date) + (rel ? ` · ${rel}` : '');
  openDialog(dlg);
  const now = ui.date === todayKey() ? currentSlot() : null;
  const first = tasksFor(ui.date).find((t) => isTaskTime(t.time))?.time;
  $('#timeGrid').scrollTop = 0;
  scrollGridTo(now || first);
  $('#timeGrid').focus({ preventScroll: true });
}

function renderTasks() {
  const date = ui.date;
  const { visible: tasks, hidden, vac } = tasksOn(date);
  const done = tasks.filter((t) => isDoneOn(t, date)).length;
  $('#tasksCount').textContent = tasks.length
    ? `Выполнено ${done} из ${tasks.length}`
    : 'На этот день дел пока нет. Нажмите «+» или «По часам», чтобы добавить.';

  const over = tasks.filter((t) => isOverdue(t, date));
  const moveAll = $('#btnMoveOverdue');
  moveAll.hidden = over.length === 0;
  if (over.length) {
    $('span', moveAll).textContent = over.length === 1
      ? `Перенести невыполненное ${moveTargetLabel(moveTarget(date))}`
      : `Перенести невыполненные (${over.length}) ${moveTargetLabel(moveTarget(date))}`;
  }

  const card = $('#dayTasks');
  const fk = focusKeyOf(card);

  // Общий список: сверху невыполненные дела без времени (порядок добавления),
  // затем дела со временем по часам (выполненные остаются на месте),
  // в самом конце — выполненные дела без времени
  // Важные дела — в начале каждого из списков (без времени и по времени)
  const timedList = importantFirst(tasks.filter((t) => isTaskTime(t.time)));
  const untimedAll = tasks.filter((t) => !isTaskTime(t.time));
  const untimedOpen = importantFirst(untimedAll.filter((t) => !isDoneOn(t, date)));
  const untimedDone = untimedAll.filter((t) => isDoneOn(t, date));
  const listed = [...untimedOpen, ...timedList, ...untimedDone];
  $('#untimedBox').hidden = listed.length === 0;
  $('#untimedList').replaceChildren(...listed.map((t) => taskItem(t, date, 'l')));
  if ($('#dlgGrid').open) $('#gridSub').textContent = formatDayTitle(date) + (relativeLabel(date) ? ` · ${relativeLabel(date)}` : '');

  const grid = $('#timeGrid');
  const keepScroll = gridRenderedFor === date ? grid.scrollTop : null;
  const now = date === todayKey() ? currentSlot() : null;
  const bySlot = new Map();
  for (const t of importantFirst(tasks)) if (isTaskTime(t.time)) {
    if (!bySlot.has(t.time)) bySlot.set(t.time, []);
    bySlot.get(t.time).push(t);
  }
  grid.replaceChildren(...gridSlots([...bySlot.keys()]).map((slot) => {
    const items = bySlot.get(slot) || [];
    const hm = slot.replace(/^0/, '');
    const label = el('button', { type: 'button', class: 'slot-time', 'data-add-slot': slot, 'aria-label': `Добавить дело на ${hm}` }, el('span', { text: hm }));
    if (slot === now) label.append(el('span', { class: 'slot-now', text: 'сейчас' }));
    return el('div', { class: 'slot' + (slot.endsWith(':00') ? ' is-hour' : '') + (slot === now ? ' is-now' : '') + (items.length ? ' has-items' : ''), 'data-slot': slot },
      label, el('ul', { class: 'task-list' }, ...items.map((t) => taskItem(t, date, 'g'))));
  }));
  if (keepScroll !== null) grid.scrollTop = keepScroll;
  else grid.scrollTop = 0;
  gridRenderedFor = date;
  if (fk) card.querySelector(fk)?.focus();

  // Сводка дел выбранного дня для недели и месяца
  $('#detailList').replaceChildren(...(tasks.length
    ? tasks.map((t) => {
        const dn = isDoneOn(t, date), ov = isOverdue(t, date);
        return el('li', { class: 'detail-item' + (dn ? ' is-done' : '') + (ov ? ' is-overdue' : '') },
          el('span', { class: 'detail-time', text: t.time ? t.time.replace(/^0/, '') : '—' }),
          el('span', { class: 'detail-text', text: t.title + (dn ? ' (выполнено)' : ov ? ' (не выполнено)' : '') }));
      })
    : [el('li', { class: 'muted-strong', text: 'Дел нет' })]));
}

function afterTasksChange() {
  renderTasks();
  renderPlanIndicators();
}

function fillTimeSelect(sel, value) {
  sel.replaceChildren(el('option', { value: '', text: 'Без времени' }),
    ...gridSlots(isTaskTime(value) ? [value] : []).map((t) => el('option', { value: t, text: t.replace(/^0/, '') })));
  sel.value = isTaskTime(value) ? value : '';
}

function buildDayToggles() {
  const box = $('#taskDays');
  box.replaceChildren(...WEEKDAYS_SHORT.map((n, i) => el('button', { type: 'button', class: 'day-toggle', 'data-wd': String(i), 'aria-pressed': 'false', 'aria-label': WEEKDAYS[i] }, n)));
  box.addEventListener('click', (e) => {
    const b = e.target.closest('[data-wd]');
    if (b) b.setAttribute('aria-pressed', String(b.getAttribute('aria-pressed') !== 'true'));
  });
}

function syncRepeatFields() {
  const kind = $('#taskRepeat').value;
  $('#taskDaysField').hidden = kind !== 'days';
  $('#taskUntilField').hidden = !kind;
  $('#taskUntil').hidden = $('#taskUntilMode').value !== 'date';
  const d = fromKey($('#taskDate').value);
  const hint = $('#taskRepeatHint');
  if (kind === 'monthly' && d) {
    hint.hidden = false;
    hint.textContent = d.getDate() >= 29
      ? `Каждый месяц ${d.getDate()}-го. В месяцах без этого числа дело пропускается.`
      : `Каждый месяц ${d.getDate()}-го.`;
  } else hint.hidden = true;
  $('#taskDateLabel').textContent = kind ? 'Начало повторов' : 'Дата';
  $('#taskEditNote').hidden = !(kind && taskDialogState?.task?.repeat);
}

let taskDialogState = null;

/**
 * Диалог дела.
 * opts.task — изменить; opts.date — дата по умолчанию; opts.min/max — границы (отпуск);
 * opts.free — пункт свободного списка отпуска (только название).
 */
function taskDialog(opts = {}) {
  const { task = null, free = false } = opts;
  const dlg = $('#dlgTask');
  const input = $('#taskTitle');
  const err = $('#taskError');
  taskDialogState = { task };
  $('#dlgTaskTitle').textContent = task ? 'Изменить дело' : 'Новое дело';
  $('#dlgTaskDate').textContent = free ? 'Свободный список отпуска' : '';
  $('#dlgTaskDate').hidden = !free;
  $$('#formTask [data-dated]').forEach((n) => (n.hidden = free));
  input.value = task ? task.title : '';
  const dateIn = $('#taskDate');
  dateIn.value = task?.date || opts.date || ui.date;
  dateIn.min = opts.min || '';
  dateIn.max = opts.max || '';
  fillTimeSelect($('#taskTime'), task ? task.time : opts.time);
  $('#taskRemind').checked = !!task?.remind;
  $('#taskImportant').checked = !!task?.important;
  syncRemindField(free);
  const r = task?.repeat || null;
  $('#taskRepeat').value = r?.kind || '';
  // В отпуске — только разовые дела
  $('#taskRepeatField').hidden = free || !!opts.noRepeat;
  $$('#taskDays [data-wd]').forEach((b) => b.setAttribute('aria-pressed', String(!!r?.days?.includes(+b.dataset.wd) || (!r && fromKey(dateIn.value) && weekdayIndex(dateIn.value) === +b.dataset.wd))));
  $('#taskUntilMode').value = r?.until ? 'date' : '';
  $('#taskUntil').value = r?.until || '';
  err.hidden = true;
  syncRepeatFields();
  openDialog(dlg);
  input.focus();

  const form = $('#formTask');
  const read = () => {
    const title = normalizeTitle(input.value);
    if (!title) return { error: 'Введите название дела.' };
    if (free) return { title };
    const date = dateIn.value;
    if (!fromKey(date)) return { error: 'Укажите дату.' };
    if (opts.min && date < opts.min) return { error: `Дата должна быть не раньше ${formatLong(opts.min)}.` };
    if (opts.max && date > opts.max) return { error: `Дата должна быть не позже ${formatLong(opts.max)}.` };
    const time = isTaskTime($('#taskTime').value) ? $('#taskTime').value : null;
    const kind = $('#taskRepeatField').hidden ? '' : $('#taskRepeat').value;
    let repeat = null;
    if (kind) {
      repeat = { kind };
      if (kind === 'days') {
        repeat.days = $$('#taskDays [data-wd][aria-pressed="true"]').map((b) => +b.dataset.wd);
        if (!repeat.days.length) return { error: 'Выберите хотя бы один день недели.' };
      }
      if ($('#taskUntilMode').value === 'date') {
        const u = $('#taskUntil').value;
        if (!fromKey(u)) return { error: 'Укажите дату окончания повторов.' };
        if (u < date) return { error: 'Дата окончания не может быть раньше начала.' };
        repeat.until = u;
      }
    }
    const remind = !!time && $('#taskRemind').checked;
    const important = $('#taskImportant').checked;
    return { title, date, time, repeat, remind, important };
  };
  const onSubmit = (e) => {
    if (e.submitter && e.submitter.value === 'cancel') return;
    const v = read();
    if (v.error) {
      e.preventDefault();
      err.textContent = v.error;
      err.hidden = false;
      input.focus();
    }
  };
  form.addEventListener('submit', onSubmit);
  dlg.addEventListener('close', async () => {
    form.removeEventListener('submit', onSubmit);
    taskDialogState = null;
    if (dlg.returnValue !== 'ok') { opts.opener?.focus(); return; }
    const v = read();
    if (v.error) return;
    let next;
    if (free) {
      next = task ? { ...task, title: v.title, important: v.important } : { id: db.uid(), date: null, vacationId: opts.vacationId, title: v.title, time: null, done: false, important: v.important, seq: nextSeq(), createdAt: Date.now() };
    } else if (task) {
      next = { ...task, title: v.title, date: v.date, time: v.time, repeat: v.repeat, remind: v.remind, important: v.important };
      if (!v.repeat) { delete next.doneDates; delete next.skip; if (task.repeat) next.done = false; }
      else if (!task.repeat) { next.doneDates = task.done ? [task.date] : []; next.skip = []; delete next.done; }
    } else {
      next = { id: db.uid(), date: v.date, title: v.title, time: v.time, repeat: v.repeat, remind: v.remind, important: v.important, seq: nextSeq(), createdAt: Date.now() };
      if (v.repeat) { next.doneDates = []; next.skip = []; } else next.done = false;
    }
    if (!next.repeat) delete next.repeat;
    if (!next.remind) delete next.remind;
    if (!next.important) delete next.important;
    try {
      await db.put('tasks', next);
      const i = data.tasks.findIndex((x) => x.id === next.id);
      if (i >= 0) data.tasks[i] = next; else data.tasks.push(next);
      if (!task && !free && !ui.vac && v.date !== ui.date) setDate(v.date);
      if (!task) gridRenderedFor = null;
      afterTasksChange();
      checkReminders();
      if (!ui.vac && next.time && next.date === ui.date) scrollGridTo(next.time);
      toast(task ? 'Дело изменено' : 'Дело добавлено');
    } catch {
      toast('Не удалось сохранить дело');
    }
  }, { once: true });
}

async function toggleTask(id, date, done) {
  const t = data.tasks.find((x) => x.id === id);
  if (!t) return;
  const next = { ...t };
  if (t.repeat && date) {
    const set = new Set(t.doneDates || []);
    if (done) set.add(date); else set.delete(date);
    next.doneDates = [...set].sort();
  } else next.done = done;
  try {
    await db.put('tasks', next);
    Object.assign(t, next);
  } catch {
    toast('Не удалось сохранить отметку');
  }
  afterTasksChange();
}

/** Важные дела — в начало своего списка, порядок внутри групп сохраняется */
const importantFirst = (list) => [...list.filter((t) => t.important), ...list.filter((t) => !t.important)];

async function toggleImportant(t) {
  const next = { ...t };
  if (t.important) delete next.important; else next.important = true;
  try {
    await db.put('tasks', next);
    Object.assign(t, next);
    if (!next.important) delete t.important;
    afterTasksChange();
    toast(next.important ? 'Дело отмечено как важное' : 'Отметка «важное» снята');
  } catch {
    toast('Не удалось изменить дело');
  }
}

function taskMenu(id, date, opener) {
  const t = data.tasks.find((x) => x.id === id);
  if (!t) return;
  const dlg = $('#dlgTaskItem');
  $('#dlgTaskItemName').textContent = (t.time ? t.time.replace(/^0/, '') + ' — ' : '') + t.title + (t.repeat ? ` (↻ ${repeatLabel(t.repeat, t.date)})` : '');
  // Переносить можно невыполненное дело с датой (не из свободного списка отпуска)
  $('#taskMenuImp').replaceChildren(icon('flag'), el('span', { text: t.important ? 'Снять отметку «важное»' : 'Отметить как важное' }));
  $('#taskMenuImp .ic').classList.add('imp-flag');
  const moveBtn = $('#taskMenuMove');
  moveBtn.hidden = !date || isDoneOn(t, date);
  if (!moveBtn.hidden) $('span', moveBtn).textContent = `Перенести ${moveTargetLabel(moveTarget(date))}`;
  openDialog(dlg);
  dlg.addEventListener('close', () => {
    if (dlg.returnValue === 'move') moveTasks([[t, date]]);
    else if (dlg.returnValue === 'imp') toggleImportant(t);
    else if (dlg.returnValue === 'edit') {
      if (!t.date) taskDialog({ task: t, free: true, opener });
      else taskDialog({ task: t, opener });
    } else if (dlg.returnValue === 'del') deleteTask(id, date);
    else opener?.focus();
  }, { once: true });
}

/**
 * Перенос дел. pairs — [[дело, дата, с которой переносим], …].
 * Разовое дело меняет дату. У повторяющегося этот день пропускается,
 * а на новую дату создаётся разовая копия — остальные повторы не меняются.
 */
async function moveTasks(pairs) {
  if (!pairs.length) return;
  const before = [...new Map(pairs.map(([t]) => [t.id, deepCopy(t)])).values()];
  const { changed, created, targets, merged } = planTaskMove(pairs, data.tasks, new Date(),
    (t, target) => ({ id: db.uid(), date: target, title: t.title, time: t.time || null, done: false, seq: nextSeq(), createdAt: Date.now(), movedFrom: t.id, ...(t.remind ? { remind: true } : {}) }));
  try {
    await db.putMany('tasks', [...changed, ...created]);
    for (const c of changed) Object.assign(data.tasks.find((x) => x.id === c.id), c);
    data.tasks.push(...created);
    afterTasksChange();
    const where = targets.size === 1 ? moveTargetLabel([...targets][0]) : 'на следующие дни';
    const n = pairs.length;
    let msg = n === 1 ? `Дело перенесено ${where}` : `${n} ${plural(n, ['дело перенесено', 'дела перенесены', 'дел перенесено'])} ${where}`;
    if (merged && n === 1) msg = `Дело уже есть ${where}, этот день пропущен`;
    else if (merged) msg += `, без дублей`;
    toast(msg, async () => {
      await removeRecords('tasks', created.map((c) => c.id));
      await restoreRecords('tasks', before);
    });
  } catch {
    toast('Не удалось перенести');
  }
}

/** Невыполненные дела выбранного дня, которые уже просрочены */
function overdueOn(date) {
  return tasksFor(date).filter((t) => isOverdue(t, date));
}

async function deleteTask(id, date) {
  const t = data.tasks.find((x) => x.id === id);
  if (!t) return;
  let action = 'all';
  if (t.repeat && date) {
    const dlg = $('#dlgDelRepeat');
    $('#dlgDelRepeatText').textContent = `«${t.title}» — ${repeatLabel(t.repeat, t.date)}.`;
    $('#delRepeatFuture').hidden = date <= t.date;
    openDialog(dlg);
    $('#delRepeatCancel').focus();
    action = await new Promise((res) => dlg.addEventListener('close', () => res(dlg.returnValue), { once: true }));
    if (!['one', 'future', 'all'].includes(action)) return;
  } else {
    const where = t.date ? `из плана на ${formatLong(t.date)}` : 'из свободного списка отпуска';
    const ok = await confirmAction({ title: 'Удалить дело?', text: `«${t.title}» будет удалено ${where}.`, ok: 'Удалить' });
    if (!ok) return;
  }
  const before = deepCopy(t);
  try {
    if (action === 'one') {
      const next = { ...t, skip: [...new Set([...(t.skip || []), date])].sort() };
      await db.put('tasks', next);
      Object.assign(t, next);
    } else if (action === 'future') {
      const next = { ...t, repeat: { ...t.repeat, until: addDays(date, -1) } };
      await db.put('tasks', next);
      Object.assign(t, next);
    } else {
      await db.del('tasks', id);
      data.tasks = data.tasks.filter((x) => x.id !== id);
    }
    afterTasksChange();
    toast(action === 'one' ? 'Дело удалено на этот день' : action === 'future' ? 'Повторы удалены с этого дня' : 'Дело удалено',
      () => restoreRecords('tasks', [before]));
  } catch {
    toast('Не удалось удалить дело');
  }
}

function bindTaskList(root) {
  root.addEventListener('change', (e) => {
    const cb = e.target.closest('input[data-task]');
    if (cb) toggleTask(cb.dataset.task, cb.dataset.date || null, cb.checked);
  });
  root.addEventListener('click', (e) => {
    const b = e.target.closest('button[data-task-menu]');
    if (b) taskMenu(b.dataset.taskMenu, b.dataset.date || null, b);
  });
}

function bindTasks() {
  buildDayToggles();
  $('#taskRepeat').addEventListener('change', syncRepeatFields);
  $('#taskUntilMode').addEventListener('change', () => {
    syncRepeatFields();
    if ($('#taskUntilMode').value === 'date' && !$('#taskUntil').value) $('#taskUntil').value = addMonths($('#taskDate').value || ui.date, 1);
  });
  $('#taskDate').addEventListener('change', syncRepeatFields);
  $('#btnAddTask').addEventListener('click', (e) => taskDialog({ date: ui.date, opener: e.currentTarget }));
  $('#btnMoveOverdue').addEventListener('click', () => {
    const date = ui.date;
    moveTasks(overdueOn(date).map((t) => [t, date]));
  });
  $('#btnBackPeriod').addEventListener('click', leaveDay);
  window.addEventListener('popstate', () => { if (fullFrom) closeDay(); });
  // Нажатие на время (или на пустое место строки) — новое дело на это время
  $('#timeGrid').addEventListener('click', (e) => {
    if (e.target.closest('.task-item')) return;
    const b = e.target.closest('[data-add-slot]') || e.target.closest('.slot');
    if (!b) return;
    const slot = b.dataset.addSlot || b.dataset.slot;
    taskDialog({ date: ui.date, time: slot, opener: b.closest('.slot')?.querySelector('[data-add-slot]') || b });
  });
  $('#btnOpenDay').addEventListener('click', () => openDay(ui.date));
  $('#btnHours').addEventListener('click', openGrid);
  bindTaskList($('#dayTasks'));
  bindTaskList($('#dlgGrid'));
}

/* ================= Заметки ================= */

function setSaveStatus(state) {
  const s = $('#saveStatus');
  s.classList.toggle('is-error', state === 'error');
  s.replaceChildren();
  if (state === 'saving') s.append('Сохранение…');
  else if (state === 'saved') s.append(icon('check'), 'Сохранено');
  else if (state === 'error') {
    s.append(icon('warn'), 'Не удалось сохранить ');
    s.append(el('button', { type: 'button', class: 'btn btn-outline', onclick: () => doSave() }, 'Повторить'));
  }
}

function writeDraft() {
  if (!editing) return;
  ls.set('planner.draft', JSON.stringify({ id: editing.id, text: $('#noteText').value, isNew: !editing.persisted, ts: Date.now() }));
}

function clearDraft() {
  ls.del('planner.draft');
}

function onNoteInput() {
  if (!editing) return;
  writeDraft();
  const text = $('#noteText').value;
  if (!editing.persisted && !text.trim()) {
    dirty = false;
    setSaveStatus('');
    return;
  }
  dirty = true;
  setSaveStatus('saving');
  clearTimeout(saveTimer);
  saveTimer = setTimeout(doSave, 450);
}

async function doSave() {
  clearTimeout(saveTimer);
  if (saving) {
    await saving;
    if (!dirty) return;
  }
  if (!editing) return;
  const ed = editing;
  const text = $('#noteText').value;
  if (!ed.persisted && !text.trim()) {
    dirty = false;
    return;
  }
  const now = Date.now();
  let note = data.notes.find((n) => n.id === ed.id);
  const record = note
    ? { ...note, text, updatedAt: now }
    : { id: ed.id, text, pinned: false, order: orderForNewNote(data.notes), folderId: ed.folderId || null, createdAt: now, updatedAt: now };
  if (ed.kind && editing === ed && !$('#noteForm').hidden) { record.fields = readNoteForm(); record.fieldsKind = ed.kind; }
  dirty = false;
  setSaveStatus('saving');
  saving = (async () => {
    try {
      await db.put('notes', record);
      if (note) Object.assign(note, record);
      else data.notes.push(record);
      ed.persisted = true;
      saveFailed = false;
      if (editing === ed && $('#noteText').value === text) {
        setSaveStatus('saved');
        clearDraft();
      }
      renderNotesList();
      maybeShowUpdate();
    } catch {
      dirty = true;
      saveFailed = true;
      if (editing === ed) setSaveStatus('error');
    }
  })();
  await saving;
  saving = null;
  if (dirty && !saveFailed && editing === ed) {
    saveTimer = setTimeout(doSave, 450);
  }
}

async function flushSave() {
  clearTimeout(saveTimer);
  if (saving) await saving;
  if (dirty && editing) await doSave();
}

async function closeEditor() {
  await flushSave();
  const ed = editing;
  if (ed) {
    const text = $('#noteText').value;
    if (ed.isNewSession && ed.persisted && !text.trim()) {
      try {
        await db.del('notes', ed.id);
        data.notes = data.notes.filter((n) => n.id !== ed.id);
      } catch {}
    }
    clearDraft();
  }
  editing = null;
  ui.openNoteId = null;
  dirty = false;
  persistUi();
}

async function openNote(id) {
  if (editing && editing.id === id) return;
  await closeEditor();
  const note = data.notes.find((n) => n.id === id);
  if (!note) return;
  editing = { id, isNewSession: false, persisted: true };
  noteFormFor = null;
  ui.openNoteId = id;
  $('#noteText').value = note.text;
  setSaveStatus('');
  renderNotes();
  persistUi();
  focusEditor(false);
}

async function newNote() {
  await closeEditor();
  const id = db.uid();
  editing = { id, isNewSession: true, persisted: false, folderId: ui.folder !== 'all' && ui.folder !== 'none' ? ui.folder : null };
  noteFormFor = null;
  ui.openNoteId = id;
  $('#noteText').value = '';
  setSaveStatus('');
  renderNotes();
  persistUi();
  focusEditor(true);
}

function focusEditor(toEnd) {
  const ta = $('#noteForm').hidden ? $('#noteText') : $('#noteForm [data-field]');
  requestAnimationFrame(() => {
    ta.focus({ preventScroll: true });
    if (toEnd && ta.setSelectionRange && ta.type !== 'url') ta.setSelectionRange(ta.value.length, ta.value.length);
    if (document.documentElement.dataset.layout === 'narrow') window.scrollTo(0, 0);
  });
}

async function backToList() {
  const id = editing?.id;
  await closeEditor();
  renderNotes();
  if (id) requestAnimationFrame(() => $(`.note-open[data-id="${CSS.escape(id)}"]`)?.focus());
}

async function togglePin(id) {
  if (editing && editing.id === id) await flushSave();
  const note = data.notes.find((n) => n.id === id);
  if (!note) {
    toast('Сначала напишите текст заметки');
    return;
  }
  const pinned = !note.pinned;
  const others = data.notes.filter((n) => n.id !== id);
  const record = { ...note, pinned, order: orderForGroupTop(others, pinned) };
  try {
    await db.put('notes', record);
    Object.assign(note, record);
    toast(pinned ? 'Заметка закреплена' : 'Заметка откреплена');
  } catch {
    toast('Не удалось изменить закрепление');
  }
  renderNotes();
}

async function move(id, dir) {
  const changes = moveNote(folderNotes(), id, dir);
  if (!changes.length) return;
  const records = changes.map((c) => ({ ...data.notes.find((n) => n.id === c.id), order: c.order }));
  try {
    await db.putMany('notes', records);
    records.forEach((r) => Object.assign(data.notes.find((n) => n.id === r.id), r));
  } catch {
    toast('Не удалось изменить порядок');
  }
  renderNotesList();
  requestAnimationFrame(() => {
    const btn = $(`.note-card[data-id="${CSS.escape(id)}"] [data-act="${dir < 0 ? 'up' : 'down'}"]`);
    if (btn && !btn.disabled) btn.focus();
    else $(`.note-card[data-id="${CSS.escape(id)}"] .note-open`)?.focus();
  });
}

async function deleteCurrentNote() {
  if (!editing) return;
  const ed = editing;
  const exists = data.notes.some((n) => n.id === ed.id);
  if (!exists && !$('#noteText').value.trim()) {
    await backToList();
    return;
  }
  const ok = await confirmAction({ title: 'Удалить заметку?', text: 'Заметка будет удалена без возможности восстановления.', ok: 'Удалить' });
  if (!ok) return;
  clearTimeout(saveTimer);
  if (saving) await saving;
  const stored = data.notes.find((n) => n.id === ed.id);
  const before = stored ? { ...deepCopy(stored), text: $('#noteText').value } : null;
  try {
    if (exists || ed.persisted) await db.del('notes', ed.id);
    data.notes = data.notes.filter((n) => n.id !== ed.id);
    editing = null;
    dirty = false;
    ui.openNoteId = null;
    clearDraft();
    persistUi();
    renderNotes();
    toast('Заметка удалена', before ? () => restoreRecords('notes', [before]) : null);
  } catch {
    toast('Не удалось удалить заметку');
  }
}

/* ---------- Папки заметок ---------- */

function folderName(id) {
  return id ? data.noteFolders.find((f) => f.id === id)?.name || '' : '';
}

function folderNotes() {
  if (ui.folder !== 'all' && !data.noteFolders.some((f) => f.id === ui.folder)) ui.folder = 'all';
  // Поиск во «Все» ищет по всем заметкам, включая папки
  if (ui.folder === 'all' && normalizeTitle(ui.query)) return data.notes;
  return notesInFolder(data.notes, ui.folder, data.noteFolders);
}

function renderFolderBar() {
  const bar = $('#folderBar');
  const folders = sortFolders(data.noteFolders);
  const count = (f) => notesInFolder(data.notes, f, data.noteFolders).length;
  const chip = (value, label, n) => el('button', { type: 'button', class: 'folder-chip', 'data-folder': value, 'aria-pressed': String(ui.folder === value) },
    value !== 'all' && value !== 'none' ? icon('folder') : null,
    el('span', { class: 'fc-name', text: label }),
    n != null ? el('span', { class: 'fc-n', text: String(n) }) : null);
  const chips = [chip('all', 'Все', count('all'))];
  folders.forEach((f) => chips.push(chip(f.id, f.name, count(f.id))));
  chips.push(el('button', { type: 'button', class: 'folder-chip is-add', 'data-folder-add': '', 'aria-label': 'Новая папка' }, icon('plus'), el('span', { text: 'Папка' })));
  bar.replaceChildren(...chips);
  $('#folderTools').hidden = ui.folder === 'all' || ui.folder === 'none';
}

function fillNoteFolder(current) {
  const sel = $('#noteFolder');
  const folders = sortFolders(data.noteFolders);
  $('#noteFolderField').hidden = folders.length === 0;
  sel.replaceChildren(el('option', { value: '', text: 'Все (без папки)' }), ...folders.map((f) => el('option', { value: f.id, text: f.name })));
  sel.value = current && folders.some((f) => f.id === current) ? current : '';
}

async function setNoteFolder(folderId) {
  if (!editing) return;
  editing.folderId = folderId || null;
  const note = data.notes.find((n) => n.id === editing.id);
  if (note) {
    const rec = { ...note, folderId: folderId || null };
    try {
      await db.put('notes', rec);
      Object.assign(note, rec);
      toast(folderId ? `Заметка в папке «${folderName(folderId)}»` : 'Заметка перенесена во «Все»');
    } catch {
      toast('Не удалось переложить заметку');
    }
  }
  renderNotesList();
  renderEditor();
}

function folderDialog(folder = null) {
  const dlg = $('#dlgFolder');
  const input = $('#folderName');
  const err = $('#folderError');
  $('#folderDlgTitle').textContent = folder ? 'Переименовать папку' : 'Новая папка';
  input.value = folder ? folder.name : '';
  const kindSel = $('#folderKind');
  kindSel.value = folder ? (folderKind(folder) || 'plain') : 'plain';
  let kindTouched = false;
  kindSel.onchange = () => { kindTouched = true; };
  input.oninput = () => { if (!kindTouched && !folder) kindSel.value = folderKind({ name: input.value }) || 'plain'; };
  err.hidden = true;
  openDialog(dlg);
  input.focus();
  const form = $('#formFolder');
  const onSubmit = (e) => {
    if (e.submitter && e.submitter.value === 'cancel') return;
    const msg = folderNameError(input.value, data.noteFolders, folder?.id);
    if (msg) { e.preventDefault(); err.textContent = msg; err.hidden = false; input.focus(); }
  };
  form.addEventListener('submit', onSubmit);
  dlg.addEventListener('close', async () => {
    form.removeEventListener('submit', onSubmit);
    if (dlg.returnValue !== 'ok') return;
    const name = normalizeTitle(input.value);
    const kind = $('#folderKind').value;
    const rec = folder ? { ...folder, name, kind } : { id: db.uid(), name, kind, order: data.noteFolders.reduce((m, f) => Math.max(m, f.order + 1), 0), createdAt: Date.now() };
    try {
      await db.put('noteFolders', rec);
      if (folder) Object.assign(folder, rec); else data.noteFolders.push(rec);
      if (!folder) ui.folder = rec.id;
      toast(folder ? 'Папка переименована' : `Папка «${name}» создана`);
    } catch {
      toast('Не удалось сохранить папку');
    }
    persistUi();
    renderNotes();
  }, { once: true });
}

/* ---------- Заметки с полями (фильмы, рецепты) ---------- */

let noteFormFor = null; // id+вид, для которого заполнена форма

function kindOfNote(note, folderId) {
  const fid = note ? note.folderId : folderId;
  return folderKind(data.noteFolders.find((f) => f.id === fid));
}

function readNoteForm() {
  const out = {};
  $$('#noteForm [data-field]').forEach((i) => { out[i.dataset.field] = i.value; });
  return out;
}

/** Показать форму полей или обычный текст в редакторе */
function renderNoteForm() {
  const form = $('#noteForm');
  const ta = $('#noteText');
  if (!editing) { form.hidden = true; ta.hidden = false; noteFormFor = null; return; }
  const note = data.notes.find((n) => n.id === editing.id);
  const kind = kindOfNote(note, editing.folderId);
  editing.kind = kind;
  form.hidden = !kind;
  ta.hidden = !!kind;
  if (!kind) { noteFormFor = null; return; }
  const key = editing.id + ':' + kind;
  if (noteFormFor === key) return;
  noteFormFor = key;
  const f = note?.fields && note.fieldsKind === kind ? note.fields : parseNoteFields(kind, ta.value);
  form.replaceChildren(...NOTE_KINDS[kind].fields.map(([k, label, type]) => {
    const id = 'nf-' + k;
    const input = type === 'area'
      ? el('textarea', { id, class: 'note-field-area', 'data-field': k, rows: k === 'recipe' ? '6' : '3', spellcheck: 'true', autocapitalize: 'sentences' })
      : el('input', { id, type: type === 'url' ? 'url' : 'text', class: 'note-field-line', 'data-field': k, inputmode: type === 'url' ? 'url' : null, autocomplete: 'off', placeholder: type === 'url' ? 'https://…' : null, autocapitalize: type === 'url' ? 'off' : 'sentences' });
    input.value = f[k] || '';
    const row = el('label', { class: 'field note-field', for: id }, el('span', { class: 'field-label', text: label }), input);
    if (type === 'url') {
      const open = el('a', { class: 'btn btn-outline note-url-open', target: '_blank', rel: 'noopener', hidden: !input.value.trim(), href: normalizeUrl(input.value) || '#' }, 'Открыть сайт');
      input.addEventListener('input', () => { open.hidden = !input.value.trim(); open.href = normalizeUrl(input.value) || '#'; });
      row.append(open);
    }
    return row;
  }));
}

function onNoteFormInput() {
  if (!editing || !editing.kind) return;
  $('#noteText').value = composeNoteText(editing.kind, readNoteForm());
  onNoteInput();
}

async function deleteFolder() {
  const f = data.noteFolders.find((x) => x.id === ui.folder);
  if (!f) return;
  const inside = data.notes.filter((n) => n.folderId === f.id);
  const ok = await confirmAction({
    title: `Удалить папку «${f.name}»?`,
    text: inside.length
      ? `Заметки из неё (${inside.length}) не удалятся — они перейдут во «Все».`
      : 'Папка пустая.',
    ok: 'Удалить папку',
  });
  if (!ok) return;
  const moved = inside.map((n) => ({ ...n, folderId: null }));
  try {
    if (moved.length) await db.putMany('notes', moved);
    await db.del('noteFolders', f.id);
  } catch {
    toast('Не удалось удалить папку');
    return;
  }
  moved.forEach((r) => Object.assign(data.notes.find((n) => n.id === r.id), r));
  data.noteFolders = data.noteFolders.filter((x) => x.id !== f.id);
  ui.folder = 'all';
  persistUi();
  renderNotes();
  toast('Папка удалена', async () => {
    await db.put('noteFolders', f);
    await db.putMany('notes', inside);
    data.noteFolders.push(f);
    inside.forEach((r) => Object.assign(data.notes.find((n) => n.id === r.id), r));
    ui.folder = f.id;
    renderNotes();
  });
}

function bindFolders() {
  $('#folderBar').addEventListener('click', (e) => {
    if (e.target.closest('[data-folder-add]')) { folderDialog(); return; }
    const b = e.target.closest('[data-folder]');
    if (!b) return;
    ui.folder = b.dataset.folder;
    persistUi();
    renderNotesList();
  });
  $('#btnFolderRename').addEventListener('click', () => folderDialog(data.noteFolders.find((f) => f.id === ui.folder)));
  $('#btnFolderDelete').addEventListener('click', deleteFolder);
  $('#noteFolder').addEventListener('change', (e) => setNoteFolder(e.target.value));
}

function renderNotes() {
  renderNotesList();
  renderEditor();
}

function renderEditor() {
  const open = !!editing;
  $('#notesSplit').classList.toggle('is-editing', open);
  $('#editor').hidden = !open;
  $('#editorEmpty').hidden = open;
  if (!open) return;
  const note = data.notes.find((n) => n.id === editing.id);
  const pinned = !!note?.pinned;
  fillNoteFolder(note ? note.folderId : editing.folderId);
  renderNoteForm();
  const pinBtn = $('#btnPinNote');
  pinBtn.setAttribute('aria-pressed', String(pinned));
  pinBtn.replaceChildren(icon(pinned ? 'pin-on' : 'pin'), el('span', { text: pinned ? 'Открепить' : 'Закрепить' }));
}

const expandedNotes = new Set();

/** Меню заметки: закрепить, выше, ниже */
function noteMenu(id, g, searching, opener) {
  const n = data.notes.find((x) => x.id === id);
  if (!n) return;
  const idx = g.all.indexOf(n);
  const dlg = $('#dlgNoteMenu');
  $('#noteMenuName').textContent = (n.text.trim().split('\n')[0] || 'Пустая заметка').slice(0, 80);
  const pin = $('#noteMenuPin');
  pin.replaceChildren(icon(n.pinned ? 'pin-on' : 'pin'), el('span', { text: n.pinned ? 'Открепить' : 'Закрепить сверху' }));
  $('#noteMenuUp').disabled = searching || idx <= 0;
  $('#noteMenuDown').disabled = searching || idx >= g.all.length - 1;
  $('#noteMenuHint').hidden = !searching;
  openDialog(dlg);
  dlg.addEventListener('close', () => {
    const v = dlg.returnValue;
    if (v === 'pin') togglePin(id);
    else if (v === 'up') move(id, -1);
    else if (v === 'down') move(id, 1);
    else if (v === 'open') openNote(id);
    else opener?.focus();
  }, { once: true });
}

function renderNotesList() {
  const box = $('#notesList');
  const hint = $('#notesHint');
  renderFolderBar();
  const all = sortNotes(folderNotes());
  const q = ui.query;
  const shown = filterNotes(all, q);
  const searching = !!normalizeTitle(q);
  if (!all.length) hint.textContent = ui.folder === 'all' ? (data.notes.length ? 'Все заметки разложены по папкам.' : 'Заметок пока нет. Нажмите «Новая заметка».') : 'В этой папке пока нет заметок. Нажмите «Новая заметка» — она появится здесь.';
  else if (searching) hint.textContent = shown.length ? `Найдено: ${shown.length}. Порядок можно менять без поиска.` : 'Ничего не найдено.';
  else hint.textContent = '';

  const focused = document.activeElement;
  const focusSel = focused && box.contains(focused) ? { id: focused.closest('.note-card')?.dataset.id, act: focused.dataset.act || 'open' } : null;

  box.replaceChildren();
  const pinned = shown.filter((n) => n.pinned);
  const regular = shown.filter((n) => !n.pinned);
  const groups = [];
  if (pinned.length) groups.push({ title: 'Закреплённые', items: pinned, all: all.filter((n) => n.pinned), pinnedGroup: true });
  if (regular.length) groups.push({ title: pinned.length ? 'Остальные' : '', items: regular, all: all.filter((n) => !n.pinned), pinnedGroup: false });

  for (const g of groups) {
    const ul = el('ul', { class: 'notes-list', 'aria-label': g.title || 'Заметки' });
    if (g.title) box.append(el('h2', { class: 'notes-group-title' }, g.pinnedGroup ? icon('pin-on') : null, g.title));
    g.items.forEach((n) => {
      const text = n.text.replace(/\s+$/, '');
      const multi = text.trim().includes('\n');
      const expanded = expandedNotes.has(n.id);
      const firstLine = (text.trim().split('\n')[0] || 'Пустая заметка').slice(0, 60);
      const fName = ui.folder === 'all' ? folderName(n.folderId) : '';
      const kind = kindOfNote(n);
      const flds = kind ? (n.fields && n.fieldsKind === kind ? n.fields : parseNoteFields(kind, text)) : null;
      let body;
      if (!text.trim()) body = el('span', { class: 'note-body note-empty-text', text: 'Пустая заметка' });
      else if (expanded && flds) {
        body = el('span', { class: 'note-body note-struct' },
          ...NOTE_KINDS[kind].fields.filter(([k]) => String(flds[k] || '').trim()).map(([k, label]) => k === 'title'
            ? el('span', { class: 'ns-title', text: flds[k].trim() })
            : el('span', { class: 'ns-row' }, el('span', { class: 'ns-label', text: label }), el('span', { class: 'ns-val', text: flds[k].trim() }))));
      } else body = el('span', { class: 'note-body', text: expanded ? text.trim() : text.trim().split('\n')[0] });
      const open = el('button', { type: 'button', class: 'note-open', 'data-id': n.id, 'aria-label': `Открыть заметку: ${firstLine}${n.pinned ? ', закреплена' : ''}${fName ? ', папка ' + fName : ''}` },
        body,
        (expanded || searching) && fName ? el('span', { class: 'note-folder-tag', 'aria-hidden': 'true' }, icon('folder'), fName) : null);
      open.addEventListener('click', () => openNote(n.id));
      const more = el('button', { type: 'button', class: 'icon-btn note-expand', 'data-act': 'expand', hidden: !multi && !expanded,
        'aria-expanded': String(expanded), 'aria-label': expanded ? 'Свернуть текст' : 'Показать полностью' }, icon('chev'));
      more.addEventListener('click', () => {
        if (expandedNotes.has(n.id)) expandedNotes.delete(n.id); else expandedNotes.add(n.id);
        renderNotesList();
      });
      const menu = el('button', { type: 'button', class: 'icon-btn', 'data-act': 'menu', 'aria-label': `Действия: ${firstLine}`, 'aria-haspopup': 'dialog' }, icon('more'));
      menu.addEventListener('click', () => noteMenu(n.id, g, searching, menu));
      const site = expanded && flds && String(flds.url || '').trim()
        ? el('a', { class: 'btn btn-outline note-site', href: normalizeUrl(flds.url), target: '_blank', rel: 'noopener', 'aria-label': 'Открыть сайт рецепта' }, 'Сайт')
        : null;
      const li = el('li', { class: 'note-card' + (n.pinned ? ' is-pinned' : '') + (expanded ? ' is-expanded' : '') + (site ? ' has-site' : '') + (editing?.id === n.id ? ' is-open' : ''), 'data-id': n.id },
        open, el('div', { class: 'note-side' }, site, more, menu));
      ul.append(li);
    });
    box.append(ul);
  }
  // Одна строка не поместилась — тоже показываем стрелку раскрытия
  requestAnimationFrame(() => {
    box.querySelectorAll('.note-card:not(.is-expanded)').forEach((card) => {
      const b = card.querySelector('.note-body');
      const btn = card.querySelector('.note-expand');
      if (b && btn && btn.hidden && b.scrollWidth > b.clientWidth + 1) btn.hidden = false;
    });
  });
  if (focusSel?.id) {
    const card = box.querySelector(`.note-card[data-id="${CSS.escape(focusSel.id)}"]`);
    const target = focusSel.act === 'open' ? card?.querySelector('.note-open') : card?.querySelector(`[data-act="${focusSel.act}"]`);
    if (target && !target.disabled) target.focus();
  }
}

/* ================= Установка (PWA) ================= */

let deferredPrompt = null;
const isStandalone = () => matchMedia('(display-mode: standalone)').matches || matchMedia('(display-mode: fullscreen)').matches || matchMedia('(display-mode: minimal-ui)').matches || navigator.standalone === true;
const isPhone = () => {
  if (navigator.userAgentData && typeof navigator.userAgentData.mobile === 'boolean' && navigator.userAgentData.mobile) return true;
  return /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
};
const installedFlag = () => ls.get('planner.installed') === '1';

function updateInstallUi() {
  const banner = $('#installBanner');
  const show = isPhone() && !isStandalone() && !installedFlag() && ss.get('planner.installLater') !== '1';
  banner.hidden = !show;
  // Пока виден баннер установки, кнопка в шапке не дублирует его.
  $('#btnInstallTop').hidden = show || isStandalone() || installedFlag();
  document.documentElement.dataset.install = String(!$('#btnInstallTop').hidden);
  $('#menuInstall').hidden = isStandalone();
  $('#menuInstall span').textContent = deferredPrompt ? 'Установить приложение' : 'Как установить приложение';
  $('#menuPhone').hidden = isPhone();
  updatePhoneButton();
  updateBackupBanner();
}

function updatePhoneButton() {
  $('#btnPhone').hidden = isPhone() || document.documentElement.dataset.layout !== 'wide';
}

async function startInstall() {
  const msg = $('#installMsg');
  if (!deferredPrompt) {
    openDialog($('#dlgInstallHelp'));
    return;
  }
  const p = deferredPrompt;
  deferredPrompt = null;
  try {
    await p.prompt();
    const choice = await p.userChoice;
    if (choice && choice.outcome === 'accepted') {
      ls.set('planner.installed', '1');
      toast('Приложение добавляется на главный экран');
      msg.hidden = false;
      msg.textContent = 'Устанавливаем… Приложение появится на главном экране.';
    } else {
      msg.hidden = false;
      msg.textContent = 'Установка отменена. Установить можно в любой момент.';
      toast('Установка отменена');
    }
  } catch {
    openDialog($('#dlgInstallHelp'));
  }
  updateInstallUi();
}

/* ================= Напоминания (пока приложение открыто) ================= */

function syncRemindField(free = false) {
  const hasTime = isTaskTime($('#taskTime').value);
  $('#taskRemindField').hidden = free || !hasTime;
  const hint = $('#taskRemindHint');
  let text = 'Звук и окно с напоминанием — только пока приложение открыто.';
  if ('Notification' in window && Notification.permission === 'denied') text += ' Системные уведомления запрещены в настройках браузера.';
  hint.textContent = text;
}

const REMINDED_KEY = 'planner.reminded';

function readFired() {
  try {
    const obj = JSON.parse(localStorage.getItem(REMINDED_KEY) || '{}');
    return obj && typeof obj === 'object' ? obj : {};
  } catch { return {}; }
}

function saveFired(obj) {
  // Храним только сегодняшние и вчерашние отметки
  const keep = addDays(todayKey(), -1);
  for (const k of Object.keys(obj)) if (obj[k] < keep) delete obj[k];
  try { localStorage.setItem(REMINDED_KEY, JSON.stringify(obj)); } catch {}
}

let audioCtx = null;
function unlockAudio() {
  try {
    if (!audioCtx) {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      audioCtx = new AC();
    }
    if (audioCtx.state === 'suspended') audioCtx.resume();
  } catch {}
}

/** Сигнал: три пары коротких тонов */
function playChime() {
  unlockAudio();
  if (!audioCtx) return;
  const t0 = audioCtx.currentTime + 0.05;
  const notes = [880, 660, 880, 660, 880, 660];
  notes.forEach((f, i) => {
    const o = audioCtx.createOscillator();
    const g = audioCtx.createGain();
    o.type = 'sine';
    o.frequency.value = f;
    const t = t0 + i * 0.32 + Math.floor(i / 2) * 0.35;
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(0.5, t + 0.02);
    g.gain.exponentialRampToValueAtTime(0.0001, t + 0.28);
    o.connect(g).connect(audioCtx.destination);
    o.start(t);
    o.stop(t + 0.3);
  });
  try { navigator.vibrate?.([300, 150, 300, 150, 300]); } catch {}
}

async function requestNotifyPermission() {
  if (!('Notification' in window) || Notification.permission !== 'default') return;
  try { await Notification.requestPermission(); } catch {}
  syncRemindField();
}

async function systemNotify(list) {
  if (!('Notification' in window) || Notification.permission !== 'granted') return;
  const first = list[0];
  const title = list.length === 1 ? `${first.time.replace(/^0/, '')} — ${first.title}` : `Скоро начало: ${list.length} дела`;
  const body = list.length === 1 ? `Начало через ${minutesLeft(first)} мин` : list.map((t) => `${t.time.replace(/^0/, '')} ${t.title}`).join('\n');
  const options = { body, tag: 'planner-reminder', renotify: true, requireInteraction: true, vibrate: [300, 150, 300], icon: 'icons/icon-192.png', badge: 'icons/favicon-48.png' };
  try {
    const reg = await navigator.serviceWorker?.getRegistration();
    if (reg) await reg.showNotification(title, options);
    else new Notification(title, options);
  } catch {}
}

function minutesLeft(t) {
  const now = new Date();
  return Math.max(1, timeToMin(t.time) - (now.getHours() * 60 + now.getMinutes()));
}

const shownReminders = new Map();

function showReminderDialog(list) {
  for (const t of list) shownReminders.set(t.id, t);
  const ul = $('#reminderList');
  ul.replaceChildren(...[...shownReminders.values()].sort((a, b) => timeToMin(a.time) - timeToMin(b.time)).map((t) =>
    el('li', {},
      el('span', { class: 'rem-time', text: t.time.replace(/^0/, '') }),
      el('span', { class: 'rem-title', text: t.title }),
      el('span', { class: 'rem-left', text: `Начало через ${minutesLeft(t)} мин` }))));
  const dlg = $('#dlgReminder');
  if (!dlg.open) {
    openDialog(dlg);
    dlg.addEventListener('close', () => shownReminders.clear(), { once: true });
  }
}

function checkReminders() {
  const now = new Date();
  const fired = readFired();
  const key = todayKey();
  const visible = new Set(tasksOn(key).visible.map((t) => t.id));
  const due = dueReminders(data.tasks, now, new Set(Object.keys(fired)), (t) => visible.has(t.id));
  if (!due.length) return;
  for (const t of due) fired[reminderKey(t, key)] = key;
  saveFired(fired);
  playChime();
  showReminderDialog(due);
  if (document.visibilityState !== 'visible') systemNotify(due);
}

function setupReminders() {
  // Звук в браузере разрешён только после касания экрана — готовим его заранее
  ['pointerdown', 'keydown'].forEach((ev) => document.addEventListener(ev, unlockAudio, { passive: true }));
  $('#taskTime').addEventListener('change', () => syncRemindField());
  $('#taskRemind').addEventListener('change', (e) => { if (e.target.checked) requestNotifyPermission(); });
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') checkReminders(); });
  setInterval(checkReminders, 20_000);
  checkReminders();
}

function setupInstall() {
  window.addEventListener('beforeinstallprompt', (e) => {
    e.preventDefault();
    deferredPrompt = e;
    // Браузер снова предлагает установку — значит, приложение удалено с главного экрана.
    if (installedFlag()) ls.set('planner.installed', '0');
    updateInstallUi();
  });
  window.addEventListener('appinstalled', () => {
    ls.set('planner.installed', '1');
    deferredPrompt = null;
    $('#installMsg').hidden = true;
    updateInstallUi();
    toast('Приложение установлено');
  });
  matchMedia('(display-mode: standalone)').addEventListener?.('change', updateInstallUi);
  $('#btnInstall').addEventListener('click', startInstall);
  $('#btnInstallTop').addEventListener('click', startInstall);
  $('#btnInstallLater').addEventListener('click', () => {
    ss.set('planner.installLater', '1');
    updateInstallUi();
  });
  $('#menuInstall').addEventListener('click', () => {
    $('#dlgMenu').close();
    startInstall();
  });
  updateInstallUi();
}

/* ================= Открыть на телефоне (QR) ================= */

function appUrl() {
  // Адрес, по которому приложение открыто сейчас (постоянный адрес на хостинге)
  return location.origin + location.pathname.replace(/index\.html$/, '');
}

function openPhoneDialog() {
  const url = appUrl();
  $('#appLink').value = url;
  $('#copyMsg').hidden = true;
  const box = $('#qrBox');
  box.replaceChildren();
  try {
    const qr = window.qrcode(0, 'M');
    qr.addData(url);
    qr.make();
    box.innerHTML = qr.createSvgTag({ cellSize: 6, margin: 12, scalable: true });
  } catch {
    box.textContent = 'QR-код недоступен. Скопируйте ссылку.';
  }
  openDialog($('#dlgPhone'));
}

async function copyLink() {
  const input = $('#appLink');
  const msg = $('#copyMsg');
  msg.hidden = false;
  try {
    await navigator.clipboard.writeText(input.value);
    msg.textContent = 'Ссылка скопирована.';
  } catch {
    input.focus();
    input.select();
    try {
      const ok = document.execCommand('copy');
      msg.textContent = ok ? 'Ссылка скопирована.' : 'Ссылка выделена — скопируйте её вручную.';
    } catch {
      msg.textContent = 'Ссылка выделена — скопируйте её вручную.';
    }
  }
}

/* ================= Резервная копия ================= */

const BACKUP_SNOOZE_DAYS = 7;

function lastBackupTime() {
  const v = Number(ls.get('planner.lastBackup'));
  return v > 0 ? v : null;
}

function hasAnyData() {
  return BACKUP_STORES.some((s) => data[s].length > 0) || data.cycle.length > 0 || data.birthdays.length > 0;
}

function backupFileName(now = new Date()) {
  return `planner-backup-${todayKey(now)}.json`;
}

function updateBackupBanner() {
  const last = lastBackupTime();
  // Не больше одного баннера за раз: пока предлагается установка, напоминание о копии ждёт
  const show = !db.isMemoryMode() && $('#installBanner').hidden && backupDue({
    hasData: hasAnyData(), lastBackup: last, snoozedUntil: Number(ls.get('planner.backupSnooze')) || 0,
  });
  $('#backupBanner').hidden = !show;
  if (show) {
    $('#backupBannerText').textContent = last
      ? `Последняя резервная копия — от ${formatLong(todayKey(new Date(last)))}. Сохраните новую, чтобы не потерять свежие записи.`
      : 'Записи хранятся только на этом телефоне. Сохраните резервную копию — например, отправьте её себе в мессенджер.';
  }
}

function updateBackupInfo() {
  const last = lastBackupTime();
  $('#backupInfo').textContent = last
    ? `Последняя копия: ${formatLong(todayKey(new Date(last)))}.`
    : 'Копия ещё ни разу не сохранялась.';
}

function backupMsg(text) {
  const m = $('#backupMsg');
  m.textContent = text;
  m.hidden = !text;
}

function markBackupDone() {
  ls.set('planner.lastBackup', String(Date.now()));
  ls.del('planner.backupSnooze');
  updateBackupBanner();
  updateBackupInfo();
}

/**
 * Сохранить копию: на телефоне — через «Поделиться» (мессенджер, почта, файлы),
 * иначе — обычное скачивание файла.
 */
async function saveBackup() {
  await flushSave();
  const withCycle = data.cycle.length > 0 && cycle.isUnlocked() && $('#backupWithCycle').checked;
  const json = JSON.stringify(makeBackup(data, new Date(), { withCycle, cycleSettings: cycle.getSettings() }), null, 1);
  const name = backupFileName();
  // Некоторые браузеры не дают делиться .json — тогда пробуем как текстовый файл
  const candidates = [
    new File([json], name, { type: 'application/json' }),
    new File([json], name.replace(/\.json$/, '.txt'), { type: 'text/plain' }),
  ];
  const shareable = navigator.canShare && candidates.find((f) => { try { return navigator.canShare({ files: [f] }); } catch { return false; } });
  if (shareable && isPhone()) {
    try {
      await navigator.share({ files: [shareable], title: 'Резервная копия планировщика' });
      markBackupDone();
      backupMsg(`Копия отправлена. Сохраните этот файл — по нему можно восстановить записи.${data.cycle.length && !withCycle ? ' Данные цикла в копию не вошли.' : ''}`);
      toast('Резервная копия сохранена');
      return;
    } catch (e) {
      if (e && e.name === 'AbortError') { backupMsg('Отправка отменена.'); return; }
      // Иначе — скачиваем файл
    }
  }
  const url = URL.createObjectURL(candidates[0]);
  const a = el('a', { href: url, download: name, hidden: true });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
  markBackupDone();
  backupMsg(`Файл «${name}» сохранён в загрузки.${data.cycle.length && !withCycle ? ' Данные цикла в копию не вошли.' : ''}`);
  toast('Резервная копия сохранена');
}

function countsText(d) {
  const parts = [];
  const n = (arr, forms) => { if (arr.length) parts.push(`${arr.length} ${plural(arr.length, forms)}`); };
  n(d.tasks, ['дело', 'дела', 'дел']);
  n(d.purchases, ['покупка', 'покупки', 'покупок']);
  n(d.notes, ['заметка', 'заметки', 'заметок']);
  if (d.noteFolders) n(d.noteFolders, ['папка заметок', 'папки заметок', 'папок заметок']);
  if (d.birthdays) n(d.birthdays, ['день рождения', 'дня рождения', 'дней рождения']);
  if (d.cycle) n(d.cycle, ['запись раздела «Цикл»', 'записи раздела «Цикл»', 'записей раздела «Цикл»']);
  return parts.length ? parts.join(', ') : 'записей нет';
}

async function restoreBackupFile(file) {
  backupMsg('');
  let text;
  try { text = await file.text(); } catch { backupMsg('Не удалось прочитать файл.'); return; }
  const r = parseBackup(text);
  if (r.error) { backupMsg(r.error); return; }
  const when = r.exportedAt && !Number.isNaN(Date.parse(r.exportedAt)) ? ` от ${formatLong(todayKey(new Date(r.exportedAt)))}` : '';
  const ok = await confirmAction({
    title: 'Восстановить из копии?',
    text: `Текущие записи будут заменены записями из копии${when}.\nСейчас: ${countsText({ ...data, cycle: r.data.cycle ? data.cycle : null, birthdays: r.data.birthdays ? data.birthdays : null, noteFolders: r.data.noteFolders ? data.noteFolders : null })}.\nВ копии: ${countsText(r.data)}.`
      + (r.data.cycle ? '' : '\nДанных цикла в копии нет — текущие данные цикла останутся.')
      + (r.data.birthdays ? '' : '\nДней рождения в копии нет — текущие записи останутся.')
      + (r.skipped ? `\nПовреждённых записей в файле: ${r.skipped} — они будут пропущены.` : ''),
    ok: 'Заменить записи',
  });
  if (!ok) return;
  await flushSave();
  const before = {};
  for (const s of BACKUP_STORES) before[s] = deepCopy(data[s]);
  if (r.data.cycle) { before.cycle = deepCopy(data.cycle); before.cycleSettings = cycle.getSettings(); }
  if (r.data.birthdays) before.birthdays = deepCopy(data.birthdays);
  if (r.data.noteFolders) before.noteFolders = deepCopy(data.noteFolders);
  try {
    await applyAll(r.data);
    $('#dlgBackup').close();
    toast('Записи восстановлены', () => applyAll(before));
  } catch {
    backupMsg('Не удалось восстановить записи. Текущие записи не изменены.');
  }
}

/** Заменить все записи (восстановление и его отмена) */
async function applyAll(next) {
  await closeEditor();
  const stores = {};
  for (const s of BACKUP_STORES) stores[s] = next[s];
  if (next.cycle) stores.cycle = next.cycle;
  if (next.birthdays) stores.birthdays = next.birthdays;
  if (next.noteFolders) stores.noteFolders = next.noteFolders;
  // Замена из копии — это новые правки: отметки времени и удаления, чтобы облако и другие устройства их приняли
  const now = Date.now();
  for (const s of Object.keys(stores)) {
    if (!db.SYNC_STORES.includes(s)) continue;
    stores[s] = stores[s].map((r) => ({ ...r, _mt: now }));
    const keep = new Set(stores[s].map((r) => r.id));
    const gone = (data[s] || []).filter((r) => !keep.has(r.id)).map((r) => r.id);
    if (gone.length) await db.markDeleted(s, gone);
  }
  await db.replaceAll(stores);
  for (const s of Object.keys(stores)) data[s] = deepCopy(stores[s]);
  if (next.cycle) { await cycle.setSettings(next.cycleSettings || {}); cycle.refresh(); }
  seqCounter = 0;
  renderAll();
  renderEditor();
  cloud.resync();
}

function setupBackup() {
  const openBackup = () => {
    backupMsg('');
    // Данные цикла попадают в копию, только если раздел «Цикл» открыт кодом
    const open = cycle.isUnlocked();
    $('#backupCycleField').hidden = data.cycle.length === 0;
    $('#backupWithCycle').checked = open;
    $('#backupWithCycle').disabled = !open;
    $('#backupCycleNote').textContent = open
      ? 'Файл копии не защищён кодом раздела.'
      : 'Чтобы включить данные цикла, сначала откройте раздел «Цикл» кодом, затем сохраните копию.';
    updateBackupInfo();
    openDialog($('#dlgBackup'));
  };
  $('#menuBackup').addEventListener('click', () => { $('#dlgMenu').close(); openBackup(); });
  $('#btnBackupSave').addEventListener('click', saveBackup);
  $('#btnBackupNow').addEventListener('click', saveBackup);
  $('#btnBackupLater').addEventListener('click', () => {
    ls.set('planner.backupSnooze', String(Date.now() + BACKUP_SNOOZE_DAYS * 86400000));
    updateBackupBanner();
  });
  const file = $('#backupFile');
  $('#btnBackupRestore').addEventListener('click', () => { file.value = ''; file.click(); });
  file.addEventListener('change', () => { if (file.files?.[0]) restoreBackupFile(file.files[0]); });
  updateBackupBanner();
}

/* ================= Синхронизация файлом ================= */

const deviceLabel = () => (isPhone() ? 'Телефон' : 'Компьютер');
const deviceGen = (d) => (d === 'Телефон' ? 'с телефона' : d === 'Компьютер' ? 'с компьютера' : d ? `из файла «${d}»` : 'с другого устройства');

function syncMsg(text, error = false) {
  const m = $('#syncMsg');
  m.textContent = text;
  m.hidden = !text;
  m.classList.toggle('is-error', error);
}

function updateSyncInfo() {
  let info = null;
  try { info = JSON.parse(ls.get('planner.lastSync') || 'null'); } catch {}
  const when = (t) => new Date(t).toLocaleString('ru-RU', { day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit' });
  const parts = [];
  if (info?.sent) parts.push(`Отправлено: ${when(info.sent)}.`);
  if (info?.received) parts.push(`Принято ${deviceGen(info.from)}: ${when(info.received)}.`);
  $('#syncInfo').textContent = parts.join(' ') || 'Синхронизации ещё не было.';
}

function markSync(patch) {
  let info = {};
  try { info = JSON.parse(ls.get('planner.lastSync') || '{}') || {}; } catch {}
  ls.set('planner.lastSync', JSON.stringify({ ...info, ...patch }));
  updateSyncInfo();
}

/** Отдать файл: на телефоне — «Поделиться», иначе — скачать. Возвращает 'shared' | 'saved' | 'cancel' */
async function deliverFile(json, name, title) {
  const candidates = [
    new File([json], name, { type: 'application/json' }),
    new File([json], name.replace(/\.json$/, '.txt'), { type: 'text/plain' }),
  ];
  const shareable = navigator.canShare && candidates.find((f) => { try { return navigator.canShare({ files: [f] }); } catch { return false; } });
  if (shareable && isPhone()) {
    try {
      await navigator.share({ files: [shareable], title });
      return 'shared';
    } catch (e) {
      if (e && e.name === 'AbortError') return 'cancel';
    }
  }
  const url = URL.createObjectURL(candidates[0]);
  const a = el('a', { href: url, download: name, hidden: true });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
  return 'saved';
}

async function sendSync() {
  syncMsg('');
  await flushSave();
  const withCycle = data.cycle.length > 0 && cycle.isUnlocked() && $('#syncWithCycle').checked;
  let deleted = [];
  try { deleted = await db.getTombstones(); } catch {}
  const now = new Date();
  const json = JSON.stringify(makeBackup(data, now, { withCycle, cycleSettings: cycle.getSettings(), deleted, device: deviceLabel() }), null, 1);
  const stamp = `${todayKey(now)}-${String(now.getHours()).padStart(2, '0')}${String(now.getMinutes()).padStart(2, '0')}`;
  const name = `planner-sync-${isPhone() ? 'phone' : 'pc'}-${stamp}.json`;
  const res = await deliverFile(json, name, 'Записи планировщика');
  if (res === 'cancel') { syncMsg('Отправка отменена.'); return; }
  markSync({ sent: Date.now() });
  syncMsg((res === 'shared' ? 'Файл отправлен.' : `Файл «${name}» сохранён в загрузки.`)
    + ' Теперь на другом устройстве нажмите «Принять записи».'
    + (data.cycle.length && !withCycle ? ' Данные цикла в файл не вошли.' : ''));
}

const SYNC_ALL = ['tasks', 'purchases', 'notes', 'vacations', 'birthdays', 'noteFolders', 'cycle'];

/**
 * Заметки из файла с подсказкой папки (например, рецепты, подготовленные в чате):
 * кладём в свою папку того же вида или с тем же названием; если такой нет — создаём.
 */
async function placeHintedNotes(incoming) {
  const notes = Array.isArray(incoming.notes) ? incoming.notes : [];
  for (const n of notes) {
    const hint = n.folderHint;
    if (!hint || (n.folderId && data.noteFolders.some((f) => f.id === n.folderId))) continue;
    const byName = (f) => f.name.toLocaleLowerCase('ru') === String(hint.name || '').toLocaleLowerCase('ru');
    let folder = data.noteFolders.find((f) => hint.kind && folderKind(f) === hint.kind) || data.noteFolders.find(byName);
    if (!folder && hint.name) {
      folder = { id: db.uid(), name: hint.name, kind: hint.kind || 'plain', order: data.noteFolders.reduce((m, f) => Math.max(m, f.order + 1), 0), createdAt: Date.now() };
      try { await db.put('noteFolders', folder); data.noteFolders.push(folder); } catch { folder = null; }
    }
    n.folderId = folder ? folder.id : null;
    delete n.folderHint;
  }
  // Новые заметки — наверх списка своей папки
  let top = data.notes.reduce((m, x) => Math.min(m, x.order ?? 0), 0);
  for (const n of notes) if (n.importedOrder) { n.order = --top; delete n.importedOrder; }
}

async function receiveSync(file) {
  syncMsg('');
  let text;
  try { text = await file.text(); } catch { openDialog($('#dlgSync')); syncMsg('Не удалось прочитать файл.', true); return; }
  const r = parseBackup(text);
  if (r.error) { openDialog($('#dlgSync')); syncMsg(r.error.replace('файл резервной копии', 'файл записей'), true); return; }
  await flushSave();
  await placeHintedNotes(r.data);
  let localTombs = [];
  try { localTombs = await db.getTombstones(); } catch {}
  const m = mergeSync({ local: data, localTombs, remote: r.data, remoteTombs: r.deleted, stores: SYNC_ALL });
  const { added, updated, removed } = m.stats;
  const from = deviceGen(r.device);
  if (!added && !updated && !removed) {
    try { await db.setTombstones(m.tombs); } catch {}
    markSync({ received: Date.now(), from: r.device });
    openDialog($('#dlgSync'));
    syncMsg(`Всё уже совпадает — записи ${from} есть и здесь.`);
    return;
  }
  const n = (k, f) => `${k} ${plural(k, f)}`;
  const parts = [];
  if (added) parts.push(`добавится ${n(added, ['запись', 'записи', 'записей'])}`);
  if (updated) parts.push(`обновится ${n(updated, ['запись', 'записи', 'записей'])}`);
  if (removed) parts.push(`удалится ${n(removed, ['запись', 'записи', 'записей'])}`);
  const ok = await confirmAction({
    title: `Принять записи ${from}?`,
    text: `Здесь ${parts.join(', ')}.` + (r.skipped ? `\nПовреждённых записей в файле: ${r.skipped} — они будут пропущены.` : ''),
    ok: 'Объединить',
    safe: true,
  });
  if (!ok) { openDialog($('#dlgSync')); return; }
  const before = {};
  for (const s of SYNC_ALL) before[s] = deepCopy(data[s]);
  try {
    await closeEditor();
    await db.applySync(m.puts, m.dels);
    await db.setTombstones(m.tombs);
    for (const s of SYNC_ALL) data[s] = await db.getAll(s);
  } catch {
    openDialog($('#dlgSync'));
    syncMsg('Не удалось объединить записи. Текущие записи не изменены.', true);
    return;
  }
  seqCounter = 0;
  cycle.refresh();
  renderAll();
  renderEditor();
  markSync({ received: Date.now(), from: r.device });
  cloud.resync();
  toast(`Объединено: ${[added && `+${added}`, updated && `изменено ${updated}`, removed && `удалено ${removed}`].filter(Boolean).join(', ')}`, async () => {
    await db.replaceAll(before);
    for (const s of SYNC_ALL) data[s] = deepCopy(before[s]);
    seqCounter = 0;
    cycle.refresh();
    renderAll();
    renderEditor();
  });
}

/* ---------- Облако: окно и значок ---------- */

let cloudUi = { busy: false, msg: '', error: false, reset: false };

function cloudTimeText(t) {
  if (!t) return '';
  const d = new Date(t);
  return todayKey(d) === todayKey() ? `в ${d.toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit' })}` : d.toLocaleString('ru-RU', { day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit' });
}

function renderCloudButton(st) {
  const b = $('#btnCloud');
  b.hidden = !(st.state === 'on' || st.state === 'password');
  const kind = st.state === 'password' || st.text === 'connecting' || st.text === 'offline' || cloud.pending() ? 'wait' : st.text === 'error' ? 'error' : 'ok';
  b.dataset.state = kind;
  b.setAttribute('aria-label', kind === 'ok' ? 'Облако: всё синхронизировано' : kind === 'error' ? 'Облако: ошибка синхронизации' : 'Облако: синхронизация ожидает');
}

function renderCloud() {
  const st = cloud.status();
  renderCloudButton(st);
  const box = $('#cloudBox');
  if (!box) return;
  const btn = (cls, text, onclick, extra = {}) => el('button', { type: 'button', class: 'btn ' + cls, disabled: cloudUi.busy, onclick, ...extra }, text);
  const msg = cloudUi.msg ? el('p', { class: 'sync-msg' + (cloudUi.error ? ' is-error' : ''), role: 'status', text: cloudUi.msg }) : null;
  const nodes = [];
  if (!cloud.configured()) {
    nodes.push(el('p', { class: 'dialog-note', text: 'Облако ещё не подключено к этой версии приложения.' }));
  } else if (st.state === 'off') {
    nodes.push(el('p', { class: 'dialog-text', text: 'Записи сами появятся на телефоне и компьютере, когда есть интернет. Перед отправкой они шифруются вашим паролем — без него их не прочитает никто, даже Google.' }));
    if (st.text === 'signed-out') nodes.push(el('p', { class: 'dialog-note', text: 'Вход в Google на этом устройстве завершён. Войдите снова — пароль спрашивать не будем, если он сохранён.' }));
    nodes.push(msg);
    nodes.push(btn('btn-primary btn-wide', 'Войти через Google', cloudSignIn));
  } else if (st.state === 'password') {
    const creating = st.mode === 'create' || cloudUi.reset;
    if (st.email) nodes.push(el('p', { class: 'cloud-email', text: `Google: ${st.email}` }));
    if (creating) {
      nodes.push(el('p', { class: 'dialog-text', text: cloudUi.reset
        ? 'Облачная копия будет стёрта и создана заново с новым паролем из записей этого устройства. Потом введите новый пароль на другом устройстве.'
        : 'Придумайте пароль для шифрования. На другом устройстве его нужно будет ввести один раз.' }));
      nodes.push(el('label', { class: 'field' }, el('span', { class: 'field-label', text: 'Пароль (не меньше 8 знаков)' }), el('input', { type: 'password', id: 'cloudPw1', autocomplete: 'new-password', minlength: '8' })));
      nodes.push(el('label', { class: 'field' }, el('span', { class: 'field-label', text: 'Ещё раз' }), el('input', { type: 'password', id: 'cloudPw2', autocomplete: 'new-password' })));
      nodes.push(el('p', { class: 'dialog-note', text: 'Запишите пароль. Если он забудется, облачную копию прочитать будет нельзя — записи на устройствах при этом останутся.' }));
      nodes.push(msg);
      nodes.push(btn('btn-primary btn-wide', cloudUi.reset ? 'Стереть облако и задать пароль' : 'Включить синхронизацию', () => cloudPassword('create')));
      if (cloudUi.reset) nodes.push(btn('btn-ghost cloud-link', 'Я вспомнила пароль', () => { cloudUi.reset = false; cloudUi.msg = ''; renderCloud(); }));
    } else {
      nodes.push(el('p', { class: 'dialog-text', text: 'Облако уже включено на другом устройстве. Введите пароль шифрования, который вы там придумали.' }));
      nodes.push(el('label', { class: 'field' }, el('span', { class: 'field-label', text: 'Пароль шифрования' }), el('input', { type: 'password', id: 'cloudPw1', autocomplete: 'current-password' })));
      nodes.push(msg);
      nodes.push(btn('btn-primary btn-wide', 'Подключить', () => cloudPassword('enter')));
      nodes.push(btn('btn-ghost cloud-link', 'Забыли пароль?', () => { cloudUi.reset = true; cloudUi.msg = ''; renderCloud(); }));
    }
    nodes.push(btn('btn-ghost cloud-link', 'Отмена — выйти из Google', cloudDisconnect));
  } else {
    const pend = cloud.pending();
    let pill = ['', 'Синхронизировано'];
    if (st.text === 'connecting') pill = ['is-wait', 'Синхронизация…'];
    else if (st.text === 'offline') pill = ['is-wait', 'Нет интернета — изменения отправятся позже'];
    else if (st.text === 'error') pill = ['is-error', 'Не удалось связаться с облаком'];
    else if (pend) pill = ['is-wait', 'Отправляются изменения…'];
    nodes.push(el('div', { class: 'cloud-state' }, el('span', { class: 'cloud-pill ' + pill[0], text: pill[1] }),
      !pill[0] && st.lastSync ? el('span', { class: 'cloud-email', text: cloudTimeText(st.lastSync) }) : null));
    if (st.email) nodes.push(el('p', { class: 'cloud-email', text: `Google: ${st.email}` }));
    if (pend && st.text) nodes.push(el('p', { class: 'dialog-note', text: `Ждут отправки: ${pend}.` }));
    nodes.push(msg);
    nodes.push(el('div', { class: 'cloud-actions' },
      btn('btn-outline', 'Синхронизировать сейчас', async () => { cloudUi.msg = ''; await cloud.syncNow(); renderCloud(); }),
      btn('btn-ghost', 'Отключить на этом устройстве', cloudDisconnect)));
  }
  box.replaceChildren(...nodes.filter(Boolean));
}

async function cloudBusy(fn) {
  cloudUi.busy = true; renderCloud();
  try { await fn(); } finally { cloudUi.busy = false; renderCloud(); }
}

function cloudError(e) {
  const c = (e && (e.code || e.message)) || '';
  if (/popup-closed|cancelled-popup/.test(c)) return 'Вход отменён.';
  if (/network|offline|unavailable/i.test(c) || !navigator.onLine) return 'Нет связи с облаком. Проверьте интернет и попробуйте снова.';
  if (/unauthorized-domain/.test(c)) return 'Этот адрес не добавлен в Firebase (Authentication → Settings → Authorized domains).';
  if (/permission/i.test(c)) return 'Облако отказало в доступе. Проверьте правила Firestore.';
  if (/import|fetch|Failed/i.test(c)) return 'Не удалось загрузить модуль облака. Проверьте интернет.';
  return 'Не получилось: ' + (c || 'неизвестная ошибка') + '.';
}

function cloudSignIn() {
  cloudUi.msg = '';
  return cloudBusy(async () => {
    try {
      const mode = await cloud.signIn();
      if (mode) setTimeout(() => $('#cloudPw1')?.focus(), 50);
    } catch (e) { cloudUi.msg = cloudError(e); cloudUi.error = true; }
  });
}

function cloudPassword(mode) {
  const p1 = $('#cloudPw1')?.value || '';
  const p2 = $('#cloudPw2')?.value;
  cloudUi.error = true;
  if (mode === 'create' && p1.length < 8) { cloudUi.msg = 'Пароль должен быть не короче 8 знаков.'; renderCloud(); return; }
  if (mode === 'create' && p1 !== p2) { cloudUi.msg = 'Пароли не совпадают.'; renderCloud(); return; }
  if (!p1) { cloudUi.msg = 'Введите пароль.'; renderCloud(); return; }
  cloudUi.msg = mode === 'enter' ? 'Проверяю пароль…' : 'Шифрую и отправляю записи…';
  cloudUi.error = false;
  return cloudBusy(async () => {
    try {
      if (cloudUi.reset) await cloud.resetCloud(p1); else await cloud.usePassword(p1, mode);
      cloudUi.reset = false;
      cloudUi.msg = 'Синхронизация включена.';
      cloudUi.error = false;
      toast('Облако включено');
    } catch (e) {
      cloudUi.msg = e && e.wrong ? 'Неверный пароль. Попробуйте ещё раз.' : cloudError(e);
      cloudUi.error = true;
    }
  });
}

async function cloudDisconnect() {
  const on = cloud.status().state === 'on';
  if (on) {
    const ok = await confirmAction({ title: 'Отключить облако на этом устройстве?', text: 'Записи останутся здесь и в облаке, но перестанут синхронизироваться с этим устройством. Включить снова можно в любой момент.', ok: 'Отключить', safe: true });
    openDialog($('#dlgSync'));
    if (!ok) return;
  }
  await cloudBusy(async () => { await cloud.disconnect(); cloudUi.msg = on ? 'Облако отключено на этом устройстве.' : ''; cloudUi.error = false; });
}

let cloudRenderTimer = 0;
const cloud = createCloud({
  db, data, ls,
  onRemoteChange: () => {
    clearTimeout(cloudRenderTimer);
    cloudRenderTimer = setTimeout(() => {
      if (editing && data.notes.some((n) => n.id === editing.id) && !dirty) $('#noteText').value = data.notes.find((n) => n.id === editing.id).text;
      seqCounter = 0;
      cycle.refresh();
      renderAll();
      renderEditor();
    }, 120);
  },
  onStatus: () => renderCloud(),
});

function openSyncDialog() {
  syncMsg('');
  cloudUi.msg = '';
  $('#syncDevice').replaceChildren(icon(isPhone() ? 'phone' : 'plan'), el('span', { text: `Это устройство: ${deviceLabel().toLowerCase()}` }));
  const unlocked = cycle.isUnlocked();
  $('#syncCycleField').hidden = data.cycle.length === 0;
  $('#syncWithCycle').checked = unlocked;
  $('#syncWithCycle').disabled = !unlocked;
  $('#syncCycleNote').textContent = unlocked
    ? 'Файл не защищён кодом раздела.'
    : 'Чтобы отправить данные цикла, сначала откройте раздел «Цикл» кодом.';
  updateSyncInfo();
  renderCloud();
  openDialog($('#dlgSync'));
}

function setupSync() {
  $('#btnCloud').addEventListener('click', openSyncDialog);
  $('#dlgSync').addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && e.target.matches('#cloudPw1, #cloudPw2')) {
      e.preventDefault();
      cloudPassword(cloud.status().mode === 'create' || cloudUi.reset ? 'create' : 'enter');
    }
  });
  const open = () => {
    syncMsg('');
    $('#syncDevice').replaceChildren(icon(isPhone() ? 'phone' : 'plan'), el('span', { text: `Это устройство: ${deviceLabel().toLowerCase()}` }));
    const unlocked = cycle.isUnlocked();
    $('#syncCycleField').hidden = data.cycle.length === 0;
    $('#syncWithCycle').checked = unlocked;
    $('#syncWithCycle').disabled = !unlocked;
    $('#syncCycleNote').textContent = unlocked
      ? 'Файл не защищён кодом раздела.'
      : 'Чтобы отправить данные цикла, сначала откройте раздел «Цикл» кодом.';
    updateSyncInfo();
    openDialog($('#dlgSync'));
  };
  $('#menuSync').addEventListener('click', () => { $('#dlgMenu').close(); openSyncDialog(); });
  $('#btnSyncSend').addEventListener('click', sendSync);
  const file = $('#syncFile');
  $('#btnSyncReceive').addEventListener('click', () => { file.value = ''; file.click(); });
  file.addEventListener('change', () => {
    if (!file.files?.[0]) return;
    $('#dlgSync').close();
    receiveSync(file.files[0]);
  });
}

/* ================= Service worker и обновления ================= */

let waitingWorker = null;
let updateRequested = false;

function maybeShowUpdate() {
  // Предлагаем обновление только когда все изменения сохранены
  const banner = $('#updateBanner');
  banner.hidden = !(waitingWorker && !dirty && !saving && ss.get('planner.updateLater') !== '1');
}

function setupServiceWorker() {
  if (!('serviceWorker' in navigator)) return;
  if (!/^https?:$/.test(location.protocol)) return;
  navigator.serviceWorker.register('./sw.js').then((reg) => {
    const track = (worker) => {
      if (!worker) return;
      worker.addEventListener('statechange', () => {
        if (worker.state === 'installed' && navigator.serviceWorker.controller) {
          waitingWorker = worker;
          maybeShowUpdate();
        }
      });
    };
    if (reg.waiting && navigator.serviceWorker.controller) {
      waitingWorker = reg.waiting;
      maybeShowUpdate();
    }
    track(reg.installing);
    reg.addEventListener('updatefound', () => track(reg.installing));
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') reg.update().catch(() => {});
    });
  }).catch(() => {});

  navigator.serviceWorker.addEventListener('controllerchange', () => {
    if (updateRequested) location.reload();
  });

  $('#btnUpdate').addEventListener('click', async () => {
    await flushSave();
    persistUi();
    if (!waitingWorker) return;
    updateRequested = true;
    waitingWorker.postMessage({ type: 'SKIP_WAITING' });
  });
  $('#btnUpdateLater').addEventListener('click', () => {
    ss.set('planner.updateLater', '1');
    maybeShowUpdate();
  });
}

/* ================= Запуск ================= */

async function loadData() {
  try {
    const [purchases, notes, tasks, vacations, noteFolders] = await Promise.all([db.getAll('purchases'), db.getAll('notes'), db.getAll('tasks'), db.getAll('vacations'), db.getAll('noteFolders')]);
    data.noteFolders = noteFolders;
    data.vacations = vacations;
    data.purchases = purchases;
    data.notes = notes;
    data.tasks = tasks;
  } catch {
    toast('Не удалось прочитать записи');
  }
}

async function restoreDraft() {
  let draft = null;
  try { draft = JSON.parse(ls.get('planner.draft') || 'null'); } catch {}
  if (!draft || typeof draft.text !== 'string' || !draft.id) return;
  const note = data.notes.find((n) => n.id === draft.id);
  try {
    if (note) {
      if (note.text !== draft.text) {
        const rec = { ...note, text: draft.text, updatedAt: Date.now() };
        await db.put('notes', rec);
        Object.assign(note, rec);
      }
    } else if (draft.text.trim()) {
      const now = Date.now();
      const rec = { id: draft.id, text: draft.text, pinned: false, order: orderForNewNote(data.notes), createdAt: now, updatedAt: now };
      await db.put('notes', rec);
      data.notes.push(rec);
    }
    clearDraft();
  } catch {}
}

function bindEvents() {
  $('#nav').addEventListener('click', (e) => {
    const b = e.target.closest('.nav-btn');
    if (b) setSection(b.dataset.section);
  });
  $('#modeSwitch').addEventListener('click', (e) => {
    const b = e.target.closest('button[data-mode]');
    if (b) setMode(b.dataset.mode);
  });
  setupDatebars();
  bindTasks();

  // Заметки
  $('#noteText').addEventListener('input', onNoteInput);
  $('#noteForm').addEventListener('input', onNoteFormInput);
  $('#noteForm').addEventListener('focusout', () => { if (dirty) doSave(); });
  $('#noteText').addEventListener('blur', () => { if (dirty) doSave(); });
  $('#btnNewNote').addEventListener('click', newNote);
  $('#btnEditorBack').addEventListener('click', backToList);
  $('#btnPinNote').addEventListener('click', () => editing && togglePin(editing.id));
  $('#btnDeleteNote').addEventListener('click', deleteCurrentNote);
  bindFolders();
  const search = $('#noteSearch');
  search.value = ui.query;
  search.addEventListener('input', () => {
    ui.query = search.value;
    renderNotesList();
    persistUi();
  });

  // Текст
  const openText = () => {
    applyScale(currentScale());
    openDialog($('#dlgText'));
  };
  $('#btnText').addEventListener('click', openText);
  $('#menuText').addEventListener('click', () => { $('#dlgMenu').close(); openText(); });
  $('#btnSmaller').addEventListener('click', () => stepScale(-1));
  $('#btnBigger').addEventListener('click', () => stepScale(1));
  $('#btnScaleReset').addEventListener('click', () => applyScale(1));

  // Меню
  $('#btnMenu').addEventListener('click', () => openDialog($('#dlgMenu')));
  $('#menuPhone').addEventListener('click', () => { $('#dlgMenu').close(); openPhoneDialog(); });
  $('#btnPhone').addEventListener('click', openPhoneDialog);
  $('#btnCopyLink').addEventListener('click', copyLink);
  $('#menuAbout').addEventListener('click', async () => {
    $('#dlgMenu').close();
    const info = $('#storageInfo');
    info.textContent = db.isMemoryMode() ? 'Сейчас хранилище недоступно: записи не сохраняются.' : '';
    try {
      const persisted = await navigator.storage?.persisted?.();
      if (!db.isMemoryMode()) info.textContent = persisted ? 'Браузер отметил хранилище как постоянное.' : 'Хранилище работает. Не очищайте данные сайта, чтобы не потерять записи.';
    } catch {}
    openDialog($('#dlgAbout'));
  });
  $('#versionInfo').textContent = `Версия ${APP_VERSION}`;

  $$('dialog').forEach(setupDialog);

  window.addEventListener('resize', scheduleLayout);
  if ('ResizeObserver' in window) new ResizeObserver(scheduleLayout).observe(document.documentElement);
  window.visualViewport?.addEventListener('resize', scheduleLayout);

  const flushAll = () => {
    persistUi();
    if (dirty) doSave();
  };
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'hidden') flushAll(); });
  window.addEventListener('pagehide', flushAll);

  // Смена дня, пока приложение открыто: обновить метки «Сегодня»
  let lastToday = todayKey();
  let lastEvening = new Date().getHours() >= 20;
  let lastSlot = currentSlot();
  setInterval(() => {
    const t = todayKey();
    const ev = new Date().getHours() >= 20;
    const sl = currentSlot();
    if (ev !== lastEvening || sl !== lastSlot) {
      // 20:00 — невыполненные дела выделяются; метка «сейчас» сдвигается
      lastEvening = ev;
      lastSlot = sl;
      if (t === lastToday) afterTasksChange();
    }
    if (t !== lastToday) {
      lastToday = t;
      renderDatebars();
      renderPlan();
      renderShopAll();
    }
  }, 60_000);
}

async function notifyNeutral(title, body, tag) {
  if (!('Notification' in window) || Notification.permission !== 'granted') return;
  const options = { body, tag, renotify: true, icon: 'icons/icon-192.png', badge: 'icons/favicon-48.png' };
  try {
    const reg = await navigator.serviceWorker?.getRegistration();
    if (reg) await reg.showNotification(title, options);
    else new Notification(title, options);
  } catch {}
}

const cycle = createCycle({
  db, data, el, icon, openDialog, confirmAction, toast, ls, $, $$,
  playChime: () => playChime(), notify: notifyNeutral,
  onChange: () => { if (ui.mode === 'month') renderMonth(); updateBackupBanner(); },
});

const birthdays = createBirthdays({
  db, data, el, icon, openDialog, confirmAction, toast, $, uid: db.uid,
  readFired: () => readFired(), saveFired: (o) => saveFired(o),
  playChime: () => playChime(), notify: notifyNeutral,
  onChange: () => { renderPlan(); updateBackupBanner(); },
});

async function main() {
  restoreUi();
  document.body.append(hiddenDate);
  applyScale(currentScale());
  updateLayout();

  const ok = await db.init();
  if (!ok) $('#storageWarn').hidden = false;
  await loadData();
  await cycle.load();
  await birthdays.load();
  await restoreDraft();

  $$('[data-shop]').forEach(buildShopWidget);
  bindEvents();

  // Открытая заметка из сеанса
  if (ui.openNoteId && data.notes.some((n) => n.id === ui.openNoteId)) {
    editing = { id: ui.openNoteId, isNewSession: false, persisted: true };
    $('#noteText').value = data.notes.find((n) => n.id === ui.openNoteId).text;
  } else {
    ui.openNoteId = null;
  }

  renderSection();
  renderPlan();
  renderDatebars();
  renderShopAll();
  renderNotes();
  setupInstall();
  setupReminders();
  setupBackup();
  setupSync();
  setupTheme();
  cloud.start();
  cycle.bind((s) => setSection(s));
  birthdays.bind();
  birthdays.render();
  setupServiceWorker();

  const y = ui.scroll[ui.section];
  if (y) requestAnimationFrame(() => window.scrollTo(0, y));
  document.documentElement.dataset.ready = '1';
}

main();
