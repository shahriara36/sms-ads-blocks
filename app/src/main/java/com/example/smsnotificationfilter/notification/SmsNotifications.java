package com.example.smsnotificationfilter.notification;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.filter.SmsFilter;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;

import java.io.InputStream;
import java.util.concurrent.ThreadLocalRandom;

public final class SmsNotifications {
    private static final String CHANNEL_ID = "allowed_sms_v2";
    private static final String LEGACY_CHANNEL_ID = "allowed_sms_v1";
    private static final int CONTACT_PHOTO_MAX_SIZE = 256;

    private SmsNotifications() {}

    public static void ensureChannel(Context context) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "پیامک‌ها", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("اعلان پیامک‌های دریافتی");
        channel.setShowBadge(true);
        manager.createNotificationChannel(channel);
        manager.deleteNotificationChannel(LEGACY_CHANNEL_ID);
    }

    public static boolean isNotificationChannelEnabled(Context context) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        return channel == null
                || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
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

    public static boolean show(Context context, String sender, String body) {
        if (SmsFilter.shouldSuppress(context, body)) return false;
        if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            return false;
        }

        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        ensureChannel(context);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        if (channel != null
                && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return false;
        }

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
        Intent openSms = new Intent(Intent.ACTION_SENDTO,
                Uri.fromParts("smsto", safeSender, null));
        openSms.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent contentIntent = PendingIntent.getActivity(
                context, notificationId, openSms,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_sms)
                .setContentTitle(title)
                .setContentText(safeBody)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .setWhen(timestamp)
                .setShowWhen(true);

        if (contactPhoto != null) {
            builder.setLargeIcon(contactPhoto);
        }

        builder.setStyle(buildMessagingStyle(title, safeBody, timestamp, contactPhoto));

        if (contactName != null && !contactName.equals(safeSender)) {
            builder.setSubText(safeSender);
        }

        manager.notify(notificationId, builder.build());
        return true;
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
