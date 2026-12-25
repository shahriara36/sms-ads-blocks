package com.example.smsnotificationfilter.filter;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Tracks local counts and last blocked timestamp/rule of suppressed promotional SMS.
 * No message content or sender details are stored.
 */
public final class BlockedStats {
    private static final String PREFS_NAME = "sms_blocked_stats_prefs";
    private static final String KEY_TOTAL = "total_blocked";
    private static final String KEY_TODAY_COUNT = "today_blocked";
    private static final String KEY_TODAY_DATE = "today_date";
    private static final String KEY_LAST_TIME = "last_blocked_time";
    private static final String KEY_LAST_RULE = "last_blocked_rule";

    public static final class Snapshot {
        public final long totalBlocked;
        public final int todayBlocked;
        public final long lastBlockedTimeMs;
        public final String lastBlockedRule;

        public Snapshot(long totalBlocked, int todayBlocked,
                        long lastBlockedTimeMs, String lastBlockedRule) {
            this.totalBlocked = totalBlocked;
            this.todayBlocked = todayBlocked;
            this.lastBlockedTimeMs = lastBlockedTimeMs;
            this.lastBlockedRule = lastBlockedRule == null ? "" : lastBlockedRule;
        }
    }

    private BlockedStats() {}

    public static void recordBlocked(Context context) {
        recordBlocked(context, "");
    }

    public static synchronized void recordBlocked(Context context, String matchedRule) {
        SharedPreferences prefs = prefs(context);
        String today = currentDateKey();
        long total = prefs.getLong(KEY_TOTAL, 0L) + 1L;
        String storedDate = prefs.getString(KEY_TODAY_DATE, "");
        int todayCount = today.equals(storedDate)
                ? prefs.getInt(KEY_TODAY_COUNT, 0) + 1
                : 1;

        prefs.edit()
                .putLong(KEY_TOTAL, total)
                .putInt(KEY_TODAY_COUNT, todayCount)
                .putString(KEY_TODAY_DATE, today)
                .putLong(KEY_LAST_TIME, System.currentTimeMillis())
                .putString(KEY_LAST_RULE, matchedRule == null ? "" : matchedRule)
                .apply();
    }

    public static synchronized Snapshot getSnapshot(Context context) {
        SharedPreferences prefs = prefs(context);
        long total = prefs.getLong(KEY_TOTAL, 0L);
        String today = currentDateKey();
        String storedDate = prefs.getString(KEY_TODAY_DATE, "");
        int todayCount = today.equals(storedDate) ? prefs.getInt(KEY_TODAY_COUNT, 0) : 0;
        long lastTime = prefs.getLong(KEY_LAST_TIME, 0L);
        String lastRule = prefs.getString(KEY_LAST_RULE, "");
        return new Snapshot(total, todayCount, lastTime, lastRule);
    }

    public static synchronized void reset(Context context) {
        prefs(context).edit()
                .putLong(KEY_TOTAL, 0L)
                .putInt(KEY_TODAY_COUNT, 0)
                .putString(KEY_TODAY_DATE, currentDateKey())
                .putLong(KEY_LAST_TIME, 0L)
                .putString(KEY_LAST_RULE, "")
                .apply();
    }

    public static void registerListener(
            Context context, SharedPreferences.OnSharedPreferenceChangeListener listener) {
        if (listener == null) return;
        prefs(context).registerOnSharedPreferenceChangeListener(listener);
    }

    public static void unregisterListener(
            Context context, SharedPreferences.OnSharedPreferenceChangeListener listener) {
        if (listener == null) return;
        prefs(context).unregisterOnSharedPreferenceChangeListener(listener);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String currentDateKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }
}
