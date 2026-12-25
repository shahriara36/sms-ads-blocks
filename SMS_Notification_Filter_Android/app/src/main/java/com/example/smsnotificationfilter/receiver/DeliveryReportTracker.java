package com.example.smsnotificationfilter.receiver;

import com.example.smsnotificationfilter.notification.SmsNotifications;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Monitors outgoing SMS delivery status transitions via:
 * 1) Dual ContentObservers on content://sms and content://mms-sms kept alive by DeliveryMonitorService
 * 2) Standard Telephony.Sms.STATUS plus OEM columns (delivery_date, d_rpt_cnt) when present
 * 3) Burst follow-up polling (every 1.5s up to 90s) when a recent outgoing SMS is pending
 * 4) SmsNotificationListener bridge for messaging apps (e.g. Google Messages) that only post
 *    delivery report notifications without updating content://sms.status
 * 5) Alternating JobScheduler TriggerContentUri watchers as background fallback
 */
public final class DeliveryReportTracker {
    private static final String PREFS_NAME = "sms_delivery_prefs";
    private static final String KEY_ENABLED = "delivery_reports_enabled";
    private static final String KEY_INITIALIZED = "tracker_initialized_v4";
    private static final String KEY_BASELINE_MAX_ID = "baseline_max_sent_id";
    private static final String KEY_STATUS_MAP = "last_known_status_map";
    private static final String KEY_DELIVERY_DATE_MAP = "last_known_delivery_date_map";
    private static final String KEY_NOTIFIED_IDS = "notified_sent_ids";
    private static final String KEY_LAST_REPORT_TIME = "last_report_time_ms";
    private static final String KEY_LAST_REPORT_RECIPIENT = "last_report_recipient";
    private static final String KEY_LAST_REPORT_DELIVERED = "last_report_delivered";

    private static final int SCAN_LIMIT = 40;
    private static final int MAX_TRACKED_IDS = 150;
    private static final long RECENT_WINDOW_MS = 30L * 60L * 1000L;
    private static final long PENDING_FOLLOWUP_WINDOW_MS = 3L * 60L * 1000L;
    private static final long LIVE_POLL_INTERVAL_MS = 1500L;
    private static final int MAX_LIVE_POLL_ATTEMPTS = 60;

    private static final String OUTGOING_SELECTION =
            Telephony.Sms.TYPE + " IN ("
                    + Telephony.Sms.MESSAGE_TYPE_SENT + ","
                    + Telephony.Sms.MESSAGE_TYPE_OUTBOX + ","
                    + Telephony.Sms.MESSAGE_TYPE_QUEUED + ","
                    + Telephony.Sms.MESSAGE_TYPE_FAILED + ")";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static ContentObserver liveObserver;
    private static Runnable pendingFollowUpRunnable;
    private static int remainingLivePolls = 0;
    private static volatile long lastNotifiedElapsedMs = 0L;

    public static final class Diagnostics {
        public final boolean hasReadSms;
        public final boolean enabled;
        public final boolean liveObserverActive;
        public final boolean foregroundServiceActive;
        public final boolean notificationListenerActive;
        public final boolean backgroundJobScheduled;
        public final int latestOutgoingStatus;
        public final boolean hasOutgoingSms;
        public final long lastReportTimeMs;
        public final String lastReportRecipient;
        public final boolean lastReportDelivered;

        public Diagnostics(boolean hasReadSms, boolean enabled, boolean liveObserverActive,
                           boolean foregroundServiceActive, boolean notificationListenerActive,
                           boolean backgroundJobScheduled, int latestOutgoingStatus,
                           boolean hasOutgoingSms, long lastReportTimeMs,
                           String lastReportRecipient, boolean lastReportDelivered) {
            this.hasReadSms = hasReadSms;
            this.enabled = enabled;
            this.liveObserverActive = liveObserverActive;
            this.foregroundServiceActive = foregroundServiceActive;
            this.notificationListenerActive = notificationListenerActive;
            this.backgroundJobScheduled = backgroundJobScheduled;
            this.latestOutgoingStatus = latestOutgoingStatus;
            this.hasOutgoingSms = hasOutgoingSms;
            this.lastReportTimeMs = lastReportTimeMs;
            this.lastReportRecipient = lastReportRecipient == null ? "" : lastReportRecipient;
            this.lastReportDelivered = lastReportDelivered;
        }
    }

