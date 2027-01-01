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
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Adaptive planner for the shared course and v1 progress formats. Dates are learner-local. */
public final class Planner {
    private Planner() {}

    private static final int[] INTERVALS = {1, 3, 7, 14, 30};
    private static final double[] LEGACY_STABILITY = {0.5, 1.5, 3.7, 7.5, 15.0, 30.0};
    private static final Pattern CHAPTER_PREFIX = Pattern.compile(
            "^\\s*第\\s*(\\d+|[一二三四五六七八九十百零两]+)\\s*章(?:\\s*[:：·、.．\\-—]\\s*|\\s+|$)");

    private static int chineseDigit(char c) {
        switch (c) {
            case '零': return 0;
            case '一': return 1;
            case '二': case '两': return 2;
            case '三': return 3;
            case '四': return 4;
            case '五': return 5;
            case '六': return 6;
            case '七': return 7;
            case '八': return 8;
            case '九': return 9;
            default: return -1;
        }
    }

    private static int parseChapterNum(String token) {
        if (token == null || token.isEmpty()) return -1;
        if (Character.isDigit(token.charAt(0))) {
            try {
                int v = Integer.parseInt(token);
                return v > 0 ? v : -1;
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        boolean hasUnit = false;
        int total = 0, current = 0;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c == '百') {
                hasUnit = true;
                total += (current == 0 ? 1 : current) * 100;
                current = 0;
            } else if (c == '十') {
                hasUnit = true;
                total += (current == 0 ? 1 : current) * 10;
                current = 0;
            } else {
                int d = chineseDigit(c);
                if (d < 0) return -1;
                current = d;
            }
        }
        if (hasUnit) {
            int result = total + current;
            return result > 0 ? result : -1;
        }
        if (token.length() == 1) return current > 0 ? current : -1;
        int positional = 0;
        for (int i = 0; i < token.length(); i++) {
            int d = chineseDigit(token.charAt(i));
            if (d < 0) return -1;
            positional = positional * 10 + d;
        }
        return positional > 0 ? positional : -1;
    }

    public static String chapterTag(int ch, String rawTitle) {
        String trimmed = rawTitle == null ? "" : rawTitle.trim();
        Matcher m = CHAPTER_PREFIX.matcher(trimmed);
        int displayCh = ch;
        if (m.find()) {
            int parsed = parseChapterNum(m.group(1));
            if (parsed > 0) displayCh = parsed;
        }
        return "第 " + displayCh + " 章";
    }

    public static String chapterTag(JSONObject bank, int ch) {
        JSONArray topics = bank == null ? null : bank.optJSONArray("topics");
        String rawTitle = topics != null && ch >= 1 && ch <= topics.length() ? topics.optString(ch - 1) : "";
        return chapterTag(ch, rawTitle);
    }

    public static String chapterLabel(int ch, String rawTitle, String sep) {
        String trimmed = rawTitle == null ? "" : rawTitle.trim();
        Matcher m = CHAPTER_PREFIX.matcher(trimmed);
        int displayCh = ch;
        String clean = trimmed;
        if (m.find()) {
            int parsed = parseChapterNum(m.group(1));
            if (parsed > 0) displayCh = parsed;
            clean = trimmed.substring(m.end()).trim();
        }
        if (clean.isEmpty()) return "第 " + displayCh + " 章";
        return "第 " + displayCh + " 章" + (sep == null ? " " : sep) + clean;
    }

    public static String formatCountdown(long remainingMs) {
        if (remainingMs <= 0L) return "00:00:00";
        long totalSec = remainingMs / 1000L;
        long days = totalSec / 86400L;
        long hours = (totalSec % 86400L) / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (days > 0L) {
            return String.format(java.util.Locale.US, "%d天 %02d:%02d:%02d", days, hours, mins, secs);
        }
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", hours, mins, secs);
    }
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

    public static String goalTagline(String goal) {
        if ("exam".equals(goal)) return "重点与红星优先 · 留存目标 93%–95% · 考前自动收口防漏";
        if ("apply".equals(goal)) return "计算/选判实战优先 · 实时解题计时 · 闭卷少提示 + 错题变式追击";
        return "稳健 FSRS 间隔 · 留存目标 90% · 熟卡长周期 + 变式防背题面";
    }

    public static double targetRetention(String goal, long daysLeft) {
        if ("exam".equals(goal)) return (daysLeft >= 0 && daysLeft <= 5) ? 0.95 : 0.93;
        if ("apply".equals(goal)) return 0.91;
        return 0.90;
    }

