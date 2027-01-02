package cn.zhifan.nativeapp;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Offline local notification scheduler, rule evaluator, and poster. */
final class Notifier {
    static final String CHANNEL_STUDY = "zhifan_study";
    static final String CHANNEL_AI = "zhifan_ai";

    static final int ID_DAILY = 1001;
    static final int ID_BEDTIME = 1002;
    static final int ID_GUARD = 1003;
    static final int ID_AI = 1004;
    static final int ID_TEST = 1005;

    private static final int REQ_DAILY = 3001;
    private static final int REQ_BEDTIME = 3002;
    private static final int REQ_GUARD = 3003;
    private static final int REQ_TEST = 3004;

    static final String EXTRA_ACTION = "zhifan.notice.action";
    static final String ACTION_DAILY = "daily";
    static final String ACTION_BEDTIME = "bedtime";
    static final String ACTION_AI = "ai";

    static final String ALARM_DAILY = "cn.zhifan.nativeapp.ALARM_DAILY";
    static final String ALARM_BEDTIME = "cn.zhifan.nativeapp.ALARM_BEDTIME";
    static final String ALARM_GUARD = "cn.zhifan.nativeapp.ALARM_GUARD";
    static final String ALARM_TEST = "cn.zhifan.nativeapp.ALARM_TEST";

    static final String KEY_ENABLED = "notify_enabled";
    static final String KEY_DAILY_ON = "notify_daily_on";
    static final String KEY_DAILY_MIN = "notify_daily_min";
    static final String KEY_BEDTIME_ON = "notify_bedtime_on";
    static final String KEY_BEDTIME_MIN = "notify_bedtime_min";
    static final String KEY_GUARD_ON = "notify_guard_on";
    static final String KEY_GUARD_MIN = "notify_guard_min";
    static final String KEY_AI_ON = "notify_ai_on";

    static final String KEY_SENT_DAILY = "notify_sent_daily";
    static final String KEY_SENT_BEDTIME = "notify_sent_bedtime";
    static final String KEY_SENT_GUARD = "notify_sent_guard";
    static final String KEY_LAST_DIAG_TIME = "notify_last_diag_time";
    static final String KEY_LAST_DIAG_TEXT = "notify_last_diag_text";

    static final int DEFAULT_DAILY_MIN = 20 * 60;
    static final int DEFAULT_GUARD_MIN = 21 * 60 + 30;
    static final int DEFAULT_BEDTIME_MIN = 22 * 60 + 30;

    static final int[] PRESETS_DAILY = {8 * 60, 12 * 60 + 30, 19 * 60, 20 * 60 + 30};
    static final int[] PRESETS_BEDTIME = {21 * 60 + 30, 22 * 60, 22 * 60 + 30, 23 * 60};
    static final int[] PRESETS_GUARD = {20 * 60 + 30, 21 * 60, 21 * 60 + 30, 22 * 60};

    private static final int ACCENT_COLOR = 0xff0062cc;

    static final class Message {
        final String title;
        final String body;
        final String action;
        final int id;
        final String channel;

        Message(String title, String body, String action, int id, String channel) {
            this.title = title;
            this.body = body;
            this.action = action;
            this.id = id;
            this.channel = channel;
        }
    }

