// Базовые модульные тесты логики эталона (node --test). Запуск: npm test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  toKey, fromKey, addDays, addMonths, todayKey,
  occursOn, isDoneOn, isOverdue, moveTarget, planTaskMove,
  birthdayOn, birthdayError, isLeapYear,
  makeBackup, parseBackup, backupDue, prodDay,
  RECIPE_GROUPS, filterRecipes, usedRecipeGroups, recipeError, parseIngredientsText, sortRecipes,
} from '../logic.js';

const fixture = (name) => readFileSync(new URL(`./fixtures/${name}`, import.meta.url), 'utf8');

test('даты: ключи YYYY-MM-DD туда-обратно, сдвиг через границы', () => {
  assert.equal(toKey(new Date(2026, 11, 11)), '2026-12-11');
  assert.equal(toKey(fromKey('2026-12-11')), '2026-12-11');
  assert.equal(addDays('2026-12-31', 1), '2027-01-01');
  assert.equal(addDays('2026-02-28', 1), '2026-03-01'); // 2026 не високосный
  assert.equal(addDays('2028-02-28', 1), '2028-02-29'); // високосный
  assert.equal(fromKey('32.13.2026'), null);
  assert.equal(fromKey('2026-13-01'), null);
});

test('даты: addMonths держит число, если оно есть (31 янв → 28 фев)', () => {
  assert.equal(addMonths('2026-01-31', 1), '2026-02-28');
  assert.equal(addMonths('2028-01-31', 1), '2028-02-29');
  assert.equal(addMonths('2026-12-15', 1), '2027-01-15');
});

test('повторы: occursOn — каждый день, будни, дни недели, ежемесячно, окончание', () => {
  assert.ok(occursOn({ date: '2026-12-01', repeat: { kind: 'daily' } }, '2026-12-11'));
  assert.ok(occursOn({ date: '2026-12-01', repeat: { kind: 'weekdays' } }, '2026-12-11')); // пятница
  assert.ok(!occursOn({ date: '2026-12-01', repeat: { kind: 'weekdays' } }, '2026-12-12')); // суббота
  assert.ok(occursOn({ date: '2026-12-01', repeat: { kind: 'days', days: [4] } }, '2026-12-11')); // по пятницам (4)
  assert.ok(!occursOn({ date: '2026-12-01', repeat: { kind: 'days', days: [0] } }, '2026-12-11'));
  // ежемесячно тем же числом; если числа нет — месяц пропускается
  assert.ok(occursOn({ date: '2026-01-31', repeat: { kind: 'monthly' } }, '2026-03-31'));
  assert.ok(!occursOn({ date: '2026-01-31', repeat: { kind: 'monthly' } }, '2026-02-28'));
  // окончание повторов
  assert.ok(!occursOn({ date: '2026-12-01', repeat: { kind: 'daily', until: '2026-12-10' } }, '2026-12-11'));
  // до начала не показываем
  assert.ok(!occursOn({ date: '2026-12-20', repeat: { kind: 'daily' } }, '2026-12-11'));
});

test('выполнение и просрочка: isDoneOn, isOverdue (после 20:00)', () => {
  assert.ok(isDoneOn({ done: true }, '2026-12-11'));
  assert.ok(isDoneOn({ repeat: { kind: 'daily' }, doneDates: ['2026-12-11'] }, '2026-12-11'));
  assert.ok(!isDoneOn({ repeat: { kind: 'daily' }, doneDates: ['2026-12-10'] }, '2026-12-11'));
  const now19 = new Date(2026, 11, 11, 19, 30);
  const now21 = new Date(2026, 11, 11, 21, 0);
  const task = { date: '2026-12-11', done: false };
  // isOverdue(дело, день, сейчас): день прошёл — просрочено; сегодня до 20:00 — ещё нет
  assert.ok(!isOverdue(task, '2026-12-11', now19));
  assert.ok(isOverdue(task, '2026-12-11', now21));
  assert.ok(isOverdue({ date: '2026-12-10', done: false }, '2026-12-10', now19));
});

test('перенос: с прошлого дня — на сегодня, с сегодня — на завтра', () => {
  const now = new Date(2026, 11, 11, 12, 0);
  assert.equal(moveTarget('2026-12-10', now), '2026-12-11');
  assert.equal(moveTarget('2026-12-11', now), '2026-12-12');
});

