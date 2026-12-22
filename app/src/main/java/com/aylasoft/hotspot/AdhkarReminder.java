package com.aylasoft.hotspot;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.Calendar;

/**
 * تذكير يومي اختياري بأذكار الصباح (6:00) والمساء (6:00 م).
 * يستخدم setInexactRepeating فلا يحتاج صلاحية SCHEDULE_EXACT_ALARM.
 */
final class AdhkarReminder {

    static final int MORNING_HOUR = 6;
    static final int EVENING_HOUR = 18;

    private static final int REQ_MORNING = 6101;
    private static final int REQ_EVENING = 6102;

    private AdhkarReminder() {
    }

    static boolean isEnabled(Context context) {
        return AylaConfig.prefs(context).getBoolean(AylaConfig.KEY_ADHKAR_REMINDER, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        AylaConfig.prefs(context).edit()
                .putBoolean(AylaConfig.KEY_ADHKAR_REMINDER, enabled)
                .apply();
        if (enabled) {
            schedule(context);
        } else {
            cancel(context);
        }
    }

    static void schedule(Context context) {
        scheduleOne(context, MORNING_HOUR, true);
        scheduleOne(context, EVENING_HOUR, false);
    }

    private static int pendingFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return flags;
    }

    private static PendingIntent alarmIntent(Context context, boolean morning) {
        Intent intent = new Intent(context, AdhkarReminderReceiver.class);
        intent.putExtra(AdhkarReminderReceiver.EXTRA_MORNING, morning);
        int requestCode = morning ? REQ_MORNING : REQ_EVENING;
        return PendingIntent.getBroadcast(context, requestCode, intent, pendingFlags());
    }

    private static void scheduleOne(Context context, int hour, boolean morning) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, hour);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        if (calendar.getTimeInMillis() <= System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_YEAR, 1);
        }
        try {
            alarmManager.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    calendar.getTimeInMillis(),
                    AlarmManager.INTERVAL_DAY,
                    alarmIntent(context, morning));
        } catch (Exception ignored) {
            // تجاهل: بعض الأجهزة قد ترفض الجدولة
        }
    }

    static void cancel(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        try {
            alarmManager.cancel(alarmIntent(context, true));
            alarmManager.cancel(alarmIntent(context, false));
        } catch (Exception ignored) {
            // تجاهل
        }
    }

    /** تُستدعى بعد إعادة تشغيل الجهاز أو تحديث التطبيق. */
    static void rescheduleIfEnabled(Context context) {
        if (isEnabled(context)) {
            schedule(context);
        }
    }
}
