package com.example.smsnotificationfilter.ui;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.notification.SmsNotifications;
import com.example.smsnotificationfilter.receiver.DeliveryReportTracker;
import com.example.smsnotificationfilter.receiver.SmsDeliveryJobService;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.provider.Telephony;
import android.view.View;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 4-step guided onboarding flow separating:
 * 1) SMS/Contacts permissions + Android 13+ Allow Restricted Settings guide
 * 2) Enabling this app's notifications (heads-up popup & vibration)
 * 3) Disabling the default SMS app's notifications
 * 4) Enabling SMS delivery report notifications
 */
public final class SetupActivity extends Activity {
    private static final String PREFS_NAME = "sms_setup_prefs";
    private static final String KEY_SETUP_COMPLETED = "setup_completed_v1";
    private static final String EXTRA_START_STEP = "start_step";
    private static final int REQ_SMS_CONTACTS = 401;
    private static final int REQ_NOTIFICATIONS = 402;
    private static final int TOTAL_STEPS = 4;

    private int currentStep = 0;

    private TextView setupStepBadge;
    private TextView setupHeaderTitle;
    private View[] stepDots;
    private View[] stepContainers;
    private TextView step1StatusText;
    private View restrictedSettingsBox;
    private TextView step2StatusText;
    private Switch step4DeliverySwitch;
    private Button prevStepButton;
    private Button nextStepButton;

