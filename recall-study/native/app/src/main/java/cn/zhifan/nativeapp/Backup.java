package cn.zhifan.nativeapp;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Reads and writes the same per-course progress file as the web and 1.x clients.
 *  Active queues and UI state are local to each client and never restored. */
final class Backup {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final long MAX_DATE = 8_640_000_000_000_000L;
    private Backup() {}

    static JSONObject export(JSONObject state) {
        try {
            JSONObject result = new JSONObject().put("v",1).put("revision",4).put("goal",15)
                    .put("course",state.getString("course"));
            for (String key : new String[]{"profile","records","days","completedDays"}) {
                JSONObject value = state.optJSONObject(key);
                result.put(key, value == null ? new JSONObject() : value);
            }
            JSONObject notes = state.optJSONObject("notes");
            if (notes != null && notes.length() > 0) result.put("notes", notes);
            JSONObject timing = state.optJSONObject("timing");
            if (timing != null && timing.length() > 0) result.put("timing", timing);
            JSONObject wrongBook = state.optJSONObject("wrongBook");
            if (wrongBook != null && wrongBook.length() > 0) result.put("wrongBook", wrongBook);
            JSONArray saved = state.optJSONArray("saved");
            result.put("saved", saved == null ? new JSONArray() : saved);
            // Capture a stable snapshot before handing it to a document picker or worker thread.
            String text=result.toString();
            checkSize(text);
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new IllegalArgumentException("学习记录不完整，未能生成备份。", e);
        }
    }

