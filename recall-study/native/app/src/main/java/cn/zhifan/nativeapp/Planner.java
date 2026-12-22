package cn.zhifan.nativeapp;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Adaptive planner for the shared course and v1 progress formats. Dates are learner-local. */
public final class Planner {
    private Planner() {}

    private static final int[] INTERVALS = {1, 3, 7, 14, 30};
    private static final double[] LEGACY_STABILITY = {0.5, 1.5, 3.7, 7.5, 15.0, 30.0};
    // FSRS-4.5 default parameters (DSR model).
    private static final double[] FSRS_W = {
        0.4872, 1.4003, 3.7145, 13.8206, 5.1618, 1.2298, 0.8975, 0.0310,
        1.6474, 0.1367, 1.0461, 2.1072, 0.0793, 0.3246, 1.5870, 0.2272, 2.8755
    };
    private static final double FSRS_FACTOR = 19.0 / 81.0;
    private static final double FSRS_DECAY = -0.5;
    private static final double MS_PER_DAY = 86_400_000.0;
    private static final List<String> KINDS = Arrays.asList("cloze","terms","math","cards","quiz","judge");
    private static final String[] LABELS = {"挖空速记","名词解释","纸笔计算","记忆闪卡","选择练习","判断辨析"};
    private static final int[] SECONDS = {60,48,225,40,30,24};
    private static final List<String> GOALS = Arrays.asList("exam","memory","apply");
    private static final String[] GOAL_LABELS = {"考前冲刺","长期记忆","解题训练"};
    private static final int[][] WEIGHTS = {
        {70,62,74,18,50,16}, {135,108,10,115,24,26}, {30,38,185,27,122,97}
    };

