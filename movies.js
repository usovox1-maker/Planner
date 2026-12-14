// Подраздел «Фильмы» внутри «Заметок»: коллекция и история просмотра.
// Записи — в IndexedDB (movies), постеры — в media, пользовательские жанры — в movieGenres.
import { MOVIE_STATUSES, MOVIE_SORTS, filterMovies, sortMovies, allMovieGenres, movieError, genreNameError, normalizeTitle, todayKey, formatLong } from './logic.js';
import { saveImageFile, mediaUrl, getMediaBlob, deleteMediaIfUnused } from './media.js';

const SORT_LABELS = { added: 'Сначала недавно добавленные', watched: 'По дате просмотра', year: 'По году выхода', rating: 'По моей оценке', genre: 'По жанру' };

export function createMovies(ctx) {
  const { db, data, el, icon, openDialog, confirmAction, toast, $, uid, onChange } = ctx;

  let query = '';
  let genre = 'all';
  let status = 'all';
  let sort = 'added';
  let pageId = null;
  let editingId = null;
  let ratingDraft = null;

  /* ---------- Данные ---------- */

  async function load() {
    try { data.movies = await db.getAll('movies'); } catch { data.movies = []; }
    try { data.movieGenres = await db.getAll('movieGenres'); } catch { data.movieGenres = []; }
  }

  const byId = (id) => data.movies.find((m) => m.id === id);
  const count = () => data.movies.length;

  async function posterUsedElsewhere(mediaId, exceptMovieId) {
    if (data.movies.some((m) => m.id !== exceptMovieId && m.posterMediaId === mediaId)) return true;
    if (Array.isArray(data.recipes) && data.recipes.some((r) => r.photoMediaId === mediaId)) return true;
    return false;
  }

  /* ---------- Список ---------- */

  function render() {
    if (pageId && !byId(pageId)) pageId = null;
    $('#moviesPane').hidden = !!pageId;
    $('#moviePage').hidden = !pageId;
    if (pageId) { renderPage(pageId); return; }
    renderList();
  }

  function renderList() {
    const genres = allMovieGenres(data.movies, data.movieGenres);
    const chips = $('#movieGenres');
    chips.replaceChildren(
      el('button', { type: 'button', class: 'chip' + (genre === 'all' ? ' is-on' : ''), 'aria-pressed': String(genre === 'all'), onclick: () => { genre = 'all'; render(); } }, 'Все фильмы'),
      ...genres.map((g) => el('button', { type: 'button', class: 'chip' + (genre === g ? ' is-on' : ''), 'aria-pressed': String(genre === g), onclick: () => { genre = g; render(); } }, g)),
      el('button', { type: 'button', class: 'chip chip-add', onclick: openGenreForm }, icon('plus'), 'Новый жанр'),
    );
    const sortSel = $('#movieSort');
    if (!sortSel.options.length) MOVIE_SORTS.forEach((s) => sortSel.append(el('option', { value: s, text: SORT_LABELS[s] })));
    sortSel.value = sort;

    $('#movieStatusTabs').replaceChildren(...[['all', 'Все'], ['want', 'Хочу посмотреть'], ['watched', 'Просмотрены']].map(([v, label]) =>
      el('button', { type: 'button', class: 'status-tab' + (status === v ? ' is-on' : ''), 'aria-pressed': String(status === v), onclick: () => { status = v; render(); } }, label)));

    const list = sortMovies(filterMovies(data.movies, { query, genre, status }), sort);
    const emptyAll = $('#moviesEmptyAll');
    const emptySearch = $('#moviesEmptySearch');
    const filtering = query.trim() !== '' || genre !== 'all' || status !== 'all';
    emptyAll.hidden = data.movies.length > 0;
    emptySearch.hidden = !(data.movies.length > 0 && list.length === 0);
    const grid = $('#movieGrid');
    grid.hidden = list.length === 0;
    grid.replaceChildren(...list.map(card));
  }

  function stars(rating) {
    if (!rating) return null;
    return el('span', { class: 'movie-stars', 'aria-label': `Оценка ${rating} из 5` },
      ...[1, 2, 3, 4, 5].map((n) => el('span', { class: 'movie-star' + (n <= rating ? ' is-on' : ''), 'aria-hidden': 'true' }, '★')));
  }

  function posterEl(m, cls) {
    const p = el('span', { class: cls, role: 'img', 'aria-label': m.posterMediaId ? `Постер: ${m.title}` : 'Постера нет' });
    if (m.posterMediaId) {
      mediaUrl(m.posterMediaId).then((url) => {
        if (url) p.style.backgroundImage = `url("${url}")`;
        else p.classList.add('is-empty');
      });
    } else p.classList.add('is-empty');
    return p;
  }

  function card(m) {
    return el('button', { type: 'button', class: 'movie-card', onclick: () => { pageId = m.id; render(); window.scrollTo(0, 0); } },
      posterEl(m, 'movie-card-poster'),
      el('span', { class: 'movie-card-body' },
        el('span', { class: 'movie-status is-' + m.status, text: MOVIE_STATUSES[m.status] || m.status }),
        el('span', { class: 'movie-card-title', text: m.title }),
        el('span', { class: 'movie-card-meta', text: [m.year, ...(m.genres || [])].filter(Boolean).join(' · ') }),
        stars(m.rating)));
  }

  /* ---------- Страница фильма ---------- */

  function renderPage(id) {
    const m = byId(id);
    const page = $('#moviePage');
    if (!m) { page.replaceChildren(); return; }
    page.replaceChildren(
      el('button', { type: 'button', class: 'btn btn-ghost btn-back-list', onclick: () => { pageId = null; render(); } }, icon('left'), 'Коллекция фильмов'),
      el('article', { class: 'movie-full card' },
        posterEl(m, 'movie-poster-full'),
        el('div', { class: 'movie-full-body' },
          el('span', { class: 'movie-status is-' + m.status, text: MOVIE_STATUSES[m.status] || m.status }),
          el('h2', { class: 'movie-full-title', text: m.title }),
          el('p', { class: 'movie-full-meta', text: [m.year, ...(m.genres || [])].filter(Boolean).join(' · ') || ' ' }),
          stars(m.rating),
          m.description ? el('p', { class: 'movie-desc', text: m.description }) : null,
          m.watchedDate ? el('p', { class: 'movie-watched' }, el('b', { text: 'Дата просмотра: ' }), formatLong(m.watchedDate)) : null,
          m.impressions ? el('blockquote', { class: 'movie-impressions', text: `«${m.impressions}»` }) : null,
          el('div', { class: 'dialog-actions movie-actions' },
            m.status === 'want' ? el('button', { type: 'button', class: 'btn btn-primary', onclick: () => openWatched(m.id) }, icon('check'), 'Отметить просмотренным') : null,
            el('button', { type: 'button', class: 'btn btn-outline', onclick: () => openForm(m.id) }, icon('edit'), 'Изменить'),
            el('button', { type: 'button', class: 'btn btn-ghost is-danger', onclick: () => remove(m.id) }, icon('trash'), 'Удалить')))));
  }

  /* ---------- Редактор ---------- */

  function genresEditor(selected) {
    return el('div', { class: 'check-list', role: 'group', 'aria-label': 'Жанры' },
      ...allMovieGenres(data.movies, data.movieGenres).map((g) => {
        const input = el('input', { type: 'checkbox', value: g, checked: selected.includes(g) });
        return el('label', { class: 'check-row' }, input, el('span', { class: 'check-box', 'aria-hidden': 'true' }, icon('check')), el('span', { text: g }));
      }));
  }

  async function syncPosterPreview(mediaId) {
    const img = $('#moviePosterPreview');
    const note = $('#moviePosterNote');
    if (mediaId) {
      const url = await mediaUrl(mediaId);
      if (url) { img.style.backgroundImage = `url("${url}")`; img.hidden = false; note.textContent = 'Постер сохраняется на этом устройстве.'; return; }
    }
    img.hidden = true;
    img.style.backgroundImage = '';
    note.textContent = 'Постера нет. Можно добавить — он останется только на этом устройстве.';
  }

  let posterDraft = null;

  function openForm(id = null, draft = null) {
    editingId = id;
    posterDraft = draft && draft.imageMedia ? draft.imageMedia : null;
    const m = id ? byId(id) : null;
    $('#movieDlgTitle').textContent = m ? 'Изменить фильм' : 'Новый фильм';
    $('#movieImportNote').hidden = !draft;
    $('#movieTitle').value = m ? m.title : (draft?.title || '');
    $('#movieYear').value = m && m.year ? String(m.year) : (draft && draft.year ? String(draft.year) : '');
    $('#movieDesc').value = m ? m.description || '' : (draft?.description || '');
    $('#movieSource').value = m ? m.sourceUrl || '' : (draft?.sourceUrl || '');
    $('#movieError').hidden = true;
    $('#movieGenresBox').replaceChildren(genresEditor(m ? m.genres || [] : draft?.genres || []));
    syncPosterPreview(posterDraft ? posterDraft.id : m ? m.posterMediaId : null);
    openDialog($('#dlgMovie'));
    if (!m) $('#movieTitle').focus();
  }

  /** Открыть редактор с данными, загруженными по ссылке (форма проверки перед сохранением) */
  function openFormWithDraft(draft) { openForm(null, draft); }

  async function pickPoster(file) {
    if (!file) return;
    const note = $('#moviePosterNote');
    note.textContent = 'Сохраняю постер…';
    try {
      const prevDraft = posterDraft;
      const rec = await saveImageFile(file);
      posterDraft = rec;
      if (prevDraft) await deleteMediaIfUnused(prevDraft.id, (mid) => posterUsedElsewhere(mid, editingId));
      syncPosterPreview(rec.id);
    } catch {
      note.textContent = 'Не удалось сохранить постер. Попробуйте другой.';
    }
  }

  async function submit(e) {
    e.preventDefault();
    const dlg = $('#dlgMovie');
    const title = normalizeTitle($('#movieTitle').value);
    const err = movieError({ title });
    if (err) {
      const box = $('#movieError');
      box.textContent = err; box.hidden = false;
      $('#movieTitle').focus();
      return;
    }
    const yearStr = $('#movieYear').value.trim();
    const genres = [...$('#movieGenresBox').querySelectorAll('input:checked')].map((i) => i.value);
    const prev = editingId ? byId(editingId) : null;
    const oldPoster = prev ? prev.posterMediaId : null;
    const rec = prev
      ? { ...prev, title, genres, updatedAt: Date.now() }
      : { id: uid(), title, genres, status: 'want', watchedDate: null, rating: null, impressions: '', posterMediaId: null, addedAt: Date.now(), updatedAt: Date.now() };
    rec.year = yearStr && Number.isInteger(Number(yearStr)) ? Number(yearStr) : null;
    rec.description = $('#movieDesc').value.trim();
    rec.sourceUrl = $('#movieSource').value.trim();
    if (posterDraft) rec.posterMediaId = posterDraft.id;
    try {
      await db.put('movies', rec);
    } catch {
      toast('Не удалось сохранить фильм');
      return;
    }
    if (oldPoster && oldPoster !== rec.posterMediaId) await deleteMediaIfUnused(oldPoster, (mid) => posterUsedElsewhere(mid, rec.id));
    if (prev) Object.assign(prev, rec); else data.movies.push(rec);
    posterDraft = null;
    dlg.close('ok');
    toast(prev ? 'Фильм изменён' : 'Фильм добавлен');
    render();
    onChange();
  }

  /* ---------- Отметка просмотра ---------- */

  function openWatched(id) {
    editingId = id;
    ratingDraft = null;
    $('#watchedDate').value = todayKey();
    $('#watchedImpressions').value = '';
    renderRatingDraft();
    openDialog($('#dlgMovieWatched'));
  }

  function renderRatingDraft() {
    const box = $('#watchedRating');
    box.replaceChildren(
      ...[1, 2, 3, 4, 5].map((n) =>
        el('button', { type: 'button', class: 'movie-star-btn' + (ratingDraft && n <= ratingDraft ? ' is-on' : ''), 'aria-label': `${n} из 5`, 'aria-pressed': String(ratingDraft === n), onclick: () => { ratingDraft = ratingDraft === n ? null : n; renderRatingDraft(); } }, '★')),
      el('span', { class: 'movie-rating-hint', text: ratingDraft ? `${ratingDraft} из 5` : 'без оценки' }));
  }

  async function submitWatched(e) {
    e.preventDefault();
    const m = byId(editingId);
    if (!m) return;
    const date = $('#watchedDate').value;
    const rec = { ...m, status: 'watched', watchedDate: date || todayKey(), rating: ratingDraft, impressions: $('#watchedImpressions').value.trim(), updatedAt: Date.now() };
    try {
      await db.put('movies', rec);
    } catch {
      toast('Не удалось сохранить');
      return;
    }
    Object.assign(m, rec);
    $('#dlgMovieWatched').close('ok');
    toast('Фильм в истории просмотра');
    render();
    onChange();
  }

  /* ---------- Жанры ---------- */

  function renderGenreList() {
    const box = $('#genreList');
    if (!data.movieGenres.length) { box.hidden = true; box.replaceChildren(); return; }
    box.hidden = false;
    box.replaceChildren(...data.movieGenres.map((g) =>
      el('div', { class: 'genre-row' },
        el('span', { text: g.name }),
        el('button', { type: 'button', class: 'icon-btn is-danger', 'aria-label': `Удалить жанр «${g.name}»`, onclick: () => removeGenre(g) }, icon('trash')))));
  }

  function openGenreForm() {
    $('#genreName').value = '';
    $('#genreError').hidden = true;
    renderGenreList();
    openDialog($('#dlgGenre'));
    $('#genreName').focus();
  }

  async function submitGenre(e) {
    e.preventDefault();
    const existing = allMovieGenres(data.movies, data.movieGenres);
    const err = genreNameError($('#genreName').value, existing);
    if (err) {
      const box = $('#genreError');
      box.textContent = err; box.hidden = false;
      $('#genreName').focus();
      return;
    }
    const rec = { id: uid(), name: normalizeTitle($('#genreName').value), createdAt: Date.now() };
    try {
      await db.put('movieGenres', rec);
    } catch {
      toast('Не удалось добавить жанр');
      return;
    }
    data.movieGenres.push(rec);
    $('#genreName').value = '';
    renderGenreList();
    render();
    onChange();
    toast(`Жанр «${rec.name}» добавлен`);
  }

  async function removeGenre(g) {
    // Фильмы не удаляются и не меняются: название остаётся в их карточках
    try {
      await db.del('movieGenres', g.id);
    } catch {
      toast('Не удалось удалить жанр');
      return;
    }
    data.movieGenres = data.movieGenres.filter((x) => x.id !== g.id);
    renderGenreList();
    render();
    onChange();
  }

  /* ---------- Удаление фильма ---------- */

  async function remove(id) {
    const m = byId(id);
    if (!m) return;
    const ok = await confirmAction({ title: 'Удалить фильм?', text: `«${m.title}» будет удалён из коллекции.` });
    if (!ok) return;
    try {
      await db.del('movies', m.id);
    } catch {
      toast('Не удалось удалить фильм');
      return;
    }
    if (m.posterMediaId) await deleteMediaIfUnused(m.posterMediaId, (mid) => posterUsedElsewhere(mid, m.id));
    data.movies = data.movies.filter((x) => x.id !== m.id);
    if (pageId === m.id) pageId = null;
    render();
    onChange();
    toast('Фильм удалён', async () => {
      await db.put('movies', m);
      data.movies.push(m);
      render();
      onChange();
    });
  }

  /* ---------- События ---------- */

  function bind() {
    $('#btnNewMovie').addEventListener('click', () => ctx.openImport('movie'));
    $('#movieSearch').addEventListener('input', (e) => { query = e.target.value; renderList(); });
    $('#movieSort').addEventListener('change', (e) => { sort = e.target.value; render(); });
    $('#formMovie').addEventListener('submit', submit);
    $('#moviePosterFile').addEventListener('change', (e) => { pickPoster(e.target.files?.[0]); e.target.value = ''; });
    $('#formMovieWatched').addEventListener('submit', submitWatched);
    $('#formGenre').addEventListener('submit', submitGenre);
  }

  return { load, render, bind, count, openFormWithDraft };
}
