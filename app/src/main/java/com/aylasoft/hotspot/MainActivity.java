package com.aylasoft.hotspot;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * Ayla Soft — واجهة الدخول لشبكة الهوت سبوت.
 *
 * تعرض صفحة الهوت سبوت الحقيقية القادمة من الراوتر (192.168.0.1) لأنها قوالب
 * MikroTik تحتاج معالجة على السيرفر (تسجيل الدخول، حالة الباقة، الأخطاء).
 * وعند تعذّر الوصول تُعرض صفحة محلية بنفس هوية الشبكة مع إعادة المحاولة.
 */
public class MainActivity extends Activity {

    private static final String PREFS = AylaConfig.PREFS;
    private static final String KEY_URL = AylaConfig.KEY_PORTAL_URL;

    /** صفحة الدخول على الراوتر — تُغيّر من القائمة عند الحاجة. */
    private static final String DEFAULT_PORTAL = AylaConfig.DEFAULT_PORTAL;

    private static final String OFFLINE_PAGE = "file:///android_asset/offline.html";

    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_CAMERA = 2001;
    private static final int REQ_NOTIFICATIONS = 3001;

    /** مهلة ظهور شاشة الخطأ عند تعذّر الوصول إلى الراوتر (4 ثوانٍ). */
    private static final long LOAD_TIMEOUT_MS = 4000L;

    private static final String UPDATE_APK_NAME = "AylaSoft-update.apk";

    private WebView webView;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingPermissionRequest;