    public static boolean isSetupCompleted(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SETUP_COMPLETED, false);
    }

    public static void markSetupCompleted(Context context, boolean completed) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SETUP_COMPLETED, completed)
                .apply();
    }

    public static Intent createIntent(Context context, int startStep) {
        Intent intent = new Intent(context, SetupActivity.class);
        intent.putExtra(EXTRA_START_STEP, startStep);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setup);
        SmsNotifications.ensureChannel(this);

        currentStep = Math.max(0, Math.min(TOTAL_STEPS - 1,
                getIntent().getIntExtra(EXTRA_START_STEP, 0)));

        setupStepBadge = findViewById(R.id.setupStepBadge);
        setupHeaderTitle = findViewById(R.id.setupHeaderTitle);
        stepDots = new View[]{
                findViewById(R.id.stepDot1),
                findViewById(R.id.stepDot2),
                findViewById(R.id.stepDot3),
                findViewById(R.id.stepDot4)
        };
        stepContainers = new View[]{
                findViewById(R.id.stepContainer1),
                findViewById(R.id.stepContainer2),
                findViewById(R.id.stepContainer3),
                findViewById(R.id.stepContainer4)
        };

        step1StatusText = findViewById(R.id.step1StatusText);
        restrictedSettingsBox = findViewById(R.id.restrictedSettingsBox);
        step2StatusText = findViewById(R.id.step2StatusText);
        step4DeliverySwitch = findViewById(R.id.step4DeliverySwitch);
        prevStepButton = findViewById(R.id.prevStepButton);
        nextStepButton = findViewById(R.id.nextStepButton);

        Button skipButton = findViewById(R.id.skipSetupButton);
        Button step1GrantButton = findViewById(R.id.step1GrantButton);
        Button step1AppInfoButton = findViewById(R.id.step1AppInfoButton);
        Button step2EnableNotifButton = findViewById(R.id.step2EnableNotifButton);
        Button step2ChannelSettingsButton = findViewById(R.id.step2ChannelSettingsButton);
        Button step2TestPopupButton = findViewById(R.id.step2TestPopupButton);
        Button step3DefaultSmsSettingsButton = findViewById(R.id.step3DefaultSmsSettingsButton);

        skipButton.setOnClickListener(v -> finishSetup());
        step1GrantButton.setOnClickListener(v -> requestSmsAndContactsPermissions());
        step1AppInfoButton.setOnClickListener(v -> openAppInfoSettings());
        step2EnableNotifButton.setOnClickListener(v -> requestOrOpenNotificationSettings());
        step2ChannelSettingsButton.setOnClickListener(v -> openSmsChannelSettings());
        step2TestPopupButton.setOnClickListener(v -> sendPopupTestNotification());
        step3DefaultSmsSettingsButton.setOnClickListener(v -> openDefaultSmsNotificationSettings());

        step4DeliverySwitch.setChecked(DeliveryReportTracker.isEnabled(this));
        step4DeliverySwitch.setOnCheckedChangeListener((btn, isChecked) ->
                DeliveryReportTracker.setEnabled(this, isChecked));

        prevStepButton.setOnClickListener(v -> {
            if (currentStep > 0) {
                currentStep--;
                renderStep();
            }
        });

        nextStepButton.setOnClickListener(v -> {
            if (currentStep < TOTAL_STEPS - 1) {
                currentStep++;
                renderStep();
            } else {
                finishSetup();
            }
        });

        renderStep();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStepStatuses();
    }

    private void renderStep() {
        String[] persianNumbers = new String[]{"۱", "۲", "۳", "۴"};
        String[] titles = new String[]{
                "دسترسی پیامک و تنظیمات محدودشده",
                "اعلان، پاپ‌آپ و ویبره برنامه",
                "خاموش کردن اعلان پیامک قبلی",
                "گزارش تحویل پیامک‌ها"
        };

        setupStepBadge.setText("مرحله " + persianNumbers[currentStep] + " از ۴");
        setupHeaderTitle.setText(titles[currentStep]);

        for (int i = 0; i < TOTAL_STEPS; i++) {
            stepContainers[i].setVisibility(i == currentStep ? View.VISIBLE : View.GONE);
            stepDots[i].setBackgroundResource(
                    i <= currentStep ? R.drawable.bg_step_dot_active : R.drawable.bg_step_dot_inactive);
        }

        prevStepButton.setVisibility(currentStep == 0 ? View.GONE : View.VISIBLE);
        nextStepButton.setText(currentStep == TOTAL_STEPS - 1
                ? "شروع استفاده از برنامه ✓"
                : "مرحله بعد");

        refreshStepStatuses();
    }

    private void refreshStepStatuses() {
        boolean receiveSms = checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean readSms = checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;

        boolean allSmsGranted = receiveSms && readSms;
        step1StatusText.setText(
                "دسترسی دریافت و بررسی SMS: " + (allSmsGranted ? "فعال ✓" : "غیرفعال")
                        + "\nدسترسی مخاطبین (نام و عکس فرستنده): " + (contacts ? "فعال ✓" : "غیرفعال"));
        step1StatusText.setBackgroundResource(
                allSmsGranted ? R.drawable.bg_success : R.drawable.bg_status);
        step1StatusText.setTextColor(getColor(
                allSmsGranted ? R.color.success_text : R.color.text_secondary));

        boolean showRestrictedGuide = !allSmsGranted && Build.VERSION.SDK_INT >= 33;
        restrictedSettingsBox.setVisibility(showRestrictedGuide ? View.VISIBLE : View.GONE);

        boolean notifPerm = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
        NotificationManager manager = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        boolean systemNotifEnabled = manager != null && manager.areNotificationsEnabled();
        boolean headsUpReady = notifPerm && systemNotifEnabled
                && SmsNotifications.isHeadsUpEnabled(this);

        step2StatusText.setText(
                "اجازه نمایش اعلان برنامه: " + (notifPerm && systemNotifEnabled ? "فعال ✓" : "غیرفعال")
                        + "\nپاپ‌آپ (Heads-up) و ویبره: " + (headsUpReady ? "فعال ✓" : "نیاز به فعال‌سازی"));
        step2StatusText.setBackgroundResource(
                headsUpReady ? R.drawable.bg_success : R.drawable.bg_status);
        step2StatusText.setTextColor(getColor(
                headsUpReady ? R.color.success_text : R.color.text_secondary));

        if (allSmsGranted) {
            DeliveryReportTracker.ensureInitialized(this);
            SmsDeliveryJobService.ensureScheduled(this);
        }
    }

    private void requestSmsAndContactsPermissions() {
        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECEIVE_SMS);
        }
        if (checkSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_SMS);
        }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CONTACTS);
        }
        if (needed.isEmpty()) {
            Toast.makeText(this, "مجوزهای پیامک و مخاطبین فعال هستند ✓", Toast.LENGTH_SHORT).show();
            refreshStepStatuses();
            return;
        }
        requestPermissions(needed.toArray(new String[0]), REQ_SMS_CONTACTS);
    }

    private void requestOrOpenNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
            return;
        }
        openNotificationSettings(getPackageName());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshStepStatuses();

        if (requestCode == REQ_SMS_CONTACTS) {
            boolean smsGranted = checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                    == PackageManager.PERMISSION_GRANTED;
            if (!smsGranted && Build.VERSION.SDK_INT >= 33) {
                showRestrictedSettingsDialog();
            }
        } else if (requestCode == REQ_NOTIFICATIONS) {
            boolean notifGranted = Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                            == PackageManager.PERMISSION_GRANTED;
            if (!notifGranted) {
                openNotificationSettings(getPackageName());
            }
        }
    }

    private void showRestrictedSettingsDialog() {
        String message = "در اندروید ۱۳ و بالاتر، برای فعال‌سازی دسترسی SMS در برنامه‌های خارج از گوگل‌پلی این ۳ کار را انجام دهید:\n\n"
                + "۱. دکمه «باز کردن تنظیمات برنامه» زیر را بزنید.\n"
                + "۲. در بالا سمت راست/چپ روی منوی سه‌نقطه (⋮) بزنید و «Allow restricted settings» (اجازه دادن به تنظیمات محدودشده) را انتخاب کنید.\n"
                + "۳. وارد Permissions → SMS شوید و Allow را انتخاب کنید.";
        new AlertDialog.Builder(this)
                .setTitle("فعال‌سازی Allow Restricted Settings")
                .setMessage(message)
                .setPositiveButton("باز کردن تنظیمات برنامه", (d, w) -> openAppInfoSettings())
                .setNegativeButton("بستن", null)
                .show();
    }

    private void openAppInfoSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
            Toast.makeText(this,
                    "منوی سه‌نقطه (⋮) ← Allow restricted settings ← Permissions ← SMS",
                    Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            Toast.makeText(this, "تنظیمات برنامه در دسترس نیست", Toast.LENGTH_LONG).show();
        }
    }

    private void openSmsChannelSettings() {
        SmsNotifications.ensureChannel(this);
        Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        intent.putExtra(Settings.EXTRA_CHANNEL_ID, SmsNotifications.CHANNEL_ID);
        try {
            startActivity(intent);
        } catch (Exception ex) {
            openNotificationSettings(getPackageName());
        }
    }

    private void sendPopupTestNotification() {
        boolean sent = SmsNotifications.show(
                this,
                "آزمایش فیلتر پیامک",
                "اگر این پیام را به‌صورت پاپ‌آپ و همراه با ویبره می‌بینید، تنظیمات اعلان شما عالی است ✓");
        Toast.makeText(this,
                sent ? "اعلان آزمایشی با پاپ‌آپ و ویبره ارسال شد ✓"
                        : "ابتدا اجازه نمایش اعلان را فعال کنید",
                Toast.LENGTH_SHORT).show();
    }

    private void openDefaultSmsNotificationSettings() {
        String smsPackage = Telephony.Sms.getDefaultSmsPackage(this);
        if (smsPackage == null || smsPackage.isEmpty()) {
            Toast.makeText(this, "برنامه پیش‌فرض SMS پیدا نشد", Toast.LENGTH_LONG).show();
            return;
        }
        openNotificationSettings(smsPackage);
    }

    private void openNotificationSettings(String packageName) {
        Intent settings = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        settings.putExtra(Settings.EXTRA_APP_PACKAGE, packageName);
        try {
            startActivity(settings);
        } catch (Exception ex) {
            Toast.makeText(this, "تنظیمات اعلان در دسترس نیست", Toast.LENGTH_LONG).show();
        }
    }

    private void finishSetup() {
        markSetupCompleted(this, true);
        SmsDeliveryJobService.ensureScheduled(this);
        if (isTaskRoot()) {
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        }
        finish();
    }
}
