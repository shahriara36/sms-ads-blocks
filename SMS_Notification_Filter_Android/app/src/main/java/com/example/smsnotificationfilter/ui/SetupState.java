package com.example.smsnotificationfilter.ui;

import com.example.smsnotificationfilter.notification.SmsNotifications;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.provider.Telephony;

/**
 * Central place for checking which setup requirements are satisfied.
 * Used by both the step-by-step setup wizard and the main screen.
 */
public final class SetupState {
    private static final String PREFS_NAME = "sms_setup_prefs";
    private static final String KEY_DEFAULT_SMS_DONE = "default_sms_notif_disabled_v1";

    private SetupState() {}

    public static boolean hasSms(Context c) {
        return c.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasContacts(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasNotificationPermission(Context c) {
        return Build.VERSION.SDK_INT < 33
                || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean notificationsEnabled(Context c) {
        NotificationManager m = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        return hasNotificationPermission(c) && m != null && m.areNotificationsEnabled();
    }

    public static boolean notificationsReady(Context c) {
        return notificationsEnabled(c) && SmsNotifications.isHeadsUpEnabled(c);
    }

    /** Whether the device needs an extra user grant so the screen can be turned on (Android 14+). */
    public static boolean screenWakeStepNeeded() {
        return Build.VERSION.SDK_INT >= 34;
    }

    public static boolean screenWakeReady(Context c) {
        return SmsNotifications.canUseFullScreenIntent(c);
    }

    public static boolean batteryReady(Context c) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    public static boolean hasNotificationAccess(Context c) {
        try {
            String enabled = Settings.Secure.getString(
                    c.getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(c.getPackageName());
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean defaultSmsNotificationsHandled(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_DEFAULT_SMS_DONE, false);
    }

    public static void setDefaultSmsNotificationsHandled(Context c, boolean done) {
        c.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DEFAULT_SMS_DONE, done).apply();
    }

    public static String defaultSmsPackage(Context c) {
        try {
            return Telephony.Sms.getDefaultSmsPackage(c);
        } catch (Exception e) {
            return null;
        }
    }

    public static String defaultSmsAppLabel(Context c) {
        String pkg = defaultSmsPackage(c);
        if (pkg == null || pkg.isEmpty()) return "پیامک‌رسان گوشی";
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(info);
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {
            // Fall back to generic label
        }
        return "پیامک‌رسان گوشی";
    }
}
