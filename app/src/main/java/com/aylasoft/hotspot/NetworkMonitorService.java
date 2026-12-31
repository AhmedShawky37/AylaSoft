package com.aylasoft.hotspot;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.IBinder;

/**
 * خدمة خفيفة بلا واجهة تراقب اتصال الواي فاي عبر NetworkCallback
 * وتُطلق فحصاً فورياً (عبر JobScheduler) عند تغيّر الشبكة.
 * الجدولة الدورية نفسها يضمنها LoginCheckJobService.
 */
public class NetworkMonitorService extends Service {

    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback callback;

    @Override
    public void onCreate() {
        super.onCreate();
        if (!AylaConfig.isLoginNotifyEnabled(this)) {
            stopSelf();
            return;
        }
        cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        registerCallback();
    }

    private void registerCallback() {
        if (cm == null || callback != null) {
            return;
        }
        callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                scheduleCheck();
            }

            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    scheduleCheck();
                }
            }

            @Override
            public void onLost(Network network) {
                // انفصال الواي فاي: نصفّر حالة الإشعار حتى يُنبَّه مجدداً عند الاتصال القادم
                try {
                    LoginNotifier.onWifiLost(getApplicationContext(), network);
                } catch (Exception ignored) {
                    // تجاهل
                }
            }
        };
        try {
            // NetworkRequest متاح من API 21 (أوسع توافقاً من registerDefaultNetworkCallback API 24)
            NetworkRequest request = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            cm.registerNetworkCallback(request, callback);
        } catch (Exception ignored) {
            callback = null;
        }
    }

    private void scheduleCheck() {
        if (AylaConfig.isLoginNotifyEnabled(this)) {
            LoginCheckJobService.scheduleNow(this);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!AylaConfig.isLoginNotifyEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (cm == null) {
            cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        }
        registerCallback();
        // فحص فوري عند بدء الخدمة (إن كنا متصلين حالياً)
        scheduleCheck();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (callback != null && cm != null) {
            try {
                cm.unregisterNetworkCallback(callback);
            } catch (Exception ignored) {
                // تجاهل
            }
            callback = null;
        }
        super.onDestroy();
    }
}
