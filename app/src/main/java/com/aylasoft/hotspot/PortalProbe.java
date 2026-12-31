package com.aylasoft.hotspot;

import android.content.Context;
import android.net.Network;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * فحص خفيف ومباشر لصفحة الهوت سبوت عبر شبكة الواي فاي نفسها (network.openConnection)
 * دون أي اعتماد على اسم الشبكة (SSID) أو صلاحية الموقع.
 *
 * يتبع تحويلات HTTP (وإعادة التوجيه بالجافاسكريبت في login.html -> index.html)،
 * ثم يحدد: هل الصفحة تخص شبكة آيلا سوفت/ظهر سند؟ وهل هي صفحة حالة (مسجّل دخول)
 * أم صفحة تسجيل دخول (غير مسجّل)؟
 */
final class PortalProbe {

    /** مهلة قصيرة للاتصال والقراءة (3.5 ثانية). */
    static final int TIMEOUT_MS = 3500;
    private static final int MAX_BODY = 192 * 1024;
    private static final int MAX_REDIRECTS = 8;

    private static final String[] IDENTITY_MARKERS = {
            "ayla", "aylasoft", "aylaautocard", "آيلا", "ايلا", "ظهر سند", "شبكة ظهر", "zahr"
    };
    private static final String[] LOGIN_MARKERS = {
            "name=\"username\"", "name='username'", "login-submit", "login-form",
            "dologin", "تسجيل الدخول", "رقم الكارت"
    };
    private static final String[] STATUS_MARKERS = {
            "/status", "logout", "تسجيل الخروج", "session-time-left", "remain-bytes",
            "الوقت المتبقي", "التحميل المتبقي", "المتبقي"
    };