test('перенос повторяющегося: исходный день в skip, на новую — разовая копия, без дублей', () => {
  // Понедельник 2026-12-07 вечером; дело повторяется по понедельникам
  const now = new Date(2026, 11, 7, 21, 0);
  const rep = { id: 'r1', date: '2026-12-07', title: 'Зарядка', time: '07:00', repeat: { kind: 'days', days: [0] } };
  const plan = planTaskMove([[rep, '2026-12-07']], [rep], now);
  assert.equal(plan.changed[0].skip.includes('2026-12-07'), true);
  assert.equal(plan.created.length, 1); // на вторник повтор не приходится — нужна копия
  assert.equal(plan.created[0].date, '2026-12-08');
  assert.equal(plan.created[0].movedFrom, 'r1');
  // Повторный перенос туда же — копия не нужна
  const again = planTaskMove([[rep, '2026-12-07']], [rep, { ...plan.created[0], id: 'c1' }], now);
  assert.equal(again.created.length, 0);
  assert.equal(again.merged, 1);
  // А если переносим на день, куда повтор и так придётся (с воскресенья на понедельник), копия не нужна
  const later = planTaskMove([[rep, '2026-12-13']], [rep], new Date(2026, 11, 14, 21, 0));
  assert.equal(later.created.length, 0);
  assert.equal(later.merged, 1);
});

test('дни рождения: 29 февраля в невисокосный год — 28 февраля', () => {
  const b = { day: 29, month: 2, year: 2000 };
  assert.ok(birthdayOn(b, '2028-02-29')); // високосный — в свой день
  assert.ok(birthdayOn(b, '2026-02-28')); // невисокосный — 28 февраля
  assert.ok(!birthdayOn(b, '2026-03-01'));
  assert.ok(!birthdayOn(b, '2028-02-28'));
  assert.equal(isLeapYear(2000), true);
  assert.equal(isLeapYear(2100), false);
  assert.equal(birthdayError({ name: 'А', day: 29, month: 2, year: 2025 }), '2025 год не високосный: 29 февраля в нём не было.');
  assert.equal(birthdayError({ name: 'А', day: 29, month: 2, year: 2024 }), '');
  assert.equal(birthdayError({ name: 'А', day: 29, month: 2, year: 2027 }), `Год рождения — от 1900 до 2026.`); // будущий год — отдельная ошибка
  assert.equal(birthdayError({ name: 'А', day: 31, month: 4, year: '' }).length > 0, true);
});

test('копия: цикл не попадает в файл без явного выбора', () => {
  const data = { tasks: [], purchases: [], notes: [], vacations: [], birthdays: [], noteFolders: [], cycle: [{ id: '2026-10-01', date: '2026-10-01', period: true }] };
  const no = makeBackup(data, new Date(), {});
  assert.equal(no.data.cycle, undefined);
  const yes = makeBackup(data, new Date(), { withCycle: true, cycleSettings: { cycleLen: 29 } });
  assert.equal(yes.data.cycle.length, 1);
  assert.equal(yes.data.cycleSettings.cycleLen, 29);
});

test('копия v3 (2026-10-27): старые дела с повторами читаются, неизвестные поля сохраняются', () => {
  const r = parseBackup(fixture('backup-v3-2026-10-27.json'));
  assert.equal(r.error, undefined);
  assert.equal(r.data.tasks.length, 4);
  assert.equal(r.data.tasks[1].repeat.kind, 'weekdays');
  assert.deepEqual(r.data.tasks[1].skip, ['2026-10-27']);
  assert.equal(r.data.tasks[3].unknownField, 'сохранить-меня');
  assert.equal(r.data.birthdays, undefined); // в старой копии нет — текущие не трогаем
  assert.equal(r.data.cycle, undefined);
});

test('копия образца (2026-11-10): читается; ДР в формате date пока пропускаются со счётчиком', () => {
  // Формат ДР образца {date: '1988-05-03'} отличается от эталона {day, month, year}.
  // Сейчас такие записи отбраковываются; преобразование добавим на этапе резервных копий.
  const r = parseBackup(fixture('backup-v5-2026-11-10.json'));
  assert.equal(r.error, undefined);
  assert.equal(r.data.tasks.length, 1);
  assert.equal(r.data.noteFolders.length, 1);
  assert.equal(r.data.birthdays.length, 0);
  assert.ok(r.skipped >= 2);
});

test('копия эталона с циклом: отметки и настройки читаются, надгробия — в deleted', () => {
  const r = parseBackup(fixture('backup-etalon-cycle.json'));
  assert.equal(r.error, undefined);
  assert.equal(r.data.cycle.length, 3);
  assert.equal(r.data.cycle[0].id, '2026-10-01');
  assert.equal(r.data.cycle[0].period, true);
  assert.equal(r.data.cycleSettings.cycleLen, 29);
  assert.equal(r.data.birthdays.length, 1);
  assert.equal(r.data.birthdays[0].day, 14);
  assert.equal(r.data.noteFolders.length, 2);
  assert.ok(Array.isArray(r.deleted));
});

test('повреждённая копия: годное восстанавливается, мусор считается', () => {
  const r = parseBackup(fixture('backup-corrupted.json'));
  assert.equal(r.error, undefined);
  // Эталон не убирает дубли по id — оба ok1 проходят. Уборку дублей добавим на этапе резервных копий.
  assert.equal(r.data.tasks.length, 2);
  assert.equal(r.data.tasks[0].id, 'ok1');
  assert.equal(r.data.notes.length, 1);
  assert.ok(r.skipped >= 5); // 4 битых дела + 1 заметка
});

