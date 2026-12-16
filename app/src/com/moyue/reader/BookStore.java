package com.moyue.reader;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 本地数据仓库：书架、章节、阅读进度、书签、阅读统计与设置，全部保存在应用私有目录。
 */
public class BookStore {
    public static final String VERSION = "1.2.0";
    private static final int MAX_SEARCH_RESULTS = 200;

    private final Context context;
    private final File rootDir;
    private final File booksDir;
    private final File coversDir;
    private final File libraryFile;
    private final File settingsFile;
    private final File statsFile;
    private final File bookmarksFile;

    private final LinkedHashMap<String, JSONObject> books = new LinkedHashMap<>();
    private JSONObject settings = new JSONObject();
    private JSONObject stats = new JSONObject();
    private JSONObject bookmarks = new JSONObject();
    private final LinkedHashMap<String, String> coverCache = new LinkedHashMap<>();

    private String cacheBookId = null;
    private JSONArray cacheChapters = null;

    public BookStore(Context ctx) {
        this.context = ctx.getApplicationContext();
        this.rootDir = new File(this.context.getFilesDir(), "moyue");
        this.booksDir = new File(rootDir, "books");
        this.coversDir = new File(rootDir, "covers");
        this.libraryFile = new File(rootDir, "library.json");
        this.settingsFile = new File(rootDir, "settings.json");
        this.statsFile = new File(rootDir, "stats.json");
        this.bookmarksFile = new File(rootDir, "bookmarks.json");
    }

    // ------------------------------------------------------------------ 初始化

