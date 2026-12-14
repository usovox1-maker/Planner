// Раздел «Рецепты»: локальная кулинарная книга. Всё хранится на этом устройстве:
// записи — в IndexedDB (хранилище recipes), фотографии — в media (через media.js).
import { RECIPE_GROUPS, filterRecipes, usedRecipeGroups, recipeError, parseIngredientsText, sortRecipes, normalizeTitle, recipeShareText } from './logic.js';
import { saveImageFile, mediaUrl, getMediaBlob, deleteMediaIfUnused } from './media.js';

export function createRecipes(ctx) {
  const { db, data, el, icon, openDialog, confirmAction, toast, $, uid, onChange } = ctx;

  let query = '';
  let group = 'all';
  let pageId = null; // открытая страница рецепта
  let editingId = null;
  let photoDraft = null; // { id } — уже сохранённое в media фото для редактора
  const extraGroups = []; // группы из импортированных рецептов вне справочника (не создаём сами)

  /* ---------- Данные ---------- */

  async function load() {
    try { data.recipes = await db.getAll('recipes'); } catch { data.recipes = []; }
  }

  const byId = (id) => data.recipes.find((r) => r.id === id);

  /** Медиа используется другими рецептами (или фильмами, когда они появятся)? */
  async function mediaUsedElsewhere(mediaId, exceptRecipeId) {
    if (data.recipes.some((r) => r.id !== exceptRecipeId && r.photoMediaId === mediaId)) return true;
    if (Array.isArray(data.movies) && data.movies.some((m) => m.posterMediaId === mediaId)) return true;
    return false;
  }

  /* ---------- Список ---------- */

  function allGroups() {
    return [...usedRecipeGroups(data.recipes), ...extraGroups.filter((g) => !RECIPE_GROUPS.includes(g))];
  }

  function render() {
    if (pageId && !byId(pageId)) pageId = null;
    $('#recipesList').hidden = !!pageId;
    $('#recipePage').hidden = !pageId;
    if (pageId) { renderPage(pageId); return; }
    renderList();
  }

  function renderList() {
    const list = filterRecipes(data.recipes, query, group);
    const groups = allGroups();
    const chips = $('#recipeGroups');
    chips.hidden = groups.length === 0;
    chips.replaceChildren(
      el('button', { type: 'button', class: 'chip' + (group === 'all' ? ' is-on' : ''), 'aria-pressed': String(group === 'all'), onclick: () => { group = 'all'; render(); } }, 'Все рецепты'),
      ...groups.map((g) => el('button', { type: 'button', class: 'chip' + (group === g ? ' is-on' : ''), 'aria-pressed': String(group === g), onclick: () => { group = g; render(); } }, g)),
    );

    const grid = $('#recipeGrid');
    const emptyAll = $('#recipesEmptyAll');
    const emptySearch = $('#recipesEmptySearch');
    const searching = query.trim() !== '' || group !== 'all';
    emptyAll.hidden = data.recipes.length > 0;
    emptySearch.hidden = !(data.recipes.length > 0 && list.length === 0);
    grid.hidden = list.length === 0;
    grid.replaceChildren(...sortRecipes(list).map(card));
    $('#recipesCount').textContent = data.recipes.length
      ? (searching ? `Найдено: ${list.length} из ${data.recipes.length}` : `${data.recipes.length} ${pluralRecipes(data.recipes.length)}`)
      : '';
  }

  function pluralRecipes(n) {
    const a = n % 100, b = n % 10;
    if (a > 10 && a < 20) return 'рецептов';
    if (b === 1) return 'рецепт';
    if (b > 1 && b < 5) return 'рецепта';
    return 'рецептов';
  }

  function card(r) {
    const img = el('span', { class: 'recipe-card-photo', role: 'img', 'aria-label': r.photoMediaId ? `Фотография: ${r.title}` : 'Без фотографии' });
    if (r.photoMediaId) {
      mediaUrl(r.photoMediaId).then((url) => {
        if (url) img.style.backgroundImage = `url("${url}")`;
        else img.classList.add('is-empty');
      });
    } else img.classList.add('is-empty');
    return el('button', { type: 'button', class: 'recipe-card', onclick: () => { pageId = r.id; render(); window.scrollTo(0, 0); } },
      img,
      el('span', { class: 'recipe-card-body' },
        el('span', { class: 'recipe-card-title', text: r.title }),
        (r.groups || []).length ? el('span', { class: 'recipe-card-groups', text: r.groups.join(' · ') }) : null));
  }

  /* ---------- Страница рецепта ---------- */

  function renderPage(id) {
    const r = byId(id);
    const page = $('#recipePage');
    if (!r) { page.replaceChildren(); return; }
    const photo = el('div', { class: 'recipe-photo', role: 'img', 'aria-label': r.photoMediaId ? `Фотография: ${r.title}` : 'Фотографии нет' });
    if (r.photoMediaId) {
      mediaUrl(r.photoMediaId).then((url) => { if (url) photo.style.backgroundImage = `url("${url}")`; else photo.classList.add('is-empty'); });
    } else photo.classList.add('is-empty');
    page.replaceChildren(
      el('button', { type: 'button', class: 'btn btn-ghost btn-back-list', onclick: () => { pageId = null; render(); } }, icon('left'), 'Все рецепты'),
      el('article', { class: 'recipe-full card' },
        photo,
        el('h2', { class: 'recipe-full-title', text: r.title }),
        (r.groups || []).length ? el('p', { class: 'recipe-full-groups', text: r.groups.join(' · ') }) : null,
        r.ingredients.length ? el('h3', { class: 'card-subtitle', text: 'Ингредиенты' }) : null,
        r.ingredients.length ? el('ul', { class: 'recipe-ingredients' },
          ...r.ingredients.map((i) => el('li', {},
            el('span', { text: i.name }),
            i.originalAmount ? el('b', { text: i.originalAmount }) : null))) : null,
        r.steps.length ? el('h3', { class: 'card-subtitle', text: 'Приготовление' }) : null,
        r.steps.length ? el('ol', { class: 'recipe-steps' }, ...r.steps.map((s) => el('li', { text: s }))) : null,
        r.sourceUrl ? el('p', { class: 'recipe-source' }, 'Источник: ', el('a', { href: r.sourceUrl, target: '_blank', rel: 'noopener noreferrer', text: r.sourceUrl })) : null,
        el('div', { class: 'dialog-actions recipe-actions' },
          el('button', { type: 'button', class: 'btn btn-primary', onclick: () => ctx.addToPurchases(r.id) }, icon('cart'), 'Добавить в покупки'),
          el('button', { type: 'button', class: 'btn btn-outline', onclick: () => share(r.id) }, icon('upload'), 'Поделиться'),
          el('button', { type: 'button', class: 'btn btn-outline', onclick: () => openForm(r.id) }, icon('edit'), 'Изменить'),
          el('button', { type: 'button', class: 'btn btn-ghost is-danger', onclick: () => remove(r.id) }, icon('trash'), 'Удалить'))));
  }

  /* ---------- Редактор ---------- */

  function groupsEditor(selected) {
    return el('div', { class: 'check-list', role: 'group', 'aria-label': 'Группы' },
      ...RECIPE_GROUPS.map((g) => {
        const input = el('input', { type: 'checkbox', value: g, checked: selected.includes(g) });
        return el('label', { class: 'check-row' }, input, el('span', { class: 'check-box', 'aria-hidden': 'true' }, icon('check')), el('span', { text: g }));
      }));
  }

  async function openForm(id = null, draft = null) {
    editingId = id;
    photoDraft = draft && draft.imageMedia ? draft.imageMedia : null;
    const r = id ? byId(id) : null;
    $('#recipeDlgTitle').textContent = r ? 'Изменить рецепт' : 'Новый рецепт';
    $('#recipeImportNote').hidden = !draft;
    $('#recipeTitle').value = r ? r.title : (draft?.title || '');
    const ing = r ? r.ingredients : draft ? draft.ingredients : [];
    $('#recipeIngredients').value = ing.map((i) => (i.originalAmount ? `${i.name} — ${i.originalAmount}` : i.name)).join('\n');
    $('#recipeSteps').value = (r ? r.steps : draft ? draft.steps : []).join('\n');
    $('#recipeSource').value = r ? r.sourceUrl || '' : (draft?.sourceUrl || '');
    $('#recipeError').hidden = true;
    const box = $('#recipeGroupsBox');
    box.replaceChildren(groupsEditor(r ? r.groups || [] : draft?.groups || []));
    syncPhotoPreview(photoDraft ? photoDraft.id : r ? r.photoMediaId : null);
    openDialog($('#dlgRecipe'));
    if (!r) $('#recipeTitle').focus();
  }

  /** Открыть редактор с данными, загруженными по ссылке (форма проверки перед сохранением) */
  function openFormWithDraft(draft) { openForm(null, draft); }

  async function syncPhotoPreview(mediaId) {
    const img = $('#recipePhotoPreview');
    const note = $('#recipePhotoNote');
    if (mediaId) {
      const url = await mediaUrl(mediaId);
      if (url) { img.style.backgroundImage = `url("${url}")`; img.hidden = false; note.textContent = 'Фотография сохраняется на этом устройстве.'; return; }
    }
    img.hidden = true;
    img.style.backgroundImage = '';
    note.textContent = 'Фотографии нет. Можно добавить — она останется только на этом устройстве.';
  }

  async function pickPhoto(file) {
    if (!file) return;
    const note = $('#recipePhotoNote');
    note.textContent = 'Сохраняю фотографию…';
    try {
      // Старое фото-черновик этого же редактора удаляем, если его нигде нет
      const prevDraft = photoDraft;
      const rec = await saveImageFile(file);
      photoDraft = rec;
      if (prevDraft) await deleteMediaIfUnused(prevDraft.id, (mid) => mediaUsedElsewhere(mid, editingId));
      syncPhotoPreview(rec.id);
    } catch {
      note.textContent = 'Не удалось сохранить фотографию. Попробуйте другую.';
    }
  }

  async function submit(e) {
    e.preventDefault();
    const dlg = $('#dlgRecipe');
    const title = normalizeTitle($('#recipeTitle').value);
    const err = recipeError({ title });
    if (err) {
      const box = $('#recipeError');
      box.textContent = err; box.hidden = false;
      $('#recipeTitle').focus();
      return;
    }
    const groups = [...$('#recipeGroupsBox').querySelectorAll('input:checked')].map((i) => i.value);
    const ingredients = parseIngredientsText($('#recipeIngredients').value)
      .map((i) => ({ id: uid(), name: i.name, originalAmount: i.originalAmount, quantity: null, unit: null, normalizedQuantity: null, normalizedUnit: null }));
    const steps = $('#recipeSteps').value.split('\n').map((s) => s.trim()).filter(Boolean);
    const sourceUrl = $('#recipeSource').value.trim();
    const prev = editingId ? byId(editingId) : null;
    const oldPhoto = prev ? prev.photoMediaId : null;
    const rec = prev
      ? { ...prev, title, groups, ingredients, steps, sourceUrl, updatedAt: Date.now() }
      : { id: uid(), title, groups, ingredients, steps, sourceUrl, photoMediaId: null, createdAt: Date.now(), updatedAt: Date.now() };
    if (photoDraft) rec.photoMediaId = photoDraft.id;
    try {
      await db.put('recipes', rec);
    } catch {
      toast('Не удалось сохранить рецепт');
      return;
    }
    // Заменённое фото удаляем, если оно больше нигде не используется
    if (oldPhoto && oldPhoto !== rec.photoMediaId) await deleteMediaIfUnused(oldPhoto, (mid) => mediaUsedElsewhere(mid, rec.id));
    if (prev) Object.assign(prev, rec); else data.recipes.push(rec);
    photoDraft = null;
    dlg.close('ok');
    toast(prev ? 'Рецепт изменён' : 'Рецепт добавлен');
    render();
    onChange();
  }

  async function remove(id) {
    const r = byId(id);
    if (!r) return;
    const ok = await confirmAction({ title: 'Удалить рецепт?', text: `«${r.title}» будет удалён. Покупки, добавленные из него раньше, останутся.` });
    if (!ok) return;
    try {
      await db.del('recipes', r.id);
    } catch {
      toast('Не удалось удалить рецепт');
      return;
    }
    if (r.photoMediaId) await deleteMediaIfUnused(r.photoMediaId, (mid) => mediaUsedElsewhere(mid, r.id));
    data.recipes = data.recipes.filter((x) => x.id !== r.id);
    if (pageId === r.id) pageId = null;
    render();
    onChange();
    toast('Рецепт удалён', async () => {
      await db.put('recipes', r);
      data.recipes.push(r);
      render();
      onChange();
    });
  }

  /* ---------- Поделиться ---------- */

  function safeFileName(title) {
    return (title.replace(/[\\/:*?"<>|]/g, ' ').trim().replace(/\s+/g, '-') || 'recipe').slice(0, 60);
  }

  /**
   * Отправить рецепт: фото + название + ингредиенты + этапы.
   * Android — системное «Поделиться» с временным файлом фото;
   * в браузере — Web Share API с файлом, иначе текст + отдельное сохранение фото.
   * Отмена системного меню — не ошибка.
   */
  async function share(id) {
    const r = byId(id);
    if (!r) return;
    const text = recipeShareText(r);
    const blob = r.photoMediaId ? await getMediaBlob(r.photoMediaId) : null;

    // Android (Capacitor): фото временным файлом, системное меню
    const C = window.Capacitor;
    if (C && C.isNativePlatform && C.isNativePlatform()) {
      const FS = C.Plugins?.Filesystem, Share = C.Plugins?.Share;
      if (FS && Share) {
        let uri = null;
        try {
          if (blob) {
            const res = await FS.writeFile({ path: `${safeFileName(r.title)}.jpg`, data: blob, directory: 'CACHE' });
            uri = res.uri;
          }
          await Share.share({ title: r.title, text, ...(uri ? { files: [uri] } : {}), dialogTitle: 'Поделиться рецептом' });
          return;
        } catch (e) {
          if (/cancel/i.test(String(e && (e.message || e)))) return; // отмена — не ошибка
        } finally {
          // Временный файл удаляем только после завершения операции
          if (uri) { try { await FS.deleteFile({ path: `${safeFileName(r.title)}.jpg`, directory: 'CACHE' }); } catch {} }
        }
      }
    }

    // Браузер: Web Share API с файлом, если поддерживается
    if (blob && navigator.canShare) {
      const file = new File([blob], `${safeFileName(r.title)}.jpg`, { type: blob.type || 'image/jpeg' });
      try {
        if (navigator.canShare({ files: [file] })) {
          await navigator.share({ title: r.title, text, files: [file] });
          return;
        }
      } catch (e) {
        if (e && e.name === 'AbortError') return;
      }
    }
    if (navigator.share) {
      try { await navigator.share({ title: r.title, text }); return; } catch (e) { if (e && e.name === 'AbortError') return; }
    }

    // Запасной сценарий: текст в буфер, фото — отдельным файлом
    let copied = false;
    try { await navigator.clipboard.writeText(text); copied = true; } catch {}
    if (blob) {
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url; a.download = `${safeFileName(r.title)}.jpg`;
      document.body.append(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10000);
    }
    toast(copied
      ? 'Текст рецепта скопирован' + (blob ? ', фотография сохранена в загрузки' : '')
      : 'Не удалось поделиться — скопируйте текст вручную со страницы рецепта');
  }

  /* ---------- События ---------- */

  function bind() {
    $('#btnRecipeNew').addEventListener('click', () => ctx.openImport('recipe'));
    $('#recipeSearch').addEventListener('input', (e) => { query = e.target.value; renderList(); });
    $('#recipeSearchClear').addEventListener('click', () => { query = ''; $('#recipeSearch').value = ''; renderList(); $('#recipeSearch').focus(); });
    $('#formRecipe').addEventListener('submit', submit);
    $('#recipePhotoFile').addEventListener('change', (e) => { pickPhoto(e.target.files?.[0]); e.target.value = ''; });
  }

  return { load, render, bind, openFormWithDraft };
}
