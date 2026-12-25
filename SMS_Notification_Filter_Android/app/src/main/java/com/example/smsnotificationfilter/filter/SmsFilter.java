package com.example.smsnotificationfilter.filter;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Customizable text filter backed by SharedPreferences.
 * Every rule checked during SMS filtering is transparently exposed in the app UI.
 * Messages are never deleted, modified, logged, or transmitted.
 */
public final class SmsFilter {
    private static final String PREFS_NAME = "sms_filter_prefs";
    private static final String KEY_INITIALIZED = "rules_initialized_v2";
    private static final String KEY_COLON_DEFAULTS_MIGRATED = "colon_defaults_migrated_v1";
    private static final String KEY_ALL_DEFAULTS_V3 = "all_defaults_migrated_v3";
    private static final String KEY_RULES = "rules_json";
    private static final String LEGACY_KEY_KEYWORDS = "keywords_json";

    private static final List<String> BASE_DEFAULT_KEYWORDS = Arrays.asList(
            "لغو11", "لغو 11", "لغو۱۱", "لغو ۱۱"
    );
    private static final List<String> COLON_DEFAULT_KEYWORDS = Arrays.asList(
            "لغو:۱۱", "لغو :۱۱", "لغو: ۱۱", "لغو : ۱۱",
            "لغو:11", "لغو :11", "لغو: 11", "لغو : 11"
    );
    private static final List<String> DEFAULT_KEYWORDS = buildDefaultKeywordList();

    public static final class FilterRule {
        public final String text;
        public final boolean enabled;
        public final boolean defaultRule;

        public FilterRule(String text, boolean enabled) {
            this(text, enabled, false);
        }

        public FilterRule(String text, boolean enabled, boolean defaultRule) {
            this.text = text;
            this.enabled = enabled;
            this.defaultRule = defaultRule;
        }
    }

    private SmsFilter() {}

    public static int getDefaultRuleCount() {
        return DEFAULT_KEYWORDS.size();
    }

    public static synchronized List<FilterRule> getRules(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
            List<FilterRule> initial = buildDefaultRules();
            String legacyJson = prefs.getString(LEGACY_KEY_KEYWORDS, null);
            if (legacyJson != null) {
                mergeLegacyKeywords(initial, legacyJson);
            }
            saveRules(prefs, initial);
            prefs.edit()
                    .putBoolean(KEY_COLON_DEFAULTS_MIGRATED, true)
                    .putBoolean(KEY_ALL_DEFAULTS_V3, true)
                    .apply();
            return initial;
        }

