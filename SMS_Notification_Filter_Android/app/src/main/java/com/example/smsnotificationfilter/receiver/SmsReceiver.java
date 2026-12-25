package com.example.smsnotificationfilter.receiver;

import com.example.smsnotificationfilter.filter.BlockedStats;
import com.example.smsnotificationfilter.filter.SmsFilter;
import com.example.smsnotificationfilter.notification.SmsNotifications;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Receives incoming SMS broadcasts, combines their segments and filters the
 * complete message. Does not replace the default messaging app.
 */
public final class SmsReceiver extends BroadcastReceiver {
    private static final long RECENT_WINDOW_MS = 10_000L;
    private static final Map<Integer, Long> RECENT_BODIES = new LinkedHashMap<>();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null ||
                !Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            return;
        }

        DeliveryReportTracker.startMonitoring(context);

        SmsMessage[] segments = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (segments == null || segments.length == 0) {
            return;
        }

        StringBuilder combinedText = new StringBuilder();
        String sender = "شماره ناشناس";
        boolean hasText = false;

        for (SmsMessage segment : segments) {
            if (segment == null) continue;
            if (segment.getDisplayOriginatingAddress() != null) {
                sender = segment.getDisplayOriginatingAddress();
            }
            String part = segment.getDisplayMessageBody();
            if (part != null) {
                combinedText.append(part);
                hasText = true;
            }
        }

        if (!hasText) return;
        String body = combinedText.toString();
        recordRecentlyHandled(body);

        SmsFilter.FilterRule matchedRule = SmsFilter.findMatchingRule(context, body);
        if (matchedRule != null) {
            BlockedStats.recordBlocked(context, matchedRule.text);
            return;
        }

        SmsNotifications.show(context, sender, body);
    }

    private static synchronized void recordRecentlyHandled(String body) {
        if (body == null) return;
        long now = System.currentTimeMillis();
        pruneExpired(now);
        RECENT_BODIES.put(body.trim().hashCode(), now);
    }

    public static synchronized boolean wasRecentlyHandled(String candidateText) {
        if (candidateText == null || candidateText.trim().isEmpty()) return false;
        long now = System.currentTimeMillis();
        pruneExpired(now);
        Long ts = RECENT_BODIES.get(candidateText.trim().hashCode());
        return ts != null && (now - ts) <= RECENT_WINDOW_MS;
    }

    private static void pruneExpired(long now) {
        Iterator<Map.Entry<Integer, Long>> it = RECENT_BODIES.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue() > RECENT_WINDOW_MS) {
                it.remove();
            }
        }
    }
}
