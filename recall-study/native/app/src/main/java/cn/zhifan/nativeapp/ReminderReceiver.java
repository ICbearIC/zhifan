package cn.zhifan.nativeapp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Receives scheduled reminder alarms and evaluates them off the main thread. */
public final class ReminderReceiver extends BroadcastReceiver {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        final String action = intent.getAction();
        if (!Notifier.ALARM_DAILY.equals(action)
                && !Notifier.ALARM_BEDTIME.equals(action)
                && !Notifier.ALARM_GUARD.equals(action)
                && !Notifier.ALARM_TEST.equals(action)) {
            return;
        }
        final Context app = context.getApplicationContext();
        final PendingResult pr = goAsync();
        EXECUTOR.execute(() -> {
            try {
                Notifier.handleAlarm(app, action);
            } finally {
                pr.finish();
            }
        });
    }
}
