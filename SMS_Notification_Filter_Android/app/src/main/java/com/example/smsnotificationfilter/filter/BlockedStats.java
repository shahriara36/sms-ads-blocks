package com.example.smsnotificationfilter.filter;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tracks local counts, Jalali monthly history, and last blocked timestamp/rule
 * of suppressed promotional SMS. No message content or sender details are stored.
 */
public final class BlockedStats {
    private static final String PREFS_NAME = "sms_blocked_stats_prefs";
    private static final String KEY_TOTAL = "total_blocked";
    private static final String KEY_TODAY_COUNT = "today_blocked";
    private static final String KEY_TODAY_DATE = "today_date";
    private static final String KEY_LAST_TIME = "last_blocked_time";
    private static final String KEY_LAST_RULE = "last_blocked_rule";
    private static final String KEY_MONTHLY_COUNTS = "monthly_blocked_json_v1";
    private static final int MAX_STORED_MONTHS = 36;

    private static final String[] JALALI_MONTH_NAMES = new String[]{
            "فروردین", "اردیبهشت", "خرداد",
            "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر",
            "دی", "بهمن", "اسفند"
    };

    private static final String[] JALALI_MONTH_SHORT = new String[]{
            "فرو", "ارد", "خرد",
            "تیر", "مرد", "شهر",
            "مهر", "آبا", "آذر",
            "دی", "بهم", "اسف"
    };

    public static final class MonthlyEntry {
        public final String key;
        public final int jalaliYear;
        public final int jalaliMonth;
        public final String fullName;
        public final String shortName;
        public final int count;
        public final boolean currentMonth;

        public MonthlyEntry(String key, int jalaliYear, int jalaliMonth,
                            String fullName, String shortName,
                            int count, boolean currentMonth) {
            this.key = key;
            this.jalaliYear = jalaliYear;
            this.jalaliMonth = jalaliMonth;
            this.fullName = fullName;
            this.shortName = shortName;
            this.count = count;
            this.currentMonth = currentMonth;
        }
    }

    public static final class Snapshot {
        public final long totalBlocked;
        public final int todayBlocked;
        public final int thisMonthBlocked;
        public final long lastBlockedTimeMs;
        public final String lastBlockedRule;

        public Snapshot(long totalBlocked, int todayBlocked, int thisMonthBlocked,
                        long lastBlockedTimeMs, String lastBlockedRule) {
            this.totalBlocked = totalBlocked;
            this.todayBlocked = todayBlocked;
            this.thisMonthBlocked = thisMonthBlocked;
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

        Map<String, Integer> monthly = loadMonthlyMap(prefs, total - 1L, today.equals(storedDate)
                ? prefs.getInt(KEY_TODAY_COUNT, 0) : 0);
        String monthKey = currentJalaliMonthKey();
        int currentMonthCount = monthly.containsKey(monthKey) ? monthly.get(monthKey) + 1 : 1;
        monthly.put(monthKey, currentMonthCount);
        trimMonthlyMap(monthly);

        prefs.edit()
                .putLong(KEY_TOTAL, total)
                .putInt(KEY_TODAY_COUNT, todayCount)
                .putString(KEY_TODAY_DATE, today)
                .putLong(KEY_LAST_TIME, System.currentTimeMillis())
                .putString(KEY_LAST_RULE, matchedRule == null ? "" : matchedRule)
                .putString(KEY_MONTHLY_COUNTS, monthlyMapToJson(monthly))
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

        Map<String, Integer> monthly = loadMonthlyMap(prefs, total, todayCount);
        String currentMonthKey = currentJalaliMonthKey();
        int thisMonthCount = monthly.containsKey(currentMonthKey)
                ? monthly.get(currentMonthKey) : 0;

        return new Snapshot(total, todayCount, thisMonthCount, lastTime, lastRule);
    }