    private static void checkSize(String text) {
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("请选择学习记录文件。");
        if (text.length() > MAX_BYTES || text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
            throw new IllegalArgumentException("学习记录上限为 5 MiB，请确认选择的是进度备份。");
    }

    private static boolean number(Object value, long limit) {
        if (!(value instanceof Number)) return false;
        Number n = (Number)value;
        return n.longValue() >= 0 && n.longValue() <= limit && n.doubleValue() == n.longValue();
    }

    private static boolean decimal(Object value, double min, double max) {
        if (!(value instanceof Number)) return false;
        double v = ((Number)value).doubleValue();
        return Double.isFinite(v) && v >= min && v <= max;
    }

    private static JSONObject record(JSONObject raw) throws JSONException {
        if (raw == null || !number(raw.opt("rating"),2) || !number(raw.opt("stage"),5)
                || !number(raw.opt("time"),MAX_DATE) || !number(raw.opt("due"),MAX_DATE))
            throw new IllegalArgumentException("备份中的评分、复习阶段或时间无效。");
        JSONObject clean = new JSONObject();
        for (String k : new String[]{"rating","stage","time","due"}) clean.put(k,raw.optLong(k));
        for (String k : new String[]{"misses","clean","lastMiss"}) {
            if (number(raw.opt(k),k.equals("lastMiss") ? MAX_DATE : Integer.MAX_VALUE-1))
                clean.put(k,raw.optLong(k));
        }
        if (raw.has("d")) {
            if (!decimal(raw.opt("d"), 1.0, 10.0))
                throw new IllegalArgumentException("备份中的难度参数无效。");
            clean.put("d", raw.optDouble("d"));
        }
        if (raw.has("s")) {
            if (!decimal(raw.opt("s"), 0.01, 36500.0))
                throw new IllegalArgumentException("备份中的记忆稳定性参数无效。");
            clean.put("s", raw.optDouble("s"));
        }
        return clean;
    }

    static JSONObject parse(String text,JSONObject bank,Set<String> validIds) throws Exception {
        checkSize(text);
        JSONObject raw;
        try {
            raw=BankIO.object(text.charAt(0)=='\ufeff' ? text.substring(1) : text);
        } catch (Exception e) {
            throw new IllegalArgumentException("无法读取学习记录，请选择完整的 JSON 备份。", e);
        }
        JSONArray favorites=raw.optJSONArray("saved");
        JSONObject sourceRecords=raw.optJSONObject("records"), sourceDays=raw.optJSONObject("days");
        int goal=raw.optInt("goal");
        if (!number(raw.opt("v"),1) || raw.optInt("v")!=1 || !number(raw.opt("goal"),50)
                || !(goal==5 || goal==10 || goal==15 || goal==20 || goal==30 || goal==50)
                || favorites==null || sourceRecords==null || sourceDays==null)
            throw new IllegalArgumentException("请选择知返导出的学习记录。若要导入题库，请进入「我的题库」。");
        if (!bank.getString("id").equals(raw.opt("course")))
            throw new IllegalArgumentException("这份记录属于另一门课，请先切换到对应题库。");

        JSONObject records=new JSONObject(), days=new JSONObject(), completed=new JSONObject();
        JSONArray saved=new JSONArray();
        Set<String> seen=new HashSet<>();
        for (int i=0;i<favorites.length();i++) {
            String id=favorites.optString(i);
            if (favorites.opt(i) instanceof String && validIds.contains(id) && seen.add(id)) saved.put(id);
        }
        for (String id : (Iterable<String>)sourceRecords::keys)
            if (validIds.contains(id)) records.put(id,record(sourceRecords.optJSONObject(id)));
        JSONObject completedDays=raw.optJSONObject("completedDays");
        for (String date : (Iterable<String>)sourceDays::keys) {
            JSONObject source=sourceDays.optJSONObject(date);
            if (!Planner.validDate(date) || source==null)
                throw new IllegalArgumentException("备份中存在无效的练习日期或当天记录。");
            JSONObject ratings=new JSONObject();
            for (String id : (Iterable<String>)source::keys) {
                if (validIds.contains(id) && number(source.opt(id),2)) ratings.put(id,source.optInt(id));
            }
            if (ratings.length()==0) continue;
            days.put(date,ratings);
            JSONObject evidence=completedDays==null ? null : completedDays.optJSONObject(date);
            if (evidence!=null && number(evidence.opt("total"),ratings.length()) && evidence.optInt("total")>0)
                completed.put(date,new JSONObject().put("total",evidence.optInt("total")));
        }
        if (raw.has("notes") && raw.opt("notes") != JSONObject.NULL && !(raw.opt("notes") instanceof JSONObject))
            throw new IllegalArgumentException("备份中的个人助记格式无效。");
        JSONObject notes = new JSONObject();
        JSONObject rawNotes = raw.optJSONObject("notes");
        if (rawNotes != null) {
            for (String id : (Iterable<String>)rawNotes::keys) {
                if (!validIds.contains(id) || !(rawNotes.opt(id) instanceof String)) continue;
                String note = rawNotes.optString(id).trim();
                if (note.isEmpty()) continue;
                if (note.length() > 300) note = note.substring(0, 300);
                notes.put(id, note);
            }
        }
        if (raw.has("timing") && raw.opt("timing") != JSONObject.NULL && !(raw.opt("timing") instanceof JSONObject))
            throw new IllegalArgumentException("备份中的作答时长记录格式无效。");
        JSONObject timing = new JSONObject();
        JSONObject rawTiming = raw.optJSONObject("timing");
        if (rawTiming != null) {
            for (String key : (Iterable<String>)rawTiming::keys) {
                if (!key.matches("(cloze|terms|math|cards|quiz|judge)_(new|rev)")) continue;
                Object val = rawTiming.opt(key);
                if (decimal(val, 5.0, 600.0)) timing.put(key, Math.round(((Number)val).doubleValue()));
            }
        }
        if (raw.has("wrongBook") && raw.opt("wrongBook") != JSONObject.NULL && !(raw.opt("wrongBook") instanceof JSONObject))
            throw new IllegalArgumentException("备份中的错题本格式无效。");
        boolean hasWrongBook = raw.has("wrongBook") && raw.opt("wrongBook") instanceof JSONObject;
        JSONObject wrongBook = new JSONObject();
        JSONObject rawWrong = raw.optJSONObject("wrongBook");
        if (rawWrong != null) {
            for (String id : (Iterable<String>)rawWrong::keys) {
                if (!validIds.contains(id)) continue;
                JSONObject e = rawWrong.optJSONObject(id);
                if (e == null) continue;
                int streak = Math.max(0, Math.min(Planner.WRONG_GRADUATE_STREAK, e.optInt("streak", 0)));
                boolean mastered = e.optBoolean("mastered") || streak >= Planner.WRONG_GRADUATE_STREAK;
                int misses = Math.max(0, e.optInt("misses", 0));
                long lastWrong = Math.max(0L, Math.min(MAX_DATE, e.optLong("lastWrong", 0L)));
                wrongBook.put(id, new JSONObject()
                        .put("streak", streak)
                        .put("mastered", mastered)
                        .put("misses", misses)
                        .put("lastWrong", lastWrong));
            }
        }
        JSONObject parsed = new JSONObject().put("v",1).put("revision",4).put("course",bank.getString("id"))
                .put("goal",15).put("profile",Planner.config(bank,raw.optJSONObject("profile")))
                .put("saved",saved).put("records",records).put("days",days)
                .put("completedDays",completed).put("notes",notes).put("timing",timing)
                .put("wrongBook",wrongBook).put("sets",new JSONObject());
        if (hasWrongBook) parsed.put("wrongSeeded", true);
        return parsed;
    }
}
