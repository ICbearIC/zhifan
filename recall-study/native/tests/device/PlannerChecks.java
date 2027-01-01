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
        String courseJson = null;
        try (InputStream in=c.getAssets().open("course.json")) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[8192]; int len;
            while ((len=in.read(buffer))!=-1) out.write(buffer,0,len);
            courseJson=out.toString("UTF-8");
        }
        checkCore(courseJson);
    }
    public static void checkCore(String courseJson) throws Exception {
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
        test(tasks.stream().allMatch(id->records.has(id)),"每日复习只排已学到期题");
        test(plan.getInt("unlearned")==10 && plan.getInt("learnedSize")==15,"统计已学与未学数量");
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

        // Learn-mode FSRS entry (no Easy jump after immediate quiz, longer interval for mark-known).
        JSONObject learnedClean=Planner.answerLearned(2,now,null,null,false,false);
        JSONObject learnedAssisted=Planner.answerLearned(2,now,null,null,true,false);
        JSONObject learnedAfterMiss=Planner.answerLearned(2,now,null,null,false,true);
        test(Planner.day(learnedClean.getLong("due")).equals("2027-01-01"),"新学过关次日首次复测");
        test(learnedClean.getDouble("s")<2.0 && learnedAssisted.getDouble("s")<learnedClean.getDouble("s"),"屏蔽秒答跳级且提示折算");
        test(learnedAfterMiss.getInt("clean")==0 && learnedAfterMiss.getInt("misses")==1,"小测曾错保留低稳次日复测");
        JSONObject knownNormal=Planner.answerKnown(now,null,null);
        JSONObject knownExam=Planner.answerKnown(now,examBank,examProfile);
        test(knownNormal.getDouble("s")>learnedClean.getDouble("s") && knownNormal.getLong("due")>learnedClean.getLong("due"),"本来就会给更长间隔");
        test(knownExam.getLong("due")<knownNormal.getLong("due") && knownExam.getLong("due")<at("2027-01-04"),"本来就会受考前截断");

        // Chapter ordering, concept clustering, key-only filter and elastic batching (4-7).
        JSONArray chCards=new JSONArray()
                .put(new JSONObject().put("id","c1").put("ch",1).put("page",1).put("concept","A").put("key",true))
                .put(new JSONObject().put("id","c2").put("ch",1).put("page",2).put("concept","B").put("key",false))
                .put(new JSONObject().put("id","c3").put("ch",1).put("page",3).put("concept","A").put("key",true))
                .put(new JSONObject().put("id","c4").put("ch",1).put("page",4).put("concept","C").put("key",false))
                .put(new JSONObject().put("id","c5").put("ch",1).put("page",5).put("concept","C").put("key",true))
                .put(new JSONObject().put("id","c6").put("ch",1).put("page",6).put("concept","D").put("key",false));
        JSONObject chBank=new JSONObject().put("topics",new JSONArray().put("第一章")).put("cards",chCards);
        List<JSONObject> ordered=Planner.chapterCards(chBank,1,false);
        test(ordered.size()==6 && ordered.get(0).getString("id").equals("c1") && ordered.get(1).getString("id").equals("c3"),"同考点聚簇排序");
        test(Planner.chapterCards(chBank,1,true).size()==3,"仅学重点过滤");
        List<List<JSONObject>> batches=Planner.chapterBatches(ordered);
        test(batches.size()==1 && batches.get(0).size()==6,"尾批平滑并入 4-7 弹性批");
        JSONObject prog=Planner.learnProgress(chBank,new JSONObject().put("c1",learnedClean),false);
        test(prog.getInt("learned")==1 && prog.getInt("unlearned")==5 && prog.getInt("nextChapter")==1,"学习进度汇总");
        test(Planner.nextLearnBatch(chBank,new JSONObject().put("c1",learnedClean),1,false).size()==5,"下一批仅取未学卡");

        // Three learn modes: CONCEPT (1 best representative per concept + cross-card concept credit), KEY, FULL.
        JSONObject modeBank=new JSONObject()
                .put("topics",new JSONArray().put("第一章"))
                .put("cards",new JSONArray()
                        .put(new JSONObject().put("id","m_term").put("ch",1).put("page",1).put("concept","K1").put("kind","terms").put("key",true).put("priority",2))
                        .put(new JSONObject().put("id","m_card").put("ch",1).put("page",2).put("concept","K1").put("kind","cards").put("key",true).put("priority",3))
                        .put(new JSONObject().put("id","m_var").put("ch",1).put("page",2).put("concept","K1").put("kind","math").put("key",true).put("priority",3).put("variant",true))
                        .put(new JSONObject().put("id","m_cloze").put("ch",1).put("page",3).put("concept","K2").put("kind","cloze").put("key",false).put("priority",2))
                        .put(new JSONObject().put("id","m_free").put("ch",1).put("page",4).put("concept","").put("kind","cards").put("key",false)))
                .put("quiz",new JSONArray()
                        .put(new JSONObject().put("id","m_quiz").put("ch",1).put("page",1).put("concept","K2").put("options",new JSONArray().put("A").put("B").put("C").put("D")).put("answer",0).put("key",false).put("priority",2)));
        List<JSONObject> conceptCards=Planner.chapterCards(modeBank,1,Planner.LEARN_CONCEPT,true);
        test(conceptCards.size()==3
                && "m_card".equals(conceptCards.get(0).getString("id"))
                && "m_cloze".equals(conceptCards.get(1).getString("id"))
                && "m_free".equals(conceptCards.get(2).getString("id")),"极速考点每考点择优选1张主干母题并保留无考点卡");
        test(Planner.chapterCards(modeBank,1,Planner.LEARN_KEY,false).size()==2,"重点精学仅取标星主干");
        test(Planner.chapterCards(modeBank,1,Planner.LEARN_FULL,false).size()==5
                && Planner.chapterCards(modeBank,1,Planner.LEARN_FULL,true).size()==6,"完整主干支持含变式切换");
        // Learning any sibling card of concept K1 credits K1 as learned in CONCEPT mode.
        JSONObject k1SiblingRec=new JSONObject().put("m_term",learnedClean);
        JSONObject conceptProg=Planner.learnProgress(modeBank,k1SiblingRec,Planner.LEARN_CONCEPT,false);
        List<String> conceptNext=Planner.nextLearnBatch(modeBank,k1SiblingRec,1,Planner.LEARN_CONCEPT,false);
        test(conceptProg.getInt("learned")==1 && conceptProg.getInt("unlearned")==2
                && !conceptNext.contains("m_card") && conceptNext.contains("m_cloze"),"同考点已学任意卡在极速考点模式视为已过");

        // Cross-batch rollback prefers missed/weak recently learned cards in the same chapter, excluding current batch.
        JSONObject rbState=new JSONObject()
                .put("date","2026-12-31")
                .put("todayLearned",new JSONArray().put("c1").put("c2").put("c3"))
                .put("records",new JSONObject()
                        .put("c1",Planner.answerLearned(2,now-600_000L,null,null,false,false))
                        .put("c2",Planner.answerLearned(2,now-300_000L,null,null,false,true))
                        .put("c3",Planner.answerLearned(1,now-120_000L,null,null,false,false))
                        .put("c4",Planner.answerLearned(2,now-60_000L,null,null,false,false)));
        List<String> rollbacks=Planner.chapterRollbackCards(chBank,rbState,1,java.util.Arrays.asList("c4","c5","c6"),2,now);
        test(rollbacks.size()==2 && rollbacks.contains("c2") && rollbacks.contains("c3") && !rollbacks.contains("c4"),"跨批回马枪优先曾错/模糊且排除当前批");

        // todayLearned returns all new cards (no 8-cap) and bedtime prioritizes newly learned weak items first.
        JSONArray manyCards=new JSONArray();
        JSONArray manyToday=new JSONArray();
        JSONObject manyRecs=new JSONObject();
        JSONObject manyDays=new JSONObject();
        for (int i=1;i<=10;i++) {
            String cid="n"+i;
            manyCards.put(new JSONObject().put("id",cid).put("ch",1).put("seconds",30));
            manyToday.put(cid);
            manyRecs.put(cid,Planner.answerLearned(2,now-i*10_000L,null,null,false,i==9));
            manyDays.put(cid,i==9?1:2);
        }
        JSONObject manyBank=new JSONObject().put("topics",new JSONArray().put("一")).put("cards",manyCards);
        JSONObject manyState=new JSONObject()
                .put("date","2026-12-31")
                .put("todayLearned",manyToday)
                .put("records",manyRecs)
                .put("days",new JSONObject().put("2026-12-31",manyDays));
        List<String> newAll=Planner.todayLearned(manyBank,manyState,now);
        test(newAll.size()==10 && "n9".equals(newAll.get(0)),"今日新学全刷不截断且薄弱置顶");
        List<String> bedNew=Planner.bedtime(manyBank,manyState,now);
        test(!bedNew.isEmpty() && "n9".equals(bedNew.get(0)),"睡前巩固优先今日新学薄弱卡");

        // Derived variant cards: core-first chapter filtering, quiz probing, and post-learned review unlocking.
        JSONObject varBank=new JSONObject()
                .put("topics",new JSONArray().put("第一章"))
                .put("cards",new JSONArray()
                        .put(new JSONObject().put("id","core1").put("ch",1).put("concept","概念X").put("seconds",30))
                        .put(new JSONObject().put("id","var1").put("ch",1).put("concept","概念X").put("sourceType","课件变式").put("kind","cloze").put("q","A={{B}}").put("seconds",30))
                        .put(new JSONObject().put("id","var2").put("ch",1).put("concept","概念Y").put("variant",true).put("seconds",30)))
                .put("quiz",new JSONArray());
        test(Planner.hasVariants(varBank) && Planner.isVariant(varBank.getJSONArray("cards").getJSONObject(1)),"识别变式标记");
        test(Planner.chapterCards(varBank,1,false,false).size()==1 && Planner.chapterCards(varBank,1,false,true).size()==3,"主干优先与全量切换");
        test(Planner.batchConceptVariants(varBank,new JSONObject(),1,java.util.Collections.singletonList("core1"),2).equals(java.util.Collections.singletonList("var1")),"小测自动抽取同考点未学变式");
        test(Planner.build(varBank,new JSONObject(),now,null).getJSONArray("items").length()==0,"零记录不解锁变式复习");
        JSONObject varWeakState=new JSONObject()
                .put("date","2026-12-31")
                .put("records",new JSONObject().put("core1",Planner.answer(null,0,now-86400_000L)));
        List<String> varRevIds=ids(Planner.build(varBank,varWeakState,now,null));
        test(varRevIds.contains("core1") && !varRevIds.contains("var2"),"仅解锁同考点变式不乱拉无关变式");
        JSONObject varOnlyWeakDone=new JSONObject()
                .put("date","2026-12-31")
                .put("records",new JSONObject().put("core1",new JSONObject()
                        .put("rating",2).put("stage",3).put("clean",3).put("misses",0).put("lastMiss",0)
                        .put("time",at("2026-12-20")).put("due",at("2027-01-10")).put("d",5.0).put("s",15.0)));
        JSONObject varUnlockPlan=Planner.build(varBank,varOnlyWeakDone,now,null);
        List<String> unlockIds=ids(varUnlockPlan);
        test(unlockIds.contains("var1") && "variant".equals(varUnlockPlan.getJSONArray("items").getJSONObject(0).getString("section")),"熟卡考点解锁派生变式防背题面");

        // Synthetic exam plan shifting check (always exercised even with example-deck).
        JSONObject synthExamBank=new JSONObject()
                .put("id","synth-exam")
                .put("topics",new JSONArray().put("一"))
                .put("exam",new JSONObject()
                        .put("date","2027-01-06")
                        .put("plan",new JSONArray()
                                .put(new JSONArray().put("2026-12-22").put("一轮").put("梳理").put(new JSONObject().put("title","一轮梳理")))
                                .put(new JSONArray().put("2027-01-05").put("冲刺").put("模拟").put(new JSONObject().put("title","考前冲刺")))));
        JSONObject synthShifted=Planner.stage(synthExamBank,new JSONObject().put("goal","exam").put("date","2027-01-09"),"2026-12-23");
        test(synthShifted.getInt("phase")==0 && synthShifted.getJSONArray("timeline").getJSONObject(0)
                .getString("end").equals("2026-12-25"),"合成考试改期同步调整阶段");

        // Mode differentiation checks: targetRetention, goalTagline, apply weighting, exam near-risk pull, modeQuickDrill.
        test(Planner.targetRetention("exam", 3) == 0.95 && Planner.targetRetention("exam", 12) == 0.93
                && Planner.targetRetention("apply", 0) == 0.91 && Planner.targetRetention("memory", 0) == 0.90,
                "三模式留存目标区分");
        test(Planner.goalTagline("exam").contains("93%–95%") && Planner.goalTagline("apply").contains("计时")
                && Planner.goalTagline("memory").contains("90%"), "三模式生效说明文案");
        test(Planner.modeLearnVariantProbeLimit("apply") == 3 && Planner.modeLearnVariantProbeLimit("exam") == 1
                && Planner.modeLearnVariantProbeLimit("memory") == 2, "三模式变式探测上限区分");

        JSONArray diffCards = new JSONArray()
                .put(new JSONObject().put("id", "d_card").put("ch", 1).put("kind", "cards").put("seconds", 150).put("concept", "K1"))
                .put(new JSONObject().put("id", "d_cloze").put("ch", 1).put("kind", "cloze").put("seconds", 150).put("concept", "K2"))
                .put(new JSONObject().put("id", "d_math").put("ch", 1).put("kind", "math").put("seconds", 150).put("concept", "K3"))
                .put(new JSONObject().put("id", "d_key_future").put("ch", 1).put("kind", "terms").put("seconds", 150).put("key", true).put("concept", "K4"));
        JSONObject diffBank = new JSONObject().put("id", "diff").put("topics", new JSONArray().put("一"))
                .put("cards", diffCards).put("quiz", new JSONArray().put(new JSONObject().put("id", "d_quiz").put("ch", 1)
                        .put("options", new JSONArray().put("A").put("B").put("C").put("D")).put("answer", 0).put("seconds", 150).put("concept", "K5")));
        JSONObject diffDue = new JSONObject().put("rating", 2).put("stage", 1).put("clean", 1).put("misses", 0)
                .put("lastMiss", 0).put("time", at("2026-12-28")).put("due", now).put("d", 5.0).put("s", 2.0);
        JSONObject diffRecs = new JSONObject()
                .put("d_card", diffDue).put("d_cloze", diffDue).put("d_math", diffDue).put("d_quiz", diffDue);
        JSONObject applyState = new JSONObject().put("date", "2026-12-31").put("records", diffRecs)
                .put("profile", new JSONObject().put("goal", "apply").put("minutes", 5));
        List<String> applyIds = ids(Planner.build(diffBank, applyState, now, null));
        test(applyIds.size() == 2 && applyIds.contains("d_math") && applyIds.contains("d_quiz"),
                "解题训练优先排计算与选择题");
        JSONObject memoryState = new JSONObject().put("date", "2026-12-31").put("records", diffRecs)
                .put("profile", new JSONObject().put("goal", "memory").put("minutes", 5));
        List<String> memoryIds = ids(Planner.build(diffBank, memoryState, now, null));
        test(memoryIds.contains("d_cloze") && memoryIds.contains("d_card"), "长期记忆优先排挖空与闪卡");

        // Near-exam (<= 7 days) pulls already-learned high-priority at-risk card into examRisk; 0 records still stays empty.
        JSONObject examRiskBank = new JSONObject(diffBank.toString()).put("exam", new JSONObject().put("date", "2027-01-05"));
        test(Planner.build(examRiskBank, new JSONObject().put("profile", new JSONObject().put("goal", "exam").put("date", "2027-01-05")), now, null)
                .getJSONArray("items").length() == 0, "考前模式零记录仍不塞未学新题");
        JSONObject futureRiskRec = new JSONObject().put("rating", 2).put("stage", 2).put("clean", 2).put("misses", 0)
                .put("lastMiss", 0).put("time", at("2026-12-28")).put("due", at("2027-01-03")).put("d", 5.0).put("s", 5.0);
        JSONObject examRiskState = new JSONObject().put("date", "2026-12-31")
                .put("profile", new JSONObject().put("goal", "exam").put("date", "2027-01-05").put("minutes", 10))
                .put("records", new JSONObject().put("d_key_future", futureRiskRec));
        JSONObject examRiskPlan = Planner.build(examRiskBank, examRiskState, now, null);
        test(examRiskPlan.getJSONArray("items").length() == 1
                && "examRisk".equals(examRiskPlan.getJSONArray("items").getJSONObject(0).getString("section")),
                "临考 7 天内预拉取已学高风险重点题");

        List<String> applyDrill = Planner.modeQuickDrill(diffBank, applyState, "apply", 2, now);
        test(applyDrill.size() == 2 && applyDrill.contains("d_math") && applyDrill.contains("d_quiz"),
                "解题训练专项快练仅取实战题型");
        List<String> examDrill = Planner.modeQuickDrill(examRiskBank, examRiskState, "exam", 2, now);
        test(!examDrill.isEmpty() && "d_key_future".equals(examDrill.get(0)), "考前重点抽测置顶高风险重点");
        List<String> memDrill = Planner.modeQuickDrill(diffBank, new JSONObject().put("records", new JSONObject()
                .put("d_card", new JSONObject().put("rating", 0).put("misses", 4).put("d", 8.0).put("s", 1.0).put("time", now).put("due", now))),
                "memory", 2, now);
        test(!memDrill.isEmpty() && "d_card".equals(memDrill.get(0)), "长期记忆专攻置顶顽固题");

        // Chapter prefix deduplication checks.
        test("第 1 章 晶体学基础".equals(Planner.chapterLabel(1, "第1章 晶体学基础", " ")), "章节前缀去重（阿拉伯数字+空格）");
        test("第 1 章  绪论".equals(Planner.chapterLabel(1, "第一章：绪论", "  ")), "章节前缀去重（中文数字+冒号）");
        test("第 1 章  基础概念".equals(Planner.chapterLabel(1, "基础概念", "  ")), "章节无前缀时原样拼接");
        test("第 1 章".equals(Planner.chapterLabel(1, "第1章", " ")), "章节仅含编号时不留尾分隔符");
        test("第 1 章 第1章与第2章对比".equals(Planner.chapterLabel(1, "第1章与第2章对比", " ")), "正文含多章对比时不误截");
        test("第 8 章 扫描电子显微镜及电子探针".equals(Planner.chapterLabel(7, "第8章 扫描电子显微镜及电子探针", " ")), "跳章题库保留原章号（第8章）");
        test("第 9 章  ·  表面分析技术".equals(Planner.chapterLabel(8, "第9章 表面分析技术", "  ·  ")), "跳章题库保留原章号（第9章）");
        test("第 15 章  光谱分析（红外与拉曼光谱）".equals(Planner.chapterLabel(11, "第15章 光谱分析（红外与拉曼光谱）", "  ")), "跳章题库保留原章号（第15章）");
        test("第 8 章  扫描电镜".equals(Planner.chapterLabel(7, "第八章：扫描电镜", "  ")), "跳章题库支持中文数字（第八章）");
        test("第 15 章 光谱分析".equals(Planner.chapterLabel(11, "第十五章 光谱分析", " ")), "跳章题库支持中文十位数字（第十五章）");
        test("第 8 章".equals(Planner.chapterTag(7, "第8章 扫描电子显微镜及电子探针")), "chapterTag 保留原章号");
        test("第 1 章".equals(Planner.chapterTag(1, "绪论与超导储能")), "chapterTag 无前缀时回退序号");
        JSONObject skippedBank = new JSONObject().put("topics", new JSONArray()
                .put("第1章 晶体学基础").put("第2章 X射线的物理基础").put("第3章 X射线的衍射原理")
                .put("第4章 X射线的多晶衍射分析及其应用").put("第5章 电子显微分析的基础").put("第6章 透射电子显微镜")
                .put("第8章 扫描电子显微镜及电子探针").put("第9章 表面分析技术"));
        test("第 8 章".equals(Planner.chapterTag(skippedBank, 7)), "chapterTag(bank, 7) 返回第 8 章");
        test("第 9 章".equals(Planner.chapterTag(skippedBank, 8)), "chapterTag(bank, 8) 返回第 9 章");
        test("00:00:00".equals(Planner.formatCountdown(0L)), "倒计时零值");
        test("00:00:00".equals(Planner.formatCountdown(-5000L)), "倒计时负值钳制");
        test("03:23:49".equals(Planner.formatCountdown((3 * 3600L + 23 * 60L + 49L) * 1000L)), "倒计时不足一日格式");
        test("17天 03:05:09".equals(Planner.formatCountdown((17 * 86400L + 3 * 3600L + 5 * 60L + 9L) * 1000L)), "倒计时含天数格式");

        if (courseJson!=null && !courseJson.trim().isEmpty()) {
            bank=new JSONObject(courseJson);
            if ("example-deck".equals(bank.optString("id"))) {
                long day=at("2026-12-19");
                JSONObject emptyPlan=Planner.build(bank,new JSONObject(),day,null);
                test(emptyPlan.getJSONArray("items").length()==0 && emptyPlan.getInt("unlearned")>=2,"示例课程零记录时不向复习队列塞未学题");
            } else if ("energy-storage".equals(bank.optString("id")) && bank.getJSONArray("cards").length()==235 && bank.getJSONArray("quiz").length()==113) {
                JSONObject initial=new JSONObject();
                long day=at("2026-12-19");
                JSONObject emptyPlan=Planner.build(bank,initial,day,null);
                test(emptyPlan.getJSONArray("items").length()==0 && emptyPlan.getInt("unlearned")>0,"零记录时不向复习队列塞未学题");
                JSONObject shifted=Planner.stage(bank,new JSONObject().put("date","2027-01-09"),"2026-12-23");
                test(shifted.getInt("phase")==0 && shifted.getJSONArray("timeline").getJSONObject(0)
                        .getString("end").equals("2026-12-25"),"考试改期同步调整阶段");
            }
        }
        System.out.println("PlannerChecks: "+count+" passed");
    }
}
