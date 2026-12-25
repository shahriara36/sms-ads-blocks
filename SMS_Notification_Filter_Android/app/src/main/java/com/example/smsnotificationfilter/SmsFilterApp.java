package com.example.smsnotificationfilter;

import com.example.smsnotificationfilter.notification.SmsNotifications;
import com.example.smsnotificationfilter.receiver.DeliveryReportTracker;

import android.app.Application;

/**
 * Ensures notification channels and live SMS delivery report monitoring
 * stay active whenever the app process starts.
 */
public final class SmsFilterApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        SmsNotifications.ensureChannel(this);
        DeliveryReportTracker.startMonitoring(this);
    }
}