        List<FilterRule> result = new ArrayList<>();
        String json = prefs.getString(KEY_RULES, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj != null) {
                    String text = obj.optString("text", "");
                    boolean enabled = obj.optBoolean("enabled", true);
                    boolean defaultRule = obj.optBoolean("defaultRule", isDefaultKeyword(text));
                    if (!text.isEmpty()) {
                        result.add(new FilterRule(text, enabled, defaultRule));
                    }
                } else {
                    String legacyText = array.optString(i, "");
                    if (!legacyText.isEmpty()) {
                        result.add(new FilterRule(legacyText, true,
                                isDefaultKeyword(legacyText)));
                    }
                }
            }
        } catch (JSONException ignored) {
            return buildDefaultRules();
        }

        boolean needsSave = false;
        if (!prefs.getBoolean(KEY_COLON_DEFAULTS_MIGRATED, false)) {
            mergeDefaults(result, COLON_DEFAULT_KEYWORDS);
            needsSave = true;
        }
        if (!prefs.getBoolean(KEY_ALL_DEFAULTS_V3, false)) {
            mergeDefaults(result, DEFAULT_KEYWORDS);
            needsSave = true;
        }
        if (needsSave) {
            saveRules(prefs, result);
            prefs.edit()
                    .putBoolean(KEY_COLON_DEFAULTS_MIGRATED, true)
                    .putBoolean(KEY_ALL_DEFAULTS_V3, true)
                    .apply();
        }
        return result;
    }

    public static synchronized boolean addRule(Context context, String rawKeyword) {
        if (rawKeyword == null) return false;
        String keyword = rawKeyword.trim();
        if (keyword.isEmpty()) return false;

        List<FilterRule> rules = getRules(context);
        String normalizedNew = keyword.toLowerCase(Locale.ROOT);
        for (FilterRule existing : rules) {
            if (existing.text.toLowerCase(Locale.ROOT).equals(normalizedNew)) {
                return false;
            }
        }

        rules.add(0, new FilterRule(keyword, true, isDefaultKeyword(keyword)));
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        saveRules(prefs, rules);
        return true;
    }

    public static synchronized boolean setRuleEnabled(Context context, String text, boolean enabled) {
        if (text == null) return false;
        List<FilterRule> rules = getRules(context);
        boolean changed = false;
        for (int i = 0; i < rules.size(); i++) {
            FilterRule rule = rules.get(i);
            if (rule.text.equals(text)) {
                rules.set(i, new FilterRule(rule.text, enabled, rule.defaultRule));
                changed = true;
                break;
            }
        }
        if (changed) {
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            saveRules(prefs, rules);
        }
        return changed;
    }

    public static synchronized boolean removeRule(Context context, String text) {
        if (text == null) return false;
        List<FilterRule> rules = getRules(context);
        boolean removed = false;
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).text.equals(text)) {
                rules.remove(i);
                removed = true;
                break;
            }
        }
        if (removed) {
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            saveRules(prefs, rules);
        }
        return removed;
    }

    public static synchronized int restoreDefaultRules(Context context) {
        List<FilterRule> rules = getRules(context);
        int restoredCount = 0;
        for (String keyword : DEFAULT_KEYWORDS) {
            boolean found = false;
            String normalized = keyword.toLowerCase(Locale.ROOT);
            for (int i = 0; i < rules.size(); i++) {
                FilterRule rule = rules.get(i);
                if (rule.text.toLowerCase(Locale.ROOT).equals(normalized)) {
                    found = true;
                    if (!rule.enabled) {
                        rules.set(i, new FilterRule(rule.text, true, true));
                        restoredCount++;
                    }
                    break;
                }
            }
            if (!found) {
                rules.add(new FilterRule(keyword, true, true));
                restoredCount++;
            }
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        saveRules(prefs, rules);
        prefs.edit()
                .putBoolean(KEY_COLON_DEFAULTS_MIGRATED, true)
                .putBoolean(KEY_ALL_DEFAULTS_V3, true)
                .apply();
        return restoredCount;
    }

    public static boolean shouldSuppress(Context context, String messageBody) {
        return findMatchingRule(context, messageBody) != null;
    }

    public static boolean shouldSuppress(String messageBody, List<FilterRule> rules) {
        return findMatchingRule(messageBody, rules) != null;
    }

    public static FilterRule findMatchingRule(Context context, String messageBody) {
        return findMatchingRule(messageBody, getRules(context));
    }

    public static FilterRule findMatchingRule(String messageBody, List<FilterRule> rules) {
        if (messageBody == null || rules == null || rules.isEmpty()) {
            return null;
        }
        String normalizedBody = messageBody.toLowerCase(Locale.ROOT);
        for (FilterRule rule : rules) {
            if (rule != null && rule.enabled && rule.text != null && !rule.text.isEmpty()
                    && normalizedBody.contains(rule.text.toLowerCase(Locale.ROOT))) {
                return rule;
            }
        }
        return null;
    }

    private static List<String> buildDefaultKeywordList() {
        List<String> keywords = new ArrayList<>(BASE_DEFAULT_KEYWORDS);
        keywords.addAll(COLON_DEFAULT_KEYWORDS);
        return keywords;
    }

    private static boolean isDefaultKeyword(String text) {
        if (text == null) return false;
        for (String keyword : DEFAULT_KEYWORDS) {
            if (keyword.equals(text)) return true;
        }
        return false;
    }

    private static List<FilterRule> buildDefaultRules() {
        List<FilterRule> defaults = new ArrayList<>();
        for (String keyword : DEFAULT_KEYWORDS) {
            defaults.add(new FilterRule(keyword, true, true));
        }
        return defaults;
    }

    private static void mergeDefaults(List<FilterRule> rules, List<String> keywords) {
        for (String keyword : keywords) {
            boolean exists = false;
            String normalized = keyword.toLowerCase(Locale.ROOT);
            for (FilterRule rule : rules) {
                if (rule.text.toLowerCase(Locale.ROOT).equals(normalized)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                rules.add(new FilterRule(keyword, true, true));
            }
        }
    }

    private static void mergeLegacyKeywords(List<FilterRule> target, String legacyJson) {
        try {
            JSONArray array = new JSONArray(legacyJson);
            for (int i = 0; i < array.length(); i++) {
                String value = array.optString(i, "").trim();
                if (value.isEmpty()) continue;
                boolean exists = false;
                String normalized = value.toLowerCase(Locale.ROOT);
                for (FilterRule rule : target) {
                    if (rule.text.toLowerCase(Locale.ROOT).equals(normalized)) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    target.add(new FilterRule(value, true, isDefaultKeyword(value)));
                }
            }
        } catch (JSONException ignored) {
            // Ignore malformed legacy data and keep defaults
        }
    }

    private static void saveRules(SharedPreferences prefs, List<FilterRule> rules) {
        JSONArray array = new JSONArray();
        for (FilterRule rule : rules) {
            JSONObject obj = new JSONObject();
            try {
                obj.put("text", rule.text);
                obj.put("enabled", rule.enabled);
                obj.put("defaultRule", rule.defaultRule);
                array.put(obj);
            } catch (JSONException ignored) {
                // Skip invalid entry
            }
        }
        prefs.edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putString(KEY_RULES, array.toString())
                .apply();
    }
}
