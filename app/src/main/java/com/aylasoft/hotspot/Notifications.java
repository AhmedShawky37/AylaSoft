package com.aylasoft.hotspot;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** إنشاء القنوات وإظهار/إلغاء الإشعارات (إطار النظام فقط، بلا مكتبات إضافية). */
final class Notifications {

    static final String CHANNEL_LOGIN = "ayla_login";
    static final String CHANNEL_ADHKAR = "ayla_adhkar";
    static final int ID_LOGIN = 5001;
    static final int ID_ADHKAR = 5002;

    // إشعارات الأذكار: إجراء وطلب مستقلان لكل من الصباح والمساء حتى لا يلتبس أحدهما بالآخر
    static final String ACTION_ADHKAR_MORNING = "com.aylasoft.hotspot.action.ADHKAR_MORNING";
    static final String ACTION_ADHKAR_EVENING = "com.aylasoft.hotspot.action.ADHKAR_EVENING";
    static final String EXTRA_ADHKAR_TAB = "adhkar_tab";
    static final String TAB_MORNING = "morning";
    static final String TAB_EVENING = "evening";

    private Notifications() {
    }

    static void createChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel login = new NotificationChannel(
                CHANNEL_LOGIN,
                "إشعار الدخول للشبكة",
                NotificationManager.IMPORTANCE_HIGH);
        login.setDescription("تنبيه عند الاتصال بشبكة ظهر سند وأنت لم تسجل الدخول بعد");
        nm.createNotificationChannel(login);

        NotificationChannel adhkar = new NotificationChannel(
                CHANNEL_ADHKAR,
                "تذكير أذكار الصباح والمساء",
                NotificationManager.IMPORTANCE_DEFAULT);
        adhkar.setDescription("تذكير يومي اختياري بأذكار الصباح والمساء");
        nm.createNotificationChannel(adhkar);
    }

    /** هل يُسمح بإظهار الإشعارات؟ (أندرويد 13+ يتطلب POST_NOTIFICATIONS). */
    static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private static PendingIntent openApp(Context context, Intent intent, int requestCode) {
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(context, requestCode, intent, flags);
    }

    @SuppressWarnings("deprecation")
    private static Notification.Builder newBuilder(Context context, String channelId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return new Notification.Builder(context, channelId);
        }
        return new Notification.Builder(context);
    }

    /** إشعار «أنت متصل بالشبكة — اضغط لتسجيل الدخول». */
    static void showLogin(Context context) {
        if (!canPost(context)) {
            return;
        }
        createChannels(context);
        Notification.Builder builder = newBuilder(context, CHANNEL_LOGIN);
        builder.setSmallIcon(R.drawable.ic_stat_ayla)
                .setContentTitle("شبكة ظهر سند اللاسلكية")
                .setContentText("أنت متصل بالشبكة — اضغط لتسجيل الدخول")
                .setAutoCancel(true)
                .setContentIntent(openApp(context, new Intent(context, MainActivity.class), 1));
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setPriority(Notification.PRIORITY_HIGH);
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(ID_LOGIN, builder.build());
        }
    }

    static void cancelLogin(Context context) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(ID_LOGIN);
        }
    }

    /** تذكير أذكار الصباح/المساء. */
    static void showAdhkar(Context context, boolean morning) {
        if (!canPost(context)) {
            return;
        }
        createChannels(context);
        String tab = morning ? TAB_MORNING : TAB_EVENING;
        Intent intent = new Intent(context, AdhkarActivity.class);
        intent.setAction(morning ? ACTION_ADHKAR_MORNING : ACTION_ADHKAR_EVENING);
        intent.putExtra(EXTRA_ADHKAR_TAB, tab);
        Notification.Builder builder = newBuilder(context, CHANNEL_ADHKAR);
        builder.setSmallIcon(R.drawable.ic_stat_ayla)
                .setContentTitle(morning ? "أذكار الصباح" : "أذكار المساء")
                .setContentText(morning
                        ? "حان وقت أذكار الصباح — اضغط للبدء"
                        : "حان وقت أذكار المساء — اضغط للبدء")
                .setAutoCancel(true)
                .setContentIntent(openApp(context, intent, morning ? 2 : 3));
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setPriority(Notification.PRIORITY_DEFAULT);
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(ID_ADHKAR, builder.build());
        }
    }
}
