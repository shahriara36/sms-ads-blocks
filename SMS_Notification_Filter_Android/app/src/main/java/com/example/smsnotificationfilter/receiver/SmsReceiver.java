package com.example.smsnotificationfilter.receiver;

import com.example.smsnotificationfilter.filter.BlockedStats;
import com.example.smsnotificationfilter.filter.SmsFilter;
import com.example.smsnotificationfilter.notification.SmsNotifications;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/**
 * Receives incoming SMS broadcasts, combines their segments and filters the
 * complete message. Does not replace the default messaging app.
 */
public final class SmsReceiver extends BroadcastReceiver {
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
        SmsFilter.FilterRule matchedRule = SmsFilter.findMatchingRule(context, body);
        if (matchedRule != null) {
            BlockedStats.recordBlocked(context, matchedRule.text);
            return;
        }

        SmsNotifications.show(context, sender, body);
    }
}
