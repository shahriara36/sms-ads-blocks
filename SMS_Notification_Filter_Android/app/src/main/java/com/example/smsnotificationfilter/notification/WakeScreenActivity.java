package com.example.smsnotificationfilter.notification;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;

/**
 * Invisible activity launched through the notification's full-screen intent when an
 * allowed SMS arrives while the phone is locked or the screen is off. It only turns the
 * screen on (it does NOT unlock the phone) and then closes itself, leaving the lock screen
 * visible with the new SMS notification.
 */
public final class WakeScreenActivity extends Activity {
    private static final long FINISH_DELAY_MS = 1800L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable finishRunnable = this::finishQuietly;

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SmsNotifications.wakeScreenIfLocked(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        SmsNotifications.wakeScreenIfLocked(this);
        handler.removeCallbacks(finishRunnable);
        handler.postDelayed(finishRunnable, FINISH_DELAY_MS);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(finishRunnable);
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void finishQuietly() {
        if (isFinishing()) return;
        finish();
        overridePendingTransition(0, 0);
    }
}