test('чужие файлы: не JSON, чужой формат и версия из будущего отклоняются', () => {
  assert.ok(parseBackup('не json').error);
  assert.ok(parseBackup('{"format":"other","version":1,"data":{}}').error);
  assert.ok(parseBackup(fixture('backup-future-version.json')).error.includes('более новой версией'));
});

test('напоминание о копии: только если есть записи и копии не было 30 дней', () => {
  const now = Date.now();
  assert.equal(backupDue({ hasData: false, lastBackup: 0 }, now), false);
  assert.equal(backupDue({ hasData: true, lastBackup: 0 }, now), true);
  assert.equal(backupDue({ hasData: true, lastBackup: now - 10 * 86400000 }, now), false);
  assert.equal(backupDue({ hasData: true, lastBackup: now - 31 * 86400000 }, now), true);
  assert.equal(backupDue({ hasData: true, lastBackup: 0, snoozedUntil: now + 1000 }, now), false);
});

test('праздники: изменяемые даты берутся из справочника, а не из повтора', () => {
  // Ураза-байрам: 2026 — 20 марта, 2027 — 9 марта (разные даты по указу)
  assert.equal(prodDay('2026-03-20').entry?.name, 'Ураза-байрам');
  assert.equal(prodDay('2027-03-09').entry?.name, 'Ураза-байрам');
  assert.equal(prodDay('2026-05-27').entry?.name, 'Курбан-байрам');
  assert.equal(prodDay('2027-05-16').entry?.name, 'Курбан-байрам');
  assert.equal(prodDay('2026-08-30').entry?.rt, true);
});

test('праздники: далёкий год без официальных данных — только постоянные даты, ничего не выдумывается', () => {
  assert.equal(prodDay('2030-05-01').entry?.kind, 'holiday'); // 1 мая по закону
  assert.equal(prodDay('2030-08-30').entry?.kind, 'holiday'); // День Республики Татарстан
  assert.equal(prodDay('2030-03-09').entry, null); // дату Ураза-байрама 2030 не выдумываем
});

test('праздники: переносы и рабочие выходные помечены отдельно и не попадут в ленту праздников', () => {
  assert.equal(prodDay('2026-01-09').entry?.kind, 'off'); // перенос — не праздник
  assert.equal(prodDay('2027-02-20').entry?.kind, 'work'); // рабочая суббота — не праздник
  assert.equal(prodDay('2026-11-04').entry?.kind, 'holiday');
});

test('рецепты: поиск по названию без учёта регистра и лишних пробелов', () => {
  const rs = [
    { id: '1', title: 'Борщ с говядиной', groups: ['Супы'], createdAt: 1 },
    { id: '2', title: 'Медовик', groups: ['Выпечка', 'Десерты'], createdAt: 2 },
    { id: '3', title: 'борщ постный', groups: ['Супы'], createdAt: 3 },
  ];
  assert.deepEqual(filterRecipes(rs, 'БОРЩ', 'all').map((r) => r.id), ['1', '3']);
  assert.deepEqual(filterRecipes(rs, '  медо  вик ', 'all'), []); // «медо вик» ≠ «медовик»
  assert.deepEqual(filterRecipes(rs, '', 'Супы').map((r) => r.id), ['1', '3']);
  assert.deepEqual(filterRecipes(rs, 'борщ', 'Выпечка'), []); // поиск × группа
  assert.deepEqual(sortRecipes(rs).map((r) => r.id), ['3', '2', '1']); // новые сверху
});

test('рецепты: пустые группы скрываются, порядок — по справочнику', () => {
  assert.equal(RECIPE_GROUPS.length, 9);
  const rs = [
    { id: '1', title: 'А', groups: ['Десерты'], createdAt: 1 },
    { id: '2', title: 'Б', groups: ['Супы', 'Десерты'], createdAt: 2 },
  ];
  assert.deepEqual(usedRecipeGroups(rs), ['Супы', 'Десерты']);
  assert.deepEqual(usedRecipeGroups([]), []);
});

test('рецепты: разбор ингредиентов — название, количество, «по вкусу» текстом', () => {
  assert.deepEqual(parseIngredientsText(['Картофель — 1 кг', 'Соль — по вкусу', 'Лук'].join('\n')), [
    { name: 'Картофель', originalAmount: '1 кг' },
    { name: 'Соль', originalAmount: 'по вкусу' },
    { name: 'Лук', originalAmount: '' },
  ]);
  assert.deepEqual(parseIngredientsText(''), []);
  assert.equal(recipeError({ title: '' }), 'Введите название рецепта.');
  assert.equal(recipeError({ title: 'Борщ' }), '');
});
