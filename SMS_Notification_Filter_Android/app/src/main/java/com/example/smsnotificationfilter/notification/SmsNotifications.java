package com.example.smsnotificationfilter.notification;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.filter.SmsFilter;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.ContactsContract;
import android.provider.Settings;

import java.io.InputStream;
import java.util.concurrent.ThreadLocalRandom;

public final class SmsNotifications {
    private static final String PREFS_NAME = "sms_notification_prefs";
    private static final String KEY_WAKE_SCREEN = "wake_screen_on_sms";
    private static final String KEY_VIBRATION = "vibrate_on_notification";

    private static final String[] LEGACY_CHANNELS = new String[]{
            "allowed_sms_v1",
            "allowed_sms_v2",
            "allowed_sms_v3",
            "allowed_sms_novib_v3",
            "allowed_sms_v4",
            "allowed_sms_novib_v4",
            "sms_delivery_reports_v1",
            "sms_delivery_reports_v2",
            "sms_delivery_reports_v3",
            "sms_delivery_reports_novib_v3",
            "sms_delivery_reports_v4",
            "sms_delivery_reports_novib_v4"
    };

    public static final String CHANNEL_ID = "allowed_sms_v5";
    public static final String CHANNEL_NO_VIB_ID = "allowed_sms_novib_v5";
    public static final String DELIVERY_CHANNEL_ID = "sms_delivery_reports_v5";
    public static final String DELIVERY_NO_VIB_CHANNEL_ID = "sms_delivery_reports_novib_v5";
    public static final String MONITOR_CHANNEL_ID = "sms_monitor_service_v1";

    private static final int CONTACT_PHOTO_MAX_SIZE = 256;
    private static final long WAKE_LOCK_TIMEOUT_MS = 6500L;
    private static final long POST_NOTIFY_VIBRATE_DELAY_MS = 220L;

    private static final long[] SMS_VIBRATION_PATTERN = new long[]{0L, 400L, 150L, 400L};
    private static final int[] SMS_VIBRATION_AMPLITUDES = new int[]{0, 255, 0, 255};
    private static final long[] DELIVERY_VIBRATION_PATTERN = new long[]{0L, 260L, 120L, 260L};
    private static final int[] DELIVERY_VIBRATION_AMPLITUDES = new int[]{0, 255, 0, 255};

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Object WAKE_LOCK_GUARD = new Object();
    private static PowerManager.WakeLock activeWakeLock;

    private SmsNotifications() {}

    public static boolean isWakeScreenEnabled(Context context) {
        return prefs(context).getBoolean(KEY_WAKE_SCREEN, true);
    }

