package com.moyue.reader;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.OpenableColumns;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 墨阅主界面：原生外壳（文件导入、系统栏/亮度/音量键/返回键、本地数据） + 本地 WebView 界面与分页阅读引擎。
 * 不申请网络权限；所有书籍、进度、书签与统计数据仅保存在本机应用私有目录。
 */
public class MainActivity extends Activity {
    private static final String HOME_URL = "file:///android_asset/www/index.html";
    private static final int REQ_PICK = 4101;
    private static final int MAX_IMPORT_BYTES = 80 * 1024 * 1024;

    private WebView webView;
    private BookStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService importExecutor = Executors.newSingleThreadExecutor();

    private boolean jsReady = false;
    private boolean readerActive = false;
    private boolean immersive = false;
    private boolean darkIcons = true;
    private volatile String insetsJson = "{\"top\":0,\"bottom\":0,\"left\":0,\"right\":0,\"ime\":0}";

    private final List<String> pendingEvents = new ArrayList<>();
    private final Object eventLock = new Object();
    private final Object importNameLock = new Object();
    private final StringBuilder pendingPickNames = new StringBuilder();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new BookStore(this);
        store.init();

        setupWindow();

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#F6F2E9"));
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(false);
        ws.setDatabaseEnabled(false);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(false);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        ws.setTextZoom(100);
        ws.setJavaScriptCanOpenWindowsAutomatically(false);
        ws.setMediaPlaybackRequiresUserGesture(true);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        ws.setLoadWithOverviewMode(false);
        ws.setUseWideViewPort(true);
        if (Build.VERSION.SDK_INT >= 21) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }
        webView.addJavascriptInterface(new Bridge(), "Moyue");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (u != null && u.toString().startsWith("file:///android_asset/")) return false;
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return url == null || !url.startsWith("file:///android_asset/");
            }

        });
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        setContentView(webView);
        // decor 视图创建完成后再设置系统栏图标样式（否则 Android 16 上 getInsetsController 会空指针）
        applyIconAppearance();
        webView.setOnApplyWindowInsetsListener((v, insets) -> {
            updateInsets(insets);
            return insets;
        });
        webView.requestApplyInsets();
        webView.loadUrl(HOME_URL);

        // 其它应用“打开方式 / 分享”传入的文件
        handleIntent(getIntent());
    }

    // ------------------------------------------------------------------ 窗口与系统栏

    private void setupWindow() {
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0xFFF6F2E9));
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
            w.setStatusBarContrastEnforced(false);
        }
    }

    private void applyIconAppearance() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = null;
            try { c = w.getInsetsController(); } catch (Exception ignored) { }
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(darkIcons ? mask : 0, mask);
            }
        } else {
            View decor = w.getDecorView();
            int flags = decor.getSystemUiVisibility();
            int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) light |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            if (darkIcons) flags |= light; else flags &= ~light;
            decor.setSystemUiVisibility(flags);
        }
    }

    private void applyImmersive(boolean on) {
        Window w = getWindow();
        View decor = w.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = null;
            try { c = w.getInsetsController(); } catch (Exception ignored) { }
            if (c != null) {
                if (on) {
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    c.hide(WindowInsets.Type.systemBars());
                } else {
                    c.show(WindowInsets.Type.systemBars());
                }
            }
            applyIconAppearance();
        } else {
            int flags = decor.getSystemUiVisibility();
            if (on) {
                flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
            } else {
                flags &= ~(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
            }
            flags |= View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            decor.setSystemUiVisibility(flags);
            applyIconAppearance();
        }
    }

    private void updateInsets(WindowInsets insets) {
        float d = getResources().getDisplayMetrics().density;
        int top = 0, bottom = 0, left = 0, right = 0, ime = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            Insets sb = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            top = sb.top; bottom = sb.bottom; left = sb.left; right = sb.right;
            ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
        } else {
            top = insets.getSystemWindowInsetTop();
            bottom = insets.getSystemWindowInsetBottom();
            left = insets.getSystemWindowInsetLeft();
            right = insets.getSystemWindowInsetRight();
        }
        try {
            JSONObject o = new JSONObject();
            o.put("top", Math.round(top / d * 100.0) / 100.0);
            o.put("bottom", Math.round(bottom / d * 100.0) / 100.0);
            o.put("left", Math.round(left / d * 100.0) / 100.0);
            o.put("right", Math.round(right / d * 100.0) / 100.0);
            o.put("ime", Math.round(ime / d * 100.0) / 100.0);
            insetsJson = o.toString();
            dispatchInsets(insetsJson);
        } catch (Exception ignored) { }
    }

    private void dispatchInsets(final String json) {
        if (jsReady && webView != null) {
            main.post(() -> {
                if (jsReady && webView != null) {
                    webView.evaluateJavascript("window.moyueOnInsets&&window.moyueOnInsets(" + JSONObject.quote(json) + ");", null);
                }
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (readerActive) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (immersive) {
            main.postDelayed(() -> {
                if (immersive) applyImmersive(true);
            }, 120);
        }
        main.post(() -> {
            if (webView != null) webView.evaluateJavascript("window.moyueOnAppResume&&window.moyueOnAppResume();", null);
        });
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.evaluateJavascript("window.moyueOnAppPause&&window.moyueOnAppPause();", null);
        }
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && immersive) applyImmersive(true);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        final boolean dark = (newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (webView != null) {
            webView.post(() -> {
                try {
                    if (jsReady) webView.evaluateJavascript("window.moyueOnSystemTheme&&window.moyueOnSystemTheme(" + dark + ");", null);
                } catch (Exception ignored) { }
            });
        }
    }

    @Override
    protected void onDestroy() {
        importExecutor.shutdownNow();
        if (webView != null) {
            webView.removeJavascriptInterface("Moyue");
            webView.setOnApplyWindowInsetsListener(null);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ 返回键与音量键

    @Override
    public void onBackPressed() {
        if (webView == null || !jsReady) {
            super.onBackPressed();
            return;
        }
        webView.evaluateJavascript("(window.moyueHandleBack && window.moyueHandleBack()) || false", value -> {
            if (!"true".equals(value)) {
                if (immersive) applyImmersive(false);
                finish();
            }
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (readerActive && event.getAction() == KeyEvent.ACTION_DOWN && webView != null) {
            int kc = event.getKeyCode();
            if (kc == KeyEvent.KEYCODE_VOLUME_DOWN || kc == KeyEvent.KEYCODE_VOLUME_UP) {
                final int dir = kc == KeyEvent.KEYCODE_VOLUME_DOWN ? 1 : -1;
                webView.evaluateJavascript("window.moyueVolumeKey&&window.moyueVolumeKey(" + dir + ");", null);
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    // ------------------------------------------------------------------ Intent 与文件导入

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        boolean fromView = Intent.ACTION_VIEW.equals(action) || Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action);
        List<Uri> uris = new ArrayList<>();
        Uri data = intent.getData();
        if (data != null) uris.add(data);
        if (Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            // 不同应用/系统版本可能把 EXTRA_STREAM 放成 Uri、String 或 ArrayList，这里统一兼容
            Bundle extras = intent.getExtras();
            if (extras != null) {
                Object streamObj = extras.get(Intent.EXTRA_STREAM);
                if (streamObj instanceof Uri) {
                    if (!uris.contains(streamObj)) uris.add((Uri) streamObj);
                } else if (streamObj instanceof String) {
                    Uri u = Uri.parse((String) streamObj);
                    if (!uris.contains(u)) uris.add(u);
                } else if (streamObj instanceof ArrayList) {
                    for (Object o : (ArrayList<?>) streamObj) {
                        Uri u = null;
                        if (o instanceof Uri) u = (Uri) o;
                        else if (o instanceof String) u = Uri.parse((String) o);
                        if (u != null && !uris.contains(u)) uris.add(u);
                    }
                }
            }
            ClipData clip = intent.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null && !uris.contains(u)) uris.add(u);
                }
            }
        }
        if (uris.isEmpty()) return;
        if (!fromView && data == null) return;
        for (Uri u : uris) {
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
        }
        startImport(uris, true);
    }

    private void launchPicker() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            i.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
            startActivityForResult(i, REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开文件选择器：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK) return;
        if (resultCode != RESULT_OK || data == null) {
            // 用户取消选择：通知界面收起等待状态（如果已显示）
            emitEvent("{\"type\":\"pick_cancelled\"}");
            return;
        }
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        }
        if (data.getData() != null && (uris.isEmpty() || !uris.contains(data.getData()))) uris.add(data.getData());
        if (uris.isEmpty()) {
            emitEvent("{\"type\":\"pick_cancelled\"}");
            return;
        }
        startImport(uris, false);
    }

    private static class ImportJob {
        Uri uri;
    }

    private void startImport(List<Uri> uris, boolean fromIntent) {
        final List<ImportJob> jobs = new ArrayList<>();
        for (Uri u : uris) {
            ImportJob j = new ImportJob();
            j.uri = u;
            jobs.add(j);
        }
        startImportJobs(jobs, fromIntent);
    }

    private void startImportJobs(final List<ImportJob> jobs, final boolean fromIntent) {
        final int count = jobs.size();
        if (count == 0) return;
        try {
            JSONObject start = new JSONObject();
            start.put("type", "import_start");
            start.put("count", count);
            emitEvent(start.toString());
        } catch (Exception ignored) { }
        importExecutor.execute(() -> {
            JSONArray added = new JSONArray();
            JSONArray failed = new JSONArray();
            for (ImportJob job : jobs) {
                File tmp = null;
                String name = "未命名文件";
                try {
                    name = resolveDisplayName(job);
                    File tmpDir = new File(getCacheDir(), "import_tmp");
                    if (!tmpDir.exists()) tmpDir.mkdirs();
                    tmp = new File(tmpDir, "imp_" + System.nanoTime() + guessExt(name));
                    long size;
                    size = copyUri(job.uri, tmp);
                    if (size <= 0) throw new Exception("文件为空");
                    if (size > MAX_IMPORT_BYTES) throw new Exception("文件过大（超过 80MB）");
                    BookParser.Result parsed = BookParser.parseFile(tmp, name);
                    int style = Math.abs((name + size).hashCode()) % 6;
                    JSONObject res = store.addBook(parsed, name, size, "import", style);
                    if (res.optBoolean("ok")) {
                        JSONObject b = res.optJSONObject("book");
                        JSONObject item = new JSONObject();
                        item.put("id", b.optString("id"));
                        item.put("title", b.optString("title"));
                        item.put("author", b.optString("author"));
                        item.put("chapters", b.optInt("chapterCount"));
                        item.put("format", b.optString("format"));
                        added.put(item);
                    } else {
                        JSONObject f = new JSONObject();
                        f.put("name", name);
                        f.put("error", res.optString("error", "导入失败"));
                        failed.put(f);
                    }
                } catch (Throwable e) {
                    try {
                        JSONObject f = new JSONObject();
                        f.put("name", name);
                        String msg = e.getMessage() == null ? "无法读取该文件" : e.getMessage();
                        f.put("error", msg);
                        failed.put(f);
                    } catch (Exception ignored) { }
                } finally {
                    if (tmp != null) {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                    }
                }
            }
            try {
                JSONObject done = new JSONObject();
                done.put("type", "import_done");
                done.put("addedCount", added.length());
                done.put("added", added);
                done.put("failed", failed);
                done.put("fromIntent", fromIntent);
                emitEvent(done.toString());
            } catch (Exception ignored) { }
        });
    }

    private String resolveDisplayName(ImportJob job) {
        String name = null;
        Uri uri = job.uri;
        if (uri != null) {
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) name = c.getString(idx);
                }
            } catch (Exception ignored) { }
            if (name == null || name.trim().isEmpty()) {
                String last = uri.getLastPathSegment();
                if (last != null) {
                    int slash = last.lastIndexOf('/');
                    name = slash >= 0 ? last.substring(slash + 1) : last;
                    try { name = Uri.decode(name); } catch (Exception ignored) { }
                }
            }
            if (name != null && !name.contains(".")) {
                String mime = null;
                try { mime = getContentResolver().getType(uri); } catch (Exception ignored) { }
                if (mime != null) {
                    if (mime.startsWith("text/plain")) name += ".txt";
                    else if (mime.contains("epub")) name += ".epub";
                    else if (mime.contains("html")) name += ".html";
                }
            }
        }
        if (name == null || name.trim().isEmpty()) name = "未命名文件.txt";
        return name;
    }

    private static String guessExt(String name) {
        int i = name.lastIndexOf('.');
        if (i > 0 && i < name.length() - 1) {
            String e = name.substring(i).toLowerCase(Locale.ROOT);
            if (e.matches("\\.[a-z0-9]{1,6}")) return e;
        }
        return ".tmp";
    }

    private long copyUri(Uri uri, File dest) throws Exception {
        InputStream in;
        try {
            if ("file".equalsIgnoreCase(uri.getScheme())) {
                String path = uri.getPath();
                if (path == null) throw new Exception("无法读取文件路径");
                in = new FileInputStream(new File(path));
            } else {
                in = getContentResolver().openInputStream(uri);
            }
        } catch (SecurityException se) {
            throw new Exception("无法读取该文件：应用没有访问权限，请通过“导入本地书籍”或系统分享重新选择");
        } catch (java.io.FileNotFoundException fe) {
            throw new Exception("无法读取该文件：文件不存在或已被移动");
        } catch (Exception e) {
            String m = e.getMessage();
            if (m != null && m.contains("没有访问权限")) throw e;
            throw new Exception("无法读取该文件，请确认文件仍存在后重试");
        }
        if (in == null) throw new Exception("无法打开文件");
        long total = 0;
        try (InputStream input = in; OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = input.read(buf)) > 0) {
                total += n;
                if (total > MAX_IMPORT_BYTES) throw new Exception("文件过大（超过 80MB）");
                out.write(buf, 0, n);
            }
        }
        return total;
    }

    // ------------------------------------------------------------------ 事件派发

    private void emitEvent(String json) {
        boolean direct;
        synchronized (eventLock) {
            direct = jsReady;
            if (!direct) pendingEvents.add(json);
        }
        if (direct) dispatchEvent(json);
    }

    private void dispatchEvent(final String json) {
        main.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("window.moyueOnEvent&&window.moyueOnEvent(" + JSONObject.quote(json) + ");", null);
            }
        });
    }

    // ------------------------------------------------------------------ JS 桥

    private class Bridge {

        @JavascriptInterface
        public String getBootstrap() {
            return store.bootstrap();
        }

        @JavascriptInterface
        public void jsReady() {
            jsReady = true;
            dispatchInsets(insetsJson);
        }

        @JavascriptInterface
        public String pollEvents() {
            JSONArray arr = new JSONArray();
            synchronized (eventLock) {
                for (String e : pendingEvents) {
                    try { arr.put(new JSONObject(e)); } catch (Exception ignored) { }
                }
                pendingEvents.clear();
            }
            return arr.toString();
        }

        @JavascriptInterface
        public String getInsets() {
            return insetsJson;
        }

        @JavascriptInterface
        public String getToc(String bookId) {
            return store.getToc(bookId);
        }

        @JavascriptInterface
        public String getChapter(String bookId, int index) {
            return store.getChapter(bookId, index);
        }

        @JavascriptInterface
        public String getBook(String bookId) {
            return store.getBook(bookId);
        }

        @JavascriptInterface
        public void pickBooks() {
            main.post(MainActivity.this::launchPicker);
        }

        @JavascriptInterface
        public String saveProgress(String bookId, String json) {
            return store.saveProgress(bookId, json);
        }

        @JavascriptInterface
        public String touchBook(String bookId) {
            return store.touchBook(bookId);
        }

        @JavascriptInterface
        public String setStatus(String bookId, String status) {
            return store.setStatus(bookId, status);
        }

        @JavascriptInterface
        public String deleteBook(String bookId) {
            return store.deleteBook(bookId);
        }

        @JavascriptInterface
        public String rechapter(String bookId, String mode) {
            return store.rechapter(bookId, mode);
        }

        @JavascriptInterface
        public String setCoverStyle(String bookId, int style) {
            return store.setCoverStyle(bookId, style);
        }

        @JavascriptInterface
        public String updateSettings(String json) {
            return store.updateSettings(json);
        }

        @JavascriptInterface
        public String addBookmark(String bookId, String json) {
            return store.addBookmark(bookId, json);
        }

        @JavascriptInterface
        public String removeBookmark(String bookId, String bookmarkId) {
            return store.removeBookmark(bookId, bookmarkId);
        }

        @JavascriptInterface
        public String addReadingTime(String bookId, int seconds, String dayKey) {
            return store.addReadingTime(bookId, seconds, dayKey);
        }

        @JavascriptInterface
        public String searchBook(String bookId, String query) {
            return store.searchBook(bookId, query);
        }

        @JavascriptInterface
        public String clearAllData() {
            return store.clearAllData();
        }

        @JavascriptInterface
        public void setBrightness(final float value) {
            main.post(() -> {
                Window w = getWindow();
                WindowManager.LayoutParams lp = w.getAttributes();
                if (value < 0) lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                else lp.screenBrightness = Math.max(0.01f, Math.min(1f, value));
                w.setAttributes(lp);
            });
        }

        @JavascriptInterface
        public boolean isSystemDark() {
            return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        }

        @JavascriptInterface
        public void setImmersive(final boolean on) {
            immersive = on;
            main.post(() -> applyImmersive(on));
        }

        @JavascriptInterface
        public void setReaderActive(final boolean active) {
            readerActive = active;
            main.post(() -> {
                if (active) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void setSystemBarIcons(final boolean dark) {
            darkIcons = dark;
            main.post(MainActivity.this::applyIconAppearance);
        }

        @JavascriptInterface
        public void setPageBackground(final String color) {
            main.post(() -> {
                try {
                    if (webView != null) webView.setBackgroundColor(Color.parseColor(color));
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void vibrate(final int ms) {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) return;
                int d = Math.max(4, Math.min(40, ms));
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(d, VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(d);
            } catch (Exception ignored) { }
        }

    }
}
