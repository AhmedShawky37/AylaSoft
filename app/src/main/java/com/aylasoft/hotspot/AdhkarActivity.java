package com.aylasoft.hotspot;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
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

    private WebView webView;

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
        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(new Bridge(), "AylaAdhkar");
        webView.loadUrl("file:///android_asset/adhkar.html");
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
