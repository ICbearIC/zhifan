package cn.zhifan.nativeapp;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Uses a fixed local calendar so the suite is independent of the device's clock. */
public final class PlannerChecks {
    private static int count;
    private static void test(boolean ok,String label) {
        if (!ok) throw new AssertionError(label);
        count++;
    }
    private static long at(String date) {
        return LocalDate.parse(date).atTime(11,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
    private static List<String> ids(JSONObject plan) throws Exception {
        JSONArray items=plan.getJSONArray("items");
        List<String> result=new ArrayList<>();
        int total=0;
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.getJSONObject(i);
            result.add(item.getString("id"));
            total+=item.getInt("sec");
            if (item.getString("why").isEmpty() || item.getString("section").isEmpty())
                throw new AssertionError("缺少入选理由或分组");
        }
        test(total<=plan.getInt("minutes")*60,"不超过时间预算");
        test(result.size()==new HashSet<>(result).size(),"清单无重复题");
        return result;
    }
    public static void check(Context c) throws Exception {
        count=0;
        long now=at("2026-12-31"), next=at("2027-01-01");
        test(Planner.validDate("2028-02-29") && !Planner.validDate("2027-02-29"),"本地闰年");
        double[] nextDayStab = new double[2];
        long[] nextDayDue = new long[2];
        for (int rating:new int[]{0,1}) {
            JSONObject r=Planner.answer(null,rating,now);
            test(r.getLong("due")==now+(rating==0?10:60)*60000L,"弱项复习间隔");
            test(r.has("d") && r.has("s") && r.getDouble("s")>0,"记录 FSRS 参数");
            r=Planner.answer(r,2,now+1000);
            test(r.getInt("stage")==0 && r.getInt("clean")==0 && r.getInt("misses")==1,"当天纠正");
            test(Planner.day(r.getLong("due")).equals("2027-01-01"),"跨年复测");
            r=Planner.answer(r,2,next);
            nextDayStab[rating]=r.getDouble("s");
            nextDayDue[rating]=r.getLong("due");
            JSONObject again=Planner.answer(r,2,next+1000);
            test(again.getInt("clean")==1 && again.getLong("due")==r.getLong("due"),"同日不重复累计");
            r=Planner.answer(again,2,at("2027-01-02"));
            test(r.getInt("stage")>=1 && r.getInt("clean")==2 && r.getDouble("s")>nextDayStab[rating],"跨日掌握");
        }
        test(nextDayStab[1]>nextDayStab[0] && nextDayDue[1]>nextDayDue[0],"有点模糊比没记住保留更高稳定性");
        // Mastered card retains partial stability on Hard/Again instead of wiping to 0.5.
        JSONObject mastered=new JSONObject().put("rating",2).put("stage",4).put("clean",4)
                .put("misses",0).put("lastMiss",0).put("time",at("2026-12-16")).put("due",now)
                .put("d",5.0).put("s",15.0);
        JSONObject hardDrop=Planner.answer(mastered,1,now);
        JSONObject missDrop=Planner.answer(mastered,0,now);
        test(hardDrop.getDouble("s")>missDrop.getDouble("s") && hardDrop.getDouble("s")>=6.0,"熟卡模糊保留部分稳定性");
        test(missDrop.getDouble("s")>0.5 && missDrop.getDouble("s")<15.0,"熟卡遗忘不归零");
        // Assisted (hint-used) recall gives shorter stability & interval than unassisted recall.
        JSONObject unassisted=Planner.answer(null,2,now,null,null,false);
        JSONObject assisted=Planner.answer(null,2,now,null,null,true);
        test(assisted.getDouble("s")<unassisted.getDouble("s") && assisted.getLong("due")<=unassisted.getLong("due"),"提示辅助下调稳定性");
        // Exam mode tightens target retention (shorter interval than long-term memory)
        // and schedules low-stability cards before the exam date.
        JSONObject examBank=new JSONObject().put("topics",new JSONArray().put("一")).put("exam",new JSONObject().put("date","2027-01-04"));
        JSONObject examProfile=new JSONObject().put("goal","exam").put("date","2027-01-04");
        JSONObject normalRes=Planner.answer(mastered,2,now,null,null,false);
        JSONObject examRes=Planner.answer(mastered,2,now,examBank,examProfile,false);
        test(examRes.getLong("due")<normalRes.getLong("due"),"考前模式缩短复习间隔");
        JSONObject fragile=new JSONObject().put("rating",2).put("stage",1).put("clean",1)
                .put("misses",1).put("lastMiss",at("2026-12-29")).put("time",at("2026-12-30")).put("due",now)
                .put("d",7.5).put("s",1.4);
        JSONObject fragileExam=Planner.answer(fragile,2,now,examBank,examProfile,false);
        test(fragileExam.getLong("due")<at("2027-01-04"),"考前薄弱卡不越过考试日");
        // Leech detection and expected retention decay.
        test(Planner.leech(new JSONObject().put("misses",3).put("d",5.0)),"错 3 次判为易忘题");
        test(Planner.leech(new JSONObject().put("misses",2).put("d",7.8)),"高难度且错 2 次判为易忘题");
        test(!Planner.leech(new JSONObject().put("misses",1).put("d",5.0)),"普通卡非易忘题");
        test(Planner.expectedRetention(mastered,at("2027-01-10"))<Planner.expectedRetention(mastered,now),"未来预计留存率随时间衰减");
        // Fluency-calibrated timing: fast recall -> Easy jump, slow recall -> Hard-recall growth.
        JSONObject fastRecall=Planner.answer(mastered,2,now,null,null,false,5,40);
        JSONObject normalRecall=Planner.answer(mastered,2,now,null,null,false,20,40);
        JSONObject slowRecall=Planner.answer(mastered,2,now,null,null,false,90,40);
        test(fastRecall.getDouble("s")>normalRecall.getDouble("s") && fastRecall.getLong("due")>normalRecall.getLong("due"),"秒答自动跳级");
        test(normalRecall.getDouble("s")>slowRecall.getDouble("s"),"费力提取下调稳定性增幅");
        // EMA adaptive timing.
        JSONObject timing=new JSONObject();
        JSONObject clozeQ=new JSONObject().put("id","tq").put("kind","cloze");
        Planner.updateTiming(timing,clozeQ,false,30);
        int est1=Planner.cost(clozeQ,timing,false);
        test(est1<60 && est1>=21,"EMA 更新新题耗时");
        Planner.updateTiming(timing,clozeQ,false,3);
        test(Planner.cost(clozeQ,timing,false)>=21,"EMA 耗时下限保护");
        // Sibling burying (healthy twin deferred when practiced today) and concept spillover.
        JSONArray sibCards=new JSONArray()
                .put(new JSONObject().put("id","s1").put("ch",1).put("concept","C1").put("seconds",60))
                .put(new JSONObject().put("id","s2").put("ch",1).put("concept","C1").put("seconds",60))
                .put(new JSONObject().put("id","s3").put("ch",2).put("concept","C2").put("seconds",60));
        JSONObject sibBank=new JSONObject().put("cards",sibCards).put("topics",new JSONArray().put("一").put("二"));
        long s1Time=at("2026-12-20");
        JSONObject s2Rec=new JSONObject().put("rating",2).put("stage",3).put("clean",3)
                .put("misses",0).put("lastMiss",0).put("time",s1Time).put("due",now).put("d",5.0).put("s",10.0);
        JSONObject s3Rec=new JSONObject().put("rating",2).put("stage",2).put("clean",2)
                .put("misses",0).put("lastMiss",0).put("time",at("2026-12-25")).put("due",at("2027-01-01")).put("d",5.0).put("s",6.0);
        JSONObject sibState=new JSONObject()
                .put("profile",new JSONObject().put("minutes",10))
                .put("records",new JSONObject().put("s2",s2Rec).put("s3",s3Rec))
                .put("days",new JSONObject().put("2026-12-31",new JSONObject().put("s1",2)));
        List<String> buryIds=ids(Planner.build(sibBank,sibState,now,null));
        test(!buryIds.contains("s2"),"同考点健康兄弟卡当日避让");
        // Spillover dampening when s1 is missed while s2 is well-known and not yet due.
        JSONObject s2Future=new JSONObject().put("rating",2).put("stage",4).put("clean",4)
                .put("misses",0).put("lastMiss",0).put("time",at("2026-12-20")).put("due",at("2027-01-12")).put("d",5.0).put("s",20.0);
        JSONObject spillRecs=new JSONObject().put("s2",s2Future);
        int dampened=Planner.dampenSiblings(sibBank,spillRecs,"s1",now);
        test(dampened==1 && s2Future.getDouble("s")<20.0 && s2Future.getLong("due")>=at("2027-01-01"),"错题连带温和回拉兄弟卡");
        // Bedtime 5-min consolidation picks today's weak items first.
        JSONObject bedState=new JSONObject()
                .put("profile",new JSONObject().put("minutes",10))
                .put("records",new JSONObject().put("s1",Planner.answer(null,0,now)).put("s3",s3Rec))
                .put("days",new JSONObject().put("2026-12-31",new JSONObject().put("s1",0)));
        List<String> bedList=Planner.bedtime(sibBank,bedState,now);
        test(!bedList.isEmpty() && bedList.get(0).equals("s1"),"睡前巩固优先今日错题");
        JSONArray questions=new JSONArray();
        for (int i=0;i<25;i++) questions.put(new JSONObject().put("ch",1).put("id","x"+i).put("seconds",60));
        JSONObject bank=new JSONObject().put("cards",questions).put("topics",new JSONArray().put("单元一"));
        JSONObject profile=new JSONObject().put("minutes",5);
        JSONObject records=new JSONObject();
        long earlier=at("2026-12-27");
        for (int i=0;i<15;i++) records.put("x"+i,Planner.answer(null,i==6?0:i==7?1:2,earlier));
        JSONObject state=new JSONObject().put("profile",profile).put("records",records);
        JSONObject plan=Planner.build(bank,state,next,null);
        List<String> tasks=ids(plan);
        test(tasks.size()==5 && tasks.get(0).equals("x6") && tasks.get(1).equals("x7"),"弱项优先");
        test(plan.getInt("waiting")==15 && plan.getInt("postponed")>=10,"到期与延期计数");
        test(tasks.stream().anyMatch(id->!records.has(id)),"保留新题");
        test(tasks.equals(ids(Planner.build(bank,state,next+10_000,null))),"同日稳定排序");
        state.put("days",new JSONObject().put("2027-01-01",new JSONObject().put("x6",2).put("x7",2)));
        state.put("date","2027-01-01").put("todayMinutes",10);
        JSONObject edited=Planner.build(bank,state,next,plan.getJSONArray("items"));
        test(ids(edited).subList(0,2).equals(tasks.subList(0,2)) && edited.getInt("minutes")==10,"调整时长保留已答项");
        test(Planner.build(bank,state,at("2027-01-02"),null).getInt("minutes")==5,"次日恢复时长");
        profile.put("types",new JSONArray().put("math"));
        test(Planner.build(bank,state,next,null).getInt("poolSize")==0,"范围过滤");
        profile.put("goal","exam").put("date","2027-01-06");
        test(Planner.stage(bank,profile,"2027-01-05").getBoolean("endgame"),"考前冲刺");
        test(Planner.stage(bank,profile,"2027-01-07").getString("goal").equals("memory"),"考后换回记忆目标");

        try (InputStream in=c.getAssets().open("course.json")) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[8192]; int len;
            while ((len=in.read(buffer))!=-1) out.write(buffer,0,len);
            bank=new JSONObject(out.toString("UTF-8"));
        }
        if ("energy-storage".equals(bank.optString("id")) && bank.getJSONArray("cards").length()==226) {
            // Exact order generated by src/planner.js, including its tie-breaker and section order.
            JSONObject initial=new JSONObject();
            long day=at("2026-12-19");
            String full=String.join(",",ids(Planner.build(bank,initial,day,null)));
            test(full.equals("p27a,p27b,p29a,p29b,p45a,p45b,p53a,t14,t15,t16,t17,t26,math01,math03"),"储能 15 分钟与网页版一致");
            initial.put("profile",new JSONObject().put("minutes",5));
            String shortPlan=String.join(",",ids(Planner.build(bank,initial,day,null)));
            test(shortPlan.equals("g002,g004,g003,g012,g014"),"储能 5 分钟与网页版一致");
            JSONObject shifted=Planner.stage(bank,new JSONObject().put("date","2027-01-09"),"2026-12-23");
            test(shifted.getInt("phase")==0 && shifted.getJSONArray("timeline").getJSONObject(0)
                    .getString("end").equals("2026-12-25"),"考试改期同步调整阶段");
        }
        System.out.println("PlannerChecks: "+count+" passed");
    }
}
