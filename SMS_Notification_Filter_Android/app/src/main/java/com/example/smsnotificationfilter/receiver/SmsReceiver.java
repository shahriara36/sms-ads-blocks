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

        SmsDeliveryJobService.ensureScheduled(context);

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
        if (SmsFilter.shouldSuppress(context, body)) {
            BlockedStats.recordBlocked(context);
            return;
        }

        SmsNotifications.show(context, sender, body);
    }
}
