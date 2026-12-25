package com.example.smsnotificationfilter.receiver;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.notification.SmsNotifications;
import com.example.smsnotificationfilter.ui.MainActivity;

import android.Manifest;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight silent foreground service that keeps the SMS ContentObserver
 * unfrozen across Android 11+ Cached App Freezer and OEM battery killers
 * so outgoing SMS delivery reports are detected immediately.
 */
public final class DeliveryMonitorService extends Service {
    private static final int FOREGROUND_NOTIF_ID = 4199;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    public static boolean isRunning() {
        return RUNNING.get();
    }

    public static void startSafe(Context context) {
        Context app = context.getApplicationContext();
        if (!DeliveryReportTracker.isEnabled(app)) return;
        if (app.checkSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Intent intent = new Intent(app, DeliveryMonitorService.class);
        try {
            app.startForegroundService(intent);
        } catch (Exception ignored) {
            // Android 12+ may restrict FGS launch from background; JobService remains active as fallback
        }
    }

    public static void stop(Context context) {
        Context app = context.getApplicationContext();
        try {
            app.stopService(new Intent(app, DeliveryMonitorService.class));
        } catch (Exception ignored) {
            // Ignore stop failures
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        RUNNING.set(true);
        SmsNotifications.ensureChannel(this);
        promoteToForeground();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!DeliveryReportTracker.isEnabled(this)
                || checkSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            stopSelf();
            return START_NOT_STICKY;
        }

        RUNNING.set(true);
        promoteToForeground();
        DeliveryReportTracker.registerLiveObserver(this);
        DeliveryReportTracker.triggerImmediateCheck(this);
        SmsDeliveryJobService.ensureScheduled(this);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        RUNNING.set(false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void promoteToForeground() {
        SmsNotifications.ensureChannel(this);
        Intent openApp = new Intent(this, MainActivity.class);
        openApp.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, FOREGROUND_NOTIF_ID, openApp,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification notification = new Notification.Builder(this, SmsNotifications.MONITOR_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_sms)
                .setContentTitle("فیلتر پیامک فعال است")
                .setContentText("در حال رصد لحظه‌ای گزارش تحویل پیامک‌ها")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setContentIntent(contentIntent)
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(FOREGROUND_NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notification);
        }
    }
}
