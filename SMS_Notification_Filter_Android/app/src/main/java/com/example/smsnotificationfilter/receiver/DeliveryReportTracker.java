package com.example.smsnotificationfilter.receiver;

import com.example.smsnotificationfilter.notification.SmsNotifications;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.Telephony;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Monitors Android's sent SMS table for delivery status transitions
 * (STATUS_PENDING -> STATUS_COMPLETE / STATUS_FAILED) so delivery reports can
 * still be shown after disabling the default messaging app's notifications.
 */
public final class DeliveryReportTracker {
    private static final String PREFS_NAME = "sms_delivery_prefs";
    private static final String KEY_ENABLED = "delivery_reports_enabled";
    private static final String KEY_BASELINE_ID = "baseline_sent_id";
    private static final String KEY_PENDING_IDS = "pending_sent_ids";
    private static final String KEY_NOTIFIED_IDS = "notified_sent_ids";
    private static final int MAX_TRACKED_IDS = 100;
    private static final long RECENT_WINDOW_MS = 10L * 60L * 1000L;

    private DeliveryReportTracker() {}

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (enabled) {
            ensureInitialized(context);
            SmsDeliveryJobService.ensureScheduled(context);
        } else {
            SmsDeliveryJobService.cancel(context);
        }
    }

    public static synchronized void ensureInitialized(Context context) {
        if (!hasReadSmsPermission(context)) return;
        SharedPreferences p = prefs(context);
        if (p.contains(KEY_BASELINE_ID)) return;

        long maxId = 0L;
        Set<Long> pendingIds = new LinkedHashSet<>();
        String[] projection = new String[]{
                Telephony.Sms._ID,
                Telephony.Sms.STATUS
        };
        try (Cursor cursor = context.getContentResolver().query(
                Telephony.Sms.Sent.CONTENT_URI,
                projection,
                null,
                null,
                Telephony.Sms._ID + " DESC")) {
            if (cursor != null) {
                int count = 0;
                while (cursor.moveToNext() && count < 30) {
                    long id = cursor.getLong(0);
                    int status = cursor.getInt(1);
                    if (id > maxId) maxId = id;
                    if (status == Telephony.Sms.STATUS_PENDING) {
                        pendingIds.add(id);
                    }
                    count++;
                }
            }
        } catch (Exception ignored) {
            return;
        }

        p.edit()
                .putLong(KEY_BASELINE_ID, maxId)
                .putString(KEY_PENDING_IDS, toJson(pendingIds))
                .apply();
    }

    public static synchronized void checkForDeliveryReports(Context context) {
        if (!isEnabled(context) || !hasReadSmsPermission(context)) return;
        SharedPreferences p = prefs(context);
        if (!p.contains(KEY_BASELINE_ID)) {
            ensureInitialized(context);
            return;
        }

        long baselineId = p.getLong(KEY_BASELINE_ID, 0L);
        Set<Long> pendingIds = fromJson(p.getString(KEY_PENDING_IDS, "[]"));
        Set<Long> notifiedIds = fromJson(p.getString(KEY_NOTIFIED_IDS, "[]"));
        long now = System.currentTimeMillis();
        long highestSeenId = baselineId;

        String[] projection = new String[]{
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.STATUS,
                Telephony.Sms.DATE
        };

        try (Cursor cursor = context.getContentResolver().query(
                Telephony.Sms.Sent.CONTENT_URI,
                projection,
                null,
                null,
                Telephony.Sms._ID + " DESC")) {
            if (cursor == null) return;

            int scanned = 0;
            while (cursor.moveToNext() && scanned < 30) {
                scanned++;
                long id = cursor.getLong(0);
                String address = cursor.getString(1);
                String body = cursor.getString(2);
                int status = cursor.getInt(3);
                long date = cursor.getLong(4);

                if (id > highestSeenId) {
                    highestSeenId = id;
                }

                boolean wasPending = pendingIds.contains(id);
                boolean isNewRow = id > baselineId;
                boolean isRecent = date > 0 && Math.abs(now - date) <= RECENT_WINDOW_MS;

                if (status == Telephony.Sms.STATUS_PENDING) {
                    if (isNewRow || wasPending) {
                        pendingIds.add(id);
                    }
                } else if (status == Telephony.Sms.STATUS_COMPLETE) {
                    if (!notifiedIds.contains(id) && (wasPending || (isNewRow && isRecent))) {
                        SmsNotifications.showDeliveryReport(context, address, body, true);
                        notifiedIds.add(id);
                    }
                    pendingIds.remove(id);
                } else if (status >= Telephony.Sms.STATUS_FAILED) {
                    if (!notifiedIds.contains(id) && (wasPending || (isNewRow && isRecent))) {
                        SmsNotifications.showDeliveryReport(context, address, body, false);
                        notifiedIds.add(id);
                    }
                    pendingIds.remove(id);
                } else if (wasPending) {
                    pendingIds.remove(id);
                }
            }
        } catch (Exception ignored) {
            return;
        }

        trimSet(pendingIds, MAX_TRACKED_IDS);
        trimSet(notifiedIds, MAX_TRACKED_IDS);

        p.edit()
                .putLong(KEY_BASELINE_ID, highestSeenId)
                .putString(KEY_PENDING_IDS, toJson(pendingIds))
                .putString(KEY_NOTIFIED_IDS, toJson(notifiedIds))
                .apply();
    }

    private static boolean hasReadSmsPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String toJson(Set<Long> ids) {
        JSONArray array = new JSONArray();
        for (Long id : ids) {
            array.put(id);
        }
        return array.toString();
    }

    private static Set<Long> fromJson(String json) {
        Set<Long> set = new LinkedHashSet<>();
        if (json == null || json.isEmpty()) return set;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                long value = array.optLong(i, -1L);
                if (value >= 0L) set.add(value);
            }
        } catch (JSONException ignored) {
            // Return empty set if corrupted
        }
        return set;
    }

    private static void trimSet(Set<Long> set, int maxSize) {
        if (set.size() <= maxSize) return;
        List<Long> list = new ArrayList<>(set);
        set.clear();
        for (int i = list.size() - maxSize; i < list.size(); i++) {
            set.add(list.get(i));
        }
    }
}
