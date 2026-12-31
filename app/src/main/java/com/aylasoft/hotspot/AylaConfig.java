package com.aylasoft.hotspot;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

/**
 * ثوابت ومسارات مشتركة بين شاشات التطبيق.
 * كل القيم الحسّاسة (مثل رابط ملف الإصدار) في مكان واحد يسهل تعديله.
 */
final class AylaConfig {

    private AylaConfig() {
    }

    // ——— SharedPreferences ———
    static final String PREFS = "ayla_prefs";
    static final String KEY_PORTAL_URL = "portal_url";
    static final String KEY_NOTIFY_LOGIN = "notify_login";
    static final String KEY_LAST_LOGIN_NOTIFY = "last_login_notify";
    static final String KEY_UPDATE_LAST_CHECK = "update_last_check";
    static final String KEY_ASKED_NOTIFICATIONS = "asked_notifications";
    static final String KEY_BATTERY_HINT_SHOWN = "battery_hint_shown";
    static final String KEY_ADHKAR_REMINDER = "adhkar_reminder";
    // حالة إشعار الدخول لكل اتصال واي فاي (لمنع تكراره حتى ينفصل الاتصال أو تتغير الحالة)
    static final String KEY_LOGIN_ALERT_ACTIVE = "login_alert_active";
    static final String KEY_LOGIN_ALERT_NETWORK = "login_alert_network";
    // حالة تحديث التطبيق داخل التطبيق (انتظار إذن التثبيت/اكتمال التنزيل)
    static final String KEY_UPDATE_PENDING_URL = "update_pending_url";
    static final String KEY_UPDATE_PENDING_APK = "update_pending_apk";
    static final String KEY_UPDATE_DOWNLOAD_ID = "update_download_id";

    // ——— الشبكة والدعم ———
    /** صفحة الدخول الافتراضية على الراوتر. */
    static final String DEFAULT_PORTAL = "http://192.168.0.1/login";
    static final String SUPPORT_PHONE = "01022434447";
    static final String SUPPORT_TEL = "tel:" + SUPPORT_PHONE;
    static final String WHATSAPP_URL = "https://wa.me/+201022434447";

    /**
     * رابط ملف version.json على GitHub (raw).
     * عدّله هنا فقط إن تغيّر اسم المستخدم أو المستودع أو الفرع.
     * الصيغة: https://raw.githubusercontent.com/<USER>/<REPO>/<BRANCH>/version.json
     */
    static final String VERSION_JSON_URL =
            "https://raw.githubusercontent.com/AhmedShawky37/AylaSoft/main/version.json";

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** عنوان صفحة الهوت سبوت المحفوظ أو الافتراضي. */
    static String portalUrl(Context context) {
        String saved = prefs(context).getString(KEY_PORTAL_URL, "");
        return (saved == null || saved.trim().isEmpty()) ? DEFAULT_PORTAL : saved.trim();
    }

    /** المضيف (Host) المستخرج من عنوان الهوت سبوت — يُقارن ببوابة الراوتر. */
    static String portalHost(Context context) {
        String host = Uri.parse(portalUrl(context)).getHost();
        if (host == null || host.isEmpty()) {
            host = "192.168.0.1";
        }
        return host;
    }

    /** إشعار الدخول التلقائي مفعّل افتراضياً. */
    static boolean isLoginNotifyEnabled(Context context) {
        return prefs(context).getBoolean(KEY_NOTIFY_LOGIN, true);
    }
}