    private Notifier() {}

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("app", Context.MODE_PRIVATE);
    }

    private static int clampMinute(int minuteOfDay) {
        if (minuteOfDay < 0) return 0;
        if (minuteOfDay >= 24 * 60) return 24 * 60 - 1;
        return minuteOfDay;
    }

    static boolean isEnabled(Context c) { return prefs(c).getBoolean(KEY_ENABLED, false); }
    static boolean isDailyOn(Context c) { return prefs(c).getBoolean(KEY_DAILY_ON, true); }
    static int dailyMinutes(Context c) { return clampMinute(prefs(c).getInt(KEY_DAILY_MIN, DEFAULT_DAILY_MIN)); }
    static boolean isBedtimeOn(Context c) { return prefs(c).getBoolean(KEY_BEDTIME_ON, true); }
    static int bedtimeMinutes(Context c) { return clampMinute(prefs(c).getInt(KEY_BEDTIME_MIN, DEFAULT_BEDTIME_MIN)); }
    static boolean isGuardOn(Context c) { return prefs(c).getBoolean(KEY_GUARD_ON, true); }
    static int guardMinutes(Context c) { return clampMinute(prefs(c).getInt(KEY_GUARD_MIN, DEFAULT_GUARD_MIN)); }
    static boolean isAiOn(Context c) { return prefs(c).getBoolean(KEY_AI_ON, true); }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).commit();
        if (!on) {
            cancelNotification(c, ID_DAILY);
            cancelNotification(c, ID_BEDTIME);
            cancelNotification(c, ID_GUARD);
        }
        syncSchedules(c);
    }

    static void setDailyOn(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_DAILY_ON, on).commit();
        if (!on) cancelNotification(c, ID_DAILY);
        syncSchedules(c);
    }

    static void setDailyMinutes(Context c, int minuteOfDay) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor ed = p.edit().putInt(KEY_DAILY_MIN, clampMinute(minuteOfDay));
        if (nextTriggerMillis(minuteOfDay, System.currentTimeMillis(), "") < tomorrowStartMillis(System.currentTimeMillis())) {
            ed.remove(KEY_SENT_DAILY);
        }
        ed.commit();
        syncSchedules(c);
    }

    static void setBedtimeOn(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_BEDTIME_ON, on).commit();
        if (!on) cancelNotification(c, ID_BEDTIME);
        syncSchedules(c);
    }

    static void setBedtimeMinutes(Context c, int minuteOfDay) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor ed = p.edit().putInt(KEY_BEDTIME_MIN, clampMinute(minuteOfDay));
        if (nextTriggerMillis(minuteOfDay, System.currentTimeMillis(), "") < tomorrowStartMillis(System.currentTimeMillis())) {
            ed.remove(KEY_SENT_BEDTIME);
        }
        ed.commit();
        syncSchedules(c);
    }

    static void setGuardOn(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_GUARD_ON, on).commit();
        if (!on) cancelNotification(c, ID_GUARD);
        syncSchedules(c);
    }

    static void setGuardMinutes(Context c, int minuteOfDay) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor ed = p.edit().putInt(KEY_GUARD_MIN, clampMinute(minuteOfDay));
        if (nextTriggerMillis(minuteOfDay, System.currentTimeMillis(), "") < tomorrowStartMillis(System.currentTimeMillis())) {
            ed.remove(KEY_SENT_GUARD);
        }
        ed.commit();
        syncSchedules(c);
    }

    static void setAiOn(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_AI_ON, on).commit();
        if (!on) cancelNotification(c, ID_AI);
    }

    static String formatTime(int minuteOfDay) {
        int m = clampMinute(minuteOfDay);
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    static String periodLabel(int minuteOfDay) {
        int hour = clampMinute(minuteOfDay) / 60;
        if (hour < 6) return "凌晨";
        if (hour < 11) return "上午";
        if (hour < 14) return "中午";
        if (hour < 18) return "下午";
        return "晚上";
    }

    static String summary(Context c) {
        if (!isEnabled(c)) return "已关闭";
        boolean calActive = CalendarSync.isActive(c);
        boolean daily = isDailyOn(c);
        boolean bedtime = isBedtimeOn(c);
        boolean guard = isGuardOn(c);
        boolean ai = isAiOn(c);
        int count = (daily ? 1 : 0) + (bedtime ? 1 : 0) + (guard ? 1 : 0) + (ai ? 1 : 0);
        if (calActive && (daily || bedtime || guard)) {
            int leadMin;
            if (daily) leadMin = dailyMinutes(c);
            else {
                leadMin = Integer.MAX_VALUE;
                if (guard) leadMin = Math.min(leadMin, guardMinutes(c));
                if (bedtime) leadMin = Math.min(leadMin, bedtimeMinutes(c));
            }
            return "日历 · " + formatTime(leadMin) + " · " + count + " 项";
        }
        if (!canPost(c)) return "未授权限";
        if (count == 0) return "已开启 · 0 项";
        if (!daily && !bedtime && !guard) {
            return isChannelEnabled(c, CHANNEL_AI) ? "仅 AI 制题" : "渠道已静音";
        }
        if (!isChannelEnabled(c, CHANNEL_STUDY)) return "渠道已静音";
        int leadMin;
        if (daily) leadMin = dailyMinutes(c);
        else {
            leadMin = Integer.MAX_VALUE;
            if (guard) leadMin = Math.min(leadMin, guardMinutes(c));
            if (bedtime) leadMin = Math.min(leadMin, bedtimeMinutes(c));
        }
        return formatTime(leadMin) + " · " + count + " 项";
    }

    static boolean hasPermission(Context c) {
        if (Build.VERSION.SDK_INT < 33) return true;
        return c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean systemEnabled(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.areNotificationsEnabled();
    }

    static boolean canPost(Context c) {
        return hasPermission(c) && systemEnabled(c);
    }

    static boolean isChannelEnabled(Context c, String channelId) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;
        NotificationChannel ch = nm.getNotificationChannel(channelId);
        return ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    static boolean canPostStudy(Context c) {
        return canPost(c) && isChannelEnabled(c, CHANNEL_STUDY);
    }

    static boolean canScheduleExact(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) c.getApplicationContext().getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    static boolean isBatteryUnrestricted(Context c) {
        PowerManager pm = (PowerManager) c.getApplicationContext().getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    static void openBatterySettings(Context c) {
        Intent intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(intent);
            return;
        } catch (RuntimeException ignored) {}
        openAppDetailsSettings(c);
    }

    static void openAppDetailsSettings(Context c) {
        Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        fallback.setData(android.net.Uri.parse("package:" + c.getPackageName()));
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(fallback); } catch (RuntimeException ignored) {}
    }

    static void openExactAlarmSettings(Context c) {
        if (Build.VERSION.SDK_INT >= 31) {
            Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            intent.setData(android.net.Uri.parse("package:" + c.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(intent);
                return;
            } catch (RuntimeException ignored) {}
        }
        Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        fallback.setData(android.net.Uri.parse("package:" + c.getPackageName()));
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(fallback); } catch (RuntimeException ignored) {}
    }

    static void openSystemSettings(Context c) {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, c.getPackageName());
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(intent);
        } catch (RuntimeException ignored) {
            Intent fallback = new Intent(Settings.ACTION_SETTINGS);
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { c.startActivity(fallback); } catch (RuntimeException alsoIgnored) {}
        }
    }

    static void ensureChannels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel study = new NotificationChannel(CHANNEL_STUDY, "学习提醒", NotificationManager.IMPORTANCE_HIGH);
        study.setDescription("每日复习、睡前巩固与考前/断签提醒");
        study.enableVibration(true);
        study.setShowBadge(true);
        nm.createNotificationChannel(study);

        NotificationChannel ai = new NotificationChannel(CHANNEL_AI, "AI 制题通知", NotificationManager.IMPORTANCE_DEFAULT);
        ai.setDescription("后台等待 AI 生成题库完成或出错时通知");
        ai.setShowBadge(true);
        nm.createNotificationChannel(ai);
    }

    private static long tomorrowStartMillis(long nowMs) {
        ZonedDateTime now = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault());
        return now.toLocalDate().plusDays(1).atStartOfDay(now.getZone()).toInstant().toEpochMilli();
    }

    static long nextTriggerMillis(int minuteOfDay, long nowMs, String lastSentDay) {
        int clamped = clampMinute(minuteOfDay);
        int hour = clamped / 60;
        int min = clamped % 60;
        ZonedDateTime now = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault());
        LocalDate date = now.toLocalDate();
        String today = date.toString();
        ZonedDateTime target = date.atTime(hour, min).atZone(now.getZone());
        if (!target.isAfter(now) || today.equals(lastSentDay)) {
            target = date.plusDays(1).atTime(hour, min).atZone(now.getZone());
        }
        return target.toInstant().toEpochMilli();
    }

    private static PendingIntent alarmIntent(Context c, String alarmAction, int reqCode) {
        Intent i = new Intent(c.getApplicationContext(), ReminderReceiver.class);
        i.setAction(alarmAction);
        return PendingIntent.getBroadcast(
                c.getApplicationContext(),
                reqCode,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void syncSchedules(Context c) {
        syncSchedules(c, null, System.currentTimeMillis());
    }

    private static void syncSchedules(Context c, String justFiredAction, long nowMs) {
        Context app = c.getApplicationContext();
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        SharedPreferences p = prefs(app);
        boolean enabled = p.getBoolean(KEY_ENABLED, false);
        boolean calMode = enabled && CalendarSync.isEnabled(app) && CalendarSync.hasPermission(app);
        if (calMode) {
            cancelStudyAlarms(am, app);
            CalendarSync.syncAsync(app, false);
            return;
        }
        scheduleOne(am, app, enabled && p.getBoolean(KEY_DAILY_ON, true), ALARM_DAILY, ACTION_DAILY, REQ_DAILY,
                clampMinute(p.getInt(KEY_DAILY_MIN, DEFAULT_DAILY_MIN)), p.getString(KEY_SENT_DAILY, ""), nowMs,
                ALARM_DAILY.equals(justFiredAction));
        scheduleOne(am, app, enabled && p.getBoolean(KEY_BEDTIME_ON, true), ALARM_BEDTIME, ACTION_BEDTIME, REQ_BEDTIME,
                clampMinute(p.getInt(KEY_BEDTIME_MIN, DEFAULT_BEDTIME_MIN)), p.getString(KEY_SENT_BEDTIME, ""), nowMs,
                ALARM_BEDTIME.equals(justFiredAction));
        scheduleOne(am, app, enabled && p.getBoolean(KEY_GUARD_ON, true), ALARM_GUARD, ACTION_DAILY, REQ_GUARD,
                clampMinute(p.getInt(KEY_GUARD_MIN, DEFAULT_GUARD_MIN)), p.getString(KEY_SENT_GUARD, ""), nowMs,
                ALARM_GUARD.equals(justFiredAction));
        if (CalendarSync.hasTrackedData(app)) {
            CalendarSync.clearAsync(app);
        }
    }

    static void restoreLocalStudyAlarms(Context c) {
        Context app = c.getApplicationContext();
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        SharedPreferences p = prefs(app);
        boolean enabled = p.getBoolean(KEY_ENABLED, false);
        long nowMs = System.currentTimeMillis();
        scheduleOne(am, app, enabled && p.getBoolean(KEY_DAILY_ON, true), ALARM_DAILY, ACTION_DAILY, REQ_DAILY,
                clampMinute(p.getInt(KEY_DAILY_MIN, DEFAULT_DAILY_MIN)), p.getString(KEY_SENT_DAILY, ""), nowMs, false);
        scheduleOne(am, app, enabled && p.getBoolean(KEY_BEDTIME_ON, true), ALARM_BEDTIME, ACTION_BEDTIME, REQ_BEDTIME,
                clampMinute(p.getInt(KEY_BEDTIME_MIN, DEFAULT_BEDTIME_MIN)), p.getString(KEY_SENT_BEDTIME, ""), nowMs, false);
        scheduleOne(am, app, enabled && p.getBoolean(KEY_GUARD_ON, true), ALARM_GUARD, ACTION_DAILY, REQ_GUARD,
                clampMinute(p.getInt(KEY_GUARD_MIN, DEFAULT_GUARD_MIN)), p.getString(KEY_SENT_GUARD, ""), nowMs, false);
    }

    private static void cancelStudyAlarms(AlarmManager am, Context app) {
        am.cancel(alarmIntent(app, ALARM_DAILY, REQ_DAILY));
        am.cancel(alarmIntent(app, ALARM_BEDTIME, REQ_BEDTIME));
        am.cancel(alarmIntent(app, ALARM_GUARD, REQ_GUARD));
    }

    private static void setAlarm(AlarmManager am, Context app, long triggerAtMs, PendingIntent pi,
                                 String noticeAction, int reqCode) {
        if (canScheduleExact(app)) {
            Intent show = new Intent(app, MainActivity.class);
            show.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            show.putExtra(EXTRA_ACTION, noticeAction);
            PendingIntent showIntent = PendingIntent.getActivity(
                    app,
                    reqCode + 100,
                    show,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            try {
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(triggerAtMs, showIntent), pi);
                return;
            } catch (RuntimeException ignored) {}
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi);
                return;
            } catch (SecurityException ignored) {}
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi);
    }

    private static void scheduleOne(AlarmManager am, Context app, boolean active,
                                    String action, String noticeAction, int reqCode, int minuteOfDay, String lastSent,
                                    long nowMs, boolean justFired) {
        PendingIntent pi = alarmIntent(app, action, reqCode);
        am.cancel(pi);
        if (!active) return;
        long trigger = nextTriggerMillis(minuteOfDay, nowMs, lastSent);
        if (justFired && trigger - nowMs <= 120_000L) {
            trigger = nextTriggerMillis(minuteOfDay, nowMs + 120_000L, lastSent);
        }
        setAlarm(am, app, trigger, pi, noticeAction, reqCode);
    }

    static boolean postTestNow(Context c) {
        Context app = c.getApplicationContext();
        ensureChannels(app);
        if (!canPostStudy(app)) {
            recordDiag(app, "测试失败：系统通知或「学习提醒」渠道未开启", true);
            return false;
        }
        post(app, new Message(
                "知返通知测试",
                "看到这条消息说明系统通知权限与渠道工作正常。",
                ACTION_DAILY, ID_TEST, CHANNEL_STUDY));
        recordDiag(app, "已发送即时测试通知", true);
        return true;
    }

    static long scheduleTestAlarm(Context c, int delaySeconds) {
        Context app = c.getApplicationContext();
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return 0L;
        ensureChannels(app);
        int clampedSec = Math.max(3, Math.min(300, delaySeconds));
        long trigger = System.currentTimeMillis() + clampedSec * 1000L;
        PendingIntent pi = alarmIntent(app, ALARM_TEST, REQ_TEST);
        am.cancel(pi);
        setAlarm(am, app, trigger, pi, ACTION_DAILY, REQ_TEST);
        recordDiag(app, "已预约 " + clampedSec + " 秒后定时测试（"
                + (canScheduleExact(app) ? "强力准点闹钟" : "省电模糊定时（可能延迟）") + "）", true);
        return trigger;
    }

    static void recordDiag(Context app, String text, boolean sync) {
        SharedPreferences.Editor ed = prefs(app).edit()
                .putLong(KEY_LAST_DIAG_TIME, System.currentTimeMillis())
                .putString(KEY_LAST_DIAG_TEXT, text == null ? "" : text);
        if (sync) ed.commit();
        else ed.apply();
    }

    static String nextScheduleSummary(Context c) {
        if (!isEnabled(c)) return "提醒总开关已关闭";
        boolean calActive = CalendarSync.isActive(c);
        if (!calActive) {
            if (!canPost(c)) return "系统通知权限未开启，提醒无法显示";
            if (!isChannelEnabled(c, CHANNEL_STUDY)) return "「学习提醒」渠道被静音/关闭，提醒无法弹出";
        }
        String mode;
        if (calActive) {
            mode = "系统日历免后台";
        } else {
            mode = canScheduleExact(c) ? "强力准点" : "省电模糊定时（可能延迟 10–60 分钟）";
            if (!isBatteryUnrestricted(c)) mode += " · 电池受限";
        }
        long now = System.currentTimeMillis();
        long best = Long.MAX_VALUE;
        String label = "";
        SharedPreferences p = prefs(c);
        if (isDailyOn(c)) {
            long t = nextTriggerMillis(dailyMinutes(c), now, p.getString(KEY_SENT_DAILY, ""));
            if (t < best) { best = t; label = "每日复习"; }
        }
        if (isGuardOn(c)) {
            long t = nextTriggerMillis(guardMinutes(c), now, p.getString(KEY_SENT_GUARD, ""));
            if (t < best) { best = t; label = "考前与断签保护"; }
        }
        if (isBedtimeOn(c)) {
            long t = nextTriggerMillis(bedtimeMinutes(c), now, p.getString(KEY_SENT_BEDTIME, ""));
            if (t < best) { best = t; label = "睡前巩固"; }
        }
        if (best == Long.MAX_VALUE) return "当前未开启任何定时项 · " + mode;
        String when = new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new java.util.Date(best));
        return "下次提醒：" + when + "（" + label + "）· " + mode;
    }

    static String lastDiagSummary(Context c) {
        SharedPreferences p = prefs(c);
        long ts = p.getLong(KEY_LAST_DIAG_TIME, 0L);
        String text = p.getString(KEY_LAST_DIAG_TEXT, "").trim();
        if (ts <= 0L || text.isEmpty()) return "最近动态：暂无触发记录";
        String time = new java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new java.util.Date(ts));
        return "最近动态：" + time + " · " + text;
    }

    static void cancelNotification(Context c, int id) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(id);
    }

    static void cancelStudyReminders(Context c) {
        cancelNotification(c, ID_DAILY);
        cancelNotification(c, ID_GUARD);
    }

    static void cancelBedtimeReminder(Context c) {
        cancelNotification(c, ID_BEDTIME);
    }

    private static Map<String, JSONObject> buildLookup(JSONObject bank) {
        Map<String, JSONObject> map = new HashMap<>();
        for (String key : new String[]{"cards", "quiz"}) {
            JSONArray arr = bank.optJSONArray(key);
            if (arr == null) continue;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject q = arr.optJSONObject(i);
                if (q != null) map.put(q.optString("id"), q);
            }
        }
        return map;
    }

    static String courseLearnMode(SharedPreferences coursePrefs) {
        if (coursePrefs == null) return Planner.LEARN_FULL;
        String mode = coursePrefs.getString("learnMode", null);
        if (mode != null) return Planner.normalizeLearnMode(mode);
        return coursePrefs.getBoolean("learnKeyOnly", false) ? Planner.LEARN_KEY : Planner.LEARN_FULL;
    }

    static boolean courseLearnVariants(SharedPreferences coursePrefs, String mode) {
        return coursePrefs != null
                && Planner.LEARN_FULL.equals(Planner.normalizeLearnMode(mode))
                && coursePrefs.getBoolean("learnIncludeVariants", false);
    }

    static Message evaluateDaily(JSONObject bank, JSONObject state, long nowMs) {
        return evaluateDaily(bank, state, nowMs, Planner.LEARN_FULL, true);
    }

    static Message evaluateDaily(JSONObject bank, JSONObject state, long nowMs,
                                 String learnMode, boolean includeVariants) {
        if (bank == null || state == null) return null;
        String today = Planner.day(nowMs);
        JSONObject completedDays = MainActivity.obj(state, "completedDays");
        if (completedDays.has(today)) return null;

        JSONObject plan = state.optJSONObject("today");
        if (plan == null || !today.equals(plan.optString("date")) || plan.optInt("v") < 2) {
            plan = Planner.build(bank, state, nowMs, new JSONArray());
        }
        JSONArray items = MainActivity.arr(plan, "items");
        if (items.length() == 0) {
            JSONObject learnProg = Planner.learnProgress(bank, MainActivity.obj(state, "records"), learnMode, includeVariants);
            if (learnProg.optInt("unlearned", 0) > 0) {
                String course = bank.optString("title", "当前课程");
                JSONObject stage = Planner.stage(bank, state.optJSONObject("profile"), today);
                String goal = stage.optString("goal");
                boolean isExam = "exam".equals(goal);
                boolean isApply = "apply".equals(goal);
                int daysLeft = isExam ? stage.optInt("left", -1) : -1;
                String title = (isExam && daysLeft == 0) ? "今天考试 · 还有新考点未学"
                        : (isExam && daysLeft > 0) ? "距考试还有 " + daysLeft + " 天 · 今日学习"
                        : isApply ? "今日实战 · " + course
                        : "今日学习 · " + course;
                String body = isApply
                        ? "今日暂无到期复习，按章学完 1 批新考点即可开始实战刷题。"
                        : "今日暂无到期复习，按章学完 1 批新考点即可保持节奏。";
                return new Message(title, body, ACTION_DAILY, ID_DAILY, CHANNEL_STUDY);
            }
            return null;
        }

        Map<String, JSONObject> lookup = buildLookup(bank);
        JSONObject answers = MainActivity.obj(MainActivity.obj(state, "days"), today);
        int left = 0;
        int sec = 0;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id");
            if (!lookup.containsKey(id)) continue;
            if (!answers.has(id)) {
                left++;
                sec += item.optInt("sec", Planner.cost(lookup.get(id)));
            }
        }

        int pending = 0;
        JSONObject timing = state.optJSONObject("timing");
        if (today.equals(state.optString("date"))) {
            JSONObject draft = state.optJSONObject("dailyDraft");
            if (draft != null) {
                if (draft.optBoolean("extraPractice") && left == 0) return null;
                JSONArray queue = MainActivity.arr(draft, "queue");
                int draftSec = 0;
                for (int i = 0; i < queue.length(); i++) {
                    JSONObject turn = queue.optJSONObject(i);
                    if (turn == null || turn.optInt("grade", -1) >= 0) continue;
                    pending++;
                    JSONObject data = lookup.get(turn.optString("id"));
                    if (data != null) draftSec += Planner.cost(data, timing, true);
                }
                if (pending > 0) sec = draftSec;
            }
        }

        int remaining = Math.max(left, pending);
        if (remaining <= 0) return null;

        int mins = Math.max(1, Math.round(sec / 60f));
        String course = bank.optString("title", "当前课程");
        JSONObject stage = Planner.stage(bank, state.optJSONObject("profile"), today);
        String goal = stage.optString("goal");
        boolean isExam = "exam".equals(goal);
        boolean isApply = "apply".equals(goal);
        int daysLeft = isExam ? stage.optInt("left", -1) : -1;

        String title;
        if (isExam && daysLeft == 0) {
            title = "今天考试 · 还有 " + remaining + " 题待练";
        } else if (isExam && daysLeft > 0) {
            title = "距考试还有 " + daysLeft + " 天 · 今日复习";
        } else if (isApply) {
            title = "今日实战 · " + course;
        } else {
            title = "今日复习 · " + course;
        }
        String body = isApply
                ? "还剩 " + remaining + " 道实战题（约 " + mins + " 分钟），点此直接开刷。"
                : "还剩 " + remaining + " 次练习（约 " + mins + " 分钟），点此直接继续。";
        return new Message(title, body, ACTION_DAILY, ID_DAILY, CHANNEL_STUDY);
    }

    static Message evaluateBedtime(JSONObject bank, JSONObject state, long nowMs) {
        if (bank == null || state == null) return null;
        List<String> ids = Planner.bedtime(bank, state, nowMs);
        if (ids.isEmpty()) return null;

        String today = Planner.day(nowMs);
        JSONObject answers = MainActivity.obj(MainActivity.obj(state, "days"), today);
        int todayWeak = 0;
        for (String id : ids) {
            if (answers.has(id) && answers.optInt(id, 2) < 2) todayWeak++;
        }
        String title = "睡前 5 分钟巩固 · " + ids.size() + " 题";
        String body = todayWeak > 0
                ? "含 " + todayWeak + " 道今日薄弱题与明日易忘题，睡前过一遍更牢靠。"
                : "明日有 " + ids.size() + " 道最易忘考点，睡前花 5 分钟提前巩固。";
        return new Message(title, body, ACTION_BEDTIME, ID_BEDTIME, CHANNEL_STUDY);
    }

    static Message evaluateGuard(JSONObject bank, JSONObject state, long nowMs) {
        if (bank == null || state == null) return null;
        String today = Planner.day(nowMs);
        JSONObject days = MainActivity.obj(state, "days");
        JSONObject todayAnswers = MainActivity.obj(days, today);
        boolean completed = MainActivity.obj(state, "completedDays").has(today);
        int streak = Planner.streak(days, nowMs);
        boolean streakAtRisk = todayAnswers.length() == 0 && streak >= 1;

        JSONObject stage = Planner.stage(bank, state.optJSONObject("profile"), today);
        String goal = stage.optString("goal");
        boolean isExam = "exam".equals(goal);
        boolean isApply = "apply".equals(goal);
        int daysLeft = isExam ? stage.optInt("left", -1) : -1;

        JSONObject profile = Planner.config(bank, state.optJSONObject("profile"));
        Map<String, JSONObject> scopedPool = Planner.pool(bank, profile);
        JSONObject records = MainActivity.obj(state, "records");
        int overdueCount = 0;
        int weakCount = 0;
        Iterator<String> keys = records.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            if (!scopedPool.containsKey(id)) continue;
            JSONObject r = records.optJSONObject(id);
            if (r == null) continue;
            if (r.optLong("due", Long.MAX_VALUE) <= nowMs) overdueCount++;
            if (r.optInt("rating", 2) < 2) weakCount++;
        }

        if (isExam && daysLeft >= 0 && daysLeft <= 14 && !completed) {
            String title = daysLeft == 0 ? "今天考试 · 别忘了最后过一遍" : "考前冲刺 · 还有 " + daysLeft + " 天";
            String body = streakAtRisk
                    ? "今天还没开始练习，连续 " + streak + " 天记录即将中断，点此立即复习。"
                    : "今日计划尚未完成，趁现在把关键考点再巩固一轮。";
            return new Message(title, body, ACTION_DAILY, ID_GUARD, CHANNEL_STUDY);
        }
        if (streakAtRisk) {
            return new Message(
                    "别让连续 " + streak + " 天中断",
                    "今天还没作答，花几分钟完成几道复习即可保住连续记录。",
                    ACTION_DAILY, ID_GUARD, CHANNEL_STUDY);
        }
        if (isApply && todayAnswers.length() == 0 && weakCount >= 5) {
            return new Message(
                    "还有 " + weakCount + " 道错题待清零",
                    "今天还没开刷，集中攻克薄弱实战题能快速提分。",
                    ACTION_DAILY, ID_GUARD, CHANNEL_STUDY);
        }
        if (!isExam && todayAnswers.length() == 0 && overdueCount >= 10) {
            return new Message(
                    isApply ? "有 " + overdueCount + " 道实战题已到期" : "有 " + overdueCount + " 道题已到期",
                    "今天还没开始复习，及时清理到期题能减少后续堆积。",
                    ACTION_DAILY, ID_GUARD, CHANNEL_STUDY);
        }
        return null;
    }

    static void handleAlarm(Context c, String alarmAction) {
        Context app = c.getApplicationContext();
        SharedPreferences p = prefs(app);
        if (ALARM_TEST.equals(alarmAction)) {
            try {
                ensureChannels(app);
                if (!canPostStudy(app)) {
                    recordDiag(app, "定时测试到达，但系统通知或渠道未开启", true);
                    return;
                }
                post(app, new Message(
                        "定时提醒自测成功",
                        "闹钟广播已准点到达知返，可正常接收复习提醒。",
                        ACTION_DAILY, ID_TEST, CHANNEL_STUDY));
                recordDiag(app, "定时测试已准点送达", true);
            } catch (Exception | OutOfMemoryError ex) {
                recordDiag(app, "定时测试异常：" + ex.getClass().getSimpleName(), true);
            }
            return;
        }
        long nowMs = System.currentTimeMillis();
        try {
            ensureChannels(app);
            if (!p.getBoolean(KEY_ENABLED, false)) {
                recordDiag(app, "收到闹钟但总开关已关闭", true);
                return;
            }
            String sentKey;
            String label;
            boolean subOn;
            if (ALARM_DAILY.equals(alarmAction)) {
                subOn = p.getBoolean(KEY_DAILY_ON, true);
                sentKey = KEY_SENT_DAILY;
                label = "每日复习";
            } else if (ALARM_BEDTIME.equals(alarmAction)) {
                subOn = p.getBoolean(KEY_BEDTIME_ON, true);
                sentKey = KEY_SENT_BEDTIME;
                label = "睡前巩固";
            } else if (ALARM_GUARD.equals(alarmAction)) {
                subOn = p.getBoolean(KEY_GUARD_ON, true);
                sentKey = KEY_SENT_GUARD;
                label = "考前与断签保护";
            } else {
                return;
            }
            if (!subOn) {
                recordDiag(app, label + "已关闭，跳过", true);
                return;
            }
            if (!canPostStudy(app)) {
                recordDiag(app, label + "跳过：系统通知或渠道未开启", true);
                return;
            }

            String today = Planner.day(nowMs);
            if (today.equals(p.getString(sentKey, ""))) {
                recordDiag(app, label + "今日已发送，跳过", true);
                return;
            }

            JSONObject bank = loadSelectedBank(app, p.getString("selected", ""));
            if (bank == null) {
                recordDiag(app, label + "跳过：未读取到题库元数据", true);
                return;
            }
            String courseId = bank.optString("id");
            if (courseId.isEmpty()) {
                recordDiag(app, label + "跳过：题库 ID 为空", true);
                return;
            }
            JSONObject state = loadCourseState(app, courseId);
            SharedPreferences coursePrefs = app.getSharedPreferences("course-" + courseId, Context.MODE_PRIVATE);
            String learnMode = courseLearnMode(coursePrefs);
            boolean learnVariants = courseLearnVariants(coursePrefs, learnMode);

            Message msg;
            if (ALARM_DAILY.equals(alarmAction)) msg = evaluateDaily(bank, state, nowMs, learnMode, learnVariants);
            else if (ALARM_BEDTIME.equals(alarmAction)) msg = evaluateBedtime(bank, state, nowMs);
            else msg = evaluateGuard(bank, state, nowMs);

            if (msg != null) {
                p.edit().putString(sentKey, today).commit();
                post(app, msg);
                recordDiag(app, label + "已发送：" + msg.title, true);
            } else if (ALARM_DAILY.equals(alarmAction) && MainActivity.obj(state, "completedDays").has(today)) {
                recordDiag(app, label + "跳过：今日计划已完成", true);
            } else {
                recordDiag(app, label + "按规则跳过（当前无需提醒）", true);
            }
        } catch (Exception | OutOfMemoryError ex) {
            recordDiag(app, "提醒执行异常：" + ex.getClass().getSimpleName(), true);
        } finally {
            syncSchedules(app, alarmAction, nowMs);
        }
    }

    static JSONObject loadSelectedBank(Context app, String selectedId) {
        SharedPreferences appPrefs = prefs(app);
        if (selectedId != null && !selectedId.isEmpty()
                && FilesHub.isValidCourseId(selectedId) && appPrefs.contains("course." + selectedId)) {
            JSONObject local = readLocalBank(app, selectedId);
            if (local != null) return local;
        }
        JSONObject builtin = loadBuiltinBank(app);
        String bundledId = builtin == null ? "" : builtin.optString("id");
        if (selectedId == null || selectedId.isEmpty() || selectedId.equals(bundledId)) {
            if (FilesHub.isBuiltinHidden(appPrefs)) {
                String alt = FilesHub.pickFallbackCourse(appPrefs, bundledId, bundledId);
                if (!alt.isEmpty() && !alt.equals(bundledId)) {
                    JSONObject altBank = readLocalBank(app, alt);
                    if (altBank != null) return altBank;
                }
            }
            return builtin;
        }
        String fallback = FilesHub.pickFallbackCourse(appPrefs, bundledId, selectedId);
        if (!fallback.isEmpty() && !fallback.equals(bundledId)) {
            JSONObject alt = readLocalBank(app, fallback);
            if (alt != null) return alt;
        }
        return builtin;
    }

    private static JSONObject readLocalBank(Context app, String courseId) {
        try {
            return FilesHub.readLocalBank(app, courseId, false);
        } catch (Exception | OutOfMemoryError ignored) {
            return null;
        }
    }

    private static JSONObject loadBuiltinBank(Context app) {
        try (InputStream in = app.getAssets().open("course.json")) {
            byte[] raw = FilesHub.read(in, 48);
            return new JSONObject(new String(raw, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return null;
        }
    }

    static JSONObject loadCourseState(Context app, String courseId) {
        SharedPreferences coursePrefs = app.getSharedPreferences("course-" + courseId, Context.MODE_PRIVATE);
        try {
            return new JSONObject(coursePrefs.getString("state", "{}"));
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    static void postAiResult(Context c, String title, String body) {
        Context app = c.getApplicationContext();
        if (!isEnabled(app) || !isAiOn(app) || !canPost(app)) return;
        post(app, new Message(title, body, ACTION_AI, ID_AI, CHANNEL_AI));
    }

    static void post(Context c, Message msg) {
        if (msg == null || !canPost(c)) return;
        ensureChannels(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        int icon = c.getResources().getIdentifier("ic_notify", "drawable", c.getPackageName());
        if (icon == 0) icon = c.getApplicationInfo().icon;

        Intent open = new Intent(c.getApplicationContext(), MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        open.putExtra(EXTRA_ACTION, msg.action);
        PendingIntent contentIntent = PendingIntent.getActivity(
                c.getApplicationContext(),
                msg.id,
                open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new Notification.Builder(c, msg.channel)
                .setSmallIcon(icon)
                .setColor(ACCENT_COLOR)
                .setContentTitle(msg.title)
                .setContentText(msg.body)
                .setStyle(new Notification.BigTextStyle().bigText(msg.body))
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis())
                .setCategory(Notification.CATEGORY_REMINDER)
                .build();
        nm.notify(msg.id, notification);
    }

    static String extractAction(Intent intent) {
        if (intent == null) return null;
        String action = intent.getStringExtra(EXTRA_ACTION);
        if (ACTION_DAILY.equals(action) || ACTION_BEDTIME.equals(action) || ACTION_AI.equals(action)) {
            return action;
        }
        android.net.Uri data = intent.getData();
        if (data != null && "zhifan".equalsIgnoreCase(data.getScheme()) && "notice".equalsIgnoreCase(data.getHost())) {
            String path = data.getPath();
            if (path != null) {
                while (path.startsWith("/")) path = path.substring(1);
                if (ACTION_DAILY.equals(path) || ACTION_BEDTIME.equals(path) || ACTION_AI.equals(path)) {
                    return path;
                }
            }
        }
        return null;
    }
}
