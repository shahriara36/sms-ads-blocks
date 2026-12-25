package com.example.smsnotificationfilter.ui;

import com.example.smsnotificationfilter.R;
import com.example.smsnotificationfilter.notification.SmsNotifications;
import com.example.smsnotificationfilter.receiver.DeliveryReportTracker;
import com.example.smsnotificationfilter.receiver.SmsDeliveryJobService;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Focused step-by-step permission and setup flow:
 * - Shows ONLY the current step's information (never dumps all permissions on one page)
 * - Directly triggers system permission prompts upon entering each permission step
 * - Automatically advances to the next step as soon as the permission/setting is granted
 */
public final class SetupActivity extends Activity {
    private static final String PREFS_NAME = "sms_setup_prefs";
    private static final String KEY_SETUP_COMPLETED = "setup_completed_v1";
    private static final String EXTRA_START_STEP = "start_step";
    private static final long AUTO_PROMPT_DELAY_MS = 280L;

    private static final int REQ_SMS = 401;
    private static final int REQ_NOTIFICATIONS = 402;
    private static final int REQ_CONTACTS = 403;

    private static final int STEP_SMS = 0;
    private static final int STEP_NOTIFICATIONS = 1;
    private static final int STEP_CONTACTS = 2;
    private static final int STEP_SCREEN_WAKE = 3;
    private static final int STEP_BATTERY = 4;
    private static final int STEP_NOTIFICATION_ACCESS = 5;
    private static final int STEP_DEFAULT_SMS = 6;
    private static final int STEP_DELIVERY = 7;

    private final List<Integer> steps = new ArrayList<>();
    private final Set<Integer> autoPromptedSteps = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingAutoPrompt;

    private int currentIndex = 0;
    private boolean openedDefaultSmsSettings = false;
    private boolean launchedExternalSettings = false;

    private TextView stepCounter;
    private LinearLayout progressContainer;
    private ImageView stepIcon;
    private TextView stepTitle;
    private TextView stepDescription;
    private TextView stepPoints;
    private View deliverySwitchRow;
    private Switch deliverySwitch;
    private TextView stepStatus;
    private TextView guideText;
    private Button primaryButton;
    private Button secondaryButton;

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

    public static Intent createIntent(Context context, int startStepIndex) {
        Intent intent = new Intent(context, SetupActivity.class);
        intent.putExtra(EXTRA_START_STEP, startStepIndex);
        return intent;
    }

    public static int countMissingSteps(Context context) {
        List<Integer> order = buildStepOrder();
        int missing = 0;
        for (int step : order) {
            if (step != STEP_DELIVERY && !isStepSatisfied(context, step)) {
                missing++;
            }
        }
        return missing;
    }

    public static int findBestStartStep(Context context) {
        List<Integer> order = buildStepOrder();
        for (int i = 0; i < order.size(); i++) {
            int step = order.get(i);
            if (!isStepSatisfied(context, step)) {
                return i;
            }
        }
        return 0;
    }

    private static List<Integer> buildStepOrder() {
        List<Integer> list = new ArrayList<>();
        list.add(STEP_SMS);
        list.add(STEP_NOTIFICATIONS);
        list.add(STEP_CONTACTS);
        if (SetupState.screenWakeStepNeeded()) {
            list.add(STEP_SCREEN_WAKE);
        }
        list.add(STEP_BATTERY);
        list.add(STEP_NOTIFICATION_ACCESS);
        list.add(STEP_DEFAULT_SMS);
        list.add(STEP_DELIVERY);
        return list;
    }

