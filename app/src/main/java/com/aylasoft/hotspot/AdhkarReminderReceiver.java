package com.aylasoft.hotspot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** يستقبل منبّه تذكير الأذكار ويعرض الإشعار. */
public class AdhkarReminderReceiver extends BroadcastReceiver {

    static final String EXTRA_MORNING = "morning";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            boolean morning = intent == null || intent.getBooleanExtra(EXTRA_MORNING, true);
            if (AdhkarReminder.isEnabled(context)) {
                Notifications.showAdhkar(context, morning);
            }
        } catch (Exception ignored) {
            // تجاهل
        }
    }
}
