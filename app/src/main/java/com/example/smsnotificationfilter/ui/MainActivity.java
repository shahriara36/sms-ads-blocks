package com.example.smsnotificationfilter.ui;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.filter.SmsFilter;
import com.example.smsnotificationfilter.notification.SmsNotifications;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.provider.Telephony;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int PERMISSION_REQUEST = 302;
    private TextView permissionStatus;
    private TextView smsPermissionHint;
    private TextView testResult;
    private EditText testMessage;
    private EditText newKeywordInput;
    private LinearLayout keywordsContainer;
    private Button smsPermissionHelpButton;
    private Switch filterEnabledSwitch;
    private Button toggleDefaultsButton;
    private boolean showAllDefaults = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        SmsNotifications.ensureChannel(this);

        permissionStatus = findViewById(R.id.permissionStatus);
        smsPermissionHint = findViewById(R.id.smsPermissionHint);
        testResult = findViewById(R.id.testResult);
        testMessage = findViewById(R.id.testMessage);
        newKeywordInput = findViewById(R.id.newKeywordInput);
        keywordsContainer = findViewById(R.id.keywordsContainer);

        Button permissions = findViewById(R.id.permissionsButton);
        Button originalSettings = findViewById(R.id.originalSmsSettingsButton);
        Button appSettings = findViewById(R.id.appSettingsButton);
        Button addKeywordButton = findViewById(R.id.addKeywordButton);
        Button testButton = findViewById(R.id.testButton);
        Button batteryHelpButton = findViewById(R.id.batteryHelpButton);
        smsPermissionHelpButton = findViewById(R.id.smsPermissionHelpButton);
        filterEnabledSwitch = findViewById(R.id.filterEnabledSwitch);
        toggleDefaultsButton = findViewById(R.id.toggleDefaultsButton);

        permissions.setOnClickListener(view -> requestNeededPermissions());
        originalSettings.setOnClickListener(view -> openDefaultSmsNotificationSettings());
        appSettings.setOnClickListener(view -> openNotificationSettings(getPackageName()));
        addKeywordButton.setOnClickListener(view -> addNewKeyword());
        testButton.setOnClickListener(view -> runLocalTest());
        smsPermissionHelpButton.setOnClickListener(view -> openAppInfoSettings());
        batteryHelpButton.setOnClickListener(view -> showBackgroundHelp());
        toggleDefaultsButton.setOnClickListener(view -> {
            showAllDefaults = !showAllDefaults;
            renderRules();
        });
        filterEnabledSwitch.setChecked(SmsFilter.isFilterEnabled(this));
        filterEnabledSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            SmsFilter.setFilterEnabled(this, isChecked);
            Toast.makeText(this, isChecked ? "فیلتر روشن شد" : "فیلتر خاموش شد",
                    Toast.LENGTH_SHORT).show();
        });

        updatePermissionStatus();
        renderRules();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (permissionStatus != null) updatePermissionStatus();
        if (keywordsContainer != null) renderRules();
        if (filterEnabledSwitch != null) {
            boolean filterEnabled = SmsFilter.isFilterEnabled(this);
            if (filterEnabledSwitch.isChecked() != filterEnabled) {
                filterEnabledSwitch.setChecked(filterEnabled);
            }
        }
    }

    private void requestNeededPermissions() {
        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECEIVE_SMS);
        }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CONTACTS);
        }
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (needed.isEmpty()) {
            Toast.makeText(this, "مجوزهای لازم داده شده‌اند", Toast.LENGTH_SHORT).show();
            return;
        }
        requestPermissions(needed.toArray(new String[0]), PERMISSION_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST) {
            updatePermissionStatus();
            if (Build.VERSION.SDK_INT >= 35
                    && checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                            != PackageManager.PERMISSION_GRANTED
                    && !shouldShowRequestPermissionRationale(Manifest.permission.RECEIVE_SMS)) {
                showSmsPermissionHelp();
            }
        }
    }

    private void updatePermissionStatus() {
        boolean sms = checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean notifications = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
        boolean channelEnabled = SmsNotifications.isNotificationChannelEnabled(this);
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        boolean batteryUnrestricted = powerManager != null
                && powerManager.isIgnoringBatteryOptimizations(getPackageName());
        permissionStatus.setText("دسترسی دریافت SMS: " + (sms ? "فعال" : "غیرفعال")
                + "\nاجازه نمایش اعلان: " + (notifications ? "فعال" : "غیرفعال")
                + "\nکانال اعلان: " + (channelEnabled ? "فعال" : "غیرفعال")
                + "\nبهینه‌سازی باتری: "
                + (batteryUnrestricted ? "بدون محدودیت" : "محدود")
                + "\nدسترسی مخاطبین (نمایش نام فرستنده): "
                + (contacts ? "فعال" : "غیرفعال"));

        boolean showRestrictedSettingsHelp =
                !sms && Build.VERSION.SDK_INT >= 35;
        if (smsPermissionHint != null) {
            smsPermissionHint.setVisibility(
                    showRestrictedSettingsHelp ? View.VISIBLE : View.GONE);
            if (showRestrictedSettingsHelp) {
                smsPermissionHint.setText("برای فعال‌سازی: دکمه زیر را بزنید، سپس در صفحه برنامه از منوی سه‌نقطه «Allow restricted settings» را بزنید و در Permissions → SMS گزینه Allow را انتخاب کنید.");
            }
        }
        if (smsPermissionHelpButton != null) {
            smsPermissionHelpButton.setVisibility(
                    showRestrictedSettingsHelp ? View.VISIBLE : View.GONE);
        }
    }

    private void showSmsPermissionHelp() {
        String message = "برای فعال‌سازی دسترسی SMS:\n\n"
                + "۱. وارد تنظیمات برنامه (App info) شوید.\n"
                + "۲. منوی سه‌نقطه بالای صفحه را باز کنید و «Allow restricted settings» را بزنید. (در سامسونگ ممکن است با نام «More» باشد.)\n"
                + "۳. به Permissions → SMS بروید و Allow را انتخاب کنید.\n\n"
                + "در اندروید ۱۵ و ۱۶، این مرحله برای اپ‌های نصب‌شده از خارج Google Play لازم است. اگر گزینه SMS خاکستری است، ابتدا مرحله ۲ را انجام دهید.";
        new AlertDialog.Builder(this)
                .setTitle("فعال‌سازی دسترسی SMS")
                .setMessage(message)
                .setPositiveButton("باز کردن تنظیمات برنامه",
                        (dialog, which) -> openAppInfoSettings())
                .setNegativeButton("بستن", null)
                .show();
    }

    private void openAppInfoSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
            Toast.makeText(this,
                    "در صفحه برنامه: منوی سه‌نقطه → Allow restricted settings",
                    Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            Toast.makeText(this, "تنظیمات برنامه در دسترس نیست", Toast.LENGTH_LONG).show();
        }
    }

    private void showBackgroundHelp() {
        String message = "برای اینکه پیامک‌ها در پس‌زمینه از دست نروند:\n\n"
                + "۱. در تنظیمات باتری، اپ را روی «بدون محدودیت / Unrestricted» بگذارید.\n"
                + "۲. در شیائومی، Autostart را برای اپ فعال کنید.\n"
                + "۳. در هواوی، App launch را روی Manage manually بگذارید.\n"
                + "۴. در سامسونگ، اپ را به Sleeping apps اضافه نکنید.\n\n"
                + "بعد از تغییر، اپ را یک‌بار باز کنید.";
        new AlertDialog.Builder(this)
                .setTitle("دریافت پیامک در پس‌زمینه")
                .setMessage(message)
                .setPositiveButton("تنظیمات باتری",
                        (dialog, which) -> openBatterySettings())
                .setNegativeButton("بستن", null)
                .show();
    }

    private void openBatterySettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception ex) {
            try {
                startActivity(new Intent(
                        Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ex2) {
                openAppInfoSettings();
            }
        }
    }

    private void addNewKeyword() {
        String raw = newKeywordInput.getText().toString();
        if (raw.trim().isEmpty()) {
            Toast.makeText(this, "لطفاً یک عبارت وارد کنید", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean added = SmsFilter.addRule(this, raw);
        if (added) {
            newKeywordInput.setText("");
            renderRules();
            Toast.makeText(this, "عبارت به لیست فیلتر اضافه شد", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "این عبارت از قبل در لیست وجود دارد", Toast.LENGTH_SHORT).show();
        }
    }

    private void renderRules() {
        keywordsContainer.removeAllViews();
        if (toggleDefaultsButton != null) {
            toggleDefaultsButton.setVisibility(View.GONE);
        }
        List<SmsFilter.FilterRule> rules = SmsFilter.getRules(this);
        if (rules.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("هیچ عبارتی برای فیلتر ثبت نشده است.");
            empty.setTextColor(0xFF677387);
            empty.setTextSize(14f);
            keywordsContainer.addView(empty);
            return;
        }

        int defaultRuleCount = 0;
        for (SmsFilter.FilterRule rule : rules) {
            if (rule.defaultRule) defaultRuleCount++;
        }
        if (toggleDefaultsButton != null && defaultRuleCount > 2) {
            toggleDefaultsButton.setVisibility(View.VISIBLE);
            toggleDefaultsButton.setText(showAllDefaults
                    ? "نمایش کمتر"
                    : "نمایش همه حالت‌های پیش‌فرض");
        }

        boolean hasColonDefault = false;
        for (SmsFilter.FilterRule rule : rules) {
            if (rule.defaultRule && rule.text.contains(":")) {
                hasColonDefault = true;
                break;
            }
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        int defaultRulesShown = 0;
        boolean colonDefaultShown = false;
        boolean hasHiddenDefaults = false;

        for (SmsFilter.FilterRule rule : rules) {
            if (rule.defaultRule && !showAllDefaults) {
                boolean showDefault;
                if (defaultRulesShown == 0) {
                    showDefault = true;
                } else if (!colonDefaultShown && hasColonDefault && rule.text.contains(":")) {
                    showDefault = true;
                    colonDefaultShown = true;
                } else if (defaultRulesShown < 2 && !hasColonDefault) {
                    showDefault = true;
                } else {
                    showDefault = false;
                }
                if (!showDefault) {
                    hasHiddenDefaults = true;
                    continue;
                }
                defaultRulesShown++;
            }

            View row = inflater.inflate(R.layout.item_filter_keyword, keywordsContainer, false);
            Switch keywordSwitch = row.findViewById(R.id.keywordSwitch);
            TextView keywordText = row.findViewById(R.id.keywordText);
            Button deleteButton = row.findViewById(R.id.deleteKeywordButton);

            keywordText.setText(rule.text);
            applyRuleVisualState(keywordText, rule.enabled);

            keywordSwitch.setChecked(rule.enabled);
            keywordSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                SmsFilter.setRuleEnabled(this, rule.text, isChecked);
                applyRuleVisualState(keywordText, isChecked);
            });

            deleteButton.setOnClickListener(view -> {
                SmsFilter.removeRule(this, rule.text);
                renderRules();
                Toast.makeText(this, "عبارت «" + rule.text + "» حذف شد", Toast.LENGTH_SHORT).show();
            });
            keywordsContainer.addView(row);
        }

        if (hasHiddenDefaults) {
            TextView note = new TextView(this);
            note.setText("سایر حالت‌های پیش‌فرض (با فاصله، دو نقطه و اعداد فارسی) به‌صورت خودکار فعال هستند.");
            note.setTextColor(0xFF6B7280);
            note.setTextSize(12f);
            note.setLineSpacing(0f, 1.35f);
            note.setPadding(0, dp(8), 0, 0);
            note.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            keywordsContainer.addView(note);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void applyRuleVisualState(TextView keywordText, boolean enabled) {
        keywordText.setTextColor(enabled ? 0xFF172033 : 0xFF94A3B8);
        keywordText.setAlpha(enabled ? 1.0f : 0.65f);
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

    private void runLocalTest() {
        String body = testMessage.getText().toString();
        if (body.trim().isEmpty()) {
            testResult.setText("ابتدا یک متن نمونه وارد کنید.");
            return;
        }
        if (SmsFilter.shouldSuppress(this, body)) {
            testResult.setText("مسدود شد: هیچ اعلانی برای این متن ساخته نشد.");
            return;
        }
        boolean sent = SmsNotifications.show(this, "آزمایش", body);
        testResult.setText(sent ? "مجاز: اعلان آزمایشی نمایش داده شد."
                : "مجاز، ولی اعلان ساخته نشد. مجوز/تنظیمات اعلان را بررسی کنید.");
    }
}