    private static JSONObject json(Object... pairs) {
        JSONObject value = new JSONObject();
        try {
            for (int i=0; i<pairs.length; i+=2) value.put((String)pairs[i], pairs[i+1]);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return value;
    }

    private static JSONObject obj(JSONObject parent, String key) {
        JSONObject v = parent == null ? null : parent.optJSONObject(key);
        return v == null ? new JSONObject() : v;
    }

    private static JSONArray arr(JSONObject parent, String key) {
        JSONArray v = parent == null ? null : parent.optJSONArray(key);
        return v == null ? new JSONArray() : v;
    }

    private static Map<String,Integer> positions(JSONArray entries) {
        Map<String,Integer> values = new HashMap<>();
        if (entries != null) for (int i=0; i<entries.length(); i++) values.put(entries.optString(i), i);
        return values;
    }

    private static boolean integer(Object value) {
        return value instanceof Number && ((Number)value).intValue() == ((Number)value).doubleValue();
    }

    private static Set<Integer> chapters(JSONArray input, int limit) {
        Set<Integer> result = new LinkedHashSet<>();
        for (int i=0; i<input.length(); i++) {
            int ch = input.optInt(i);
            if (integer(input.opt(i)) && ch > 0 && ch <= limit) result.add(ch);
        }
        return result;
    }

    public static String kind(JSONObject q) {
        JSONArray choices = q.optJSONArray("options");
        if (choices != null) return choices.length() == 2 ? "judge" : "quiz";
        String k = q.optString("kind");
        return KINDS.contains(k) ? k : "cards";
    }

    public static String label(String kind) {
        int index = KINDS.indexOf(kind);
        if (index >= 0) return LABELS[index];
        if ("classroom".equals(kind)) return "课堂原题";
        if ("weak".equals(kind)) return "薄弱巩固";
        if ("due".equals(kind)) return "到期复习";
        return "练习";
    }

    public static int cost(JSONObject q) {
        int seconds = q.optInt("seconds");
        return seconds > 0 ? seconds : SECONDS[KINDS.indexOf(kind(q))];
    }

    public static int cost(JSONObject q, JSONObject timing, boolean isReview) {
        int base = cost(q);
        if (timing == null) return base;
        String key = kind(q) + (isReview ? "_rev" : "_new");
        double v = timing.optDouble(key, 0.0);
        if (!Double.isFinite(v) || v <= 0.0) return base;
        int minSec = Math.max(8, (int) Math.round(base * 0.35));
        int maxSec = Math.min(360, (int) Math.round(base * 2.0));
        return Math.max(minSec, Math.min(maxSec, (int) Math.round(v)));
    }

    public static void updateTiming(JSONObject timing, JSONObject q, boolean isReview, int elapsedSec) {
        if (timing == null || q == null || elapsedSec < 3 || elapsedSec > 180) return;
        int base = cost(q);
        String key = kind(q) + (isReview ? "_rev" : "_new");
        double old = timing.optDouble(key, 0.0);
        double next = (Double.isFinite(old) && old > 0.0)
                ? (old * 0.8 + elapsedSec * 0.2)
                : (base * 0.6 + elapsedSec * 0.4);
        double minSec = Math.max(8.0, base * 0.35);
        double maxSec = Math.min(360.0, base * 2.0);
        try {
            timing.put(key, Math.round(clamp(next, minSec, maxSec)));
        } catch (JSONException ignored) {}
    }

    public static String goalLabel(String goal) {
        int index = GOALS.indexOf(goal);
        return GOAL_LABELS[index < 0 ? 1 : index];
    }

    private static LocalDate local(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    public static String day(long time) { return local(time).toString(); }

    public static boolean validDate(String date) {
        if (date == null || date.length() != 10) return false;
        try { return LocalDate.parse(date).toString().equals(date); }
        catch (DateTimeParseException e) { return false; }
    }

    public static int streak(JSONObject days, long now) {
        if (days == null) return 0;
        LocalDate d = local(now);
        if (!days.has(d.toString())) d = d.minusDays(1);
        int count = 0;
        while (days.has(d.toString())) {
            count++;
            d = d.minusDays(1);
        }
        return count;
    }

    public static JSONObject config(JSONObject bank, JSONObject profile) {
        JSONObject defaults = obj(bank, "defaults");
        JSONObject input = profile == null ? new JSONObject() : profile;
        String date = input.optString("date", defaults.optString("date"));
        if (!validDate(date)) date = obj(bank,"exam").optString("date");
        if (!validDate(date)) date = "";
        String goal = input.optString("goal", defaults.optString("goal"));
        if (!GOALS.contains(goal)) goal = date.isEmpty() ? "memory" : "exam";
        if (goal.equals("exam") && date.isEmpty()) goal = "memory";
        Object rawMinutes = (input.has("minutes") ? input : defaults).opt("minutes");
        int minutes = integer(rawMinutes) ? ((Number)rawMinutes).intValue() : 15;
        if (minutes < 5 || minutes > 120) minutes = 15;
        JSONArray chapterList = arr(input.has("chapters") ? input : defaults, "chapters");
        Set<Integer> selected = chapters(chapterList, arr(bank,"topics").length());
        JSONArray typeList = arr(input.has("types") ? input : defaults, "types");
        Set<String> types = new LinkedHashSet<>();
        for (int i=0; i<typeList.length(); i++) {
            String k = typeList.optString(i);
            if (KINDS.contains(k)) types.add(k);
        }
        return json("goal",goal, "date",date, "minutes",minutes,
                "chapters", new JSONArray(selected), "types", new JSONArray(types));
    }

    public static JSONObject stage(JSONObject bank, JSONObject profile, String date) {
        JSONObject p = config(bank, profile);
        String goal = p.optString("goal");
        LocalDate today = validDate(date) ? LocalDate.parse(date) : LocalDate.now();
        LocalDate examDate = goal.equals("exam") ? LocalDate.parse(p.optString("date")) : null;
        long left = examDate == null ? 0 : ChronoUnit.DAYS.between(today,examDate);
        if (left < 0) goal = "memory";
        boolean endgame = goal.equals("exam") && left <= 1;
        JSONObject exam = obj(bank,"exam");
        JSONArray plan = arr(exam,"plan"), timeline = new JSONArray();
        int phase = -1;
        JSONObject meta = new JSONObject();
        if (goal.equals("exam") && validDate(exam.optString("date"))) {
            long shift = ChronoUnit.DAYS.between(LocalDate.parse(exam.optString("date")), examDate);
            for (int i=0; i<plan.length(); i++) {
                JSONArray row = plan.optJSONArray(i);
                if (row == null || !validDate(row.optString(0))) continue;
                LocalDate end = LocalDate.parse(row.optString(0)).plusDays(shift);
                JSONObject info = row.optJSONObject(3);
                if (info == null) info = new JSONObject();
                if (phase < 0 && !end.isBefore(today)) {
                    phase = timeline.length();
                    meta = info;
                }
                timeline.put(json("end",end.toString(), "label",shift == 0 ? row.optString(1) : "",
                        "task",row.optString(2), "meta",info));
            }
        }
        String title = meta.optString("title");
        if (title.isEmpty()) title = goal.equals("memory") ? "间隔复习与主动回忆"
                : goal.equals("apply") ? "独立解题与错题复练" : endgame ? "考前查漏补缺"
                : left <= 4 ? "混合自测" : "核心考点与到期复习";
        return json("goal",goal, "left",examDate == null ? JSONObject.NULL : left, "timeline",timeline,
                "phase",phase, "meta",meta, "endgame",endgame, "title",title);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public static double retrievability(double elapsedDays, double s) {
        if (s <= 0) return 0.0;
        if (elapsedDays <= 0) return 1.0;
        return Math.pow(1.0 + FSRS_FACTOR * elapsedDays / s, FSRS_DECAY);
    }

    private static int intervalDays(double s, double targetR) {
        return Math.max(1, (int) Math.round((s / FSRS_FACTOR) * (Math.pow(targetR, 1.0 / FSRS_DECAY) - 1.0)));
    }

    private static double initDifficulty(int g) {
        return clamp(FSRS_W[4] - (g - 3) * FSRS_W[5], 1.0, 10.0);
    }

    private static double nextDifficulty(double d, int g) {
        double next = d - FSRS_W[6] * (g - 3);
        return clamp(FSRS_W[7] * FSRS_W[4] + (1.0 - FSRS_W[7]) * next, 1.0, 10.0);
    }

    private static double nextRecallStability(double d, double s, double r, int g) {
        double hardPenalty = g == 2 ? FSRS_W[15] : 1.0;
        double easyBonus = g == 4 ? FSRS_W[16] : 1.0;
        double inc = Math.exp(FSRS_W[8]) * (11.0 - d) * Math.pow(s, -FSRS_W[9])
                * (Math.exp(FSRS_W[10] * (1.0 - r)) - 1.0) * hardPenalty * easyBonus;
        return clamp(s * (inc + 1.0), 1.0, 365.0);
    }

    private static double nextForgetStability(double d, double s, double r) {
        double sf = FSRS_W[11] * Math.pow(d, -FSRS_W[12]) * (Math.pow(s + 1.0, FSRS_W[13]) - 1.0)
                * Math.exp(FSRS_W[14] * (1.0 - r));
        return clamp(Math.min(s, sf), 0.4, 365.0);
    }

    public static double stability(JSONObject r) {
        if (r != null && r.has("s")) {
            double s = r.optDouble("s", 0.0);
            if (Double.isFinite(s) && s > 0.0) return s;
        }
        int st = r == null ? 0 : Math.max(0, Math.min(LEGACY_STABILITY.length - 1, r.optInt("stage")));
        return LEGACY_STABILITY[st];
    }

    public static double difficulty(JSONObject r) {
        if (r != null && r.has("d")) {
            double d = r.optDouble("d", 0.0);
            if (Double.isFinite(d) && d >= 1.0) return clamp(d, 1.0, 10.0);
        }
        int misses = r == null ? 0 : r.optInt("misses");
        int clean = r == null ? 0 : r.optInt("clean");
        return clamp(FSRS_W[4] + misses * 0.7 - (clean >= 2 ? 0.4 : 0.0), 1.0, 10.0);
    }

    private static int stageFromStability(double s, boolean hit, boolean sameDayAfterMiss) {
        if (!hit || sameDayAfterMiss) return 0;
        if (s < 3.0) return 1;
        if (s < 7.0) return 2;
        if (s < 14.0) return 3;
        if (s < 28.0) return 4;
        return 5;
    }

    private static int applyExamCap(int ivl, double s, boolean exam, long daysLeft) {
        if (exam && daysLeft >= 2 && ivl >= daysLeft && retrievability(daysLeft, s) < 0.92) {
            return Math.max(1, (int) daysLeft - 1);
        }
        return ivl;
    }

    public static boolean leech(JSONObject r) {
        return r != null && (r.optInt("misses") >= 3 || (r.optDouble("d", 0.0) >= 7.5 && r.optInt("misses") >= 2));
    }

    public static double expectedRetention(JSONObject r, long targetTimeMs) {
        if (r == null) return 0.0;
        double elapsedDays = Math.max(0.0, (targetTimeMs - r.optLong("time")) / MS_PER_DAY);
        return retrievability(elapsedDays, stability(r));
    }

    /** Gently dampens well-known siblings when one card in the same concept is missed. */
    public static int dampenSiblings(JSONObject bank, JSONObject records, String missedId, long now) {
        if (bank == null || records == null || missedId == null || missedId.isEmpty()) return 0;
        String concept = "";
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray list = arr(bank, part);
            for (int i = 0; i < list.length(); i++) {
                JSONObject q = list.optJSONObject(i);
                if (q != null && missedId.equals(q.optString("id"))) {
                    concept = q.optString("concept").trim();
                    break;
                }
            }
            if (!concept.isEmpty()) break;
        }
        if (concept.isEmpty()) return 0;
        LocalDate today = local(now);
        long tomorrow = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        int count = 0;
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray list = arr(bank, part);
            for (int i = 0; i < list.length(); i++) {
                JSONObject q = list.optJSONObject(i);
                if (q == null || q.optBoolean("extra")) continue;
                String sibId = q.optString("id");
                if (sibId.isEmpty() || missedId.equals(sibId)) continue;
                if (!concept.equals(q.optString("concept").trim())) continue;
                JSONObject sr = records.optJSONObject(sibId);
                if (sr == null || sr.optInt("rating") != 2 || sr.optLong("due") <= now) continue;
                double oldS = stability(sr);
                if (oldS <= 4.0) continue;
                double newS = Math.max(3.0, round2(oldS * 0.85));
                long oldTime = sr.optLong("time");
                long oldDue = sr.optLong("due");
                long spanDays = Math.max(1, ChronoUnit.DAYS.between(local(oldTime), local(oldDue)));
                long newSpanDays = Math.max(1, Math.round(spanDays * (newS / oldS)));
                long newDue = Math.max(tomorrow, Math.min(oldDue,
                        local(oldTime).plusDays(newSpanDays).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()));
                try {
                    sr.put("s", newS);
                    sr.put("due", newDue);
                    sr.put("stage", stageFromStability(newS, true, false));
                    count++;
                } catch (JSONException ignored) {}
            }
        }
        return count;
    }

    /** Short bedtime review targeting today's weak cards and tomorrow's highest-risk items. */
    public static List<String> bedtime(JSONObject bank, JSONObject state, long now) {
        if (bank == null || state == null) return Collections.emptyList();
        LocalDate today = local(now);
        String date = today.toString();
        JSONObject p = config(bank, state.optJSONObject("profile"));
        Map<String, JSONObject> pool = pool(bank, p);
        JSONObject records = obj(state, "records"), done = obj(obj(state, "days"), date);
        JSONObject timing = state.optJSONObject("timing");
        long tomorrowEnd = today.plusDays(2).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        List<String> todayWeak = new ArrayList<>();
        for (String id : (Iterable<String>) done::keys) {
            if (pool.containsKey(id) && done.optInt(id, 2) < 2) todayWeak.add(id);
        }
        todayWeak.sort(Comparator.comparingInt((String id) -> done.optInt(id, 2)).thenComparing(id -> id));
        LinkedHashSet<String> picked = new LinkedHashSet<>();
        int spent = 0;
        for (String id : todayWeak) {
            if (picked.size() >= 8) break;
            picked.add(id);
            spent += cost(pool.get(id), timing, true);
        }
        List<String> candidates = new ArrayList<>();
        Map<String, Double> risk = new HashMap<>();
        for (JSONObject q : pool.values()) {
            String id = q.optString("id");
            if (picked.contains(id)) continue;
            JSONObject r = records.optJSONObject(id);
            if (r == null) continue;
            double ret = expectedRetention(r, tomorrowEnd);
            if (r.optLong("due") <= tomorrowEnd || ret < 0.90) {
                risk.put(id, ret);
                candidates.add(id);
            }
        }
        candidates.sort(Comparator.comparingDouble((String id) -> risk.get(id)).thenComparing(id -> id));
        for (String id : candidates) {
            if (picked.size() >= 8) break;
            if (picked.size() >= 5 && spent >= 300) break;
            picked.add(id);
            spent += cost(pool.get(id), timing, true);
        }
        return new ArrayList<>(picked);
    }

    private static int recallGrade(JSONObject last, boolean assisted, int elapsedSec, int expectedSec) {
        if (assisted) return 2;
        if (elapsedSec >= 2 && elapsedSec <= 180 && expectedSec > 0) {
            if (elapsedSec <= Math.max(4, Math.round(expectedSec * 0.35))
                    && (last == null || last.optInt("misses") == 0 || last.optInt("clean") >= 1)) {
                return 4;
            }
            if (elapsedSec >= Math.max(25, Math.round(expectedSec * 1.8))) {
                return 2;
            }
        }
        return 3;
    }

    /** A same-day correction is still due tomorrow, and does not count as a second clean day. */
    public static JSONObject answer(JSONObject last, int rating, long now) {
        return answer(last, rating, now, null, null, false, -1, 0);
    }

    public static JSONObject answer(JSONObject last, int rating, long now,
            JSONObject bank, JSONObject profile, boolean assisted) {
        return answer(last, rating, now, bank, profile, assisted, -1, 0);
    }

    public static JSONObject answer(JSONObject last, int rating, long now,
            JSONObject bank, JSONObject profile, boolean assisted, int elapsedSec, int expectedSec) {
        if (rating < 0 || rating > 2) throw new IllegalArgumentException("评分应为 0、1 或 2");
        LocalDate today = local(now);
        boolean exam = false;
        long daysLeft = -1;
        if (bank != null) {
            JSONObject active = stage(bank, profile, today.toString());
            if ("exam".equals(active.optString("goal")) && !active.isNull("left")) {
                exam = true;
                daysLeft = active.optLong("left", -1);
            }
        }
        double targetR = exam ? (daysLeft <= 5 ? 0.95 : 0.93) : 0.90;
        long tomorrow = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        double newD, newS;
        int stage, misses, clean;
        long lastMiss, due;
        if (last == null) {
            if (rating == 0) {
                newD = initDifficulty(1);
                newS = FSRS_W[0];
                stage = 0;
                due = now + 10 * 60_000L;
                lastMiss = now;
                misses = 1;
                clean = 0;
            } else if (rating == 1) {
                newD = initDifficulty(2);
                newS = FSRS_W[1];
                stage = 0;
                due = now + 60 * 60_000L;
                lastMiss = now;
                misses = 1;
                clean = 0;
            } else {
                int g = recallGrade(last, assisted, elapsedSec, expectedSec);
                newD = initDifficulty(g);
                newS = FSRS_W[g - 1];
                int ivl = intervalDays(newS, targetR);
                if (assisted) ivl = Math.max(1, Math.min(ivl, 2));
                ivl = applyExamCap(ivl, newS, exam, daysLeft);
                stage = stageFromStability(newS, true, false);
                clean = 1;
                misses = 0;
                lastMiss = 0;
                due = today.plusDays(ivl).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            }
        } else {
            boolean same = today.equals(local(last.optLong("time")));
            boolean ready = last.optLong("due") <= now;
            double oldD = difficulty(last);
            double oldS = stability(last);
            double elapsedDays = Math.max(0.0, (now - last.optLong("time")) / MS_PER_DAY);
            double rNow = retrievability(elapsedDays, oldS);
            int oldMisses = last.optInt("misses");
            if (rating == 0) {
                newD = nextDifficulty(oldD, 1);
                newS = oldS < 1.0 ? FSRS_W[0] : nextForgetStability(oldD, oldS, rNow);
                if (same) newS = Math.max(newS, Math.min(oldS, FSRS_W[0]));
                stage = 0;
                clean = 0;
                misses = oldMisses + 1;
                lastMiss = now;
                due = now + 10 * 60_000L;
            } else if (rating == 1) {
                newD = nextDifficulty(oldD, 2);
                if (oldS < 1.5) {
                    newS = Math.max(oldS, FSRS_W[1]);
                } else {
                    double forgetS = nextForgetStability(oldD, oldS, rNow);
                    newS = clamp(Math.min(oldS * 0.65, Math.max(forgetS * 1.8, oldS * 0.45)), 1.5, oldS);
                }
                stage = 0;
                clean = 0;
                misses = oldMisses + 1;
                lastMiss = now;
                due = now + 60 * 60_000L;
            } else {
                lastMiss = last.optLong("lastMiss");
                misses = oldMisses;
                boolean missedToday = lastMiss != 0 && today.equals(local(lastMiss));
                if (missedToday) {
                    newD = oldD;
                    newS = oldS;
                    stage = 0;
                    clean = 0;
                    due = tomorrow;
                } else if (same && !ready) {
                    newD = oldD;
                    newS = oldS;
                    stage = last.optInt("stage");
                    clean = last.optInt("clean");
                    due = last.optLong("due");
                } else {
                    int g = recallGrade(last, assisted, elapsedSec, expectedSec);
                    newD = nextDifficulty(oldD, g);
                    newS = nextRecallStability(oldD, oldS, rNow, g);
                    int ivl = intervalDays(newS, targetR);
                    if (assisted) ivl = Math.max(1, Math.min(ivl, Math.max(2, (int) Math.round(oldS))));
                    ivl = applyExamCap(ivl, newS, exam, daysLeft);
                    clean = last.optInt("clean") + (same ? 0 : 1);
                    stage = stageFromStability(newS, true, false);
                    due = today.plusDays(ivl).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
                }
            }
        }
        return json("stage",stage, "due",due, "rating",rating, "time",now,
                "lastMiss",lastMiss, "misses",misses, "clean",clean,
                "d",round2(newD), "s",round2(newS));
    }

    // Keep the browser's stable per-day tiebreaker so migrating progress doesn't reshuffle plans.
    private static double tie(String key) {
        int n = 17;
        for (int i=0; i<key.length(); i+=Character.charCount(key.codePointAt(i))) {
            n = (n ^ key.charAt(i)) * 16777619;
        }
        n = (n ^ (n >>> 16)) * 0x45d9f3b;
        return Integer.toUnsignedLong(n ^ (n >>> 16)) / 4294967296.0;
    }

    private static boolean weak(JSONObject r) {
        return r.optInt("rating") < 2 || (r.optLong("lastMiss") != 0 && r.optInt("clean") < 2);
    }

    private static final class Candidate {
        final String id, concept, why, section;
        final boolean math;
        final int seconds, ch;
        final double score;
        Candidate(JSONObject q, double score, String why, String section) {
            this(q, score, why, section, cost(q));
        }
        Candidate(JSONObject q, double score, String why, String section, int seconds) {
            this.id = q.optString("id");
            this.concept = q.optString("concept");
            this.math = kind(q).equals("math");
            this.seconds = seconds;
            this.ch = q.optInt("ch");
            this.score = score;
            this.why = why;
            this.section = section;
        }
    }

    /** Budget and section order are shared by all passes, including tasks kept after an edit. */
    private static final class Selection {
        int remaining;
        final Set<String> focused;
        final Set<String> ids = new HashSet<>(), concepts = new HashSet<>();
        final Map<String,List<Candidate>> sections = new LinkedHashMap<>();

        Selection(int minutes, Set<String> focused) {
            remaining = minutes * 60;
            this.focused = focused;
        }
        void add(Candidate c) {
            if (!ids.add(c.id)) return;
            if (!c.concept.isEmpty()) concepts.add(c.concept);
            sections.computeIfAbsent(c.section, key -> new ArrayList<>()).add(c);
            remaining -= c.seconds;
        }
        void fill(List<Candidate> list, double budget, boolean unique, int mathLimit) {
            int spent = 0, countMath = 0;
            for (Candidate c : list) {
                if (spent >= budget || remaining <= 0) break;
                if (ids.contains(c.id) || c.seconds > remaining || spent + c.seconds > budget) continue;
                if (unique && concepts.contains(c.concept) && !focused.contains(c.id)) continue;
                if (c.math && countMath >= mathLimit) continue;
                add(c);
                spent += c.seconds;
                if (c.math) countMath++;
            }
        }
        private static List<Candidate> interleaveByChapter(List<Candidate> list) {
            if (list.size() <= 2) return list;
            List<Candidate> pool = new ArrayList<>(list);
            List<Candidate> out = new ArrayList<>(list.size());
            int lastCh = -1;
            while (!pool.isEmpty()) {
                int pick = 0;
                if (lastCh >= 0) {
                    for (int i = 0; i < pool.size(); i++) {
                        if (pool.get(i).ch != lastCh) { pick = i; break; }
                    }
                }
                Candidate c = pool.remove(pick);
                out.add(c);
                lastCh = c.ch;
            }
            return out;
        }
        JSONArray items() {
            JSONArray result = new JSONArray();
            for (Map.Entry<String,List<Candidate>> entry : sections.entrySet()) {
                String key = entry.getKey();
                List<Candidate> ordered = ("weak".equals(key) || "due".equals(key))
                        ? interleaveByChapter(entry.getValue()) : entry.getValue();
                for (Candidate c : ordered) {
                    result.put(json("id",c.id, "why",c.why, "section",c.section, "sec",c.seconds));
                }
            }
            return result;
        }
    }

    private static Map<String,JSONObject> pool(JSONObject bank, JSONObject profile) {
        Set<Integer> ch = chapters(arr(profile,"chapters"), arr(bank,"topics").length());
        Set<String> types = positions(arr(profile,"types")).keySet();
        Map<String,JSONObject> pool = new LinkedHashMap<>();
        for (String part : new String[]{"cards","quiz"}) {
            JSONArray data = arr(bank,part);
            for (int i=0; i<data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q == null || q.optBoolean("extra") || q.optString("id").isEmpty()) continue;
                if (!ch.isEmpty() && !ch.contains(q.optInt("ch"))) continue;
                if (!types.isEmpty() && !types.contains(kind(q))) continue;
                pool.put(q.optString("id"),q);
            }
        }
        return pool;
    }