    private static boolean isStepSatisfied(Context context, int step) {
        switch (step) {
            case STEP_SMS:
                return SetupState.hasSms(context);
            case STEP_NOTIFICATIONS:
                return SetupState.notificationsEnabled(context);
            case STEP_CONTACTS:
                return SetupState.hasContacts(context);
            case STEP_SCREEN_WAKE:
                return SetupState.screenWakeReady(context);
            case STEP_BATTERY:
                return SetupState.batteryReady(context);
            case STEP_NOTIFICATION_ACCESS:
                return SetupState.hasNotificationAccess(context);
            case STEP_DEFAULT_SMS:
                return SetupState.defaultSmsNotificationsHandled(context)
                        || SetupState.hasNotificationAccess(context);
            case STEP_DELIVERY:
                return true;
            default:
                return false;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setup);
        SmsNotifications.ensureChannel(this);

        steps.clear();
        steps.addAll(buildStepOrder());

        int requested = getIntent().getIntExtra(EXTRA_START_STEP, findBestStartStep(this));
        currentIndex = Math.max(0, Math.min(steps.size() - 1, requested));

        stepCounter = findViewById(R.id.stepCounter);
        progressContainer = findViewById(R.id.progressContainer);
        stepIcon = findViewById(R.id.stepIcon);
        stepTitle = findViewById(R.id.stepTitle);
        stepDescription = findViewById(R.id.stepDescription);
        stepPoints = findViewById(R.id.stepPoints);
        deliverySwitchRow = findViewById(R.id.deliverySwitchRow);
        deliverySwitch = findViewById(R.id.deliverySwitch);
        stepStatus = findViewById(R.id.stepStatus);
        guideText = findViewById(R.id.guideText);
        primaryButton = findViewById(R.id.primaryButton);
        secondaryButton = findViewById(R.id.secondaryButton);

        Button skipButton = findViewById(R.id.skipButton);
        skipButton.setOnClickListener(v -> finishSetup());

        deliverySwitch.setChecked(DeliveryReportTracker.isEnabled(this));
        deliverySwitch.setOnCheckedChangeListener((btn, isChecked) ->
                DeliveryReportTracker.setEnabled(this, isChecked));

        buildProgressSegments();
        renderCurrentStep(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (SetupState.hasSms(this)) {
            DeliveryReportTracker.startMonitoring(this);
        }

        int step = steps.get(currentIndex);
        if (step == STEP_DEFAULT_SMS && openedDefaultSmsSettings) {
            openedDefaultSmsSettings = false;
            launchedExternalSettings = false;
            SetupState.setDefaultSmsNotificationsHandled(this, true);
            Toast.makeText(this, "تنظیم اعلان پیامک قبلی ثبت شد ✓", Toast.LENGTH_SHORT).show();
            advanceToNextIncompleteStep();
            return;
        }

        if (launchedExternalSettings && step != STEP_DELIVERY && isStepSatisfied(this, step)) {
            launchedExternalSettings = false;
            showGrantedToast(step);
            advanceToNextIncompleteStep();
            return;
        }

        launchedExternalSettings = false;
        renderCurrentStep(false);
    }

    @Override
    protected void onDestroy() {
        cancelAutoPrompt();
        super.onDestroy();
    }

    private void buildProgressSegments() {
        progressContainer.removeAllViews();
        int marginPx = Math.round(3f * getResources().getDisplayMetrics().density);
        for (int i = 0; i < steps.size(); i++) {
            View bar = new View(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) {
                params.setMarginStart(marginPx);
            }
            bar.setLayoutParams(params);
            progressContainer.addView(bar);
        }
    }

    private void updateProgressSegments() {
        for (int i = 0; i < progressContainer.getChildCount(); i++) {
            View bar = progressContainer.getChildAt(i);
            bar.setBackgroundResource(i <= currentIndex
                    ? R.drawable.bg_progress_active
                    : R.drawable.bg_progress_inactive);
        }
    }

    private void renderCurrentStep(boolean allowAutoPrompt) {
        cancelAutoPrompt();
        int step = steps.get(currentIndex);
        stepCounter.setText(toPersianDigits("مرحله " + (currentIndex + 1) + " از " + steps.size()));
        updateProgressSegments();

        deliverySwitchRow.setVisibility(View.GONE);
        guideText.setVisibility(View.GONE);
        secondaryButton.setVisibility(View.GONE);

        switch (step) {
            case STEP_SMS:
                renderSmsStep(allowAutoPrompt);
                break;
            case STEP_NOTIFICATIONS:
                renderNotificationStep(allowAutoPrompt);
                break;
            case STEP_CONTACTS:
                renderContactsStep(allowAutoPrompt);
                break;
            case STEP_SCREEN_WAKE:
                renderScreenWakeStep();
                break;
            case STEP_BATTERY:
                renderBatteryStep(allowAutoPrompt);
                break;
            case STEP_NOTIFICATION_ACCESS:
                renderNotificationAccessStep();
                break;
            case STEP_DEFAULT_SMS:
                renderDefaultSmsStep();
                break;
            case STEP_DELIVERY:
                renderDeliveryStep();
                break;
            default:
                finishSetup();
                break;
        }
    }

    private void renderSmsStep(boolean allowAutoPrompt) {
        boolean ready = SetupState.hasSms(this);
        stepIcon.setImageResource(R.drawable.ic_sms);
        stepTitle.setText("دسترسی پیامک (SMS)");
        stepDescription.setText("برای بررسی پیامک‌های تبلیغاتی و تشخیص گزارش تحویل، دسترسی پیامک لازم است.");
        stepPoints.setText(
                "• هیچ پیامکی حذف نمی‌شود و تمام بررسی‌ها آفلاین است\n"
                        + "• با اعطای دسترسی، خودکار به مرحله بعد می‌روید");
        applyStatusBadge(ready, "دسترسی پیامک فعال شد ✓", "در انتظار تأیید دسترسی");

        if (!ready && Build.VERSION.SDK_INT >= 33 && autoPromptedSteps.contains(STEP_SMS)) {
            guideText.setText(
                    "اندروید ۱۳+: اگر گزینه SMS خاکستری است، روی «تنظیمات برنامه» بزنید ← منوی سه‌نقطه (⋮) ← Allow restricted settings ← Permissions ← SMS ← Allow.");
            guideText.setVisibility(View.VISIBLE);
        }

        if (ready) {
            primaryButton.setText("مرحله بعد");
            primaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());
        } else {
            primaryButton.setText("اعطای دسترسی پیامک");
            primaryButton.setOnClickListener(v -> requestSmsPermissions());

            if (Build.VERSION.SDK_INT >= 33) {
                secondaryButton.setVisibility(View.VISIBLE);
                secondaryButton.setText("باز کردن تنظیمات برنامه (Restricted settings)");
                secondaryButton.setOnClickListener(v -> openAppInfoSettings());
            }

            if (allowAutoPrompt && autoPromptedSteps.add(STEP_SMS)) {
                scheduleAutoPrompt(this::requestSmsPermissions);
            }
        }
    }

