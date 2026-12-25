package com.example.smsnotificationfilter.receiver;

import com.example.smsnotificationfilter.filter.BlockedStats;
import com.example.smsnotificationfilter.filter.SmsFilter;
import com.example.smsnotificationfilter.notification.SmsNotifications;
import com.example.smsnotificationfilter.ui.SetupState;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bridges SMS/RCS delivery report notifications from the phone's default messaging app
 * (Google Messages, Samsung Messages, Xiaomi Messages, etc.) directly into this app's
 * delivery report notification with heads-up popup & vibration, and suppresses duplicate
 * or promotional notifications from the default messaging app when its notifications stay on.
 */
public final class SmsNotificationListener extends NotificationListenerService {
    private static final AtomicBoolean CONNECTED = new AtomicBoolean(false);
    private static final long DEDUP_WINDOW_MS = 5000L;

    private static final Set<String> KNOWN_SMS_PACKAGES = new HashSet<>(Arrays.asList(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.miui.mms",
            "com.huawei.message",
            "com.oneplus.mms",
            "com.sonyericsson.conversations",
            "com.asus.message",
            "com.motorola.messaging"
    ));

    private static final String[] DELIVERY_SUCCESS_PHRASES = new String[]{
            "گزارش تحویل",
            "تحویل داده شد",
            "تحویل شد",
            "تحویل گردید",
            "پیام تحویل",
            "پیامک تحویل",
            "رسید پیام",
            "message delivered",
            "sms delivered",
            "delivery report",
            "delivered to",
            "has been delivered",
            "received by"
    };

    private static final String[] DELIVERY_FAILURE_PHRASES = new String[]{
            "عدم تحویل",
            "تحویل نشد",
            "ارسال ناموفق",
            "delivery failed",
            "not delivered",
            "could not be delivered",
            "couldn't be delivered",
            "failed to deliver"
    };

    private String lastHandledKey = "";
    private long lastHandledTimeMs = 0L;

    public static boolean isConnected() {
        return CONNECTED.get();
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        CONNECTED.set(true);
    }

    @Override
    public void onListenerDisconnected() {
        CONNECTED.set(false);
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.equals(getPackageName())) return;
        if (!isSmsMessagingPackage(pkg)) return;

        Notification notification = sbn.getNotification();
        if (notification == null) return;
        Bundle extras = notification.extras;
        if (extras == null) return;

        String channelId = notification.getChannelId() == null
                ? "" : notification.getChannelId().toLowerCase(Locale.ROOT);
        String title = charSeqToString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = charSeqToString(extras.getCharSequence(Notification.EXTRA_TEXT));
        String bigText = charSeqToString(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String subText = charSeqToString(extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
        String ticker = charSeqToString(notification.tickerText);

        String bestBody = !bigText.isEmpty() ? bigText : text;
        String combinedLower = (title + " " + bestBody + " " + subText + " " + ticker)
                .toLowerCase(Locale.ROOT);

        boolean channelIsDelivery = channelId.contains("delivery")
                || channelId.contains("status_report")
                || channelId.contains("delivered")
                || channelId.contains("report");
        boolean isFailure = containsAny(combinedLower, DELIVERY_FAILURE_PHRASES);
        boolean isSuccess = containsAny(combinedLower, DELIVERY_SUCCESS_PHRASES);

        if (channelIsDelivery || isSuccess || isFailure) {
            handleDeliveryReportNotification(sbn, title, bestBody, !isFailure);
            return;
        }

        // If user kept default SMS app notifications ON (so its delivery reports work),
        // cancel promotional notifications and duplicates already handled by SmsReceiver.
        if (!bestBody.isEmpty()) {
            SmsFilter.FilterRule matched = SmsFilter.findMatchingRule(this, bestBody);
            if (matched != null) {
                safeCancel(sbn.getKey());
                if (!SmsReceiver.wasRecentlyHandled(bestBody)) {
                    BlockedStats.recordBlocked(this, matched.text);
                }
            } else if (SetupState.hasSms(this)
                    && SetupState.notificationsEnabled(this)
                    && SmsReceiver.wasRecentlyHandled(bestBody)) {
                safeCancel(sbn.getKey());
            }
        }
    }

    private void handleDeliveryReportNotification(
            StatusBarNotification sbn, String title, String body, boolean delivered) {
        if (!DeliveryReportTracker.isEnabled(this)) return;

        long now = System.currentTimeMillis();
        String dedupKey = sbn.getKey() + "|" + title + "|" + body;
        if (dedupKey.equals(lastHandledKey) && (now - lastHandledTimeMs) < DEDUP_WINDOW_MS) {
            return;
        }
        lastHandledKey = dedupKey;
        lastHandledTimeMs = now;

        safeCancel(sbn.getKey());

        if (DeliveryReportTracker.wasRecentlyNotified(DEDUP_WINDOW_MS)) {
            return;
        }

        String recipient = !title.isEmpty() ? title : "مخاطب";
        boolean shown = SmsNotifications.showDeliveryReport(this, recipient, body, delivered);
        if (shown) {
            DeliveryReportTracker.recordExternalReport(this, recipient, delivered);
        }
    }

    private boolean isSmsMessagingPackage(String pkg) {
        String defaultPkg = SetupState.defaultSmsPackage(this);
        if (defaultPkg != null && defaultPkg.equals(pkg)) return true;
        return KNOWN_SMS_PACKAGES.contains(pkg);
    }

    private void safeCancel(String key) {
        if (key == null) return;
        try {
            cancelNotification(key);
        } catch (Exception ignored) {
            // Ignore cancellation failure
        }
    }

    private static boolean containsAny(String haystack, String[] needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) return true;
        }
        return false;
    }

    private static String charSeqToString(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }
}
