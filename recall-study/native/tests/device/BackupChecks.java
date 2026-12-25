package cn.zhifan.nativeapp;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Test on Android's JSON implementation, with synthetic data only. */
public final class BackupChecks {
    private static int count;
    private static final Set<String> IDS = new HashSet<>(Arrays.asList("a","b"));
    private static final String DAY = "2026-12-19";

    private static void test(boolean ok,String name) {
        if (!ok) throw new AssertionError(name);
        count++;
    }
    private static void reject(String raw,JSONObject bank,String name) throws Exception {
        try { Backup.parse(raw,bank,IDS); }
        catch (IllegalArgumentException e) { test(!e.getMessage().isEmpty(),name); return; }
        throw new AssertionError(name);
    }
    public static void check(Context c) throws Exception {
        checkCore();
    }
    public static void checkCore() throws Exception {
        count=0;
        JSONObject bank=new JSONObject("{\"id\":\"sample\",\"topics\":[\"一\",\"二\"]}");
        long time=1_798_000_000_000L;
        JSONObject answer=Planner.answer(null,0,time).put("privateField","ignore");
        JSONObject state=new JSONObject()
                .put("v",1).put("course","sample").put("goal",20).put("revision",4)
                .put("profile",new JSONObject().put("goal","exam").put("minutes",30)
                        .put("date","2027-01-06").put("chapters",new JSONArray("[2,2,3]"))
                        .put("types",new JSONArray("[\"judge\",\"math\",\"invalid\"]")))
                .put("saved",new JSONArray("[\"a\",\"removed\",\"a\"]"))
                .put("records",new JSONObject().put("a",answer).put("removed",new JSONObject()))
                .put("days",new JSONObject().put(DAY,new JSONObject().put("a",0).put("b",1).put("removed",2)))
                .put("completedDays",new JSONObject().put(DAY,new JSONObject().put("total",2)))
                .put("notes",new JSONObject().put("a","  区分 Pb 与 PbO₂  ").put("removed","ignore"))
                .put("timing",new JSONObject().put("cloze_rev",22).put("bad_key",10))
                .put("today",JSONObject.NULL).put("sets",new JSONObject()).put("round",JSONObject.NULL)
                .put("draft","old").put("dailyDraft","old").put("todayMinutes",5);
        JSONObject restored=Backup.parse("\ufeff"+state,bank,IDS);
        test(restored.getInt("v")==1 && restored.getInt("revision")==4,"v1 记录");
        test(restored.getJSONArray("saved").length()==1 && restored.getJSONArray("saved").getString(0).equals("a"),"收藏过滤去重");
        test(restored.getJSONObject("records").length()==1 && restored.getJSONObject("days").getJSONObject(DAY).length()==2,"过滤已删除题号");
        JSONObject p=restored.getJSONObject("profile");
        test(p.getInt("minutes")==30 && p.getString("date").equals("2027-01-06") && p.getString("goal").equals("exam"),"保留计划");
        test(p.getJSONArray("chapters").toString().equals("[2]") && p.getJSONArray("types").length()==2,"范围清理");
        JSONObject r=restored.getJSONObject("records").getJSONObject("a");
        test(r.getLong("time")==time && r.getLong("due")==time+600000 && r.getLong("lastMiss")==time,"毫秒时间戳无截断");
        test(r.has("d") && r.has("s") && r.getDouble("d")>=1.0 && r.getDouble("s")>0,"保留 FSRS 参数");
        test(!r.has("privateField") && !restored.has("dailyDraft") && !restored.has("todayMinutes"),"不恢复其他字段");
        test(restored.getJSONObject("completedDays").getJSONObject(DAY).getInt("total")==2,"完成标记");
        JSONObject exported=Backup.export(restored.put("draft","private"));
        for (String key:new String[]{"sets","today","round","draft","dailyDraft","todayMinutes"})
            test(!exported.has(key),"导出忽略 "+key);
        restored.getJSONObject("records").remove("a");
        JSONObject again=Backup.parse(exported.toString(),bank,IDS);
        test(again.getJSONObject("records").has("a") && again.getJSONObject("sets").length()==0,"导出快照可独立恢复");
        test(again.getJSONObject("records").getJSONObject("a").getDouble("s")==r.getDouble("s"),"FSRS 稳定性往返一致");
        test(again.getJSONObject("notes").length()==1 && again.getJSONObject("notes").getString("a").equals("区分 Pb 与 PbO₂"),"助记往返与去空白过滤");
        test(again.getJSONObject("timing").length()==1 && again.getJSONObject("timing").getInt("cloze_rev")==22,"耗时统计往返与键名过滤");
        // Legacy record without d/s remains accepted.
        JSONObject legacy=new JSONObject().put("rating",2).put("stage",3).put("time",time).put("due",time+86400000L);
        JSONObject legacyState=new JSONObject(state.toString());
        legacyState.getJSONObject("records").put("a",legacy);
        test(!Backup.parse(legacyState.toString(),bank,IDS).getJSONObject("records").getJSONObject("a").has("s"),"兼容无 d/s 的旧记录");
        state.getJSONObject("completedDays").getJSONObject(DAY).put("total",3);
        test(Backup.parse(state.toString(),bank,IDS).getJSONObject("completedDays").length()==0,"过滤不完整完成标记");
        state.remove("completedDays");
        state.remove("profile");
        test(Backup.parse(state.toString(),bank,IDS).getJSONObject("profile").getString("goal").equals("memory"),"兼容旧备份");
        reject(state.toString()+state,bank,"拒绝多个对象");
        reject(state.toString(),new JSONObject().put("id","other"),"拒绝跨课程恢复");
        reject(state.put("v",2).toString(),bank,"拒绝未知版本");
        state.put("v",1);
        reject(state.put("goal","20").toString(),bank,"拒绝非法目标");
        state.put("goal",15);
        answer.put("stage",6);
        reject(state.toString(),bank,"拒绝非法复习阶段");
        answer.put("stage",0).put("time","123");
        reject(state.toString(),bank,"拒绝字符串时间");
        answer.put("time",time).put("rating",1.5);
        reject(state.toString(),bank,"拒绝非法评分");
        answer.put("rating",0);
        answer.put("d",11.0);
        reject(state.toString(),bank,"拒绝越界难度参数");
        answer.put("d",5.0).put("s",-1.0);
        reject(state.toString(),bank,"拒绝越界稳定性参数");
        answer.put("s",1.5);
        state.put("notes","bad");
        reject(state.toString(),bank,"拒绝非法助记格式");
        state.remove("notes");
        test(Backup.parse(state.toString(),bank,IDS).getJSONObject("notes").length()==0,"兼容无助记旧备份");
        state.getJSONObject("days").put("2027-02-29",new JSONObject());
        reject(state.toString(),bank,"拒绝非法日期");
        System.out.println("BackupChecks: "+count+" passed");
    }
}