    private static final Pattern LOGGED_IN_PATTERN =
            Pattern.compile("\"logged_in\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern JS_REDIRECT_PATTERN =
            Pattern.compile("(?i)location(?:\\.href)?\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern META_REFRESH_PATTERN =
            Pattern.compile("(?i)http-equiv\\s*=\\s*[\"']?refresh[\"']?[^>]*url\\s*=\\s*([^\"'\\s>]+)");

    private PortalProbe() {
    }

    static final class Result {
        boolean reachable;
        boolean isAyla;
        boolean isStatus;
        boolean isLogin;
        int httpCode;
        String finalUrl = "";
    }

    private static final class Fetch {
        int code;
        String body;
        String finalUrl;
    }

    /** يفحص عنوان الهوت سبوت المحفوظ عبر شبكة الواي فاي المحددة. */
    static Result probe(Context context, Network wifi, String portalUrl) {
        Result result = new Result();
        if (wifi == null || portalUrl == null || portalUrl.trim().isEmpty()) {
            return result;
        }
        String start = portalUrl.trim();

        Fetch first = fetch(wifi, start, true);
        if (first == null) {
            return result;
        }
        result.reachable = true;
        result.httpCode = first.code;
        result.finalUrl = first.finalUrl;
        String body = first.body == null ? "" : first.body;
        String finalUrl = first.finalUrl;

        // login.html يوجّه بالجافاسكريبت إلى index.html — نتبعه مرة واحدة إن لم نجد علامات الهوية
        if (!hasAylaIdentity(body)) {
            String target = findRedirectTarget(body, finalUrl);
            if (target != null && !target.equals(finalUrl)) {
                Fetch second = fetch(wifi, target, true);
                if (second != null) {
                    body = second.body == null ? "" : second.body;
                    finalUrl = second.finalUrl;
                    result.httpCode = second.code;
                    result.finalUrl = finalUrl;
                }
            }
        }

        result.isAyla = hasAylaIdentity(body);
        if (!result.isAyla) {
            return result;
        }

        // الحالة الموثوقة من نفس نقطة النهاية التي تستخدمها صفحة الراوتر (JSON logged_in)
        String base = originOf(finalUrl);
        Boolean loggedIn = queryLoggedIn(wifi, base);
        if (loggedIn != null) {
            result.isStatus = loggedIn;
            result.isLogin = !loggedIn;
            return result;
        }

        // احتياط: تحليل الرابط + محتوى HTML
        String lowerBody = body.toLowerCase(Locale.ROOT);
        String lowerUrl = finalUrl.toLowerCase(Locale.ROOT);
        boolean statusByUrl = lowerUrl.contains("/status");
        boolean statusMarkers = containsAny(lowerBody, STATUS_MARKERS);
        boolean loginMarkers = containsAny(lowerBody, LOGIN_MARKERS)
                || lowerUrl.contains("/login");

        if (statusByUrl) {
            result.isStatus = true;
        } else if (loginMarkers) {
            // صفحة index تجمع نموذج الدخول ولوحة الحالة المخفية؛ وجود نموذج الدخول يعني غير مسجّل
            result.isLogin = true;
        } else if (statusMarkers) {
            result.isStatus = true;
        }
        return result;
    }

    /** يُستخدم للتحقق فقط: هل الصفحة الحالية تخص شبكة آيلا سوفت؟ */
    static boolean hasAylaIdentity(String html) {
        if (html == null || html.isEmpty()) {
            return false;
        }
        String lower = html.toLowerCase(Locale.ROOT);
        for (String marker : IDENTITY_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsAny(String lowerText, String[] markers) {
        for (String marker : markers) {
            if (lowerText.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static Boolean queryLoggedIn(Network wifi, String base) {
        if (base == null || base.isEmpty()) {
            return null;
        }
        String[] endpoints = {
                base + "/login?var=callBack",
                base + "/status?var=callBack"
        };
        for (String endpoint : endpoints) {
            Fetch response = fetch(wifi, endpoint, true);
            if (response == null || response.code != 200 || response.body == null) {
                continue;
            }
            Boolean parsed = parseLoggedIn(response.body);
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    private static Boolean parseLoggedIn(String body) {
        String trimmed = body.trim();
        if (!trimmed.startsWith("{")) {
            return null;
        }
        Matcher matcher = LOGGED_IN_PATTERN.matcher(trimmed);
        if (!matcher.find()) {
            return null;
        }
        String value = matcher.group(1) == null ? "" : matcher.group(1).trim().toLowerCase(Locale.ROOT);
        if (value.equals("1") || value.equals("true") || value.equals("yes")) {
            return Boolean.TRUE;
        }
        if (value.isEmpty() || value.equals("0") || value.equals("false") || value.equals("no")) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static String findRedirectTarget(String body, String currentUrl) {
        if (body == null || body.isEmpty() || body.length() > 4000) {
            return null;
        }
        String target = null;
        Matcher js = JS_REDIRECT_PATTERN.matcher(body);
        if (js.find()) {
            target = js.group(1);
        } else {
            Matcher meta = META_REFRESH_PATTERN.matcher(body);
            if (meta.find()) {
                target = meta.group(1);
            }
        }
        if (target == null) {
            return null;
        }
        target = target.trim();
        if (target.isEmpty() || target.startsWith("javascript:") || target.startsWith("data:")) {
            return null;
        }
        try {
            URL current = new URL(currentUrl);
            URL next = new URL(current, target);
            if (next.getHost() == null || !next.getHost().equalsIgnoreCase(current.getHost())) {
                return null;
            }
            String nextString = next.toString();
            if (nextString.equals(currentUrl)) {
                return null;
            }
            return nextString;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String originOf(String url) {
        try {
            URL parsed = new URL(url);
            String protocol = parsed.getProtocol();
            String host = parsed.getHost();
            int port = parsed.getPort();
            if (host == null || host.isEmpty()) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            sb.append(protocol).append("://").append(host);
            if (port > 0) {
                sb.append(":").append(port);
            }
            return sb.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    /** GET عبر شبكة الواي فاي مع متابعة تحويلات HTTP يدوياً (يشمل تغيّر البروتوكول). */
    private static Fetch fetch(Network network, String url, boolean followRedirects) {
        if (network == null || url == null) {
            return null;
        }
        String current = url;
        for (int redirects = 0; redirects <= MAX_REDIRECTS && current != null; redirects++) {
            HttpURLConnection connection = null;
            InputStream input = null;
            try {
                connection = (HttpURLConnection) network.openConnection(new URL(current));
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Cache-Control", "no-cache");
                connection.setRequestProperty("Accept", "text/html,application/json,*/*");
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 AylaSoft/" + BuildConfig.VERSION_NAME);

                int code = connection.getResponseCode();
                if (followRedirects && isRedirect(code)) {
                    String location = connection.getHeaderField("Location");
                    if (location != null && !location.trim().isEmpty()) {
                        try {
                            current = new URL(new URL(current), location.trim()).toString();
                        } catch (Exception badLocation) {
                            return null;
                        }
                        continue;
                    }
                }

                Fetch result = new Fetch();
                result.code = code;
                result.finalUrl = current;
                input = (code >= 200 && code < 400)
                        ? connection.getInputStream()
                        : connection.getErrorStream();
                result.body = input == null ? "" : readAll(input);
                return result;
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
        return null;
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static String readAll(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        int total = 0;
        while ((read = input.read(buffer)) != -1 && total < MAX_BODY) {
            output.write(buffer, 0, read);
            total += read;
        }
        return output.toString("UTF-8");
    }
}