    /**
     * Returns the last {@code monthCount} Jalali months ordered chronologically
     * from oldest (index 0) to current month (index monthCount - 1).
     */
    public static synchronized List<MonthlyEntry> getMonthlySeries(Context context, int monthCount) {
        int safeCount = Math.max(1, Math.min(24, monthCount));
        SharedPreferences prefs = prefs(context);
        long total = prefs.getLong(KEY_TOTAL, 0L);
        String today = currentDateKey();
        String storedDate = prefs.getString(KEY_TODAY_DATE, "");
        int todayCount = today.equals(storedDate) ? prefs.getInt(KEY_TODAY_COUNT, 0) : 0;
        Map<String, Integer> monthly = loadMonthlyMap(prefs, total, todayCount);

        int[] nowJalali = currentJalaliDate();
        int curYear = nowJalali[0];
        int curMonth = nowJalali[1];

        List<MonthlyEntry> result = new ArrayList<>(safeCount);
        for (int offset = safeCount - 1; offset >= 0; offset--) {
            int y = curYear;
            int m = curMonth - offset;
            while (m <= 0) {
                m += 12;
                y--;
            }
            String key = formatMonthKey(y, m);
            int count = monthly.containsKey(key) ? monthly.get(key) : 0;
            String fullName = JALALI_MONTH_NAMES[m - 1];
            String shortName = JALALI_MONTH_SHORT[m - 1];
            result.add(new MonthlyEntry(key, y, m, fullName, shortName, count, offset == 0));
        }
        return result;
    }

    public static synchronized void reset(Context context) {
        prefs(context).edit()
                .putLong(KEY_TOTAL, 0L)
                .putInt(KEY_TODAY_COUNT, 0)
                .putString(KEY_TODAY_DATE, currentDateKey())
                .putLong(KEY_LAST_TIME, 0L)
                .putString(KEY_LAST_RULE, "")
                .putString(KEY_MONTHLY_COUNTS, "{}")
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

    private static Map<String, Integer> loadMonthlyMap(
            SharedPreferences prefs, long existingTotal, int existingToday) {
        String raw = prefs.getString(KEY_MONTHLY_COUNTS, null);
        Map<String, Integer> map = new LinkedHashMap<>();
        if (raw == null) {
            // Migrate any pre-existing blocked count into the current month on first upgrade
            int seed = existingToday > 0
                    ? existingToday
                    : (int) Math.min(existingTotal, Integer.MAX_VALUE);
            if (seed > 0) {
                String curKey = currentJalaliMonthKey();
                map.put(curKey, seed);
                prefs.edit().putString(KEY_MONTHLY_COUNTS, monthlyMapToJson(map)).apply();
            }
            return map;
        }
        if (raw.isEmpty()) return map;
        try {
            JSONObject obj = new JSONObject(raw);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                int val = obj.optInt(key, 0);
                if (val >= 0) {
                    map.put(key, val);
                }
            }
        } catch (JSONException ignored) {
            // Return empty map on malformed JSON
        }
        return map;
    }

    private static String monthlyMapToJson(Map<String, Integer> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, Integer> entry : map.entrySet()) {
            try {
                obj.put(entry.getKey(), entry.getValue());
            } catch (JSONException ignored) {
                // Skip invalid entry
            }
        }
        return obj.toString();
    }

    private static void trimMonthlyMap(Map<String, Integer> map) {
        if (map.size() <= MAX_STORED_MONTHS) return;
        List<String> keys = new ArrayList<>(map.keySet());
        java.util.Collections.sort(keys);
        int removeCount = keys.size() - MAX_STORED_MONTHS;
        for (int i = 0; i < removeCount; i++) {
            map.remove(keys.get(i));
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String currentDateKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private static String currentJalaliMonthKey() {
        int[] j = currentJalaliDate();
        return formatMonthKey(j[0], j[1]);
    }

    private static String formatMonthKey(int year, int month) {
        return String.format(Locale.US, "%04d-%02d", year, month);
    }

    private static int[] currentJalaliDate() {
        Calendar cal = Calendar.getInstance();
        int gy = cal.get(Calendar.YEAR);
        int gm = cal.get(Calendar.MONTH) + 1;
        int gd = cal.get(Calendar.DAY_OF_MONTH);
        return gregorianToJalali(gy, gm, gd);
    }

    public static int[] gregorianToJalali(int gy, int gm, int gd) {
        int[] gdm = {0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334};
        int gy2 = (gm > 2) ? (gy + 1) : gy;
        int days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100)
                + ((gy2 + 399) / 400) + gd + gdm[gm - 1];
        int jy = -1595 + (33 * (days / 12053));
        days %= 12053;
        jy += 4 * (days / 1461);
        days %= 1461;
        if (days > 365) {
            jy += (days - 1) / 365;
            days = (days - 1) % 365;
        }
        int jm;
        int jd;
        if (days < 186) {
            jm = 1 + (days / 31);
            jd = 1 + (days % 31);
        } else {
            jm = 7 + ((days - 186) / 30);
            jd = 1 + ((days - 186) % 30);
        }
        return new int[]{jy, jm, jd};
    }
}
