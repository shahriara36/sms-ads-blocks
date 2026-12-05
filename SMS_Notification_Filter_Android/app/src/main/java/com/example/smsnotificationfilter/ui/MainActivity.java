package com.example.smsnotificationfilter.ui;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.filter.BlockedStats;
import com.example.smsnotificationfilter.filter.SmsFilter;
import com.example.smsnotificationfilter.notification.SmsNotifications;
import com.example.smsnotificationfilter.receiver.DeliveryReportTracker;
import com.example.smsnotificationfilter.receiver.SmsDeliveryJobService;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public final class MainActivity extends Activity {
    private TextView totalBlockedCount;
    private TextView todayBlockedCount;
    private TextView setupSummaryStatus;
    private TextView rulesCountSubtitle;
    private TextView testResult;
    private EditText testMessage;
    private EditText newKeywordInput;
    private LinearLayout keywordsContainer;
    private Switch deliveryReportSwitch;
    private boolean updatingDeliverySwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SmsNotifications.ensureChannel(this);

        if (!SetupActivity.isSetupCompleted(this)) {
            startActivity(SetupActivity.createIntent(this, 0));
        }

        setContentView(R.layout.activity_main);

        totalBlockedCount = findViewById(R.id.totalBlockedCount);
        todayBlockedCount = findViewById(R.id.todayBlockedCount);
        setupSummaryStatus = findViewById(R.id.setupSummaryStatus);
        rulesCountSubtitle = findViewById(R.id.rulesCountSubtitle);
        testResult = findViewById(R.id.testResult);
        testMessage = findViewById(R.id.testMessage);
        newKeywordInput = findViewById(R.id.newKeywordInput);
        keywordsContainer = findViewById(R.id.keywordsContainer);
        deliveryReportSwitch = findViewById(R.id.deliveryReportSwitch);

        Button resetStatsButton = findViewById(R.id.resetStatsButton);
        Button openSetupWizardButton = findViewById(R.id.openSetupWizardButton);
        Button addKeywordButton = findViewById(R.id.addKeywordButton);
        Button testButton = findViewById(R.id.testButton);
        Button testDeliveryButton = findViewById(R.id.testDeliveryButton);

        resetStatsButton.setOnClickListener(v -> confirmResetStats());
        openSetupWizardButton.setOnClickListener(v -> openSetupAtBestStep());
        addKeywordButton.setOnClickListener(v -> addNewKeyword());
        testButton.setOnClickListener(v -> runLocalTest());
        testDeliveryButton.setOnClickListener(v -> runDeliveryReportTest());

        newKeywordInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addNewKeyword();
                return true;
            }
            return false;
        });

        deliveryReportSwitch.setChecked(DeliveryReportTracker.isEnabled(this));
        deliveryReportSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingDeliverySwitch) return;
            if (isChecked && checkSelfPermission(Manifest.permission.READ_SMS)
                    != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this,
                        "برای گزارش تحویل، ابتدا مجوز SMS را در مرحله ۱ فعال کنید",
                        Toast.LENGTH_LONG).show();
                startActivity(SetupActivity.createIntent(this, 0));
            }
            DeliveryReportTracker.setEnabled(this, isChecked);
        });

        refreshAll();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    private void refreshAll() {
        updateBlockedStats();
        updateSetupSummary();
        renderRules();
        SmsDeliveryJobService.ensureScheduled(this);
        if (deliveryReportSwitch != null) {
            updatingDeliverySwitch = true;
            deliveryReportSwitch.setChecked(DeliveryReportTracker.isEnabled(this));
            updatingDeliverySwitch = false;
        }
    }

    private void updateBlockedStats() {
        BlockedStats.Snapshot snapshot = BlockedStats.getSnapshot(this);
        totalBlockedCount.setText(toPersianDigits(String.valueOf(snapshot.totalBlocked)));
        todayBlockedCount.setText(toPersianDigits(String.valueOf(snapshot.todayBlocked)));
    }

    private void confirmResetStats() {
        new AlertDialog.Builder(this)
                .setTitle("صفر کردن آمار")
                .setMessage("تعداد پیامک‌های مسدودشده صفر شود؟")
                .setPositiveButton("بله، صفر کن", (d, w) -> {
                    BlockedStats.reset(this);
                    updateBlockedStats();
                    Toast.makeText(this, "آمار صفر شد", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("انصراف", null)
                .show();
    }

    private void updateSetupSummary() {
        boolean sms = checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean readSms = checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
        boolean notifPerm = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
        NotificationManager manager = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        boolean notifActive = notifPerm && manager != null && manager.areNotificationsEnabled();
        boolean headsUp = notifActive && SmsNotifications.isHeadsUpEnabled(this);

        boolean allCoreReady = sms && readSms && notifActive;

        StringBuilder sb = new StringBuilder();
        sb.append("دریافت SMS و گزارش تحویل: ").append(sms && readSms ? "فعال ✓" : "غیرفعال");
        sb.append("\nاعلان، پاپ‌آپ و ویبره: ").append(headsUp ? "فعال ✓" : (notifActive ? "اعلان فعال (پاپ‌آپ را بررسی کنید)" : "غیرفعال"));
        sb.append("\nمخاطبین (نام و عکس فرستنده): ").append(contacts ? "فعال ✓" : "غیرفعال");

        if (!sms && Build.VERSION.SDK_INT >= 33) {
            sb.append("\n\nنکته اندروید ۱۳+: برای فعال شدن SMS، وارد راهنمای مرحله‌ای شوید و Allow restricted settings را فعال کنید.");
        }

        setupSummaryStatus.setText(sb.toString());
        if (allCoreReady) {
            setupSummaryStatus.setBackgroundResource(R.drawable.bg_success);
            setupSummaryStatus.setTextColor(getColor(R.color.success_text));
        } else {
            setupSummaryStatus.setBackgroundResource(R.drawable.bg_warning);
            setupSummaryStatus.setTextColor(getColor(R.color.warning_text));
        }
    }

    private void openSetupAtBestStep() {
        boolean sms = checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
        boolean notifPerm = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;

        int startStep = 0;
        if (sms && !notifPerm) {
            startStep = 1;
        }
        startActivity(SetupActivity.createIntent(this, startStep));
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
        List<SmsFilter.FilterRule> rules = SmsFilter.getRules(this);

        int enabledCount = 0;
        for (SmsFilter.FilterRule r : rules) {
            if (r.enabled) enabledCount++;
        }
        rulesCountSubtitle.setText(
                toPersianDigits(enabledCount + " عبارت فعال از " + rules.size() + " مورد"));

        if (rules.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("هیچ عبارتی برای فیلتر ثبت نشده است.");
            empty.setTextColor(0xFF677387);
            empty.setTextSize(14f);
            keywordsContainer.addView(empty);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        for (SmsFilter.FilterRule rule : rules) {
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
                updateRuleCountLabel();
            });

            deleteButton.setOnClickListener(view -> {
                SmsFilter.removeRule(this, rule.text);
                renderRules();
                Toast.makeText(this, "عبارت «" + rule.text + "» حذف شد", Toast.LENGTH_SHORT).show();
            });
            keywordsContainer.addView(row);
        }
    }

    private void updateRuleCountLabel() {
        List<SmsFilter.FilterRule> rules = SmsFilter.getRules(this);
        int enabledCount = 0;
        for (SmsFilter.FilterRule r : rules) {
            if (r.enabled) enabledCount++;
        }
        rulesCountSubtitle.setText(
                toPersianDigits(enabledCount + " عبارت فعال از " + rules.size() + " مورد"));
    }

    private void applyRuleVisualState(TextView keywordText, boolean enabled) {
        keywordText.setTextColor(enabled ? 0xFF172033 : 0xFF94A3B8);
        keywordText.setAlpha(enabled ? 1.0f : 0.65f);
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
        testResult.setText(sent ? "مجاز: اعلان آزمایشی با پاپ‌آپ و ویبره نمایش داده شد."
                : "مجاز، ولی اعلان ساخته نشد. در راهنمای مرحله‌ای مجوز اعلان را فعال کنید.");
    }

    private void runDeliveryReportTest() {
        boolean sent = SmsNotifications.showDeliveryReport(
                this, "مخاطب آزمایشی", "سلام، این یک پیام نمونه است", true);
        testResult.setText(sent ? "اعلان آزمایشی گزارش تحویل نمایش داده شد ✓"
                : "اعلان ساخته نشد. مجوز اعلان برنامه را فعال کنید.");
    }

    private static String toPersianDigits(String input) {
        if (input == null) return "";
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '0' && c <= '9') {
                out.append((char) ('۰' + (c - '0')));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
