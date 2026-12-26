package cn.zhifan.nativeapp;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

/** Deterministic unit checks for Notifier rules, scheduling, channels, and intent parsing. */
public final class NoticeChecks {
    private static int count;

    private NoticeChecks() {}

    private static void test(boolean ok, String label) {
        if (!ok) throw new AssertionError("NoticeChecks failed: " + label);
        count++;
    }

    private static long at(String date, int hour, int minute) {
        return LocalDate.parse(date)
                .atTime(hour, minute)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    private static JSONObject sampleBank(int cardCount) throws Exception {
        JSONArray cards = new JSONArray();
        for (int i = 1; i <= cardCount; i++) {
            cards.put(new JSONObject()
                    .put("id", "c" + i)
                    .put("ch", 1)
                    .put("kind", "terms")
                    .put("concept", "概念" + i)
                    .put("q", "问题 " + i)
                    .put("a", "答案 " + i)
                    .put("ref", "P" + i));
        }
        return new JSONObject()
                .put("id", "notice-test")
                .put("title", "通知测试课")
                .put("topics", new JSONArray().put("第一章"))
                .put("cards", cards)
                .put("quiz", new JSONArray())
                .put("defaults", new JSONObject().put("goal", "memory").put("minutes", 15));
    }

    private static JSONObject baseState(String date, String goal, String examDate) throws Exception {
        JSONObject profile = new JSONObject()
                .put("goal", goal)
                .put("date", examDate)
                .put("minutes", 15)
                .put("chapters", new JSONArray().put(1))
                .put("types", new JSONArray().put("terms"));
        return new JSONObject()
                .put("date", date)
                .put("profile", profile)
                .put("records", new JSONObject())
                .put("days", new JSONObject())
                .put("completedDays", new JSONObject())
                .put("timing", new JSONObject());
    }

    public static void checkCore() throws Exception {
        count = 0;

        // 1. Time formatting & period labels
        test("08:05".equals(Notifier.formatTime(8 * 60 + 5)), "formatTime pad");
        test("23:59".equals(Notifier.formatTime(24 * 60 + 30)), "formatTime clamp high");
        test("00:00".equals(Notifier.formatTime(-10)), "formatTime clamp low");
        test("凌晨".equals(Notifier.periodLabel(5 * 60)), "period dawn");
        test("上午".equals(Notifier.periodLabel(9 * 60)), "period morning");
        test("中午".equals(Notifier.periodLabel(12 * 60)), "period noon");
        test("下午".equals(Notifier.periodLabel(15 * 60)), "period afternoon");
        test("晚上".equals(Notifier.periodLabel(21 * 60)), "period evening");

        // 2. nextTriggerMillis
        long now10 = at("2026-12-23", 10, 0);
        long today20 = at("2026-12-23", 20, 0);
        long tomorrow20 = at("2026-12-24", 20, 0);
        long tomorrow09 = at("2026-12-24", 9, 0);
        test(Notifier.nextTriggerMillis(20 * 60, now10, "") == today20, "future today trigger");
        test(Notifier.nextTriggerMillis(9 * 60, now10, "") == tomorrow09, "past time rolls to tomorrow");
        test(Notifier.nextTriggerMillis(10 * 60, now10, "") == at("2026-12-24", 10, 0), "exact now rolls to tomorrow");
        test(Notifier.nextTriggerMillis(20 * 60, now10, "2026-12-23") == tomorrow20, "already sent rolls to tomorrow");

        // 4. evaluateDaily
        JSONObject bank = sampleBank(12);
        long dayMs = at("2026-12-23", 20, 0);
        JSONObject state = baseState("2026-12-23", "memory", "");
        Notifier.Message dailyMsg = Notifier.evaluateDaily(bank, state, dayMs);
        test(dailyMsg != null && Notifier.ACTION_DAILY.equals(dailyMsg.action), "daily triggers when incomplete");
        test(dailyMsg.title.contains("通知测试课") && dailyMsg.body.contains("按章学完"), "daily learn copy includes course and guidance");

        // Completed today -> skipped
        JSONObject doneState = new JSONObject(state.toString());
        doneState.getJSONObject("completedDays").put("2026-12-23", new JSONObject().put("total", 1));
        test(Notifier.evaluateDaily(bank, doneState, dayMs) == null, "daily skipped when completed");

        // Stale yesterday plan -> recomputed read-only without mutating state
        JSONObject staleState = baseState("2026-12-22", "memory", "");
        staleState.put("today", new JSONObject().put("date", "2026-12-22").put("items", new JSONArray()));
        Notifier.Message staleDaily = Notifier.evaluateDaily(bank, staleState, dayMs);
        test(staleDaily != null && "2026-12-22".equals(staleState.getJSONObject("today").getString("date")),
                "stale plan recomputed read-only");

        // Exam countdown copy
        JSONObject examState = baseState("2026-12-23", "exam", "2026-12-30");
        Notifier.Message examDaily = Notifier.evaluateDaily(bank, examState, dayMs);
        test(examDaily != null && examDaily.title.contains("7 天"), "exam daily includes countdown");

        // Apply mode copy (daily + weak guard)
        JSONObject applyState = baseState("2026-12-23", "apply", "");
        Notifier.Message applyDaily = Notifier.evaluateDaily(bank, applyState, dayMs);
        test(applyDaily != null && applyDaily.title.contains("今日实战") && applyDaily.body.contains("实战刷题"),
                "apply daily uses practical copy");
        JSONObject applyWeakState = baseState("2026-12-23", "apply", "");
        for (int i = 1; i <= 5; i++) {
            applyWeakState.getJSONObject("records").put("c" + i, new JSONObject().put("rating", 0).put("due", dayMs - 3600_000L));
        }
        Notifier.Message applyGuard = Notifier.evaluateGuard(bank, applyWeakState, dayMs);
        test(applyGuard != null && applyGuard.title.contains("5 道错题待清零"), "apply guard triggers on weak count");

        // 5. evaluateBedtime
        test(Notifier.evaluateBedtime(bank, state, dayMs) == null, "bedtime null without records or weak");
        JSONObject weakState = new JSONObject(state.toString());
        weakState.getJSONObject("days").put("2026-12-23", new JSONObject().put("c1", 0));
        Notifier.Message bedMsg = Notifier.evaluateBedtime(bank, weakState, dayMs);
        test(bedMsg != null && Notifier.ACTION_BEDTIME.equals(bedMsg.action) && bedMsg.title.contains("睡前 5 分钟巩固"),
                "bedtime triggers on today's weak item");

        // 6. evaluateGuard
        test(Notifier.evaluateGuard(bank, state, dayMs) == null, "guard null with no streak, exam, or overdue");

        // Streak at risk
        JSONObject streakState = baseState("2026-12-23", "memory", "");
        streakState.getJSONObject("days").put("2026-12-22", new JSONObject().put("c1", 2));
        Notifier.Message streakGuard = Notifier.evaluateGuard(bank, streakState, dayMs);
        test(streakGuard != null && streakGuard.title.contains("连续 1 天"), "guard triggers on streak risk");

        // Exam <= 14 days incomplete
        JSONObject examGuardState = baseState("2026-12-23", "exam", "2026-12-28");
        Notifier.Message examGuard = Notifier.evaluateGuard(bank, examGuardState, dayMs);
        test(examGuard != null && examGuard.title.contains("5 天"), "guard triggers on exam countdown");

        // Completed today and answered -> null
        JSONObject safeExamState = new JSONObject(examGuardState.toString());
        safeExamState.getJSONObject("days").put("2026-12-23", new JSONObject().put("c1", 2));
        safeExamState.getJSONObject("completedDays").put("2026-12-23", new JSONObject().put("total", 1));
        test(Notifier.evaluateGuard(bank, safeExamState, dayMs) == null, "guard null when exam completed today");

        // Overdue backlog >= 10 in non-exam mode
        JSONObject overdueState = baseState("2026-12-23", "memory", "");
        for (int i = 1; i <= 10; i++) {
            overdueState.getJSONObject("records").put("c" + i, new JSONObject().put("due", dayMs - 3600_000L));
        }
        Notifier.Message overdueGuard = Notifier.evaluateGuard(bank, overdueState, dayMs);
        test(overdueGuard != null && overdueGuard.title.contains("10 道题已到期"), "guard triggers on overdue backlog");
        // Split-storage bank (imageIndex without inline images) evaluates normally
        JSONObject splitBank = sampleBank(12).put("imageIndex", new JSONObject().put("img1", "image/jpeg"));
        Notifier.Message splitDaily = Notifier.evaluateDaily(splitBank, state, dayMs);
        test(splitDaily != null && Notifier.ACTION_DAILY.equals(splitDaily.action), "evaluateDaily works on split bank metadata");

        // learnMode alignment: LEARN_KEY with zero key-marked cards skips daily learn prompt
        test(Notifier.evaluateDaily(bank, state, dayMs, Planner.LEARN_KEY, false) == null,
                "daily learn reminder skips when zero unlearned in LEARN_KEY mode");

        // Guard overdue count honors profile chapter scope
        JSONObject twoChBank = sampleBank(12);
        twoChBank.getJSONArray("topics").put("第二章");
        JSONObject ch2State = baseState("2026-12-23", "memory", "");
        for (int i = 1; i <= 10; i++) {
            String cid = "ch2_" + i;
            twoChBank.getJSONArray("cards").put(new JSONObject()
                    .put("id", cid).put("ch", 2).put("kind", "terms")
                    .put("concept", "二章概念" + i).put("q", "问题 " + cid).put("a", "答案 " + cid));
            ch2State.getJSONObject("records").put(cid, new JSONObject().put("due", dayMs - 3600_000L));
        }
        test(Notifier.evaluateGuard(twoChBank, ch2State, dayMs) == null,
                "guard overdue count respects profile chapter scope");

        // CalendarSync pure-Java planner & helpers
        java.util.List<CalendarSync.EventSpec> calEvents = CalendarSync.planEvents(
                bank, state, now10,
                true, 20 * 60,
                false, 22 * 60 + 30,
                false, 21 * 60 + 30,
                Planner.LEARN_FULL, false);
        test(calEvents.size() == CalendarSync.HORIZON_DAYS, "calendar plan creates 3-day daily events");
        test(calEvents.get(0).startMs == today20 && calEvents.get(1).startMs == tomorrow20,
                "calendar plan sorted ascending across days");
        test(calEvents.get(0).title.startsWith("知返 · ")
                && calEvents.get(0).description.contains("zhifan://notice/daily")
                && calEvents.get(0).description.contains(CalendarSync.EVENT_MARKER),
                "calendar event carries title prefix, deep link, and marker");

        // Past slot today is skipped
        long now21 = at("2026-12-23", 21, 0);
        java.util.List<CalendarSync.EventSpec> afterSlot = CalendarSync.planEvents(
                bank, state, now21,
                true, 20 * 60,
                false, 22 * 60 + 30,
                false, 21 * 60 + 30,
                Planner.LEARN_FULL, false);
        test(afterSlot.size() == CalendarSync.HORIZON_DAYS - 1 && afterSlot.get(0).startMs == tomorrow20,
                "calendar plan skips today's past slot");

        // Completed today cancels today's daily event while keeping tomorrow & day+2
        java.util.List<CalendarSync.EventSpec> doneEvents = CalendarSync.planEvents(
                bank, doneState, now10,
                true, 20 * 60,
                false, 22 * 60 + 30,
                false, 21 * 60 + 30,
                Planner.LEARN_FULL, false);
        test(doneEvents.size() == CalendarSync.HORIZON_DAYS - 1 && doneEvents.get(0).startMs == tomorrow20,
                "calendar plan drops today when completed but preserves future days");

        // Toggles respected
        test(CalendarSync.planEvents(bank, state, now10, false, 20 * 60, false, 22 * 60 + 30, false, 21 * 60 + 30,
                Planner.LEARN_FULL, false).isEmpty(), "calendar plan empty when all toggles off");

        String sigA = CalendarSync.buildSignature(1L, calEvents);
        String sigA2 = CalendarSync.buildSignature(1L, calEvents);
        String sigB = CalendarSync.buildSignature(2L, calEvents);
        String sigC = CalendarSync.buildSignature(1L, doneEvents);
        test(sigA.equals(sigA2) && !sigA.equals(sigB) && !sigA.equals(sigC),
                "calendar signature deterministic and sensitive to id/content");

        long testTrigger = CalendarSync.nextTestTriggerMillis(now10 + 17_000L);
        test(testTrigger % 60_000L == 0L
                && testTrigger >= now10 + 17_000L + 60_000L
                && testTrigger <= now10 + 17_000L + 120_000L,
                "nextTestTriggerMillis aligns to minute boundary 60-120s ahead");
        System.out.println("NoticeChecks (core): " + count + " passed");
    }

    public static void check(Context c) throws Exception {
        checkCore();
        JSONObject bank = sampleBank(12);
        long dayMs = at("2026-12-23", 20, 0);
        JSONObject state = baseState("2026-12-23", "memory", "");
        Notifier.Message dailyMsg = Notifier.evaluateDaily(bank, state, dayMs);
        test(dailyMsg != null && Notifier.ACTION_DAILY.equals(dailyMsg.action), "daily message ready for post");

        // 3. extractAction whitelist (extras + deep links)
        test(Notifier.extractAction(null) == null, "extractAction null intent");
        test(Notifier.ACTION_DAILY.equals(Notifier.extractAction(new Intent().putExtra(Notifier.EXTRA_ACTION, Notifier.ACTION_DAILY))), "extractAction daily");
        test(Notifier.ACTION_BEDTIME.equals(Notifier.extractAction(new Intent().putExtra(Notifier.EXTRA_ACTION, Notifier.ACTION_BEDTIME))), "extractAction bedtime");
        test(Notifier.ACTION_AI.equals(Notifier.extractAction(new Intent().putExtra(Notifier.EXTRA_ACTION, Notifier.ACTION_AI))), "extractAction ai");
        test(Notifier.extractAction(new Intent().putExtra(Notifier.EXTRA_ACTION, "evil")) == null, "extractAction rejects unknown");
        test(Notifier.ACTION_DAILY.equals(Notifier.extractAction(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("zhifan://notice/daily")))), "extractAction deep link daily");
        test(Notifier.ACTION_BEDTIME.equals(Notifier.extractAction(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("zhifan://notice/bedtime")))), "extractAction deep link bedtime");
        test(Notifier.ACTION_AI.equals(Notifier.extractAction(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("zhifan://notice/ai")))), "extractAction deep link ai");
        test(Notifier.extractAction(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("zhifan://notice/evil"))) == null, "extractAction rejects unknown deep link");
        test(Notifier.extractAction(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.invalid/daily"))) == null, "extractAction rejects non-zhifan scheme");

        // 7. Channels, summary, CalendarSync, and syncSchedules round-trip with preference backup/restore
        SharedPreferences prefs = Notifier.prefs(c);
        String[] keys = {
                Notifier.KEY_ENABLED, Notifier.KEY_DAILY_ON, Notifier.KEY_DAILY_MIN,
                Notifier.KEY_BEDTIME_ON, Notifier.KEY_BEDTIME_MIN,
                Notifier.KEY_GUARD_ON, Notifier.KEY_GUARD_MIN,
                Notifier.KEY_AI_ON,
                Notifier.KEY_SENT_DAILY, Notifier.KEY_SENT_BEDTIME, Notifier.KEY_SENT_GUARD,
                Notifier.KEY_LAST_DIAG_TIME, Notifier.KEY_LAST_DIAG_TEXT,
                CalendarSync.KEY_CAL_ENABLED, CalendarSync.KEY_CAL_EVENT_IDS,
                CalendarSync.KEY_CAL_LAST_SIG, CalendarSync.KEY_CAL_LAST_COUNT,
                CalendarSync.KEY_CAL_LAST_NAME, CalendarSync.KEY_CAL_LAST_NEXT,
                CalendarSync.KEY_CAL_LAST_ERROR, CalendarSync.KEY_CAL_LAST_SYNC
        };
        Map<String, Object> backup = new HashMap<>();
        Map<String, ?> all = prefs.getAll();
        for (String k : keys) if (all.containsKey(k)) backup.put(k, all.get(k));

        try {
            Notifier.ensureChannels(c);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            test(nm != null && nm.getNotificationChannel(Notifier.CHANNEL_STUDY) != null
                    && nm.getNotificationChannel(Notifier.CHANNEL_AI) != null, "notification channels registered");

            Notifier.setEnabled(c, false);
            test("已关闭".equals(Notifier.summary(c)), "summary when disabled");

            Notifier.setEnabled(c, true);
            Notifier.setDailyOn(c, true);
            Notifier.setDailyMinutes(c, 19 * 60 + 30);
            Notifier.setBedtimeOn(c, false);
            Notifier.setGuardOn(c, false);
            Notifier.setAiOn(c, false);
            if (Notifier.canPost(c)) {
                test("19:30 · 1 项".equals(Notifier.summary(c)), "summary shows lead time and count");
                Notifier.setDailyOn(c, false);
                Notifier.setAiOn(c, true);
                test("仅 AI 制题".equals(Notifier.summary(c)), "summary AI only");
                Notifier.setAiOn(c, false);
                test("已开启 · 0 项".equals(Notifier.summary(c)), "summary 0 items");

                // Real notification posting & active-notification verification (allow async NMS IPC)
                Notifier.post(c, dailyMsg);
                boolean foundDaily = false;
                for (int attempt = 0; attempt < 25 && !foundDaily; attempt++) {
                    android.service.notification.StatusBarNotification[] active = nm.getActiveNotifications();
                    for (android.service.notification.StatusBarNotification sbn : active) {
                        if (sbn.getId() == Notifier.ID_DAILY
                                && Notifier.CHANNEL_STUDY.equals(sbn.getNotification().getChannelId())
                                && dailyMsg.title.equals(sbn.getNotification().extras.getString(android.app.Notification.EXTRA_TITLE))) {
                            foundDaily = true;
                            break;
                        }
                    }
                    if (!foundDaily) Thread.sleep(50);
                }
                test(foundDaily, "real notification posted to active shade");
                Notifier.cancelNotification(c, Notifier.ID_DAILY);

                // Immediate test notification & ALARM_TEST broadcast handler check
                Notifier.setEnabled(c, true);
                test(Notifier.postTestNow(c), "postTestNow returns true when permitted");
                test(Notifier.lastDiagSummary(c).contains("即时测试"), "postTestNow records diagnostic");
                Notifier.cancelNotification(c, Notifier.ID_TEST);

                Notifier.handleAlarm(c, Notifier.ALARM_TEST);
                test(Notifier.lastDiagSummary(c).contains("准点送达"), "ALARM_TEST handler records diagnostic");
                Notifier.cancelNotification(c, Notifier.ID_TEST);
                test(Notifier.nextScheduleSummary(c).contains("下次提醒") || Notifier.nextScheduleSummary(c).contains("当前未开启"), "nextScheduleSummary valid");
                test(Notifier.isChannelEnabled(c, Notifier.CHANNEL_STUDY), "study channel enabled");
                Notifier.canScheduleExact(c);
                Notifier.isBatteryUnrestricted(c);
                test(Notifier.isEnabled(c), "commit persists enabled state synchronously");
            } else {
                test("未授权限".equals(Notifier.summary(c)), "summary missing permission");
            }
            if (CalendarSync.hasPermission(c)) {
                Notifier.setEnabled(c, true);
                Notifier.setDailyOn(c, true);
                Notifier.setDailyMinutes(c, 23 * 60 + 50);
                prefs.edit().putBoolean(CalendarSync.KEY_CAL_ENABLED, true)
                        .remove(CalendarSync.KEY_CAL_LAST_ERROR)
                        .remove(CalendarSync.KEY_CAL_LAST_SIG)
                        .commit();
                test(CalendarSync.syncNow(c, true), "CalendarSync.syncNow succeeds");
                test(CalendarSync.isActive(c), "CalendarSync.isActive true after sync");
                test(Notifier.summary(c).startsWith("日历 · "), "summary switches to calendar mode");
                test(Notifier.nextScheduleSummary(c).contains("系统日历免后台"), "nextScheduleSummary reports calendar mode");
                android.database.Cursor evCur = c.getContentResolver().query(
                        android.provider.CalendarContract.Events.CONTENT_URI,
                        new String[]{android.provider.CalendarContract.Events._ID},
                        android.provider.CalendarContract.Events.DESCRIPTION + " LIKE ?",
                        new String[]{"%" + CalendarSync.EVENT_MARKER + "%"},
                        null);
                int foundMarked = evCur == null ? 0 : evCur.getCount();
                if (evCur != null) evCur.close();
                test(foundMarked > 0, "synced calendar events exist in CalendarProvider");

                long calTestAt = CalendarSync.scheduleTestEventNow(c);
                test(calTestAt > 0L, "CalendarSync.scheduleTestEventNow inserts test event");

                CalendarSync.clearNow(c);
                android.database.Cursor afterCur = c.getContentResolver().query(
                        android.provider.CalendarContract.Events.CONTENT_URI,
                        new String[]{android.provider.CalendarContract.Events._ID},
                        android.provider.CalendarContract.Events.DESCRIPTION + " LIKE ? OR "
                                + android.provider.CalendarContract.Events.DESCRIPTION + " LIKE ?",
                        new String[]{"%" + CalendarSync.EVENT_MARKER + "%", "%" + CalendarSync.TEST_MARKER + "%"},
                        null);
                int remainingMarked = afterCur == null ? 0 : afterCur.getCount();
                if (afterCur != null) afterCur.close();
                test(remainingMarked == 0, "CalendarSync.clearNow removes all marked events");
                prefs.edit().putBoolean(CalendarSync.KEY_CAL_ENABLED, false).commit();
            }
            Notifier.syncSchedules(c);
            Notifier.setEnabled(c, false);
        } finally {
            if (CalendarSync.hasPermission(c)) {
                CalendarSync.clearNow(c);
            }
            SharedPreferences.Editor ed = prefs.edit();
            for (String k : keys) ed.remove(k);
            for (Map.Entry<String, Object> entry : backup.entrySet()) {
                Object v = entry.getValue();
                if (v instanceof Boolean) ed.putBoolean(entry.getKey(), (Boolean) v);
                else if (v instanceof Integer) ed.putInt(entry.getKey(), (Integer) v);
                else if (v instanceof Long) ed.putLong(entry.getKey(), (Long) v);
                else if (v instanceof String) ed.putString(entry.getKey(), (String) v);
            }
            ed.apply();
            Notifier.syncSchedules(c);
        }
    }
}