    public static JSONObject build(JSONObject bank, JSONObject state, long now, JSONArray keep) {
        LocalDate today = local(now);
        String date = today.toString();
        JSONObject p = config(bank,state.optJSONObject("profile"));
        JSONObject active = stage(bank,p,date), meta = obj(active,"meta");
        String goal = active.optString("goal");
        boolean exam = goal.equals("exam"), apply = goal.equals("apply");
        boolean endgame = active.optBoolean("endgame"), near = exam && active.optInt("left") <= 4;
        int minutes = p.optInt("minutes");
        if (date.equals(state.optString("date")) && integer(state.opt("todayMinutes"))) {
            minutes = Math.max(5, Math.min(120,state.optInt("todayMinutes")));
        }
        JSONObject records = obj(state,"records"), done = obj(obj(state,"days"),date);
        JSONObject timing = state.optJSONObject("timing");
        if (timing != null && timing.length() == 0) timing = null;
        Map<String,JSONObject> pool = pool(bank,p);
        Set<String> classroom = positions(arr(obj(bank,"exam"),"classroom")).keySet();
        Set<String> first = positions(arr(bank,"first")).keySet();
        Set<Integer> chapters = chapters(arr(meta,"chapters"),arr(bank,"topics").length());
        Map<String,Integer> focus = positions(arr(meta,"focus"));
        Selection chosen = new Selection(minutes,focus.keySet());

        // Replanning counts completed plan items only. Extra practice does not consume the budget.
        if (keep != null) for (int i=0; i<keep.length(); i++) {
            JSONObject k = keep.optJSONObject(i);
            if (k == null) continue;
            String id = k.optString("id");
            JSONObject q = pool.get(id);
            if (q != null && done.has(id)) {
                chosen.add(new Candidate(q,0,k.optString("why"),k.optString("section",kind(q)),cost(q,timing,true)));
            }
        }
        boolean brief = minutes <= 5, quickStart = brief, recentMath = false, anyDone = false;
        Set<String> weakConcepts = new HashSet<>(), knownConcepts = new HashSet<>(), practicedTodayConcepts = new HashSet<>();
        for (String id : (Iterable<String>) done::keys) {
            JSONObject q = pool.get(id);
            if (q == null) continue;
            String c = q.optString("concept").trim();
            if (!c.isEmpty()) practicedTodayConcepts.add(c);
        }
        for (JSONObject q : pool.values()) {
            String id = q.optString("id");
            if (done.has(id)) anyDone = true;
            JSONObject r = records.optJSONObject(id);
            if (r == null) continue;
            if (brief) {
                long ago = ChronoUnit.DAYS.between(local(r.optLong("time")),today);
                if (ago != 0) quickStart = false;
                if (ago <= 2 && kind(q).equals("math")) recentMath = true;
            }
            String concept = q.optString("concept");
            if (concept.isEmpty()) continue;
            if (weak(r)) weakConcepts.add(concept);
            else if (r.optInt("rating") == 2 && r.optLong("due") > now) knownConcepts.add(concept);
        }

        List<Candidate> due = new ArrayList<>(), fresh = new ArrayList<>(), fallback = new ArrayList<>();
        boolean untried = false;
        for (JSONObject q : pool.values()) {
            String id = q.optString("id");
            if (done.has(id)) continue;
            String type = kind(q), concept = q.optString("concept");
            boolean target = focus.containsKey(id), phase = chapters.contains(q.optInt("ch"));
            boolean key = q.optBoolean("key"), inClass = classroom.contains(id);
            int tier = q.optInt("priority");
            if (tier <= 0) tier = key ? 2 : 1;
            boolean high = tier == 3 || key || inClass;
            int priority = exam ? tier * 45 + (key ? 24 : 0) : tier * 8;
            double jitter = tie(date + "|" + id);
            JSONObject r = records.optJSONObject(id);
            if (r != null) {
                boolean finalReview = endgame && high &&
                        (inClass || ChronoUnit.DAYS.between(local(r.optLong("time")),today) >= 2);
                long review = r.optLong("due");
                if (review > now && !finalReview) continue;
                boolean weak = weak(r);
                // Sibling burying: avoid testing a healthy card on the same concept twice in one day.
                if (!endgame && !weak && !concept.isEmpty() && practicedTodayConcepts.contains(concept.trim())) continue;
                int rating = r.optInt("rating");
                long over = Math.max(0,Math.min(14,ChronoUnit.DAYS.between(local(review),today)));
                String why = rating == 0 ? "上次没记住" : rating == 1 ? "上次有点模糊"
                        : weak ? "错后再测" : review <= now ? "到期复习" : "考前回看";
                double elapsedDays = Math.max(0.0, (now - r.optLong("time")) / MS_PER_DAY);
                double rNow = retrievability(elapsedDays, stability(r));
                double score = (weak ? 500 : 0) + (2-rating)*75 + Math.min(r.optInt("misses"),6)*12
                        + over*30 + priority + (phase ? 35 : 0) + (endgame && inClass ? 270 : 0)
                        + (1.0 - rNow) * 260.0 + jitter;
                due.add(new Candidate(q,score,why,weak ? "weak" : "due",cost(q,timing,true)));
                continue;
            }
            boolean related = weakConcepts.contains(concept);
            double score = priority + WEIGHTS[GOALS.indexOf(goal)][KINDS.indexOf(type)] + jitter*12;
            if (first.contains(id)) score += 15;
            if (phase) score += 200;
            if (related) score += 155;
            else if (knownConcepts.contains(concept)) score -= 85;
            if (target) score = 1100 - focus.get(id);
            if (quickStart && type.equals("cloze") && !apply) score += exam && !endgame ? 1000 : 60;
            if (brief && exam && inClass && !quickStart) score += 1200;
            if (near && high) score += 80;
            if (endgame && inClass) score += 500;
            String why = target ? (inClass ? "课堂原题" : "阶段必练") : related ? "同考点换问法"
                    : endgame ? "考前重点" : phase ? "本阶段新题" : key ? "重点新题"
                    : apply ? "解题训练" : "尚未练过";
            Candidate candidate = new Candidate(q,score,why,inClass ? "classroom" : type,cost(q,timing,false));
            if (endgame && !high && !related && !target) fallback.add(candidate);
            else fresh.add(candidate);
            if (exam && inClass) untried = true;
        }
        int minSec = Integer.MAX_VALUE;
        Comparator<Candidate> rank = Comparator.comparingDouble((Candidate c) -> c.score).reversed()
                .thenComparing(c -> c.id);
        for (List<Candidate> bucket : Arrays.asList(due,fresh,fallback)) {
            bucket.sort(rank);
            for (Candidate c : bucket) minSec = Math.min(minSec,c.seconds);
        }

        // Reserve time for overdue work, even when the first item is a long written exercise.
        double share = endgame && !untried ? 1 : goal.equals("memory") ? 0.7 : 0.52;
        Candidate top = null;
        for (Candidate c : due) if (c.seconds <= chosen.remaining) { top = c; break; }
        double reserved = Math.max(Math.max(0,chosen.remaining)*share, top == null ? 0 : top.seconds);
        if (brief && exam && !endgame && !untried && !quickStart && !recentMath) {
            for (Candidate c : fresh) {
                if (!c.math || !focus.containsKey(c.id) || c.seconds > chosen.remaining) continue;
                if (top != null && top.section.equals("weak")) chosen.add(top);
                if (c.seconds <= chosen.remaining) chosen.add(c);
                break;
            }
        }
        chosen.fill(due,reserved,false,Integer.MAX_VALUE);
        int limit = apply ? Math.max(1,minutes/6) : exam && focus.size() > 5 ? 2 : 1;
        chosen.fill(fresh,chosen.remaining,true,limit);
        chosen.fill(due,chosen.remaining,false,Integer.MAX_VALUE);
        chosen.fill(fresh,chosen.remaining,false,Integer.MAX_VALUE);
        if (chosen.ids.isEmpty() && !anyDone) chosen.fill(fallback,chosen.remaining,true,Integer.MAX_VALUE);
        int postponed = 0;
        for (Candidate c : due) if (!chosen.ids.contains(c.id)) postponed++;
        return json("date",date, "minutes",minutes, "items",chosen.items(), "waiting",due.size(),
                "postponed",postponed, "minSec",minSec == Integer.MAX_VALUE ? JSONObject.NULL : minSec,
                "poolSize",pool.size());
    }

