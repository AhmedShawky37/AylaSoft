package com.aylasoft.hotspot;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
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

    private static final String PREFS = "ayla_prefs";
    private static final String KEY_URL = "portal_url";

    /** صفحة الدخول على الراوتر — تُغيّر من القائمة عند الحاجة. */
    private static final String DEFAULT_PORTAL = "http://192.168.0.1/login";

    private static final String OFFLINE_PAGE = "file:///android_asset/offline.html";

    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_CAMERA = 2001;

    private WebView webView;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingPermissionRequest;

    private boolean showingOffline = false;
    private long lastAutoRetry = 0L;
    private ConnectivityManager.NetworkCallback networkCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = (WebView) findViewById(R.id.webview);
        progress = (ProgressBar) findViewById(R.id.progress);

        configureWebView();
        registerNetworkWatcher();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            loadPortal();
        }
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
        showingOffline = false;
        webView.loadUrl(portalUrl());
    }

    /** صفحة محلية تُعرض عند تعذّر الوصول إلى الراوتر. */
    private void showOfflinePage() {
        showingOffline = true;
        String url = OFFLINE_PAGE
                + "?portal=" + Uri.encode(portalUrl())
                + "&wifi=" + (isOnWifi() ? "1" : "0");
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
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " AylaSoft/1.0");

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new Client());
        webView.setWebChromeClient(new Chrome());
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                downloadFile(url, userAgent, contentDisposition, mimeType));
    }

    /**
     * يحقن status_fix.js في صفحة الهوت سبوت لتعويض خلل القالب:
     * الخانات (رقم الكرت / المتبقي / الوقت / الاستهلاك) لا تُملأ لأن
     * /status?var=callBack يرد HTML بدل JSON.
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
            progress.setVisibility(View.VISIBLE);
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                showingOffline = false;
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
                injectStatusFix();
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) {
                showOfflinePage();
            }
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            showOfflinePage();
        }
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
            default:
                openExternally(uri);
                return true;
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return;
        }
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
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
        };
        try {
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (Exception ignored) {
            networkCallback = null;
        }
    }

    // ---------------------------------------------------------------- القائمة

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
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
        if (id == R.id.action_about) {
            showAboutDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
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
                    webView.loadUrl(url);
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

    private void showAboutDialog() {
        String version = "";
        try {
            version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0)
                    .versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // تجاهل
        }
        String message = "شبكة ظهر سند اللاسلكية\n"
                + "Ayla Soft\n\n"
                + "الإصدار: " + version + "\n\n"
                + "للدعم والاشتراك:\n"
                + "01022434447\n\n"
                + "للدخول: اتصل بشبكة الواي فاي ثم أدخل رقم الكارت.";
        new AlertDialog.Builder(this)
                .setTitle("حول التطبيق")
                .setMessage(message)
                .setPositiveButton("حسناً", null)
                .show();
    }

    // ---------------------------------------------------------------- دورة الحياة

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
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    protected void onDestroy() {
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