    public static void setWakeScreenEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_WAKE_SCREEN, enabled).apply();
    }

    public static boolean isVibrationEnabled(Context context) {
        return prefs(context).getBoolean(KEY_VIBRATION, true);
    }

    public static void setVibrationEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_VIBRATION, enabled).apply();
        ensureChannel(context);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void ensureChannel(Context context) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;

        for (String legacy : LEGACY_CHANNELS) {
            if (manager.getNotificationChannel(legacy) != null) {
                manager.deleteNotificationChannel(legacy);
            }
        }

        AudioAttributes soundAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        NotificationChannel smsChannel = new NotificationChannel(
                CHANNEL_ID, "پیامک‌های مجاز", NotificationManager.IMPORTANCE_HIGH);
        smsChannel.setDescription("اعلان پیامک‌های غیرتبلیغاتی همراه با پاپ‌آپ، ویبره و روشن شدن صفحه");
        smsChannel.enableVibration(true);
        smsChannel.setVibrationPattern(SMS_VIBRATION_PATTERN);
        if (Build.VERSION.SDK_INT >= 35) {
            smsChannel.setVibrationEffect(VibrationEffect.createWaveform(
                    SMS_VIBRATION_PATTERN, SMS_VIBRATION_AMPLITUDES, -1));
        }
        smsChannel.enableLights(true);
        smsChannel.setShowBadge(true);
        smsChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        smsChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, soundAttributes);
        manager.createNotificationChannel(smsChannel);

        NotificationChannel deliveryChannel = new NotificationChannel(
                DELIVERY_CHANNEL_ID, "گزارش تحویل پیامک", NotificationManager.IMPORTANCE_HIGH);
        deliveryChannel.setDescription("اعلان وضعیت تحویل پیامک‌های ارسالی همراه با پاپ‌آپ و ویبره");
        deliveryChannel.enableVibration(true);
        deliveryChannel.setVibrationPattern(DELIVERY_VIBRATION_PATTERN);
        if (Build.VERSION.SDK_INT >= 35) {
            deliveryChannel.setVibrationEffect(VibrationEffect.createWaveform(
                    DELIVERY_VIBRATION_PATTERN, DELIVERY_VIBRATION_AMPLITUDES, -1));
        }
        deliveryChannel.enableLights(true);
        deliveryChannel.setShowBadge(false);
        deliveryChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        deliveryChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, soundAttributes);
        manager.createNotificationChannel(deliveryChannel);

        if (!isVibrationEnabled(context)) {
            NotificationChannel smsNoVibChannel = new NotificationChannel(
                    CHANNEL_NO_VIB_ID, "پیامک‌های مجاز (بدون ویبره)", NotificationManager.IMPORTANCE_HIGH);
            smsNoVibChannel.setDescription("اعلان پیامک‌های غیرتبلیغاتی بدون لرزش");
            smsNoVibChannel.enableVibration(false);
            smsNoVibChannel.enableLights(true);
            smsNoVibChannel.setShowBadge(true);
            smsNoVibChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            smsNoVibChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, soundAttributes);
            manager.createNotificationChannel(smsNoVibChannel);

            NotificationChannel deliveryNoVibChannel = new NotificationChannel(
                    DELIVERY_NO_VIB_CHANNEL_ID, "گزارش تحویل پیامک (بدون ویبره)", NotificationManager.IMPORTANCE_HIGH);
            deliveryNoVibChannel.setDescription("اعلان وضعیت تحویل پیامک‌های ارسالی بدون لرزش");
            deliveryNoVibChannel.enableVibration(false);
            deliveryNoVibChannel.enableLights(true);
            deliveryNoVibChannel.setShowBadge(false);
            deliveryNoVibChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            deliveryNoVibChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, soundAttributes);
            manager.createNotificationChannel(deliveryNoVibChannel);
        }

        NotificationChannel monitorChannel = new NotificationChannel(
                MONITOR_CHANNEL_ID, "رصد پس‌زمینه گزارش تحویل", NotificationManager.IMPORTANCE_MIN);
        monitorChannel.setDescription("اعلان بی‌صدا برای دریافت فوری گزارش تحویل پیامک‌ها");
        monitorChannel.enableVibration(false);
        monitorChannel.enableLights(false);
        monitorChannel.setShowBadge(false);
        monitorChannel.setSound(null, null);
        monitorChannel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        manager.createNotificationChannel(monitorChannel);
    }

    public static boolean isHeadsUpEnabled(Context context) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        ensureChannel(context);
        String activeId = isVibrationEnabled(context) ? CHANNEL_ID : CHANNEL_NO_VIB_ID;
        NotificationChannel channel = manager.getNotificationChannel(activeId);
        return channel != null && channel.getImportance() >= NotificationManager.IMPORTANCE_HIGH;
    }

    public static boolean isChannelVibrationEnabled(Context context) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return false;
        ensureChannel(context);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        return channel != null && channel.shouldVibrate();
    }

    public static boolean isDeliveryChannelReady(Context context) {
        if (!canPostNotifications(context)) return false;
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        ensureChannel(context);
        String activeId = isVibrationEnabled(context)
                ? DELIVERY_CHANNEL_ID : DELIVERY_NO_VIB_CHANNEL_ID;
        NotificationChannel channel = manager.getNotificationChannel(activeId);
        return channel != null && channel.getImportance() > NotificationManager.IMPORTANCE_NONE;
    }

    public static String resolveContactName(Context context, String phoneNumber) {
        ContactInfo contact = resolveContact(context, phoneNumber);
        return contact != null ? contact.name : null;
    }

    private static ContactInfo resolveContact(Context context, String phoneNumber) {
        if (phoneNumber == null || phoneNumber.trim().isEmpty()) {
            return null;
        }
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }

        Uri lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber.trim()));
        String[] projection = new String[]{
                ContactsContract.PhoneLookup.DISPLAY_NAME,
                ContactsContract.PhoneLookup._ID
        };

        try (Cursor cursor = context.getContentResolver().query(
                lookupUri, projection, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String displayName = cursor.getString(0);
                long contactId = cursor.getLong(1);
                if (displayName != null && !displayName.trim().isEmpty()) {
                    return new ContactInfo(displayName.trim(),
                            loadContactPhoto(context, contactId));
                }
            }
        } catch (Exception ignored) {
            // Fall back to raw sender address if contact lookup fails
        }
        return null;
    }

    private static Bitmap loadContactPhoto(Context context, long contactId) {
        if (contactId <= 0) return null;
        Uri contactUri = ContentUris.withAppendedId(
                ContactsContract.Contacts.CONTENT_URI, contactId);
        try (InputStream stream = ContactsContract.Contacts.openContactPhotoInputStream(
                context.getContentResolver(), contactUri)) {
            if (stream == null) return null;
            return scaleBitmap(BitmapFactory.decodeStream(stream), CONTACT_PHOTO_MAX_SIZE);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Bitmap scaleBitmap(Bitmap bitmap, int maxSize) {
        if (bitmap == null) return null;
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int largest = Math.max(width, height);
        if (largest <= maxSize) return bitmap;
        float scale = (float) maxSize / largest;
        return Bitmap.createScaledBitmap(
                bitmap,
                Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)),
                true);
    }

    @SuppressWarnings("deprecation")
    public static boolean show(Context context, String sender, String body) {
        if (SmsFilter.shouldSuppress(context, body)) return false;
        if (!canPostNotifications(context)) return false;

        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        ensureChannel(context);

        String safeBody = body == null ? "" : body;
        String safeSender = (sender == null || sender.trim().isEmpty())
                ? "شماره ناشناس"
                : sender.trim();
        ContactInfo contact = resolveContact(context, safeSender);
        String contactName = (contact != null) ? contact.name : null;
        Bitmap contactPhoto = (contact != null) ? contact.photo : null;
        String title = (contactName != null) ? contactName : safeSender;
        long timestamp = System.currentTimeMillis();

        int notificationId = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        PendingIntent contentIntent = buildOpenSmsIntent(context, notificationId, safeSender);

        boolean vibrate = isVibrationEnabled(context);
        String channelId = vibrate ? CHANNEL_ID : CHANNEL_NO_VIB_ID;

        Notification.Builder builder = new Notification.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification_sms)
                .setContentTitle(title)
                .setContentText(safeBody)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .setWhen(timestamp)
                .setShowWhen(true);

        if (vibrate) {
            builder.setDefaults(Notification.DEFAULT_SOUND
                    | Notification.DEFAULT_VIBRATE
                    | Notification.DEFAULT_LIGHTS)
                    .setVibrate(SMS_VIBRATION_PATTERN);
        }

        if (contactPhoto != null) {
            builder.setLargeIcon(contactPhoto);
        }

        builder.setStyle(buildMessagingStyle(title, safeBody, timestamp, contactPhoto));

        if (contactName != null && !contactName.equals(safeSender)) {
            builder.setSubText(safeSender);
        }

        if (isWakeScreenEnabled(context) && isScreenOffOrLocked(context)) {
            if (canUseFullScreenIntent(context)) {
                builder.setFullScreenIntent(buildWakeScreenIntent(context, notificationId), true);
            }
            wakeScreenIfLocked(context);
        }

        manager.notify(notificationId, builder.build());

        if (vibrate) {
            schedulePostNotifyVibration(context, SMS_VIBRATION_PATTERN, SMS_VIBRATION_AMPLITUDES);
        }
        return true;
    }

    public static boolean canUseFullScreenIntent(Context context) {
        if (Build.VERSION.SDK_INT < 34) return true;
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        try {
            return manager != null && manager.canUseFullScreenIntent();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean isScreenOffOrLocked(Context context) {
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean screenOff = pm != null && !pm.isInteractive();
        boolean locked = km != null && km.isKeyguardLocked();
        return screenOff || locked;
    }

    private static PendingIntent buildWakeScreenIntent(Context context, int notificationId) {
        Intent wake = new Intent(context, WakeScreenActivity.class);
        wake.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_NO_ANIMATION
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        return PendingIntent.getActivity(
                context, notificationId ^ 0x5A5A, wake,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @SuppressWarnings("deprecation")
    public static boolean showDeliveryReport(
            Context context, String recipient, String messageBody, boolean delivered) {
        if (!canPostNotifications(context)) return false;

        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        ensureChannel(context);

        String safeRecipient = (recipient == null || recipient.trim().isEmpty())
                ? "مخاطب"
                : recipient.trim();
        ContactInfo contact = resolveContact(context, safeRecipient);
        String displayName = (contact != null) ? contact.name : safeRecipient;
        Bitmap contactPhoto = (contact != null) ? contact.photo : null;

        String title = delivered
                ? "گزارش تحویل ✓ • " + displayName
                : "عدم تحویل پیامک • " + displayName;

        String snippet = buildSnippet(messageBody);
        String contentText;
        if (snippet != null) {
            contentText = delivered
                    ? "پیامک «" + snippet + "» به " + displayName + " تحویل داده شد."
                    : "تحویل پیامک «" + snippet + "» به " + displayName + " ناموفق بود.";
        } else {
            contentText = delivered
                    ? "پیامک شما به " + displayName + " تحویل داده شد."
                    : "تحویل پیامک به " + displayName + " ناموفق بود.";
        }

        int notificationId = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        PendingIntent contentIntent = buildOpenSmsIntent(context, notificationId, safeRecipient);

        boolean vibrate = isVibrationEnabled(context);
        String channelId = vibrate ? DELIVERY_CHANNEL_ID : DELIVERY_NO_VIB_CHANNEL_ID;

        Notification.Builder builder = new Notification.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification_sms)
                .setContentTitle(title)
                .setContentText(contentText)
                .setStyle(new Notification.BigTextStyle().bigText(contentText))
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true);

        if (vibrate) {
            builder.setDefaults(Notification.DEFAULT_SOUND
                    | Notification.DEFAULT_VIBRATE
                    | Notification.DEFAULT_LIGHTS)
                    .setVibrate(DELIVERY_VIBRATION_PATTERN);
        }

        if (contactPhoto != null) {
            builder.setLargeIcon(contactPhoto);
        }

        manager.notify(notificationId, builder.build());

        if (vibrate) {
            schedulePostNotifyVibration(
                    context, DELIVERY_VIBRATION_PATTERN, DELIVERY_VIBRATION_AMPLITUDES);
        }
        return true;
    }

    public static boolean vibrateTest(Context context) {
        return vibrateNow(context, SMS_VIBRATION_PATTERN, SMS_VIBRATION_AMPLITUDES);
    }

    private static void schedulePostNotifyVibration(
            Context context, long[] pattern, int[] amplitudes) {
        Context app = context.getApplicationContext();
        // Wait briefly for NotificationManagerService to dispatch so our direct
        // USAGE_RINGTONE vibration is never cancelled mid-buzz.
        MAIN_HANDLER.postDelayed(
                () -> vibrateNow(app, pattern, amplitudes),
                POST_NOTIFY_VIBRATE_DELAY_MS);
    }

    @SuppressWarnings("deprecation")
    public static boolean vibrateNow(Context context, long[] pattern, int[] amplitudes) {
        if (pattern == null || pattern.length == 0) return false;
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getCurrentInterruptionFilter()
                    == NotificationManager.INTERRUPTION_FILTER_NONE) {
                return false;
            }

            Vibrator vibrator = getVibrator(context);
            if (vibrator == null || !vibrator.hasVibrator()) return false;

            VibrationEffect effect;
            if (amplitudes != null && amplitudes.length == pattern.length
                    && vibrator.hasAmplitudeControl()) {
                effect = VibrationEffect.createWaveform(pattern, amplitudes, -1);
            } else {
                effect = VibrationEffect.createWaveform(pattern, -1);
            }

            // USAGE_RINGTONE is permitted by Android 13-16 VibratorManagerService even from
            // background BroadcastReceivers where USAGE_NOTIFICATION / USAGE_COMMUNICATION_REQUEST
            // can be dropped.
            if (Build.VERSION.SDK_INT >= 33) {
                VibrationAttributes attrs = new VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_RINGTONE)
                        .build();
                vibrator.vibrate(effect, attrs);
            } else {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                vibrator.vibrate(effect, attrs);
            }
            return true;
        } catch (Exception ignored) {
            try {
                Vibrator fallback = getVibrator(context);
                if (fallback != null && fallback.hasVibrator()) {
                    fallback.vibrate(VibrationEffect.createOneShot(
                            450L, VibrationEffect.DEFAULT_AMPLITUDE));
                    return true;
                }
            } catch (Exception ignored2) {
                // Ignore fallback failure
            }
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static Vibrator getVibrator(Context context) {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = (VibratorManager)
                    context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            if (vm != null) {
                return vm.getDefaultVibrator();
            }
        }
        return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }

    @SuppressWarnings("deprecation")
    public static void wakeScreenIfLocked(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null || pm.isInteractive()) return;

            synchronized (WAKE_LOCK_GUARD) {
                if (activeWakeLock != null && activeWakeLock.isHeld()) {
                    try {
                        activeWakeLock.release();
                    } catch (Exception ignored) {
                        // Ignore release error
                    }
                }

                PowerManager.WakeLock wakeLock = null;
                int[] flagsToTry = new int[]{
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                                | PowerManager.ACQUIRE_CAUSES_WAKEUP
                                | PowerManager.ON_AFTER_RELEASE,
                        PowerManager.FULL_WAKE_LOCK
                                | PowerManager.ACQUIRE_CAUSES_WAKEUP
                                | PowerManager.ON_AFTER_RELEASE,
                        PowerManager.SCREEN_DIM_WAKE_LOCK
                                | PowerManager.ACQUIRE_CAUSES_WAKEUP
                                | PowerManager.ON_AFTER_RELEASE
                };

                for (int i = 0; i < flagsToTry.length && wakeLock == null; i++) {
                    try {
                        wakeLock = pm.newWakeLock(
                                flagsToTry[i],
                                context.getPackageName() + ":SmsWakeLock_" + i);
                    } catch (Exception ignored) {
                        wakeLock = null;
                    }
                }

                if (wakeLock != null) {
                    wakeLock.setReferenceCounted(false);
                    wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
                    activeWakeLock = wakeLock;
                }
            }
        } catch (Exception ignored) {
            // Safely ignore if OEM restricts screen wake locks
        }
    }

    private static boolean canPostNotifications(Context context) {
        return Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
    }

    private static PendingIntent buildOpenSmsIntent(
            Context context, int notificationId, String address) {
        Intent openSms = new Intent(Intent.ACTION_SENDTO,
                Uri.fromParts("smsto", address, null));
        openSms.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(
                context, notificationId, openSms,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static String buildSnippet(String body) {
        if (body == null) return null;
        String clean = body.replace('\n', ' ').trim();
        if (clean.isEmpty()) return null;
        if (clean.length() <= 36) return clean;
        return clean.substring(0, 36).trim() + "…";
    }

    private static Notification.MessagingStyle buildMessagingStyle(
            String title, String body, long timestamp, Bitmap photo) {
        if (Build.VERSION.SDK_INT >= 28) {
            return buildModernMessagingStyle(title, body, timestamp, photo);
        }
        Notification.MessagingStyle style = new Notification.MessagingStyle("من");
        style.addMessage(body, timestamp, title);
        return style;
    }

    @TargetApi(28)
    private static Notification.MessagingStyle buildModernMessagingStyle(
            String title, String body, long timestamp, Bitmap photo) {
        Person.Builder personBuilder = new Person.Builder()
                .setName(title)
                .setImportant(true);
        if (photo != null) {
            personBuilder.setIcon(Icon.createWithBitmap(photo));
        }
        Person person = personBuilder.build();
        Person me = new Person.Builder().setName("من").build();
        Notification.MessagingStyle style = new Notification.MessagingStyle(me);
        style.addMessage(body, timestamp, person);
        return style;
    }

    private static final class ContactInfo {
        final String name;
        final Bitmap photo;

        ContactInfo(String name, Bitmap photo) {
            this.name = name;
            this.photo = photo;
        }
    }
}