    private boolean showingOffline = false;
    private boolean pageVerified = false;
    private boolean timeoutArmed = false;
    private boolean firstResume = true;
    private long lastAutoRetry = 0L;
    private ConnectivityManager.NetworkCallback networkCallback;
    private BroadcastReceiver downloadReceiver;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Runnable loadTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!showingOffline && !pageVerified) {
                showOfflinePage("timeout");
            }
        }
    };

    /** متابعة دورية خفيفة: إذا ظهرت لوحة الحالة داخل نفس الصفحة (بعد تسجيل الدخول) نلغي الإشعار. */
    private final Runnable statusPollRunnable = new Runnable() {
        @Override
        public void run() {
            checkStatusPageShown();
            mainHandler.postDelayed(this, 2500L);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = (WebView) findViewById(R.id.webview);
        progress = (ProgressBar) findViewById(R.id.progress);

        applySystemBarInsets();
        configureWebView();
        Notifications.createChannels(this);
        registerNetworkWatcher();
        registerDownloadReceiver();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            loadPortal();
            // فحص التحديثات تلقائياً (مرة كل 24 ساعة، وبصمت عند أي خطأ)
            checkForUpdates(false);
            askNotificationPermissionGently();
        }

        if (AylaConfig.isLoginNotifyEnabled(this)) {
            startMonitorService();
            LoginCheckJobService.schedulePeriodic(this);
        }
    }

    /**
     * يضيف هامش شريط التنقل السفلي (Navigation Bar) إلى أسفل حاوية الصفحة حتى لا يُقصّ
     * السطر السفلي «تصميم: Dr Ahmed Shawky». لا نلمس الهامش العلوي لأن شريط العنوان
     * (ActionBar) يتعامل معه أصلاً، وتجنّباً لظهور فراغ إضافي أعلى الصفحة.
     */
    @SuppressLint("NewApi")
    private void applySystemBarInsets() {
        final View root = findViewById(R.id.root);
        if (root == null) {
            return;
        }
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                bottom = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).bottom;
            } else {
                //noinspection deprecation
                bottom = insets.getSystemWindowInsetBottom();
            }
            if (view.getPaddingBottom() != bottom) {
                view.setPadding(view.getPaddingLeft(), view.getPaddingTop(),
                        view.getPaddingRight(), bottom);
            }
            return insets;
        });
        root.requestApplyInsets();
    }

    // ---------------------------------------------------------------- الصفحة

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private String portalUrl() {
        String saved = prefs().getString(KEY_URL, "");
        return (saved == null || saved.trim().isEmpty()) ? DEFAULT_PORTAL : saved;
    }

    private void loadPortal() {
        loadUrlChecked(portalUrl());
    }

    /**
     * يفتح صفحة الهوت سبوت مع فحص مسبق فوري:
     * - بلا واي فاي (4G مثلاً) => شاشة الخطأ مباشرة دون شاشة بيضاء.
     * - مع واي فاي => مؤقّت 4 ثوانٍ يظهر شاشة الخطأ إن لم تكتمل الصفحة.
     */
    private void loadUrlChecked(String url) {
        mainHandler.removeCallbacks(loadTimeoutRunnable);
        timeoutArmed = false;
        if (!isOnWifi()) {
            showOfflinePage("nowifi");
            return;
        }
        showingOffline = false;
        pageVerified = false;
        armLoadTimeout();
        webView.loadUrl(url);
    }

    /** يبدأ مؤقّت 4 ثوانٍ لظهور شاشة الخطأ إن لم تكتمل الصفحة (لا يُعاد ضبطه مع التحويلات). */
    private void armLoadTimeout() {
        if (timeoutArmed) {
            return;
        }
        timeoutArmed = true;
        mainHandler.postDelayed(loadTimeoutRunnable, LOAD_TIMEOUT_MS);
    }

    private void cancelLoadTimeout() {
        timeoutArmed = false;
        mainHandler.removeCallbacks(loadTimeoutRunnable);
    }

    /** صفحة محلية تُعرض عند تعذّر الوصول إلى الراوتر. */
    private void showOfflinePage() {
        showOfflinePage(isOnWifi() ? "unreachable" : "nowifi");
    }

    /** صفحة الخطأ المصممة مع سبب واضح (nowifi / unreachable / notayla / timeout / http / ssl). */
    private void showOfflinePage(String reason) {
        cancelLoadTimeout();
        pageVerified = true;
        showingOffline = true;
        if (progress != null) {
            progress.setVisibility(View.GONE);
        }
        String url = OFFLINE_PAGE
                + "?portal=" + Uri.encode(portalUrl())
                + "&wifi=" + (isOnWifi() ? "1" : "0")
                + "&reason=" + Uri.encode(reason == null ? "unreachable" : reason);
        webView.loadUrl(url);
        webView.clearHistory();
    }

    // ---------------------------------------------------------------- WebView

    @SuppressLint({"SetJavaScriptEnabled"})
    private void configureWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        // تثبيت حجم خط الصفحة حتى لا تتشوّه صفحة الراوتر على الهواتف ذات الخط الكبير
        s.setTextZoom(100);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " AylaSoft/" + BuildConfig.VERSION_NAME);

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        // خلفية WebView داكنة بلون الثيم لمنع الشاشة البيضاء أثناء التحميل أو الخطأ
        webView.setBackgroundColor(0xFF15213B);
        webView.setWebViewClient(new Client());
        webView.setWebChromeClient(new Chrome());
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                downloadFile(url, userAgent, contentDisposition, mimeType));
    }

    /**
     * يحقن status_fix.js في صفحة الهوت سبوت لتعويض خلل القالب:
     * الخانات (رقم الكرت / المتبقي / الوقت / الاستهلاك) لا تُملأ لأن
     * /status?var=callBack يرد HTML بدل JSON، بالإضافة إلى إخفاء زر تحميل
     * التطبيق داخل التطبيق فقط واستبدال الشريط السفلي.
     */
    private void injectStatusFix() {
        try {
            InputStream input = getAssets().open("status_fix.js");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            input.close();
            webView.evaluateJavascript(output.toString("UTF-8"), null);
        } catch (IOException ignored) {
            // الملف غير موجود — لا شيء نفعله
        }
    }

    private class Client extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleUri(request.getUrl());
        }

        @Override
        @SuppressWarnings("deprecation")
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleUri(Uri.parse(url));
        }

        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                progress.setVisibility(View.VISIBLE);
                if (isPortalUrl(url)) {
                    if (!showingOffline) {
                        pageVerified = false;
                        armLoadTimeout();
                    }
                }
            } else {
                progress.setVisibility(View.GONE);
                if (url != null && url.startsWith("file:///android_asset/offline.html")) {
                    showingOffline = true;
                }
            }
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                injectStatusFix();
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            progress.setVisibility(View.GONE);
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                cancelLoadTimeout();
                injectStatusFix();
                if (isPortalUrl(url)) {
                    verifyPortalPage();
                } else {
                    pageVerified = true;
                }
            } else if (url != null && url.startsWith("file:///android_asset/offline.html")) {
                cancelLoadTimeout();
                pageVerified = true;
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request != null && request.isForMainFrame()) {
                handleMainFrameFailure(request.getUrl() == null ? null : request.getUrl().toString());
            }
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
            if (request != null && request.isForMainFrame() && errorResponse != null
                    && errorResponse.getStatusCode() >= 400) {
                handleMainFrameFailure(request.getUrl() == null ? null : request.getUrl().toString());
            }
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            if (handler != null) {
                handler.cancel();
            }
            handleMainFrameFailure(error == null || error.getUrl() == null ? null : error.getUrl());
        }
    }

    /** هل الرابط الحالي هو صفحة الهوت سبوت على مضيف الراوتر المحفوظ؟ */
    private boolean isPortalUrl(String url) {
        if (url == null) {
            return false;
        }
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return false;
        }
        String host = uri.getHost();
        return host != null && host.equalsIgnoreCase(AylaConfig.portalHost(this));
    }

    /** أي خطأ في الإطار الرئيسي (أو انتهاء المهلة) يعرض شاشة الخطأ المصممة فوراً. */
    private void handleMainFrameFailure(String failingUrl) {
        if (showingOffline) {
            return;
        }
        if (failingUrl != null && (failingUrl.startsWith("file:") || failingUrl.startsWith("about:"))) {
            return;
        }
        showOfflinePage(isOnWifi() ? "unreachable" : "nowifi");
    }

    /**
     * يتحقق بعد اكتمال تحميل صفحة الهوت سبوت من:
     * - أن الصفحة تخص شبكة آيلا سوفت/ظهر سند (وإلا تُعرض شاشة الخطأ "ليست الشبكة الصحيحة").
     * - أن الصفحة صفحة حالة/مسجّل دخول => إلغاء إشعار الدخول إن كان ظاهراً.
     */
    private void verifyPortalPage() {
        if (showingOffline || webView == null) {
            return;
        }
        String host = AylaConfig.portalHost(this).replace("\\", "\\\\").replace("'", "\\'");
        String js = "(function(){"
                + "var h=(document.documentElement?document.documentElement.outerHTML:'').toLowerCase();"
                + "var host=(location.hostname||'').toLowerCase();"
                + "var path=(location.pathname||'').toLowerCase();"
                + "var ayla=h.indexOf('ayla')>=0||h.indexOf('آيلا')>=0||h.indexOf('ايلا')>=0||h.indexOf('ظهر سند')>=0||h.indexOf('zahr')>=0;"
                + "if(host==='" + host + "'&&(path.indexOf('/status')>=0||path.indexOf('/logout')>=0))return '2';"
                + "if(!ayla){"
                + "var rd=/location(\\.href)?\\s*=/.test(h)||!!document.querySelector('meta[http-equiv=\"refresh\"]');"
                + "return rd?'3':'0';}"
                + "var st=path.indexOf('/status')>=0||path.indexOf('/logout')>=0;"
                + "var el=document.getElementById('status');"
                + "if(el){var d=el.style.display;if(!d&&window.getComputedStyle)d=getComputedStyle(el).display;"
                + "if((el.classList&&el.classList.contains('active'))||d==='block')st=true;}"
                + "return st?'2':'1';})()";
        webView.evaluateJavascript(js, value -> {
            if (showingOffline) {
                return;
            }
            String code = decodeJsString(value);
            if (code.isEmpty() || "null".equals(code)) {
                return;
            }
            if ("3".equals(code)) {
                // صفحة تحويل (login.html -> index.html): ننتظر الصفحة التالية ونُبقي مؤقّت المهلة
                armLoadTimeout();
                return;
            }
            pageVerified = true;
            cancelLoadTimeout();
            if ("0".equals(code)) {
                showOfflinePage("notayla");
            } else if ("2".equals(code)) {
                LoginNotifier.markLoggedIn(MainActivity.this);
            }
        });
    }

    /** يفحص إن كانت صفحة الحالة/تسجيل الدخول الناجح ظاهرة الآن في WebView فيلغي إشعار الدخول. */
    private void checkStatusPageShown() {
        if (webView == null || showingOffline) {
            return;
        }
        String current = webView.getUrl();
        if (current == null || !current.startsWith("http")) {
            return;
        }
        if (!isPortalUrl(current)) {
            return;
        }
        String js = "(function(){"
                + "var p=(location.pathname||'').toLowerCase();"
                + "if(p.indexOf('/status')>=0||p.indexOf('/logout')>=0)return '1';"
                + "var el=document.getElementById('status');if(!el)return '0';"
                + "var d=el.style.display;if(!d&&window.getComputedStyle)d=getComputedStyle(el).display;"
                + "return ((el.classList&&el.classList.contains('active'))||d==='block')?'1':'0';})()";
        webView.evaluateJavascript(js, value -> {
            if ("1".equals(decodeJsString(value)) && !showingOffline) {
                LoginNotifier.markLoggedIn(MainActivity.this);
            }
        });
    }

    /** يفكّ ترميز نتيجة evaluateJavascript النصية (مثل "\"2\"" => 2). */
    private static String decodeJsString(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        return value.replace("\\\"", "\"").trim();
    }

    private class Chrome extends WebChromeClient {

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progress.setVisibility(newProgress < 100 ? View.VISIBLE : View.GONE);
        }

        /** السماح لصفحة مسح رمز QR باستخدام الكاميرا داخل التطبيق. */
        @Override
        public void onPermissionRequest(PermissionRequest request) {
            boolean wantsCamera = false;
            for (String resource : request.getResources()) {
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                    wantsCamera = true;
                    break;
                }
            }
            if (!wantsCamera) {
                request.deny();
                return;
            }
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            } else {
                pendingPermissionRequest = request;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            }
        }

        @Override
        public boolean onShowFileChooser(WebView view,
                                         ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(null);
            }
            fileCallback = callback;

            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");

            try {
                startActivityForResult(Intent.createChooser(intent, "اختر ملفاً"), REQ_FILE_CHOOSER);
                return true;
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                toast("لا يوجد تطبيق لاختيار الملفات");
                return false;
            }
        }
    }

    // ---------------------------------------------------------------- الروابط

    /** يبقي روابط الشبكة داخل التطبيق، ويفتح التطبيقات/المواقع الخارجية خارجه. */
    private boolean handleUri(Uri uri) {
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        switch (scheme) {
            case "http":
            case "https":
            case "file":
            case "about":
            case "data":
            case "javascript":
                if (shouldOpenExternally(uri)) {
                    openExternally(uri);
                    return true;
                }
                return false;
            case "aylasoft": {
                // أوامر من صفحة الخطأ المحلية (offline.html) إلى التطبيق
                String action = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
                if ("retry".equals(action)) {
                    loadPortal();
                } else if ("wifi-settings".equals(action)) {
                    openWifiSettings();
                }
                return true;
            }
            default:
                openExternally(uri);
                return true;
        }
    }

    /** فتح إعدادات الواي فاي في النظام. */
    private void openWifiSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            } catch (Exception ignored) {
                toast("افتح الإعدادات ← الواي فاي واتصل بشبكة ظهر سند");
            }
        }
    }

    private boolean shouldOpenExternally(Uri uri) {
        String host = uri.getHost();
        if (host == null) {
            return false;
        }
        host = host.toLowerCase();
        String[] hosts = {
                "wa.me", "api.whatsapp.com", "web.whatsapp.com",
                "facebook.com", "m.facebook.com", "instagram.com",
                "t.me", "telegram.me", "twitter.com", "x.com",
                "youtube.com", "youtu.be", "play.google.com",
                "google.com", "maps.google.com", "goo.gl"
        };
        for (String h : hosts) {
            if (host.equals(h) || host.endsWith("." + h)) {
                return true;
            }
        }
        return false;
    }

    private void openExternally(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            toast("لا يوجد تطبيق يفتح هذا الرابط");
        }
    }

    // ---------------------------------------------------------------- التنزيل

    private void downloadFile(String url, String userAgent, String contentDisposition, String mimeType) {
        try {
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setMimeType(mimeType);
            request.addRequestHeader("User-Agent", userAgent);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) {
                dm.enqueue(request);
                toast("جارٍ تنزيل الملف: " + fileName);
                return;
            }
        } catch (Exception ignored) {
            // في حال الفشل نفتح الرابط في المتصفح
        }
        openExternally(Uri.parse(url));
    }

    // ---------------------------------------------------------------- الشبكة

    private boolean isOnWifi() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        Network network = cm.getActiveNetwork();
        if (network == null) {
            return false;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    /** إعادة المحاولة تلقائياً عند الاتصال بشبكة واي فاي أثناء عرض صفحة الانقطاع. */
    private void registerNetworkWatcher() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                if (AylaConfig.isLoginNotifyEnabled(MainActivity.this)) {
                    LoginCheckJobService.scheduleNow(MainActivity.this);
                }
            }

            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                if (caps == null) {
                    return;
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        && AylaConfig.isLoginNotifyEnabled(MainActivity.this)) {
                    LoginCheckJobService.scheduleNow(MainActivity.this);
                }
                if (!showingOffline || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    return;
                }
                long now = SystemClock.elapsedRealtime();
                if (now - lastAutoRetry < 15000L) {
                    return;
                }
                lastAutoRetry = now;
                runOnUiThread(MainActivity.this::loadPortal);
            }

            @Override
            public void onLost(Network network) {
                try {
                    LoginNotifier.onWifiLost(getApplicationContext(), network);
                } catch (Exception ignored) {
                    // تجاهل
                }
            }
        };
        try {
            // طلب خاص بالواي فاي فقط (متاح من API 21) حتى لا تتأثر إعادة المحاولة ببيانات الهاتف
            NetworkRequest request = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            cm.registerNetworkCallback(request, networkCallback);
        } catch (Exception ignored) {
            networkCallback = null;
        }
    }

    private void startMonitorService() {
        try {
            startService(new Intent(this, NetworkMonitorService.class));
        } catch (Exception ignored) {
            // بعض الأجهزة قد تمنع بدء الخدمة من الخلفية — الفحص الدوري يبقى يعمل
        }
    }

    // ---------------------------------------------------------------- القائمة

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        syncCheckableMenu(menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        syncCheckableMenu(menu);
        return super.onPrepareOptionsMenu(menu);
    }

    private void syncCheckableMenu(Menu menu) {
        MenuItem notifyItem = menu.findItem(R.id.action_notify_login);
        if (notifyItem != null) {
            notifyItem.setChecked(AylaConfig.isLoginNotifyEnabled(this));
        }
        MenuItem reminderItem = menu.findItem(R.id.action_adhkar_reminder);
        if (reminderItem != null) {
            reminderItem.setChecked(AdhkarReminder.isEnabled(this));
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_reload) {
            loadPortal();
            return true;
        }
        if (id == R.id.action_address) {
            showAddressDialog();
            return true;
        }
        if (id == R.id.action_clear) {
            confirmClearSavedCard();
            return true;
        }
        if (id == R.id.action_adhkar) {
            startActivity(new Intent(this, AdhkarActivity.class));
            return true;
        }
        if (id == R.id.action_adhkar_reminder) {
            boolean enabled = !AdhkarReminder.isEnabled(this);
            AdhkarReminder.setEnabled(this, enabled);
            item.setChecked(enabled);
            if (enabled) {
                ensureNotificationPermission();
                toast("تم تفعيل تذكير الأذكار يومياً 6 ص و6 م");
            } else {
                toast("تم إيقاف تذكير الأذكار");
            }
            return true;
        }
        if (id == R.id.action_notify_login) {
            boolean enabled = !AylaConfig.isLoginNotifyEnabled(this);
            AylaConfig.prefs(this).edit()
                    .putBoolean(AylaConfig.KEY_NOTIFY_LOGIN, enabled)
                    .apply();
            item.setChecked(enabled);
            applyLoginNotifySetting(enabled);
            return true;
        }
        if (id == R.id.action_updates) {
            checkForUpdates(true);
            return true;
        }
        if (id == R.id.action_about) {
            showAboutDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void applyLoginNotifySetting(boolean enabled) {
        if (enabled) {
            ensureNotificationPermission();
            startMonitorService();
            LoginCheckJobService.schedulePeriodic(this);
            LoginCheckJobService.scheduleNow(this);
            toast("تم تشغيل إشعار الدخول التلقائي");
            maybeShowBatteryHint();
        } else {
            try {
                stopService(new Intent(this, NetworkMonitorService.class));
            } catch (Exception ignored) {
                // تجاهل
            }
            LoginCheckJobService.cancelAll(this);
            LoginNotifier.markLoggedIn(this);
            toast("تم إيقاف إشعار الدخول التلقائي");
        }
    }

    private void showAddressDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(DEFAULT_PORTAL);
        input.setText(prefs().getString(KEY_URL, ""));

        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("عنوان صفحة الهوت سبوت")
                .setMessage("العنوان الافتراضي: " + DEFAULT_PORTAL)
                .setView(box)
                .setPositiveButton("فتح", (dialog, which) -> {
                    String url = input.getText().toString().trim();
                    if (url.isEmpty()) {
                        prefs().edit().remove(KEY_URL).apply();
                        loadPortal();
                        return;
                    }
                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                        url = "http://" + url;
                    }
                    prefs().edit().putString(KEY_URL, url).apply();
                    loadUrlChecked(url);
                })
                .setNeutralButton("الافتراضي", (dialog, which) -> {
                    prefs().edit().remove(KEY_URL).apply();
                    loadPortal();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void confirmClearSavedCard() {
        new AlertDialog.Builder(this)
                .setTitle("مسح الكارت المحفوظ")
                .setMessage("سيتم حذف رقم الكارت وبيانات الجلسة من التطبيق ثم إعادة تحميل صفحة الشبكة.")
                .setPositiveButton("مسح", (dialog, which) -> {
                    CookieManager cookies = CookieManager.getInstance();
                    cookies.removeAllCookies(null);
                    cookies.flush();
                    WebStorage.getInstance().deleteAllData();
                    webView.clearFormData();
                    webView.clearHistory();
                    loadPortal();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    // ---------------------------------------------------------------- حول التطبيق

    private void showAboutDialog() {
        String version = "";
        try {
            version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0)
                    .versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // تجاهل
        }

        View view = getLayoutInflater().inflate(R.layout.dialog_about, null);
        TextView versionView = (TextView) view.findViewById(R.id.about_version);
        if (versionView != null) {
            versionView.setText("الإصدار: " + version);
        }

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(view)
                .setPositiveButton("حسناً", null)
                .create();

        View phoneView = view.findViewById(R.id.about_phone);
        if (phoneView != null) {
            phoneView.setOnClickListener(v -> {
                dialog.dismiss();
                dialSupport();
            });
        }
        View callView = view.findViewById(R.id.about_call);
        if (callView != null) {
            callView.setOnClickListener(v -> {
                dialog.dismiss();
                dialSupport();
            });
        }
        View whatsappView = view.findViewById(R.id.about_whatsapp);
        if (whatsappView != null) {
            whatsappView.setOnClickListener(v -> {
                dialog.dismiss();
                openExternally(Uri.parse(AylaConfig.WHATSAPP_URL));
            });
        }

        dialog.show();
        // فرض اتجاه RTL على كامل النافذة (بما فيها شريط الأزرار) حتى لو كانت لغة الجهاز غير عربية
        if (dialog.getWindow() != null) {
            dialog.getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        }
    }

    /** يفتح شاشة الاتصال بالرقم مباشرة (ACTION_DIAL لا يحتاج صلاحية اتصال). */
    private void dialSupport() {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse(AylaConfig.SUPPORT_TEL)));
        } catch (ActivityNotFoundException e) {
            toast("لا يوجد تطبيق للاتصال بهذا الرقم");
        }
    }

    // ---------------------------------------------------------------- الإشعارات

    /** طلب لطيف لصلاحية الإشعارات في أندرويد 13 فأعلى (مرة واحدة فقط). */
    private void askNotificationPermissionGently() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (Notifications.canPost(this)) {
            return;
        }
        if (!AylaConfig.isLoginNotifyEnabled(this)) {
            return;
        }
        if (prefs().getBoolean(AylaConfig.KEY_ASKED_NOTIFICATIONS, false)) {
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("إشعارات التطبيق")
                    .setMessage("يستخدم التطبيق الإشعارات لتنبيهك عند اتصالك بشبكة ظهر سند إذا لم تكن قد سجّلت الدخول بعد، ولتذكيرك بأذكار الصباح والمساء إن فعّلتها.\n\nيمكنك إيقافها في أي وقت من إعدادات التطبيق.")
                    .setPositiveButton("السماح", (dialog, which) -> {
                        prefs().edit().putBoolean(AylaConfig.KEY_ASKED_NOTIFICATIONS, true).apply();
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
                    })
                    .setNegativeButton("لاحقاً", (dialog, which) -> {
                        prefs().edit().putBoolean(AylaConfig.KEY_ASKED_NOTIFICATIONS, true).apply();
                        maybeShowBatteryHint();
                    })
                    .show();
        }, 1200L);
    }

    /** طلب الصلاحية عند تشغيل خيار الإشعار من القائمة بشكل صريح. */
    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
    }

    /** تلميح اختياري: إيقاف قيود البطارية لضمان ظهور الإشعار فوراً في الخلفية. */
    private void maybeShowBatteryHint() {
        if (prefs().getBoolean(AylaConfig.KEY_BATTERY_HINT_SHOWN, false)) {
            return;
        }
        prefs().edit().putBoolean(AylaConfig.KEY_BATTERY_HINT_SHOWN, true).apply();
        new AlertDialog.Builder(this)
                .setTitle("لضمان ظهور الإشعار فوراً")
                .setMessage("قد يؤخّر نظام أندرويد الإشعارات في الخلفية لتوفير البطارية.\n\nلتظهر إشعارات الدخول والأذكار فوراً، يمكنك السماح لهذا التطبيق بالعمل في الخلفية من إعدادات تحسين البطارية.")
                .setPositiveButton("فتح الإعدادات", (dialog, which) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Exception e) {
                        toast("الإعدادات ← البطارية ← تحسين البطارية ← Ayla Soft ← غير مقيّد");
                    }
                })
                .setNegativeButton("لاحقاً", null)
                .show();
    }

    // ---------------------------------------------------------------- التحديثات

    private void checkForUpdates(final boolean manual) {
        UpdateChecker.check(this, manual, new UpdateChecker.Callback() {
            @Override
            public void onUpdateAvailable(String versionName, String notes, String apkUrl) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                showUpdateDialog(versionName, notes, apkUrl);
            }

            @Override
            public void onNoUpdate(boolean wasManual, boolean newerWithoutLink) {
                if (wasManual) {
                    toast(newerWithoutLink
                            ? "يتوفر إصدار جديد لكن رابط التحميل غير جاهز بعد"
                            : "أنت على أحدث إصدار بالفعل");
                }
            }

            @Override
            public void onError(boolean wasManual) {
                if (wasManual) {
                    toast("تعذّر التحقق من التحديثات — تحقق من اتصالك بالإنترنت");
                }
            }
        });
    }

    private void showUpdateDialog(String versionName, String notes, String apkUrl) {
        if (isFinishing() || isDestroyed() || apkUrl == null || apkUrl.trim().isEmpty()) {
            return;
        }
        String title = "يتوفر إصدار جديد" + (versionName == null || versionName.isEmpty() ? "" : " " + versionName);
        String body = (notes == null || notes.isEmpty() ? "يتوفر تحديث جديد للتطبيق." : notes)
                + "\n\nهل تريد تحميل التحديث الآن؟";
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(body)
                .setPositiveButton("تحميل التحديث", (dialog, which) ->
                        startUpdateDownload(apkUrl.trim()))
                .setNegativeButton("لاحقاً", null)
                .show();
    }

    // ---------------------------------------------------------------- تثبيت التحديث

    /** هل يُسمح لهذا التطبيق بتثبيت حزم (أندرويد 8 فأعلى)؟ */
    private boolean canInstallPackages() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || getPackageManager().canRequestPackageInstalls();
    }

    /** توجيه المستخدم لشاشة السماح بالتثبيت من هذا المصدر (أندرويد 8 فأعلى). */
    private void requestInstallPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        try {
            startActivity(new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            toast("اسمح بتثبيت التطبيقات من هذا المصدر ثم ارجع لمتابعة التحديث");
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            } catch (Exception ignored) {
                // تجاهل
            }
            toast("فعّل «تثبيت تطبيقات غير معروفة» لهذا التطبيق ثم أعد المحاولة");
        }
    }

    /** يبدأ تنزيل ملف التحديث عبر DownloadManager (يتعامل مع تحويلات GitHub Releases). */
    private void startUpdateDownload(String apkUrl) {
        if (apkUrl == null || apkUrl.trim().isEmpty()) {
            return;
        }
        if (!canInstallPackages()) {
            prefs().edit().putString(AylaConfig.KEY_UPDATE_PENDING_URL, apkUrl.trim()).apply();
            requestInstallPermission();
            return;
        }
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) {
                toast("تعذّر بدء تنزيل التحديث");
                return;
            }
            try {
                File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (dir != null) {
                    File old = new File(dir, UPDATE_APK_NAME);
                    if (old.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        old.delete();
                    }
                }
            } catch (Exception ignored) {
                // تجاهل
            }
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(apkUrl.trim()));
            request.setMimeType("application/vnd.android.package-archive");
            request.setTitle("تحديث Ayla Soft");
            request.setDescription("جارٍ تنزيل التحديث…");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, UPDATE_APK_NAME);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(false);
            long id = dm.enqueue(request);
            prefs().edit()
                    .putLong(AylaConfig.KEY_UPDATE_DOWNLOAD_ID, id)
                    .remove(AylaConfig.KEY_UPDATE_PENDING_URL)
                    .apply();
            toast("جارٍ تنزيل التحديث…");
        } catch (Exception e) {
            toast("تعذّر بدء تنزيل التحديث — تحقق من اتصالك بالإنترنت");
        }
    }

    /** استلام إشعار اكتمال التنزيل (حتى لو أُعيد إنشاء الواجهة أثناء التنزيل). */
    private void registerDownloadReceiver() {
        if (downloadReceiver != null) {
            return;
        }
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
                    return;
                }
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id <= 0L) {
                    return;
                }
                long saved = prefs().getLong(AylaConfig.KEY_UPDATE_DOWNLOAD_ID, -1L);
                if (id == saved) {
                    checkDownloadStatus(id);
                }
            }
        };
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(downloadReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(downloadReceiver, filter);
            }
        } catch (Exception ignored) {
            downloadReceiver = null;
        }
    }

    /** يفحص حالة التنزيل: إن اكتمل يفتح مثبّت الحزم، وإن فشل يُخبر المستخدم. */
    private void checkDownloadStatus(long id) {
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) {
            return;
        }
        Cursor cursor = null;
        try {
            cursor = dm.query(new DownloadManager.Query().setFilterById(id));
            if (cursor == null || !cursor.moveToFirst()) {
                prefs().edit().remove(AylaConfig.KEY_UPDATE_DOWNLOAD_ID).apply();
                return;
            }
            int col = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            int status = col >= 0 ? cursor.getInt(col) : DownloadManager.STATUS_FAILED;
            if (status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING
                    || status == DownloadManager.STATUS_PAUSED) {
                return;
            }
            prefs().edit().remove(AylaConfig.KEY_UPDATE_DOWNLOAD_ID).apply();
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                Uri uri = dm.getUriForDownloadedFile(id);
                if (uri != null) {
                    installApkUri(uri);
                } else {
                    toast("اكتمل التنزيل لكن تعذّر فتح ملف التحديث");
                }
            } else {
                toast("تعذّر تنزيل التحديث — تحقق من اتصالك بالإنترنت ثم أعد المحاولة");
            }
        } catch (Exception e) {
            toast("تعذّر التحقق من ملف التحديث");
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                    // تجاهل
                }
            }
        }
    }

    /** يفتح مثبّت الحزم لملف APK؛ وإن لزم إذن التثبيت يوجّه المستخدم ثم يكمل تلقائياً عند العودة. */
    private void installApkUri(Uri uri) {
        if (uri == null) {
            return;
        }
        if (!canInstallPackages()) {
            prefs().edit().putString(AylaConfig.KEY_UPDATE_PENDING_APK, uri.toString()).apply();
            requestInstallPermission();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            toast("تعذّر فتح مثبّت الحزم على هذا الجهاز");
        }
    }

    /** استئناف خطوات التحديث المعلّقة بعد العودة من شاشة السماح بالتثبيت. */
    private void resumePendingUpdate() {
        String pendingUrl = prefs().getString(AylaConfig.KEY_UPDATE_PENDING_URL, "");
        if (pendingUrl != null && !pendingUrl.isEmpty() && canInstallPackages()) {
            prefs().edit().remove(AylaConfig.KEY_UPDATE_PENDING_URL).apply();
            startUpdateDownload(pendingUrl);
        }
        String pendingApk = prefs().getString(AylaConfig.KEY_UPDATE_PENDING_APK, "");
        if (pendingApk != null && !pendingApk.isEmpty() && canInstallPackages()) {
            prefs().edit().remove(AylaConfig.KEY_UPDATE_PENDING_APK).apply();
            installApkUri(Uri.parse(pendingApk));
        }
        long downloadId = prefs().getLong(AylaConfig.KEY_UPDATE_DOWNLOAD_ID, -1L);
        if (downloadId > 0L) {
            checkDownloadStatus(downloadId);
        }
    }

    // ---------------------------------------------------------------- دورة الحياة

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // فتح التطبيق من الإشعار: إن كنا على صفحة الانقطاع نُعيد تحميل الصفحة
        if (showingOffline) {
            loadPortal();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            if (fileCallback == null) {
                return;
            }
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null) {
                result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            }
            fileCallback.onReceiveValue(result);
            fileCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_CAMERA && pendingPermissionRequest != null) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pendingPermissionRequest.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            } else {
                pendingPermissionRequest.deny();
            }
            pendingPermissionRequest = null;
            return;
        }
        if (requestCode == REQ_NOTIFICATIONS) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                if (AylaConfig.isLoginNotifyEnabled(this)) {
                    LoginCheckJobService.schedulePeriodic(this);
                    LoginCheckJobService.scheduleNow(this);
                }
                toast("تم تفعيل الإشعارات");
                maybeShowBatteryHint();
            } else {
                toast("لن تظهر الإشعارات بدون صلاحية الإشعارات");
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
        // فحص آمن عند عودة التطبيق للواجهة (بعد تغيّر الواي فاي أو تسجيل الدخول من مكان آخر)
        if (AylaConfig.isLoginNotifyEnabled(this)) {
            LoginNotifier.checkAsync(this);
        }
        mainHandler.removeCallbacks(statusPollRunnable);
        mainHandler.postDelayed(statusPollRunnable, 2500L);
        if (!firstResume) {
            // عودة من إعدادات الواي فاي أثناء عرض شاشة الخطأ: إعادة المحاولة تلقائياً
            if (showingOffline && pageVerified && isOnWifi()) {
                loadPortal();
            }
            // استكمال أي خطوة تحديث معلّقة (إذن التثبيت/التنزيل)
            resumePendingUpdate();
        }
        firstResume = false;
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(statusPollRunnable);
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        cancelLoadTimeout();
        mainHandler.removeCallbacks(statusPollRunnable);
        if (downloadReceiver != null) {
            try {
                unregisterReceiver(downloadReceiver);
            } catch (Exception ignored) {
                // تجاهل
            }
            downloadReceiver = null;
        }
        if (networkCallback != null) {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                try {
                    cm.unregisterNetworkCallback(networkCallback);
                } catch (Exception ignored) {
                    // تجاهل
                }
            }
            networkCallback = null;
        }
        if (webView != null) {
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
