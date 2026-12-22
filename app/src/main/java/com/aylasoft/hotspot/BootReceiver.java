package com.aylasoft.hotspot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** إعادة جدولة تذكير الأذكار وفحص الشبكة بعد إعادة تشغيل الجهاز أو تحديث التطبيق. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        try {
            Notifications.createChannels(context);
            AdhkarReminder.rescheduleIfEnabled(context);
            if (AylaConfig.isLoginNotifyEnabled(context)) {
                LoginCheckJobService.schedulePeriodic(context);
                LoginCheckJobService.scheduleNow(context);
            }
        } catch (Exception ignored) {
            // تجاهل
        }
    }
}