    public synchronized void init() {
        if (!booksDir.exists()) booksDir.mkdirs();
        if (!coversDir.exists()) coversDir.mkdirs();
        settings = defaultSettings();
        stats = defaultStats();
        bookmarks = new JSONObject();
        books.clear();
        try {
            if (libraryFile.exists()) {
                JSONObject lib = new JSONObject(readFile(libraryFile));
                JSONArray arr = lib.optJSONArray("books");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject b = arr.optJSONObject(i);
                        if (b == null) continue;
                        String id = b.optString("id");
                        if (id.isEmpty()) continue;
                        normalizeBook(b);
                        books.put(id, b);
                    }
                }
            }
            if (settingsFile.exists()) {
                JSONObject loaded = new JSONObject(readFile(settingsFile));
                deepMerge(settings, loaded);
                sanitizeSettings();
            }
            if (statsFile.exists()) {
                JSONObject loaded = new JSONObject(readFile(statsFile));
                deepMerge(stats, loaded);
                if (stats.optJSONObject("daily") == null) stats.put("daily", new JSONObject());
                if (stats.optJSONObject("byBook") == null) stats.put("byBook", new JSONObject());
            }
            if (bookmarksFile.exists()) {
                bookmarks = new JSONObject(readFile(bookmarksFile));
            }
        } catch (Exception e) {
            // 数据损坏时尽量保留可读内容，不阻断启动
            if (settings.length() == 0) settings = defaultSettings();
            if (stats.length() == 0) stats = defaultStats();
        }
        saveSettings();
        saveStats();
        saveBookmarks();
        saveLibrary();
    }

    private JSONObject defaultSettings() {
        JSONObject s = new JSONObject();
        try {
            s.put("dailyGoalMin", 30);
            s.put("shelfView", "grid");
            s.put("sort", "recent");
            s.put("tipSeen", false);
            s.put("lastTab", "shelf");
            JSONObject r = new JSONObject();
            r.put("fontSize", 19);
            r.put("lineHeight", 1.85);
            r.put("fontFamily", "wenkai");
            r.put("theme", "paper");
            r.put("turnMode", "slide");
            r.put("sideMargin", 24);
            r.put("brightness", -1.0);
            s.put("reader", r);
        } catch (JSONException ignored) { }
        return s;
    }

    private JSONObject defaultStats() {
        JSONObject s = new JSONObject();
        try {
            s.put("daily", new JSONObject());
            s.put("byBook", new JSONObject());
        } catch (JSONException ignored) { }
        return s;
    }

    private void sanitizeSettings() {
        try {
            int goal = settings.optInt("dailyGoalMin", 30);
            if (goal < 5) goal = 30;
            if (goal > 300) goal = 300;
            settings.put("dailyGoalMin", goal);
            String view = settings.optString("shelfView", "grid");
            if (!view.equals("grid") && !view.equals("list")) view = "grid";
            settings.put("shelfView", view);
            String sort = settings.optString("sort", "recent");
            if (!sort.equals("recent") && !sort.equals("added") && !sort.equals("title")) sort = "recent";
            settings.put("sort", sort);
            JSONObject r = settings.optJSONObject("reader");
            if (r == null) { r = defaultSettings().getJSONObject("reader"); settings.put("reader", r); }
            double fs = r.optDouble("fontSize", 19);
            if (Double.isNaN(fs) || fs < 14) fs = 14;
            if (fs > 30) fs = 30;
            r.put("fontSize", (int) Math.round(fs));
            double lh = r.optDouble("lineHeight", 1.85);
            if (Double.isNaN(lh) || lh < 1.4) lh = 1.4;
            if (lh > 2.3) lh = 2.3;
            r.put("lineHeight", Math.round(lh * 100.0) / 100.0);
            double sm = r.optDouble("sideMargin", 24);
            if (Double.isNaN(sm) || sm < 16) sm = 16;
            if (sm > 36) sm = 36;
            r.put("sideMargin", (int) Math.round(sm));
            String fam = r.optString("fontFamily", "wenkai");
            if (!fam.equals("wenkai") && !fam.equals("serif") && !fam.equals("sans")) fam = "wenkai";
            r.put("fontFamily", fam);
            String theme = r.optString("theme", "paper");
            if (!theme.matches("paper|sepia|green|night|black|auto")) theme = "paper";
            r.put("theme", theme);
            String tm = r.optString("turnMode", "slide");
            if (!tm.matches("slide|fade|none")) tm = "slide";
            r.put("turnMode", tm);
            double br = r.optDouble("brightness", -1.0);
            if (Double.isNaN(br) || br < 0) br = -1.0;
            else if (br < 0.01) br = 0.01;
            if (br > 1.0) br = 1.0;
            r.put("brightness", br);
        } catch (Exception ignored) { }
    }

    private void normalizeBook(JSONObject b) {
        try {
            if (!b.has("progress") || b.isNull("progress")) b.put("progress", emptyProgress(0));
            JSONObject p = b.optJSONObject("progress");
            if (p == null) { b.put("progress", emptyProgress(0)); }
            if (!b.has("status")) b.put("status", "reading");
            // v1.1.1 起取消“归档”状态：旧的已归档书籍自动迁移为“已读完”
            // 分类关系：全部 = 在读 ∪ 已读完（互斥且无其他状态）
            String st = b.optString("status", "reading");
            if ("archived".equals(st)) {
                b.put("status", "finished");
                long fin = b.optLong("finishedAt", 0L);
                if (fin == 0L) fin = b.optLong("archivedAt", System.currentTimeMillis());
                b.put("finishedAt", fin);
                JSONObject pp = b.optJSONObject("progress");
                if (pp == null) { pp = emptyProgress(0); b.put("progress", pp); }
                pp.put("percent", 100.0);
                pp.put("atEnd", true);
            } else if (!"reading".equals(st) && !"finished".equals(st)) {
                b.put("status", "reading");
            }
            b.remove("archivedAt");
            if (!b.has("chapterMode")) b.put("chapterMode", "auto");
            if (!b.has("coverStyle")) b.put("coverStyle", 0);
            if (!b.has("accentColor")) b.put("accentColor", "");
            if (!b.has("source")) b.put("source", "import");
            if (!b.has("coverDataUrl")) { /* 旧数据可能带有此字段，下面移除 */ }
            b.remove("coverThumb");
            if (b.optInt("chapterCount", 0) < 1) b.put("chapterCount", 1);
            if (b.optInt("totalChars", 0) < 1) b.put("totalChars", 1);
        } catch (Exception ignored) { }
    }

    private JSONObject emptyProgress(int chapter) {
        JSONObject p = new JSONObject();
        try {
            p.put("chapter", chapter);
            p.put("page", 0);
            p.put("pages", 1);
            p.put("percent", 0.0);
            p.put("chapterTitle", "");
            p.put("atEnd", false);
            p.put("updatedAt", 0L);
        } catch (JSONException ignored) { }
        return p;
    }

    // ------------------------------------------------------------------ 导入

    /** 新增一本书（来自文件/示例）。 */
    public synchronized JSONObject addBook(BookParser.Result parsed, String fileName, long fileSize, String source, int coverStyle) {
        try {
            String id = addBookInternal(parsed, fileName, fileSize, source, coverStyle);
            saveLibrary();
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("book", publicBook(books.get(id)));
            return out;
        } catch (Exception e) {
            return error(e);
        }
    }

    private String addBookInternal(BookParser.Result parsed, String fileName, long fileSize, String source, int coverStyle) throws Exception {
        if (parsed.chapters == null || parsed.chapters.isEmpty()) throw new IOException("没有可读取的章节");
        String id = "b" + Long.toString(System.currentTimeMillis(), 36) + Integer.toHexString(1000 + (int) (Math.random() * 8000));
        while (books.containsKey(id)) id = id + "x";
        long now = System.currentTimeMillis();
        if (coverStyle < 0 || coverStyle > 5) coverStyle = Math.abs(id.hashCode()) % 6;

        JSONArray chArr = new JSONArray();
        int total = 0;
        for (BookParser.Chapter c : parsed.chapters) {
            JSONObject co = new JSONObject();
            String title = (c.title == null || c.title.trim().isEmpty()) ? "未命名章节" : c.title.trim();
            String content = c.content == null ? "" : c.content;
            co.put("title", title);
            co.put("content", content);
            chArr.put(co);
            total += Math.max(1, BookParser.countChars(content));
        }
        JSONObject chapterRoot = new JSONObject();
        chapterRoot.put("id", id);
        chapterRoot.put("chapters", chArr);
        writeFileAtomic(chapterFile(id), chapterRoot.toString());

        JSONObject meta = new JSONObject();
        meta.put("id", id);
        meta.put("title", safeText(parsed.title, "未命名书籍", 90));
        meta.put("author", safeText(parsed.author, "未知作者", 60));
        meta.put("format", safeText(parsed.format, "TXT", 8));
        meta.put("fileName", safeText(fileName, "book.txt", 140));
        meta.put("fileSize", fileSize);
        meta.put("source", source == null ? "import" : source);
        meta.put("coverStyle", coverStyle);
        meta.put("accentColor", safeText(parsed.accentColor, "", 12));
        meta.put("addedAt", now);
        meta.put("updatedAt", now);
        meta.put("lastReadAt", 0L);
        meta.put("finishedAt", 0L);
        meta.put("status", "reading");
        meta.put("chapterCount", chArr.length());
        meta.put("totalChars", Math.max(1, total));
        meta.put("chapterMode", parsed.chapterMode == null ? "auto" : parsed.chapterMode);
        JSONObject p = emptyProgress(0);
        if (chArr.length() > 0) p.put("chapterTitle", chArr.getJSONObject(0).optString("title"));
        meta.put("progress", p);
        books.put(id, meta);

        String cover = parsed.coverDataUrl == null ? "" : parsed.coverDataUrl;
        if (!cover.isEmpty()) {
            writeFileAtomic(coverFile(id), cover);
            coverCache.put(id, cover);
        }
        if (cacheBookId != null && cacheBookId.equals(id)) { cacheBookId = null; cacheChapters = null; }
        return id;
    }

    private String safeText(String s, String fallback, int max) {
        if (s == null) return fallback;
        String t = s.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return fallback;
        if (t.length() > max) t = t.substring(0, max).trim();
        return t;
    }

    // ------------------------------------------------------------------ 查询

    public synchronized JSONObject bootstrapObject() throws JSONException {
        JSONObject out = new JSONObject();
        JSONArray arr = new JSONArray();
        for (JSONObject b : books.values()) {
            try { arr.put(publicBook(b)); } catch (Exception ignored) { }
        }
        out.put("books", arr);
        out.put("settings", settings);
        out.put("stats", stats);
        out.put("bookmarks", bookmarks);
        out.put("version", VERSION);
        return out;
    }

    public synchronized String bootstrap() {
        try {
            return bootstrapObject().toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    private JSONObject publicBook(JSONObject meta) throws JSONException {
        JSONObject b = new JSONObject(meta.toString());
        String id = b.optString("id");
        b.put("coverThumb", getCoverThumb(id));
        JSONObject byBook = stats.optJSONObject("byBook");
        long ms = byBook == null ? 0L : byBook.optLong(id, 0L);
        b.put("readingTimeMs", ms);
        JSONArray bms = bookmarks.optJSONArray(id);
        b.put("bookmarkCount", bms == null ? 0 : bms.length());
        return b;
    }

    private JSONObject publicBookById(String id) {
        JSONObject meta = books.get(id);
        if (meta == null) return null;
        try { return publicBook(meta); } catch (Exception e) { return null; }
    }

    private String getCoverThumb(String id) {
        if (coverCache.containsKey(id)) return coverCache.get(id);
        File f = coverFile(id);
        if (!f.exists()) { coverCache.put(id, ""); return ""; }
        try {
            String s = readFile(f).trim();
            coverCache.put(id, s);
            return s;
        } catch (Exception e) {
            return "";
        }
    }

    public synchronized String getToc(String bookId) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            JSONArray chapters = chaptersOf(bookId);
            JSONArray toc = new JSONArray();
            int start = 0, total = 0;
            for (int i = 0; i < chapters.length(); i++) {
                JSONObject c = chapters.getJSONObject(i);
                int chars = Math.max(1, BookParser.countChars(c.optString("content")));
                JSONObject t = new JSONObject();
                t.put("title", c.optString("title", "未命名章节"));
                t.put("chars", chars);
                t.put("startChars", start);
                toc.put(t);
                start += chars;
            }
            total = Math.max(1, start);
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("bookId", bookId);
            out.put("chapterCount", chapters.length());
            out.put("totalChars", total);
            out.put("chapterMode", meta.optString("chapterMode", "auto"));
            out.put("chapters", toc);
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    public synchronized String getChapter(String bookId, int index) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            JSONArray chapters = chaptersOf(bookId);
            if (index < 0 || index >= chapters.length()) return error("章节索引超出范围").toString();
            JSONObject c = chapters.getJSONObject(index);
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("index", index);
            out.put("total", chapters.length());
            out.put("title", c.optString("title", "未命名章节"));
            out.put("content", c.optString("content", ""));
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    private File chapterFile(String id) {
        return new File(booksDir, id + ".json");
    }

    private File coverFile(String id) {
        return new File(coversDir, id + ".txt");
    }

    private JSONArray chaptersOf(String id) throws Exception {
        if (id != null && id.equals(cacheBookId) && cacheChapters != null) return cacheChapters;
        File f = chapterFile(id);
        if (!f.exists()) throw new IOException("章节文件丢失");
        JSONObject root = new JSONObject(readFile(f));
        JSONArray arr = root.optJSONArray("chapters");
        if (arr == null) throw new IOException("章节数据损坏");
        cacheBookId = id;
        cacheChapters = arr;
        return arr;
    }

    public synchronized String getBook(String id) {
        JSONObject b = publicBookById(id);
        if (b == null) return error("书籍不存在").toString();
        try {
            JSONObject out = ok();
            out.put("book", b);
            return out.toString();
        } catch (Exception e) { return error(e).toString(); }
    }

    // ------------------------------------------------------------------ 阅读进度与状态

    public synchronized String saveProgress(String bookId, String json) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            JSONObject in = new JSONObject(json == null ? "{}" : json);
            long now = System.currentTimeMillis();
            meta.put("lastReadAt", now);
            if ("reading".equals(meta.optString("status"))) {
                JSONObject p = new JSONObject();
                int chapter = Math.max(0, in.optInt("chapter", 0));
                int page = Math.max(0, in.optInt("page", 0));
                int pages = Math.max(1, in.optInt("pages", 1));
                if (page >= pages) page = pages - 1;
                double percent = in.optDouble("percent", 0);
                if (Double.isNaN(percent)) percent = 0;
                percent = Math.max(0, Math.min(100, percent));
                percent = Math.round(percent * 10.0) / 10.0;
                p.put("chapter", chapter);
                p.put("page", page);
                p.put("pages", pages);
                p.put("percent", percent);
                p.put("chapterTitle", safeText(in.optString("chapterTitle", ""), "", 90));
                p.put("atEnd", in.optBoolean("atEnd", false));
                p.put("updatedAt", now);
                meta.put("progress", p);
            }
            meta.put("updatedAt", now);
            saveLibrary();
            JSONObject out = ok();
            out.put("book", publicBook(meta));
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    public synchronized String touchBook(String bookId) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            meta.put("lastReadAt", System.currentTimeMillis());
            saveLibrary();
            JSONObject out = ok();
            out.put("book", publicBook(meta));
            return out.toString();
        } catch (Exception e) { return error(e).toString(); }
    }

    /**
     * status: finished（标记读完，进入“已读完”）| reading（重新阅读，从头开始）
     */
    public synchronized String setStatus(String bookId, String status) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            long now = System.currentTimeMillis();
            if ("finished".equals(status)) {
                meta.put("status", "finished");
                if (meta.optLong("finishedAt", 0L) == 0L) meta.put("finishedAt", now);
                JSONObject p = meta.optJSONObject("progress");
                if (p == null) p = emptyProgress(0);
                p.put("percent", 100.0);
                p.put("atEnd", true);
                p.put("updatedAt", now);
                int cc = meta.optInt("chapterCount", 1);
                if (cc > 0) p.put("chapter", cc - 1);
                p.put("page", Math.max(0, p.optInt("pages", 1) - 1));
                meta.put("progress", p);
            } else if ("reading".equals(status)) {
                meta.put("status", "reading");
                meta.put("finishedAt", 0L);
                JSONObject p = emptyProgress(0);
                p.put("updatedAt", now);
                if (meta.optInt("chapterCount", 1) > 0) p.put("chapterTitle", firstChapterTitle(bookId));
                meta.put("progress", p);
            } else {
                return error("未知状态").toString();
            }
            meta.put("updatedAt", now);
            if ("reading".equals(status)) meta.put("lastReadAt", now);
            saveLibrary();
            JSONObject out = ok();
            out.put("book", publicBook(meta));
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    private String firstChapterTitle(String bookId) {
        try {
            JSONArray ch = chaptersOf(bookId);
            if (ch.length() > 0) return ch.getJSONObject(0).optString("title", "");
        } catch (Exception ignored) { }
        return "";
    }

    public synchronized String deleteBook(String bookId) {
        try {
            JSONObject meta = books.remove(bookId);
            if (meta == null) return error("书籍不存在").toString();
            chapterFile(bookId).delete();
            coverFile(bookId).delete();
            coverCache.remove(bookId);
            bookmarks.remove(bookId);
            JSONObject byBook = stats.optJSONObject("byBook");
            if (byBook != null) byBook.remove(bookId);
            if (bookId.equals(cacheBookId)) { cacheBookId = null; cacheChapters = null; }
            saveLibrary();
            saveBookmarks();
            saveStats();
            return ok().toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    public synchronized String setCoverStyle(String bookId, int style) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            style = Math.max(0, Math.min(5, style));
            meta.put("coverStyle", style);
            meta.put("updatedAt", System.currentTimeMillis());
            saveLibrary();
            JSONObject out = ok();
            out.put("book", publicBook(meta));
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    public synchronized String rechapter(String bookId, String mode) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            if (mode == null || (!mode.equals("auto") && !mode.equals("size"))) mode = "auto";
            JSONArray chapters = chaptersOf(bookId);
            StringBuilder raw = new StringBuilder();
            for (int i = 0; i < chapters.length(); i++) {
                JSONObject c = chapters.getJSONObject(i);
                if (raw.length() > 0) raw.append("\n\n");
                raw.append(c.optString("title", "")).append("\n\n").append(c.optString("content", ""));
            }
            BookParser.SplitResult sr = BookParser.splitText(raw.toString(), mode);
            if (sr.chapters.isEmpty()) return error("重新分章失败：没有可读取的内容").toString();
            JSONArray arr = new JSONArray();
            int total = 0;
            for (BookParser.Chapter c : sr.chapters) {
                JSONObject co = new JSONObject();
                co.put("title", c.title);
                co.put("content", c.content);
                arr.put(co);
                total += Math.max(1, BookParser.countChars(c.content));
            }
            JSONObject root = new JSONObject();
            root.put("id", bookId);
            root.put("chapters", arr);
            writeFileAtomic(chapterFile(bookId), root.toString());
            cacheBookId = bookId;
            cacheChapters = arr;

            long now = System.currentTimeMillis();
            meta.put("chapterCount", arr.length());
            meta.put("totalChars", Math.max(1, total));
            String cm = "size".equals(mode) ? "size" : sr.mode;
            meta.put("chapterMode", cm);
            meta.put("updatedAt", now);
            JSONObject p = emptyProgress(0);
            p.put("updatedAt", now);
            p.put("chapterTitle", arr.getJSONObject(0).optString("title"));
            meta.put("progress", p);
            // 重新分章后章节索引会变化，旧书签不再可靠，一并清除
            bookmarks.remove(bookId);
            saveBookmarks();
            saveLibrary();

            JSONObject out = ok();
            out.put("book", publicBook(meta));
            out.put("toc", new JSONObject(getToc(bookId)));
            out.put("chapters", arr.length());
            out.put("mode", cm);
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    // ------------------------------------------------------------------ 书签

    public synchronized JSONObject getBookmarksArray(String bookId) {
        JSONArray arr = bookmarks.optJSONArray(bookId);
        return wrapBookmarks(bookId);
    }

    private JSONObject wrapBookmarks(String bookId) {
        JSONObject out = new JSONObject();
        try {
            JSONArray arr = bookmarks.optJSONArray(bookId);
            out.put("ok", true);
            out.put("bookmarks", arr == null ? new JSONArray() : arr);
        } catch (Exception e) {
            try { out = error(e); } catch (Exception ignored) { }
        }
        return out;
    }

    public synchronized String addBookmark(String bookId, String json) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            JSONObject in = new JSONObject(json == null ? "{}" : json);
            JSONArray arr = bookmarks.optJSONArray(bookId);
            if (arr == null) { arr = new JSONArray(); bookmarks.put(bookId, arr); }
            long now = System.currentTimeMillis();
            JSONObject bm = new JSONObject();
            bm.put("id", "bm" + Long.toString(now, 36) + Integer.toHexString(100 + (int) (Math.random() * 800)));
            bm.put("chapter", Math.max(0, in.optInt("chapter", 0)));
            double ratio = in.optDouble("ratio", 0);
            if (Double.isNaN(ratio)) ratio = 0;
            bm.put("ratio", Math.max(0, Math.min(1, Math.round(ratio * 10000.0) / 10000.0)));
            bm.put("excerpt", safeText(in.optString("excerpt", ""), "", 80));
            bm.put("percent", Math.max(0, Math.min(100, in.optDouble("percent", 0))));
            bm.put("chapterTitle", safeText(in.optString("chapterTitle", ""), "", 80));
            bm.put("createdAt", now);
            arr.put(bm);
            saveBookmarks();
            JSONObject out = wrapBookmarks(bookId);
            out.put("bookmark", bm);
            out.put("bookmarkCount", arr.length());
            saveLibrary();
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    public synchronized String removeBookmark(String bookId, String bookmarkId) {
        try {
            JSONArray arr = bookmarks.optJSONArray(bookId);
            if (arr != null && bookmarkId != null) {
                for (int i = arr.length() - 1; i >= 0; i--) {
                    if (bookmarkId.equals(arr.optJSONObject(i).optString("id"))) { arr.remove(i); break; }
                }
                if (arr.length() == 0) bookmarks.remove(bookId);
                saveBookmarks();
                saveLibrary();
            }
            return wrapBookmarks(bookId).toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    // ------------------------------------------------------------------ 搜索

    public synchronized String searchBook(String bookId, String query) {
        try {
            JSONObject meta = books.get(bookId);
            if (meta == null) return error("书籍不存在").toString();
            String q = query == null ? "" : query.trim();
            JSONObject out = ok();
            out.put("query", q);
            if (q.isEmpty()) {
                out.put("total", 0);
                out.put("truncated", false);
                out.put("results", new JSONArray());
                return out.toString();
            }
            if (q.length() > 80) q = q.substring(0, 80);
            String ql = q.toLowerCase(Locale.ROOT);
            JSONArray chapters = chaptersOf(bookId);
            JSONArray results = new JSONArray();
            int total = 0;
            int startChars = 0, allChars = Math.max(1, meta.optInt("totalChars", 1));
            outer:
            for (int ci = 0; ci < chapters.length(); ci++) {
                JSONObject c = chapters.getJSONObject(ci);
                String text = c.optString("content", "");
                String title = c.optString("title", "");
                int chChars = Math.max(1, BookParser.countChars(text));
                String lower = text.toLowerCase(Locale.ROOT);
                int from = 0, occ = 0;
                while (from <= lower.length() - ql.length()) {
                    int pos = lower.indexOf(ql, from);
                    if (pos < 0) break;
                    total++;
                    occ++;
                    if (results.length() < MAX_SEARCH_RESULTS) {
                        int s = Math.max(0, pos - 22);
                        int e = Math.min(text.length(), pos + q.length() + 36);
                        String snippet = text.substring(s, e).replaceAll("\\s+", " ").trim();
                        if (s > 0) snippet = "…" + snippet;
                        if (e < text.length()) snippet = snippet + "…";
                        JSONObject r = new JSONObject();
                        r.put("chapter", ci);
                        r.put("chapterTitle", title);
                        r.put("occ", occ - 1);
                        r.put("snippet", snippet);
                        double percent = Math.max(0, Math.min(100, (startChars + pos * (double) chChars / Math.max(1, text.length())) * 100.0 / allChars));
                        r.put("percent", Math.round(percent * 10.0) / 10.0);
                        results.put(r);
                    }
                    from = pos + Math.max(1, ql.length());
                    if (total >= 500 && results.length() >= MAX_SEARCH_RESULTS) break outer;
                }
                startChars += chChars;
            }
            out.put("total", total);
            out.put("truncated", total > results.length());
            out.put("results", results);
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    // ------------------------------------------------------------------ 设置与统计

    public synchronized String updateSettings(String patchJson) {
        try {
            JSONObject patch = new JSONObject(patchJson == null ? "{}" : patchJson);
            JSONObject clean = new JSONObject();
            if (patch.has("dailyGoalMin")) clean.put("dailyGoalMin", patch.optInt("dailyGoalMin", 30));
            if (patch.has("shelfView")) clean.put("shelfView", patch.optString("shelfView", "grid"));
            if (patch.has("sort")) clean.put("sort", patch.optString("sort", "recent"));
            if (patch.has("tipSeen")) clean.put("tipSeen", patch.optBoolean("tipSeen", false));
            if (patch.has("lastTab")) clean.put("lastTab", patch.optString("lastTab", "shelf"));
            JSONObject pr = patch.optJSONObject("reader");
            if (pr != null) {
                JSONObject cr = new JSONObject();
                for (String k : new String[]{"fontSize", "lineHeight", "fontFamily", "theme", "turnMode", "sideMargin", "brightness"}) {
                    if (pr.has(k)) cr.put(k, pr.get(k));
                }
                clean.put("reader", cr);
            }
            deepMerge(settings, clean);
            sanitizeSettings();
            saveSettings();
            JSONObject out = ok();
            out.put("settings", settings);
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    public synchronized String addReadingTime(String bookId, int seconds, String dayKey) {
        try {
            if (seconds <= 0) return ok().put("stats", stats).toString();
            if (seconds > 600) seconds = 600;
            if (dayKey == null || !dayKey.matches("\\d{4}-\\d{2}-\\d{2}")) return error("日期格式错误").toString();
            if (bookId == null) bookId = "";
            JSONObject daily = stats.optJSONObject("daily");
            if (daily == null) { daily = new JSONObject(); stats.put("daily", daily); }
            long total = daily.optLong(dayKey, 0L) + seconds;
            daily.put(dayKey, total);
            if (!bookId.isEmpty() && books.containsKey(bookId)) {
                JSONObject byBook = stats.optJSONObject("byBook");
                if (byBook == null) { byBook = new JSONObject(); stats.put("byBook", byBook); }
                byBook.put(bookId, byBook.optLong(bookId, 0L) + seconds * 1000L);
            }
            saveStats();
            JSONObject out = ok();
            out.put("stats", stats);
            return out.toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    public synchronized String clearAllData() {
        try {
            for (JSONObject b : new ArrayList<>(books.values())) {
                String id = b.optString("id");
                chapterFile(id).delete();
                coverFile(id).delete();
            }
            books.clear();
            coverCache.clear();
            bookmarks = new JSONObject();
            stats = defaultStats();
            settings = defaultSettings();
            cacheBookId = null;
            cacheChapters = null;
            saveLibrary();
            saveBookmarks();
            saveStats();
            saveSettings();
            return ok().toString();
        } catch (Exception e) {
            return error(e).toString();
        }
    }

    // ------------------------------------------------------------------ 文件与工具

    private JSONObject ok() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ok", true);
        return o;
    }

    private JSONObject error(Exception e) {
        return error(e == null ? "未知错误" : (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
    }

    private JSONObject error(String msg) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false);
            o.put("error", msg);
        } catch (JSONException ignored) { }
        return o;
    }

    private static void deepMerge(JSONObject target, JSONObject patch) throws JSONException {
        Iterator<String> it = patch.keys();
        while (it.hasNext()) {
            String k = it.next();
            Object v = patch.get(k);
            if (v instanceof JSONObject) {
                JSONObject sub = target.optJSONObject(k);
                if (sub == null) { sub = new JSONObject(); target.put(k, sub); }
                deepMerge(sub, (JSONObject) v);
            } else if (!(v instanceof JSONArray)) {
                target.put(k, v);
            }
        }
    }

    private void saveLibrary() {
        try {
            JSONObject lib = new JSONObject();
            lib.put("version", 1);
            lib.put("savedAt", System.currentTimeMillis());
            JSONArray arr = new JSONArray();
            for (JSONObject b : books.values()) arr.put(new JSONObject(b.toString()));
            lib.put("books", arr);
            writeFileAtomic(libraryFile, lib.toString());
        } catch (Exception ignored) { }
    }

    private void saveSettings() {
        try { writeFileAtomic(settingsFile, settings.toString()); } catch (Exception ignored) { }
    }

    private void saveStats() {
        try { writeFileAtomic(statsFile, stats.toString()); } catch (Exception ignored) { }
    }

    private void saveBookmarks() {
        try { writeFileAtomic(bookmarksFile, bookmarks.toString()); } catch (Exception ignored) { }
    }

    private static String readFile(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeFileAtomic(File dest, String content) throws IOException {
        File dir = dest.getParentFile();
        if (dir != null && !dir.exists()) dir.mkdirs();
        File tmp = new File(dest.getAbsolutePath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
            try { out.getFD().sync(); } catch (Exception ignored) { }
        }
        if (!tmp.renameTo(dest)) {
            // 某些文件系统不支持覆盖式 rename
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) {
                try (FileOutputStream out2 = new FileOutputStream(dest)) {
                    out2.write(content.getBytes(StandardCharsets.UTF_8));
                }
                tmp.delete();
            }
        }
    }

    public File getBooksDir() {
        return booksDir;
    }
}
