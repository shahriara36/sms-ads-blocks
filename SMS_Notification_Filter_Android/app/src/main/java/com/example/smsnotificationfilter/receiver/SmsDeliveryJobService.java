package com.example.smsnotificationfilter.receiver;

import android.Manifest;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;

/**
 * Watches content://sms changes in the background via JobScheduler's
 * TriggerContentUri so SMS delivery status updates trigger notifications
 * without keeping a persistent foreground service running.
 */
public final class SmsDeliveryJobService extends JobService {
    private static final int JOB_ID = 4102;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public static void ensureScheduled(Context context) {
        Context appContext = context.getApplicationContext();
        if (!DeliveryReportTracker.isEnabled(appContext)) return;
        if (appContext.checkSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        JobScheduler scheduler = (JobScheduler)
                appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        if (scheduler.getPendingJob(JOB_ID) != null) return;

        DeliveryReportTracker.ensureInitialized(appContext);
        scheduleNow(appContext, scheduler);
    }

    public static void reschedule(Context context) {
        Context appContext = context.getApplicationContext();
        if (!DeliveryReportTracker.isEnabled(appContext)) return;
        if (appContext.checkSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        JobScheduler scheduler = (JobScheduler)
                appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        scheduleNow(appContext, scheduler);
    }

    public static void cancel(Context context) {
        JobScheduler scheduler = (JobScheduler)
                context.getApplicationContext().getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler != null) {
            scheduler.cancel(JOB_ID);
        }
    }

    private static void scheduleNow(Context appContext, JobScheduler scheduler) {
        ComponentName component = new ComponentName(appContext, SmsDeliveryJobService.class);
        JobInfo.TriggerContentUri triggerUri = new JobInfo.TriggerContentUri(
                Telephony.Sms.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS);
        JobInfo jobInfo = new JobInfo.Builder(JOB_ID, component)
                .addTriggerContentUri(triggerUri)
                .setTriggerContentUpdateDelay(500L)
                .setTriggerContentMaxDelay(2000L)
                .build();
        scheduler.schedule(jobInfo);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Context appContext = getApplicationContext();
        new Thread(() -> {
            try {
                DeliveryReportTracker.checkForDeliveryReports(appContext);
            } finally {
                jobFinished(params, false);
                MAIN_HANDLER.postDelayed(() -> reschedule(appContext), 250L);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Context appContext = getApplicationContext();
        MAIN_HANDLER.postDelayed(() -> reschedule(appContext), 500L);
        return false;
    }
}
