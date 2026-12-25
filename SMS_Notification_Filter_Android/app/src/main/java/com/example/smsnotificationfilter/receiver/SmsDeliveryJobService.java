package com.example.smsnotificationfilter.receiver;

import android.Manifest;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Telephony;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Watches content://sms and content://mms-sms changes in the background via alternating
 * JobScheduler TriggerContentUri jobs (zero blind window between triggers) plus quick
 * follow-up polling when a freshly sent SMS is awaiting a carrier delivery report.
 */
public final class SmsDeliveryJobService extends JobService {
    private static final int JOB_ID_A = 4102;
    private static final int JOB_ID_B = 4103;
    private static final int MAX_PENDING_POLLS = 15;
    private static final long PENDING_POLL_DELAY_MS = 2000L;

    private final AtomicBoolean jobStopped = new AtomicBoolean(false);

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
        if (scheduler.getPendingJob(JOB_ID_A) != null
                || scheduler.getPendingJob(JOB_ID_B) != null) {
            return;
        }

        DeliveryReportTracker.ensureInitialized(appContext);
        scheduleJob(appContext, scheduler, JOB_ID_A);
    }

    public static boolean isScheduled(Context context) {
        JobScheduler scheduler = (JobScheduler)
                context.getApplicationContext().getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return false;
        return scheduler.getPendingJob(JOB_ID_A) != null
                || scheduler.getPendingJob(JOB_ID_B) != null;
    }

    public static void cancelAll(Context context) {
        JobScheduler scheduler = (JobScheduler)
                context.getApplicationContext().getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler != null) {
            scheduler.cancel(JOB_ID_A);
            scheduler.cancel(JOB_ID_B);
        }
    }

    private static void scheduleJob(Context appContext, JobScheduler scheduler, int jobId) {
        if (!DeliveryReportTracker.isEnabled(appContext)) return;
        if (appContext.checkSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        ComponentName component = new ComponentName(appContext, SmsDeliveryJobService.class);
        JobInfo.TriggerContentUri smsUri = new JobInfo.TriggerContentUri(
                Telephony.Sms.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS);
        JobInfo.TriggerContentUri mmsSmsUri = new JobInfo.TriggerContentUri(
                Telephony.MmsSms.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS);
        JobInfo jobInfo = new JobInfo.Builder(jobId, component)
                .addTriggerContentUri(smsUri)
                .addTriggerContentUri(mmsSmsUri)
                .setTriggerContentUpdateDelay(100L)
                .setTriggerContentMaxDelay(500L)
                .build();
        scheduler.schedule(jobInfo);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        jobStopped.set(false);
        Context appContext = getApplicationContext();

        // Schedule the alternate watcher job IMMEDIATELY before scanning so there is
        // zero gap if the delivery report arrives while this job is running.
        JobScheduler scheduler = (JobScheduler)
                appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler != null) {
            int nextJobId = (params.getJobId() == JOB_ID_A) ? JOB_ID_B : JOB_ID_A;
            scheduleJob(appContext, scheduler, nextJobId);
        }

        // Keep live observer active while process is warm.
        DeliveryReportTracker.registerLiveObserver(appContext);

        new Thread(() -> {
            try {
                boolean notified = DeliveryReportTracker.checkForDeliveryReports(appContext);
                if (!notified && DeliveryReportTracker.hasRecentPendingSms(appContext)) {
                    for (int attempt = 0; attempt < MAX_PENDING_POLLS && !jobStopped.get(); attempt++) {
                        try {
                            Thread.sleep(PENDING_POLL_DELAY_MS);
                        } catch (InterruptedException ignored) {
                            break;
                        }
                        if (jobStopped.get()) break;
                        if (DeliveryReportTracker.checkForDeliveryReports(appContext)) {
                            break;
                        }
                    }
                }
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        jobStopped.set(true);
        ensureScheduled(getApplicationContext());
        return false;
    }
}
