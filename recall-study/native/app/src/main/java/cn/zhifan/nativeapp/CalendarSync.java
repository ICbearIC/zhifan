package cn.zhifan.nativeapp;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pure-Java event planner plus Android CalendarContract sync engine for background-free reminders. */
final class CalendarSync {
    static final String KEY_CAL_ENABLED = "notify_cal_enabled";
    static final String KEY_CAL_EVENT_IDS = "notify_cal_event_ids";
    static final String KEY_CAL_LAST_SIG = "notify_cal_last_sig";
    static final String KEY_CAL_LAST_COUNT = "notify_cal_last_count";
    static final String KEY_CAL_LAST_NAME = "notify_cal_last_name";
    static final String KEY_CAL_LAST_NEXT = "notify_cal_last_next";
    static final String KEY_CAL_LAST_ERROR = "notify_cal_last_error";
    static final String KEY_CAL_LAST_SYNC = "notify_cal_last_sync";

    static final String EVENT_MARKER = "[知返自动同步]";
    static final String TEST_MARKER = "[知返日历测试]";
    static final int HORIZON_DAYS = 3;
    static final long EVENT_DURATION_MS = 15L * 60_000L;

    private static final String LOCAL_ACCOUNT_NAME = "zhifan_local";
    private static final String LOCAL_CAL_DISPLAY = "知返复习";
    private static final int LOCAL_CAL_COLOR = 0xFF0062CC;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    static final class EventSpec {
        final long startMs;
        final long endMs;
        final String title;
        final String description;
        final String action;
        final String tag;

        EventSpec(long startMs, long endMs, String title, String description, String action, String tag) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.title = title;
            this.description = description;
            this.action = action;
            this.tag = tag;
        }
    }

    static final class TargetCalendar {
        final long id;
        final String displayName;

        TargetCalendar(long id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }
    }

    private CalendarSync() {}

    static List<EventSpec> planEvents(JSONObject bank, JSONObject state, long nowMs,
                                      boolean dailyOn, int dailyMin,
                                      boolean bedtimeOn, int bedtimeMin,
                                      boolean guardOn, int guardMin,
                                      String learnMode, boolean learnVariants) {
        if (bank == null || state == null) return Collections.emptyList();
        ZoneId zone = ZoneId.systemDefault();
        LocalDate baseDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
        List<EventSpec> out = new ArrayList<>();
        for (int dayOffset = 0; dayOffset < HORIZON_DAYS; dayOffset++) {
            LocalDate d = baseDate.plusDays(dayOffset);
            if (dailyOn) {
                addSlot(out, bank, state, nowMs, d, zone, dailyMin, "daily", learnMode, learnVariants);
            }
            if (bedtimeOn) {
                addSlot(out, bank, state, nowMs, d, zone, bedtimeMin, "bedtime", learnMode, learnVariants);
            }
            if (guardOn) {
                addSlot(out, bank, state, nowMs, d, zone, guardMin, "guard", learnMode, learnVariants);
            }
        }
        Collections.sort(out, new Comparator<EventSpec>() {
            @Override
            public int compare(EventSpec a, EventSpec b) {
                int cmp = Long.compare(a.startMs, b.startMs);
                return cmp != 0 ? cmp : a.tag.compareTo(b.tag);
            }
        });
        return out;
    }

    private static void addSlot(List<EventSpec> out, JSONObject bank, JSONObject state, long nowMs,
                                LocalDate date, ZoneId zone, int minuteOfDay, String tag,
                                String learnMode, boolean learnVariants) {
        int clamped = Math.max(0, Math.min(24 * 60 - 1, minuteOfDay));
        long triggerMs = date.atTime(clamped / 60, clamped % 60).atZone(zone).toInstant().toEpochMilli();
        if (triggerMs <= nowMs) return;

        Notifier.Message msg;
        if ("daily".equals(tag)) {
            msg = Notifier.evaluateDaily(bank, state, triggerMs, learnMode, learnVariants);
        } else if ("bedtime".equals(tag)) {
            msg = Notifier.evaluateBedtime(bank, state, triggerMs);
        } else {
            msg = Notifier.evaluateGuard(bank, state, triggerMs);
        }
        if (msg == null) return;

        String title = msg.title.startsWith("知返") ? msg.title : ("知返 · " + msg.title);
        String desc = msg.body + "\n\n打开知返：zhifan://notice/" + msg.action + "\n" + EVENT_MARKER;
        out.add(new EventSpec(triggerMs, triggerMs + EVENT_DURATION_MS, title, desc, msg.action, tag));
    }

    static String buildSignature(long calendarId, List<EventSpec> events) {
        StringBuilder sb = new StringBuilder();
        sb.append(calendarId).append('|');
        if (events != null) {
            for (EventSpec e : events) {
                sb.append(e.startMs).append(':')
                        .append(e.tag).append(':')
                        .append(e.title.length()).append(':')
                        .append(e.title).append(':')
                        .append(e.description.length()).append(':')
                        .append(e.description).append(';');
            }
        }
        return sb.toString();
    }

    static long nextTestTriggerMillis(long nowMs) {
        return ((nowMs / 60_000L) + 2L) * 60_000L;
    }

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean isEnabled(Context c) {
        return Notifier.prefs(c).getBoolean(KEY_CAL_ENABLED, false);
    }

    static boolean isActive(Context c) {
        if (!Notifier.isEnabled(c) || !isEnabled(c) || !hasPermission(c)) return false;
        return Notifier.prefs(c).getString(KEY_CAL_LAST_ERROR, "").trim().isEmpty();
    }

    static boolean hasTrackedData(Context c) {
        SharedPreferences p = Notifier.prefs(c);
        return !p.getString(KEY_CAL_EVENT_IDS, "").trim().isEmpty()
                || !p.getString(KEY_CAL_LAST_SIG, "").trim().isEmpty()
                || p.getInt(KEY_CAL_LAST_COUNT, 0) > 0;
    }

    static void setEnabled(Context c, boolean on) {
        Notifier.prefs(c).edit()
                .putBoolean(KEY_CAL_ENABLED, on)
                .remove(KEY_CAL_LAST_ERROR)
                .remove(KEY_CAL_LAST_SIG)
                .commit();
        Notifier.syncSchedules(c);
    }

    static String statusSummary(Context c) {
        if (!isEnabled(c)) return "未开启 · 建议开启以绕过国产系统自启动限制";
        if (!hasPermission(c)) return "未授予日历权限，暂无法同步日程";
        if (!Notifier.isEnabled(c)) return "已开启日历模式（需同时打开上方「开启消息通知」）";
        SharedPreferences p = Notifier.prefs(c);
        String err = p.getString(KEY_CAL_LAST_ERROR, "").trim();
        if (!err.isEmpty()) return "同步异常：" + err + "（已回退到本地闹钟）";
        int count = p.getInt(KEY_CAL_LAST_COUNT, 0);
        String calName = p.getString(KEY_CAL_LAST_NAME, "").trim();
        long nextMs = p.getLong(KEY_CAL_LAST_NEXT, 0L);
        if (count <= 0) {
            return calName.isEmpty() ? "当前未来 3 天暂无待同步日程" : "已连接「" + calName + "」· 暂无待提醒日程";
        }
        String nextStr = "";
        if (nextMs > 0L) {
            nextStr = " · 下次 " + new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(nextMs));
        }
        String where = calName.isEmpty() ? "系统日历" : calName;
        return "已同步 " + count + " 条日程（" + where + "）" + nextStr;
    }

    static long lastNextMillis(Context c) {
        return Notifier.prefs(c).getLong(KEY_CAL_LAST_NEXT, 0L);
    }

    static void syncAsync(Context c, boolean force) {
        syncAsync(c, force, null);
    }

    static void syncAsync(Context c, boolean force, Runnable onDone) {
        final Context app = c.getApplicationContext();
        EXECUTOR.execute(() -> {
            try {
                syncNow(app, force);
            } finally {
                if (onDone != null) onDone.run();
            }
        });
    }

    static void clearAsync(Context c) {
        clearAsync(c, null);
    }

    static void clearAsync(Context c, Runnable onDone) {
        final Context app = c.getApplicationContext();
        EXECUTOR.execute(() -> {
            try {
                clearNow(app);
            } finally {
                if (onDone != null) onDone.run();
            }
        });
    }

    static boolean syncNow(Context c, boolean force) {
        Context app = c.getApplicationContext();
        SharedPreferences p = Notifier.prefs(app);
        if (!Notifier.isEnabled(app) || !isEnabled(app) || !hasPermission(app)) {
            clearNow(app);
            return false;
        }
        long nowMs = System.currentTimeMillis();
        try {
            TargetCalendar cal = resolveTargetCalendar(app);
            if (cal == null) {
                p.edit().putString(KEY_CAL_LAST_ERROR, "未找到可写入的系统日历").commit();
                Notifier.recordDiag(app, "日历同步失败：未找到可写入的系统日历", true);
                Notifier.restoreLocalStudyAlarms(app);
                return false;
            }
            JSONObject bank = Notifier.loadSelectedBank(app, p.getString("selected", ""));
            List<EventSpec> events;
            if (bank == null || bank.optString("id").isEmpty()) {
                events = Collections.emptyList();
            } else {
                String courseId = bank.optString("id");
                JSONObject state = Notifier.loadCourseState(app, courseId);
                SharedPreferences coursePrefs = app.getSharedPreferences("course-" + courseId, Context.MODE_PRIVATE);
                String learnMode = Notifier.courseLearnMode(coursePrefs);
                boolean learnVariants = Notifier.courseLearnVariants(coursePrefs, learnMode);
                events = planEvents(
                        bank, state, nowMs,
                        Notifier.isDailyOn(app), Notifier.dailyMinutes(app),
                        Notifier.isBedtimeOn(app), Notifier.bedtimeMinutes(app),
                        Notifier.isGuardOn(app), Notifier.guardMinutes(app),
                        learnMode, learnVariants);
            }

            String sig = buildSignature(cal.id, events);
            if (!force && sig.equals(p.getString(KEY_CAL_LAST_SIG, "")) && hasTrackedEvents(app, p)) {
                deleteExpiredTestEvents(app.getContentResolver(), nowMs);
                if (!p.getString(KEY_CAL_LAST_ERROR, "").isEmpty()) {
                    p.edit().putString(KEY_CAL_LAST_ERROR, "").commit();
                }
                return true;
            }

            ContentResolver cr = app.getContentResolver();
            deleteAutoEvents(cr, p.getString(KEY_CAL_EVENT_IDS, ""));
            deleteExpiredTestEvents(cr, nowMs);

            String tz = TimeZone.getDefault().getID();
            StringBuilder ids = new StringBuilder();
            long earliest = Long.MAX_VALUE;
            int inserted = 0;
            for (EventSpec spec : events) {
                long eventId = insertEventWithReminder(cr, cal.id, spec.title, spec.description,
                        spec.startMs, spec.endMs, tz);
                if (eventId > 0L) {
                    if (ids.length() > 0) ids.append(',');
                    ids.append(eventId);
                    inserted++;
                    if (spec.startMs < earliest) earliest = spec.startMs;
                }
            }

            p.edit()
                    .putString(KEY_CAL_EVENT_IDS, ids.toString())
                    .putString(KEY_CAL_LAST_SIG, sig)
                    .putInt(KEY_CAL_LAST_COUNT, inserted)
                    .putString(KEY_CAL_LAST_NAME, cal.displayName)
                    .putLong(KEY_CAL_LAST_NEXT, earliest == Long.MAX_VALUE ? 0L : earliest)
                    .putString(KEY_CAL_LAST_ERROR, "")
                    .putLong(KEY_CAL_LAST_SYNC, nowMs)
                    .commit();
            Notifier.recordDiag(app, "已同步 " + inserted + " 条日程到「" + cal.displayName + "」", true);
            return true;
        } catch (SecurityException ex) {
            p.edit().putString(KEY_CAL_LAST_ERROR, "系统拒绝访问日历权限").commit();
            Notifier.recordDiag(app, "日历同步失败：权限被拒绝", true);
            Notifier.restoreLocalStudyAlarms(app);
            return false;
        } catch (Exception ex) {
            String msg = ex.getMessage();
            String brief = (msg == null || msg.trim().isEmpty()) ? ex.getClass().getSimpleName() : msg.trim();
            if (brief.length() > 40) brief = brief.substring(0, 40);
            p.edit().putString(KEY_CAL_LAST_ERROR, brief).commit();
            Notifier.recordDiag(app, "日历同步异常：" + ex.getClass().getSimpleName(), true);
            Notifier.restoreLocalStudyAlarms(app);
            return false;
        }
    }

    static void clearNow(Context c) {
        Context app = c.getApplicationContext();
        SharedPreferences p = Notifier.prefs(app);
        if (hasPermission(app)) {
            try {
                ContentResolver cr = app.getContentResolver();
                deleteAutoEvents(cr, p.getString(KEY_CAL_EVENT_IDS, ""));
                deleteByMarker(cr, TEST_MARKER, 0L);
            } catch (Exception ignored) {}
        }
        p.edit()
                .remove(KEY_CAL_EVENT_IDS)
                .remove(KEY_CAL_LAST_SIG)
                .remove(KEY_CAL_LAST_COUNT)
                .remove(KEY_CAL_LAST_NEXT)
                .commit();
    }

    static long scheduleTestEventNow(Context c) {
        Context app = c.getApplicationContext();
        if (!hasPermission(app)) {
            Notifier.recordDiag(app, "日历测试失败：未授予日历权限", true);
            return 0L;
        }
        try {
            TargetCalendar cal = resolveTargetCalendar(app);
            if (cal == null) {
                Notifier.recordDiag(app, "日历测试失败：未找到可写入的系统日历", true);
                return 0L;
            }
            ContentResolver cr = app.getContentResolver();
            deleteByMarker(cr, TEST_MARKER, 0L);
            long startMs = nextTestTriggerMillis(System.currentTimeMillis());
            long endMs = startMs + 5L * 60_000L;
            String desc = "看到这条提醒说明系统日历通道已打通，无需开启后台高耗电也能准点送达。\n\n"
                    + "打开知返：zhifan://notice/daily\n" + TEST_MARKER;
            long eventId = insertEventWithReminder(
                    cr, cal.id, "知返 · 日历提醒测试", desc,
                    startMs, endMs, TimeZone.getDefault().getID());
            if (eventId <= 0L) {
                Notifier.recordDiag(app, "日历测试失败：系统未接受写入", true);
                return 0L;
            }
            String when = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(startMs));
            Notifier.recordDiag(app, "已写入系统日历测试（" + when + " 提醒 · " + cal.displayName + "）", true);
            return startMs;
        } catch (Exception ex) {
            Notifier.recordDiag(app, "日历测试异常：" + ex.getClass().getSimpleName(), true);
            return 0L;
        }
    }

    static boolean openSystemCalendar(Context c, long timeMs) {
        try {
            long target = timeMs > 0L ? timeMs : System.currentTimeMillis();
            Uri uri = CalendarContract.CONTENT_URI.buildUpon()
                    .appendPath("time")
                    .appendPath(String.valueOf(target))
                    .build();
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(intent);
            return true;
        } catch (RuntimeException ignored) {}
        try {
            Intent fallback = new Intent(Intent.ACTION_MAIN);
            fallback.addCategory(Intent.CATEGORY_APP_CALENDAR);
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(fallback);
            return true;
        } catch (RuntimeException alsoIgnored) {
            return false;
        }
    }

    static boolean openManualInsert(Context c, int minuteOfDay, String title, String desc) {
        try {
            long startMs = Notifier.nextTriggerMillis(minuteOfDay, System.currentTimeMillis(), "");
            long endMs = startMs + EVENT_DURATION_MS;
            Intent intent = new Intent(Intent.ACTION_INSERT)
                    .setData(CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, title)
                    .putExtra(CalendarContract.Events.DESCRIPTION, desc)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                    .putExtra(CalendarContract.Events.RRULE, "FREQ=DAILY")
                    .putExtra(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(intent);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static TargetCalendar resolveTargetCalendar(Context app) {
        ContentResolver cr = app.getContentResolver();
        TargetCalendar best = findBestCalendar(cr);
        if (best != null) return best;
        return createLocalCalendar(cr);
    }

    private static TargetCalendar findBestCalendar(ContentResolver cr) {
        String[] projection = {
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.ACCOUNT_TYPE,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.VISIBLE,
                CalendarContract.Calendars.IS_PRIMARY
        };
        Cursor cursor = null;
        long bestId = -1L;
        String bestName = "";
        int bestScore = Integer.MIN_VALUE;
        try {
            cursor = cr.query(CalendarContract.Calendars.CONTENT_URI, projection, null, null, null);
            if (cursor == null) return null;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String displayName = safe(cursor.getString(1));
                String accountName = safe(cursor.getString(2));
                String accountType = safe(cursor.getString(3));
                int access = cursor.getInt(4);
                int visible = cursor.getInt(5);
                int primary = cursor.getInt(6);
                if (access < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue;

                int score = 0;
                if (visible == 1) score += 100;
                if (primary == 1) score += 30;
                if (access >= CalendarContract.Calendars.CAL_ACCESS_OWNER) score += 10;

                String joined = (displayName + " " + accountName + " " + accountType).toLowerCase(Locale.ROOT);
                if (CalendarContract.ACCOUNT_TYPE_LOCAL.equals(accountType)
                        || joined.contains("local")
                        || joined.contains("phone")
                        || joined.contains("my calendar")
                        || joined.contains("xiaomi")
                        || joined.contains("miui")
                        || joined.contains("huawei")
                        || joined.contains("honor")
                        || joined.contains("oppo")
                        || joined.contains("vivo")
                        || joined.contains("coloros")
                        || joined.contains("samsung")
                        || joined.contains("本地")
                        || joined.contains("手机")
                        || joined.contains("我的日历")
                        || joined.contains(LOCAL_ACCOUNT_NAME)) {
                    score += 60;
                }
                if (joined.contains("holiday")
                        || joined.contains("节假日")
                        || joined.contains("birthday")
                        || joined.contains("生日")
                        || joined.contains("contacts")) {
                    score -= 200;
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestId = id;
                    bestName = displayName.isEmpty() ? "本地日历" : displayName;
                }
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        if (bestId > 0L && bestScore > 0) {
            return new TargetCalendar(bestId, bestName);
        }
        return null;
    }

    private static TargetCalendar createLocalCalendar(ContentResolver cr) {
        Uri uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build();
        ContentValues values = new ContentValues();
        values.put(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME);
        values.put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL);
        values.put(CalendarContract.Calendars.NAME, LOCAL_ACCOUNT_NAME);
        values.put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, LOCAL_CAL_DISPLAY);
        values.put(CalendarContract.Calendars.OWNER_ACCOUNT, LOCAL_ACCOUNT_NAME);
        values.put(CalendarContract.Calendars.CALENDAR_COLOR, LOCAL_CAL_COLOR);
        values.put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER);
        values.put(CalendarContract.Calendars.VISIBLE, 1);
        values.put(CalendarContract.Calendars.SYNC_EVENTS, 1);
        values.put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().getID());
        Uri inserted = cr.insert(uri, values);
        if (inserted == null) return null;
        long id = ContentUris.parseId(inserted);
        if (id <= 0L) return null;
        return new TargetCalendar(id, LOCAL_CAL_DISPLAY);
    }

    private static long insertEventWithReminder(ContentResolver cr, long calendarId,
                                                String title, String description,
                                                long startMs, long endMs, String timeZone) {
        ContentValues ev = new ContentValues();
        ev.put(CalendarContract.Events.CALENDAR_ID, calendarId);
        ev.put(CalendarContract.Events.TITLE, title);
        ev.put(CalendarContract.Events.DESCRIPTION, description);
        ev.put(CalendarContract.Events.DTSTART, startMs);
        ev.put(CalendarContract.Events.DTEND, endMs);
        ev.put(CalendarContract.Events.EVENT_TIMEZONE, timeZone);
        ev.put(CalendarContract.Events.HAS_ALARM, 1);
        ev.put(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE);
        Uri evUri = cr.insert(CalendarContract.Events.CONTENT_URI, ev);
        if (evUri == null) return -1L;
        long eventId = ContentUris.parseId(evUri);
        if (eventId <= 0L) return -1L;
        try {
            ContentValues rem = new ContentValues();
            rem.put(CalendarContract.Reminders.EVENT_ID, eventId);
            rem.put(CalendarContract.Reminders.MINUTES, 0);
            rem.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
            cr.insert(CalendarContract.Reminders.CONTENT_URI, rem);
        } catch (Exception ignored) {}
        return eventId;
    }

    private static boolean hasTrackedEvents(Context app, SharedPreferences p) {
        int expected = p.getInt(KEY_CAL_LAST_COUNT, 0);
        if (expected <= 0) return true;
        String rawIds = p.getString(KEY_CAL_EVENT_IDS, "").trim();
        if (rawIds.isEmpty()) return false;
        ContentResolver cr = app.getContentResolver();
        int alive = 0;
        for (String token : rawIds.split(",")) {
            long id = parseId(token);
            if (id <= 0L) continue;
            Cursor c = null;
            try {
                c = cr.query(
                        ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
                        new String[]{CalendarContract.Events.DESCRIPTION},
                        null, null, null);
                if (c != null && c.moveToFirst()) {
                    String desc = safe(c.getString(0));
                    if (desc.contains(EVENT_MARKER)) alive++;
                }
            } catch (Exception ignored) {
                return false;
            } finally {
                if (c != null) c.close();
            }
        }
        return alive == expected;
    }

    private static void deleteAutoEvents(ContentResolver cr, String rawIds) {
        Set<Long> deleted = new HashSet<>();
        if (rawIds != null && !rawIds.trim().isEmpty()) {
            for (String token : rawIds.split(",")) {
                long id = parseId(token);
                if (id <= 0L || deleted.contains(id)) continue;
                if (deleteEventIfMarked(cr, id, EVENT_MARKER)) {
                    deleted.add(id);
                }
            }
        }
        deleteByMarker(cr, EVENT_MARKER, 0L);
    }

    private static void deleteExpiredTestEvents(ContentResolver cr, long nowMs) {
        deleteByMarker(cr, TEST_MARKER, nowMs - 60_000L);
    }

    private static boolean deleteEventIfMarked(ContentResolver cr, long eventId, String marker) {
        Uri uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId);
        Cursor c = null;
        try {
            c = cr.query(uri, new String[]{CalendarContract.Events.DESCRIPTION}, null, null, null);
            if (c == null || !c.moveToFirst()) return false;
            String desc = safe(c.getString(0));
            if (!desc.contains(marker)) return false;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (c != null) c.close();
        }
        try {
            cr.delete(uri, null, null);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void deleteByMarker(ContentResolver cr, String marker, long maxStartMs) {
        String selection = CalendarContract.Events.DESCRIPTION + " LIKE ?";
        String[] args = new String[]{"%" + marker + "%"};
        if (maxStartMs > 0L) {
            selection += " AND " + CalendarContract.Events.DTSTART + " <= ?";
            args = new String[]{"%" + marker + "%", String.valueOf(maxStartMs)};
        }
        Cursor c = null;
        List<Long> ids = new ArrayList<>();
        try {
            c = cr.query(CalendarContract.Events.CONTENT_URI,
                    new String[]{CalendarContract.Events._ID}, selection, args, null);
            if (c != null) {
                while (c.moveToNext()) ids.add(c.getLong(0));
            }
        } catch (Exception ignored) {
            return;
        } finally {
            if (c != null) c.close();
        }
        for (Long id : ids) {
            try {
                cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null);
            } catch (Exception ignored) {}
        }
    }

    private static long parseId(String raw) {
        if (raw == null) return -1L;
        String s = raw.trim();
        if (s.isEmpty()) return -1L;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