    /** Short optional drills prioritize due questions while leaving one slot for an unseen card. */
    public static List<String> group(List<JSONObject> pool, JSONObject records, int size,
            JSONArray first, Collection<String> avoid, long now) {
        Map<String,Integer> starters = positions(first);
        Map<String,Double> scores = new HashMap<>();
        List<String> ranked = new ArrayList<>();
        Set<String> fresh = new HashSet<>(), due = new HashSet<>();
        for (JSONObject q : pool) {
            String id = q.optString("id");
            JSONObject r = records == null ? null : records.optJSONObject(id);
            boolean excluded = avoid != null && avoid.contains(id);
            if (r != null && r.optLong("due") <= now) due.add(id);
            if (r == null && !excluded) fresh.add(id);
            double dueTie = 0.0;
            if (r != null && due.contains(id)) {
                double elapsedDays = Math.max(0.0, (now - r.optLong("time")) / MS_PER_DAY);
                dueTie = retrievability(elapsedDays, stability(r)) * 0.5;
            }
            double score = excluded ? 100 : r != null ? (due.contains(id) ? 0 : 7) + r.optInt("rating") + dueTie
                    : starters.containsKey(id) ? 3 + starters.get(id)/(first.length()+1.0)
                    : q.optBoolean("key") ? 5 : 6;
            scores.put(id,score);
            ranked.add(id);
        }
        Collections.shuffle(ranked);
        ranked.sort(Comparator.comparingDouble(scores::get));
        List<String> result = new ArrayList<>(ranked.subList(0,Math.max(0,Math.min(size,ranked.size()))));
        if (size >= 3 && result.size() == size && due.containsAll(result)) {
            for (String id : ranked) if (fresh.contains(id)) { result.set(size-1,id); break; }
        }
        return result;
    }
}
