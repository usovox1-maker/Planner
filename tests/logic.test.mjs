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
  parseAmount, formatAmount, mergeRecipeIngredients, normalizeProductName, recipeShareText,
  MOVIE_BASE_GENRES, filterMovies, sortMovies, allMovieGenres, movieError, genreNameError,
  validateImportUrl, jsonLdBlocks, recipeFromJsonLd, movieFromJsonLd, openGraphTags, movieFromOpenGraph, sanitizeText,
  notificationId, upcomingReminders,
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

test('копия v2: рецепты, фильмы, жанры и медиа ходят туда-обратно', () => {
  const data = {
    tasks: [], purchases: [{ id: 'p1', date: '2026-12-13', title: 'Картофель', amount: '1,5 кг', recipeSources: [{ recipeId: 'r1', recipeTitleSnapshot: 'Борщ', ingredientNameSnapshot: 'Картофель', originalAmount: '1 кг', normalizedQuantity: 1000, normalizedUnit: 'г' }], bought: false }],
    notes: [], vacations: [], birthdays: [], noteFolders: [],
    recipes: [{ id: 'r1', title: 'Борщ', ingredients: [{ id: 'i1', name: 'Картофель', originalAmount: '1 кг' }], steps: ['Варить.'], groups: ['Супы'], photoMediaId: 'm1' }],
    movies: [{ id: 'f1', title: 'Игры разума', status: 'watched', genres: ['Триллеры'], rating: 5, watchedDate: '2026-11-18', posterMediaId: 'm2' }],
    movieGenres: [{ id: 'g1', name: 'Детективы' }],
  };
  const media = [
    { id: 'm1', mime: 'image/jpeg', size: 3, checksum: 'abc', b64: 'AQID' },
    { id: 'm2', mime: 'image/png', size: 4, checksum: 'def', b64: 'AQIDBA==' },
    { junk: true },
  ];
  const backup = makeBackup(data, new Date('2026-12-13T10:00:00Z'), { media, appVersion: '2026.12.13-1' });
  assert.equal(backup.version, 2);
  assert.equal(backup.appVersion, '2026.12.13-1');
  assert.equal(backup.includeCycle, false);
  const r = parseBackup(JSON.stringify(backup));
  assert.equal(r.error, undefined);
  assert.equal(r.data.recipes.length, 1);
  assert.equal(r.data.recipes[0].photoMediaId, 'm1');
  assert.equal(r.data.purchases[0].recipeSources[0].recipeTitleSnapshot, 'Борщ');
  assert.equal(r.data.movies.length, 1);
  assert.equal(r.data.movies[0].rating, 5);
  assert.equal(r.data.movieGenres.length, 1);
  assert.equal(r.media.length, 2);
  assert.equal(r.skippedMedia, 1);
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

test('копия образца (2026-11-10): читается; ДР в формате date преобразуются', () => {
  // Формат ДР образца {date: '1988-05-03'} преобразуется в {day, month, year} без потери записей
  const r = parseBackup(fixture('backup-v5-2026-11-10.json'));
  assert.equal(r.error, undefined);
  assert.equal(r.data.tasks.length, 1);
  assert.equal(r.data.noteFolders.length, 1);
  assert.equal(r.data.birthdays.length, 2);
  assert.equal(r.data.birthdays[0].day, 3);
  assert.equal(r.data.birthdays[0].month, 5);
  assert.equal(r.data.birthdays[0].year, 1988);
  assert.equal(r.data.birthdays[1].day, 29);
  assert.equal(r.data.birthdays[1].month, 2);
  assert.equal(r.data.birthdays[1].year, 2000);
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

test('повреждённая копия: годное восстанавливается, мусор и дубли считаются', () => {
  const r = parseBackup(fixture('backup-corrupted.json'));
  assert.equal(r.error, undefined);
  // Дубли по id убираются: из двух ok1 остаётся первый
  assert.equal(r.data.tasks.length, 1);
  assert.equal(r.data.tasks[0].id, 'ok1');
  assert.equal(r.data.notes.length, 1);
  assert.ok(r.skipped >= 6); // 5 битых записей + 1 дубль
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

test('единицы: граммы/килограммы, миллилитры/литры, штуки, десятичная запятая', () => {
  assert.deepEqual(parseAmount('500 г'), { normalizedQty: 500, normalizedUnit: 'г' });
  assert.deepEqual(parseAmount('1,5 кг'), { normalizedQty: 1500, normalizedUnit: 'г' });
  assert.deepEqual(parseAmount('1 л'), { normalizedQty: 1000, normalizedUnit: 'мл' });
  assert.deepEqual(parseAmount('250 мл'), { normalizedQty: 250, normalizedUnit: 'мл' });
  assert.deepEqual(parseAmount('2 шт.'), { normalizedQty: 2, normalizedUnit: 'шт' });
  assert.deepEqual(parseAmount('3'), { normalizedQty: 3, normalizedUnit: 'шт' });
  assert.equal(parseAmount('по вкусу'), null);
  assert.equal(parseAmount('щепотка'), null);
  assert.equal(parseAmount(''), null);
  assert.equal(formatAmount(1500, 'г'), '1,5 кг');
  assert.equal(formatAmount(500, 'г'), '500 г');
  assert.equal(formatAmount(1250, 'мл'), '1,25 л');
  assert.equal(formatAmount(2, 'шт'), '2 шт');
});

test('слияние: совместимые единицы суммируются, несовместимые остаются частями, разбивка по блюдам хранится', () => {
  const borsh = { id: 'r1', title: 'Борщ', ingredients: [
    { id: 'i1', name: 'Картофель', originalAmount: '1 кг' },
    { id: 'i2', name: 'Говядина', originalAmount: '500 г' },
    { id: 'i3', name: 'Соль', originalAmount: 'по вкусу' },
  ] };
  const zapekanka = { id: 'r2', title: 'Запеканка', ingredients: [
    { id: 'i4', name: 'картофель', originalAmount: '500 г' }, // регистр не важен
  ] };
  let n = 0;
  const out = mergeRecipeIngredients([borsh, zapekanka], '2026-12-13', () => 'id' + (++n));
  const potato = out.find((p) => p.name === 'Картофель');
  assert.equal(potato.amount, '1,5 кг');
  assert.equal(potato.recipeSources.length, 2);
  assert.equal(potato.recipeSources[0].recipeTitleSnapshot, 'Борщ');
  assert.equal(potato.recipeSources[1].recipeTitleSnapshot, 'Запеканка');
  assert.equal(potato.recipeSources[1].originalAmount, '500 г');
  const salt = out.find((p) => p.name === 'Соль');
  assert.equal(salt.amount, 'по вкусу'); // неточное — текстом, без выдуманного числа
  assert.equal(salt.recipeSources[0].normalizedQuantity, null);
});

test('слияние: граммы и штуки одного продукта не складываются, а идут частями', () => {
  const r = { id: 'r1', title: 'Салат', ingredients: [
    { id: 'i1', name: 'Яйца', originalAmount: '2 шт.' },
  ] };
  const r2 = { id: 'r2', title: 'Тесто', ingredients: [
    { id: 'i2', name: 'яйца', originalAmount: '100 г' },
  ] };
  let n = 0;
  const out = mergeRecipeIngredients([r, r2], '2026-12-13', () => 'id' + (++n));
  assert.equal(out.length, 1);
  assert.equal(out[0].amount, '2 шт + 100 г');
  assert.equal(out[0].recipeSources.length, 2);
});

test('слияние: одинаковые дополнительные единицы складываются, разные — нет', () => {
  const a = { id: 'r1', title: 'А', ingredients: [{ id: 'i1', name: 'Укроп', originalAmount: '1 пучок' }] };
  const b = { id: 'r2', title: 'Б', ingredients: [{ id: 'i2', name: 'укроп', originalAmount: '2 пучок' }] };
  const c = { id: 'r3', title: 'В', ingredients: [{ id: 'i3', name: 'Укроп', originalAmount: '3 ст. л.' }] };
  let n = 0;
  const out = mergeRecipeIngredients([a, b, c], '2026-12-13', () => 'id' + (++n));
  assert.equal(out.length, 1);
  assert.equal(out[0].amount, '3 пучок + 3 ст. л'); // одинаковая единица сложилась, «ст. л.» — отдельно
});

test('слияние: слова-единицы в разном написании («пучок»/«пучка») не склеиваются без справочника', () => {
  const a = { id: 'r1', title: 'А', ingredients: [{ id: 'i1', name: 'Укроп', originalAmount: '1 пучок' }] };
  const b = { id: 'r2', title: 'Б', ingredients: [{ id: 'i2', name: 'Укроп', originalAmount: '2 пучка' }] };
  let n = 0;
  const out = mergeRecipeIngredients([a, b], '2026-12-13', () => 'id' + (++n));
  assert.equal(out[0].amount, '1 пучок + 2 пучка');
});

test('слияние: «Картофель» и «картофельное пюре» не объединяются', () => {
  assert.notEqual(normalizeProductName('Картофель'), normalizeProductName('картофельное пюре'));
  const a = { id: 'r1', title: 'А', ingredients: [{ id: 'i1', name: 'Картофель', originalAmount: '1 кг' }] };
  const b = { id: 'r2', title: 'Б', ingredients: [{ id: 'i2', name: 'Картофельное пюре', originalAmount: '200 г' }] };
  let n = 0;
  const out = mergeRecipeIngredients([a, b], '2026-12-13', () => 'id' + (++n));
  assert.equal(out.length, 2);
});

test('публикация: текст рецепта — название, ингредиенты, этапы по порядку', () => {
  const text = recipeShareText({
    title: 'Борщ',
    ingredients: [{ name: 'Картофель', originalAmount: '1 кг' }, { name: 'Соль', originalAmount: '' }],
    steps: ['Сварить бульон.', 'Добавить овощи.'],
  });
  const want = ['Борщ', '', 'Ингредиенты:', '— Картофель — 1 кг', '— Соль', '', 'Приготовление:', '1. Сварить бульон.', '2. Добавить овощи.'].join('\n');
  assert.equal(text, want);
  assert.equal(recipeShareText({ title: 'Пустой', ingredients: [], steps: [] }), 'Пустой');
});

const M = [
  { id: '1', title: 'Игры разума', year: 2001, genres: ['Триллеры'], status: 'watched', rating: 5, watchedDate: '2026-11-18', addedAt: 4 },
  { id: '2', title: 'Другие', year: 2001, genres: ['Ужасы', 'Триллеры'], status: 'want', rating: null, watchedDate: null, addedAt: 3 },
  { id: '3', title: '1+1', year: 2011, genres: ['Комедии'], status: 'watched', rating: null, watchedDate: null, addedAt: 2 },
  { id: '4', title: 'Аватар', year: null, genres: [], status: 'want', rating: null, watchedDate: null, addedAt: 1 },
];

test('фильмы: поиск по названию, фильтр жанра и статуса сочетаются', () => {
  assert.deepEqual(filterMovies(M, { query: 'ДРУГИЕ' }).map((m) => m.id), ['2']);
  assert.deepEqual(filterMovies(M, { genre: 'Триллеры' }).map((m) => m.id), ['1', '2']);
  assert.deepEqual(filterMovies(M, { status: 'watched' }).map((m) => m.id), ['1', '3']);
  assert.deepEqual(filterMovies(M, { genre: 'Триллеры', status: 'watched' }).map((m) => m.id), ['1']);
  assert.deepEqual(filterMovies(M, { query: '  игры ' }).map((m) => m.id), ['1']);
});

test('фильмы: все пять сортировок; записи без даты/оценки/года — в конце, не исчезают', () => {
  assert.deepEqual(sortMovies(M, 'added').map((m) => m.id), ['1', '2', '3', '4']);
  assert.deepEqual(sortMovies(M, 'watched').map((m) => m.id), ['1', '2', '3', '4']); // без даты — в конце в исходном порядке
  assert.deepEqual(sortMovies(M, 'year').map((m) => m.id), ['3', '2', '1', '4']); // одинаковый год — по названию; без года — в конце
  assert.deepEqual(sortMovies(M, 'rating').map((m) => m.id), ['1', '2', '3', '4']); // null ≠ 0, без оценки — в конце, добавление сверху
  assert.deepEqual(sortMovies(M, 'genre').map((m) => m.id), ['3', '1', '2', '4']); // Комедии < Триллеры < Ужасы; без жанра — в конце
});

test('фильмы: жанры — базовые + пользовательские + из карточек, без дублей', () => {
  assert.deepEqual(allMovieGenres(M, [{ id: 'g1', name: 'Детективы' }]), ['Детективы', 'Комедии', 'Триллеры', 'Ужасы']);
  assert.equal(genreNameError('', []), 'Введите название жанра.');
  assert.equal(genreNameError('триллеры', MOVIE_BASE_GENRES), 'Такой жанр уже есть.');
  assert.equal(genreNameError('Детективы', MOVIE_BASE_GENRES), '');
  assert.equal(movieError({ title: '' }), 'Введите название фильма.');
});

test('импорт: разрешены только корректные http/https', () => {
  assert.equal(validateImportUrl('https://eda.ru/recepty/1'), 'https://eda.ru/recepty/1');
  assert.equal(validateImportUrl('eda.ru/recepty/1'), 'https://eda.ru/recepty/1'); // без схемы — добавляем https
  assert.equal(validateImportUrl('http://example.com/a b'), null);
  assert.equal(validateImportUrl('javascript:alert(1)'), null);
  assert.equal(validateImportUrl('ftp://x.ru/f'), null);
  assert.equal(validateImportUrl(''), null);
  assert.equal(validateImportUrl('не ссылка'), null);
});

test('импорт: рецепт из Schema.org JSON-LD — название, ингредиенты, шаги', () => {
  const html = '<html><head><script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Борщ","image":["https://x.ru/b.jpg"],"recipeIngredient":["Картофель — 1 кг","Соль — по вкусу"],"recipeInstructions":[{"@type":"HowToStep","text":"Сварить бульон."},{"@type":"HowToStep","text":"Добавить овощи."}]}</script></head><body></body></html>';
  const r = recipeFromJsonLd(jsonLdBlocks(html));
  assert.equal(r.title, 'Борщ');
  assert.deepEqual(r.ingredients, [{ name: 'Картофель', originalAmount: '1 кг' }, { name: 'Соль', originalAmount: 'по вкусу' }]);
  assert.deepEqual(r.steps, ['Сварить бульон.', 'Добавить овощи.']);
  assert.equal(r.imageUrl, 'https://x.ru/b.jpg');
});

test('импорт: рецепт из @graph и строковых инструкций', () => {
  const html = '<script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"WebPage"},{"@type":"Recipe","name":"Медовик","recipeIngredient":["Мука","Мёд"],"recipeInstructions":"Замесить.' + '\\n' + 'Выпекать."}]}</script>';
  const r = recipeFromJsonLd(jsonLdBlocks(html));
  assert.equal(r.title, 'Медовик');
  assert.deepEqual(r.steps, ['Замесить.', 'Выпекать.']);
  assert.equal(recipeFromJsonLd(jsonLdBlocks('<p>нет разметки</p>')), null);
  assert.deepEqual(jsonLdBlocks('<script type="application/ld+json">{битый</script>'), []);
});

test('импорт: фильм из JSON-LD и Open Graph', () => {
  const html = '<script type="application/ld+json">{"@type":"Movie","name":"Игры разума","datePublished":"2001","description":"История математика.","image":"https://x.ru/p.jpg","genre":["Драма","Байопик"]}</script>';
  const m = movieFromJsonLd(jsonLdBlocks(html));
  assert.equal(m.title, 'Игры разума');
  assert.equal(m.year, 2001);
  assert.equal(m.description, 'История математика.');
  assert.deepEqual(m.genres, ['Драма', 'Байопик']);
  const og = movieFromOpenGraph(openGraphTags('<meta property="og:title" content="1+1"><meta property="og:description" content="Тёплая история."><meta property="og:image" content="https://x.ru/o.jpg">'));
  assert.equal(og.title, '1+1');
  assert.equal(og.description, 'Тёплая история.');
  assert.equal(og.imageUrl, 'https://x.ru/o.jpg');
  assert.equal(movieFromOpenGraph({}), null);
});

test('импорт: санитизация текста — без тегов и javascript:', () => {
  assert.equal(sanitizeText('<b>Привет</b> <script>alert(1)</script>мир'), 'Привет мир');
  assert.equal(sanitizeText('javascript:alert(1)'), 'alert(1)');
  assert.equal(sanitizeText('  много   пробелов '), 'много пробелов');
});

test('напоминания: дело со временем — за 15 минут, повторы, выполненные не напоминаются', () => {
  const now = new Date(2026, 11, 13, 8, 0); // воскресенье 13.12.2026, 08:00
  const tasks = [
    { id: 't1', date: '2026-12-13', title: 'Лекарство', time: '09:00', remind: true },
    { id: 't2', date: '2026-12-13', title: 'Без напоминания', time: '10:00' },
    { id: 't3', date: '2026-12-01', title: 'Каждый день', time: '08:30', remind: true, repeat: { kind: 'daily' } },
    { id: 't4', date: '2026-12-13', title: 'Сделанное', time: '11:00', remind: true, done: true },
  ];
  const list = upcomingReminders(tasks, [], now, { days: 2 });
  assert.deepEqual(list.map((r) => r.body), ['08:30 — Каждый день', '09:00 — Лекарство', '08:30 — Каждый день', '08:30 — Каждый день']);
  assert.equal(Math.round((list[1].at - now) / 60000), 45); // 09:00 - 15 мин - 08:00
});

test('напоминания: ДР — накануне и в день в 9:00; без галочки не напоминается', () => {
  const now = new Date(2026, 11, 13, 8, 0);
  const bds = [
    { id: 'b1', name: 'Анна', day: 14, month: 12, remind: true },
    { id: 'b2', name: 'Борис', day: 15, month: 12 },
  ];
  const list = upcomingReminders([], bds, now, { days: 3 });
  assert.equal(list.length, 2);
  assert.equal(list[0].title, 'Завтра день рождения');
  assert.equal(list[1].title, 'День рождения сегодня');
  assert.equal(list[0].at.getHours(), 9);
});

test('напоминания: устойчивые id без дублей и без коллизий в наборе', () => {
  const now = new Date(2026, 11, 13, 8, 0);
  const a = upcomingReminders([{ id: 't1', date: '2026-12-13', title: 'А', time: '09:00', remind: true }], [], now);
  const b = upcomingReminders([{ id: 't1', date: '2026-12-13', title: 'А', time: '09:00', remind: true }], [], now);
  assert.equal(a[0].id, b[0].id); // стабильный id — пересчёт не плодит дубли
  const many = upcomingReminders([{ id: 't1', date: '2026-12-01', title: 'А', time: '09:00', remind: true, repeat: { kind: 'daily' } }], [], now, { days: 21 });
  assert.equal(new Set(many.map((r) => r.id)).size, many.length);
});
