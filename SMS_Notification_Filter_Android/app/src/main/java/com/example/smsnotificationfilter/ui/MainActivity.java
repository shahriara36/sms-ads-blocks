package com.example.smsnotificationfilter.ui;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.filter.BlockedStats;
import com.example.smsnotificationfilter.filter.SmsFilter;
import com.example.smsnotificationfilter.notification.SmsNotifications;
import com.example.smsnotificationfilter.receiver.DeliveryReportTracker;
import com.example.smsnotificationfilter.receiver.SmsDeliveryJobService;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.provider.Telephony;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final String STATE_TAB = "active_tab_index";
    private static final String STATE_CHART_MONTHS = "chart_months_count";
    private static final int TAB_HOME = 0;
    private static final int TAB_FILTER = 1;
    private static final int TAB_TOOLS = 2;

    private int activeTab = TAB_HOME;
    private int chartMonths = 6;

    private ScrollView mainScrollView;
    private View tabHome;
    private View tabFilter;
    private View tabTools;

    private View navHome;
    private View navFilter;
    private View navTools;
    private ImageView navHomeIcon;
    private ImageView navFilterIcon;
    private ImageView navToolsIcon;
    private TextView navHomeLabel;
    private TextView navFilterLabel;
    private TextView navToolsLabel;

    private TextView protectionStatusPill;
    private TextView totalBlockedCount;
    private TextView thisMonthBlockedCount;
    private TextView todayBlockedCount;
    private TextView lastBlockedInfo;

    private TextView monthlyChartSummary;
    private Button chartRange6Button;
    private Button chartRange12Button;
    private MonthlyBlockedChartView monthlyBlockedChart;
    private TextView selectedMonthDetail;

    private TextView homeRulesSummarySubtitle;
    private TextView homeRulesPreviewText;

    private TextView setupSummaryTitle;
    private TextView setupSummarySubtitle;
    private TextView setupSummaryPill;
    private Button openSetupWizardButton;

    private TextView rulesCountSubtitle;
    private EditText newKeywordInput;
    private LinearLayout keywordsContainer;

    private Switch deliveryReportSwitch;
    private TextView deliveryDiagnosticsText;
    private Button enableNotificationAccessButton;
    private Switch wakeScreenSwitch;
    private Switch vibrationSwitch;
    private EditText testMessage;
    private TextView testResult;

    private boolean updatingSwitches;

    private final SharedPreferences.OnSharedPreferenceChangeListener statsListener =
            (prefs, key) -> runOnUiThread(this::updateBlockedStats);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SmsNotifications.ensureChannel(this);

        if (!SetupActivity.isSetupCompleted(this)) {
            startActivity(SetupActivity.createIntent(this, SetupActivity.findBestStartStep(this)));
            finish();
            return;
        }

        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt(STATE_TAB, TAB_HOME);
            chartMonths = savedInstanceState.getInt(STATE_CHART_MONTHS, 6);
        }

        setContentView(R.layout.activity_main);
        bindViews();
        wireActions();
        selectTab(activeTab, false);
        refreshAll();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, activeTab);
        outState.putInt(STATE_CHART_MONTHS, chartMonths);
    }

    @Override
    protected void onStart() {
        super.onStart();
        BlockedStats.registerListener(this, statsListener);
    }

    @Override
    protected void onStop() {
        BlockedStats.unregisterListener(this, statsListener);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    private void bindViews() {
        mainScrollView = findViewById(R.id.mainScrollView);
        tabHome = findViewById(R.id.tabHome);
        tabFilter = findViewById(R.id.tabFilter);
        tabTools = findViewById(R.id.tabTools);

        navHome = findViewById(R.id.navHome);
        navFilter = findViewById(R.id.navFilter);
        navTools = findViewById(R.id.navTools);
        navHomeIcon = findViewById(R.id.navHomeIcon);
        navFilterIcon = findViewById(R.id.navFilterIcon);
        navToolsIcon = findViewById(R.id.navToolsIcon);
        navHomeLabel = findViewById(R.id.navHomeLabel);
        navFilterLabel = findViewById(R.id.navFilterLabel);
        navToolsLabel = findViewById(R.id.navToolsLabel);

        protectionStatusPill = findViewById(R.id.protectionStatusPill);
        totalBlockedCount = findViewById(R.id.totalBlockedCount);
        thisMonthBlockedCount = findViewById(R.id.thisMonthBlockedCount);
        todayBlockedCount = findViewById(R.id.todayBlockedCount);
        lastBlockedInfo = findViewById(R.id.lastBlockedInfo);

        monthlyChartSummary = findViewById(R.id.monthlyChartSummary);
        chartRange6Button = findViewById(R.id.chartRange6Button);
        chartRange12Button = findViewById(R.id.chartRange12Button);
        monthlyBlockedChart = findViewById(R.id.monthlyBlockedChart);
        selectedMonthDetail = findViewById(R.id.selectedMonthDetail);

        homeRulesSummarySubtitle = findViewById(R.id.homeRulesSummarySubtitle);
        homeRulesPreviewText = findViewById(R.id.homeRulesPreviewText);

        setupSummaryTitle = findViewById(R.id.setupSummaryTitle);
        setupSummarySubtitle = findViewById(R.id.setupSummarySubtitle);
        setupSummaryPill = findViewById(R.id.setupSummaryPill);
        openSetupWizardButton = findViewById(R.id.openSetupWizardButton);

        rulesCountSubtitle = findViewById(R.id.rulesCountSubtitle);
        newKeywordInput = findViewById(R.id.newKeywordInput);
        keywordsContainer = findViewById(R.id.keywordsContainer);

        deliveryReportSwitch = findViewById(R.id.deliveryReportSwitch);
        deliveryDiagnosticsText = findViewById(R.id.deliveryDiagnosticsText);
        enableNotificationAccessButton = findViewById(R.id.enableNotificationAccessButton);
        wakeScreenSwitch = findViewById(R.id.wakeScreenSwitch);
        vibrationSwitch = findViewById(R.id.vibrationSwitch);
        testMessage = findViewById(R.id.testMessage);
        testResult = findViewById(R.id.testResult);
    }

    private void wireActions() {
        navHome.setOnClickListener(v -> selectTab(TAB_HOME, true));
        navFilter.setOnClickListener(v -> selectTab(TAB_FILTER, true));
        navTools.setOnClickListener(v -> selectTab(TAB_TOOLS, true));

        Button resetStatsButton = findViewById(R.id.resetStatsButton);
        Button goToFiltersButton = findViewById(R.id.goToFiltersButton);
        Button addKeywordButton = findViewById(R.id.addKeywordButton);
        Button restoreDefaultsButton = findViewById(R.id.restoreDefaultsButton);
        Button testButton = findViewById(R.id.testButton);
        Button testDeliveryButton = findViewById(R.id.testDeliveryButton);
        Button testVibrationButton = findViewById(R.id.testVibrationButton);
        Button openChannelVibrationButton = findViewById(R.id.openChannelVibrationButton);

        resetStatsButton.setOnClickListener(v -> confirmResetStats());
        chartRange6Button.setOnClickListener(v -> setChartMonths(6));
        chartRange12Button.setOnClickListener(v -> setChartMonths(12));
        monthlyBlockedChart.setOnMonthSelectedListener(this::renderSelectedMonthDetail);
        goToFiltersButton.setOnClickListener(v -> selectTab(TAB_FILTER, true));
        openSetupWizardButton.setOnClickListener(v -> openSetupAtBestStep());
        addKeywordButton.setOnClickListener(v -> addNewKeyword());
        restoreDefaultsButton.setOnClickListener(v -> restoreDefaultKeywords());
        enableNotificationAccessButton.setOnClickListener(v -> openNotificationAccessSettings());
        openChannelVibrationButton.setOnClickListener(v -> openSmsChannelSettings());
        testButton.setOnClickListener(v -> runLocalTest());
        testDeliveryButton.setOnClickListener(v -> runDeliveryReportTest());
        testVibrationButton.setOnClickListener(v -> runVibrationTest());

        newKeywordInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addNewKeyword();
                return true;
            }
            return false;
        });

        deliveryReportSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingSwitches) return;
            if (isChecked && !SetupState.hasSms(this)) {
                Toast.makeText(this,
                        "برای گزارش تحویل، ابتدا دسترسی پیامک را فعال کنید",
                        Toast.LENGTH_LONG).show();
                openSetupAtBestStep();
            }
            DeliveryReportTracker.setEnabled(this, isChecked);
            updateToolsSection();
        });

        wakeScreenSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingSwitches) return;
            SmsNotifications.setWakeScreenEnabled(this, isChecked);
            if (isChecked && SetupState.screenWakeStepNeeded()
                    && !SetupState.screenWakeReady(this)) {
                Toast.makeText(this,
                        "در اندروید ۱۴+ اجازه روشن کردن صفحه قفل را در مراحل دسترسی فعال کنید",
                        Toast.LENGTH_LONG).show();
                openSetupAtBestStep();
            }
        });

        vibrationSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingSwitches) return;
            SmsNotifications.setVibrationEnabled(this, isChecked);
            if (isChecked) {
                SmsNotifications.vibrateTest(this);
                Toast.makeText(this, "ویبره اعلان‌ها فعال شد ✓", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "ویبره اعلان‌ها خاموش شد", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void selectTab(int tabIndex, boolean scrollToTop) {
        activeTab = tabIndex;
        tabHome.setVisibility(tabIndex == TAB_HOME ? View.VISIBLE : View.GONE);
        tabFilter.setVisibility(tabIndex == TAB_FILTER ? View.VISIBLE : View.GONE);
        tabTools.setVisibility(tabIndex == TAB_TOOLS ? View.VISIBLE : View.GONE);

        styleNavItem(navHome, navHomeIcon, navHomeLabel, tabIndex == TAB_HOME);
        styleNavItem(navFilter, navFilterIcon, navFilterLabel, tabIndex == TAB_FILTER);
        styleNavItem(navTools, navToolsIcon, navToolsLabel, tabIndex == TAB_TOOLS);

        if (scrollToTop && mainScrollView != null) {
            mainScrollView.scrollTo(0, 0);
        }
    }

    private void styleNavItem(View container, ImageView icon, TextView label, boolean selected) {
        if (selected) {
            container.setBackgroundResource(R.drawable.bg_nav_pill_active);
            icon.setImageTintList(ColorStateList.valueOf(getColor(R.color.primary)));
            label.setTextColor(getColor(R.color.primary_dark));
            label.setTypeface(null, Typeface.BOLD);
        } else {
            container.setBackground(null);
            icon.setImageTintList(ColorStateList.valueOf(getColor(R.color.text_muted)));
            label.setTextColor(getColor(R.color.text_muted));
            label.setTypeface(null, Typeface.NORMAL);
        }
    }

    private void refreshAll() {
        DeliveryReportTracker.startMonitoring(this);
        SmsDeliveryJobService.ensureScheduled(this);
        updateBlockedStats();
        updateSetupSummary();
        renderRules();
        updateToolsSection();
    }

    private void updateBlockedStats() {
        BlockedStats.Snapshot snapshot = BlockedStats.getSnapshot(this);
        totalBlockedCount.setText(toPersianDigits(String.valueOf(snapshot.totalBlocked)));
        thisMonthBlockedCount.setText(toPersianDigits(String.valueOf(snapshot.thisMonthBlocked)));
        todayBlockedCount.setText(toPersianDigits(String.valueOf(snapshot.todayBlocked)));

        if (snapshot.lastBlockedTimeMs > 0L) {
            String timeText = formatTimestamp(snapshot.lastBlockedTimeMs);
            if (!snapshot.lastBlockedRule.isEmpty()) {
                lastBlockedInfo.setText("آخرین مسدودسازی: " + timeText
                        + " • با عبارت «" + snapshot.lastBlockedRule + "»");
            } else {
                lastBlockedInfo.setText("آخرین مسدودسازی: " + timeText);
            }
        } else if (snapshot.totalBlocked > 0L) {
            lastBlockedInfo.setText("تعداد کل پیامک‌های تبلیغاتی مسدودشده در بالا ثبت شده است.");
        } else {
            lastBlockedInfo.setText(
                    "هنوز پیامک تبلیغاتی مسدود نشده است — پس از دریافت پیامک، آمار اینجا به‌صورت زنده به‌روزرسانی می‌شود.");
        }

        updateMonthlyChart();
    }

    private void setChartMonths(int months) {
        if (chartMonths == months) return;
        chartMonths = months;
        updateMonthlyChart();
    }

    private void updateMonthlyChart() {
        boolean isSix = (chartMonths <= 6);
        chartRange6Button.setBackgroundResource(
                isSix ? R.drawable.bg_button_secondary : R.drawable.bg_button_ghost);
        chartRange6Button.setTextColor(getColor(
                isSix ? R.color.primary_dark : R.color.text_secondary));
        chartRange12Button.setBackgroundResource(
                isSix ? R.drawable.bg_button_ghost : R.drawable.bg_button_secondary);
        chartRange12Button.setTextColor(getColor(
                isSix ? R.color.text_secondary : R.color.primary_dark));

        List<BlockedStats.MonthlyEntry> series = BlockedStats.getMonthlySeries(this, chartMonths);
        int rangeTotal = 0;
        BlockedStats.MonthlyEntry peak = null;
        for (BlockedStats.MonthlyEntry entry : series) {
            rangeTotal += entry.count;
            if (peak == null || entry.count > peak.count) {
                peak = entry;
            }
        }

        if (rangeTotal == 0) {
            monthlyChartSummary.setText(toPersianDigits(
                    "جمع " + chartMonths + " ماه اخیر: ۰ پیامک مسدودشده"));
        } else {
            monthlyChartSummary.setText(toPersianDigits(
                    "جمع " + chartMonths + " ماه اخیر: " + rangeTotal + " پیامک • بیشترین: "
                            + peak.fullName + " (" + peak.count + " مورد)"));
        }

        monthlyBlockedChart.setData(series);
    }

    private void renderSelectedMonthDetail(BlockedStats.MonthlyEntry entry) {
        if (entry == null) return;
        String suffix = entry.currentMonth ? " (ماه جاری)" : "";
        selectedMonthDetail.setText(toPersianDigits(
                entry.fullName + " " + entry.jalaliYear + suffix
                        + ": " + entry.count + " پیامک تبلیغاتی مسدودشده"));
    }

    private void confirmResetStats() {
        new AlertDialog.Builder(this)
                .setTitle("صفر کردن آمار")
                .setMessage("تعداد پیامک‌های مسدودشده صفر شود؟")
                .setPositiveButton("بله، صفر کن", (d, w) -> {
                    BlockedStats.reset(this);
                    updateBlockedStats();
                    Toast.makeText(this, "آمار مسدودسازی صفر شد", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("انصراف", null)
                .show();
    }

    private void updateSetupSummary() {
        boolean coreReady = SetupState.hasSms(this) && SetupState.notificationsEnabled(this);
        int missing = SetupActivity.countMissingSteps(this);

        protectionStatusPill.setText(coreReady ? "فیلتر فعال" : "نیاز به تنظیم");
        protectionStatusPill.setBackgroundResource(
                coreReady ? R.drawable.bg_status_pill_live : R.drawable.bg_status_pill_warn);

        if (missing == 0) {
            setupSummaryTitle.setText("همه دسترسی‌ها آماده است");
            setupSummarySubtitle.setText("فیلتر پیامک، پاپ‌آپ، ویبره و گزارش تحویل فعال هستند");
            setupSummaryPill.setText("تکمیل ✓");
            setupSummaryPill.setBackgroundResource(R.drawable.bg_pill_success);
            setupSummaryPill.setTextColor(getColor(R.color.success_text));
            openSetupWizardButton.setText("مرور مرحله‌به‌مرحله دسترسی‌ها");
        } else {
            setupSummaryTitle.setText("تکمیل دسترسی‌های برنامه");
            setupSummarySubtitle.setText(toPersianDigits(
                    missing + " مرحله برای عملکرد کامل باقی مانده است"));
            setupSummaryPill.setText(toPersianDigits(missing + " مورد باقی‌مانده"));
            setupSummaryPill.setBackgroundResource(R.drawable.bg_pill_pending);
            setupSummaryPill.setTextColor(getColor(R.color.warning_text));
            openSetupWizardButton.setText("ادامه مرحله‌به‌مرحله دسترسی‌ها");
        }
    }

    private void openSetupAtBestStep() {
        startActivity(SetupActivity.createIntent(this, SetupActivity.findBestStartStep(this)));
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
            Toast.makeText(this, "عبارت به لیست مسدودسازی اضافه شد", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "این عبارت از قبل در لیست وجود دارد", Toast.LENGTH_SHORT).show();
        }
    }

    private void restoreDefaultKeywords() {
        int restored = SmsFilter.restoreDefaultRules(this);
        renderRules();
        if (restored > 0) {
            Toast.makeText(this,
                    toPersianDigits(restored + " عبارت پیش‌فرض بازیابی و فعال شد"),
                    Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "همه عبارات پیش‌فرض از قبل فعال هستند ✓",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void renderRules() {
        keywordsContainer.removeAllViews();
        List<SmsFilter.FilterRule> rules = SmsFilter.getRules(this);
        updateRuleSummaries(rules);

        if (rules.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("هیچ عبارتی برای مسدودسازی ثبت نشده است. از دکمه «بازیابی پیش‌فرض‌ها» یا کادر بالا استفاده کنید.");
            empty.setTextColor(getColor(R.color.text_muted));
            empty.setTextSize(14f);
            keywordsContainer.addView(empty);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        for (SmsFilter.FilterRule rule : rules) {
            View row = inflater.inflate(R.layout.item_filter_keyword, keywordsContainer, false);
            Switch keywordSwitch = row.findViewById(R.id.keywordSwitch);
            TextView keywordText = row.findViewById(R.id.keywordText);
            TextView keywordTypeBadge = row.findViewById(R.id.keywordTypeBadge);
            Button deleteButton = row.findViewById(R.id.deleteKeywordButton);

            keywordText.setText(rule.text);
            applyRuleVisualState(keywordText, rule.enabled);

            if (rule.defaultRule) {
                keywordTypeBadge.setText("پیش‌فرض");
                keywordTypeBadge.setBackgroundResource(R.drawable.bg_badge_default);
                keywordTypeBadge.setTextColor(getColor(R.color.primary_dark));
            } else {
                keywordTypeBadge.setText("دلخواه");
                keywordTypeBadge.setBackgroundResource(R.drawable.bg_badge_custom);
                keywordTypeBadge.setTextColor(getColor(R.color.text_secondary));
            }

            keywordSwitch.setChecked(rule.enabled);
            keywordSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                SmsFilter.setRuleEnabled(this, rule.text, isChecked);
                applyRuleVisualState(keywordText, isChecked);
                updateRuleSummaries(SmsFilter.getRules(this));
            });

            deleteButton.setOnClickListener(view -> {
                SmsFilter.removeRule(this, rule.text);
                renderRules();
                Toast.makeText(this, "عبارت «" + rule.text + "» حذف شد", Toast.LENGTH_SHORT).show();
            });
            keywordsContainer.addView(row);
        }
    }

    private void updateRuleSummaries(List<SmsFilter.FilterRule> rules) {
        int enabledCount = 0;
        int defaultCount = 0;
        int customCount = 0;
        List<String> activeTexts = new ArrayList<>();

        for (SmsFilter.FilterRule rule : rules) {
            if (rule.defaultRule) {
                defaultCount++;
            } else {
                customCount++;
            }
            if (rule.enabled) {
                enabledCount++;
                activeTexts.add(rule.text);
            }
        }

        String summary = toPersianDigits(enabledCount + " عبارت فعال از " + rules.size()
                + " مورد (" + defaultCount + " پیش‌فرض • " + customCount + " دلخواه)");
        rulesCountSubtitle.setText(summary);
        homeRulesSummarySubtitle.setText(summary);

        if (activeTexts.isEmpty()) {
            homeRulesPreviewText.setText(
                    "هیچ عبارتی فعال نیست. برای مسدودسازی پیامک‌های تبلیغاتی، وارد بخش «موارد مسدودسازی» شوید.");
        } else {
            StringBuilder preview = new StringBuilder("موارد فعال مسدودسازی: ");
            for (int i = 0; i < activeTexts.size(); i++) {
                if (i > 0) preview.append("  •  ");
                preview.append(activeTexts.get(i));
            }
            homeRulesPreviewText.setText(preview.toString());
        }
    }

    private void applyRuleVisualState(TextView keywordText, boolean enabled) {
        keywordText.setTextColor(getColor(enabled ? R.color.text_primary : R.color.text_muted));
        keywordText.setAlpha(enabled ? 1.0f : 0.65f);
    }

    private void updateToolsSection() {
        updatingSwitches = true;
        deliveryReportSwitch.setChecked(DeliveryReportTracker.isEnabled(this));
        wakeScreenSwitch.setChecked(SmsNotifications.isWakeScreenEnabled(this));
        vibrationSwitch.setChecked(SmsNotifications.isVibrationEnabled(this));
        updatingSwitches = false;

        DeliveryReportTracker.Diagnostics diag = DeliveryReportTracker.getDiagnostics(this);
        boolean hasNotifAccess = SetupState.hasNotificationAccess(this);
        enableNotificationAccessButton.setVisibility(
                diag.enabled && !hasNotifAccess ? View.VISIBLE : View.GONE);

        if (!diag.enabled) {
            deliveryDiagnosticsText.setText("وضعیت: غیرفعال");
        } else if (!diag.hasReadSms && !hasNotifAccess) {
            deliveryDiagnosticsText.setText("وضعیت: نیازمند دسترسی پیامک یا دسترسی اعلان‌ها");
        } else {
            StringBuilder sb = new StringBuilder();
            if (diag.notificationListenerActive || hasNotifAccess) {
                sb.append("پل گزارش تحویل پیامک‌رسان: فعال ✓");
            } else {
                sb.append("پیشنهاد: برای گزارش تحویل دقیق در Google Messages و سامسونگ، دسترسی اعلان‌ها را فعال کنید");
            }
            if (diag.foregroundServiceActive) {
                sb.append("\nرصد زنده دیتابیس SMS: فعال ✓");
            }
            if (diag.lastReportTimeMs > 0L) {
                String statusLabel = diag.lastReportDelivered ? "تحویل موفق" : "عدم تحویل";
                String recipient = diag.lastReportRecipient.isEmpty()
                        ? "مخاطب" : diag.lastReportRecipient;
                sb.append("\nآخرین گزارش: ").append(statusLabel)
                        .append(" (").append(recipient).append(" - ")
                        .append(formatTimestamp(diag.lastReportTimeMs)).append(")");
            } else if (diag.hasOutgoingSms) {
                sb.append("\nآخرین پیامک ارسالی: ").append(describeSmsStatus(diag.latestOutgoingStatus));
            }
            deliveryDiagnosticsText.setText(sb.toString());
        }
    }

    private void openNotificationAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            Toast.makeText(this,
                    "گزینه «SMS Notification Filter» را فعال کنید (اعلان گزارش تحویل پیامک‌رسان را روشن نگه دارید)",
                    Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            Toast.makeText(this, "صفحه دسترسی اعلان‌ها در دسترس نیست", Toast.LENGTH_LONG).show();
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
            Intent fallback = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            fallback.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            try {
                startActivity(fallback);
            } catch (Exception ignored) {
                Toast.makeText(this, "تنظیمات اعلان در دسترس نیست", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void runVibrationTest() {
        testResult.setVisibility(View.VISIBLE);
        boolean ok = SmsNotifications.vibrateTest(this);
        if (ok) {
            testResult.setBackgroundResource(R.drawable.bg_success);
            testResult.setTextColor(getColor(R.color.success_text));
            testResult.setText("فرمان ویبره با قدرت کامل ارسال شد ✓");
        } else {
            testResult.setBackgroundResource(R.drawable.bg_warning);
            testResult.setTextColor(getColor(R.color.warning_text));
            testResult.setText("ویبره اجرا نشد (حالت مزاحم نشوید / Do Not Disturb یا تنظیمات لرزش گوشی را بررسی کنید).");
        }
    }

    private static String describeSmsStatus(int status) {
        if (status == Telephony.Sms.STATUS_COMPLETE) return "تحویل داده شده";
        if (status >= Telephony.Sms.STATUS_FAILED) return "عدم تحویل";
        if (status == Telephony.Sms.STATUS_PENDING) return "در انتظار تحویل";
        return "بدون گزارش تحویل";
    }

    private void runLocalTest() {
        String body = testMessage.getText().toString();
        testResult.setVisibility(View.VISIBLE);
        if (body.trim().isEmpty()) {
            testResult.setBackgroundResource(R.drawable.bg_status);
            testResult.setTextColor(getColor(R.color.text_secondary));
            testResult.setText("ابتدا یک متن نمونه وارد کنید.");
            return;
        }
        SmsFilter.FilterRule matched = SmsFilter.findMatchingRule(this, body);
        if (matched != null) {
            testResult.setBackgroundResource(R.drawable.bg_warning);
            testResult.setTextColor(getColor(R.color.warning_text));
            testResult.setText("مسدود شد ✓ (تطابق با عبارت «" + matched.text
                    + "»): هیچ اعلانی برای این متن ساخته نشد.");
            return;
        }
        boolean sent = SmsNotifications.show(this, "آزمایش", body);
        if (sent) {
            testResult.setBackgroundResource(R.drawable.bg_success);
            testResult.setTextColor(getColor(R.color.success_text));
            testResult.setText("مجاز: هیچ عبارتی مطابقت نداشت و اعلان آزمایشی با پاپ‌آپ و ویبره نمایش داده شد.");
        } else {
            testResult.setBackgroundResource(R.drawable.bg_warning);
            testResult.setTextColor(getColor(R.color.warning_text));
            testResult.setText("مجاز، ولی اعلان ساخته نشد. در مراحل دسترسی مجوز اعلان را فعال کنید.");
        }
    }

    private void runDeliveryReportTest() {
        testResult.setVisibility(View.VISIBLE);
        boolean sent = SmsNotifications.showDeliveryReport(
                this, "مخاطب آزمایشی", "سلام، این یک پیام نمونه است", true);
        if (sent) {
            testResult.setBackgroundResource(R.drawable.bg_success);
            testResult.setTextColor(getColor(R.color.success_text));
            testResult.setText("اعلان آزمایشی گزارش تحویل با ویبره نمایش داده شد ✓");
        } else {
            testResult.setBackgroundResource(R.drawable.bg_warning);
            testResult.setTextColor(getColor(R.color.warning_text));
            testResult.setText("اعلان ساخته نشد. مجوز اعلان برنامه را فعال کنید.");
        }
    }

    private static String formatTimestamp(long timeMs) {
        Date now = new Date();
        Date target = new Date(timeMs);
        SimpleDateFormat dayKey = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.US);
        if (dayKey.format(now).equals(dayKey.format(target))) {
            return "امروز ساعت " + toPersianDigits(timeFmt.format(target));
        }
        SimpleDateFormat fullFmt = new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US);
        return toPersianDigits(fullFmt.format(target));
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
