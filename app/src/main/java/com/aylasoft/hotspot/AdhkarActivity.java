package com.aylasoft.hotspot;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.MenuItem;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

/**
 * صفحة «أذكار الصباح والمساء» — صفحة محلية 100% (assets/adhkar.html)
 * مع جسر JS بسيط للاهتزاز وتذكير يومي اختياري عبر AlarmManager.
 */
public class AdhkarActivity extends Activity {

    private static final int REQ_NOTIFICATIONS = 4101;
    private static final String ADHKAR_PAGE = "file:///android_asset/adhkar.html";

    private WebView webView;
    /** التبويب المطلوب فتحه من الإشعار (يُطبَّق عند اكتمال تحميل الصفحة كاحتياط إضافي). */
    private String pendingTab;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_adhkar);

        if (getActionBar() != null) {
            getActionBar().setTitle("أذكار الصباح والمساء");
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }

        Notifications.createChannels(this);

        pendingTab = tabFromIntent(getIntent());

        webView = (WebView) findViewById(R.id.adhkar_web);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setTextZoom(100);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        webView.setBackgroundColor(0xFF15213B);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                applyPendingTab();
            }
        });
        webView.addJavascriptInterface(new Bridge(), "AylaAdhkar");
        String url = ADHKAR_PAGE;
        if (Notifications.TAB_EVENING.equals(pendingTab)) {
            url = ADHKAR_PAGE + "?tab=evening";
        }
        webView.loadUrl(url);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String tab = tabFromIntent(intent);
        if (tab == null || webView == null) {
            return;
        }
        pendingTab = tab;
        // إن كانت الصفحة جاهزة نبدّل التبويب فوراً؛ وإن كانت تُحمَّل يُطبَّق عند onPageFinished
        webView.evaluateJavascript(openTabScript(tab), null);
    }

    /** يستخرج التبويب (morning/evening) من نية الإشعار، أو null إن لم تُحدَّد. */
    private static String tabFromIntent(Intent intent) {
        if (intent == null) {
            return null;
        }
        String tab = intent.getStringExtra(Notifications.EXTRA_ADHKAR_TAB);
        if (Notifications.TAB_EVENING.equals(tab)) {
            return Notifications.TAB_EVENING;
        }
        if (Notifications.TAB_MORNING.equals(tab)) {
            return Notifications.TAB_MORNING;
        }
        if (Notifications.ACTION_ADHKAR_EVENING.equals(intent.getAction())) {
            return Notifications.TAB_EVENING;
        }
        if (Notifications.ACTION_ADHKAR_MORNING.equals(intent.getAction())) {
            return Notifications.TAB_MORNING;
        }
        return null;
    }

    private static String openTabScript(String tab) {
        return "window.AylaAdhkarOpenTab && window.AylaAdhkarOpenTab('" + tab + "');";
    }

    /** دالة JS احتياطية عند اكتمال تحميل الصفحة لضمان فتح التبويب المطلوب وأعلى الصفحة. */
    private void applyPendingTab() {
        if (pendingTab == null || webView == null) {
            return;
        }
        final String tab = pendingTab;
        pendingTab = null;
        webView.evaluateJavascript(openTabScript(tab), null);
    }

    /** الجسر بين صفحة الأذكار المحلية وأندرويد (يجب أن يكون public حتى يعمل استدعاء JS عبر الانعكاس). */
    public class Bridge {

        @JavascriptInterface
        public boolean isReminderEnabled() {
            return AdhkarReminder.isEnabled(AdhkarActivity.this);
        }

        @JavascriptInterface
        public boolean setReminder(boolean enabled) {
            AdhkarReminder.setEnabled(AdhkarActivity.this, enabled);
            if (enabled) {
                runOnUiThread(() -> ensureNotificationPermission());
            }
            return enabled;
        }

        @JavascriptInterface
        public void vibrate(int milliseconds) {
            try {
                Vibrator vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (vibrator == null || !vibrator.hasVibrator()) {
                    return;
                }
                int duration = Math.max(1, Math.min(milliseconds, 60));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    //noinspection deprecation
                    vibrator.vibrate(duration);
                }
            } catch (Exception ignored) {
                // الاهتزاز اختياري
            }
        }
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_NOTIFICATIONS) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this,
                    granted ? "تم تفعيل تذكير الأذكار" : "فعّل صلاحية الإشعارات ليظهر التذكير",
                    Toast.LENGTH_LONG).show();
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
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
    protected void onDestroy() {
        if (webView != null) {
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