    private void renderNotificationStep(boolean allowAutoPrompt) {
        boolean ready = SetupState.notificationsEnabled(this);
        stepIcon.setImageResource(R.drawable.ic_bell);
        stepTitle.setText("دسترسی اعلان، پاپ‌آپ و ویبره");
        stepDescription.setText("برای نمایش اعلان پیامک‌های مهم و گزارش تحویل همراه با پاپ‌آپ و ویبره، اجازه اعلان را فعال کنید.");
        stepPoints.setText(
                "• اعلان پیامک‌های غیرتبلیغاتی با پاپ‌آپ و ویبره\n"
                        + "• با فعال‌سازی، خودکار به مرحله بعد می‌روید");
        applyStatusBadge(ready, "اعلان و ویبره فعال است ✓", "در انتظار اجازه اعلان");

        if (ready) {
            primaryButton.setText("مرحله بعد");
            primaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("تست اعلان و ویبره");
            secondaryButton.setOnClickListener(v -> sendPopupTestNotification());
        } else {
            primaryButton.setText("اعطای دسترسی اعلان");
            primaryButton.setOnClickListener(v -> requestOrOpenNotificationSettings());

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("رد شدن فعلاً");
            secondaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());

            if (allowAutoPrompt && Build.VERSION.SDK_INT >= 33
                    && autoPromptedSteps.add(STEP_NOTIFICATIONS)) {
                scheduleAutoPrompt(this::requestOrOpenNotificationSettings);
            }
        }
    }

    private void renderContactsStep(boolean allowAutoPrompt) {
        boolean ready = SetupState.hasContacts(this);
        stepIcon.setImageResource(R.drawable.ic_contacts);
        stepTitle.setText("دسترسی مخاطبین");
        stepDescription.setText("برای نمایش نام و عکس مخاطب روی اعلان پیامک به‌جای شماره، دسترسی مخاطبین را تأیید کنید.");
        stepPoints.setText(
                "• دسترسی کاملاً محلی و بدون اینترنت است\n"
                        + "• این مرحله اختیاری است و پس از تأیید به مرحله بعد می‌روید");
        applyStatusBadge(ready, "دسترسی مخاطبین فعال است ✓", "اختیاری • در انتظار تأیید");

        if (ready) {
            primaryButton.setText("مرحله بعد");
            primaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());
        } else {
            primaryButton.setText("اعطای دسترسی مخاطبین");
            primaryButton.setOnClickListener(v -> requestContactsPermission());

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("رد شدن (اختیاری)");
            secondaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());

            if (allowAutoPrompt && autoPromptedSteps.add(STEP_CONTACTS)) {
                scheduleAutoPrompt(this::requestContactsPermission);
            }
        }
    }

    private void renderScreenWakeStep() {
        boolean ready = SetupState.screenWakeReady(this);
        stepIcon.setImageResource(R.drawable.ic_screen_wake);
        stepTitle.setText("روشن شدن صفحه هنگام قفل");
        stepDescription.setText("برای روشن شدن صفحه گوشی هنگام رسیدن پیامک غیرتبلیغاتی در حالت قفل، این اجازه را فعال کنید.");
        stepPoints.setText(
                "• گوشی قفل می‌ماند و فقط صفحه برای دیدن پیامک روشن می‌شود\n"
                        + "• برای پیامک‌های تبلیغاتی صفحه روشن نمی‌شود");
        applyStatusBadge(ready, "روشن شدن صفحه فعال است ✓", "نیاز به فعال‌سازی در تنظیمات");

        if (ready) {
            primaryButton.setText("مرحله بعد");
            primaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());
        } else {
            primaryButton.setText("فعال‌سازی روشن شدن صفحه");
            primaryButton.setOnClickListener(v -> openFullScreenIntentSettings());

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("رد شدن فعلاً");
            secondaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());
        }
    }

    private void renderBatteryStep(boolean allowAutoPrompt) {
        boolean ready = SetupState.batteryReady(this);
        stepIcon.setImageResource(R.drawable.ic_battery);
        stepTitle.setText("اجرای پایدار و گزارش تحویل");
        stepDescription.setText("برای دریافت فوری گزارش تحویل پیامک‌ها در پس‌زمینه، محدودیت باتری را برای این برنامه بردارید.");
        stepPoints.setText(
                "• از متوقف شدن رصد گزارش تحویل توسط سیستم‌عامل جلوگیری می‌کند\n"
                        + "• مصرف باتری نزدیک به صفر است");
        applyStatusBadge(ready, "بهینه‌سازی باتری نامحدود است ✓", "پیشنهادی برای گزارش تحویل فوری");

        if (ready) {
            primaryButton.setText("مرحله بعد");
            primaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());
        } else {
            primaryButton.setText("نامحدود کردن باتری");
            primaryButton.setOnClickListener(v -> requestIgnoreBatteryOptimization());

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("رد شدن فعلاً");
            secondaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());

            if (allowAutoPrompt && autoPromptedSteps.add(STEP_BATTERY)) {
                scheduleAutoPrompt(this::requestIgnoreBatteryOptimization);
            }
        }
    }

    private void renderNotificationAccessStep() {
        boolean ready = SetupState.hasNotificationAccess(this);
        String defaultApp = SetupState.defaultSmsAppLabel(this);
        stepIcon.setImageResource(R.drawable.ic_delivery_check);
        stepTitle.setText("دسترسی اعلان‌ها (گزارش تحویل دقیق)");
        stepDescription.setText("برای دریافت ۱۰۰٪ مطمئن گزارش تحویل پیامک‌ها در Google Messages، سامسونگ و شیائومی، دسترسی به اعلان‌ها را فعال کنید.");
        stepPoints.setText(
                "• گزارش تحویل " + defaultApp + " را فوری با پاپ‌آپ و ویبره نمایش می‌دهد\n"
                        + "• اعلان تبلیغاتی و تکراری " + defaultApp + " را هم خودکار پاک می‌کند");
        applyStatusBadge(ready, "دسترسی اعلان‌ها فعال است ✓", "پیشنهادی برای گزارش تحویل فوری");

        if (ready) {
            primaryButton.setText("مرحله بعد");
            primaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());
        } else {
            primaryButton.setText("فعال‌سازی دسترسی به اعلان‌ها");
            primaryButton.setOnClickListener(v -> openNotificationListenerSettings());

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("رد شدن فعلاً");
            secondaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());
        }
    }

    private void renderDefaultSmsStep() {
        boolean ready = SetupState.defaultSmsNotificationsHandled(this);
        String defaultApp = SetupState.defaultSmsAppLabel(this);
        stepIcon.setImageResource(R.drawable.ic_bell_off);
        stepTitle.setText("خاموش کردن اعلان " + defaultApp);
        stepDescription.setText("برای حذف اعلان تبلیغاتی و جلوگیری از اعلان تکراری، اعلان برنامه پیامک پیش‌فرض گوشی را خاموش کنید.");
        stepPoints.setText(
                "• برنامه " + defaultApp + " همچنان پیش‌فرض می‌ماند و پیامک‌ها را نگه می‌دارد\n"
                        + "• پس از خاموش کردن اعلان آن و بازگشت، به مرحله آخر می‌روید");
        applyStatusBadge(ready, "انجام شد ✓", "مرحله مهم برای جلوگیری از اعلان تکراری");

        if (ready) {
            primaryButton.setText("مرحله بعد");
            primaryButton.setOnClickListener(v -> advanceToNextIncompleteStep());

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("باز کردن دوباره تنظیمات " + defaultApp);
            secondaryButton.setOnClickListener(v -> {
                openedDefaultSmsSettings = true;
                openDefaultSmsNotificationSettings();
            });
        } else {
            primaryButton.setText("خاموش کردن اعلان " + defaultApp);
            primaryButton.setOnClickListener(v -> {
                openedDefaultSmsSettings = true;
                openDefaultSmsNotificationSettings();
            });

            secondaryButton.setVisibility(View.VISIBLE);
            secondaryButton.setText("قبلاً خاموش کرده‌ام، ادامه");
            secondaryButton.setOnClickListener(v -> {
                SetupState.setDefaultSmsNotificationsHandled(this, true);
                advanceToNextIncompleteStep();
            });
        }
    }

    private void renderDeliveryStep() {
        stepIcon.setImageResource(R.drawable.ic_delivery_check);
        stepTitle.setText("گزارش تحویل پیامک‌ها");
        stepDescription.setText("همه‌چیز آماده است! با فعال بودن گزینه زیر، هر زمان پیامک ارسالی به مخاطب برسد، اعلان گزارش تحویل دریافت می‌کنید.");
        stepPoints.setText(
                "• سرویس رصد زنده گزارش تحویل به‌صورت خودکار فعال می‌شود\n"
                        + "• مطمئن شوید گزینه Delivery report در پیامک‌رسان اصلی نیز روشن است");
        deliverySwitchRow.setVisibility(View.VISIBLE);
        deliverySwitch.setChecked(DeliveryReportTracker.isEnabled(this));
        applyStatusBadge(true, "راه‌اندازی کامل شد ✓", "آماده");

        primaryButton.setText("ورود به برنامه ✓");
        primaryButton.setOnClickListener(v -> finishSetup());

        secondaryButton.setVisibility(View.VISIBLE);
        secondaryButton.setText("تست اعلان گزارش تحویل و ویبره");
        secondaryButton.setOnClickListener(v -> {
            boolean sent = SmsNotifications.showDeliveryReport(
                    this, "مخاطب آزمایشی", "سلام، این یک پیام نمونه است", true);
            Toast.makeText(this,
                    sent ? "اعلان آزمایشی گزارش تحویل با ویبره ارسال شد ✓"
                            : "ابتدا مجوز اعلان برنامه را فعال کنید",
                    Toast.LENGTH_SHORT).show();
        });
    }

    private void scheduleAutoPrompt(Runnable action) {
        cancelAutoPrompt();
        pendingAutoPrompt = () -> {
            if (!isFinishing() && !isDestroyed()) {
                action.run();
            }
        };
        handler.postDelayed(pendingAutoPrompt, AUTO_PROMPT_DELAY_MS);
    }

    private void cancelAutoPrompt() {
        if (pendingAutoPrompt != null) {
            handler.removeCallbacks(pendingAutoPrompt);
            pendingAutoPrompt = null;
        }
    }

    private void advanceToNextIncompleteStep() {
        for (int next = currentIndex + 1; next < steps.size(); next++) {
            int step = steps.get(next);
            if (step == STEP_DELIVERY || !isStepSatisfied(this, step)) {
                currentIndex = next;
                renderCurrentStep(true);
                return;
            }
        }
        finishSetup();
    }

    private void showGrantedToast(int step) {
        switch (step) {
            case STEP_SMS:
                Toast.makeText(this, "دسترسی پیامک فعال شد ✓", Toast.LENGTH_SHORT).show();
                break;
            case STEP_NOTIFICATIONS:
                Toast.makeText(this, "دسترسی اعلان و ویبره فعال شد ✓", Toast.LENGTH_SHORT).show();
                break;
            case STEP_CONTACTS:
                Toast.makeText(this, "دسترسی مخاطبین فعال شد ✓", Toast.LENGTH_SHORT).show();
                break;
            case STEP_SCREEN_WAKE:
                Toast.makeText(this, "روشن شدن صفحه فعال شد ✓", Toast.LENGTH_SHORT).show();
                break;
            case STEP_BATTERY:
                Toast.makeText(this, "اجرای پایدار در پس‌زمینه فعال شد ✓", Toast.LENGTH_SHORT).show();
                break;
            case STEP_NOTIFICATION_ACCESS:
                Toast.makeText(this, "دسترسی اعلان‌ها برای گزارش تحویل فعال شد ✓", Toast.LENGTH_SHORT).show();
                break;
            default:
                break;
        }
    }

    private void applyStatusBadge(boolean ready, String readyText, String pendingText) {
        stepStatus.setText(ready ? readyText : pendingText);
        stepStatus.setBackgroundResource(
                ready ? R.drawable.bg_pill_success : R.drawable.bg_pill_pending);
        stepStatus.setTextColor(getColor(
                ready ? R.color.success_text : R.color.warning_text));
    }

    private void requestSmsPermissions() {
        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECEIVE_SMS);
        }
        if (checkSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_SMS);
        }
        if (needed.isEmpty()) {
            DeliveryReportTracker.startMonitoring(this);
            advanceToNextIncompleteStep();
            return;
        }
        requestPermissions(needed.toArray(new String[0]), REQ_SMS);
    }

    private void requestContactsPermission() {
        if (SetupState.hasContacts(this)) {
            advanceToNextIncompleteStep();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQ_CONTACTS);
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
        if (SetupState.notificationsEnabled(this)) {
            advanceToNextIncompleteStep();
            return;
        }
        launchedExternalSettings = true;
        openNotificationSettings(getPackageName());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQ_SMS) {
            if (SetupState.hasSms(this)) {
                DeliveryReportTracker.startMonitoring(this);
                showGrantedToast(STEP_SMS);
                advanceToNextIncompleteStep();
            } else {
                renderCurrentStep(false);
                if (Build.VERSION.SDK_INT >= 33) {
                    showRestrictedSettingsDialog();
                }
            }
        } else if (requestCode == REQ_NOTIFICATIONS) {
            if (SetupState.notificationsEnabled(this)) {
                showGrantedToast(STEP_NOTIFICATIONS);
                advanceToNextIncompleteStep();
            } else {
                renderCurrentStep(false);
            }
        } else if (requestCode == REQ_CONTACTS) {
            if (SetupState.hasContacts(this)) {
                showGrantedToast(STEP_CONTACTS);
                advanceToNextIncompleteStep();
            } else {
                renderCurrentStep(false);
            }
        }
    }

    private void showRestrictedSettingsDialog() {
        String message = "در اندروید ۱۳ و بالاتر، برای فعال‌سازی دسترسی SMS در برنامه‌های خارج از گوگل‌پلی:\n\n"
                + "۱. روی «باز کردن تنظیمات برنامه» بزنید.\n"
                + "۲. از منوی سه‌نقطه بالا (⋮) گزینه «Allow restricted settings» را انتخاب کنید.\n"
                + "۳. وارد Permissions → SMS شوید و Allow را بزنید.";
        new AlertDialog.Builder(this)
                .setTitle("فعال‌سازی Allow Restricted Settings")
                .setMessage(message)
                .setPositiveButton("باز کردن تنظیمات برنامه", (d, w) -> openAppInfoSettings())
                .setNegativeButton("بستن", null)
                .show();
    }

    private void openAppInfoSettings() {
        launchedExternalSettings = true;
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
            Toast.makeText(this,
                    "منوی سه‌نقطه (⋮) ← Allow restricted settings ← Permissions ← SMS",
                    Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            launchedExternalSettings = false;
            Toast.makeText(this, "تنظیمات برنامه در دسترس نیست", Toast.LENGTH_LONG).show();
        }
    }

    private void sendPopupTestNotification() {
        boolean sent = SmsNotifications.show(
                this,
                "آزمایش فیلتر پیامک",
                "اگر این پیام را با پاپ‌آپ و ویبره دریافت کردید، تنظیمات عالی است ✓");
        Toast.makeText(this,
                sent ? "اعلان آزمایشی با پاپ‌آپ و ویبره ارسال شد ✓"
                        : "ابتدا اجازه نمایش اعلان را فعال کنید",
                Toast.LENGTH_SHORT).show();
    }

    private void openDefaultSmsNotificationSettings() {
        String smsPackage = SetupState.defaultSmsPackage(this);
        if (smsPackage == null || smsPackage.isEmpty()) {
            openedDefaultSmsSettings = false;
            Toast.makeText(this, "برنامه پیش‌فرض SMS پیدا نشد", Toast.LENGTH_LONG).show();
            return;
        }
        launchedExternalSettings = true;
        openNotificationSettings(smsPackage);
    }

    private void openNotificationSettings(String packageName) {
        Intent settings = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        settings.putExtra(Settings.EXTRA_APP_PACKAGE, packageName);
        try {
            startActivity(settings);
        } catch (Exception ex) {
            launchedExternalSettings = false;
            Toast.makeText(this, "تنظیمات اعلان در دسترس نیست", Toast.LENGTH_LONG).show();
        }
    }

    private void openNotificationListenerSettings() {
        launchedExternalSettings = true;
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            Toast.makeText(this,
                    "در لیست باز شده، گزینه «SMS Notification Filter» را فعال کنید",
                    Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            launchedExternalSettings = false;
            openAppInfoSettings();
        }
    }

    private void openFullScreenIntentSettings() {
        launchedExternalSettings = true;
        if (Build.VERSION.SDK_INT >= 34) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT);
            intent.setData(Uri.parse("package:" + getPackageName()));
            try {
                startActivity(intent);
                return;
            } catch (Exception ignored) {
                // Fall back to app info settings
            }
        }
        openAppInfoSettings();
    }

    @SuppressLint("BatteryLife")
    private void requestIgnoreBatteryOptimization() {
        launchedExternalSettings = true;
        Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (Exception ex) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
                launchedExternalSettings = false;
                Toast.makeText(this, "تنظیمات باتری در دسترس نیست", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void finishSetup() {
        cancelAutoPrompt();
        markSetupCompleted(this, true);
        DeliveryReportTracker.startMonitoring(this);
        SmsDeliveryJobService.ensureScheduled(this);
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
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
