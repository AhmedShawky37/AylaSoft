package com.aylasoft.hotspot;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * فحص الشبكة وإشعار المستخدم عند الاتصال بشبكة «ظهر سند» (آيلا سوفت) قبل تسجيل الدخول.
 *
 * المنطق الجديد (1.4):
 *   - لا اعتماد إطلاقاً على اسم الشبكة (SSID) أو بوابة الراوتر أو فحص 204.
 *   - عند اتصال أي واي فاي يُنفَّذ طلب HTTP GET خفيف مباشرة على عنوان الهوت سبوت المحفوظ
 *     (http://192.168.0.1 افتراضياً) عبر network.openConnection على شبكة الواي فاي نفسها،
 *     مع متابعة تحويلات HTTP والجافاسكريبت (login.html -> index.html) ومهلة 3.5 ثانية.
 *   - تأكيد هوية الشبكة (ayla / آيلا / ظهر سند / zahr) أولاً؛ فإن لم تكن الشبكة لآيلا سوفت
 *     فلا إشعار وتُلغى أي حالة سابقة.
 *   - ثم تحديد الحالة من نفس الصفحة/نقطة النهاية: صفحة حالة (مسجّل دخول) => لا إشعار،
 *     صفحة دخول => إشعار دخول واحد فقط لكل اتصال واي فاي حتى ينفصل أو تتغير الحالة.
 */
final class LoginNotifier {

    private static boolean running = false;

    private LoginNotifier() {
    }

    /** نقطة الدخول: آمنة للنداء من الخلفية (JobService / NetworkMonitor). */
    static void checkAndNotify(Context context) {
        Context app = context.getApplicationContext();
        if (!AylaConfig.isLoginNotifyEnabled(app)) {
            clearStateAndCancel(app);
            return;
        }
        if (!Notifications.canPost(app)) {
            // بلا صلاحية إشعارات (أندرويد 13+) لا يمكن التنبيه
            return;
        }
        synchronized (LoginNotifier.class) {
            if (running) {
                return;
            }
            running = true;
        }
        try {
            run(app);
        } catch (Exception ignored) {
            // أي خطأ يُتجاهل بصمت
        } finally {
            synchronized (LoginNotifier.class) {
                running = false;
            }
        }
    }

    /** فحص غير معطِّل للواجهة (يُستدعى عند عودة التطبيق للواجهة مثلاً). */
    static void checkAsync(Context context) {
        final Context app = context.getApplicationContext();
        if (!AylaConfig.isLoginNotifyEnabled(app) || !Notifications.canPost(app)) {
            return;
        }
        Thread worker = new Thread(() -> checkAndNotify(app), "ayla-login-probe");
        worker.setDaemon(true);
        worker.start();
    }

    private static void run(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            clearStateAndCancel(context);
            return;
        }

        Network wifi = findWifiNetwork(cm);
        if (wifi == null) {
            // لا يوجد واي فاي متصل (4G فقط مثلاً) => لا إشعار
            clearStateAndCancel(context);
            return;
        }

        PortalProbe.Result result = PortalProbe.probe(context, wifi, AylaConfig.portalUrl(context));
        SharedPreferences prefs = AylaConfig.prefs(context);

        if (!result.reachable || !result.isAyla) {
            // الشبكة ليست شبكة آيلا سوفت أو الراوتر غير مستجيب: لا إشعار ونصفّر الحالة
            clearStateAndCancel(context);
            return;
        }

        if (result.isStatus) {
            // صفحة حالة/مسجّل دخول => لا إشعار ونلغي الظاهر إن وُجد
            clearStateAndCancel(context);
            return;
        }

        if (!result.isLogin) {
            // لم نتمكن من الجزم بأنها صفحة دخول => الأفضل عدم الإزعاج
            clearStateAndCancel(context);
            return;
        }

        // صفحة دخول لشبكة آيلا سوفت: إشعار واحد فقط لنفس الاتصال
        String key = networkKey(wifi);
        boolean active = prefs.getBoolean(AylaConfig.KEY_LOGIN_ALERT_ACTIVE, false);
        String alertNetwork = prefs.getString(AylaConfig.KEY_LOGIN_ALERT_NETWORK, "");
        if (active && key != null && key.equals(alertNetwork)) {
            // سبق التنبيه لنفس الاتصال ولم تتغير الحالة => لا تكرار
            return;
        }

        long now = System.currentTimeMillis();
        prefs.edit()
                .putBoolean(AylaConfig.KEY_LOGIN_ALERT_ACTIVE, true)
                .putString(AylaConfig.KEY_LOGIN_ALERT_NETWORK, key == null ? "" : key)
                .putLong(AylaConfig.KEY_LAST_LOGIN_NOTIFY, now)
                .apply();
        Notifications.showLogin(context);
    }

    /** يُستدعى عند تحميل صفحة الحالة في WebView: يلغي إشعار الدخول ويصفّر حالة الاتصال. */
    static void markLoggedIn(Context context) {
        clearStateAndCancel(context.getApplicationContext());
    }

    /** يُستدعى من مراقب الشبكة عند انفصال الواي فاي. */
    static void onWifiLost(Context context, Network network) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = AylaConfig.prefs(app);
        String key = networkKey(network);
        boolean active = prefs.getBoolean(AylaConfig.KEY_LOGIN_ALERT_ACTIVE, false);
        String alertNetwork = prefs.getString(AylaConfig.KEY_LOGIN_ALERT_NETWORK, "");
        if (active && (key == null || key.equals(alertNetwork))) {
            clearStateAndCancel(app);
        }
    }

    private static void clearStateAndCancel(Context context) {
        AylaConfig.prefs(context).edit()
                .putBoolean(AylaConfig.KEY_LOGIN_ALERT_ACTIVE, false)
                .remove(AylaConfig.KEY_LOGIN_ALERT_NETWORK)
                .apply();
        Notifications.cancelLogin(context);
    }

    private static String networkKey(Network network) {
        if (network == null) {
            return null;
        }
        try {
            return String.valueOf(network.getNetworkHandle());
        } catch (Exception ignored) {
            return String.valueOf(network.hashCode());
        }
    }

    /** يعيد شبكة الواي فاي النشطة، أو أول شبكة واي فاي متصلة إن كانت البيانات هي النشطة. */
    private static Network findWifiNetwork(ConnectivityManager cm) {
        Network active = cm.getActiveNetwork();
        if (isWifi(cm, active)) {
            return active;
        }
        try {
            Network[] all = cm.getAllNetworks();
            if (all != null) {
                for (Network network : all) {
                    if (isWifi(cm, network)) {
                        return network;
                    }
                }
            }
        } catch (Exception ignored) {
            // تجاهل
        }
        return null;
    }

    private static boolean isWifi(ConnectivityManager cm, Network network) {
        if (network == null) {
            return false;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }
}