    private DeliveryReportTracker() {}

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (enabled) {
            startMonitoring(context);
        } else {
            unregisterLiveObserver(context);
            DeliveryMonitorService.stop(context);
            SmsDeliveryJobService.cancelAll(context);
        }
    }

    public static boolean wasRecentlyNotified(long windowMs) {
        long last = lastNotifiedElapsedMs;
        return last > 0L && (System.currentTimeMillis() - last) <= windowMs;
    }

    public static synchronized void recordExternalReport(
            Context context, String recipient, boolean delivered) {
        lastNotifiedElapsedMs = System.currentTimeMillis();
        recordLastReport(prefs(context), recipient, delivered);
    }

    public static void startMonitoring(Context context) {
        Context appContext = context.getApplicationContext();
        if (!isEnabled(appContext) || !hasReadSmsPermission(appContext)) return;
        triggerImmediateCheck(appContext);
        registerLiveObserver(appContext);
        DeliveryMonitorService.startSafe(appContext);
        SmsDeliveryJobService.ensureScheduled(appContext);
    }

    public static void triggerImmediateCheck(Context context) {
        Context appContext = context.getApplicationContext();
        if (!isEnabled(appContext) || !hasReadSmsPermission(appContext)) return;
        EXECUTOR.execute(() -> {
            ensureInitialized(appContext);
            checkForDeliveryReports(appContext);
            if (hasRecentPendingSms(appContext)) {
                startLiveBurstPolling(appContext);
            }
        });
    }

    public static synchronized void registerLiveObserver(Context context) {
        Context appContext = context.getApplicationContext();
        if (!isEnabled(appContext) || !hasReadSmsPermission(appContext)) return;
        if (liveObserver != null) return;

        liveObserver = new ContentObserver(MAIN_HANDLER) {
            @Override
            public void onChange(boolean selfChange) {
                onChange(selfChange, null);
            }

            @Override
            public void onChange(boolean selfChange, Uri uri) {
                super.onChange(selfChange, uri);
                triggerObserverScan(appContext);
            }
        };
        try {
            appContext.getContentResolver().registerContentObserver(
                    Telephony.Sms.CONTENT_URI, true, liveObserver);
            appContext.getContentResolver().registerContentObserver(
                    Telephony.MmsSms.CONTENT_URI, true, liveObserver);
        } catch (Exception ignored) {
            liveObserver = null;
        }
    }

    private static void triggerObserverScan(Context appContext) {
        EXECUTOR.execute(() -> {
            ensureInitialized(appContext);
            checkForDeliveryReports(appContext);
            if (hasRecentPendingSms(appContext)) {
                startLiveBurstPolling(appContext);
            }
        });
    }

    private static synchronized void startLiveBurstPolling(Context appContext) {
        remainingLivePolls = MAX_LIVE_POLL_ATTEMPTS;
        if (pendingFollowUpRunnable != null) {
            MAIN_HANDLER.removeCallbacks(pendingFollowUpRunnable);
        }
        pendingFollowUpRunnable = new Runnable() {
            @Override
            public void run() {
                EXECUTOR.execute(() -> {
                    if (!isEnabled(appContext) || !hasReadSmsPermission(appContext)) {
                        stopLiveBurstPolling();
                        return;
                    }
                    checkForDeliveryReports(appContext);
                    synchronized (DeliveryReportTracker.class) {
                        if (remainingLivePolls > 0 && hasRecentPendingSms(appContext)) {
                            remainingLivePolls--;
                            if (pendingFollowUpRunnable != null) {
                                MAIN_HANDLER.postDelayed(
                                        pendingFollowUpRunnable, LIVE_POLL_INTERVAL_MS);
                            }
                        } else {
                            remainingLivePolls = 0;
                        }
                    }
                });
            }
        };
        MAIN_HANDLER.postDelayed(pendingFollowUpRunnable, LIVE_POLL_INTERVAL_MS);
    }

    private static synchronized void stopLiveBurstPolling() {
        remainingLivePolls = 0;
        if (pendingFollowUpRunnable != null) {
            MAIN_HANDLER.removeCallbacks(pendingFollowUpRunnable);
            pendingFollowUpRunnable = null;
        }
    }

    public static synchronized void unregisterLiveObserver(Context context) {
        stopLiveBurstPolling();
        if (liveObserver == null) return;
        try {
            context.getApplicationContext().getContentResolver()
                    .unregisterContentObserver(liveObserver);
        } catch (Exception ignored) {
            // Ignore cleanup failure
        }
        liveObserver = null;
    }

    public static synchronized boolean isLiveObserverActive() {
        return liveObserver != null;
    }

    public static synchronized void ensureInitialized(Context context) {
        if (!hasReadSmsPermission(context)) return;
        SharedPreferences p = prefs(context);
        if (p.getBoolean(KEY_INITIALIZED, false)) return;

        Map<Long, Integer> statusSnapshot = new LinkedHashMap<>();
        Map<Long, Long> deliveryDateSnapshot = new LinkedHashMap<>();
        Set<Long> alreadyCompleted = new LinkedHashSet<>();
        long maxId = 0L;

        try (Cursor cursor = context.getContentResolver().query(
                Telephony.Sms.CONTENT_URI,
                null,
                OUTGOING_SELECTION,
                null,
                Telephony.Sms._ID + " DESC")) {
            if (cursor != null) {
                int idIdx = cursor.getColumnIndex(Telephony.Sms._ID);
                int statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS);
                int deliveryDateIdx = findFirstColumn(cursor, "delivery_date", "report_date");
                int deliveryCountIdx = findFirstColumn(cursor, "d_rpt_cnt", "deliv_rpt");

                int count = 0;
                while (cursor.moveToNext() && count < SCAN_LIMIT) {
                    if (idIdx < 0) break;
                    long id = cursor.getLong(idIdx);
                    int status = statusIdx >= 0 ? cursor.getInt(statusIdx) : Telephony.Sms.STATUS_NONE;
                    long oemDeliveryVal = readOemDeliveryMarker(cursor, deliveryDateIdx, deliveryCountIdx);

                    if (id > maxId) maxId = id;
                    statusSnapshot.put(id, status);
                    if (oemDeliveryVal > 0L) {
                        deliveryDateSnapshot.put(id, oemDeliveryVal);
                    }
                    if (status == Telephony.Sms.STATUS_COMPLETE
                            || status >= Telephony.Sms.STATUS_FAILED
                            || oemDeliveryVal > 0L) {
                        alreadyCompleted.add(id);
                    }
                    count++;
                }
            }
        } catch (Exception ignored) {
            return;
        }

        p.edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putLong(KEY_BASELINE_MAX_ID, maxId)
                .putString(KEY_STATUS_MAP, intMapToJson(statusSnapshot))
                .putString(KEY_DELIVERY_DATE_MAP, longMapToJson(deliveryDateSnapshot))
                .putString(KEY_NOTIFIED_IDS, setToJson(alreadyCompleted))
                .apply();
    }

    public static synchronized boolean checkForDeliveryReports(Context context) {
        if (!isEnabled(context) || !hasReadSmsPermission(context)) return false;
        SharedPreferences p = prefs(context);
        if (!p.getBoolean(KEY_INITIALIZED, false)) {
            ensureInitialized(context);
            return false;
        }

        long baselineMaxId = p.getLong(KEY_BASELINE_MAX_ID, 0L);
        Map<Long, Integer> lastKnown = jsonToIntMap(p.getString(KEY_STATUS_MAP, "{}"));
        Map<Long, Long> lastDeliveryDates = jsonToLongMap(p.getString(KEY_DELIVERY_DATE_MAP, "{}"));
        Set<Long> notifiedIds = jsonToSet(p.getString(KEY_NOTIFIED_IDS, "[]"));
        long now = System.currentTimeMillis();
        boolean notifiedAny = false;

        try (Cursor cursor = context.getContentResolver().query(
                Telephony.Sms.CONTENT_URI,
                null,
                OUTGOING_SELECTION,
                null,
                Telephony.Sms._ID + " DESC")) {
            if (cursor == null) return false;

            int idIdx = cursor.getColumnIndex(Telephony.Sms._ID);
            int addressIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS);
            int bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY);
            int statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS);
            int dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE);
            int dateSentIdx = cursor.getColumnIndex(Telephony.Sms.DATE_SENT);
            int deliveryDateIdx = findFirstColumn(cursor, "delivery_date", "report_date");
            int deliveryCountIdx = findFirstColumn(cursor, "d_rpt_cnt", "deliv_rpt");

            int scanned = 0;
            while (cursor.moveToNext() && scanned < SCAN_LIMIT) {
                if (idIdx < 0) break;
                scanned++;
                long id = cursor.getLong(idIdx);
                String address = addressIdx >= 0 ? cursor.getString(addressIdx) : "";
                String body = bodyIdx >= 0 ? cursor.getString(bodyIdx) : "";
                int status = statusIdx >= 0 ? cursor.getInt(statusIdx) : Telephony.Sms.STATUS_NONE;
                long date = dateIdx >= 0 ? normalizeTimestamp(cursor.getLong(dateIdx)) : 0L;
                long dateSent = dateSentIdx >= 0 ? normalizeTimestamp(cursor.getLong(dateSentIdx)) : 0L;
                long bestDate = Math.max(date, dateSent);
                long oemDeliveryVal = readOemDeliveryMarker(cursor, deliveryDateIdx, deliveryCountIdx);

                Integer previousStatus = lastKnown.get(id);
                Long prevDeliveryVal = lastDeliveryDates.get(id);
                boolean transitionedFromNonFinal = previousStatus != null
                        && previousStatus != Telephony.Sms.STATUS_COMPLETE
                        && previousStatus < Telephony.Sms.STATUS_FAILED;
                boolean oemMarkerAppeared = oemDeliveryVal > 0L
                        && (prevDeliveryVal == null || prevDeliveryVal <= 0L);
                boolean isNewSinceInit = previousStatus == null && id > baselineMaxId;
                boolean isBrandNewRecent = previousStatus == null
                        && bestDate > 0
                        && Math.abs(now - bestDate) <= RECENT_WINDOW_MS;

                boolean delivered = (status == Telephony.Sms.STATUS_COMPLETE) || oemMarkerAppeared;
                boolean failed = !delivered && (status >= Telephony.Sms.STATUS_FAILED);

                if ((delivered || failed)
                        && !notifiedIds.contains(id)
                        && (transitionedFromNonFinal || oemMarkerAppeared
                                || isNewSinceInit || isBrandNewRecent)) {
                    if (!wasRecentlyNotified(5000L)) {
                        boolean shown = SmsNotifications.showDeliveryReport(
                                context, address, body, delivered);
                        if (shown) {
                            notifiedIds.add(id);
                            lastNotifiedElapsedMs = System.currentTimeMillis();
                            recordLastReport(p, address, delivered);
                            notifiedAny = true;
                        }
                    } else {
                        notifiedIds.add(id);
                    }
                }

                lastKnown.put(id, status);
                if (oemDeliveryVal > 0L) {
                    lastDeliveryDates.put(id, oemDeliveryVal);
                }
            }
        } catch (Exception ignored) {
            return false;
        }

        trimIntMap(lastKnown, MAX_TRACKED_IDS);
        trimLongMap(lastDeliveryDates, MAX_TRACKED_IDS);
        trimSet(notifiedIds, MAX_TRACKED_IDS);

        p.edit()
                .putString(KEY_STATUS_MAP, intMapToJson(lastKnown))
                .putString(KEY_DELIVERY_DATE_MAP, longMapToJson(lastDeliveryDates))
                .putString(KEY_NOTIFIED_IDS, setToJson(notifiedIds))
                .apply();
        return notifiedAny;
    }

    public static boolean hasRecentPendingSms(Context context) {
        if (!hasReadSmsPermission(context)) return false;
        long now = System.currentTimeMillis();
        String[] projection = new String[]{
                Telephony.Sms.STATUS,
                Telephony.Sms.DATE
        };
        try (Cursor cursor = context.getContentResolver().query(
                Telephony.Sms.CONTENT_URI,
                projection,
                OUTGOING_SELECTION,
                null,
                Telephony.Sms._ID + " DESC")) {
            if (cursor == null) return false;
            int checked = 0;
            while (cursor.moveToNext() && checked < 8) {
                checked++;
                int status = cursor.getInt(0);
                long date = normalizeTimestamp(cursor.getLong(1));
                boolean recent = date > 0 && Math.abs(now - date) <= PENDING_FOLLOWUP_WINDOW_MS;
                if (recent && status != Telephony.Sms.STATUS_COMPLETE
                        && status < Telephony.Sms.STATUS_FAILED) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }

    public static Diagnostics getDiagnostics(Context context) {
        Context appContext = context.getApplicationContext();
        boolean hasReadSms = hasReadSmsPermission(appContext);
        boolean enabled = isEnabled(appContext);
        boolean liveActive = isLiveObserverActive();
        boolean fgsActive = DeliveryMonitorService.isRunning();
        boolean listenerActive = SmsNotificationListener.isConnected();
        boolean jobScheduled = SmsDeliveryJobService.isScheduled(appContext);

        SharedPreferences p = prefs(appContext);
        long lastTime = p.getLong(KEY_LAST_REPORT_TIME, 0L);
        String lastRecipient = p.getString(KEY_LAST_REPORT_RECIPIENT, "");
        boolean lastDelivered = p.getBoolean(KEY_LAST_REPORT_DELIVERED, true);

        int latestStatus = Telephony.Sms.STATUS_NONE;
        boolean hasOutgoing = false;
        if (hasReadSms) {
            try (Cursor cursor = appContext.getContentResolver().query(
                    Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.STATUS},
                    OUTGOING_SELECTION,
                    null,
                    Telephony.Sms._ID + " DESC")) {
                if (cursor != null && cursor.moveToFirst()) {
                    hasOutgoing = true;
                    latestStatus = cursor.getInt(0);
                }
            } catch (Exception ignored) {
                // Keep defaults
            }
        }

        return new Diagnostics(
                hasReadSms,
                enabled,
                liveActive,
                fgsActive,
                listenerActive,
                jobScheduled,
                latestStatus,
                hasOutgoing,
                lastTime,
                lastRecipient,
                lastDelivered
        );
    }

    private static int findFirstColumn(Cursor cursor, String... names) {
        for (String name : names) {
            int idx = cursor.getColumnIndex(name);
            if (idx >= 0) return idx;
        }
        return -1;
    }

    private static long readOemDeliveryMarker(Cursor cursor, int dateIdx, int countIdx) {
        if (dateIdx >= 0) {
            try {
                long v = cursor.getLong(dateIdx);
                if (v > 0L) return v;
            } catch (Exception ignored) {
                // Ignore non-numeric column
            }
        }
        if (countIdx >= 0) {
            try {
                long v = cursor.getLong(countIdx);
                if (v > 0L) return v;
            } catch (Exception ignored) {
                // Ignore non-numeric column
            }
        }
        return 0L;
    }

    private static void recordLastReport(
            SharedPreferences p, String recipient, boolean delivered) {
        p.edit()
                .putLong(KEY_LAST_REPORT_TIME, System.currentTimeMillis())
                .putString(KEY_LAST_REPORT_RECIPIENT, recipient == null ? "" : recipient)
                .putBoolean(KEY_LAST_REPORT_DELIVERED, delivered)
                .apply();
    }

    private static long normalizeTimestamp(long raw) {
        if (raw <= 0L) return 0L;
        if (raw < 10_000_000_000L) {
            return raw * 1000L;
        }
        return raw;
    }

    private static boolean hasReadSmsPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String intMapToJson(Map<Long, Integer> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<Long, Integer> entry : map.entrySet()) {
            try {
                obj.put(String.valueOf(entry.getKey()), entry.getValue());
            } catch (JSONException ignored) {
                // Skip invalid entry
            }
        }
        return obj.toString();
    }

    private static Map<Long, Integer> jsonToIntMap(String json) {
        Map<Long, Integer> map = new LinkedHashMap<>();
        if (json == null || json.isEmpty()) return map;
        try {
            JSONObject obj = new JSONObject(json);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                try {
                    long id = Long.parseLong(k);
                    int status = obj.optInt(k, Telephony.Sms.STATUS_NONE);
                    map.put(id, status);
                } catch (NumberFormatException ignored) {
                    // Skip non-numeric key
                }
            }
        } catch (JSONException ignored) {
            // Return empty map
        }
        return map;
    }

    private static String longMapToJson(Map<Long, Long> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<Long, Long> entry : map.entrySet()) {
            try {
                obj.put(String.valueOf(entry.getKey()), entry.getValue());
            } catch (JSONException ignored) {
                // Skip invalid entry
            }
        }
        return obj.toString();
    }

    private static Map<Long, Long> jsonToLongMap(String json) {
        Map<Long, Long> map = new LinkedHashMap<>();
        if (json == null || json.isEmpty()) return map;
        try {
            JSONObject obj = new JSONObject(json);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                try {
                    long id = Long.parseLong(k);
                    long val = obj.optLong(k, 0L);
                    map.put(id, val);
                } catch (NumberFormatException ignored) {
                    // Skip non-numeric key
                }
            }
        } catch (JSONException ignored) {
            // Return empty map
        }
        return map;
    }

    private static String setToJson(Set<Long> ids) {
        JSONArray array = new JSONArray();
        for (Long id : ids) {
            array.put(id);
        }
        return array.toString();
    }

    private static Set<Long> jsonToSet(String json) {
        Set<Long> set = new LinkedHashSet<>();
        if (json == null || json.isEmpty()) return set;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                long value = array.optLong(i, -1L);
                if (value >= 0L) set.add(value);
            }
        } catch (JSONException ignored) {
            // Return empty set
        }
        return set;
    }

    private static void trimIntMap(Map<Long, Integer> map, int maxSize) {
        if (map.size() <= maxSize) return;
        List<Long> keys = new ArrayList<>(map.keySet());
        int removeCount = keys.size() - maxSize;
        for (int i = 0; i < removeCount; i++) {
            map.remove(keys.get(i));
        }
    }

    private static void trimLongMap(Map<Long, Long> map, int maxSize) {
        if (map.size() <= maxSize) return;
        List<Long> keys = new ArrayList<>(map.keySet());
        int removeCount = keys.size() - maxSize;
        for (int i = 0; i < removeCount; i++) {
            map.remove(keys.get(i));
        }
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
