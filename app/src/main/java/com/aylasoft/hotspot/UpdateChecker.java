package com.aylasoft.hotspot;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * فحص وجود إصدار أحدث عبر ملف version.json في جذر المستودع.
 * - تلقائياً: مرة واحدة كل 24 ساعة، وبصمت تام عند أي خطأ.
 * - يدوياً: من القائمة (⋮) ← «التحقق من التحديثات».
 * لا يُفحص إلا عند تأكيد توفر الإنترنت الفعلي (طلب 204).
 */
final class UpdateChecker {

    interface Callback {
        void onUpdateAvailable(String versionName, String notes, String apkUrl);

        void onNoUpdate(boolean manual, boolean newerWithoutLink);

        void onError(boolean manual);
    }

    private static final long CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final String CHECK_204 = "http://connectivitycheck.gstatic.com/generate_204";

    private UpdateChecker() {
    }

    static void check(final Context context, final boolean manual, final Callback callback) {
        final Context app = context.getApplicationContext();
        final SharedPreferences prefs = AylaConfig.prefs(app);
        final long now = System.currentTimeMillis();

        if (!manual) {
            long last = prefs.getLong(AylaConfig.KEY_UPDATE_LAST_CHECK, 0L);
            if (now >= last && now - last < CHECK_INTERVAL_MS) {
                return;
            }
        }

        Thread thread = new Thread(() -> {
            try {
                // لا نفحص إلا عند توفر إنترنت فعلي
                if (!hasRealInternet(app)) {
                    if (manual) {
                        post(() -> callback.onError(true));
                    }
                    return;
                }

                prefs.edit().putLong(AylaConfig.KEY_UPDATE_LAST_CHECK, now).apply();

                String json = fetchText(AylaConfig.VERSION_JSON_URL);
                if (json == null) {
                    if (manual) {
                        post(() -> callback.onError(true));
                    }
                    return;
                }

                JSONObject object = new JSONObject(json);
                int remoteCode = object.optInt("versionCode", 0);
                String remoteName = object.optString("versionName", "").trim();
                String apkUrl = object.optString("apkUrl", "").trim();
                String notes = object.optString("notes", "").trim();

                if (remoteCode > BuildConfig.VERSION_CODE) {
                    if (!apkUrl.isEmpty()) {
                        post(() -> callback.onUpdateAvailable(remoteName, notes, apkUrl));
                    } else if (manual) {
                        // يوجد إصدار أحدث لكن رابط التحميل لم يُملأ بعد في version.json
                        post(() -> callback.onNoUpdate(true, true));
                    }
                } else if (manual) {
                    post(() -> callback.onNoUpdate(true, false));
                }
            } catch (Exception e) {
                // تُتجاهل الأخطاء بصمت في الفحص التلقائي
                if (manual) {
                    post(() -> callback.onError(true));
                }
            }
        }, "ayla-update-check");
        thread.setDaemon(true);
        thread.start();
    }

    private static void post(Runnable runnable) {
        new Handler(Looper.getMainLooper()).post(runnable);
    }

    /** تأكيد إنترنت فعلي: إمكانية INTERNET + طلب 204 فعلي (أو VALIDATED). */
    private static boolean hasRealInternet(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        Network network = cm.getActiveNetwork();
        if (network == null) {
            return false;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return false;
        }
        if (status204(network) == 204) {
            return true;
        }
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private static int status204(Network network) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) network.openConnection(new URL(CHECK_204));
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(3000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            return connection.getResponseCode();
        } catch (Exception ignored) {
            return -1;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String fetchText(String address) {
        HttpURLConnection connection = null;
        InputStream input = null;
        try {
            // كسر الكاش بمعامل زمني بسيط
            String separator = address.contains("?") ? "&" : "?";
            URL url = new URL(address + separator + "_=" + System.currentTimeMillis());
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Cache-Control", "no-cache");
            if (connection.getResponseCode() != 200) {
                return null;
            }
            input = connection.getInputStream();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            int total = 0;
            while ((read = input.read(buffer)) != -1 && total < 64 * 1024) {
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
}