    public static int modeLearnVariantProbeLimit(String goal) {
        if ("apply".equals(goal)) return 3;
        if ("exam".equals(goal)) return 1;
        return 2;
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

    /** Picks 1-2 recently learned cards from the same chapter for cross-batch interleaved rollback. */
    public static List<String> chapterRollbackCards(JSONObject bank, JSONObject state, int chapter,
            Collection<String> excludeIds, int limit, long now) {
        if (bank == null || state == null || chapter <= 0 || limit <= 0) return Collections.emptyList();
        LocalDate today = local(now);
        String date = today.toString();
        JSONObject records = obj(state, "records");
        Set<String> excluded = excludeIds == null ? Collections.emptySet() : new HashSet<>(excludeIds);
        Set<String> todayNew = new HashSet<>();
        if (date.equals(state.optString("date"))) {
            JSONArray arr = state.optJSONArray("todayLearned");
            if (arr != null) for (int i = 0; i < arr.length(); i++) todayNew.add(arr.optString(i));
        }
        List<String> candidates = new ArrayList<>();
        Map<String, JSONObject> recMap = new HashMap<>();
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray data = arr(bank, part);
            for (int i = 0; i < data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q == null || q.optBoolean("extra") || q.optInt("ch") != chapter) continue;
                String id = q.optString("id");
                if (id.isEmpty() || excluded.contains(id) || recMap.containsKey(id)) continue;
                JSONObject r = records.optJSONObject(id);
                if (r == null) continue;
                long ageMs = now - r.optLong("time");
                if (ageMs < 0 || ageMs > MS_PER_DAY) continue;
                if (r.optInt("clean") > 1) continue;
                recMap.put(id, r);
                candidates.add(id);
            }
        }
        candidates.sort((aId, bId) -> {
            JSONObject ra = recMap.get(aId), rb = recMap.get(bId);
            boolean wa = ra.optInt("rating") < 2 || ra.optInt("misses") > 0;
            boolean wb = rb.optInt("rating") < 2 || rb.optInt("misses") > 0;
            if (wa != wb) return Boolean.compare(wb, wa);
            boolean ta = todayNew.contains(aId) || today.equals(local(ra.optLong("time")));
            boolean tb = todayNew.contains(bId) || today.equals(local(rb.optLong("time")));
            if (ta != tb) return Boolean.compare(tb, ta);
            int cmpS = Double.compare(stability(ra), stability(rb));
            if (cmpS != 0) return cmpS;
            int cmpT = Long.compare(ra.optLong("time"), rb.optLong("time"));
            if (cmpT != 0) return cmpT;
            return aId.compareTo(bId);
        });
        return candidates.size() > limit ? new ArrayList<>(candidates.subList(0, limit)) : candidates;
    }

    /** Returns all valid cards newly learned today (weak/missed first, no 8-card cap). */
    public static List<String> todayLearned(JSONObject bank, JSONObject state, long now) {
        if (bank == null || state == null) return Collections.emptyList();
        String date = local(now).toString();
        if (!date.equals(state.optString("date"))) return Collections.emptyList();
        JSONArray raw = state.optJSONArray("todayLearned");
        if (raw == null || raw.length() == 0) return Collections.emptyList();
        Map<String, JSONObject> lookup = new HashMap<>();
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray data = arr(bank, part);
            for (int i = 0; i < data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q != null && !q.optBoolean("extra") && !q.optString("id").isEmpty()) {
                    lookup.put(q.optString("id"), q);
                }
            }
        }
        JSONObject records = obj(state, "records"), done = obj(obj(state, "days"), date);
        List<String> ids = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < raw.length(); i++) {
            String id = raw.optString(i);
            if (!id.isEmpty() && lookup.containsKey(id) && seen.add(id)) ids.add(id);
        }
        List<String> weakNew = new ArrayList<>(), solidNew = new ArrayList<>();
        for (String id : ids) {
            JSONObject r = records.optJSONObject(id);
            boolean isWeak = done.optInt(id, 2) < 2 || (r != null && (r.optInt("rating") < 2 || r.optInt("misses") > 0));
            if (isWeak) weakNew.add(id);
            else solidNew.add(id);
        }
        weakNew.addAll(solidNew);
        return weakNew;
    }

    /** Short bedtime review prioritizing today's newly learned weak cards, other weak cards, today's new cards, then high-risk items. */
    public static List<String> bedtime(JSONObject bank, JSONObject state, long now) {
        if (bank == null || state == null) return Collections.emptyList();
        LocalDate today = local(now);
        String date = today.toString();
        JSONObject p = config(bank, state.optJSONObject("profile"));
        Map<String, JSONObject> pool = pool(bank, p);
        JSONObject records = obj(state, "records"), done = obj(obj(state, "days"), date);
        JSONObject timing = state.optJSONObject("timing");
        long tomorrowEnd = today.plusDays(2).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        List<String> todayNewList = todayLearned(bank, state, now);
        Set<String> todayNewSet = new HashSet<>(todayNewList);

        List<String> todayNewWeak = new ArrayList<>(), todayNewSolid = new ArrayList<>();
        for (String id : todayNewList) {
            if (!pool.containsKey(id)) continue;
            JSONObject r = records.optJSONObject(id);
            boolean isWeak = done.optInt(id, 2) < 2 || (r != null && (r.optInt("rating") < 2 || r.optInt("misses") > 0));
            if (isWeak) todayNewWeak.add(id);
            else todayNewSolid.add(id);
        }

        List<String> todayWeak = new ArrayList<>();
        for (String id : (Iterable<String>) done::keys) {
            if (pool.containsKey(id) && done.optInt(id, 2) < 2 && !todayNewSet.contains(id)) todayWeak.add(id);
        }
        todayWeak.sort(Comparator.comparingInt((String id) -> done.optInt(id, 2)).thenComparing(id -> id));

        LinkedHashSet<String> picked = new LinkedHashSet<>();
        int spent = 0;
        for (String id : todayNewWeak) {
            if (picked.size() >= 8) break;
            picked.add(id);
            spent += cost(pool.get(id), timing, true);
        }
        for (String id : todayWeak) {
            if (picked.size() >= 8) break;
            if (picked.add(id)) spent += cost(pool.get(id), timing, true);
        }
        for (String id : todayNewSolid) {
            if (picked.size() >= 8) break;
            if (picked.size() >= 5 && spent >= 300) break;
            if (picked.add(id)) spent += cost(pool.get(id), timing, true);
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

    private static int recallGrade(JSONObject last, boolean assisted, int elapsedSec, int expectedSec, boolean apply) {
        if (assisted) return 2;
        if (elapsedSec >= 2 && elapsedSec <= 180 && expectedSec > 0) {
            if (elapsedSec <= Math.max(4, Math.round(expectedSec * 0.35))
                    && (last == null || last.optInt("misses") == 0 || last.optInt("clean") >= 1)) {
                return 4;
            }
            double slowFactor = apply ? 1.45 : 1.8;
            if (elapsedSec >= Math.max(apply ? 18 : 25, Math.round(expectedSec * slowFactor))) {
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
        String goal = "memory";
        boolean exam = false;
        long daysLeft = -1;
        if (bank != null) {
            JSONObject active = stage(bank, profile, today.toString());
            goal = active.optString("goal", "memory");
            if ("exam".equals(goal) && !active.isNull("left")) {
                exam = true;
                daysLeft = active.optLong("left", -1);
            }
        }
        boolean apply = "apply".equals(goal);
        double targetR = targetRetention(goal, daysLeft);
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
                int g = recallGrade(last, assisted, elapsedSec, expectedSec, apply);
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
                    int g = recallGrade(last, assisted, elapsedSec, expectedSec, apply);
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

    /** First-time entry into FSRS after passing a learn-batch quiz (no Easy-jump on immediate recall). */
    public static JSONObject answerLearned(int rating, long now,
            JSONObject bank, JSONObject profile, boolean assisted, boolean hadMiss) {
        if (rating < 0 || rating > 2) throw new IllegalArgumentException("评分应为 0、1 或 2");
        if (rating < 2) {
            return answer(null, rating, now, bank, profile, assisted, -1, 0);
        }
        LocalDate today = local(now);
        long tomorrow = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        if (hadMiss) {
            return json("stage",0, "due",tomorrow, "rating",2, "time",now,
                    "lastMiss",now, "misses",1, "clean",0,
                    "d",round2(initDifficulty(2)), "s",0.9);
        }
        double newD = initDifficulty(assisted ? 2 : 3);
        double newS = assisted ? 1.0 : FSRS_W[1];
        return json("stage",1, "due",tomorrow, "rating",2, "time",now,
                "lastMiss",0L, "misses",0, "clean",1,
                "d",round2(newD), "s",round2(newS));
    }

    /** Card explicitly marked as already known during chapter learning (longer initial interval, exam-capped). */
    public static JSONObject answerKnown(long now, JSONObject bank, JSONObject profile) {
        LocalDate today = local(now);
        String goal = "memory";
        boolean exam = false;
        long daysLeft = -1;
        if (bank != null) {
            JSONObject active = stage(bank, profile, today.toString());
            goal = active.optString("goal", "memory");
            if ("exam".equals(goal) && !active.isNull("left")) {
                exam = true;
                daysLeft = active.optLong("left", -1);
            }
        }
        double targetR = targetRetention(goal, daysLeft);
        double newD = initDifficulty(4);
        double newS = 6.5;
        int ivl = applyExamCap(intervalDays(newS, targetR), newS, exam, daysLeft);
        long due = today.plusDays(ivl).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return json("stage",stageFromStability(newS, true, false), "due",due, "rating",2, "time",now,
                "lastMiss",0L, "misses",0, "clean",1,
                "d",round2(newD), "s",round2(newS));
    }

    private static int firstPage(JSONObject q) {
        int page = q.optInt("page", 0);
        if (page > 0) return page;
        JSONArray pages = q.optJSONArray("pages");
        if (pages != null) {
            for (int i = 0; i < pages.length(); i++) {
                int p = pages.optInt(i, 0);
                if (p > 0) return p;
            }
        }
        int fromRef = BankIO.extractPage(q.optString("ref"));
        return fromRef > 0 ? fromRef : Integer.MAX_VALUE;
    }

    public static boolean isVariant(JSONObject q) {
        return q != null && (q.optBoolean("variant") || q.optString("sourceType").contains("变式"));
    }

    public static boolean hasVariants(JSONObject bank) {
        if (bank == null) return false;
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray data = arr(bank, part);
            for (int i = 0; i < data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q != null && !q.optBoolean("extra") && isVariant(q)) return true;
            }
        }
        return false;
    }

    public static final String LEARN_CONCEPT = "concept";
    public static final String LEARN_KEY = "key";
    public static final String LEARN_FULL = "full";

    public static String normalizeLearnMode(String mode) {
        if (LEARN_CONCEPT.equals(mode)) return LEARN_CONCEPT;
        if (LEARN_KEY.equals(mode)) return LEARN_KEY;
        return LEARN_FULL;
    }

    public static String learnModeLabel(String mode) {
        String m = normalizeLearnMode(mode);
        if (LEARN_CONCEPT.equals(m)) return "极速考点";
        if (LEARN_KEY.equals(m)) return "重点精学";
        return "完整主干";
    }

    public static String learnModeDesc(String mode, boolean includeVariants) {
        String m = normalizeLearnMode(mode);
        if (LEARN_CONCEPT.equals(m)) return "每考点精选 1 道核心代表题，考前速通全章";
        if (LEARN_KEY.equals(m)) return "仅筛选标星重点主干题（★），聚焦核心得分点";
        return includeVariants ? "主干卡与派生变式卡全部逐张浏览" : "包含各章全部非变式主干题，小测与复习自动穿插变式";
    }

    private static int representativeKindRank(JSONObject q) {
        String k = kind(q);
        if ("math".equals(k)) return 5;
        if ("cards".equals(k)) return 4;
        if ("cloze".equals(k)) return 3;
        if ("terms".equals(k)) return 2;
        return 1;
    }

    private static JSONObject pickRepresentative(List<JSONObject> cluster, Map<JSONObject, Integer> origIndex) {
        JSONObject best = cluster.get(0);
        for (int i = 1; i < cluster.size(); i++) {
            JSONObject cur = cluster.get(i);
            boolean bk = best.optBoolean("key"), ck = cur.optBoolean("key");
            if (ck != bk) {
                if (ck) best = cur;
                continue;
            }
            int bp = best.optInt("priority", bk ? 2 : 1);
            int cp = cur.optInt("priority", ck ? 2 : 1);
            if (cp != bp) {
                if (cp > bp) best = cur;
                continue;
            }
            int br = representativeKindRank(best), cr = representativeKindRank(cur);
            if (cr != br) {
                if (cr > br) best = cur;
                continue;
            }
            int bpg = firstPage(best), cpg = firstPage(cur);
            if (cpg != bpg) {
                if (cpg < bpg) best = cur;
                continue;
            }
            if (origIndex.get(cur) < origIndex.get(best)) best = cur;
        }
        return best;
    }

    private static Set<String> learnedChapterConcepts(JSONObject bank, JSONObject records, int chapter) {
        Set<String> learned = new HashSet<>();
        if (bank == null || records == null || chapter <= 0) return learned;
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray data = arr(bank, part);
            for (int i = 0; i < data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q == null || q.optBoolean("extra") || q.optInt("ch") != chapter) continue;
                String id = q.optString("id");
                if (id.isEmpty() || !records.has(id)) continue;
                String concept = q.optString("concept").trim();
                if (!concept.isEmpty()) learned.add(concept);
            }
        }
        return learned;
    }

    private static boolean isCardLearnedInMode(JSONObject q, JSONObject records, String mode, Set<String> learnedConcepts) {
        if (q == null || records == null) return false;
        String id = q.optString("id");
        if (!id.isEmpty() && records.has(id)) return true;
        if (LEARN_CONCEPT.equals(mode) && learnedConcepts != null) {
            String concept = q.optString("concept").trim();
            return !concept.isEmpty() && learnedConcepts.contains(concept);
        }
        return false;
    }

    /** Chapter cards ordered by slide page / original order with same-concept items grouped together. */
    public static List<JSONObject> chapterCards(JSONObject bank, int chapter, boolean keyOnly) {
        return chapterCards(bank, chapter, keyOnly ? LEARN_KEY : LEARN_FULL, true);
    }

    public static List<JSONObject> chapterCards(JSONObject bank, int chapter, boolean keyOnly, boolean includeVariants) {
        return chapterCards(bank, chapter, keyOnly ? LEARN_KEY : LEARN_FULL, includeVariants);
    }

    public static List<JSONObject> chapterCards(JSONObject bank, int chapter, String mode, boolean includeVariants) {
        if (bank == null || chapter <= 0) return Collections.emptyList();
        String m = normalizeLearnMode(mode);
        boolean keyOnly = LEARN_KEY.equals(m);
        boolean conceptOnly = LEARN_CONCEPT.equals(m);
        boolean allowVariants = !conceptOnly && includeVariants;
        List<JSONObject> allRaw = new ArrayList<>();
        Map<JSONObject, Integer> origIndex = new HashMap<>();
        int idx = 0;
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray data = arr(bank, part);
            for (int i = 0; i < data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q == null || q.optBoolean("extra") || q.optString("id").isEmpty()) continue;
                if (q.optInt("ch") != chapter) continue;
                if (keyOnly && !q.optBoolean("key")) continue;
                allRaw.add(q);
                origIndex.put(q, idx++);
            }
        }
        List<JSONObject> raw = allRaw;
        if (!allowVariants) {
            List<JSONObject> coreOnly = new ArrayList<>();
            for (JSONObject q : allRaw) if (!isVariant(q)) coreOnly.add(q);
            if (!coreOnly.isEmpty()) raw = coreOnly;
        }
        raw.sort((x, y) -> {
            int px = firstPage(x), py = firstPage(y);
            if (px != py) return Integer.compare(px, py);
            return Integer.compare(origIndex.get(x), origIndex.get(y));
        });
        Map<String, List<JSONObject>> byConcept = new HashMap<>();
        for (JSONObject q : raw) {
            String concept = q.optString("concept").trim();
            if (!concept.isEmpty()) {
                byConcept.computeIfAbsent(concept, k -> new ArrayList<>()).add(q);
            }
        }
        List<JSONObject> ordered = new ArrayList<>(raw.size());
        Set<String> emittedConcepts = new HashSet<>();
        for (JSONObject q : raw) {
            String concept = q.optString("concept").trim();
            if (concept.isEmpty()) {
                ordered.add(q);
            } else if (emittedConcepts.add(concept)) {
                List<JSONObject> cluster = byConcept.get(concept);
                if (conceptOnly) ordered.add(pickRepresentative(cluster, origIndex));
                else ordered.addAll(cluster);
            }
        }
        return ordered;
    }

    /** Packs ordered cards into ~5-card elastic batches (4-7) without splitting concepts unnecessarily. */
    public static List<List<JSONObject>> chapterBatches(List<JSONObject> orderedCards) {
        if (orderedCards == null || orderedCards.isEmpty()) return Collections.emptyList();
        List<List<JSONObject>> units = new ArrayList<>();
        int i = 0;
        while (i < orderedCards.size()) {
            JSONObject first = orderedCards.get(i);
            String concept = first.optString("concept").trim();
            if (concept.isEmpty()) {
                List<JSONObject> single = new ArrayList<>(1);
                single.add(first);
                units.add(single);
                i++;
                continue;
            }
            List<JSONObject> cluster = new ArrayList<>();
            while (i < orderedCards.size() && concept.equals(orderedCards.get(i).optString("concept").trim())) {
                cluster.add(orderedCards.get(i));
                i++;
            }
            if (cluster.size() <= 7) {
                units.add(cluster);
            } else {
                for (int j = 0; j < cluster.size(); j += 5) {
                    units.add(new ArrayList<>(cluster.subList(j, Math.min(cluster.size(), j + 5))));
                }
            }
        }
        List<List<JSONObject>> batches = new ArrayList<>();
        List<JSONObject> current = new ArrayList<>();
        for (List<JSONObject> unit : units) {
            int combined = current.size() + unit.size();
            if (current.isEmpty() || combined <= 5 || (current.size() < 4 && combined <= 7)) {
                current.addAll(unit);
            } else {
                batches.add(current);
                current = new ArrayList<>(unit);
            }
        }
        if (!current.isEmpty()) batches.add(current);
        if (batches.size() >= 2) {
            List<JSONObject> last = batches.get(batches.size() - 1);
            List<JSONObject> prev = batches.get(batches.size() - 2);
            if (last.size() <= 2 && prev.size() + last.size() <= 7) {
                prev.addAll(last);
                batches.remove(batches.size() - 1);
            }
        }
        return batches;
    }

    /** Returns the next unlearned batch of IDs for a chapter. */
    public static List<String> nextLearnBatch(JSONObject bank, JSONObject records, int chapter, boolean keyOnly) {
        return nextLearnBatch(bank, records, chapter, keyOnly ? LEARN_KEY : LEARN_FULL, true);
    }

    public static List<String> nextLearnBatch(JSONObject bank, JSONObject records, int chapter, boolean keyOnly, boolean includeVariants) {
        return nextLearnBatch(bank, records, chapter, keyOnly ? LEARN_KEY : LEARN_FULL, includeVariants);
    }

    public static List<String> nextLearnBatch(JSONObject bank, JSONObject records, int chapter, String mode, boolean includeVariants) {
        String m = normalizeLearnMode(mode);
        List<JSONObject> all = chapterCards(bank, chapter, m, includeVariants);
        Set<String> learnedConcepts = LEARN_CONCEPT.equals(m) ? learnedChapterConcepts(bank, records, chapter) : null;
        List<JSONObject> unlearned = new ArrayList<>();
        for (JSONObject q : all) {
            if (!isCardLearnedInMode(q, records, m, learnedConcepts)) unlearned.add(q);
        }
        List<List<JSONObject>> batches = chapterBatches(unlearned);
        if (batches.isEmpty()) return Collections.emptyList();
        List<String> ids = new ArrayList<>(batches.get(0).size());
        for (JSONObject q : batches.get(0)) ids.add(q.optString("id"));
        return ids;
    }

    /** Picks up to limit unlearned variant cards sharing a concept with the current learn batch. */
    public static List<String> batchConceptVariants(JSONObject bank, JSONObject records, int chapter,
            Collection<String> batchIds, int limit) {
        if (bank == null || chapter <= 0 || batchIds == null || batchIds.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }
        Set<String> excluded = new HashSet<>(batchIds);
        Set<String> concepts = new HashSet<>();
        List<JSONObject> candidates = new ArrayList<>();
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray data = arr(bank, part);
            for (int i = 0; i < data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q == null || q.optBoolean("extra")) continue;
                String id = q.optString("id");
                if (excluded.contains(id) && !q.optString("concept").trim().isEmpty()) {
                    concepts.add(q.optString("concept").trim());
                }
            }
        }
        if (concepts.isEmpty()) return Collections.emptyList();
        for (String part : new String[]{"cards", "quiz"}) {
            JSONArray data = arr(bank, part);
            for (int i = 0; i < data.length(); i++) {
                JSONObject q = data.optJSONObject(i);
                if (q == null || q.optBoolean("extra") || q.optInt("ch") != chapter) continue;
                String id = q.optString("id");
                if (id.isEmpty() || excluded.contains(id) || !isVariant(q)) continue;
                if (records != null && records.has(id)) continue;
                if (!concepts.contains(q.optString("concept").trim())) continue;
                candidates.add(q);
            }
        }
        candidates.sort((x, y) -> {
            String kx = kind(x), ky = kind(y);
            int rx = (kx.equals("quiz") || kx.equals("judge")) ? 0 : kx.equals("cloze") ? 1 : 2;
            int ry = (ky.equals("quiz") || ky.equals("judge")) ? 0 : ky.equals("cloze") ? 1 : 2;
            if (rx != ry) return Integer.compare(rx, ry);
            int px = x.optInt("priority", x.optBoolean("key") ? 2 : 1);
            int py = y.optInt("priority", y.optBoolean("key") ? 2 : 1);
            if (px != py) return Integer.compare(py, px);
            return x.optString("id").compareTo(y.optString("id"));
        });
        List<String> out = new ArrayList<>();
        Set<String> usedConcepts = new HashSet<>();
        for (JSONObject q : candidates) {
            if (out.size() >= limit) break;
            String c = q.optString("concept").trim();
            if (usedConcepts.add(c)) out.add(q.optString("id"));
        }
        for (JSONObject q : candidates) {
            if (out.size() >= limit) break;
            String id = q.optString("id");
            if (!out.contains(id)) out.add(id);
        }
        return out;
    }

    /** Aggregates per-chapter and course-wide learning progress. */
    public static JSONObject learnProgress(JSONObject bank, JSONObject records, boolean keyOnly) {
        return learnProgress(bank, records, keyOnly ? LEARN_KEY : LEARN_FULL, true);
    }

    public static JSONObject learnProgress(JSONObject bank, JSONObject records, boolean keyOnly, boolean includeVariants) {
        return learnProgress(bank, records, keyOnly ? LEARN_KEY : LEARN_FULL, includeVariants);
    }

    public static JSONObject learnProgress(JSONObject bank, JSONObject records, String mode, boolean includeVariants) {
        String m = normalizeLearnMode(mode);
        JSONArray topics = arr(bank, "topics");
        JSONArray chapterList = new JSONArray();
        int totalAll = 0, learnedAll = 0, unlearnedAll = 0, nextChapter = 0;
        for (int ch = 1; ch <= topics.length(); ch++) {
            List<JSONObject> cards = chapterCards(bank, ch, m, includeVariants);
            Set<String> learnedConcepts = LEARN_CONCEPT.equals(m) ? learnedChapterConcepts(bank, records, ch) : null;
            List<JSONObject> unlearnedCards = new ArrayList<>();
            int learned = 0;
            for (JSONObject q : cards) {
                if (isCardLearnedInMode(q, records, m, learnedConcepts)) learned++;
                else unlearnedCards.add(q);
            }
            int total = cards.size();
            int unlearned = unlearnedCards.size();
            int batchesLeft = unlearned == 0 ? 0 : chapterBatches(unlearnedCards).size();
            totalAll += total;
            learnedAll += learned;
            unlearnedAll += unlearned;
            if (nextChapter == 0 && unlearned > 0) nextChapter = ch;
            chapterList.put(json("ch",ch, "title",topics.optString(ch - 1),
                    "total",total, "learned",learned, "unlearned",unlearned, "batchesLeft",batchesLeft));
        }
        return json("total",totalAll, "learned",learnedAll, "unlearned",unlearnedAll,
                "nextChapter",nextChapter, "chapters",chapterList);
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
                List<Candidate> ordered = ("weak".equals(key) || "due".equals(key) || "examRisk".equals(key))
                        ? interleaveByChapter(entry.getValue()) : entry.getValue();
                for (Candidate c : ordered) {
                    result.put(json("id",c.id, "why",c.why, "section",c.section, "sec",c.seconds));
                }
            }
            return result;
        }
    }

    static Map<String,JSONObject> pool(JSONObject bank, JSONObject profile) {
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
        int goalIdx = GOALS.indexOf(goal);
        if (goalIdx < 0) goalIdx = 1;
        boolean exam = goal.equals("exam"), apply = goal.equals("apply");
        boolean endgame = active.optBoolean("endgame");
        long daysLeft = (exam && !active.isNull("left")) ? active.optLong("left", -1) : -1;
        long examStartMs = (exam && daysLeft >= 0)
                ? today.plusDays(daysLeft).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                : now;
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
        boolean brief = minutes <= 5, anyDone = false;
        int learnedSize = 0, unlearned = 0;
        Set<String> practicedTodayConcepts = new HashSet<>();
        for (String id : (Iterable<String>) done::keys) {
            JSONObject q = pool.get(id);
            if (q == null) continue;
            String c = q.optString("concept").trim();
            if (!c.isEmpty()) practicedTodayConcepts.add(c);
        }
        for (JSONObject q : pool.values()) {
            String id = q.optString("id");
            if (done.has(id)) anyDone = true;
            if (records.optJSONObject(id) != null) learnedSize++;
            else unlearned++;
        }

        // Daily review strictly schedules already-learned cards only, plus same-concept derived variants once learned.
        Set<String> weakLearnedConcepts = new HashSet<>(), matureLearnedConcepts = new HashSet<>();
        for (JSONObject q : pool.values()) {
            JSONObject r = records.optJSONObject(q.optString("id"));
            if (r == null) continue;
            String c = q.optString("concept").trim();
            if (c.isEmpty()) continue;
            if (weak(r)) weakLearnedConcepts.add(c);
            else if (r.optInt("rating") == 2 && r.optInt("clean") >= 2) matureLearnedConcepts.add(c);
        }
        List<Candidate> due = new ArrayList<>(), variantPool = new ArrayList<>();
        for (JSONObject q : pool.values()) {
            String id = q.optString("id");
            if (done.has(id)) continue;
            String concept = q.optString("concept");
            String conceptKey = concept.trim();
            JSONObject r = records.optJSONObject(id);
            if (r == null) {
                if (isVariant(q) && !conceptKey.isEmpty() && !practicedTodayConcepts.contains(conceptKey)) {
                    boolean weakMatch = weakLearnedConcepts.contains(conceptKey);
                    boolean matureMatch = matureLearnedConcepts.contains(conceptKey);
                    boolean allowVariant = exam ? weakMatch : (weakMatch || matureMatch);
                    if (allowVariant) {
                        int tier = q.optInt("priority", q.optBoolean("key") ? 2 : 1);
                        double jitter = tie(date + "|v|" + id);
                        String qKind = kind(q);
                        double applyVarBonus = (apply && ("quiz".equals(qKind) || "judge".equals(qKind) || "math".equals(qKind))) ? 80.0 : 0.0;
                        double vScore = (weakMatch ? 300 : 100) + tier * 20 + applyVarBonus + jitter;
                        String vWhy = apply ? "举一反三 · 实战变式"
                                : weakMatch ? "同考点薄弱 · 换问法巩固"
                                : "防背题面 · 派生变式";
                        variantPool.add(new Candidate(q, vScore, vWhy, "variant", cost(q, timing, false)));
                    }
                }
                continue;
            }
            boolean phase = chapters.contains(q.optInt("ch"));
            boolean key = q.optBoolean("key"), inClass = classroom.contains(id);
            int tier = q.optInt("priority");
            if (tier <= 0) tier = key ? 2 : 1;
            boolean high = tier == 3 || key || inClass;
            int priority = exam ? tier * 45 + (key ? 36 : 0) + (inClass ? 50 : 0) : tier * 8;
            int kindIdx = KINDS.indexOf(kind(q));
            double kindBonus = kindIdx < 0 ? 0.0 : (WEIGHTS[goalIdx][kindIdx] * (apply ? 0.75 : 0.35));
            double leechBonus = (apply && leech(r)) ? 85.0 : 0.0;
            double jitter = tie(date + "|" + id);
            boolean finalReview = endgame && high &&
                    (inClass || ChronoUnit.DAYS.between(local(r.optLong("time")),today) >= 2);
            boolean nearExamRisk = exam && !endgame && daysLeft >= 0 && daysLeft <= 7 && high
                    && ChronoUnit.DAYS.between(local(r.optLong("time")), today) >= 1
                    && expectedRetention(r, examStartMs) < 0.88;
            long review = r.optLong("due");
            if (review > now && !finalReview && !nearExamRisk) continue;
            boolean weak = weak(r);
            // Sibling burying: avoid testing a healthy card on the same concept twice in one day.
            if (!endgame && !weak && !conceptKey.isEmpty() && practicedTodayConcepts.contains(conceptKey)) continue;
            int rating = r.optInt("rating");
            long over = Math.max(0,Math.min(14,ChronoUnit.DAYS.between(local(review),today)));
            boolean pulledForExam = review > now && (nearExamRisk || finalReview);
            String why = rating == 0 ? "上次没记住" : rating == 1 ? "上次有点模糊"
                    : weak ? "错后再测" : review <= now ? "到期复习"
                    : pulledForExam && nearExamRisk ? "考前易忘 · 提前巩固" : "考前回看";
            String sectionKey = weak ? "weak" : (pulledForExam && nearExamRisk) ? "examRisk" : "due";
            double elapsedDays = Math.max(0.0, (now - r.optLong("time")) / MS_PER_DAY);
            double rNow = retrievability(elapsedDays, stability(r));
            double score = (weak ? 500 : 0) + (2-rating)*75 + Math.min(r.optInt("misses"),6)*12
                    + over*30 + priority + kindBonus + leechBonus + (phase ? 35 : 0) + (endgame && inClass ? 270 : 0)
                    + (pulledForExam && nearExamRisk ? 140 : 0)
                    + (1.0 - rNow) * 260.0 + jitter;
            due.add(new Candidate(q,score,why,sectionKey,cost(q,timing,true)));
        }
        int minSec = Integer.MAX_VALUE;
        Comparator<Candidate> rank = Comparator.comparingDouble((Candidate c) -> c.score).reversed()
                .thenComparing(c -> c.id);
        due.sort(rank);
        variantPool.sort(rank);
        for (Candidate c : due) minSec = Math.min(minSec,c.seconds);

        chosen.fill(due,chosen.remaining,false,Integer.MAX_VALUE);
        int variantLimit = exam ? 2 : apply ? 4 : 3;
        int variantAdded = 0;
        for (Candidate vc : variantPool) {
            if (variantAdded >= variantLimit || chosen.remaining <= 0) break;
            if (chosen.ids.contains(vc.id) || vc.seconds > chosen.remaining) continue;
            if (chosen.concepts.contains(vc.concept)) continue;
            chosen.add(vc);
            variantAdded++;
        }
        int postponed = 0;
        for (Candidate c : due) if (!chosen.ids.contains(c.id)) postponed++;
        return json("v",2, "date",date, "minutes",minutes, "items",chosen.items(), "waiting",due.size(),
                "postponed",postponed, "minSec",minSec == Integer.MAX_VALUE ? JSONObject.NULL : minSec,
                "poolSize",pool.size(), "learnedSize",learnedSize, "unlearned",unlearned);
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

    /** Mode-specific quick drill queue tailored to exam, memory, or apply goals. */
    public static List<String> modeQuickDrill(JSONObject bank, JSONObject state, String goal, int limit, long now) {
        if (bank == null || limit <= 0) return Collections.emptyList();
        JSONObject safeState = state == null ? new JSONObject() : state;
        JSONObject profile = config(bank, safeState.optJSONObject("profile"));
        Map<String, JSONObject> scopedPool = pool(bank, profile);
        if (scopedPool.isEmpty()) return Collections.emptyList();
        JSONObject records = obj(safeState, "records");
        String date = day(now);
        JSONObject active = stage(bank, profile, date);
        String effGoal = GOALS.contains(goal) ? goal : active.optString("goal", "memory");
        long daysLeft = ("exam".equals(effGoal) && !active.isNull("left")) ? active.optLong("left", -1) : -1;
        long examStartMs = ("exam".equals(effGoal) && daysLeft >= 0)
                ? local(now).plusDays(daysLeft).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                : now;
        Set<String> classroom = positions(arr(obj(bank, "exam"), "classroom")).keySet();

        boolean hasPractical = false;
        if ("apply".equals(effGoal)) {
            for (JSONObject q : scopedPool.values()) {
                String k = kind(q);
                if ("math".equals(k) || "quiz".equals(k) || "judge".equals(k)) {
                    hasPractical = true;
                    break;
                }
            }
        }

        List<String> ids = new ArrayList<>();
        Map<String, Double> scores = new HashMap<>();
        for (JSONObject q : scopedPool.values()) {
            String id = q.optString("id");
            JSONObject r = records.optJSONObject(id);
            String k = kind(q);
            boolean key = q.optBoolean("key");
            boolean inClass = classroom.contains(id);
            double score;
            if ("exam".equals(effGoal)) {
                double ret = r != null ? expectedRetention(r, examStartMs) : 0.0;
                if (r != null) {
                    score = (ret < 0.90 ? 400 : 120) + (1.0 - ret) * 260 + (inClass ? 150 : 0) + (key ? 90 : 0)
                            + (r.optInt("rating", 2) < 2 ? 120 : 0);
                } else {
                    score = (inClass ? 220 : 0) + (key ? 140 : 0) + 20;
                }
            } else if ("apply".equals(effGoal)) {
                boolean practical = "math".equals(k) || "quiz".equals(k) || "judge".equals(k);
                if (hasPractical && !practical) continue;
                int w = "math".equals(k) ? 80 : "quiz".equals(k) ? 60 : "judge".equals(k) ? 45 : 10;
                if (r != null) {
                    boolean weakItem = weak(r);
                    boolean isDue = r.optLong("due", Long.MAX_VALUE) <= now;
                    score = (weakItem ? 420 : isDue ? 280 : 90) + (leech(r) ? 100 : 0) + w;
                } else {
                    score = 180 + w + (key ? 25 : 0);
                }
            } else {
                if (r != null) {
                    double ret = expectedRetention(r, now);
                    boolean isDue = r.optLong("due", Long.MAX_VALUE) <= now;
                    score = (leech(r) ? 500 : 0) + (weak(r) ? 300 : isDue ? 200 : 60) + (1.0 - ret) * 250;
                } else {
                    score = (key ? 25 : 0) + 5;
                }
            }
            scores.put(id, score + tie(date + "|qd|" + effGoal + "|" + id));
            ids.add(id);
        }
        ids.sort(Comparator.comparingDouble((String id) -> scores.get(id)).reversed().thenComparing(id -> id));
        return ids.size() > limit ? new ArrayList<>(ids.subList(0, limit)) : ids;
    }

    public static final int WRONG_GRADUATE_STREAK = 2;

    public static JSONObject wrongBook(JSONObject state) {
        if (state == null) return new JSONObject();
        JSONObject wb = state.optJSONObject("wrongBook");
        if (wb == null) {
            wb = new JSONObject();
            try { state.put("wrongBook", wb); } catch (JSONException ignored) {}
        }
        return wb;
    }

    public static boolean seedWrongBook(JSONObject state, Collection<String> validIds, long now) {
        if (state == null || state.optBoolean("wrongSeeded")) return false;
        JSONObject wb = wrongBook(state);
        JSONObject records = state.optJSONObject("records");
        if (records != null && validIds != null) {
            Iterator<String> keys = records.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                if (!validIds.contains(id) || wb.has(id)) continue;
                JSONObject r = records.optJSONObject(id);
                if (r == null) continue;
                int rating = r.optInt("rating", 2);
                int misses = r.optInt("misses", 0);
                if (rating == 0 || (misses > 0 && rating < 2)) {
                    try {
                        JSONObject entry = new JSONObject()
                                .put("streak", 0)
                                .put("mastered", false)
                                .put("misses", Math.max(1, misses))
                                .put("lastWrong", Math.max(0L, r.optLong("lastMiss", r.optLong("time", now))));
                        wb.put(id, entry);
                    } catch (JSONException ignored) {}
                }
            }
        }
        try { state.put("wrongSeeded", true); } catch (JSONException ignored) {}
        return true;
    }

    public static void updateWrongBook(JSONObject state, String id, int rating, boolean assisted, boolean autoRemove, long now) {
        if (state == null || id == null || id.isEmpty()) return;
        JSONObject wb = wrongBook(state);
        try {
            if (rating == 0) {
                JSONObject e = wb.optJSONObject(id);
                if (e == null) e = new JSONObject();
                e.put("misses", Math.max(0, e.optInt("misses", 0)) + 1);
                e.put("streak", 0);
                e.put("mastered", false);
                e.put("lastWrong", Math.max(0L, now));
                wb.put(id, e);
            } else if (rating == 1) {
                JSONObject e = wb.optJSONObject(id);
                if (e != null) {
                    e.put("streak", 0);
                    e.put("mastered", false);
                }
            } else if (rating == 2) {
                JSONObject e = wb.optJSONObject(id);
                if (e != null && !assisted) {
                    int nextStreak = Math.min(WRONG_GRADUATE_STREAK, Math.max(0, e.optInt("streak", 0)) + 1);
                    if (nextStreak >= WRONG_GRADUATE_STREAK) {
                        if (autoRemove) {
                            wb.remove(id);
                        } else {
                            e.put("streak", WRONG_GRADUATE_STREAK);
                            e.put("mastered", true);
                        }
                    } else {
                        e.put("streak", nextStreak);
                        e.put("mastered", false);
                    }
                }
            }
        } catch (JSONException ignored) {}
    }

    public static int pruneMasteredWrong(JSONObject state) {
        if (state == null) return 0;
        JSONObject wb = state.optJSONObject("wrongBook");
        if (wb == null) return 0;
        List<String> remove = new ArrayList<>();
        Iterator<String> keys = wb.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            JSONObject e = wb.optJSONObject(id);
            if (e != null && e.optBoolean("mastered")) remove.add(id);
        }
        for (String id : remove) wb.remove(id);
        return remove.size();
    }

    public static boolean removeWrong(JSONObject state, String id) {
        if (state == null || id == null || id.isEmpty()) return false;
        JSONObject wb = state.optJSONObject("wrongBook");
        if (wb == null || !wb.has(id)) return false;
        wb.remove(id);
        return true;
    }

    public static void resetWrongItem(JSONObject state, String id, long now) {
        if (state == null || id == null || id.isEmpty()) return;
        JSONObject wb = state.optJSONObject("wrongBook");
        if (wb == null) return;
        JSONObject e = wb.optJSONObject(id);
        if (e == null) return;
        try {
            e.put("streak", 0);
            e.put("mastered", false);
            e.put("lastWrong", Math.max(0L, now));
        } catch (JSONException ignored) {}
    }

    public static List<String> wrongIds(JSONObject state, Collection<String> validIds, boolean masteredOnly, boolean includeFuzzy) {
        if (state == null || validIds == null || validIds.isEmpty()) return Collections.emptyList();
        JSONObject wb = state.optJSONObject("wrongBook");
        JSONObject records = state.optJSONObject("records");
        List<String> wbIds = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (wb != null) {
            Iterator<String> keys = wb.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                if (!validIds.contains(id)) continue;
                JSONObject e = wb.optJSONObject(id);
                if (e == null) continue;
                boolean mastered = e.optBoolean("mastered");
                if (masteredOnly ? mastered : !mastered) {
                    wbIds.add(id);
                    seen.add(id);
                }
            }
        }
        final JSONObject wbRef = wb;
        wbIds.sort((aId, bId) -> {
            JSONObject ea = wbRef == null ? null : wbRef.optJSONObject(aId);
            JSONObject eb = wbRef == null ? null : wbRef.optJSONObject(bId);
            long ta = ea == null ? 0L : ea.optLong("lastWrong", 0L);
            long tb = eb == null ? 0L : eb.optLong("lastWrong", 0L);
            int c = Long.compare(tb, ta);
            if (c != 0) return c;
            int ma = ea == null ? 0 : ea.optInt("misses", 0);
            int mb = eb == null ? 0 : eb.optInt("misses", 0);
            c = Integer.compare(mb, ma);
            return c != 0 ? c : aId.compareTo(bId);
        });
        if (masteredOnly || !includeFuzzy || records == null) return wbIds;

        List<String> fuzzyIds = new ArrayList<>();
        Iterator<String> rKeys = records.keys();
        while (rKeys.hasNext()) {
            String id = rKeys.next();
            if (!validIds.contains(id) || seen.contains(id)) continue;
            JSONObject r = records.optJSONObject(id);
            if (r != null && r.optInt("rating", 2) == 1) {
                fuzzyIds.add(id);
            }
        }
        final JSONObject recRef = records;
        fuzzyIds.sort((aId, bId) -> {
            JSONObject ra = recRef.optJSONObject(aId);
            JSONObject rb = recRef.optJSONObject(bId);
            long ta = ra == null ? 0L : ra.optLong("time", 0L);
            long tb = rb == null ? 0L : rb.optLong("time", 0L);
            int c = Long.compare(tb, ta);
            return c != 0 ? c : aId.compareTo(bId);
        });
        wbIds.addAll(fuzzyIds);
        return wbIds;
    }
}
