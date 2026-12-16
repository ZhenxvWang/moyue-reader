/* ==========================================================================
   墨阅 · 阅读器引擎（CSS 多栏分页、手势翻页、主题排版、目录书签搜索、读完标记）
   ========================================================================== */
(function () {
  'use strict';

  const $ = id => document.getElementById(id);
  const readerEl = $('reader'), vpEl = $('pageViewport'), bookEl = $('book');
  const footerChapterEl = $('footerChapter'), footerMetaEl = $('footerMeta');
  const chromeEl = $('readerChrome'), rTopTitle = $('rTopTitle'), rTopChapter = $('rTopChapter');
  const rBack = $('rBack'), rBookmark = $('rBookmark'), rMore = $('rMore');
  const rProgress = $('rProgress'), rProgressPct = $('rProgressPct');
  const rSheetBackdrop = $('rSheetBackdrop'), rSheet = $('rSheet'), rSheetTitle = $('rSheetTitle'), rSheetBody = $('rSheetBody'), rSheetClose = $('rSheetClose');
  const searchEl = $('readerSearch'), rSearchInput = $('rSearchInput'), rSearchClear = $('rSearchClear'), rSearchBody = $('rSearchBody'), rSearchBack = $('rSearchBack');
  const endPage = $('endPage');

  const FONTS = {
    wenkai: { css: '"LXGW WenKai", "Noto Serif CJK SC", "Noto Serif SC", serif', title: '"LXGW WenKai", "Noto Serif CJK SC", serif', load: '400 19px "LXGW WenKai"', name: '文楷' },
    serif: { css: '"Noto Serif CJK SC", "Noto Serif SC", "Source Han Serif SC", "Songti SC", "SimSun", serif', title: '"Noto Serif CJK SC", "Noto Serif SC", "Source Han Serif SC", "Songti SC", "SimSun", serif', load: null, name: '宋体' },
    sans: { css: '"MiSans", "Noto Sans CJK SC", "Noto Sans SC", "PingFang SC", "Microsoft YaHei", sans-serif', title: '"Noto Serif CJK SC", "Noto Serif SC", "Songti SC", "SimSun", serif', load: null, name: '黑体' }
  };
  const THEMES = [
    { id: 'paper', name: '纸白', bg: '#F8F4EA', ink: '#2D2B25', accent: '#A15F39', dark: false, nativeBg: '#F8F4EA' },
    { id: 'sepia', name: '羊皮', bg: '#F0E1C5', ink: '#483824', accent: '#9B5B2D', dark: false, nativeBg: '#F0E1C5' },
    { id: 'green', name: '护眼', bg: '#DCE8D7', ink: '#24372D', accent: '#3E6B55', dark: false, nativeBg: '#DCE8D7' },
    { id: 'night', name: '夜间', bg: '#1B1E1E', ink: '#C8C3B5', accent: '#CFA36B', dark: true, nativeBg: '#1B1E1E' },
    { id: 'black', name: '纯黑', bg: '#000000', ink: '#B5B1A6', accent: '#BE9562', dark: true, nativeBg: '#000000' },
    { id: 'auto', name: '跟随系统', bg: '#E9E4DA', ink: '#2D2B25', accent: '#A15F39', dark: false, nativeBg: '#F8F4EA', auto: true }
  ];
  const SEARCH_MAX = 200;

  const R = {
    active: false, bookId: null, book: null, toc: null, chapterData: null,
    chapterIndex: 0, page: 0, pages: 1, pageW: 300, pageH: 500,
    controlsOpen: false, sheetType: null, searchOpen: false, endOpen: false,
    busy: false, dragging: false, pointerId: null, startX: 0, startY: 0, startT: 0,
    moved: false, dragDx: 0, longPressFired: false, suppressTap: false,
    lpTimer: null, saveTimer: null, resizeTimer: null, layoutTimer: null, searchTimer: null,
    timerId: null, lastTick: 0, pendingMs: 0, sliderDragging: false,
    hlQuery: '', hlOcc: -1, selfUpdate: false,
    searchQuery: '', searchResults: null, searchTotal: 0, searchTruncated: false,
    lastEdgeToast: 0, lastTapAt: 0
    , paused: false
  };

  // ------------------------------------------------------------------ 工具
  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function wait(ms) { return new Promise(res => setTimeout(res, ms)); }
  function prefs() { return (window.S && S.settings && S.settings.reader) || {}; }
  function themeMeta(id) { return THEMES.find(t => t.id === id) || THEMES[0]; }
  function systemDark() {
    try { if (window.Moyue && typeof window.Moyue.isSystemDark === 'function') return window.Moyue.isSystemDark() === true; } catch (e) { }
    try { return !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches); } catch (e) { return false; }
  }
  function resolveTheme(prefId) {
    const id = THEMES.some(t => t.id === prefId) ? prefId : 'paper';
    if (id === 'auto') return systemDark() ? themeMeta('black') : themeMeta('paper');
    return themeMeta(id);
  }
  function themeLabel(prefId) {
    if (prefId === 'auto') return systemDark() ? '跟随系统 · 纯黑' : '跟随系统 · 纸白';
    return themeMeta(prefId).name;
  }
  let lastSystemDark = null;
  function onSystemThemeChanged(dark) {
    const d = !!dark;
    if (lastSystemDark === d) return;
    lastSystemDark = d;
    const p = prefs();
    if (p.theme === 'auto' && R.active) {
      applyVisualTheme(true);
      if (R.sheetType === 'settings') {
        const lab = rSheetBody.querySelector('.set-block .set-label b');
        if (lab) lab.textContent = themeLabel('auto');
      }
    }
  }
  window.moyueOnSystemTheme = function (dark) { onSystemThemeChanged(dark); };
  function fontMeta(id) { return FONTS[id] || FONTS.wenkai; }
  function book() { return R.book || (R.bookId ? MY.getBook(R.bookId) : null); }
  function esc(s) { return MY.esc(s); }

  function setReaderPrefs(patch) {
    MY.queueSettingsSave({ reader: patch });
  }

  // ------------------------------------------------------------------ 主题与排版变量
  function applyTypographyVars() {
    const p = prefs();
    const f = fontMeta(p.fontFamily);
    const fs = clamp(Number(p.fontSize) || 19, 14, 30);
    const lh = clamp(Number(p.lineHeight) || 1.85, 1.4, 2.3);
    const sm = clamp(Number(p.sideMargin) || 24, 16, 36);
    const st = readerEl.style;
    st.setProperty('--r-font', f.css);
    st.setProperty('--r-title-font', f.title);
    st.setProperty('--r-fs', fs + 'px');
    st.setProperty('--r-lh', String(lh));
    st.setProperty('--r-margin', sm + 'px');
  }
  function applyVisualTheme(callNative) {
    const p = prefs();
    const t = resolveTheme(p.theme);
    readerEl.setAttribute('data-theme', t.id);
    readerEl.setAttribute('data-theme-pref', THEMES.some(x => x.id === p.theme) ? p.theme : 'paper');
    applyTypographyVars();
    if (callNative) {
      MY.fire('setPageBackground', t.nativeBg);
      MY.fire('setSystemBarIcons', !t.dark);
      const br = Number(p.brightness);
      MY.fire('setBrightness', (isNaN(br) || br < 0) ? -1 : br);
    }
  }
  function applyBrightnessOnly() {
    const br = Number(prefs().brightness);
    MY.fire('setBrightness', (isNaN(br) || br < 0) ? -1 : br);
  }
  async function ensureFontFor(family) {
    const f = fontMeta(family);
    try {
      if (f.load && document.fonts && document.fonts.load) {
        await Promise.race([document.fonts.load(f.load, '墨阅书页山茶'), wait(2600)]);
      } else if (document.fonts && document.fonts.ready) {
        await Promise.race([document.fonts.ready, wait(600)]);
      }
    } catch (e) { /* 系统字体或字体加载失败时使用回退字体 */ }
  }

  // ------------------------------------------------------------------ 时间统计
  function startTimer() {
    stopTimer();
    R.lastTick = Date.now();
    R.timerId = setInterval(tickTimer, 1000);
  }
  function stopTimer() {
    if (R.timerId) { clearInterval(R.timerId); R.timerId = null; }
  }
  function tickTimer() {
    const now = Date.now();
    if (!R.active || !R.book || document.hidden || R.paused) { R.lastTick = now; return; }
    const dt = clamp(now - R.lastTick, 0, 2500);
    R.lastTick = now;
    R.pendingMs += dt;
    if (R.pendingMs >= 10000) flushTime();
  }
  function flushTime() {
    if (!R.book) return;
    const sec = Math.floor(R.pendingMs / 1000);
    if (sec <= 0) return;
    R.pendingMs -= sec * 1000;
    const res = MY.call('addReadingTime', R.bookId, sec, MY.dayKey(new Date()));
    if (res && res.ok && res.stats) {
      S.stats = res.stats;
      if (!S.stats.byBook) S.stats.byBook = {};
      const ms = Number(S.stats.byBook[R.bookId]) || 0;
      if (R.book) R.book.readingTimeMs = ms;
      const sb = MY.getBook(R.bookId);
      if (sb) sb.readingTimeMs = ms;
    }
  }
  function onAppPause() {
    if (!R.active) return;
    flushTime();
    R.paused = true;
    if (R.saveTimer) {
      clearTimeout(R.saveTimer); R.saveTimer = null;
      if (R.book && R.book.status === 'reading' && R.toc) saveProgressNow(R.endOpen);
    }
  }
  function onAppResume() { R.paused = false; R.lastTick = Date.now(); }

  // ------------------------------------------------------------------ 进度与保存
  function currentPercent() {
    if (!R.toc || !R.toc.chapters || !R.toc.chapters.length) return 0;
    if (R.endOpen) return 100;
    const total = Math.max(1, R.toc.totalChars || 1);
    const ch = R.toc.chapters[R.chapterIndex] || { startChars: 0, chars: 1 };
    const frac = Math.min(1, (R.page + 1) / Math.max(1, R.pages));
    let raw = ((ch.startChars || 0) + (ch.chars || 1) * frac) / total * 100;
    raw = clamp(raw, 0, 100);
    const isLast = R.chapterIndex >= R.toc.chapterCount - 1 && R.page >= R.pages - 1;
    if (!isLast) raw = Math.min(raw, 99.9);
    return raw;
  }
  function progressObj(atEnd) {
    const toc = R.toc;
    if (!toc || !toc.chapters || !toc.chapters.length) return null;
    const now = Date.now();
    if (atEnd) {
      const last = toc.chapterCount - 1;
      const ch = toc.chapters[last] || { title: '' };
      const onLastLoaded = R.chapterData && R.chapterIndex === last;
      return {
        chapter: last,
        page: onLastLoaded ? Math.max(0, R.pages - 1) : 0,
        pages: onLastLoaded ? Math.max(1, R.pages) : 1,
        percent: 100,
        chapterTitle: ch.title || '',
        atEnd: true,
        updatedAt: now
      };
    }
    const ch = toc.chapters[R.chapterIndex] || { title: '' };
    return {
      chapter: R.chapterIndex,
      page: R.page,
      pages: R.pages,
      percent: Math.round(currentPercent() * 10) / 10,
      chapterTitle: (R.chapterData && R.chapterData.title) || ch.title || '',
      atEnd: false,
      updatedAt: now
    };
  }
  function saveProgressNow(atEnd) {
    if (!R.active || !R.book || R.book.status !== 'reading' || !R.toc) return;
    const p = progressObj(!!atEnd);
    if (!p) return;
    const res = MY.call('saveProgress', R.bookId, JSON.stringify(p));
    if (res && res.ok) {
      R.book.progress = p;
      R.book.lastReadAt = p.updatedAt;
      R.book.updatedAt = p.updatedAt;
      const sb = MY.getBook(R.bookId);
      if (sb && sb !== R.book) { sb.progress = p; sb.lastReadAt = p.updatedAt; }
    }
  }
  function scheduleSave(delay) {
    if (!R.book || R.book.status !== 'reading') return;
    if (R.saveTimer) clearTimeout(R.saveTimer);
    R.saveTimer = setTimeout(() => {
      R.saveTimer = null;
      if (R.active) saveProgressNow(R.endOpen);
    }, typeof delay === 'number' ? delay : 280);
  }

  // ------------------------------------------------------------------ 目录辅助与书签
  function bookmarksForBook() {
    const arr = S.bookmarks && S.bookmarks[R.bookId];
    return Array.isArray(arr) ? arr : [];
  }
  function syncBookmarkCount() {
    if (!R.book) return;
    const n = bookmarksForBook().length;
    R.book.bookmarkCount = n;
    const sb = MY.getBook(R.bookId);
    if (sb) sb.bookmarkCount = n;
  }
  function bookmarkPage(bm) {
    return clamp(Math.floor((Number(bm.ratio) || 0) * R.pages + 1e-6), 0, R.pages - 1);
  }
  function currentBookmark() {
    return bookmarksForBook().find(bm => bm.chapter === R.chapterIndex && bookmarkPage(bm) === R.page) || null;
  }
  function updateBookmarkButton() {
    const on = !!currentBookmark();
    rBookmark.classList.toggle('active', on);
    rBookmark.setAttribute('aria-label', on ? '取消当前页书签' : '为当前页添加书签');
    rBookmark.setAttribute('aria-pressed', on ? 'true' : 'false');
  }
  function excerptForPage() {
    if (!R.chapterData) return '';
    const content = String(R.chapterData.content || '');
    const flat = content.replace(/\s+/g, '');
    if (!flat) return '';
    const pages = Math.max(1, R.pages);
    let pos = Math.floor((R.page / pages) * flat.length);
    if (pos >= flat.length) pos = Math.max(0, flat.length - 1);
    let s = flat.slice(pos, pos + 46);
    if (pos > 0) s = '…' + s;
    if (pos + 46 < flat.length) s = s + '…';
    return s;
  }
  function toggleBookmark() {
    if (!R.active || R.endOpen || !R.toc || !R.chapterData) return;
    const existing = currentBookmark();
    if (existing) {
      const res = MY.call('removeBookmark', R.bookId, existing.id);
      if (res && res.ok) {
        S.bookmarks[R.bookId] = res.bookmarks || [];
        syncBookmarkCount();
        updateBookmarkButton();
        MY.vibrate(8);
        MY.toast('已取消书签');
        if (R.sheetType === 'bookmarks') buildPanel('bookmarks');
      }
      return;
    }
    const payload = {
      chapter: R.chapterIndex,
      ratio: clamp(R.page / Math.max(1, R.pages), 0, 0.9999),
      excerpt: excerptForPage(),
      percent: Math.round(currentPercent() * 10) / 10,
      chapterTitle: R.chapterData.title || ''
    };
    const res = MY.call('addBookmark', R.bookId, JSON.stringify(payload));
    if (res && res.ok) {
      S.bookmarks[R.bookId] = res.bookmarks || [];
      syncBookmarkCount();
      updateBookmarkButton();
      MY.vibrate(10);
      MY.toast('已添加书签 · 长按页面可快速添加或取消');
      if (R.sheetType === 'bookmarks') buildPanel('bookmarks');
    } else MY.toast((res && res.error) || '添加书签失败', 'error');
  }

  // ------------------------------------------------------------------ 章节渲染
  function appendHighlighted(parent, text, query) {
    if (!query) { parent.appendChild(document.createTextNode(text)); return; }
    const lower = text.toLowerCase();
    const ql = query.toLowerCase();
    let from = 0;
    let found = false;
    while (from <= lower.length - ql.length) {
      const pos = lower.indexOf(ql, from);
      if (pos < 0) break;
      found = true;
      if (pos > from) parent.appendChild(document.createTextNode(text.slice(from, pos)));
      const m = document.createElement('mark');
      m.className = 'search-hit';
      const occIndex = R._hlCounter++;
      if (occIndex === R.hlOcc) m.classList.add('hit-current');
      m.textContent = text.slice(pos, pos + ql.length);
      parent.appendChild(m);
      from = pos + ql.length;
    }
    if (!found) { parent.appendChild(document.createTextNode(text)); return; }
    if (from < text.length) parent.appendChild(document.createTextNode(text.slice(from)));
  }

  function buildBookDOM(data, hlQuery, hlOcc) {
    const frag = document.createDocumentFragment();
    const label = document.createElement('div');
    label.className = 'ch-label';
    label.textContent = '· 第 ' + (R.chapterIndex + 1) + ' 章 ·';
    frag.appendChild(label);
    const h = document.createElement('h1');
    h.className = 'ch-title';
    h.textContent = (data && data.title) || '未命名章节';
    frag.appendChild(h);
    const orn = document.createElement('div');
    orn.className = 'ch-orn';
    orn.innerHTML = '<em></em><i></i><em></em>';
    frag.appendChild(orn);
    const text = String((data && data.content) || '');
    const paras = text.split(/\n+/).map(p => p.trim()).filter(Boolean);
    R._hlCounter = 0;
    if (!paras.length) paras.push('（本章暂无正文）');
    const useHl = !!hlQuery;
    for (const pText of paras) {
      const p = document.createElement('p');
      if (useHl) appendHighlighted(p, pText, hlQuery);
      else p.textContent = pText;
      frag.appendChild(p);
    }
    bookEl.innerHTML = '';
    bookEl.appendChild(frag);
  }

  function measureViewport() {
    let w = Math.floor(vpEl.clientWidth), h = Math.floor(vpEl.clientHeight);
    if (w < 80) w = Math.max(160, Math.floor(window.innerWidth - 2 * (Number(prefs().sideMargin) || 24)));
    if (h < 80) h = Math.max(200, Math.floor(window.innerHeight - 140));
    return { w, h };
  }

  function setupBookBox(w, h) {
    bookEl.style.transition = 'none';
    bookEl.style.opacity = '1';
    bookEl.style.transform = 'translate3d(0,0,0)';
    bookEl.style.width = w + 'px';
    bookEl.style.height = h + 'px';
    bookEl.style.columnWidth = w + 'px';
    void bookEl.offsetWidth;
  }

  function countPages(w) {
    const raw = bookEl.scrollWidth;
    let pages = Math.max(1, Math.round(raw / w));
    if (pages === 1 && raw > w * 1.5) pages = Math.ceil(raw / w);
    return pages;
  }

  async function loadChapter(index, spec, opts) {
    spec = spec || {}; opts = opts || {};
    R.busy = true;
    let data = null;
    try { data = MY.call('getChapter', R.bookId, index); } catch (e) { data = null; }
    if (!R.active || !R.toc) { R.busy = false; return false; }
    if (!data || !data.ok) {
      R.busy = false;
      MY.toast((data && data.error) || '章节加载失败', 'error');
      return false;
    }
    R.chapterIndex = index;
    R.chapterData = data;
    if (!opts.keepHighlight) { R.hlQuery = ''; R.hlOcc = -1; }
    await ensureFontFor(prefs().fontFamily);
    if (!R.active) { R.busy = false; return false; }
    applyTypographyVars();
    buildBookDOM(data, R.hlQuery, R.hlOcc);
    const dim = measureViewport();
    R.pageW = dim.w; R.pageH = dim.h;
    setupBookBox(dim.w, dim.h);
    R.pages = countPages(dim.w);
    let target = 0;
    if (spec.searchOcc !== undefined && R.hlQuery) {
      const marks = bookEl.querySelectorAll('mark.search-hit');
      const mk = marks[spec.searchOcc];
      if (mk) {
        const mr = mk.getBoundingClientRect();
        const br = bookEl.getBoundingClientRect();
        target = clamp(Math.floor((mr.left - br.left + 1) / dim.w), 0, R.pages - 1);
      }
    } else if (spec.last) target = R.pages - 1;
    else if (spec.first) target = 0;
    else if (typeof spec.ratio === 'number') target = Math.floor(clamp(spec.ratio, 0, 0.999999) * R.pages + 1e-6);
    else if (typeof spec.page === 'number') target = spec.page;
    R.page = clamp(target, 0, R.pages - 1);
    applyPage(false);
    R.busy = false;
    updateChrome();
    return true;
  }

  function rebuildAndMeasure(ratio) {
    const data = R.chapterData;
    if (!data) return;
    applyTypographyVars();
    buildBookDOM(data, R.hlQuery, R.hlOcc);
    const dim = measureViewport();
    R.pageW = dim.w; R.pageH = dim.h;
    setupBookBox(dim.w, dim.h);
    R.pages = countPages(dim.w);
    let target = Math.floor(clamp(ratio, 0, 1) * R.pages + 1e-6);
    if (ratio >= 0.999999) target = R.pages - 1;
    R.page = clamp(target, 0, R.pages - 1);
    applyPage(false);
    updateChrome();
    if (R.book && R.book.status === 'reading') scheduleSave(180);
  }

  function relayout(preserveRatio) {
    if (!R.active || !R.chapterData || R.endOpen || R.busy) return;
    const ratio = preserveRatio === false ? 0 : clamp(R.page / Math.max(1, R.pages), 0, 1);
    rebuildAndMeasure(ratio);
  }
  function scheduleRelayout(delay) {
    if (R.layoutTimer) clearTimeout(R.layoutTimer);
    R.layoutTimer = setTimeout(() => {
      R.layoutTimer = null;
      if (R.active && !R.endOpen && !R.busy) relayout(true);
    }, typeof delay === 'number' ? delay : 70);
  }

  // ------------------------------------------------------------------ 页码与翻页动画
  function updateChrome() {
    if (!R.active || !R.book || !R.toc) return;
    const pct = currentPercent();
    const pctDisp = Math.floor(pct + 1e-6);
    rTopTitle.textContent = R.book.title || '';
    const chTitle = (R.chapterData && R.chapterData.title) || (R.toc.chapters[R.chapterIndex] && R.toc.chapters[R.chapterIndex].title) || '';
    rTopChapter.textContent = '第 ' + (R.chapterIndex + 1) + ' / ' + R.toc.chapterCount + ' 章 · ' + chTitle;
    footerChapterEl.textContent = chTitle;
    footerMetaEl.textContent = '第 ' + (R.page + 1) + ' / ' + R.pages + ' 页 · ' + pctDisp + '%';
    rProgressPct.textContent = pctDisp + '%';
    if (!R.sliderDragging) rProgress.value = String(Math.round(clamp(pct, 0, 100) / 100 * 1000));
    updateBookmarkButton();
  }

  function applyPage(animate) {
    const tm = prefs().turnMode || 'slide';
    if (animate && tm !== 'none') {
      bookEl.style.transition = 'transform .34s cubic-bezier(.22,.8,.28,1)';
    } else {
      bookEl.style.transition = 'none';
    }
    bookEl.style.transform = 'translate3d(' + (-R.page * R.pageW) + 'px,0,0)';
    updateChrome();
    if (!R.endOpen && R.book && R.book.status === 'reading') scheduleSave();
  }

  function snapBookBack() {
    bookEl.style.transition = 'none';
    bookEl.style.transform = 'translate3d(' + (-R.page * R.pageW) + 'px,0,0)';
  }

  function setPage(target, animate) {
    target = clamp(target, 0, R.pages - 1);
    if (target === R.page) { updateChrome(); return; }
    const tm = prefs().turnMode || 'slide';
    if (animate !== false && tm === 'fade') {
      R.busy = true;
      bookEl.style.transition = 'opacity .13s ease';
      bookEl.style.opacity = '0';
      setTimeout(() => {
        if (!R.active) { R.busy = false; return; }
        R.page = target;
        applyPage(false);
        bookEl.style.opacity = '1';
        bookEl.style.transition = 'opacity .2s ease';
        R.busy = false;
      }, 135);
    } else {
      R.page = target;
      applyPage(animate !== false);
    }
  }

  function edgeFeedback() {
    const now = Date.now();
    if (now - R.lastEdgeToast > 2400) {
      R.lastEdgeToast = now;
      MY.toast('已经是第一页了');
      MY.vibrate(6);
    }
  }

  function goNext() {
    if (!R.active || R.endOpen || R.sheetType || R.searchOpen || R.busy) return;
    if (R.page < R.pages - 1) { setPage(R.page + 1, true); return; }
    if (R.chapterIndex < R.toc.chapterCount - 1) { switchChapter(R.chapterIndex + 1, { first: true }, 1); return; }
    showEndPage(false);
  }
  function goPrev() {
    if (!R.active || R.endOpen || R.sheetType || R.searchOpen || R.busy) return;
    if (R.page > 0) { setPage(R.page - 1, true); return; }
    if (R.chapterIndex > 0) { switchChapter(R.chapterIndex - 1, { last: true }, -1); return; }
    edgeFeedback();
  }

  async function switchChapter(index, spec, dir, highlight) {
    if (!R.active || R.busy || !R.toc) return;
    if (index < 0 || index >= R.toc.chapterCount) return;
    R.busy = true;
    const tm = prefs().turnMode || 'slide';
    const prevChapter = R.chapterIndex;
    // 离场
    if (tm !== 'none') {
      vpEl.style.transition = tm === 'slide' ? 'transform .14s ease-in, opacity .14s ease-in' : 'opacity .12s ease';
      vpEl.style.transform = tm === 'slide' ? 'translate3d(' + (dir >= 0 ? '-7%' : '7%') + ',0,0)' : 'none';
      vpEl.style.opacity = '0';
      await wait(tm === 'slide' ? 145 : 125);
      if (!R.active) { R.busy = false; return; }
    }
    if (highlight) { R.hlQuery = highlight.query; R.hlOcc = highlight.occ; }
    else { R.hlQuery = ''; R.hlOcc = -1; }
    const s = Object.assign({}, spec || {});
    if (highlight) s.searchOcc = highlight.occ;
    R.busy = false;
    const ok = await loadChapter(index, s, { keepHighlight: !!highlight });
    if (!ok) {
      vpEl.style.transition = 'none'; vpEl.style.transform = ''; vpEl.style.opacity = '1';
      const lastCh = prevChapter;
      if (lastCh !== R.chapterIndex) { /* 保留原章 */ }
      R.busy = false;
      return;
    }
    R.busy = true;
    if (tm !== 'none') {
      vpEl.style.transition = 'none';
      vpEl.style.transform = tm === 'slide' ? 'translate3d(' + (dir >= 0 ? '6%' : '-6%') + ',0,0)' : 'none';
      vpEl.style.opacity = '0';
      void vpEl.offsetWidth;
      vpEl.style.transition = tm === 'slide' ? 'transform .2s cubic-bezier(.22,.8,.28,1), opacity .2s ease' : 'opacity .2s ease';
      vpEl.style.transform = 'none';
      vpEl.style.opacity = '1';
      await wait(210);
    }
    vpEl.style.transition = '';
    vpEl.style.transform = '';
    vpEl.style.opacity = '1';
    R.busy = false;
    updateChrome();
    if (R.book && R.book.status === 'reading') scheduleSave(80);
  }

  // ------------------------------------------------------------------ 打开 / 关闭阅读器
  function resetOverlaysForOpen() {
    closePanelUI();
    closeSearchUI();
    hideEndPageUI();
    R.controlsOpen = false;
    readerEl.classList.remove('chrome-open', 'panel-open', 'search-open', 'end-open');
    R.busy = false; R.dragging = false; R.pointerId = null; R.longPressFired = false;
    if (R.lpTimer) { clearTimeout(R.lpTimer); R.lpTimer = null; }
    if (R.searchTimer) { clearTimeout(R.searchTimer); R.searchTimer = null; }
    if (R.layoutTimer) { clearTimeout(R.layoutTimer); R.layoutTimer = null; }
    vpEl.style.transition = ''; vpEl.style.transform = ''; vpEl.style.opacity = '1';
    bookEl.style.transition = 'none'; bookEl.style.opacity = '1';
  }

  async function open(bookId, opts) {
    opts = opts || {};
    const b = MY.getBook(bookId);
    if (!b) { MY.toast('书籍不存在', 'error'); return; }
    const wasActive = R.active;
    if (wasActive) {
      // 同一本书重新打开（重新阅读/重新分章）或切换书籍
      if (R.book && R.book.id !== bookId) {
        flushTime();
        if (R.saveTimer) { clearTimeout(R.saveTimer); R.saveTimer = null; }
        saveProgressNow(R.endOpen);
      } else {
        flushTime();
      }
      if (R.saveTimer) { clearTimeout(R.saveTimer); R.saveTimer = null; }
      stopTimer();
      resetOverlaysForOpen();
    } else {
      R.active = true;
      readerEl.className = 'reader open';
      readerEl.setAttribute('aria-hidden', 'false');
    }
    R.selfUpdate = false;
    R.bookId = bookId;
    R.book = b;
    R.toc = null; R.chapterData = null; R.chapterIndex = 0; R.page = 0; R.pages = 1;
    R.hlQuery = ''; R.hlOcc = -1;
    R.searchQuery = ''; R.searchResults = null; R.searchTotal = 0; R.searchTruncated = false;
    R.pendingMs = 0;
    R.paused = false;
    resetOverlaysForOpen();
    readerEl.classList.add('open');
    readerEl.classList.remove('chrome-open', 'panel-open', 'search-open', 'end-open');
    applyVisualTheme(true);
    MY.fire('setReaderActive', true);
    MY.fire('setImmersive', true);
    if (!wasActive) {
      // 等待系统栏隐藏后 insets 稳定，避免首次排版后再重排
      await wait(80);
      if (!R.active) return;
    }
    const toc = MY.call('getToc', bookId);
    if (!toc || !toc.ok) {
      MY.toast((toc && toc.error) || '无法打开书籍', 'error');
      close(true);
      return;
    }
    R.toc = toc;
    await ensureFontFor(prefs().fontFamily);
    if (!R.active) return;
    startTimer();
    const fresh = MY.getBook(bookId) || b;
    R.book = fresh;
    const shouldEnd = fresh.status !== 'reading' || (fresh.progress && fresh.progress.atEnd);
    if (shouldEnd) {
      showEndPage(true);
    } else {
      const prog = fresh.progress || {};
      const ci = clamp(Number(prog.chapter) || 0, 0, Math.max(0, toc.chapterCount - 1));
      const pages = Math.max(1, Number(prog.pages) || 1);
      const ratio = clamp((Number(prog.page) || 0) / pages, 0, 0.999999);
      R.chapterIndex = ci;
      const ok = await loadChapter(ci, { ratio }, {});
      if (ok) scheduleSave(0);
    }
  }

  function close(skipSave) {
    if (!R.active) return;
    const closingId = R.bookId;
    stopTimer();
    if (!skipSave) {
      flushTime();
      if (R.saveTimer) { clearTimeout(R.saveTimer); R.saveTimer = null; }
      if (R.book && R.book.status === 'reading' && R.toc) saveProgressNow(R.endOpen);
    }
    if (R.saveTimer) { clearTimeout(R.saveTimer); R.saveTimer = null; }
    if (R.lpTimer) { clearTimeout(R.lpTimer); R.lpTimer = null; }
    if (R.searchTimer) { clearTimeout(R.searchTimer); R.searchTimer = null; }
    if (R.resizeTimer) { clearTimeout(R.resizeTimer); R.resizeTimer = null; }
    if (R.layoutTimer) { clearTimeout(R.layoutTimer); R.layoutTimer = null; }
    R.active = false; R.endOpen = false; R.controlsOpen = false; R.sheetType = null; R.searchOpen = false;
    R.busy = false; R.dragging = false; R.pointerId = null; R.longPressFired = false;
    readerEl.className = 'reader';
    readerEl.setAttribute('aria-hidden', 'true');
    endPage.classList.remove('show'); endPage.setAttribute('aria-hidden', 'true');
    searchEl.classList.remove('open'); searchEl.setAttribute('aria-hidden', 'true');
    rSheet.classList.remove('open'); rSheetBackdrop.classList.remove('open');
    bookEl.innerHTML = '';
    bookEl.style.cssText = '';
    vpEl.style.transition = ''; vpEl.style.transform = ''; vpEl.style.opacity = '1';
    try { rSearchInput.blur(); } catch (e) { }
    MY.fire('setReaderActive', false);
    MY.fire('setImmersive', false);
    MY.fire('setBrightness', -1);
    MY.fire('setSystemBarIcons', true);
    MY.fire('setPageBackground', '#F7F4EE');
    R.book = null; R.toc = null; R.chapterData = null; R.bookId = null;
    MY.onReaderClosed(closingId);
  }

  function handleBack() {
    if (!R.active) return false;
    if (R.sheetType) { closePanelUI(); return true; }
    if (R.searchOpen) { closeSearchUI(); return true; }
    if (R.endOpen) { close(false); return true; }
    if (R.controlsOpen) { setControls(false); return true; }
    close(false);
    return true;
  }

  // ------------------------------------------------------------------ 控制栏
  function setControls(open) {
    if (open && (R.endOpen || R.sheetType || R.searchOpen || !R.active)) return;
    if (R.controlsOpen === open) return;
    R.controlsOpen = open;
    readerEl.classList.toggle('chrome-open', open);
    if (open) updateChrome();
    MY.vibrate(4);
  }

  // ------------------------------------------------------------------ 全书完 / 已读完页
  function hideEndPageUI() {
    R.endOpen = false;
    endPage.classList.remove('show');
    endPage.setAttribute('aria-hidden', 'true');
    readerEl.classList.remove('end-open');
  }

  function showEndPage(silent) {
    if (!R.active || !R.book) return;
    closePanelUI();
    if (R.searchOpen) closeSearchUI();
    R.controlsOpen = false;
    readerEl.classList.remove('chrome-open');
    R.endOpen = true;
    readerEl.classList.add('end-open');
    endPage.classList.add('show');
    endPage.setAttribute('aria-hidden', 'false');
    const fresh = MY.getBook(R.bookId) || R.book;
    R.book = fresh;
    if (fresh.status === 'reading' && R.toc) {
      if (R.saveTimer) { clearTimeout(R.saveTimer); R.saveTimer = null; }
      saveProgressNow(true);
    }
    renderEndPage();
    endPage.scrollTop = 0;
    if (!silent) MY.vibrate(10);
  }

  function renderEndPage() {
    const b = R.book || MY.getBook(R.bookId);
    if (!b) return;
    const st = (b.status === 'archived') ? 'finished' : b.status;
    const sec = (Number(b.readingTimeMs) || 0) / 1000;
    const chapterN = Number(b.chapterCount) || (R.toc && R.toc.chapterCount) || 0;
    const author = (!b.author || b.author === '未知作者') ? '' : b.author;
    const dateTs = b.finishedAt;
    let statusLine, actions;
    if (st === 'reading') {
      statusLine = '读到了最后一页';
      actions = '<button class="end-btn primary" data-end-action="finish">标记为读完</button>' +
        '<button class="end-btn secondary" data-end-action="resume">再读一会儿</button>';
    } else {
      statusLine = '已读完' + (dateTs ? ' · ' + MY.fmtDate(dateTs, true) : '');
      actions = '<button class="end-btn primary" data-end-action="shelf">返回书架</button>' +
        '<button class="end-btn secondary" data-end-action="reread">重新阅读</button>';
    }
    const metaLine = chapterN + ' 章' + (sec >= 60 ? ' · 阅读 ' + MY.fmtDurationShort(sec) : '');
    endPage.innerHTML = '<div class="end-inner">' +
      '<div class="end-top"><button class="end-back" data-end-action="shelf" aria-label="返回书架">' + icon('chevron-left') + '</button></div>' +
      '<div class="end-main">' +
      '<div class="end-kicker">全书完</div>' +
      '<div class="end-title">' + esc(b.title) + '</div>' +
      (author ? '<div class="end-author">' + esc(author) + ' 著</div>' : '') +
      '<div class="end-status">' + esc(statusLine) + '</div>' +
      '<div class="end-meta">' + esc(metaLine) + '</div>' +
      '<div class="end-actions">' + actions + '</div>' +
      '</div></div>';
  }

  async function restartReading() {
    // 阅读器保持打开，回到第一章第一页
    if (!R.active || !R.book) return;
    const b = R.book;
    R.book = b;
    if (R.saveTimer) { clearTimeout(R.saveTimer); R.saveTimer = null; }
    hideEndPageUI();
    R.hlQuery = ''; R.hlOcc = -1; R.chapterIndex = 0; R.page = 0; R.pages = 1; R.chapterData = null;
    R.pendingMs = 0;
    if (!R.timerId) startTimer(); else R.lastTick = Date.now();
    await ensureFontFor(prefs().fontFamily);
    if (!R.active) return;
    const ok = await loadChapter(0, { first: true }, {});
    if (ok) scheduleSave(0);
  }

  async function onEndAction(act) {
    if (!R.active || !R.book) return;
    const fresh = MY.getBook(R.bookId) || R.book;
    R.book = fresh;
    if (act === 'back' || act === 'shelf') { close(false); return; }
    if (act === 'finish') {
      if (R.book.status !== 'reading') return;
      const res = MY.call('setStatus', R.bookId, 'finished');
      if (!res || !res.ok) { MY.toast((res && res.error) || '操作失败', 'error'); return; }
      R.selfUpdate = true;
      MY.applyBookUpdate(res.book);
      R.selfUpdate = false;
      R.book = res.book;
      S.filter = 'finished';
      MY.vibrate(10);
      renderEndPage();
      endPage.scrollTop = 0;
      MY.toast('已读完《' + res.book.title + '》，已加入“已读完”', 'success');
      return;
    }
    if (act === 'reread') {
      MY.openConfirm({
        title: '从头开始阅读？', text: '阅读进度会回到开头，已添加的书签会保留。', confirmText: '重新开始',
        onConfirm: async () => {
          const res = MY.call('setStatus', R.bookId, 'reading');
          if (!res || !res.ok) { MY.toast((res && res.error) || '操作失败', 'error'); return; }
          if (!R.active) return;
          R.selfUpdate = true;
          MY.applyBookUpdate(res.book);
          R.selfUpdate = false;
          R.book = res.book;
          if (S.filter === 'finished') S.filter = 'reading';
          await restartReading();
          MY.toast('已回到开头', 'success');
        }
      });
      return;
    }
    if (act === 'resume') {
      const toc = R.toc;
      if (!toc) { close(false); return; }
      const last = Math.max(0, toc.chapterCount - 1);
      hideEndPageUI();
      R.hlQuery = ''; R.hlOcc = -1;
      R.pendingMs = 0;
      if (!R.timerId) startTimer(); else R.lastTick = Date.now();
      const ok = await loadChapter(last, { last: true }, {});
      if (!ok) { showEndPage(true); return; }
      scheduleSave(0);
    }
  }
  endPage.addEventListener('click', e => {
    const btn = e.target.closest('[data-end-action]');
    if (!btn) return;
    onEndAction(btn.dataset.endAction);
  });

  // ------------------------------------------------------------------ 目录面板 / 书签面板 / 排版面板
  function closePanelUI() {
    if (!R.sheetType) return;
    R.sheetType = null;
    readerEl.classList.remove('panel-open');
    rSheetBackdrop.classList.remove('open');
    rSheet.classList.remove('open');
    rSheet.setAttribute('aria-hidden', 'true');
  }
  function openPanel(type) {
    if (!R.active || R.endOpen) return;
    if (R.controlsOpen) setControls(false);
    if (R.searchOpen) closeSearchUI();
    closePanelUI();
    R.sheetType = type;
    readerEl.classList.add('panel-open');
    buildPanel(type);
    rSheetBackdrop.classList.add('open');
    rSheet.classList.add('open');
    rSheet.setAttribute('aria-hidden', 'false');
    if (type === 'toc') setTimeout(scrollTocToCurrent, 80);
    if (type === 'settings') { /* 保持在顶部或上次位置 */ }
  }

  function scrollTocToCurrent() {
    if (R.sheetType !== 'toc') return;
    const cur = rSheetBody.querySelector('.toc-item.current');
    if (cur) {
      try { cur.scrollIntoView({ block: 'center' }); } catch (e) { rSheetBody.scrollTop = Math.max(0, cur.offsetTop - 160); }
    }
  }

  function buildPanel(type) {
    if (type === 'toc') {
      rSheetTitle.textContent = '目录';
      const toc = R.toc;
      if (!toc) { rSheetBody.innerHTML = ''; return; }
      const mode = MY.chapterModeLabel(toc.chapterMode);
      let html = '<div class="toc-meta">共 ' + toc.chapterCount + ' 章 · ' + esc(mode) + ' · 约 ' + Math.max(1, Math.round(toc.totalChars / 1000)) + ' 千字</div>';
      toc.chapters.forEach((c, i) => {
        const cur = i === R.chapterIndex;
        html += '<button class="toc-item ' + (cur ? 'current' : '') + '" data-toc="' + i + '">' +
          '<span class="toc-idx">' + String(i + 1).padStart(2, '0') + '</span>' +
          '<span class="toc-title">' + esc(c.title || '未命名章节') + '</span>' +
          (cur ? '<span class="toc-now">当前</span>' : '') + '</button>';
      });
      rSheetBody.innerHTML = html;
      return;
    }
    if (type === 'bookmarks') {
      rSheetTitle.textContent = '书签';
      const arr = bookmarksForBook().slice().sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
      const on = !!currentBookmark();
      let html = '<button class="bm-add ' + (on ? 'on' : '') + '" data-bm-add="1">' + icon(on ? 'bookmark-check' : 'bookmark-plus') + (on ? '当前页已有书签 · 点击取消' : '为当前页添加书签') + '</button>';
      if (!arr.length) {
        html += '<div class="r-empty"><div class="r-empty-ic">' + icon('bookmark') + '</div><b>还没有书签</b><span>在阅读时轻点页面中央，点顶部的书签图标；或直接长按页面，就能为当前页留下书签。</span></div>';
      } else {
        arr.forEach(bm => {
          html += '<div class="bm-item"><button class="bm-main" data-bm-jump="' + esc(bm.id) + '">' +
            '<div class="bm-chapter">' + esc(bm.chapterTitle || '章节') + '<span>· ' + Math.floor(Number(bm.percent) || 0) + '%</span></div>' +
            '<div class="bm-excerpt">' + esc(bm.excerpt || '（本页无摘录）') + '</div>' +
            '<div class="bm-meta">' + esc(MY.fmtDate(bm.createdAt, true)) + ' · 第 ' + ((Number(bm.chapter) || 0) + 1) + ' 章</div>' +
            '</button><button class="bm-del" data-bm-del="' + esc(bm.id) + '" aria-label="删除书签">' + icon('trash') + '</button></div>';
        });
      }
      rSheetBody.innerHTML = html;
      return;
    }
    if (type === 'settings') {
      rSheetTitle.textContent = '排版与主题';
      const p = prefs();
      const curTheme = p.theme || 'paper';
      const curFont = FONTS[p.fontFamily] ? p.fontFamily : 'wenkai';
      const curTurn = p.turnMode || 'slide';
      const fs = Math.round(Number(p.fontSize) || 19);
      const lh = Number(p.lineHeight) || 1.85;
      const sm = Math.round(Number(p.sideMargin) || 24);
      const br = Number(p.brightness);
      const auto = isNaN(br) || br < 0;
      const brShown = auto ? 0.65 : clamp(br, 0.01, 1);
      let html = '';
      html += '<div class="set-block"><div class="set-label"><span>阅读主题</span><b>' + esc(themeLabel(curTheme)) + '</b></div><div class="theme-row">' +
        THEMES.map(t => {
          const sw = t.auto
            ? '<i class="theme-auto"></i>'
            : '<i style="background:' + t.bg + ';box-shadow:inset 0 0 0 3px ' + t.bg + ', inset 0 0 0 5px ' + t.accent + '"></i>';
          return '<button class="theme-opt ' + (t.id === curTheme ? 'active' : '') + '" data-theme="' + t.id + '" aria-pressed="' + (t.id === curTheme) + '"><span class="theme-swatch">' + sw + '</span><span>' + t.name + '</span></button>';
        }).join('') +
        '</div></div>';
      html += '<div class="set-block"><div class="set-label"><span>字体</span><b>' + esc(fontMeta(curFont).name) + '</b></div><div class="seg-row">' +
        ['wenkai', 'serif', 'sans'].map(f => '<button class="seg ' + (f === curFont ? 'active' : '') + '" data-font="' + f + '" aria-pressed="' + (f === curFont) + '">' + FONTS[f].name + '</button>').join('') +
        '</div></div>';
      html += '<div class="set-block"><div class="set-label"><span>字号与行距</span><b><span id="valFont">' + fs + '</span> 号 · 行距 <span id="valLine">' + lh.toFixed(2) + '</span></b></div>' +
        '<div class="ctl-row"><span class="ctl-ic small">A</span><input class="r-range" type="range" id="setFont" min="14" max="30" step="1" value="' + fs + '" aria-label="字号"><span class="ctl-ic big">A</span></div>' +
        '<div class="ctl-row"><span class="ctl-ic small">' + icon('sliders') + '</span><input class="r-range" type="range" id="setLine" min="140" max="230" step="5" value="' + Math.round(lh * 100) + '" aria-label="行距"><span class="ctl-ic small">行</span></div>' +
        '</div>';
      html += '<div class="set-block"><div class="set-label"><span>页边距</span><b><span id="valMargin">' + sm + '</span> px</b></div>' +
        '<div class="ctl-row"><span class="ctl-ic small">窄</span><input class="r-range" type="range" id="setMargin" min="16" max="36" step="2" value="' + sm + '" aria-label="页边距"><span class="ctl-ic small">宽</span></div>' +
        '</div>';
      html += '<div class="set-block"><div class="set-label"><span>翻页方式</span><b>' + ({ slide: '跟随手势滑动', fade: '柔和淡入淡出', none: '无动画，即时翻页' })[curTurn] + '</b></div><div class="seg-row">' +
        [['slide', '滑动'], ['fade', '淡入'], ['none', '无动画']].map(([id, name]) => '<button class="seg ' + (id === curTurn ? 'active' : '') + '" data-turn="' + id + '" aria-pressed="' + (id === curTurn) + '">' + name + '</button>').join('') +
        '</div></div>';
      html += '<div class="set-block"><div class="set-label"><span>屏幕亮度</span><b id="valBright">' + (auto ? '跟随系统' : Math.round(brShown * 100) + '%') + '</b></div>' +
        '<div class="ctl-row"><span class="ctl-ic small">' + icon('moon') + '</span><input class="r-range" type="range" id="setBright" min="1" max="100" step="1" value="' + Math.round(brShown * 100) + '" aria-label="屏幕亮度"><span class="ctl-ic small">' + icon('sun') + '</span>' +
        '<button class="ctl-val dim" id="brightAuto" data-bright-auto="1" style="width:auto;color:var(--r-accent);font-weight:600">' + (auto ? '已跟随' : '跟随系统') + '</button></div>' +
        '</div>';
      html += '<div class="set-note">轻点两侧翻页，轻点中间呼出菜单；长按页面添加书签。</div>';
      rSheetBody.innerHTML = html;
      return;
    }
  }

  // 共用：打开面板事件
  rSheetClose.addEventListener('click', () => closePanelUI());
  rSheetBackdrop.addEventListener('click', () => closePanelUI());
  rSheetBody.addEventListener('click', e => {
    const t = e.target;
    if (R.sheetType === 'toc') {
      const item = t.closest('[data-toc]');
      if (item) { jumpToChapter(Number(item.dataset.toc)); }
      return;
    }
    if (R.sheetType === 'bookmarks') {
      if (t.closest('[data-bm-add]')) { toggleBookmark(); return; }
      const del = t.closest('[data-bm-del]');
      if (del) {
        const res = MY.call('removeBookmark', R.bookId, del.dataset.bmDel);
        if (res && res.ok) {
          S.bookmarks[R.bookId] = res.bookmarks || [];
          syncBookmarkCount();
          updateBookmarkButton();
          MY.toast('已删除书签');
          buildPanel('bookmarks');
        }
        return;
      }
      const jump = t.closest('[data-bm-jump]');
      if (jump) { jumpToBookmark(jump.dataset.bmJump); }
      return;
    }
    if (R.sheetType === 'settings') {
      const th = t.closest('.theme-opt[data-theme]');
      if (th) {
        const id = th.dataset.theme;
        setReaderPrefs({ theme: id });
        applyVisualTheme(true);
        rSheetBody.querySelectorAll('.theme-opt').forEach(el => el.classList.toggle('active', el.dataset.theme === id));
        const lab = rSheetBody.querySelector('.set-block .set-label b');
        if (lab) lab.textContent = themeLabel(id);
        if (R.sheetType === 'settings') { /* 面板不重绘，保持滚动位置 */ }
        MY.vibrate(5);
        return;
      }
      const f = t.closest('[data-font]');
      if (f) {
        const id = f.dataset.font;
        setReaderPrefs({ fontFamily: id });
        applyTypographyVars();
        rSheetBody.querySelectorAll('[data-font]').forEach(el => el.classList.toggle('active', el.dataset.font === id));
        const flab = f.closest('.set-block').querySelector('.set-label b');
        if (flab) flab.textContent = fontMeta(id).name;
        ensureFontFor(id).then(() => scheduleRelayout(20));
        return;
      }
      const tm = t.closest('[data-turn]');
      if (tm) {
        const id = tm.dataset.turn;
        setReaderPrefs({ turnMode: id });
        rSheetBody.querySelectorAll('[data-turn]').forEach(el => el.classList.toggle('active', el.dataset.turn === id));
        const tlab = tm.closest('.set-block').querySelector('.set-label b');
        if (tlab) tlab.textContent = ({ slide: '跟随手势滑动', fade: '柔和淡入淡出', none: '无动画，即时翻页' })[id] || '';
        return;
      }
      if (t.closest('[data-bright-auto]')) {
        setReaderPrefs({ brightness: -1 });
        MY.fire('setBrightness', -1);
        const lab = $('valBright'), btn = $('brightAuto');
        if (lab) lab.textContent = '跟随系统';
        if (btn) { btn.textContent = '已跟随'; }
        MY.toast('亮度已跟随系统');
        return;
      }
    }
  });
  rSheetBody.addEventListener('input', e => {
    if (R.sheetType !== 'settings') return;
    const t = e.target;
    if (!t || !t.id) return;
    if (t.id === 'setFont') {
      const v = clamp(parseInt(t.value, 10) || 19, 14, 30);
      const lab = $('valFont'); if (lab) lab.textContent = v;
      setReaderPrefs({ fontSize: v });
      applyTypographyVars();
      scheduleRelayout(80);
    } else if (t.id === 'setLine') {
      const v = clamp((parseInt(t.value, 10) || 185) / 100, 1.4, 2.3);
      const lab = $('valLine'); if (lab) lab.textContent = v.toFixed(2);
      setReaderPrefs({ lineHeight: Math.round(v * 100) / 100 });
      applyTypographyVars();
      scheduleRelayout(80);
    } else if (t.id === 'setMargin') {
      const v = clamp(parseInt(t.value, 10) || 24, 16, 36);
      const lab = $('valMargin'); if (lab) lab.textContent = v;
      setReaderPrefs({ sideMargin: v });
      applyTypographyVars();
      scheduleRelayout(80);
    } else if (t.id === 'setBright') {
      const v = clamp(parseInt(t.value, 10) || 65, 1, 100) / 100;
      const lab = $('valBright'); if (lab) lab.textContent = Math.round(v * 100) + '%';
      const btn = $('brightAuto'); if (btn) btn.textContent = '跟随系统';
      setReaderPrefs({ brightness: v });
      applyBrightnessOnly();
    }
  });

  // ------------------------------------------------------------------ 跳转
  async function jumpToChapter(ci) {
    if (!R.toc) return;
    ci = clamp(ci, 0, R.toc.chapterCount - 1);
    closePanelUI();
    R.hlQuery = ''; R.hlOcc = -1;
    if (ci === R.chapterIndex) {
      if (R.page !== 0) setPage(0, true);
      return;
    }
    await switchChapter(ci, { first: true }, ci > R.chapterIndex ? 1 : -1);
  }
  async function jumpToBookmark(id) {
    const bm = bookmarksForBook().find(x => x.id === id);
    if (!bm) return;
    closePanelUI();
    R.hlQuery = ''; R.hlOcc = -1;
    const ci = clamp(Number(bm.chapter) || 0, 0, R.toc.chapterCount - 1);
    if (ci === R.chapterIndex) {
      setPage(bookmarkPage(bm), true);
    } else {
      await switchChapter(ci, { ratio: clamp(Number(bm.ratio) || 0, 0, 0.999999) }, ci > R.chapterIndex ? 1 : -1);
    }
  }
  async function jumpToPercent(pct) {
    if (!R.toc) return;
    pct = clamp(pct, 0, 100);
    if (pct >= 99.95) {
      const last = R.toc.chapterCount - 1;
      if (R.chapterIndex === last) setPage(R.pages - 1, true);
      else await switchChapter(last, { last: true }, 1);
      return;
    }
    const total = Math.max(1, R.toc.totalChars || 1);
    const targetChar = (pct / 100) * total;
    let ci = 0;
    for (let i = 0; i < R.toc.chapters.length; i++) {
      const c = R.toc.chapters[i];
      const start = c.startChars || 0, end = start + Math.max(1, c.chars || 1);
      ci = i;
      if (targetChar < end) break;
    }
    const c = R.toc.chapters[ci];
    const start = c.startChars || 0, chars = Math.max(1, c.chars || 1);
    const local = clamp((targetChar - start) / chars, 0, 0.999999);
    if (ci === R.chapterIndex) {
      const target = clamp(Math.floor(local * R.pages + 1e-6), 0, R.pages - 1);
      R.sliderDragging = false;
      if (target === R.page) { updateChrome(); return; }
      setPage(target, true);
    } else {
      await switchChapter(ci, { ratio: local }, ci > R.chapterIndex ? 1 : -1);
    }
  }
  rProgress.addEventListener('pointerdown', () => { R.sliderDragging = true; });
  rProgress.addEventListener('input', () => {
    if (!R.active || R.endOpen) return;
    R.sliderDragging = true;
    rProgressPct.textContent = Math.floor((Number(rProgress.value) || 0) / 10) + '%';
  });
  rProgress.addEventListener('change', () => {
    if (!R.active || R.endOpen) { R.sliderDragging = false; return; }
    const pct = (Number(rProgress.value) || 0) / 10;
    R.sliderDragging = false;
    jumpToPercent(pct);
  });

  // ------------------------------------------------------------------ 搜索
  function closeSearchUI() {
    if (!R.searchOpen) return;
    R.searchOpen = false;
    readerEl.classList.remove('search-open');
    searchEl.classList.remove('open');
    searchEl.setAttribute('aria-hidden', 'true');
    if (R.searchTimer) { clearTimeout(R.searchTimer); R.searchTimer = null; }
    try { rSearchInput.blur(); } catch (e) { }
    // 键盘收起后如果视口尺寸发生变化，重新分页并保持阅读位置
    setTimeout(() => {
      if (!R.active || !R.chapterData || R.endOpen || R.busy) return;
      const w = Math.floor(vpEl.clientWidth), h = Math.floor(vpEl.clientHeight);
      if (w >= 80 && h >= 80 && (Math.abs(w - R.pageW) > 1 || Math.abs(h - R.pageH) > 1)) relayout(true);
    }, 260);
  }
  function searchHintHtml() {
    return '<div class="r-empty"><div class="r-empty-ic">' + icon('search') + '</div><b>在书中寻找一句话</b><span>输入关键词，墨阅会在全书范围内搜索并标出位置。支持中文与英文，不区分大小写。</span></div>';
  }
  function markSnippet(text, query) {
    if (!query) return esc(text);
    const lower = String(text).toLowerCase();
    const ql = String(query).toLowerCase();
    let out = '', from = 0;
    while (from <= lower.length - ql.length) {
      const pos = lower.indexOf(ql, from);
      if (pos < 0) break;
      out += esc(text.slice(from, pos)) + '<mark>' + esc(text.slice(pos, pos + ql.length)) + '</mark>';
      from = pos + ql.length;
    }
    return out + esc(text.slice(from));
  }
  function openSearch() {
    if (!R.active || R.endOpen) return;
    if (R.controlsOpen) setControls(false);
    closePanelUI();
    R.searchOpen = true;
    R.searchQuery = '';
    R.searchResults = null; R.searchTotal = 0; R.searchTruncated = false;
    readerEl.classList.add('search-open');
    searchEl.classList.add('open');
    searchEl.setAttribute('aria-hidden', 'false');
    rSearchInput.value = '';
    rSearchClear.hidden = true;
    rSearchBody.innerHTML = searchHintHtml();
    setTimeout(() => { try { rSearchInput.focus(); } catch (e) { } }, 140);
  }
  function runSearch(q) {
    q = String(q || '').trim();
    if (!q) {
      R.searchResults = null; R.searchTotal = 0; R.searchTruncated = false; R.searchQuery = '';
      rSearchBody.innerHTML = searchHintHtml();
      return;
    }
    const res = MY.call('searchBook', R.bookId, q);
    if (!R.searchOpen || rSearchInput.value.trim() !== q) return;
    if (!res || !res.ok) {
      rSearchBody.innerHTML = '<div class="r-empty"><div class="r-empty-ic">' + icon('info') + '</div><b>搜索出了点问题</b><span>' + esc((res && res.error) || '请稍后再试') + '</span></div>';
      return;
    }
    R.searchQuery = res.query || q;
    R.searchResults = Array.isArray(res.results) ? res.results : [];
    R.searchTotal = Number(res.total) || 0;
    R.searchTruncated = !!res.truncated;
    renderSearchResults();
  }
  function renderSearchResults() {
    const q = R.searchQuery, arr = R.searchResults || [];
    if (!arr.length) {
      rSearchBody.innerHTML = '<div class="r-empty"><div class="r-empty-ic">' + icon('search') + '</div><b>没有找到“' + esc(q) + '”</b><span>换一个关键词试试，或者检查是否有错别字。支持中文与英文，不区分大小写。</span></div>';
      return;
    }
    let html = '<div class="sr-head"><span>在《' + esc(R.book.title) + '》中找到 <b>' + R.searchTotal + '</b> 处</span><span>' + (R.searchTruncated ? '展示前 ' + arr.length + ' 条' : '点击直达原文') + '</span></div>';
    arr.forEach((r, i) => {
      html += '<button class="sr-item" data-sr-idx="' + i + '">' +
        '<div class="sr-chapter">' + icon('book-open') + '<span>' + esc(r.chapterTitle || ('第 ' + ((r.chapter || 0) + 1) + ' 章')) + '</span><span class="sr-pct">约 ' + Math.floor(Number(r.percent) || 0) + '%</span></div>' +
        '<div class="sr-text">' + markSnippet(r.snippet || '', q) + '</div>' +
        '</button>';
    });
    if (R.searchTruncated) html += '<div class="sr-foot">这本书里的匹配太多了，先展示前 ' + arr.length + ' 条。可以输入更具体的关键词缩小范围。</div>';
    rSearchBody.innerHTML = html;
    rSearchBody.scrollTop = 0;
  }
  async function jumpToSearchResult(idx) {
    const arr = R.searchResults || [];
    const r = arr[idx];
    if (!r) return;
    const q = R.searchQuery;
    if (R.searchTimer) { clearTimeout(R.searchTimer); R.searchTimer = null; }
    closeSearchUI();
    R.hlQuery = q;
    R.hlOcc = Number(r.occ) || 0;
    const ci = clamp(Number(r.chapter) || 0, 0, R.toc.chapterCount - 1);
    if (ci === R.chapterIndex) {
      R.busy = false;
      await loadChapter(ci, { searchOcc: R.hlOcc }, { keepHighlight: true });
      if (R.active) { updateChrome(); scheduleSave(0); }
    } else {
      await switchChapter(ci, {}, ci > R.chapterIndex ? 1 : -1, { query: q, occ: R.hlOcc });
    }
  }
  rSearchBack.addEventListener('click', () => closeSearchUI());
  rSearchClear.addEventListener('click', () => {
    rSearchInput.value = '';
    rSearchClear.hidden = true;
    R.searchQuery = ''; R.searchResults = null; R.searchTotal = 0; R.searchTruncated = false;
    rSearchBody.innerHTML = searchHintHtml();
    rSearchInput.focus();
  });
  rSearchInput.addEventListener('input', () => {
    const q = rSearchInput.value;
    rSearchClear.hidden = !q;
    if (R.searchTimer) { clearTimeout(R.searchTimer); R.searchTimer = null; }
    R.searchQuery = q.trim();
    if (!q.trim()) {
      R.searchResults = null; R.searchTotal = 0; R.searchTruncated = false;
      rSearchBody.innerHTML = searchHintHtml();
      return;
    }
    rSearchBody.innerHTML = '<div class="r-empty"><div class="r-empty-ic">' + icon('search') + '</div><b>正在搜索…</b><span>在《' + esc(R.book ? R.book.title : '') + '》的字里行间寻找“' + esc(q.trim()) + '”</span></div>';
    R.searchTimer = setTimeout(() => { R.searchTimer = null; runSearch(q); }, 220);
  });
  rSearchInput.addEventListener('keydown', e => {
    if (e.key === 'Enter') {
      e.preventDefault();
      if (R.searchTimer) { clearTimeout(R.searchTimer); R.searchTimer = null; }
      runSearch(rSearchInput.value);
      try { rSearchInput.blur(); } catch (err) { }
    }
  });
  rSearchBody.addEventListener('click', e => {
    const item = e.target.closest('[data-sr-idx]');
    if (item) jumpToSearchResult(Number(item.dataset.srIdx));
  });

  // ------------------------------------------------------------------ 手势翻页
  function handleTap(x, y) {
    if (R.controlsOpen) { setControls(false); return; }
    const rect = vpEl.getBoundingClientRect();
    const rel = x - rect.left;
    if (rel < rect.width * 0.28) goPrev();
    else if (rel > rect.width * 0.72) goNext();
    else setControls(true);
  }
  function resetPointer() {
    R.pointerId = null; R.dragging = false; R.moved = false; R.dragDx = 0;
    if (R.lpTimer) { clearTimeout(R.lpTimer); R.lpTimer = null; }
  }
  function clearPointerCapture(id) { try { vpEl.releasePointerCapture(id); } catch (e) { } }

  vpEl.addEventListener('pointerdown', e => {
    if (!R.active || R.busy || R.endOpen || R.sheetType || R.searchOpen) return;
    if (e.pointerType === 'mouse' && e.button !== 0) return;
    if (R.pointerId !== null) return;
    R.pointerId = e.pointerId;
    R.startX = e.clientX; R.startY = e.clientY; R.startT = Date.now();
    R.moved = false; R.dragging = false; R.longPressFired = false; R.dragDx = 0; R.lastTapAt = Date.now();
    try { vpEl.setPointerCapture(e.pointerId); } catch (err) { }
    if (!R.controlsOpen) {
      if (R.lpTimer) clearTimeout(R.lpTimer);
      R.lpTimer = setTimeout(() => {
        R.lpTimer = null;
        if (R.pointerId === e.pointerId && !R.moved && !R.controlsOpen && R.active && !R.endOpen && !R.sheetType && !R.searchOpen) {
          R.longPressFired = true; R.suppressTap = true;
          toggleBookmark();
        }
      }, 520);
    }
  });
  vpEl.addEventListener('pointermove', e => {
    if (R.pointerId !== e.pointerId) return;
    const dx = e.clientX - R.startX, dy = e.clientY - R.startY;
    if (!R.moved && Math.abs(dx) + Math.abs(dy) > 9) {
      R.moved = true;
      if (R.lpTimer) { clearTimeout(R.lpTimer); R.lpTimer = null; }
    }
    if (R.longPressFired || R.controlsOpen) return;
    if (Math.abs(dx) > Math.abs(dy) + 2) {
      const tm = prefs().turnMode || 'slide';
      if (tm !== 'slide') return;
      R.dragging = true;
      if (e.cancelable) e.preventDefault();
      let move = dx;
      const atFirst = R.page === 0 && R.chapterIndex === 0;
      const atEndEdge = R.page === R.pages - 1 && R.chapterIndex === R.toc.chapterCount - 1;
      if ((move > 0 && atFirst) || (move < 0 && atEndEdge)) move *= 0.22;
      R.dragDx = move;
      bookEl.style.transition = 'none';
      bookEl.style.transform = 'translate3d(' + (-R.page * R.pageW - move) + 'px,0,0)';
    }
  });
  vpEl.addEventListener('pointerup', e => {
    if (R.pointerId !== e.pointerId) return;
    const dx = e.clientX - R.startX, dy = e.clientY - R.startY;
    const dt = Date.now() - R.startT;
    const wasLong = R.longPressFired;
    const wasDragging = R.dragging;
    const wasMoved = R.moved;
    clearPointerCapture(e.pointerId);
    resetPointer();
    if (wasLong) { R.longPressFired = false; R.suppressTap = false; return; }
    if (R.controlsOpen) {
      if (!wasMoved) { setControls(false); }
      return;
    }
    if (R.endOpen || R.sheetType || R.searchOpen || !R.active) { return; }
    if (!wasMoved && Math.abs(dx) < 9 && Math.abs(dy) < 9 && dt < 520) {
      if (wasDragging) snapBookBack();
      handleTap(e.clientX, e.clientY);
      return;
    }
    if (wasDragging) R.dragging = false;
    const horizontal = Math.abs(dx) > Math.abs(dy) * 1.1;
    const threshold = Math.max(34, R.pageW * 0.16);
    const fast = Math.abs(dx) > 22 && dt < 260;
    const tm = prefs().turnMode || 'slide';
    if (horizontal && (Math.abs(dx) > threshold || fast)) {
      const dirNext = dx < 0;
      if (tm === 'slide' && wasDragging) {
        const target = dirNext ? R.page + 1 : R.page - 1;
        if (target >= 0 && target < R.pages) {
          R.page = target;
          applyPage(true);
          return;
        }
        snapBookBack();
        if (dirNext) goNext(); else goPrev();
        return;
      }
      snapBookBack();
      if (dirNext) goNext(); else goPrev();
      return;
    }
    // 未达到阈值：回弹
    if (wasDragging) {
      bookEl.style.transition = 'transform .26s cubic-bezier(.22,.8,.28,1)';
      bookEl.style.transform = 'translate3d(' + (-R.page * R.pageW) + 'px,0,0)';
      setTimeout(() => {
        if (!R.dragging && R.active) { bookEl.style.transition = 'none'; }
      }, 280);
    }
  });
  vpEl.addEventListener('pointercancel', e => {
    if (R.pointerId !== e.pointerId) return;
    const wasDragging = R.dragging;
    resetPointer();
    R.longPressFired = false;
    if (wasDragging) snapBookBack();
  });
  vpEl.addEventListener('contextmenu', e => e.preventDefault());
  vpEl.addEventListener('dragstart', e => e.preventDefault());

  // ------------------------------------------------------------------ 控制栏事件
  rBack.addEventListener('click', () => close(false));
  rBookmark.addEventListener('click', () => toggleBookmark());
  rMore.addEventListener('click', () => {
    if (!R.active || R.endOpen) return;
    setControls(false);
    MY.openBookSheet(R.bookId);
  });
  document.querySelectorAll('.r-tool[data-rpanel]').forEach(btn => {
    btn.addEventListener('click', () => {
      const p = btn.dataset.rpanel;
      if (!R.active || R.endOpen) return;
      if (p === 'search') openSearch();
      else openPanel(p);
    });
  });
  chromeEl.addEventListener('click', e => {
    // 点击控制栏空白区域不触发翻页
    if (e.target === chromeEl) e.stopPropagation();
  });

  // 窗口尺寸/安全区变化时重新分页
  if (window.ResizeObserver) {
    const ro = new ResizeObserver(() => {
      if (!R.active || !R.chapterData || R.endOpen || R.busy || R.searchOpen) return;
      const w = Math.floor(vpEl.clientWidth), h = Math.floor(vpEl.clientHeight);
      if (w < 80 || h < 80) return;
      if (Math.abs(w - R.pageW) > 1 || Math.abs(h - R.pageH) > 1) {
        if (R.resizeTimer) clearTimeout(R.resizeTimer);
        R.resizeTimer = setTimeout(() => {
          R.resizeTimer = null;
          if (R.active && R.chapterData && !R.endOpen && !R.busy) relayout(true);
        }, 120);
      }
    });
    ro.observe(vpEl);
  }
  window.addEventListener('resize', () => {
    if (R.active && R.chapterData && !R.endOpen && !R.searchOpen) scheduleRelayout(140);
  });

  // ------------------------------------------------------------------ 外部协作接口
  function onBookUpdated(book) {
    if (R.selfUpdate || !R.active || !book || book.id !== R.bookId) return;
    if (book.status !== 'reading' && R.toc) {
      R.book = book;
      if (!R.endOpen) showEndPage(true);
      else { renderEndPage(); }
    }
  }
  window.onMoyueBookUpdated = onBookUpdated;

  function onVolumeKey(dir) {
    if (!R.active || R.endOpen || R.sheetType || R.searchOpen) return;
    if (dir > 0) goNext(); else goPrev();
  }
  function onLibraryChanged() {
    if (!R.active) return;
    if (!MY.getBook(R.bookId)) close(true);
  }
  function onInsetsChanged() {
    // CSS 变量已由 app.js 更新；ResizeObserver 会触发重新分页
  }

  window.Reader = {
    isOpen: () => R.active,
    get currentBookId() { return R.bookId; },
    open, close, handleBack, onVolumeKey, onBookUpdated, onLibraryChanged, onInsetsChanged,
    onAppPause, onAppResume
  };

  // 启动时同步一次主题（确保默认 reader 样式正确）
  lastSystemDark = systemDark();
  try {
    const mq = window.matchMedia('(prefers-color-scheme: dark)');
    const mqHandler = e => onSystemThemeChanged(e.matches);
    if (mq.addEventListener) mq.addEventListener('change', mqHandler);
    else if (mq.addListener) mq.addListener(mqHandler);
  } catch (e) { }
  applyVisualTheme(false);
})();
