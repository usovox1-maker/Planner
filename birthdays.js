// Раздел «Дни рождения»: список по месяцам, добавление, изменение, удаление, напоминания.
// Записи хранятся только на этом устройстве (IndexedDB, хранилище «birthdays»).
import {
  MONTHS_NOM, MONTHS_GEN, todayKey, normalizeTitle, isValidBirthDay, birthdayError, birthdaysOn,
  groupBirthdaysByMonth, formatBirthDate, dueBirthdayReminders, birthdayReminderKey,
} from './logic.js';

export function createBirthdays(ctx) {
  const { db, data, el, icon, openDialog, confirmAction, toast, $, uid, onChange, readFired, saveFired, playChime, notify } = ctx;

  let editingId = null;

  /* ---------- Данные ---------- */

  async function load() {
    try { data.birthdays = await db.getAll('birthdays'); } catch { data.birthdays = []; }
  }

  /** Дни рождения на дату (для календаря плана) */
  function on(key) {
    return birthdaysOn(data.birthdays, key);
  }

  /* ---------- Список ---------- */

  function render() {
    const list = $('#bdList');
    const empty = $('#bdEmpty');
    const groups = groupBirthdaysByMonth(data.birthdays);
    empty.hidden = groups.length > 0;
    $('#bdCount').textContent = data.birthdays.length
      ? `${data.birthdays.length} ${plural3(data.birthdays.length)}`
      : '';
    const today = todayKey();
    list.replaceChildren(...groups.map((g) =>
      el('section', { class: 'bd-month', 'aria-label': g.title },
        el('h2', { class: 'bd-month-title', text: g.title }),
        el('ul', { class: 'bd-items' }, ...g.items.map((b) => item(b, today))))));
  }

  function plural3(n) {
    const a = n % 100, b = n % 10;
    if (a > 10 && a < 20) return 'записей';
    if (b === 1) return 'запись';
    if (b > 1 && b < 5) return 'записи';
    return 'записей';
  }

  function item(b) {
    const meta = [];
    if (b.year) meta.push(`${b.year} г.`);
    const label = `${b.name}, ${formatBirthDate(b)}${b.year ? ' ' + b.year : ''}${b.remind ? ', с напоминанием' : ''}. Изменить`;
    return el('li', {},
      el('button', { type: 'button', class: 'bd-item', 'data-bd': b.id, 'aria-label': label },
        el('span', { class: 'bd-date', 'aria-hidden': 'true' },
          el('span', { class: 'bd-day', text: String(b.day) }),
          el('span', { class: 'bd-mon', text: MONTHS_GEN[b.month - 1].slice(0, 3) })),
        el('span', { class: 'bd-body' },
          el('span', { class: 'bd-name', text: b.name }),
          meta.length ? el('span', { class: 'bd-meta', text: meta.join(' · ') }) : null,
          b.note ? el('span', { class: 'bd-note', text: b.note }) : null,
          b.month === 2 && b.day === 29 ? el('span', { class: 'bd-meta', text: 'В невисокосный год — 28 февраля' }) : null),
        b.remind ? el('span', { class: 'bd-bell', title: 'Напоминание включено' }, icon('bell')) : null,
        el('span', { class: 'bd-edit', 'aria-hidden': 'true' }, icon('edit'))));
  }

  /* ---------- Окно записи ---------- */

  function fillSelects() {
    const daySel = $('#bdDay');
    const monSel = $('#bdMonth');
    if (!daySel.options.length) {
      for (let d = 1; d <= 31; d++) daySel.append(el('option', { value: String(d), text: String(d) }));
      MONTHS_GEN.forEach((m, i) => monSel.append(el('option', { value: String(i + 1), text: m })));
    }
  }

  function syncLeapHint() {
    const febLeap = $('#bdMonth').value === '2' && $('#bdDay').value === '29';
    $('#bdLeapHint').hidden = !febLeap;
  }

  function syncRemindHint() {
    let text = 'Накануне и в сам день, в 9:00 — или при первом открытии приложения позже. Работает, пока приложение открыто.';
    if ('Notification' in window && Notification.permission === 'denied') text += ' Системные уведомления запрещены в настройках браузера.';
    $('#bdRemindHint').textContent = text;
  }

  function openForm(id = null) {
    fillSelects();
    editingId = id;
    const b = id ? data.birthdays.find((x) => x.id === id) : null;
    const now = new Date();
    $('#bdDlgTitle').textContent = b ? 'Изменить запись' : 'Новый день рождения';
    $('#bdName').value = b ? b.name : '';
    $('#bdDay').value = String(b ? b.day : now.getDate());
    $('#bdMonth').value = String(b ? b.month : now.getMonth() + 1);
    $('#bdYear').value = b && b.year ? String(b.year) : '';
    $('#bdYear').max = String(now.getFullYear());
    $('#bdNote').value = b ? b.note || '' : '';
    $('#bdRemind').checked = b ? !!b.remind : false;
    $('#bdError').hidden = true;
    $('#bdDelete').hidden = !b;
    syncLeapHint();
    syncRemindHint();
    const dlg = $('#dlgBirthday');
    openDialog(dlg);
    if (!b) $('#bdName').focus();
  }

  async function submit(e) {
    const dlg = $('#dlgBirthday');
    const action = e.submitter?.value;
    if (action === 'cancel') return;
    e.preventDefault();
    if (action === 'delete') { await remove(); return; }
    const rec = {
      name: normalizeTitle($('#bdName').value),
      day: Number($('#bdDay').value),
      month: Number($('#bdMonth').value),
      year: $('#bdYear').value.trim() ? Number($('#bdYear').value.trim()) : null,
      note: $('#bdNote').value.trim(),
      remind: $('#bdRemind').checked,
    };
    const err = birthdayError(rec);
    if (err) {
      const box = $('#bdError');
      box.textContent = err;
      box.hidden = false;
      (err.startsWith('Введите') ? $('#bdName') : err.includes('год') ? $('#bdYear') : $('#bdDay')).focus();
      return;
    }
    const prev = editingId ? data.birthdays.find((x) => x.id === editingId) : null;
    const full = prev ? { ...prev, ...rec } : { id: uid(), ...rec, createdAt: Date.now() };
    try {
      await db.put('birthdays', full);
    } catch {
      toast('Не удалось сохранить запись');
      return;
    }
    if (prev) Object.assign(prev, full); else data.birthdays.push(full);
    dlg.close('ok');
    toast(prev ? 'Запись изменена' : 'День рождения добавлен');
    render();
    onChange();
    check();
  }

  async function remove() {
    const b = data.birthdays.find((x) => x.id === editingId);
    if (!b) return;
    $('#dlgBirthday').close('cancel');
    const ok = await confirmAction({ title: 'Удалить запись?', text: `${b.name} — ${formatBirthDate(b)}. Запись будет удалена из списка и календаря.` });
    if (!ok) return;
    try {
      await db.del('birthdays', b.id);
    } catch {
      toast('Не удалось удалить запись');
      return;
    }
    data.birthdays = data.birthdays.filter((x) => x.id !== b.id);
    render();
    onChange();
    toast('Запись удалена', async () => {
      await db.put('birthdays', b);
      data.birthdays.push(b);
      render();
      onChange();
    });
  }

  /* ---------- Напоминания ---------- */

  const shown = new Map();

  function check() {
    const fired = readFired();
    const due = dueBirthdayReminders(data.birthdays, new Date(), new Set(Object.keys(fired)));
    if (!due.length) return;
    const key = todayKey();
    for (const r of due) {
      fired[birthdayReminderKey(r.b, r.kind, key)] = key;
      shown.set(r.b.id + r.kind, r);
    }
    saveFired(fired);
    playChime();
    const ul = $('#bdReminderList');
    ul.replaceChildren(...[...shown.values()].map((r) =>
      el('li', {},
        el('span', { class: 'rem-time', text: r.kind === 'today' ? 'Сегодня' : 'Завтра' }),
        el('span', { class: 'rem-title', text: r.b.name }),
        el('span', { class: 'rem-left', text: formatBirthDate(r.b) + (r.b.note ? ` · ${r.b.note}` : '') }))));
    const dlg = $('#dlgBdReminder');
    if (!dlg.open) {
      openDialog(dlg);
      dlg.addEventListener('close', () => shown.clear(), { once: true });
    }
    if (document.visibilityState !== 'visible') {
      const first = due[0];
      const title = due.length === 1
        ? `${first.kind === 'today' ? 'Сегодня' : 'Завтра'} день рождения: ${first.b.name}`
        : `Дни рождения: ${due.length}`;
      const body = due.map((r) => `${r.kind === 'today' ? 'Сегодня' : 'Завтра'} — ${r.b.name}`).join('\n');
      notify(title, body, 'planner-birthday');
    }
  }

  async function requestPermission() {
    if (!('Notification' in window) || Notification.permission !== 'default') return;
    try { await Notification.requestPermission(); } catch {}
    syncRemindHint();
  }

  /* ---------- События ---------- */

  function bind() {
    $('#btnBdNew').addEventListener('click', () => openForm());
    $('#bdList').addEventListener('click', (e) => {
      const b = e.target.closest('[data-bd]');
      if (b) openForm(b.dataset.bd);
    });
    $('#formBirthday').addEventListener('submit', submit);
    $('#bdDay').addEventListener('change', syncLeapHint);
    $('#bdMonth').addEventListener('change', syncLeapHint);
    $('#bdRemind').addEventListener('change', (e) => { if (e.target.checked) requestPermission(); });
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') check(); });
    setInterval(check, 30_000);
    check();
  }

  return { load, render, bind, on, check, isValidBirthDay };
}
