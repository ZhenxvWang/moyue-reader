/* ==========================================================================
   墨阅 1.1 · 极简主逻辑：启动即书架 / 最少层级 / 保留核心能力
   ========================================================================== */
(function () {
  'use strict';

  const S = {
    books: [], settings: null, stats: { daily: {}, byBook: {} }, bookmarks: {},
    page: 'shelf', filter: 'reading', shelfQuery: '', searchOpen: false,
    sheet: null, modal: null, importing: false, ready: false,
    version: '1.1.0', sheetTimer: null, modalTimer: null
  };
  window.S = S;

  const $ = (sel, root) => (root || document).querySelector(sel);
  const $$ = (sel, root) => Array.from((root || document).querySelectorAll(sel));

  // ------------------------------------------------------------------ 基础工具
  function esc(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }
  function pad2(n) { return String(n).padStart(2, '0'); }
  function dayKey(d) {
    const x = d || new Date();
    return x.getFullYear() + '-' + pad2(x.getMonth() + 1) + '-' + pad2(x.getDate());
  }
  function fmtDate(ts, withYear) {
    if (!ts) return '';
    const d = new Date(ts);
    const now = new Date();
    const base = (d.getMonth() + 1) + '月' + d.getDate() + '日';
    return (withYear || d.getFullYear() !== now.getFullYear()) ? d.getFullYear() + '年' + base : base;
  }
  function fmtDurationShort(sec) {
    sec = Math.max(0, Math.floor(Number(sec) || 0));
    const m = Math.floor(sec / 60);
    if (m < 1) return '不足 1 分钟';
    if (m < 60) return m + ' 分钟';
    const h = Math.floor(m / 60), mm = m % 60;
    return h + ' 小时' + (mm ? ' ' + mm + ' 分' : '');
  }
  function chapterModeLabel(mode) {
    return ({ auto: '自动识别章节', epub: 'EPUB 原生目录', size: '按字数分节', fallback: '按字数分节', html: '网页正文' })[mode] || '自动分章';
  }
  function statusMeta(status) {
    if (status === 'finished' || status === 'archived') return { label: '已读完', icon: 'check', cls: 'finished' };
    return { label: '在读', icon: 'book-open', cls: 'reading' };
  }
  function getBook(id) { return S.books.find(b => b.id === id) || null; }
  function rawPct(book) {
    if (book.status !== 'reading') return 100;
    const p = book.progress && typeof book.progress.percent === 'number' ? book.progress.percent : 0;
    return Math.max(0, Math.min(100, p));
  }
  function displayPct(book) { return Math.floor(rawPct(book) + 1e-6); }

  // ------------------------------------------------------------------ 原生桥
  function call(name) {
    const args = Array.prototype.slice.call(arguments, 1);
    try {
      if (!window.Moyue || typeof window.Moyue[name] !== 'function') return { ok: false, error: 'bridge_unavailable' };
      const raw = window.Moyue[name].apply(window.Moyue, args);
      if (raw === undefined || raw === null || raw === '') return { ok: true };
      return JSON.parse(raw);
    } catch (e) {
      console.error('Bridge call failed: ' + name, e);
      return { ok: false, error: String(e && e.message || e) };
    }
  }
  function fire(name) {
    const args = Array.prototype.slice.call(arguments, 1);
    try {
      if (window.Moyue && typeof window.Moyue[name] === 'function') window.Moyue[name].apply(window.Moyue, args);
    } catch (e) { console.warn('Bridge fire failed: ' + name, e); }
  }
  function vibrate(ms) { fire('vibrate', ms || 10); }

  function toast(msg, type) {
    const root = $('#toastRoot');
    if (!root) return;
    root.classList.toggle('in-reader', !!(window.Reader && Reader.isOpen()));
    while (root.children.length >= 2) root.removeChild(root.firstElementChild);
    const el = document.createElement('div');
    el.className = 'toast' + (type ? ' ' + type : '');
    const ic = type === 'error' ? 'info' : (type === 'success' ? 'check-circle' : 'info');
    el.innerHTML = '<span class="toast-ic">' + icon(ic) + '</span><span>' + esc(msg) + '</span>';
    root.appendChild(el);
    requestAnimationFrame(() => el.classList.add('show'));
    setTimeout(() => {
      el.classList.remove('show');
      setTimeout(() => { if (el.parentNode) el.parentNode.removeChild(el); }, 280);
    }, 2400);
  }

  // ------------------------------------------------------------------ 状态与设置
  function applyBootstrap(boot) {
    S.books = (Array.isArray(boot.books) ? boot.books : []).map(b => {
      if (b && b.status === 'archived') {
        b.status = 'finished';
        if (!b.finishedAt) b.finishedAt = b.archivedAt || Date.now();
      }
      if (b) delete b.archivedAt;
      return b;
    });
    S.settings = boot.settings || {};
    S.stats = boot.stats || { daily: {}, byBook: {} };
    if (!S.stats.daily) S.stats.daily = {};
    if (!S.stats.byBook) S.stats.byBook = {};
    S.bookmarks = boot.bookmarks || {};
    S.version = boot.version || S.version;
    if (!S.settings.reader) S.settings.reader = {};
  }
  function refreshBootstrap() {
    const boot = call('getBootstrap');
    if (boot && boot.books) applyBootstrap(boot);
  }
  function applyBookUpdate(book) {
    if (!book || !book.id) return;
    const i = S.books.findIndex(b => b.id === book.id);
    if (i >= 0) S.books[i] = book; else S.books.push(book);
    if (typeof window.onMoyueBookUpdated === 'function') window.onMoyueBookUpdated(book);
  }
  let settingsSaveTimer = null;
  function queueSettingsSave(patch) {
    if (!window.__pendingSettings) window.__pendingSettings = {};
    const pend = window.__pendingSettings;
    Object.keys(patch).forEach(k => {
      if (k === 'reader') {
        Object.assign(S.settings.reader, patch.reader);
        pend.reader = Object.assign(pend.reader || {}, patch.reader);
      } else {
        S.settings[k] = patch[k];
        pend[k] = patch[k];
      }
    });
    clearTimeout(settingsSaveTimer);
    settingsSaveTimer = setTimeout(flushSettingsSave, 160);
  }
  function flushSettingsSave() {
    if (!window.__pendingSettings) return;
    const keys = Object.keys(window.__pendingSettings);
    if (!keys.length) return;
    clearTimeout(settingsSaveTimer);
    const send = window.__pendingSettings;
    window.__pendingSettings = {};
    const res = call('updateSettings', JSON.stringify(send));
    if (res && res.ok && res.settings) {
      S.settings = Object.assign(S.settings, res.settings);
      if (res.settings.reader) S.settings.reader = Object.assign(S.settings.reader, res.settings.reader);
    }
  }

  // 供 reader.js 使用的公共接口
  window.MY = {
    S, call, fire, esc, icon, toast, vibrate, getBook, statusMeta, chapterModeLabel,
    dayKey, fmtDate, fmtDurationShort, applyBookUpdate, queueSettingsSave,
    openBookSheet, onReaderClosed, openConfirm
  };

  // ------------------------------------------------------------------ 生成封面
  const COVER_ARTS = [
    '<svg viewBox="0 0 100 133" preserveAspectRatio="none"><circle cx="29" cy="20" r="12" fill="#E3B776"/><circle cx="29" cy="20" r="16" fill="none" stroke="#E3B776" stroke-opacity=".3" stroke-width=".5"/><path d="M8 133 C16 110 24 96 38 86 C48 79 58 78 68 82" fill="none" stroke="#E7C58E" stroke-opacity=".42" stroke-width=".9"/><path d="M25 102 C17 96 14 89 15 82 C23 87 27 93 27 100 Z" fill="#E7C58E" fill-opacity=".26" stroke="#E7C58E" stroke-opacity=".45" stroke-width=".5"/><path d="M35 91 C41 83 48 80 56 80 C52 88 46 92 38 93 Z" fill="#E7C58E" fill-opacity=".22" stroke="#E7C58E" stroke-opacity=".42" stroke-width=".5"/><path d="M42 103 C48 96 56 94 64 96 C59 103 52 106 44 106 Z" fill="#E7C58E" fill-opacity=".2" stroke="#E7C58E" stroke-opacity=".38" stroke-width=".5"/><circle cx="45" cy="86" r="4.5" fill="#D07A55" fill-opacity=".8"/><circle cx="45" cy="86" r="7" fill="none" stroke="#E7C58E" stroke-opacity=".32" stroke-width=".5"/><path d="M0 119 C22 112 38 117 54 124 C70 131 86 126 100 119 L100 133 L0 133 Z" fill="#0B211B" opacity=".5"/></svg>',
    '<svg viewBox="0 0 100 133" preserveAspectRatio="none"><circle cx="50" cy="40" r="23" fill="#F5E6CC"/><circle cx="50" cy="40" r="29" fill="none" stroke="#F5E6CC" stroke-opacity=".3" stroke-width=".6"/><path d="M0 82 C18 74 34 76 50 84 C66 92 82 90 100 80 L100 133 L0 133 Z" fill="#8F3825" opacity=".42"/><path d="M0 98 C22 90 40 96 56 102 C72 108 88 104 100 96" fill="none" stroke="#F5E6CC" stroke-opacity=".32" stroke-width=".7"/><path d="M0 111 C24 103 42 109 60 115 C76 120 88 116 100 110" fill="none" stroke="#F5E6CC" stroke-opacity=".2" stroke-width=".7"/></svg>',
    '<svg viewBox="0 0 100 133" preserveAspectRatio="none"><circle cx="26" cy="22" r="8.5" fill="#E5BF85"/><circle cx="26" cy="22" r="12.5" fill="none" stroke="#E5BF85" stroke-opacity=".28" stroke-width=".5"/><circle cx="60" cy="16" r=".8" fill="#DDE9EC" opacity=".8"/><circle cx="72" cy="29" r=".6" fill="#DDE9EC" opacity=".6"/><circle cx="42" cy="38" r=".6" fill="#DDE9EC" opacity=".55"/><circle cx="18" cy="54" r=".7" fill="#DDE9EC" opacity=".5"/><circle cx="82" cy="52" r=".5" fill="#DDE9EC" opacity=".45"/><path d="M0 96 C18 88 32 94 48 100 C64 106 82 102 100 92 L100 133 L0 133 Z" fill="#2F657E" opacity=".55"/><path d="M0 110 C20 102 36 108 52 114 C68 120 84 116 100 108 L100 133 L0 133 Z" fill="#0A1D2B" opacity=".62"/><path d="M0 122 C18 116 34 120 50 124 C66 128 84 124 100 118" fill="none" stroke="#CFE0E4" stroke-opacity=".22" stroke-width=".7"/></svg>',
    '<svg viewBox="0 0 100 133" preserveAspectRatio="none"><path d="M84 9 C78 22 82 32 76 44 C72 52 72 60 78 68" fill="none" stroke="#2C4C41" stroke-opacity=".45" stroke-width=".8"/><path d="M80 26 C86 22 90 20 94 21 C91 26 87 29 82 29 Z" fill="#2C4C41" fill-opacity=".26"/><path d="M80 40 C74 35 69 34 64 35 C67 41 72 44 78 43 Z" fill="#2C4C41" fill-opacity=".22"/><path d="M76 52 C82 48 88 48 92 50 C88 55 82 57 77 55 Z" fill="#2C4C41" fill-opacity=".2"/><path d="M0 101 C18 87 30 92 42 100 C54 84 68 81 82 93 C90 99 96 97 100 93 L100 133 L0 133 Z" fill="#2C4C41" opacity=".15"/><path d="M0 115 C20 104 36 108 52 116 C66 122 84 120 100 110 L100 133 L0 133 Z" fill="#2C4C41" opacity=".22"/><path d="M0 126 C18 118 38 122 54 127 C72 131 88 126 100 121 L100 133 L0 133 Z" fill="#2C4C41" opacity=".26"/></svg>',
    '<svg viewBox="0 0 100 133" preserveAspectRatio="none"><path d="M19 12 A14 14 0 1 0 34 34 A11.5 11.5 0 1 1 19 12 Z" fill="#E9CF9A" opacity=".92"/><circle cx="50" cy="18" r=".9" fill="#EDE3D2" opacity=".8"/><circle cx="62" cy="34" r=".6" fill="#EDE3D2" opacity=".6"/><circle cx="40" cy="12" r=".6" fill="#EDE3D2" opacity=".55"/><circle cx="34" cy="48" r=".7" fill="#EDE3D2" opacity=".5"/><circle cx="82" cy="58" r=".7" fill="#EDE3D2" opacity=".45"/><path d="M0 106 C20 94 36 98 52 106 C66 112 84 108 100 98 L100 133 L0 133 Z" fill="#17152B" opacity=".6"/><path d="M0 121 C18 114 36 118 52 123 C68 127 86 122 100 116 L100 133 L0 133 Z" fill="#121021" opacity=".65"/></svg>',
    '<svg viewBox="0 0 100 133" preserveAspectRatio="none"><circle cx="76" cy="22" r="9.5" fill="#F8F2E6" opacity=".85"/><path d="M0 94 C14 82 26 78 38 88 C48 74 62 70 76 84 C86 74 94 76 100 82 L100 133 L0 133 Z" fill="#4F7A6A" opacity=".42"/><path d="M0 108 C16 98 30 96 44 104 C58 94 74 92 88 102 C94 98 98 98 100 100 L100 133 L0 133 Z" fill="#2F5A4C" opacity=".52"/><path d="M0 122 C22 114 36 116 52 122 C68 126 84 122 100 114 L100 133 L0 133 Z" fill="#1E4238" opacity=".66"/></svg>'
  ];

  function authorForCover(author) {
    let a = (author || '').trim();
    if (!a || a === '未知作者' || a === '佚名') return '佚名 著';
    if (/[著编选译注绘校]$/.test(a)) return a;
    return a + ' 著';
  }
  function coverInner(book) {
    if (book.coverThumb) {
      return '<img src="' + esc(book.coverThumb) + '" alt="《' + esc(book.title) + '》封面" draggable="false">';
    }
    let style = ((Number(book.coverStyle) || 0) % 6 + 6) % 6;
    const title = book.title || '未命名书籍';
    const n = Array.from(title).length;
    // 竖排模板只用于纯中文且不太长的书名；含英文或过长的书名改用横排模板
    const preferHorizontal = n > 10 || /[A-Za-z]/.test(title);
    if (preferHorizontal && (style === 0 || style === 2 || style === 4)) {
      style = style === 0 ? 3 : (style === 2 ? 5 : 1);
    }
    const vertical = style === 0 || style === 2 || style === 4;
    let fs;
    if (vertical) fs = n <= 4 ? 15.2 : Math.min(14.4, 82 / n);
    else if (n <= 6) fs = Math.min(14.8, 69 / n);
    else fs = Math.min(12.8, 136 / n);
    if (n > 16) fs = Math.min(fs, vertical ? 5.2 : 8.2);
    const cls = vertical ? 'vertical' : 'horizontal';
    let authorText = authorForCover(book.author);
    if (vertical) authorText = authorText.replace(/\s+/g, '');
    return '<div class="gc gc' + style + ' ' + cls + '">' +
      '<div class="gc-art">' + COVER_ARTS[style] + '</div>' +
      '<div class="gc-title" style="font-size:' + fs.toFixed(1) + 'cqw">' + esc(title) + '</div>' +
      '<div class="gc-author' + (Array.from(authorText).length > 5 ? ' long' : '') + '">' + esc(authorText) + '</div>' +
      '<div class="gc-seal"><span>墨</span><span>阅</span></div>' +
      '</div>';
  }

  // ------------------------------------------------------------------ 书架（首页）
  function filteredBooks() {
    const q = S.shelfQuery.trim().toLowerCase();
    let list;
    if (q) {
      // 搜索在全部书籍中查找
      list = S.books.filter(b => (b.title || '').toLowerCase().includes(q) || (b.author || '').toLowerCase().includes(q) || (b.format || '').toLowerCase().includes(q));
    } else if (S.filter === 'reading' || S.filter === 'finished') {
      list = S.books.filter(b => b.status === S.filter);
    } else {
      list = S.books.slice();
    }
    return list.slice().sort((a, b) => ((b.lastReadAt || 0) - (a.lastReadAt || 0)) || ((b.addedAt || 0) - (a.addedAt || 0)));
  }

  function bookCardHtml(b) {
    const pct = displayPct(b);
    const showProg = b.status === 'reading' && pct > 0;
    const finished = b.status === 'finished' || b.status === 'archived';
    const meta = esc(b.author || '未知作者');
    const badge = finished ? '<span class="cover-badge">' + icon('check') + '<span>已读完</span></span>' : '';
    return '<div class="book-card" data-id="' + esc(b.id) + '">' +
      '<div class="cover' + (finished ? ' is-finished' : '') + '" role="button" tabindex="0" data-action="open-book" data-id="' + esc(b.id) + '" aria-label="打开《' + esc(b.title) + '》' + (finished ? '，已读完' : '') + '，长按可管理">' + coverInner(b) + badge + '</div>' +
      '<div class="book-progress ' + (showProg ? 'has' : '') + '"><i style="width:' + (showProg ? Math.max(2, pct) : 0) + '%"></i></div>' +
      '<div class="book-title" data-action="open-book" data-id="' + esc(b.id) + '">' + esc(b.title) + '</div>' +
      '<div class="book-meta">' + meta + '</div>' +
      '</div>';
  }

  function emptyShelfHtml() {
    const q = S.shelfQuery.trim();
    if (q) {
      return '<div class="empty"><h2 class="empty-title">没有找到“' + esc(q) + '”</h2><div class="empty-text">换个书名或作者试试。</div>' +
        '<div class="empty-actions"><button class="btn text" data-action="clear-search">清空搜索</button></div></div>';
    }
    let title, text, actions;
    if (S.filter === 'reading') {
      title = '没有在读的书';
      text = S.books.length > 0 ? '读完的书都在“已读完”和“全部”里。' : '导入一本本地电子书，开始阅读。';
      actions = S.books.length > 0
        ? '<button class="btn text" data-action="filter-all">查看全部</button>'
        : '<button class="btn primary" data-action="import">导入书籍</button>';
    } else if (S.filter === 'finished') {
      title = '还没有读完的书';
      text = '读到最后一页，标记为读完，它就会出现在这里。';
      actions = S.books.length === 0
        ? '<button class="btn primary" data-action="import">导入书籍</button>'
        : '<button class="btn text" data-action="' + (S.books.some(b => b.status === 'reading') ? 'show-reading' : 'filter-all') + '">' + (S.books.some(b => b.status === 'reading') ? '查看在读' : '查看全部') + '</button>';
    } else {
      title = '书架是空的'; text = '导入一本本地电子书，开始阅读。';
      actions = '<button class="btn primary" data-action="import">导入书籍</button>';
    }
    return '<div class="empty"><h2 class="empty-title">' + title + '</h2><div class="empty-text">' + text + '</div><div class="empty-actions">' + actions + '</div></div>';
  }

  function booksAreaHtml() {
    const list = filteredBooks();
    if (!list.length) return emptyShelfHtml();
    return '<div class="book-grid">' + list.map(bookCardHtml).join('') + '</div>';
  }

  function renderShelfBooks() {
    const area = $('#shelfBooks');
    if (!area) { renderShelf(); return; }
    area.innerHTML = booksAreaHtml();
  }

  function renderShelf() {
    const root = $('#page-shelf');
    if (!root) return;
    const filters = [['reading', '在读'], ['finished', '已读完'], ['all', '全部']];
    root.innerHTML = '<div class="page-inner">' +
      '<header class="topbar">' +
      '<div class="wordmark">墨阅</div>' +
      '<div class="top-actions">' +
      '<button class="icon-btn" data-action="open-search" aria-label="搜索书架">' + icon('search') + '</button>' +
      '<button class="icon-btn" data-action="import" aria-label="导入书籍">' + icon('plus') + '</button>' +
      '<button class="icon-btn" data-action="about" aria-label="关于墨阅">' + icon('alert-circle') + '</button>' +
      '</div></header>' +
      '<div class="search-row" id="searchRow" ' + (S.searchOpen ? '' : 'hidden') + '>' +
      icon('search') +
      '<input id="shelfSearchInput" type="search" placeholder="搜索书名或作者" value="' + esc(S.shelfQuery) + '" autocomplete="off" enterkeyhint="search" aria-label="搜索书架">' +
      '<button class="search-cancel" data-action="close-search">取消</button>' +
      '</div>' +
      '<nav class="filters" aria-label="书籍筛选" ' + (S.searchOpen ? 'hidden' : '') + '>' +
      filters.map(([k, label]) => '<button class="filter ' + (S.filter === k ? 'active' : '') + '" data-action="filter" data-filter="' + k + '" aria-pressed="' + (S.filter === k) + '">' + label + '</button>').join('') +
      '</nav>' +
      '<div id="shelfBooks">' + booksAreaHtml() + '</div>' +
      '</div>';
    if (S.searchOpen) {
      const inp = $('#shelfSearchInput');
      if (inp) setTimeout(() => { try { inp.focus({ preventScroll: true }); } catch (e) { inp.focus(); } }, 60);
    }
  }

  function openShelfSearch() {
    S.searchOpen = true;
    S.shelfQuery = '';
    renderShelf();
  }
  function closeShelfSearch() {
    S.searchOpen = false;
    S.shelfQuery = '';
    renderShelf();
  }
  function clearShelfSearch() {
    S.shelfQuery = '';
    renderShelf();
    setTimeout(() => { const i = $('#shelfSearchInput'); if (i) i.focus(); }, 50);
  }

  // 书架即唯一主页面；“我的”已移除，右上角圆圈叹号直接打开“关于”
  function renderCurrentPage() {
    renderShelf();
  }

  // ------------------------------------------------------------------ 页面动作
  function openBook(bookId) {
    const b = getBook(bookId);
    if (!b) { toast('书籍不存在', 'error'); return; }
    if (window.Reader) Reader.open(bookId);
  }

  function doImport() { fire('pickBooks'); }

  let suppressClickUntil = 0;
  function handleAction(action, el, e) {
    if (Date.now() < suppressClickUntil && action === 'open-book') { e.preventDefault(); return; }
    const id = el.dataset.id;
    switch (action) {
      case 'open-search': openShelfSearch(); break;
      case 'close-search': closeShelfSearch(); break;
      case 'clear-search': clearShelfSearch(); break;
      case 'filter': S.filter = el.dataset.filter || 'all'; renderShelf(); break;
      case 'filter-all': S.filter = 'all'; renderShelf(); break;
      case 'show-reading': S.filter = 'reading'; renderShelf(); break;
      case 'show-finished': S.filter = 'finished'; renderShelf(); break;
      case 'import': doImport(); break;
      case 'open-book': if (id) openBook(id); break;
      case 'about': openSheet('about'); break;
      default: break;
    }
  }

  // ------------------------------------------------------------------ 弹层
  function openSheet(type, payload) {
    S.sheet = Object.assign({ type }, payload || {});
    let html = '';
    if (type === 'book') html = bookSheetHtml(S.sheet.bookId);
    else if (type === 'rechapter') html = rechapterSheetHtml(S.sheet.bookId);
    else if (type === 'about') html = aboutSheetHtml();
    if (!html) { S.sheet = null; return; }
    clearTimeout(S.sheetTimer);
    const root = $('#sheetRoot');
    root.innerHTML = '<div class="sheet-backdrop" data-sheet-close></div><section class="sheet" role="dialog" aria-modal="true">' + html + '</section>';
    requestAnimationFrame(() => {
      const bd = root.querySelector('.sheet-backdrop'), sh = root.querySelector('.sheet');
      if (bd) bd.classList.add('open');
      if (sh) sh.classList.add('open');
    });
  }
  function closeSheet() {
    if (!S.sheet) return;
    S.sheet = null;
    const root = $('#sheetRoot');
    $$('.sheet-backdrop, .sheet', root).forEach(el => el.classList.remove('open'));
    clearTimeout(S.sheetTimer);
    S.sheetTimer = setTimeout(() => { if (!S.sheet) root.innerHTML = ''; }, 330);
  }
  function openBookSheet(bookId) {
    if (!getBook(bookId)) return;
    openSheet('book', { bookId });
  }

  function bookSheetHtml(bookId) {
    const b = getBook(bookId);
    if (!b) return '';
    const isReading = b.status === 'reading';
    const st = statusMeta(b.status);
    const pct = isReading ? rawPct(b) : 100;
    const pctShow = Math.floor(pct + 1e-6);
    const sec = (Number(b.readingTimeMs) || 0) / 1000;
    const author = (!b.author || b.author === '未知作者') ? '佚名' : b.author;
    const dateTs = b.finishedAt;
    const statusLine = st.label + (!isReading && dateTs ? ' · ' + fmtDate(dateTs, true) : '');
    const metaParts = [(b.chapterCount || 0) + ' 章', b.format || 'TXT'];
    if (isReading) metaParts.push('已读 ' + pctShow + '%');
    if (sec >= 60) metaParts.push('阅读 ' + fmtDurationShort(sec));
    if (Number(b.bookmarkCount) > 0) metaParts.push(b.bookmarkCount + ' 个书签');

    let mainAction, mainLabel, mainIcon;
    if (isReading) { mainAction = 'continue'; mainLabel = '继续阅读'; mainIcon = 'book-open'; }
    else { mainAction = 'reread'; mainLabel = '重新阅读'; mainIcon = 'rotate-ccw'; }

    const actions = [];
    const hasDesignCover = !b.coverThumb;
    if (isReading) {
      actions.push(['finish', 'check', '标记为读完', '']);
      actions.push(['rechapter', 'list', '重新分章', '']);
      if (hasDesignCover) actions.push(['cover', 'palette', '更换封面', '']);
      actions.push(['delete', 'trash', '移出书架', 'danger']);
    } else {
      if (hasDesignCover) actions.push(['cover', 'palette', '更换封面', '']);
      actions.push(['delete', 'trash', '移出书架', 'danger']);
    }
    const rows = actions.map(a => '<button class="bs-row ' + a[3] + '" data-bs-action="' + a[0] + '">' + icon(a[1]) + '<span>' + a[2] + '</span>' + icon('chevron-right', 'row-chev') + '</button>').join('');
    let note = '';
    if (isReading && pct >= 99.5) note = '<div class="bs-note">已到全书末尾，继续翻页即可进入全书完页面。</div>';

    return '<div class="sheet-handle"></div>' +
      '<button class="sheet-close" data-sheet-close aria-label="关闭">' + icon('x') + '</button>' +
      '<div class="bs-head">' +
      '<div class="bs-cover"><div class="cover">' + coverInner(b) + '</div></div>' +
      '<div class="bs-info">' +
      '<div class="bs-status ' + st.cls + '">' + esc(statusLine) + '</div>' +
      '<div class="bs-title">' + esc(b.title) + '</div>' +
      '<div class="bs-author">' + esc(author) + '</div>' +
      '<div class="bs-meta">' + esc(metaParts.join(' · ')) + '</div>' +
      '</div></div>' +
      (isReading && pctShow > 0 ? '<div class="bs-bar"><i style="width:' + Math.max(2, pctShow) + '%"></i></div>' : '') +
      '<button class="bs-main" data-bs-action="' + mainAction + '">' + icon(mainIcon) + mainLabel + '</button>' +
      '<div class="bs-actions">' + rows + '</div>' + note;
  }

  function rechapterSheetHtml(bookId) {
    const b = getBook(bookId);
    if (!b) return '';
    return '<div class="sheet-handle"></div><button class="sheet-close" data-sheet-close aria-label="关闭">' + icon('x') + '</button>' +
      '<div class="sheet-title">重新分章</div>' +
      '<div class="sheet-sub">当前 ' + (b.chapterCount || 0) + ' 章。重新分章会清除书签并回到开头。</div>' +
      '<div class="bs-actions" style="margin-top:16px">' +
      '<button class="opt-row" data-rc-mode="auto"><span class="opt-main"><b>自动识别章节标题</b><span>识别“第X章 / 节 / 回 / 卷”“序章 / 尾声 / 番外”“Chapter X”等标题</span></span>' + icon('chevron-right', 'row-chev') + '</button>' +
      '<button class="opt-row" data-rc-mode="size"><span class="opt-main"><b>按字数自动分节</b><span>忽略原标题，约每 3200 字一节，适合没有章节的长文</span></span>' + icon('chevron-right', 'row-chev') + '</button>' +
      '</div>';
  }

  function aboutSheetHtml() {
    return '<div class="sheet-handle"></div><button class="sheet-close" data-sheet-close aria-label="关闭">' + icon('x') + '</button>' +
      '<div class="sheet-title">关于墨阅</div>' +
      '<div class="about-body">' +
      '<p>墨阅 ' + esc(S.version) + ' · 本地电子书阅读器。导入 TXT、EPUB 或 HTML，自动分章，离线阅读；读完可以标记为已读完，在“已读完”与“全部”里随时回看。</p>' +
      '<h4>开源致谢</h4>' +
      '<p>内嵌字体“霞鹜文楷 LXGW WenKai”（v1.510，SIL Open Font License 1.1，许可文件随字体一并打包）；图标线条风格参考 Lucide（ISC License）；交互与产品体验参考开源阅读器 Legado、Readium、Foliate 及主流阅读器。界面、分页引擎与全部代码为原创实现。</p>' +
      '<h4>隐私</h4>' +
      '<p>不申请网络权限，无账号、无广告。书籍、进度、书签与统计只保存在本机，卸载即清除；仅申请震动权限用于轻触反馈。</p>' +
      '<h4>支持格式</h4>' +
      '<p>TXT（自动识别 UTF-8 / UTF-16 / GB18030 / Big5）、EPUB（提取文字、目录与封面）、HTML；不支持 PDF、MOBI、AZW3 及带 DRM 的电子书。</p>' +
      '</div>' +
      '<div class="about-end">把每一页，读成自己的时光。</div>';
  }

  // ------------------------------------------------------------------ 确认框
  function openConfirm(opts) {
    S.modal = opts;
    clearTimeout(S.modalTimer);
    const root = $('#modalRoot');
    const confirmCls = opts.confirmClass === 'danger' ? 'danger' : 'primary';
    const cancelHtml = opts.hideCancel ? '' : '<button class="modal-btn" data-modal="cancel">' + esc(opts.cancelText || '取消') + '</button>';
    root.innerHTML = '<div class="modal-backdrop" data-modal-backdrop><div class="modal-card" role="alertdialog" aria-modal="true" aria-label="' + esc(opts.title) + '">' +
      '<h3 class="modal-title">' + esc(opts.title) + '</h3>' +
      '<div class="modal-text">' + (opts.htmlText || esc(opts.text || '')) + '</div>' +
      '<div class="modal-actions' + (opts.hideCancel ? ' single' : '') + '">' + cancelHtml + '<button class="modal-btn ' + confirmCls + '" data-modal="confirm">' + esc(opts.confirmText || '确定') + '</button></div>' +
      '</div></div>';
    requestAnimationFrame(() => { const bd = root.querySelector('.modal-backdrop'); if (bd) bd.classList.add('open'); });
  }
  function closeModal(runConfirm) {
    const m = S.modal;
    if (!m) return;
    S.modal = null;
    const root = $('#modalRoot');
    $$('.modal-backdrop', root).forEach(el => el.classList.remove('open'));
    clearTimeout(S.modalTimer);
    S.modalTimer = setTimeout(() => { if (!S.modal) root.innerHTML = ''; }, 230);
    if (runConfirm && typeof m.onConfirm === 'function') setTimeout(() => { try { m.onConfirm(); } catch (e) { console.error(e); } }, 10);
  }

  // ------------------------------------------------------------------ 书籍操作
  function markFinished(bookId) {
    const res = call('setStatus', bookId, 'finished');
    if (!res || !res.ok) { toast((res && res.error) || '操作失败', 'error'); return; }
    applyBookUpdate(res.book);
    closeSheet();
    if (S.filter === 'reading') S.filter = 'finished';
    if (!(window.Reader && Reader.isOpen())) renderCurrentPage();
    toast('《' + res.book.title + '》已读完，已加入“已读完”', 'success');
  }
  function confirmFinish(bookId) {
    const b = getBook(bookId);
    if (!b || b.status !== 'reading') return;
    const pct = displayPct(b);
    if (pct < 95) {
      openConfirm({
        title: '提前标记为读完？', text: '当前读到 ' + pct + '%。标记后会计入已读完，仍可随时重新阅读。',
        confirmText: '标记为读完', onConfirm: () => markFinished(bookId)
      });
    } else markFinished(bookId);
  }
  function confirmReread(bookId) {
    const b = getBook(bookId);
    if (!b) return;
    openConfirm({
      title: '从头开始阅读？', text: '阅读进度会回到开头，已添加的书签会保留。', confirmText: '重新开始',
      onConfirm: () => {
        closeSheet();
        const res = call('setStatus', bookId, 'reading');
        if (!res || !res.ok) { toast((res && res.error) || '操作失败', 'error'); return; }
        applyBookUpdate(res.book);
        if (S.filter === 'finished') S.filter = 'reading';
        const wasOpen = window.Reader && Reader.isOpen();
        toast('已回到开头', 'success');
        if (wasOpen) Reader.open(bookId, { force: true });
        else if (window.Reader) Reader.open(bookId);
      }
    });
  }
  function confirmDelete(bookId) {
    const b = getBook(bookId);
    if (!b) return;
    openConfirm({
      title: '移出书架？', text: '《' + b.title + '》的阅读进度、书签和阅读时长将一并删除，手机里的原始文件不受影响。',
      confirmText: '移出书架', confirmClass: 'danger',
      onConfirm: () => {
        closeSheet();
        const res = call('deleteBook', bookId);
        if (!res || !res.ok) { toast((res && res.error) || '移出失败', 'error'); return; }
        S.books = S.books.filter(x => x.id !== bookId);
        delete S.bookmarks[bookId];
        if (window.Reader && Reader.isOpen() && Reader.currentBookId === bookId) Reader.close(true);
        renderCurrentPage();
        toast('已移出书架', 'success');
      }
    });
  }
  function chooseRechapter(mode) {
    const sh = S.sheet;
    if (!sh || sh.type !== 'rechapter') return;
    const bookId = sh.bookId;
    const b = getBook(bookId);
    if (!b) return;
    const modeName = mode === 'size' ? '按字数自动分节' : '自动识别章节标题';
    openConfirm({
      title: '重新分章？', text: '按“' + modeName + '”重新整理，阅读进度会回到开头，书签会被清除。', confirmText: '开始分章',
      onConfirm: () => {
        const res = call('rechapter', bookId, mode);
        if (!res || !res.ok) { toast((res && res.error) || '重新分章失败', 'error'); return; }
        if (res.book) applyBookUpdate(res.book);
        S.bookmarks[bookId] = [];
        closeSheet();
        const n = res.chapters || (res.book && res.book.chapterCount) || 0;
        toast('已重新分为 ' + n + ' 章', 'success');
        if (window.Reader && Reader.isOpen() && Reader.currentBookId === bookId) Reader.open(bookId, { force: true });
        else renderCurrentPage();
      }
    });
  }
  function cycleCover(bookId) {
    const b = getBook(bookId);
    if (!b) return;
    const next = ((Number(b.coverStyle) || 0) + 1) % 6;
    const res = call('setCoverStyle', bookId, next);
    if (!res || !res.ok || !res.book) { toast('更换封面失败', 'error'); return; }
    applyBookUpdate(res.book);
    if (S.sheet && S.sheet.type === 'book' && S.sheet.bookId === bookId) {
      const root = $('#sheetRoot');
      const old = root.querySelector('.sheet');
      const top = old ? old.scrollTop : 0;
      root.innerHTML = '<div class="sheet-backdrop open" data-sheet-close></div><section class="sheet open" role="dialog" aria-modal="true">' + bookSheetHtml(bookId) + '</section>';
      const s2 = root.querySelector('.sheet');
      if (s2) s2.scrollTop = top;
    }
    if (!(window.Reader && Reader.isOpen())) renderCurrentPage();
    toast('已更换封面');
  }

  function handleBookSheetAction(action) {
    const sh = S.sheet;
    if (!sh) return;
    const bookId = sh.bookId;
    const b = getBook(bookId);
    if (!b) { closeSheet(); return; }
    switch (action) {
      case 'continue':
        closeSheet();
        if (window.Reader && Reader.isOpen()) return;
        if (window.Reader) Reader.open(bookId);
        break;
      case 'finish': confirmFinish(bookId); break;
      case 'rechapter': openSheet('rechapter', { bookId }); break;
      case 'cover': cycleCover(bookId); break;
      case 'delete': confirmDelete(bookId); break;
      case 'reread': confirmReread(bookId); break;
      default: break;
    }
  }

  // ------------------------------------------------------------------ 导入事件
  function showImportOverlay(on, count) {
    S.importing = !!on;
    const ov = $('#importOverlay');
    if (!ov) return;
    if (on) {
      $('#importTitle').textContent = '正在导入';
      $('#importSub').textContent = count > 1 ? '共 ' + count + ' 个文件，正在识别章节…' : '正在识别章节与封面…';
      ov.classList.add('show');
      ov.setAttribute('aria-hidden', 'false');
    } else {
      ov.classList.remove('show');
      ov.setAttribute('aria-hidden', 'true');
    }
  }
  function showImportFailures(failed, addedCount) {
    const items = failed.slice(0, 8).map(f => '<li><b>' + esc(f.name) + '</b><span>' + esc(f.error || '无法导入') + '</span></li>').join('');
    const more = failed.length > 8 ? '<p style="margin:8px 0 0">另有 ' + (failed.length - 8) + ' 个文件未能导入。</p>' : '';
    openConfirm({
      title: addedCount > 0 ? '部分文件未能导入' : '导入未完成',
      htmlText: '<ul class="fail-list">' + items + '</ul>' + more,
      hideCancel: true, confirmText: '知道了'
    });
  }
  function handleImportDone(ev) {
    showImportOverlay(false);
    const added = Array.isArray(ev.added) ? ev.added : [];
    const failed = Array.isArray(ev.failed) ? ev.failed : [];
    refreshBootstrap();
    if (!(window.Reader && Reader.isOpen())) renderCurrentPage();
    if (added.length > 0 && failed.length === 0) {
      const names = added.slice(0, 2).map(x => '《' + x.title + '》').join('、') + (added.length > 2 ? ' 等 ' + added.length + ' 本' : '');
      toast('已导入 ' + names, 'success');
    }
    if (failed.length > 0) setTimeout(() => showImportFailures(failed, added.length), added.length ? 320 : 60);
    if (ev.fromIntent && added.length === 1 && failed.length === 0 && window.Reader && !Reader.isOpen()) {
      setTimeout(() => { if (window.Reader) Reader.open(added[0].id); }, 120);
    }
  }
  function handleNativeEvent(raw) {
    let ev;
    try { ev = typeof raw === 'string' ? JSON.parse(raw) : raw; } catch (e) { return; }
    if (!ev || !ev.type) return;
    if (ev.type === 'import_start') showImportOverlay(true, ev.count || 1);
    else if (ev.type === 'import_done') handleImportDone(ev);
  }
  function drainEvents() {
    const arr = call('pollEvents');
    if (Array.isArray(arr)) arr.forEach(handleNativeEvent);
  }

  // 原生回调
  window.moyueOnEvent = function (raw) { handleNativeEvent(raw); };
  function applyInsets(ins) {
    if (!ins) return;
    const st = document.documentElement.style;
    st.setProperty('--safe-top', (Number(ins.top) || 0) + 'px');
    st.setProperty('--safe-bottom', (Number(ins.bottom) || 0) + 'px');
    st.setProperty('--safe-left', (Number(ins.left) || 0) + 'px');
    st.setProperty('--safe-right', (Number(ins.right) || 0) + 'px');
    st.setProperty('--ime-bottom', (Number(ins.ime) || 0) + 'px');
  }
  window.moyueOnInsets = function (raw) {
    let ins; try { ins = typeof raw === 'string' ? JSON.parse(raw) : raw; } catch (e) { return; }
    applyInsets(ins);
  };
  window.moyueOnAppPause = function () { if (window.Reader) Reader.onAppPause(); flushSettingsSave(); };
  window.moyueOnAppResume = function () { if (window.Reader) Reader.onAppResume(); };
  window.moyueVolumeKey = function (dir) { if (window.Reader) Reader.onVolumeKey(dir); };
  window.moyueHandleBack = function () {
    if (S.modal) { closeModal(false); return true; }
    if (S.sheet) { closeSheet(); return true; }
    if (window.Reader && Reader.isOpen()) { Reader.handleBack(); return true; }
    if (S.searchOpen) { closeShelfSearch(); return true; }
    return false;
  };

  // 阅读器退出后的界面协作
  function onReaderClosed() {
    renderShelf();
  }

  // ------------------------------------------------------------------ 事件绑定
  let lp = null;
  function cancelLongPress() { if (lp && lp.timer) clearTimeout(lp.timer); lp = null; }
  function bindEvents() {
    document.addEventListener('click', e => {
      const dock = e.target.closest('#dock .dock-btn');
      if (dock) return;
      const el = e.target.closest('[data-action]');
      if (!el) return;
      if (el.closest('#sheetRoot, #modalRoot, #reader')) return;
      handleAction(el.dataset.action, el, e);
    });

    document.addEventListener('input', e => {
      if (e.target && e.target.id === 'shelfSearchInput') {
        S.shelfQuery = e.target.value || '';
        renderShelfBooks();
      }
    });

    document.addEventListener('keydown', e => {
      if (e.target && e.target.id === 'shelfSearchInput' && e.key === 'Enter') { e.target.blur(); }
      if (e.key === 'Escape') {
        if (S.modal) closeModal(false);
        else if (S.sheet) closeSheet();
        else if (!(window.Reader && Reader.isOpen()) && S.searchOpen) closeShelfSearch();
      }
      if ((e.key === 'Enter' || e.key === ' ') && e.target && e.target.getAttribute && e.target.getAttribute('role') === 'button') {
        const t = e.target;
        if (t.dataset.action === 'open-book' && t.dataset.id) { e.preventDefault(); openBook(t.dataset.id); }
      }
    });

    // 长按封面 → 书籍管理
    document.addEventListener('pointerdown', e => {
      if (window.Reader && Reader.isOpen()) return;
      const card = e.target.closest('.book-card');
      if (!card) return;
      if (e.pointerType === 'mouse' && e.button !== 0) return;
      const id = card.dataset.id;
      if (!id) return;
      cancelLongPress();
      lp = {
        x: e.clientX, y: e.clientY,
        timer: setTimeout(() => {
          suppressClickUntil = Date.now() + 800;
          vibrate(14);
          lp = null;
          openBookSheet(id);
        }, 520)
      };
    }, true);
    document.addEventListener('pointermove', e => {
      if (!lp) return;
      if (Math.abs(e.clientX - lp.x) > 9 || Math.abs(e.clientY - lp.y) > 9) cancelLongPress();
    }, true);
    document.addEventListener('pointerup', cancelLongPress, true);
    document.addEventListener('pointercancel', cancelLongPress, true);
    document.addEventListener('scroll', cancelLongPress, true);
    document.addEventListener('contextmenu', e => {
      if (e.target.closest('.book-card, .cover')) e.preventDefault();
    });

    // 底部弹层
    $('#sheetRoot').addEventListener('click', e => {
      const sh = S.sheet;
      if (!sh) return;
      if (e.target.closest('[data-sheet-close]')) { closeSheet(); return; }
      const bs = e.target.closest('[data-bs-action]');
      if (bs) { handleBookSheetAction(bs.dataset.bsAction); return; }
      const rc = e.target.closest('[data-rc-mode]');
      if (rc) { chooseRechapter(rc.dataset.rcMode); return; }
    });

    // 确认对话框
    $('#modalRoot').addEventListener('click', e => {
      const bd = e.target.closest('[data-modal-backdrop]');
      if (bd && bd === e.target) { closeModal(false); return; }
      const btn = e.target.closest('[data-modal]');
      if (!btn) return;
      if (btn.dataset.modal === 'confirm') closeModal(true);
      else closeModal(false);
    });
  }

  // ------------------------------------------------------------------ 启动
  function boot() {
    hydrateIcons(document);
    const bootRes = call('getBootstrap');
    if (!bootRes || !bootRes.books) {
      const sp = $('#splash');
      if (sp) { sp.querySelector('.splash-name').textContent = '墨阅'; sp.querySelector('.splash-sub').textContent = '初始化失败，请重新打开'; }
      return;
    }
    applyBootstrap(bootRes);
    bindEvents();
    applyInsets(call('getInsets'));
    renderShelf();
    fire('jsReady');
    setTimeout(drainEvents, 50);

    requestAnimationFrame(() => setTimeout(() => {
      const sp = $('#splash');
      if (sp) sp.classList.add('hide');
      S.ready = true;
      if (!(window.Reader && Reader.isOpen()) && S.books.length > 0 && !S.settings.tipSeen) {
        setTimeout(() => { toast('长按封面可管理书籍'); queueSettingsSave({ tipSeen: true }); }, 900);
      }
    }, 220));

    window.addEventListener('pagehide', () => { flushSettingsSave(); if (window.Reader) Reader.onAppPause(); });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
})();
