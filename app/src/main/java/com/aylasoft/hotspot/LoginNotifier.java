package com.aylasoft.hotspot;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.Locale;

/**
 * فحص الشبكة وإشعار المستخدم عند الاتصال بشبكة «ظهر سند» قبل تسجيل الدخول.
 *
 * كل الطلبات تُنفَّذ عبر شبكة الواي فاي نفسها (network.openConnection) وليس عبر
 * بيانات الهاتف، حتى لا تعطي نتائج خاطئة.
 *
 * الخطوات:
 *   1) مطابقة بوابة الراوتر (Gateway) مع مضيف عنوان الهوت سبوت المحفوظ.
 *   2) تأكيد هوية الشبكة بوجود النص "Ayla Soft" في صفحة الراوتر.
 *   3) طلب generate_204 مع تعطيل إعادة التوجيه؛ إن عاد 204 فالإنترنت يعمل.
 *      وتُستخدم NET_CAPABILITY_CAPTIVE_PORTAL كإشارة مساعدة عند تعذّر الطلب.
 *   4) إن تأكدت الهوية ولم يعد 204 → إشعار دخول (مع تهدئة 5 دقائق).
 */
final class LoginNotifier {

    private static final long COOLDOWN_MS = 5L * 60L * 1000L;
    private static final int TIMEOUT_MS = 3000;
    private static final String CHECK_204 = "http://connectivitycheck.gstatic.com/generate_204";

    private static boolean running = false;

    private LoginNotifier() {
    }

    /** نقطة الدخول: آمنة للنداء من الخلفية. */
    static void checkAndNotify(Context context) {
        Context app = context.getApplicationContext();
        if (!AylaConfig.isLoginNotifyEnabled(app)) {
            Notifications.cancelLogin(app);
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

    private static void run(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return;
        }

        Network wifi = findWifiNetwork(cm);
        if (wifi == null) {
            Notifications.cancelLogin(context);
            return;
        }
        NetworkCapabilities wifiCaps = cm.getNetworkCapabilities(wifi);
        boolean captivePortalHint = wifiCaps != null
                && wifiCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);

        // (أ) بوابة الراوتر يجب أن تطابق مضيف عنوان الهوت سبوت
        String host = AylaConfig.portalHost(context);
        LinkProperties linkProperties = cm.getLinkProperties(wifi);
        String gateway = defaultGateway(linkProperties, host);
        if (gateway == null || !gateway.equalsIgnoreCase(host)) {
            Notifications.cancelLogin(context);
            return;
        }

        // (ب) تأكيد هوية الشبكة: النص "Ayla Soft" في صفحة الراوتر (مع متابعة التحويلات)
        String base = "http://" + host;
        boolean identity = false;
        String[] pages = new String[]{
                base + "/",
                base + "/index.html",
                AylaConfig.portalUrl(context)
        };
        for (String page : pages) {
            String body = httpGetBody(wifi, page, true);
            if (body != null && containsAylaSoft(body)) {
                identity = true;
                break;
            }
        }
        if (!identity) {
            Notifications.cancelLogin(context);
            return;
        }

        // (ج) هل الإنترنت يعمل فعلاً؟ طلب 204 بدون متابعة إعادة التوجيه
        int status = httpStatus(wifi, CHECK_204, false);

        // (د) 204 = الإنترنت متصل → لا إشعار
        if (status == 204) {
            Notifications.cancelLogin(context);
            return;
        }

        // إشارة مساعدة: إن فشل طلب 204 (-1) لكن النظام يؤكد أن الشبكة VALIDATED وغير محصورة
        // (NET_CAPABILITY_CAPTIVE_PORTAL غير مفعّلة) فالإنترنت يعمل فعلاً والفشل عارض.
        if (status == -1 && wifiCaps != null
                && !captivePortalHint
                && wifiCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
            Notifications.cancelLogin(context);
            return;
        }

        // (هـ) نجحت الهوية ولم يعد 204 (غالباً 301/302 أو 200 أو فشل اتصال) → إشعار دخول
        long now = System.currentTimeMillis();
        long last = AylaConfig.prefs(context).getLong(AylaConfig.KEY_LAST_LOGIN_NOTIFY, 0L);
        if (now >= last && now - last < COOLDOWN_MS) {
            // منع تكرار الإشعار خلال 5 دقائق
            return;
        }
        AylaConfig.prefs(context).edit()
                .putLong(AylaConfig.KEY_LAST_LOGIN_NOTIFY, now)
                .apply();
        Notifications.showLogin(context);
    }

    private static boolean containsAylaSoft(String body) {
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("ayla soft") || lower.contains("aylasoft");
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

    /** عنوان البوابة من المسار الافتراضي، مع تفضيل نفس عائلة عنوان المضيف (IPv4/IPv6). */
    private static String defaultGateway(LinkProperties lp, String host) {
        if (lp == null) {
            return null;
        }
        boolean wantIpv6 = host != null && host.contains(":");
        String fallback = null;
        try {
            for (RouteInfo route : lp.getRoutes()) {
                if (!route.isDefaultRoute()) {
                    continue;
                }
                InetAddress address = route.getGateway();
                if (address == null) {
                    continue;
                }
                boolean isIpv6 = address.getAddress() != null && address.getAddress().length == 16;
                if (isIpv6 == wantIpv6) {
                    return address.getHostAddress();
                }
                if (fallback == null) {
                    fallback = address.getHostAddress();
                }
            }
        } catch (Exception ignored) {
            // تجاهل
        }
        return fallback;
    }

    private static HttpURLConnection open(Network network, String url, boolean followRedirects) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) network.openConnection(new URL(url));
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setInstanceFollowRedirects(followRedirects);
        connection.setUseCaches(false);
        connection.setRequestMethod("GET");
        connection.setRequestProperty("Cache-Control", "no-cache");
        return connection;
    }

    private static String httpGetBody(Network network, String url, boolean followRedirects) {
        HttpURLConnection connection = null;
        InputStream input = null;
        try {
            connection = open(network, url, followRedirects);
            int code = connection.getResponseCode();
            input = (code >= 200 && code < 400) ? connection.getInputStream() : connection.getErrorStream();
            if (input == null) {
                return null;
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            int total = 0;
            while ((read = input.read(buffer)) != -1 && total < 128 * 1024) {
                output.write(buffer, 0, read);
                total += read;
            }
            return output.toString("UTF-8");
        } catch (Exception ignored) {
            return null;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Exception ignored) {
                    // تجاهل
                }
            }
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static int httpStatus(Network network, String url, boolean followRedirects) {
        HttpURLConnection connection = null;
        try {
            connection = open(network, url, followRedirects);
            return connection.getResponseCode();
        } catch (Exception ignored) {
            return -1;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
