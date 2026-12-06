package com.example.smsnotificationfilter.filter;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Tracks local counts of suppressed promotional SMS messages.
 * No message content or sender details are stored.
 */
public final class BlockedStats {
    private static final String PREFS_NAME = "sms_blocked_stats_prefs";
    private static final String KEY_TOTAL = "total_blocked";
    private static final String KEY_TODAY_COUNT = "today_blocked";
    private static final String KEY_TODAY_DATE = "today_date";

    public static final class Snapshot {
        public final long totalBlocked;
        public final int todayBlocked;

        public Snapshot(long totalBlocked, int todayBlocked) {
            this.totalBlocked = totalBlocked;
            this.todayBlocked = todayBlocked;
        }
    }

    private BlockedStats() {}

    public static synchronized void recordBlocked(Context context) {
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
                .apply();
    }

    public static synchronized Snapshot getSnapshot(Context context) {
        SharedPreferences prefs = prefs(context);
        long total = prefs.getLong(KEY_TOTAL, 0L);
        String today = currentDateKey();
        String storedDate = prefs.getString(KEY_TODAY_DATE, "");
        int todayCount = today.equals(storedDate) ? prefs.getInt(KEY_TODAY_COUNT, 0) : 0;
        return new Snapshot(total, todayCount);
    }

    public static synchronized void reset(Context context) {
        prefs(context).edit()
                .putLong(KEY_TOTAL, 0L)
                .putInt(KEY_TODAY_COUNT, 0)
                .putString(KEY_TODAY_DATE, currentDateKey())
                .apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String currentDateKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }
}
