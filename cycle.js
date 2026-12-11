// Раздел «Цикл»: календарь месячных, прогноз, самочувствие, история и код раздела.
// Все данные хранятся только на этом устройстве (IndexedDB). Код не хранится —
// только его отпечаток (PBKDF2-SHA-256 с солью).
import {
  todayKey, fromKey, addDays, monthGrid, sameMonth, addMonths, formatLong, formatDayTitle, formatMonthTitle,
  plural, daysBetween,
  CYCLE_DEFAULTS, CYCLE_FLOWS, CYCLE_SYMPTOMS, CYCLE_MOODS, normalizeCycleSettings, isEmptyCycleDay,
  cycleForecast, cycleHistory, cycleMarkStart, cycleMarkEnd, cycleToggleDay, cycleReminderDue,
  pinAfterFail, pinLockedFor,
} from './logic.js';

const PIN_LEN = 4;
const PIN_ITER = 150000;
const META_SETTINGS = 'cycleSettings';
const META_PIN = 'cyclePin';

export function createCycle(ctx) {
  const { db, data, el, icon, openDialog, confirmAction, toast, ls, $, $$, playChime, notify, onChange } = ctx;

  let settings = { ...CYCLE_DEFAULTS };
  let pinRec = null; // { key, salt, hash, iter }
  let unlocked = false;
  let month = todayKey().slice(0, 8) + '01';
  // Режим экрана кода: enter | setup1 | setup2 ; change — смена кода из настроек
  const pin = { mode: 'enter', entry: '', first: '', change: false, busy: false };
  let lockTimer = null;

  /* ---------- Данные ---------- */

  async function load() {
    try {
      const [days, meta] = await Promise.all([db.getAll('cycle'), db.getAll('meta')]);
      data.cycle = days;
      const st = meta.find((m) => m.key === META_SETTINGS);
      settings = normalizeCycleSettings(st?.value);
      pinRec = meta.find((m) => m.key === META_PIN) || null;
    } catch {
      data.cycle = data.cycle || [];
    }
  }

  const dayMap = () => new Map(data.cycle.map((r) => [r.date, r]));
  const forecast = () => cycleForecast(data.cycle, settings, todayKey());

  async function applyOps({ put = [], del = [] }) {
    const map = dayMap();
    const before = { put: [...put, ...del.map((id) => ({ id }))].map((r) => map.get(r.id ?? r.date)).filter(Boolean).map((r) => JSON.parse(JSON.stringify(r))), created: put.filter((r) => !map.has(r.date)).map((r) => r.date) };
    if (put.length) await db.putMany('cycle', put);
    if (del.length) await db.delMany('cycle', del);
    for (const r of put) map.set(r.date, r);
    for (const id of del) map.delete(id);
    data.cycle = [...map.values()];
    return async () => {
      if (before.created.length) await db.delMany('cycle', before.created);
      if (before.put.length) await db.putMany('cycle', before.put);
      const m = dayMap();
      before.created.forEach((id) => m.delete(id));
      before.put.forEach((r) => m.set(r.date, r));
      data.cycle = [...m.values()];
      renderContent();
      onChange();
    };
  }

  async function saveSettings(next) {
    settings = normalizeCycleSettings(next);
    await db.put('meta', { key: META_SETTINGS, value: settings });
  }

  /* ---------- Код ---------- */

  const b64 = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf)));
  const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));

  async function hashPin(code, salt, iter = PIN_ITER) {
    const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(code), 'PBKDF2', false, ['deriveBits']);
    const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', salt, iterations: iter, hash: 'SHA-256' }, key, 256);
    return b64(bits);
  }

  const cryptoOk = () => !!(window.crypto && crypto.subtle && window.isSecureContext !== false);

  function lockState() {
    try { return JSON.parse(ls.get('planner.pinLock') || 'null') || {}; } catch { return {}; }
  }

  function lock() {
    unlocked = false;
    pin.entry = ''; pin.first = ''; pin.change = false;
    pin.mode = pinRec ? 'enter' : 'setup1';
    $('#cycleContent').hidden = true;
    // Убираем содержимое со страницы, чтобы его не было видно даже в разметке
    $('#cycleGrid').replaceChildren();
    $('#cycleSummary').replaceChildren();
    $('#cycleHistory').replaceChildren();
    ['#dlgCycleDay', '#dlgCycleSettings'].forEach((s) => { const d = $(s); if (d.open) d.close('cancel'); });
  }

  function renderLock() {
    const box = $('#cycleLock');
    box.hidden = false;
    $('#cycleContent').hidden = true;
    const msg = $('#pinMsg');
    $('#pinCancel').hidden = !pin.change;
    // Кнопка остаётся в сетке (чтобы цифры не сдвигались), но скрыта, когда не нужна
    $('#pinForgot').style.visibility = pin.mode === 'enter' ? '' : 'hidden';
    $('#pinForgot').disabled = pin.mode !== 'enter';
    if (!cryptoOk()) {
      $('#pinTitle').textContent = 'Раздел недоступен';
      $('#pinHint').textContent = 'Откройте приложение по его постоянной ссылке (https), чтобы пользоваться кодом.';
      $('#pinPad').hidden = true;
      return;
    }
    $('#pinPad').hidden = false;
    const titles = {
      enter: ['Введите код', 'Раздел «Цикл» защищён кодом.'],
      setup1: [pin.change ? 'Новый код' : 'Придумайте код', `Код из ${PIN_LEN} цифр будет спрашиваться при каждом входе в раздел. Восстановить забытый код нельзя.`],
      setup2: ['Повторите код', 'Введите тот же код ещё раз.'],
    };
    $('#pinTitle').textContent = titles[pin.mode][0];
    $('#pinHint').textContent = titles[pin.mode][1];
    $$('#pinDots span').forEach((s, i) => s.classList.toggle('is-on', i < pin.entry.length));
    $('#pinDots').dataset.count = String(pin.entry.length);
    const wait = pin.mode === 'enter' ? pinLockedFor(lockState(), Date.now()) : 0;
    $$('#pinPad .pin-key[data-digit], #pinBack').forEach((b) => (b.disabled = wait > 0 || pin.busy));
    clearTimeout(lockTimer);
    if (wait > 0) {
      msg.textContent = `Слишком много попыток. Подождите ${wait} с.`;
      lockTimer = setTimeout(renderLock, 1000);
    } else if (msg.dataset.wait) {
      msg.textContent = '';
    }
    msg.dataset.wait = wait > 0 ? '1' : '';
  }

  async function pinDigit(d) {
    if (pin.busy || pin.entry.length >= PIN_LEN) return;
    if (pin.mode === 'enter' && pinLockedFor(lockState(), Date.now())) return;
    pin.entry += d;
    if (pin.entry.length === 1) $('#pinMsg').textContent = '';
    renderLock();
    if (pin.entry.length < PIN_LEN) return;
    pin.busy = true;
    renderLock();
    try { await pinComplete(); } finally { pin.busy = false; if (!unlocked || pin.change) renderLock(); }
  }

  async function pinComplete() {
    const code = pin.entry;
    pin.entry = '';
    const msg = $('#pinMsg');
    if (pin.mode === 'setup1') {
      pin.first = code;
      pin.mode = 'setup2';
      return;
    }
    if (pin.mode === 'setup2') {
      if (code !== pin.first) {
        pin.first = '';
        pin.mode = 'setup1';
        msg.textContent = 'Коды не совпали. Придумайте код ещё раз.';
        return;
      }
      const salt = crypto.getRandomValues(new Uint8Array(16));
      const rec = { key: META_PIN, salt: b64(salt), hash: await hashPin(code, salt), iter: PIN_ITER };
      await db.put('meta', rec);
      pinRec = rec;
      const wasChange = pin.change;
      pin.first = ''; pin.change = false; pin.mode = 'enter';
      ls.del('planner.pinLock');
      openContent();
      toast(wasChange ? 'Код изменён' : 'Код установлен');
      return;
    }
    // enter
    const h = await hashPin(code, unb64(pinRec.salt), pinRec.iter || PIN_ITER);
    if (h === pinRec.hash) {
      ls.del('planner.pinLock');
      openContent();
      return;
    }
    const st = pinAfterFail(lockState(), Date.now());
    ls.set('planner.pinLock', JSON.stringify(st));
    const left = 5 - st.fails;
    msg.textContent = st.until > Date.now() ? '' : `Неверный код. Осталось попыток: ${left}.`;
    const dots = $('#pinDots');
    dots.classList.remove('is-error'); void dots.offsetWidth; dots.classList.add('is-error');
  }

  function pinBack() {
    if (pin.busy) return;
    pin.entry = pin.entry.slice(0, -1);
    renderLock();
  }

  async function forgotPin() {
    const ok = await confirmAction({
      title: 'Сбросить код?',
      text: 'Восстановить код нельзя. Можно только сбросить его вместе со всеми данными раздела «Цикл»: отметками, самочувствием, заметками и настройками.\nОстальные разделы не изменятся.',
      ok: 'Сбросить код и данные',
    });
    if (!ok) return;
    await resetAll();
    toast('Код и данные цикла удалены');
  }

  async function resetAll() {
    await db.delMany('cycle', data.cycle.map((r) => r.id));
    await db.delMany('meta', [META_PIN, META_SETTINGS]);
    data.cycle = [];
    settings = { ...CYCLE_DEFAULTS };
    pinRec = null;
    ls.del('planner.pinLock');
    ls.del('planner.cycleReminded');
    lock();
    render();
    onChange();
  }

  function openContent() {
    unlocked = true;
    $('#cycleLock').hidden = true;
    $('#cycleContent').hidden = false;
    renderContent();
    $('#cycleSummaryTitle').focus?.();
  }

  /* ---------- Отрисовка ---------- */

  function render() {
    if (unlocked) { $('#cycleLock').hidden = true; $('#cycleContent').hidden = false; renderContent(); }
    else { if (!pin.change) pin.mode = pinRec ? 'enter' : 'setup1'; renderLock(); }
  }

  const days = (n) => `${n} ${plural(n, ['день', 'дня', 'дней'])}`;

  function renderSummary(f) {
    const today = todayKey();
    const rows = [];
    const row = (label, value) => el('div', { class: 'cy-row' }, el('span', { class: 'cy-label', text: label }), el('span', { class: 'cy-value', text: value }));
    if (!f.last) {
      rows.push(el('p', { class: 'cy-empty', text: 'Отметок пока нет. Нажмите на день начала месячных в календаре и выберите «Начались».' }));
    } else {
      const marked = new Set(data.cycle.filter((r) => r.period).map((r) => r.date));
      rows.push(row('Сегодня', marked.has(today) ? `День цикла ${f.cycleDay}, месячные` : `День цикла ${f.cycleDay}`));
      if (f.lateDays > 0) {
        rows.push(row('Следующие', `Ожидались примерно ${formatLong(f.next).replace(/ \d{4}$/, '')}, задержка ${days(f.lateDays)}`));
      } else if (f.next) {
        const left = daysBetween(today, f.next);
        rows.push(row('Следующие', `Примерно ${formatLong(f.next).replace(/ \d{4}$/, '')}, ${left === 0 ? 'сегодня' : left === 1 ? 'завтра' : 'через ' + days(left)}`));
      }
      rows.push(row('Средний цикл', `${days(f.stats.cycleLen)}${f.stats.fromData ? '' : ' — из настроек'}`));
      rows.push(row('Месячные', `${days(f.stats.periodLen)}`));
    }
    $('#cycleSummary').replaceChildren(...rows);
  }

  function dayLabel(d, f, r) {
    const parts = [formatLong(d)];
    if (d === todayKey()) parts.push('сегодня');
    if (r?.period) parts.push('месячные' + (r.flow ? ', ' + CYCLE_FLOWS[r.flow].toLowerCase() : ''));
    else if (f.expected.has(d)) parts.push('ожидаемые месячные');
    else if (f.ovulation.has(d)) parts.push('овуляция, примерно');
    else if (f.fertile.has(d)) parts.push('фертильный день');
    if (r && (r.note?.trim() || r.symptoms?.length || r.mood)) parts.push('есть записи');
    return parts.join(', ');
  }

  function renderCalendar(f) {
    const grid = $('#cycleGrid');
    const focused = grid.contains(document.activeElement) ? document.activeElement.dataset.date : null;
    const map = dayMap();
    const today = todayKey();
    $('#cycleMonthTitle').textContent = formatMonthTitle(month);
    grid.replaceChildren();
    for (const week of monthGrid(month)) {
      for (const d of week) {
        if (!sameMonth(d, month)) { grid.append(el('span', { class: 'month-cell is-empty', 'aria-hidden': 'true' })); continue; }
        const r = map.get(d);
        let kind = '';
        let mark = null;
        if (r?.period) { kind = 'cy-period'; mark = icon('drop'); }
        else if (f.expected.has(d)) { kind = 'cy-expected'; mark = el('span', { class: 'cy-tag', text: 'ожид.' }); }
        else if (f.ovulation.has(d)) { kind = 'cy-ovul'; mark = el('span', { class: 'cy-tag cy-tag-o', text: 'О' }); }
        else if (f.fertile.has(d)) { kind = 'cy-fertile'; mark = el('span', { class: 'cy-tag', text: '•' }); }
        const logged = r && (r.note?.trim() || r.symptoms?.length || r.mood);
        const btn = el('button', {
          type: 'button', class: `month-cell cy-cell ${kind}${d === today ? ' is-today' : ''}`,
          'data-date': d, 'aria-label': dayLabel(d, f, r),
        },
          el('span', { class: 'month-num', text: String(fromKey(d).getDate()) }),
          el('span', { class: 'cy-mark', 'aria-hidden': 'true' }, mark),
          logged ? el('span', { class: 'cy-logged-mark', 'aria-hidden': 'true', text: '✎' }) : null);
        btn.addEventListener('click', () => openDay(d, btn));
        grid.append(btn);
      }
    }
    if (focused) grid.querySelector(`[data-date="${focused}"]`)?.focus();
  }

  function renderHistory(f) {
    const list = cycleHistory(f.episodes).filter((e) => e.start <= todayKey());
    const ol = $('#cycleHistory');
    if (!list.length) {
      ol.replaceChildren(el('li', { class: 'cy-empty', text: 'Здесь появятся прошлые циклы.' }));
      return;
    }
    ol.replaceChildren(...list.map((e) => el('li', {},
      el('span', { class: 'cy-h-dates', text: `${formatLong(e.start).replace(/ \d{4}$/, '')} – ${formatLong(e.end)}` }),
      el('span', { class: 'cy-h-meta', text: `Месячные: ${days(e.len)}. ${e.cycleLen ? `Цикл: ${days(e.cycleLen)}.` : 'Текущий цикл.'}` }))));
  }

  function renderContent() {
    if (!unlocked) return;
    const f = forecast();
    renderSummary(f);
    renderCalendar(f);
    renderHistory(f);
  }

  /* ---------- Окно дня ---------- */

  let dayCtx = null;

  function setChips(group, values) {
    $$(`#dlgCycleDay .chips[data-group="${group}"] .chip`).forEach((c) => c.setAttribute('aria-pressed', String(values.includes(c.dataset.value))));
  }
  const chipValues = (group) => $$(`#dlgCycleDay .chips[data-group="${group}"] .chip[aria-pressed="true"]`).map((c) => c.dataset.value);

  function syncDayDialog() {
    const { date } = dayCtx;
    const r = dayMap().get(date);
    const f = forecast();
    const status = r?.period ? 'Отмечен день месячных.'
      : f.expected.has(date) ? 'Ожидаемые месячные (примерно).'
      : f.ovulation.has(date) ? 'Овуляция (примерно).'
      : f.fertile.has(date) ? 'Фертильный день (примерно).'
      : 'День не отмечен.';
    $('#cycleDayStatus').textContent = status;
    $('#cycleToggle span').textContent = r?.period ? 'Снять отметку' : 'Отметить день';
    $('#cycleFlowField').hidden = !dayCtx.period;
  }

  function openDay(date, opener) {
    const r = dayMap().get(date);
    dayCtx = { date, opener, period: !!r?.period };
    $('#cycleDayTitle').textContent = formatDayTitle(date);
    setChips('flow', r?.flow ? [r.flow] : []);
    setChips('symptoms', r?.symptoms || []);
    setChips('mood', r?.mood ? [r.mood] : []);
    $('#cycleNote').value = r?.note || '';
    syncDayDialog();
    const dlg = $('#dlgCycleDay');
    openDialog(dlg);
    dlg.addEventListener('close', async () => {
      if (dlg.returnValue === 'ok') await saveDetails(null);
      dayCtx?.opener?.isConnected && dayCtx.opener.focus();
    }, { once: true });
  }

  /** Сохранить самочувствие/заметку, а при action — ещё и отметку (start | end | toggle) */
  async function saveDetails(action) {
    if (!dayCtx) return;
    const { date } = dayCtx;
    const map = dayMap();
    const cur = map.get(date) || { id: date, date, period: false, symptoms: [] };
    const details = {
      ...cur,
      flow: chipValues('flow')[0] || null,
      symptoms: chipValues('symptoms'),
      mood: chipValues('mood')[0] || null,
      note: $('#cycleNote').value.trim(),
    };
    if (!details.period) details.flow = null;
    const work = new Map(map);
    work.set(date, details);
    let ops = { put: [], del: [] };
    let msg = 'Сохранено';
    if (action === 'start') {
      ops = cycleMarkStart(work, date, forecast().stats.periodLen);
      msg = `Отмечено начало, ${days(forecast().stats.periodLen)}`;
    } else if (action === 'end') {
      ops = cycleMarkEnd(work, date);
      if (ops.error) { toast(ops.error); return false; }
      msg = 'Отмечено окончание';
    } else if (action === 'toggle') {
      ops = cycleToggleDay(work, date);
      msg = details.period ? 'Отметка снята' : 'День отмечен';
    }
    // Собираем итог: детали дня + изменения отметок
    const put = new Map();
    const del = new Set(ops.del);
    const changedDetails = JSON.stringify(details) !== JSON.stringify(map.get(date) || { id: date, date, period: false, symptoms: [] });
    if (changedDetails && !del.has(date)) put.set(date, details);
    for (const r of ops.put) put.set(r.date, { ...(put.get(r.date) || work.get(r.date) || {}), ...r });
    for (const [d, r] of put) if (isEmptyCycleDay(r)) { put.delete(d); if (map.has(d)) del.add(d); }
    for (const d of del) put.delete(d);
    if (!put.size && !del.size) return true;
    try {
      const undo = await applyOps({ put: [...put.values()], del: [...del].filter((d) => map.has(d)) });
      renderContent();
      onChange();
      toast(msg, action ? undo : null);
      return true;
    } catch {
      toast('Не удалось сохранить');
      return false;
    }
  }

  /* ---------- Настройки ---------- */

  function openSettings() {
    const len = $('#cycleSetLen');
    const per = $('#cycleSetPeriod');
    if (!len.options.length) {
      for (let i = 20; i <= 45; i++) len.append(el('option', { value: String(i), text: days(i) }));
      for (let i = 2; i <= 10; i++) per.append(el('option', { value: String(i), text: days(i) }));
    }
    len.value = String(settings.cycleLen);
    per.value = String(settings.periodLen);
    $('#cycleSetRemind').value = String(settings.remindDays);
    $('#cycleSetPlan').checked = settings.planMarks;
    const st = forecast().stats;
    $('#cycleSetHint').textContent = st.fromData
      ? `Сейчас прогноз считается по вашим отметкам: цикл ${days(st.cycleLen)}, месячные ${days(st.periodLen)}. Эти значения используются, пока отмечено меньше двух циклов.`
      : 'Используются для прогноза, пока отмечено меньше двух циклов.';
    const dlg = $('#dlgCycleSettings');
    openDialog(dlg);
    dlg.addEventListener('close', async () => {
      if (dlg.returnValue !== 'ok') return;
      try {
        await saveSettings({ cycleLen: len.value, periodLen: per.value, remindDays: $('#cycleSetRemind').value, planMarks: $('#cycleSetPlan').checked });
        renderContent();
        onChange();
        toast('Настройки сохранены');
        if (settings.remindDays && 'Notification' in window && Notification.permission === 'default') {
          try { await Notification.requestPermission(); } catch {}
        }
      } catch {
        toast('Не удалось сохранить настройки');
      }
    }, { once: true });
  }

  function startPinChange() {
    $('#dlgCycleSettings').close('cancel');
    pin.change = true; pin.mode = 'setup1'; pin.entry = ''; pin.first = '';
    $('#pinMsg').textContent = '';
    $('#cycleContent').hidden = true;
    renderLock();
    $('#pinTitle').focus?.();
  }

  function cancelPinChange() {
    pin.change = false; pin.mode = 'enter'; pin.entry = ''; pin.first = '';
    $('#pinMsg').textContent = '';
    openContent();
  }

  async function resetFromSettings() {
    $('#dlgCycleSettings').close('cancel');
    const ok = await confirmAction({
      title: 'Сбросить код и данные цикла?',
      text: 'Будут удалены код, все отметки, самочувствие, заметки и настройки раздела «Цикл». Отменить это нельзя.\nОстальные разделы не изменятся.',
      ok: 'Сбросить',
    });
    if (!ok) return;
    await resetAll();
    toast('Код и данные цикла удалены');
  }

  /* ---------- Напоминание ---------- */

  function checkReminder() {
    const today = todayKey();
    const due = cycleReminderDue(forecast(), settings, today, ls.get('planner.cycleReminded'));
    if (!due) return;
    ls.set('planner.cycleReminded', due);
    playChime();
    const dlg = $('#dlgCycleReminder');
    if (!dlg.open && !document.querySelector('dialog[open]')) {
      openDialog(dlg);
    } else if (!dlg.open) {
      // Открыто другое окно — покажем после его закрытия
      document.querySelector('dialog[open]').addEventListener('close', () => setTimeout(() => !dlg.open && openDialog(dlg), 50), { once: true });
    }
    if (document.visibilityState !== 'visible') notify('Напоминание', 'Напоминание из планировщика. Откройте раздел «Цикл».', 'planner-cycle');
  }

  /* ---------- События ---------- */

  function bind(goToSection) {
    $('#pinPad').addEventListener('click', (e) => {
      const k = e.target.closest('[data-digit]');
      if (k && !k.disabled) pinDigit(k.dataset.digit);
    });
    $('#pinBack').addEventListener('click', pinBack);
    $('#pinForgot').addEventListener('click', forgotPin);
    $('#pinCancel').addEventListener('click', cancelPinChange);
    document.addEventListener('keydown', (e) => {
      if ($('#view-cycle').hidden || $('#cycleLock').hidden || document.querySelector('dialog[open]')) return;
      if (/^[0-9]$/.test(e.key)) { e.preventDefault(); pinDigit(e.key); }
      else if (e.key === 'Backspace') { e.preventDefault(); pinBack(); }
    });
    $('#cyclePrev').addEventListener('click', () => { month = addMonths(month, -1); renderContent(); });
    $('#cycleNext').addEventListener('click', () => { month = addMonths(month, 1); renderContent(); });
    $('#cycleToday').addEventListener('click', () => { month = todayKey().slice(0, 8) + '01'; renderContent(); });
    $('#btnCycleSettings').addEventListener('click', openSettings);
    $('#btnCycleLock').addEventListener('click', () => { lock(); render(); toast('Раздел закрыт'); });
    $('#btnCyclePinChange').addEventListener('click', startPinChange);
    $('#btnCycleReset').addEventListener('click', resetFromSettings);
    $('#dlgCycleDay').addEventListener('click', async (e) => {
      const chip = e.target.closest('.chip');
      if (chip) {
        const group = chip.closest('.chips');
        const on = chip.getAttribute('aria-pressed') !== 'true';
        if (group.dataset.single) group.querySelectorAll('.chip').forEach((c) => c.setAttribute('aria-pressed', 'false'));
        chip.setAttribute('aria-pressed', String(on));
        return;
      }
      const act = e.target.closest('[data-act]');
      if (act) {
        const ok = await saveDetails(act.dataset.act);
        if (ok) $('#dlgCycleDay').close('done');
      }
    });
    $('#dlgCycleReminder').addEventListener('close', () => {
      if ($('#dlgCycleReminder').returnValue === 'open') goToSection('cycle');
    });
    // Свернули приложение — раздел закрывается
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'hidden' && (unlocked || pin.change)) { lock(); render(); }
      if (document.visibilityState === 'visible') checkReminder();
    });
    setInterval(checkReminder, 60_000);
    checkReminder();
  }

  return {
    load, bind, render, lock,
    isUnlocked: () => unlocked,
    getSettings: () => ({ ...settings }),
    async setSettings(next) { await saveSettings(next); },
    /** Ожидаемые дни для пометок в «Плане» (если включено) */
    planMarks() { return settings.planMarks ? forecast().expected : null; },
    hasData: () => data.cycle.length > 0,
    refresh() { if (unlocked) renderContent(); },
  };
}
