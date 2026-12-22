package com.aylasoft.hotspot;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.util.Log;

/**
 * فحص دوري/فوري لحالة الدخول إلى الشبكة في الخلفية عبر JobScheduler.
 *
 * ملاحظة API: JobInfo لا يحتوي NETWORK_TYPE_CONNECTED (المتاح فقط: ANY / UNMETERED /
 * NOT_ROAMING / CELLULAR / METERED / NONE)، لذلك نستخدم NETWORK_TYPE_ANY ثم نتحقق
 * داخل LoginNotifier أن الاتصال عبر الواي فاي فقط وأن البوابة هي شبكة ظهر سند.
 * الجدولة الدورية تعمل حتى بعد إغلاق التطبيق أو إعادة تشغيل الجهاز (setPersisted).
 */
public class LoginCheckJobService extends JobService {

    private static final String TAG = "AylaLoginJob";
    private static final int JOB_PERIODIC = 7101;
    private static final int JOB_NOW = 7102;
    private static final long PERIOD_MS = 30L * 60L * 1000L;

    @Override
    public boolean onStartJob(final JobParameters params) {
        Thread worker = new Thread(() -> {
            try {
                LoginNotifier.checkAndNotify(getApplicationContext());
            } catch (Exception e) {
                Log.d(TAG, "check skipped: " + e.getClass().getSimpleName());
            } finally {
                jobFinished(params, false);
            }
        }, "ayla-login-check");
        worker.setDaemon(true);
        worker.start();
        // true = العمل مستمر في خيط خلفي وسيُستدعى jobFinished لاحقاً
        return true;
    }

    @Override
    public boolean onStopJob(final JobParameters params) {
        // لا نطلب إعادة المحاولة؛ الجدولة الدورية تستمر تلقائياً
        return false;
    }

    private static JobScheduler scheduler(Context context) {
        return (JobScheduler) context.getApplicationContext()
                .getSystemService(Context.JOB_SCHEDULER_SERVICE);
    }

    private static ComponentName component(Context context) {
        return new ComponentName(context.getApplicationContext(), LoginCheckJobService.class);
    }

    /** فحص دوري كل 30 دقيقة عند توفر أي اتصال (ثم يُتحقق أنه واي فاي داخل الفحص). */
    static void schedulePeriodic(Context context) {
        Context app = context.getApplicationContext();
        if (!AylaConfig.isLoginNotifyEnabled(app)) {
            cancelAll(app);
            return;
        }
        JobScheduler js = scheduler(app);
        if (js == null) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                // لا نُعيد جدولة مهمة دورية قائمة حتى لا تُصفَّر مدتها مع كل تشغيل للتطبيق
                if (js.getPendingJob(JOB_PERIODIC) != null) {
                    return;
                }
            }
            JobInfo job = new JobInfo.Builder(JOB_PERIODIC, component(app))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(true)
                    .build();
            js.schedule(job);
        } catch (Exception e) {
            Log.d(TAG, "periodic schedule failed: " + e.getClass().getSimpleName());
        }
    }

    /** فحص فوري عند الاتصال بالواي فاي أو تغيّر الشبكة. */
    static void scheduleNow(Context context) {
        Context app = context.getApplicationContext();
        if (!AylaConfig.isLoginNotifyEnabled(app)) {
            return;
        }
        JobScheduler js = scheduler(app);
        if (js == null) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (js.getPendingJob(JOB_NOW) != null) {
                    return;
                }
            } else {
                js.cancel(JOB_NOW);
            }
            JobInfo job = new JobInfo.Builder(JOB_NOW, component(app))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build();
            js.schedule(job);
        } catch (Exception e) {
            Log.d(TAG, "immediate schedule failed: " + e.getClass().getSimpleName());
        }
    }

    static void cancelAll(Context context) {
        Context app = context.getApplicationContext();
        JobScheduler js = scheduler(app);
        if (js == null) {
            return;
        }
        try {
            js.cancel(JOB_PERIODIC);
            js.cancel(JOB_NOW);
        } catch (Exception e) {
            Log.d(TAG, "cancel failed: " + e.getClass().getSimpleName());
        }
    }
}
