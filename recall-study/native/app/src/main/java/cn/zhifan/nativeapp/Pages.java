package cn.zhifan.nativeapp;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static cn.zhifan.nativeapp.MainActivity.*;
import static android.view.ViewGroup.LayoutParams.*;

final class Pages {
    final MainActivity a;
    final Ui u;
    final Recap recap;
    final JSONObject bank;
    final JSONArray topics;
    final LinkedHashSet<String> types=new LinkedHashSet<>();
    final String[] goals={"exam","memory","apply"};
    final Set<String> openSections=new HashSet<>();
    Pages(MainActivity a){
        this.a=a;u=a.u;recap=new Recap(a);bank=a.bank;topics=arr(bank,"topics");
        for(String k:new String[]{"cloze","terms","quiz","judge","math","cards"})
            for(JSONObject q:a.lookup.values())if(Planner.kind(q).equals(k)&&!q.optBoolean("extra")){types.add(k);break;}
    }
    JSONObject stage(){return Planner.stage(bank,a.profile(),a.today());}
    LinearLayout content(){LinearLayout l=u.col();u.pad(l,18,12,18,108);return l;}
    LinearLayout sheet(){LinearLayout s=u.card();u.pad(s,0,2,0,2);return s;}
    String heading(){
        JSONObject now=stage();
        String info=Planner.goalLabel(now.optString("goal"));
        String base=topics.length()+" 章 · "+a.lookup.size()+" 题  "+info;
        if("exam".equals(now.optString("goal"))){
            String d=a.profile().optString("date");
            if(!d.isEmpty())return base+" · "+LocalDate.parse(d).format(DateTimeFormatter.ofPattern("M月d日"));
        }
        return base;
    }
    String section(String k){
        return "classroom".equals(k)?"课堂选择":"weak".equals(k)?"薄弱题复测":"due".equals(k)?"到期复习":"examRisk".equals(k)?"考前高风险抢救":"variant".equals(k)?"派生变式巩固":Planner.label(k);
    }

    /** The glyph rides the existing press spring. Its advance stays fixed so the label never shifts. */
    private static final class PlayMark extends android.text.style.ReplacementSpan {
        private final Liquid glass;
        private final Path shape=new Path();
        private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);

        PlayMark(Liquid glass){this.glass=glass;}
        @Override public int getSize(Paint p,CharSequence text,int start,int end,Paint.FontMetricsInt fm){
            if(fm!=null)p.getFontMetricsInt(fm);
            return Math.round(p.getTextSize()*.84f);
        }
        @Override public void draw(Canvas c,CharSequence text,int start,int end,float x,int top,int y,int bottom,Paint p){
            float t=android.animation.ValueAnimator.areAnimatorsEnabled()?glass.getLevel()*.0001f:0;
            float drop=4*t*(1-t),unit=p.getTextSize()*.035f;
            int saved=c.save();
            c.translate(x+unit*(2+6*t*(2-t)),y+(p.ascent()+p.descent())*.5f);
            c.scale(unit*(1+.10f*drop),unit*(1-.08f*drop));
            shape.rewind();
            shape.moveTo(0,-8);
            shape.quadTo(0,-12,3.5f,-10.2f);
            shape.lineTo(17,-2);
            shape.quadTo(21,0,17,2);
            shape.lineTo(3.5f,10.2f);
            shape.quadTo(0,12,0,8);
            // A bead trails the advancing arrow, then rejoins it at full pressure.
            shape.lineTo(0,5*drop);
            shape.cubicTo(0,drop,-3*drop,drop,-6*drop,3*drop);
            shape.cubicTo(-13*drop,7*drop,-13*drop,-7*drop,-6*drop,-3*drop);
            shape.cubicTo(-3*drop,-drop,0,-drop,0,-5*drop);
            shape.close();
            fill.setColor(p.getColor());
            c.drawPath(shape,fill);
            c.restoreToCount(saved);
        }
    }

    private final class HomeHeader extends LinearLayout {
        private final DateTimeFormatter dateFmt=DateTimeFormatter.ofPattern("M月d日  EEEE",Locale.CHINA);
        private final DateTimeFormatter clockFmt=DateTimeFormatter.ofPattern("HH:mm:ss",Locale.US);
        private final DateTimeFormatter examFmt=DateTimeFormatter.ofPattern("M月d日",Locale.CHINA);
        private final TextView dateText,clockText,examPrefix,examValue;
        private boolean ticking;
        private final Runnable tick=()->{ticking=false;update();schedule();};

        HomeHeader(){
            super(a);
            setOrientation(VERTICAL);
            setClipChildren(false);
            setClipToPadding(false);

            LinearLayout head=u.row();
            u.pad(head,5,0,5,0);
            LinearLayout meta=u.row();
            meta.setGravity(Gravity.CENTER_VERTICAL);
            dateText=u.text("",14,u.muted,false);
            dateText.setSingleLine(true);
            meta.addView(dateText);
            TextView sep=u.text(" · ",14,u.muted,false);
            sep.setSingleLine(true);
            meta.addView(sep);
            clockText=u.text("--:--:--",14,u.dark?0xffd2dce8:u.ink,true);
            clockText.setFontFeatureSettings("tnum");
            clockText.setSingleLine(true);
            meta.addView(clockText);
            u.weight(head,meta);

            TextView freeBtn=u.text("自由练习  ›",13,u.dark?0xffd4dde8:u.ink,true);
            freeBtn.setGravity(Gravity.CENTER);
            freeBtn.setMinHeight(u.dp(34));
            u.pad(freeBtn,13,6,13,6);
            if(u.glass){
                Liquid.install(u,freeBtn,u.surface,Liquid.CLEAR_NEUTRAL,()->a.open(Pages.this::free));
            }else{
                freeBtn.setBackground(u.round(u.surface,18));
                u.press(freeBtn,()->a.open(Pages.this::free));
            }
            head.addView(freeBtn);
            addView(head);

            LinearLayout titleRow=u.row();
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            titleRow.setMinimumHeight(u.dp(44));
            u.pad(titleRow,5,2,5,2);
            TextView titleText=u.text(bank.optString("title"),30,u.ink,true);
            titleText.setMaxLines(2);
            titleText.setEllipsize(TextUtils.TruncateAt.END);
            u.weight(titleRow,titleText);
            titleRow.addView(u.space(8));
            View chevron=u.icon("right",u.muted,15);
            chevron.setRotation(90f);
            titleRow.addView(chevron);
            addView(titleRow);

            final String currentGoal=stage().optString("goal");
            final boolean examMode="exam".equals(currentGoal);
            if(examMode){
                LinearLayout examHost=u.row();
                examHost.setClipChildren(false);
                examHost.setClipToPadding(false);
                LinearLayout examRow=u.row();
                examRow.setGravity(Gravity.CENTER_VERTICAL);
                examRow.setMinimumHeight(u.dp(30));
                u.pad(examRow,5,2,6,2);
                examRow.addView(u.icon("clock",u.muted,13));
                examRow.addView(u.space(6));
                examPrefix=u.text("",13.5f,u.muted,false);
                examPrefix.setSingleLine(true);
                examRow.addView(examPrefix);
                examValue=u.text("",14,u.blue,true);
                examValue.setFontFeatureSettings("tnum");
                examValue.setSingleLine(true);
                examValue.setEllipsize(TextUtils.TruncateAt.END);
                examRow.addView(examValue);
                examRow.addView(u.space(4));
                examRow.addView(u.icon("right",u.muted,11));
                Liquid.installGhost(u,examRow,12,4,2,()->{
                    LocalDate today=LocalDate.now();
                    String cur=a.profile().optString("date");
                    LocalDate init=Planner.validDate(cur)?LocalDate.parse(cur):today.plusWeeks(2);
                    if(init.isBefore(today))init=today;
                    DateSheet.show(a,u,"选择考试日期",init,today,null,picked->a.setExamDateQuick(picked.toString()));
                });
                examHost.addView(examRow,new LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
                addView(examHost);
            }else{
                examPrefix=null;
                examValue=null;
                LinearLayout modeHost=u.row();
                modeHost.setClipChildren(false);
                modeHost.setClipToPadding(false);
                LinearLayout modeStatus=u.row();
                modeStatus.setGravity(Gravity.CENTER_VERTICAL);
                modeStatus.setMinimumHeight(u.dp(30));
                u.pad(modeStatus,5,2,6,2);
                boolean applyMode="apply".equals(currentGoal);
                modeStatus.addView(u.icon(applyMode?"cards":"stats",u.muted,13));
                modeStatus.addView(u.space(6));
                String statusText;
                if(applyMode){
                    int weakCount=0;
                    JSONObject recs=a.records();
                    for(JSONObject q:a.lookup.values()){
                        if(q.optBoolean("extra"))continue;
                        JSONObject r=recs.optJSONObject(q.optString("id"));
                        if(r!=null&&r.optInt("rating",2)<2)weakCount++;
                    }
                    statusText="实战模式 · 薄弱 "+weakCount+" 题 · 今日已解 "+a.todayAnswers().length()+" 题";
                }else{
                    int totalCore=0,mastered=0;
                    JSONObject recs=a.records();
                    for(JSONObject q:a.lookup.values()){
                        if(q.optBoolean("extra"))continue;
                        totalCore++;
                        JSONObject r=recs.optJSONObject(q.optString("id"));
                        if(r!=null&&r.optInt("rating",0)==2&&r.optInt("clean",r.optInt("stage"))>=2)mastered++;
                    }
                    int streakDays=Planner.streak(a.state.optJSONObject("days"),System.currentTimeMillis());
                    statusText="已掌握 "+mastered+" / "+totalCore+" 题 · 连续 "+streakDays+" 天 · 90% 留存目标";
                }
                TextView statusView=u.text(statusText,13,u.muted,false);
                statusView.setFontFeatureSettings("tnum");
                statusView.setSingleLine(true);
                statusView.setEllipsize(TextUtils.TruncateAt.END);
                modeStatus.addView(statusView);
                modeStatus.addView(u.space(4));
                modeStatus.addView(u.icon("right",u.muted,11));
                Liquid.installGhost(u,modeStatus,12,4,2,()->a.open(applyMode?recap::calendar:recap::stats));
                modeHost.addView(modeStatus,new LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
                addView(modeHost);
            }

            Motion.Fold fold=new Motion.Fold(u).contour(0,8,0,4,24,true);
            LinearLayout panelWrap=u.col();
            panelWrap.setClipChildren(false);
            panelWrap.setClipToPadding(false);
            u.pad(panelWrap,0,8,0,4);
            LinearLayout panel=u.card();
            u.pad(panel,14,12,14,12);

            LinearLayout bankRow=u.row();
            bankRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView bankInfo=u.text("当前题库 · "+topics.length()+" 章 · "+a.lookup.size()+" 题",13,u.muted,false);
            bankInfo.setFontFeatureSettings("tnum");
            bankInfo.setSingleLine(true);
            bankInfo.setEllipsize(TextUtils.TruncateAt.END);
            u.weight(bankRow,bankInfo);
            bankRow.addView(u.space(8));
            LinearLayout switchBank=u.row();
            switchBank.setGravity(Gravity.CENTER_VERTICAL);
            switchBank.setMinimumHeight(u.dp(30));
            u.pad(switchBank,8,4,6,4);
            switchBank.addView(u.text("切换题库",13,u.blue,true));
            switchBank.addView(u.space(3));
            switchBank.addView(u.icon("right",u.blue,12));
            Liquid.installGhost(u,switchBank,12,2,1,()->a.open(a.files::banks));
            bankRow.addView(switchBank);
            panel.addView(bankRow);

            panel.addView(u.gap(8));
            u.rule(panel,0);
            panel.addView(u.gap(10));

            LinearLayout modeHead=u.row();
            modeHead.setGravity(Gravity.CENTER_VERTICAL);
            u.weight(modeHead,u.text("学习模式",12.5f,u.muted,true));
            LinearLayout fullPlan=u.row();
            fullPlan.setGravity(Gravity.CENTER_VERTICAL);
            fullPlan.setMinimumHeight(u.dp(28));
            u.pad(fullPlan,8,2,4,2);
            fullPlan.addView(u.text("完整计划",12.5f,u.muted,false));
            fullPlan.addView(u.space(3));
            fullPlan.addView(u.icon("right",u.muted,11));
            Liquid.installGhost(u,fullPlan,10,2,1,()->a.open(Pages.this::settings));
            modeHead.addView(fullPlan);
            panel.addView(modeHead);
            panel.addView(u.gap(8));

            LinearLayout modeRow=u.row();
            modeRow.setClipChildren(false);
            modeRow.setClipToPadding(false);
            for(int i=0;i<goals.length;i++){
                final String g=goals[i];
                final boolean active=g.equals(currentGoal);
                if(i>0)modeRow.addView(u.space(6));
                TextView pill=u.text(Planner.goalLabel(g),13,active?u.blue:u.ink,active);
                pill.setGravity(Gravity.CENTER);
                pill.setMinimumHeight(u.dp(36));
                pill.setSingleLine(true);
                u.pad(pill,6,7,6,7);
                pill.setSelected(active);
                Runnable select=()->{
                    if(active){
                        if(fold.open){
                            fold.toggle();
                            if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled())
                                chevron.animate().rotation(90f).setInterpolator(u.smooth).setDuration(220).start();
                            else chevron.setRotation(90f);
                        }
                        return;
                    }
                    if("exam".equals(g)){
                        LocalDate today=LocalDate.now();
                        String cur=a.profile().optString("date");
                        if(Planner.validDate(cur)&&!LocalDate.parse(cur).isBefore(today)){
                            a.setPlanGoalQuick("exam",cur);
                        }else{
                            DateSheet.show(a,u,"选择考试日期",today.plusWeeks(2),today,null,picked->a.setPlanGoalQuick("exam",picked.toString()));
                        }
                    }else{
                        a.setPlanGoalQuick(g,null);
                    }
                };
                if(u.glass){
                    Liquid.installAccent(u,pill,active?u.blue:0,14,select);
                }else{
                    pill.setBackground(u.round(active?Ui.alpha(u.blue,u.dark?44:26):u.surface,14));
                    u.press(pill,select);
                }
                modeRow.addView(pill,new LayoutParams(0,WRAP_CONTENT,1f));
            }
            panel.addView(modeRow);
            panel.addView(u.gap(8));
            TextView modeHint=u.text(Planner.goalTagline(currentGoal),12.5f,u.muted,false);
            modeHint.setLineSpacing(u.dp(2),1f);
            panel.addView(modeHint);
            panelWrap.addView(panel);
            fold.addView(panelWrap);
            addView(fold);

            Liquid.installGhost(u,titleRow,16,4,2,()->{
                fold.toggle();
                if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled()){
                    chevron.animate().rotation(fold.open?270f:90f).setInterpolator(u.smooth).setDuration(220).start();
                }else{
                    chevron.setRotation(fold.open?270f:90f);
                }
            });
            update();
        }
        private void update(){
            ZonedDateTime now=ZonedDateTime.now();
            LocalDate today=now.toLocalDate();
            dateText.setText(today.format(dateFmt));
            clockText.setText(now.format(clockFmt));
            if(examPrefix==null||examValue==null)return;
            String dateStr=a.profile().optString("date");
            if(Planner.validDate(dateStr)){
                LocalDate examDate=LocalDate.parse(dateStr);
                if(today.equals(examDate)){
                    examPrefix.setText("");
                    examValue.setText("今天考试 · 稳住节奏");
                    examValue.setTextColor(u.amber);
                }else if(today.isBefore(examDate)){
                    long targetMs=examDate.atStartOfDay(now.getZone()).toInstant().toEpochMilli();
                    long remainMs=Math.max(0L,targetMs-now.toInstant().toEpochMilli());
                    examPrefix.setText("距 "+examDate.format(examFmt)+" 考试 · ");
                    examValue.setText(Planner.formatCountdown(remainMs));
                    examValue.setTextColor(remainMs<7L*86400_000L?u.amber:u.blue);
                }else{
                    examPrefix.setText("");
                    examValue.setText("设置考试倒计时");
                    examValue.setTextColor(u.blue);
                }
            }else{
                examPrefix.setText("");
                examValue.setText("设置考试倒计时");
                examValue.setTextColor(u.blue);
            }
        }
        private void schedule(){
            if(!isAttachedToWindow()||getWindowVisibility()!=VISIBLE||!isShown())return;
            if(ticking)return;
            ticking=true;
            long delay=Math.max(50L,1000L-(System.currentTimeMillis()%1000L));
            postDelayed(tick,delay);
        }
        private void stop(){
            removeCallbacks(tick);
            ticking=false;
        }
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            update();
            schedule();
        }
        @Override protected void onDetachedFromWindow(){
            stop();
            super.onDetachedFromWindow();
        }
        @Override public void onVisibilityAggregated(boolean isVisible){
            super.onVisibilityAggregated(isVisible);
            if(isVisible){update();schedule();}else stop();
        }
        @Override protected void onWindowVisibilityChanged(int visibility){
            super.onWindowVisibilityChanged(visibility);
            if(visibility==VISIBLE){update();schedule();}else stop();
        }
    }

    View home(){
        LinearLayout l=content();
        l.addView(new HomeHeader());
        l.addView(u.gap(12));
        JSONObject answers=a.todayAnswers(),plan=a.plan();
        JSONArray items=arr(plan,"items");
        LinkedHashMap<String,List<JSONObject>> groups=new LinkedHashMap<>();
        List<String> all=new ArrayList<>(),left=new ArrayList<>();
        int sec=0;
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);String id=item.optString("id");
            if(!a.lookup.containsKey(id))continue;
            groups.computeIfAbsent(item.optString("section"),k->new ArrayList<>()).add(item);
            all.add(id);if(!answers.has(id)){left.add(id);sec+=item.optInt("sec");}
        }
        JSONObject draft=a.state.optJSONObject("dailyDraft");
        int pending=0,repeats=0;
        if(draft!=null){
            JSONArray queue=arr(draft,"queue");sec=0;
            for(int i=0;i<queue.length();i++){
                JSONObject q=queue.optJSONObject(i);if(q==null||q.optInt("grade",-1)>=0)continue;
                pending++;
                JSONObject data=a.lookup.get(q.optString("id"));if(data!=null)sec+=Planner.cost(data);
                if(q.optBoolean("repeat"))repeats++;
            }
        }
        int done=all.size()-left.size(),mins=Math.max(1,Math.round(sec/60f));
        // A graded final choice stays in the queue until its explanation is dismissed.
        boolean explanation=draft!=null&&pending==0&&left.isEmpty();
        boolean extra=draft!=null&&draft.optBoolean("extraPractice")&&pending>0;
        boolean finished=left.isEmpty()&&(pending==0||extra);
        int remaining=Math.max(left.size(),pending);
        boolean reviewActive=!all.isEmpty()&&(!finished||explanation||extra);
        String learnMode=a.learnMode();
        boolean includeVariants=a.effectiveLearnVariants(learnMode);
        JSONObject learnProg=Planner.learnProgress(bank,a.records(),learnMode,includeVariants);
        JSONObject learnDraft=a.state.optJSONObject("learnDraft");
        boolean hasLearnDraft=Learn.isDraftValid(a,learnDraft);

        LinearLayout reviewCard=buildReviewCard(all,left,done,remaining,mins,repeats,explanation,extra,finished,draft,reviewActive,learnProg.optInt("unlearned"));
        LinearLayout learnCard=buildLearnCard(learnProg,learnDraft,hasLearnDraft,learnMode,includeVariants,!reviewActive);

        if(reviewActive){
            l.addView(reviewCard);
            l.addView(u.gap(14));
            l.addView(learnCard);
        }else{
            l.addView(learnCard);
            l.addView(u.gap(14));
            l.addView(reviewCard);
        }
        long nowMs=System.currentTimeMillis();
        LinearLayout modeStrip=buildModeStrip(stage().optString("goal"),nowMs);
        if(modeStrip!=null){
            l.addView(u.gap(14));
            l.addView(modeStrip);
        }
        boolean hasTodayWeak=false;
        for(String k:(Iterable<String>)answers::keys)if(answers.optInt(k,2)<2){hasTodayWeak=true;break;}
        List<String> todayNew=Planner.todayLearned(bank,a.state,nowMs);
        if(finished||hasTodayWeak||!todayNew.isEmpty()){
            List<String> bedtime=Planner.bedtime(bank,a.state,nowMs);
            if(!bedtime.isEmpty()){
                l.addView(u.gap(14));
                String bedSub=!todayNew.isEmpty()
                        ?"优先今日新学 "+todayNew.size()+" 题与明日易忘 · 精选 "+bedtime.size()+" 题"
                        :"今日薄弱与明日最易忘 · "+bedtime.size()+" 题";
                if(reviewActive){
                    LinearLayout bed=sheet();
                    LinearLayout row=u.row();
                    u.pad(row,16,12,14,12);
                    row.setMinimumHeight(u.dp(52));
                    row.addView(u.icon("clock",u.blue,18));
                    row.addView(u.space(12));
                    TextView label=u.text("睡前 5 分钟巩固",15,u.ink,true);
                    label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
                    u.weight(row,label);
                    row.addView(u.space(8));
                    String badgeText=!todayNew.isEmpty()
                            ?"新学 "+todayNew.size()+" · 精选 "+bedtime.size()+" 题"
                            :"精选 "+bedtime.size()+" 题";
                    TextView badge=u.text(badgeText,13,u.muted,false);
                    badge.setSingleLine(true);
                    row.addView(badge);
                    row.addView(u.space(6));
                    View arrow=u.icon("right",u.muted,14);
                    row.addView(arrow);
                    bed.addView(row);
                    Motion.Fold fold=new Motion.Fold(u).contour(0,0,0,0,24,false);
                    bed.addView(fold);
                    Runnable populate=()->{
                        if(fold.getChildCount()!=0)return;
                        LinearLayout panel=u.col();
                        u.pad(panel,16,0,16,14);
                        u.rule(panel,0);
                        panel.addView(u.gap(10));
                        panel.addView(u.text(bedSub,13,u.muted,false));
                        panel.addView(u.gap(12));
                        LinearLayout acts=u.row();
                        acts.setClipChildren(false);acts.setClipToPadding(false);
                        TextView go=u.button("去巩固",false,()->{Notifier.cancelBedtimeReminder(a);a.start(bedtime,"睡前巩固");});
                        go.setTextColor(u.blue);
                        go.setMinHeight(u.dp(42));go.setTextSize(14);go.setSingleLine(true);
                        u.pad(go,12,8,12,8);
                        if(!todayNew.isEmpty()){
                            acts.addView(go,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1f));
                            acts.addView(u.space(10));
                            TextView allNew=u.button("今日新学全刷 · "+todayNew.size()+" 题",false,()->a.start(todayNew,"今日新学快刷"));
                            allNew.setMinHeight(u.dp(42));allNew.setTextSize(14);
                            allNew.setSingleLine(true);allNew.setEllipsize(TextUtils.TruncateAt.END);
                            u.pad(allNew,12,8,12,8);
                            acts.addView(allNew,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1.45f));
                        }else{
                            u.weight(acts,go);
                        }
                        panel.addView(acts);
                        fold.addView(panel);
                    };
                    Liquid.installGhost(u,row,18,6,2,()->{
                        populate.run();
                        fold.toggle();
                        label.setTextColor(fold.open?u.blue:u.ink);
                        if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled())
                            arrow.animate().rotation(fold.open?90:0)
                                    .setInterpolator(new android.view.animation.PathInterpolator(.2f,.69f,.23f,1))
                                    .setDuration(202).start();
                        else arrow.setRotation(fold.open?90:0);
                    });
                    l.addView(bed);
                }else{
                    LinearLayout bed=u.card(),bedRow=u.row(),bedCopy=u.col();
                    u.pad(bed,18,14,18,14);
                    bedCopy.addView(u.text("睡前 5 分钟巩固",16,u.ink,true));
                    bedCopy.addView(u.gap(4));
                    bedCopy.addView(u.text(bedSub,13,u.muted,false));
                    u.weight(bedRow,bedCopy);
                    bedRow.addView(u.space(10));
                    bedRow.addView(u.pill("去巩固",()->{Notifier.cancelBedtimeReminder(a);a.start(bedtime,"睡前巩固");}));
                    bed.addView(bedRow);
                    if(!todayNew.isEmpty()){
                        bed.addView(u.gap(10));
                        bed.addView(u.button("今日新学全刷 · "+todayNew.size()+" 题",false,()->a.start(todayNew,"今日新学快刷")));
                    }
                    l.addView(bed);
                }
            }
        }
        if(!groups.isEmpty()){
            l.addView(u.gap(16));LinearLayout tasks=sheet();
            for(Map.Entry<String,List<JSONObject>> e:groups.entrySet()){
                if(tasks.getChildCount()>0)u.rule(tasks,52);
                task(tasks,e.getKey(),e.getValue(),answers);
            }
            l.addView(tasks);
        }
        if(a.state.has("draft")){
            l.addView(u.gap(15));LinearLayout next=sheet();
            menu(next,"history","继续上次练习",a.state.optJSONObject("draft").optString("title"),()->a.resume(false));l.addView(next);
        }
        return a.scroll(l);
    }
    private LinearLayout buildReviewCard(List<String> all,List<String> left,int done,int remaining,int mins,
                                         int repeats,boolean explanation,boolean extra,boolean finished,
                                         JSONObject draft,boolean primary,int unlearned){
        if(!primary){
            LinearLayout card=u.card(),row=u.row(),copy=u.col();
            u.pad(card,18,14,18,14);
            String title=all.isEmpty()?(unlearned>0?"今日暂无复习":"复习已清空"):"今日复习已完成";
            String caption=all.isEmpty()?(unlearned>0?"学完的新考点会在次日进入复习":"已学内容均在记忆期内"):"今日已复习 "+done+" 题，明天继续";
            copy.addView(u.text(title,16,u.ink,true));
            copy.addView(u.gap(4));
            copy.addView(u.text(caption,13,u.muted,false));
            u.weight(row,copy);
            if(!all.isEmpty()){
                row.addView(u.space(10));
                row.addView(u.pill("再练一遍",()->a.start(all,"今日重练")));
            }
            card.addView(row);
            return card;
        }
        LinearLayout hero=u.card(),top=u.row(),copy=u.col();u.pad(hero,20,16,20,16);
        hero.setClipToPadding(false);hero.setClipChildren(false);
        copy.addView(u.text("今日复习",22,u.ink,true));copy.addView(u.gap(8));
        String caption=extra?"加练还剩 "+remaining+" 次 · 约 "+mins+" 分钟":
                "还剩 "+remaining+" 次复习 · 约 "+mins+" 分钟"+(repeats>0?"，含重练":"");
        copy.addView(u.text(caption,15,u.muted,false));u.weight(top,copy);
        top.addView(new Motion.Ring(u,done,all.size(),true),u.dp(72),u.dp(72));
        hero.addView(top);hero.addView(u.gap(15));
        String action=explanation?"查看本轮解析":extra?"继续加练":draft!=null||done>0?"继续复习":"开始复习";
        TextView begin=u.clearButton(action,()->{
            if(draft!=null)a.resume(true);
            else a.begin(left,"今日复习",true,null);
        });
        begin.setMinHeight(u.dp(50));begin.setTextSize(17);begin.setContentDescription(action);
        SpannableStringBuilder play=new SpannableStringBuilder("▶  ").append(action);
        Object mark=begin.getBackground() instanceof Liquid?new PlayMark((Liquid)begin.getBackground())
                :new android.text.style.RelativeSizeSpan(.74f);
        play.setSpan(mark,0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        begin.setText(play);hero.addView(begin);
        return hero;
    }
    private LinearLayout buildLearnCard(JSONObject learnProg,JSONObject learnDraft,boolean hasDraft,String learnMode,boolean includeVariants,boolean primary){
        int total=learnProg.optInt("total");
        int learned=learnProg.optInt("learned");
        int unlearned=learnProg.optInt("unlearned");
        JSONArray chapters=arr(learnProg,"chapters");
        final boolean matchDraft=hasDraft&&Learn.draftMode(learnDraft).equals(learnMode)
                &&(!Planner.LEARN_FULL.equals(learnMode)||learnDraft.optBoolean("includeVariants",includeVariants)==includeVariants);
        int recCh=0;
        if(matchDraft){
            recCh=learnDraft.optInt("chapter",0);
        }else{
            int lastCh=a.lastLearnChapter();
            if(lastCh>0){
                for(int i=0;i<chapters.length();i++){
                    JSONObject item=chapters.optJSONObject(i);
                    if(item!=null&&item.optInt("ch")==lastCh&&item.optInt("unlearned")>0){recCh=lastCh;break;}
                }
            }
            if(recCh==0)recCh=learnProg.optInt("nextChapter",0);
            if(recCh==0&&total>0&&chapters.length()>0)recCh=1;
        }
        final int targetCh=recCh;
        String chTitle="";
        int chLeft=0;
        for(int i=0;i<chapters.length();i++){
            JSONObject item=chapters.optJSONObject(i);
            if(item!=null&&item.optInt("ch")==targetCh){
                chTitle=item.optString("title");
                chLeft=item.optInt("unlearned");
                break;
            }
        }
        final int targetLeft=chLeft;
        final boolean allDone=unlearned==0;
        Runnable pickMode=()->Learn.showModeSheet(a,()->a.home(0));
        Runnable openLearn=()->{
            if(matchDraft){
                String dMode=Learn.draftMode(learnDraft);
                boolean dVar=Planner.LEARN_FULL.equals(dMode)&&learnDraft.optBoolean("includeVariants",includeVariants);
                a.startLearnBatch(learnDraft.optInt("chapter",targetCh),dMode,dVar,
                        strings(arr(learnDraft,"batchIds")),learnDraft);
                return;
            }
            if(total==0||targetCh<=0){a.open(()->Learn.chaptersPage(a));return;}
            if(allDone||targetLeft==0){a.startLearnPreview(targetCh,learnMode);return;}
            List<String> batch=Planner.nextLearnBatch(bank,a.records(),targetCh,learnMode,includeVariants);
            if(batch.isEmpty())a.startLearnPreview(targetCh,learnMode);
            else a.startLearnBatch(targetCh,learnMode,includeVariants,batch,null);
        };
        if(!primary){
            LinearLayout card=u.card(),head=u.row(),copy=u.col(),actions=u.row();
            card.setClipToPadding(false);card.setClipChildren(false);
            u.pad(card,18,15,18,16);
            copy.addView(u.text("按章学习",16,u.ink,true));
            copy.addView(u.gap(4));
            String cap=total==0?"暂无符合条件的题目"
                    :allDone?"已学完 "+learned+" / "+total+" 题 · 可速览全章"
                    :matchDraft?"已学 "+learned+" / "+total+" 题 · 上次停在第 "+targetCh+" 章"
                    :"已学 "+learned+" / "+total+" 题"+(targetCh>0?" · 第 "+targetCh+" 章":"");
            TextView capView=u.text(cap,13,u.muted,false);
            capView.setMaxLines(1);capView.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(capView);
            u.weight(head,copy);
            head.addView(u.space(10));
            TextView modeChip=u.chip(Planner.learnModeLabel(learnMode)+" ▾",u.blue,pickMode);
            modeChip.setContentDescription("切换新学范围");
            head.addView(modeChip);
            card.addView(head);
            card.addView(u.gap(12));
            if(total>0&&!allDone&&targetCh>0){
                TextView go=u.button(matchDraft?"继续第 "+targetCh+" 章":"开始第 "+targetCh+" 章",false,openLearn);
                go.setTextColor(u.blue);
                go.setMinHeight(u.dp(42));go.setTextSize(14);go.setSingleLine(true);go.setEllipsize(TextUtils.TruncateAt.END);
                u.pad(go,12,8,12,8);
                u.weight(actions,go);
                actions.addView(u.space(10));
            }
            TextView pick=u.button("选择章节 ›",false,()->a.open(()->Learn.chaptersPage(a)));
            pick.setMinHeight(u.dp(42));pick.setTextSize(14);pick.setSingleLine(true);pick.setEllipsize(TextUtils.TruncateAt.END);
            u.pad(pick,12,8,12,8);
            u.weight(actions,pick);
            card.addView(actions);
            return card;
        }
        LinearLayout hero=u.card(),top=u.row(),copy=u.col();u.pad(hero,20,16,20,16);
        hero.setClipToPadding(false);hero.setClipChildren(false);
        LinearLayout titleRow=u.row();
        u.weight(titleRow,u.text("按章学习",22,u.ink,true));
        titleRow.addView(u.pill("选择章节 ›",()->a.open(()->Learn.chaptersPage(a))));
        hero.addView(titleRow);
        hero.addView(u.gap(10));
        LinearLayout modeRow=u.row();
        modeRow.setClipChildren(false);
        TextView modeChip=u.chip(Planner.learnModeLabel(learnMode)+" ▾",u.blue,pickMode);
        modeChip.setContentDescription("切换新学范围");
        modeRow.addView(modeChip);
        copy.addView(modeRow);
        copy.addView(u.gap(8));
        String caption=total==0?"暂无符合条件的题目":
                allDone?"已学完 "+learned+" / "+total+" 题 · 点击进入考前速览":
                matchDraft?"上次停在第 "+targetCh+" 章（"+Learn.draftPhaseLabel(learnDraft)+"）":
                "已学 "+learned+" / "+total+" 题"+(targetCh>0&&!chTitle.isEmpty()?" · "+Planner.chapterLabel(targetCh,chTitle," "):"");
        TextView capView=u.text(caption,14,u.muted,false);
        capView.setMaxLines(2);capView.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(capView);
        copy.addView(u.gap(6));
        if(unlearned>0)copy.addView(u.text("先看答案建立印象，小测过关后自动入复习",13,u.blue,false));
        u.weight(top,copy);
        if(total>0){top.addView(u.space(10));top.addView(new Motion.Ring(u,learned,total,true),u.dp(68),u.dp(68));}
        hero.addView(top);hero.addView(u.gap(15));
        String action=total==0?"选择章节":allDone?"进入考前速览":matchDraft?"继续学习 · 第 "+targetCh+" 章":"开始学习 · 第 "+targetCh+" 章";
        TextView begin=u.clearButton(action,openLearn);
        begin.setMinHeight(u.dp(50));begin.setTextSize(17);begin.setContentDescription(action);
        SpannableStringBuilder play=new SpannableStringBuilder("▶  ").append(action);
        Object mark=begin.getBackground() instanceof Liquid?new PlayMark((Liquid)begin.getBackground())
                :new android.text.style.RelativeSizeSpan(.74f);
        play.setSpan(mark,0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        begin.setText(play);hero.addView(begin);
        return hero;
    }
    private LinearLayout buildModeStrip(String goal,long nowMs){
        JSONObject recs=a.records();
        LinearLayout card=u.card(),row=u.row(),copy=u.col();
        u.pad(card,18,13,18,13);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if("exam".equals(goal)){
            JSONObject st=stage();
            long left=st.isNull("left")?0L:Math.max(0L,st.optLong("left",0L));
            long examMs=LocalDate.now().plusDays(left).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            int riskCount=0,keyCount=0;
            for(JSONObject q:a.lookup.values()){
                if(q.optBoolean("extra"))continue;
                if(q.optBoolean("key"))keyCount++;
                JSONObject r=recs.optJSONObject(q.optString("id"));
                if(r!=null&&Planner.expectedRetention(r,examMs)<0.90)riskCount++;
            }
            int pct=(int)Math.round(Planner.targetRetention("exam",left)*100.0);
            copy.addView(u.text("考前重点抽测",15.5f,u.ink,true));
            copy.addView(u.gap(3));
            copy.addView(u.text((riskCount>0?"易忘风险 "+riskCount+" 题 · ":"重点 "+keyCount+" 题 · ")+"留存目标 "+pct+"%",12.5f,u.muted,false));
            u.weight(row,copy);
            row.addView(u.space(10));
            row.addView(u.pill("去抽测",()->{
                List<String> ids=Planner.modeQuickDrill(bank,a.state,"exam",12,nowMs);
                if(ids.isEmpty())a.toast("当前范围暂无可抽测题目");
                else a.start(ids,"考前重点抽测");
            }));
        }else if("apply".equals(goal)){
            int practicalCount=0;
            List<String> weakPractical=new ArrayList<>();
            for(JSONObject q:a.lookup.values()){
                if(q.optBoolean("extra"))continue;
                String k=Planner.kind(q);
                if("math".equals(k)||"quiz".equals(k)||"judge".equals(k)){
                    practicalCount++;
                    JSONObject r=recs.optJSONObject(q.optString("id"));
                    if(r!=null&&r.optInt("rating",2)<2)weakPractical.add(q.optString("id"));
                }
            }
            copy.addView(u.text("专项实战刷题",15.5f,u.ink,true));
            copy.addView(u.gap(3));
            copy.addView(u.text("选择/判断/计算 "+practicalCount+" 题 · 实时计时少提示",12.5f,u.muted,false));
            u.weight(row,copy);
            row.addView(u.space(10));
            if(!weakPractical.isEmpty()){
                row.addView(u.pill("错题清零",()->a.start(weakPractical,"错题清零")));
                row.addView(u.space(6));
            }
            row.addView(u.pill("实战 10 题",()->{
                List<String> ids=Planner.modeQuickDrill(bank,a.state,"apply",10,nowMs);
                if(ids.isEmpty())a.toast("当前范围暂无可练习题目");
                else a.start(ids,"实战专项训练");
            }));
        }else{
            int leechCount=0,matureCount=0;
            for(JSONObject q:a.lookup.values()){
                if(q.optBoolean("extra"))continue;
                JSONObject r=recs.optJSONObject(q.optString("id"));
                if(r==null)continue;
                if(Planner.leech(r))leechCount++;
                else if(r.optInt("rating",0)==2&&r.optInt("clean",r.optInt("stage"))>=2)matureCount++;
            }
            copy.addView(u.text("长效抗遗忘巩固",15.5f,u.ink,true));
            copy.addView(u.gap(3));
            copy.addView(u.text(leechCount>0?"易忘顽固 "+leechCount+" 题 · 优先拆解防重复忘":"长期掌握 "+matureCount+" 题 · 90% 稳健间隔",12.5f,u.muted,false));
            u.weight(row,copy);
            row.addView(u.space(10));
            if(leechCount>0){
                row.addView(u.pill("专攻顽固题",()->{
                    List<String> ids=Planner.modeQuickDrill(bank,a.state,"memory",10,nowMs);
                    if(ids.isEmpty())a.toast("暂无顽固题");
                    else a.start(ids,"顽固题巩固");
                }));
            }else{
                row.addView(u.pill("记忆曲线",()->a.open(recap::stats)));
            }
        }
        card.addView(row);
        return card;
    }
    void task(LinearLayout card,String section,List<JSONObject> items,JSONObject answers){
        LinearLayout row=u.row();u.pad(row,18,12,18,12);row.setMinimumHeight(u.dp(69));
        int done=0;
        Set<String> summary=new LinkedHashSet<>();
        List<String> ids=new ArrayList<>(),pending=new ArrayList<>();
        for(JSONObject item:items){
            String id=item.optString("id");ids.add(id);if(answers.has(id))done++;else pending.add(id);
            JSONObject q=a.lookup.get(id);
            summary.add(q.optString("concept",topics.optString(q.optInt("ch")-1)));
        }
        row.addView(new Motion.Ring(u,done,items.size(),false),u.dp(23),u.dp(23));row.addView(u.space(13));
        LinearLayout middle=u.col();TextView label=u.text(section(section),17,u.ink,true);
        middle.addView(label);middle.addView(u.gap(4));
        TextView detail=u.text(TextUtils.join("、",summary),13,u.muted,false);detail.setMaxLines(1);detail.setEllipsize(TextUtils.TruncateAt.END);
        middle.addView(detail);u.weight(row,middle);row.addView(u.space(8));
        row.addView(u.text(pending.isEmpty()?"已完成":(done==0?"":done+" / ")+items.size()+" 题",14,pending.isEmpty()?u.green:u.muted,false));
        row.addView(u.space(6));View arrow=u.icon("right",u.muted,14);row.addView(arrow);
        card.addView(row);Motion.Fold fold=new Motion.Fold(u).contour(18,0,18,16,16,true);card.addView(fold);
        Runnable populate=()->{
            if(fold.getChildCount()!=0)return;
            LinearLayout questions=u.col();u.pad(questions,18,0,18,16);
            LinearLayout panel=u.col();panel.setBackground(u.round(u.mix(u.bg,u.wash,.38f),16));u.pad(panel,15,4,15,14);
            panel.addView(u.gap(8));
            int seconds=0;for(String id:pending)seconds+=Planner.cost(a.lookup.get(id));
            panel.addView(u.text("共 "+ids.size()+" 题 · "+(seconds==0?"已完成":"约 "+(Math.round(seconds/6f)/10f)+" 分钟"),13,u.blue,false));
            int size=Math.min(16,items.size());
            for(int i=0;i<size;i++){
                JSONObject entry=items.get(i);String id=entry.optString("id");
                JSONObject q=a.lookup.get(id);String status=answers.has(id)?new String[]{"没记住","有点模糊","记住了"}[answers.optInt(id)]:entry.optString("why");
                if(i>0)u.rule(panel,0);
                panel.addView(a.questionRow(q,status+"   "+q.optString("ref")));
            }
            if(items.size()>size)panel.addView(u.text("预览前 16 题，开始练习后可答完整一组",13,u.muted,false));
            panel.addView(u.button(pending.isEmpty()?"重练这组":"练习这组  ·  "+pending.size()+" 题",false,()->a.start(pending.isEmpty()?ids:pending,section(section))));questions.addView(panel);fold.addView(questions);
        };
        if(openSections.contains(section)){
            populate.run();fold.open=true;fold.fraction=1;fold.setVisibility(View.VISIBLE);arrow.setRotation(90);label.setTextColor(u.blue);
        }
        Liquid.installGhost(u,row,18,6,2,()->{
            populate.run();fold.toggle();if(fold.open)openSections.add(section);else openSections.remove(section);
            label.setTextColor(fold.open?u.blue:u.ink);
            if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled())
                arrow.animate().rotation(fold.open?90:0).setInterpolator(new android.view.animation.PathInterpolator(.2f,.69f,.23f,1)).setDuration(202).start();
            else arrow.setRotation(fold.open?90:0);
        });
    }
    void menu(LinearLayout card,String symbol,String title,String info,Runnable click){
        if(card.getChildCount()>0)u.rule(card,53);
        LinearLayout row=u.row();u.pad(row,17,10,15,10);row.setMinimumHeight(u.dp(48));
        row.addView(u.icon(symbol,u.ink,20));row.addView(u.space(14));
        TextView t=u.text(title,16,u.ink,false);u.weight(row,t);
        if(info!=null&&!info.isEmpty()){
            TextView d=u.text(info,14,u.muted,false);d.setMaxWidth(u.dp(134));d.setMaxLines(1);d.setEllipsize(TextUtils.TruncateAt.END);row.addView(d);row.addView(u.space(7));
        }
        row.addView(u.icon("right",u.muted,15));Liquid.installGhost(u,row,18,6,2,click);card.addView(row);
    }
    View me(){
        LinearLayout l=content(),h=u.row();u.pad(h,5,6,5,0);u.weight(h,u.text("我",30,u.ink,true));
        h.addView(u.text("连续 "+Planner.streak(a.state.optJSONObject("days"),System.currentTimeMillis())+" 天",15,u.muted,false));
        l.addView(h);TextView name=u.text(bank.optString("title"),14,u.muted,false);u.pad(name,5,6,5,14);l.addView(name);
        LinearLayout s=sheet();l.addView(s);
        menu(s,"switch","我的题库","切换 · AI 导入",()->a.open(a.files::banks));
        menu(s,"bank","考点卡库",a.lookup.size()+" 题",()->a.open(new Library(a,false)::view));
        menu(s,"star","我的收藏",arr(a.state,"saved").length()+" 题",()->a.open(new Library(a,true)::view));
        menu(s,"calendar","练习回顾","今天已练 "+a.todayAnswers().length()+" 题",()->a.open(recap::calendar));
        menu(s,"stats","学习记录","掌握情况",()->a.open(recap::stats));
        l.addView(u.gap(12));s=sheet();l.addView(s);
        menu(s,"plan","学习计划","每天 "+a.profile().optInt("minutes")+" 分钟",()->a.open(this::settings));
        menu(s,"book",stage().optString("goal").equals("exam")?"考前安排":"复习安排",Planner.goalLabel(stage().optString("goal")),()->a.open(this::timeline));
        menu(s,"clock","明日预告","",()->a.open(recap::forecast));
        menu(s,"theme","外观",modeName(u.mode),()->a.open(this::themes));
        menu(s,"bell","消息通知",Notifier.summary(a),()->a.open(this::notifications));
        menu(s,"settings","练习偏好与备份","",()->a.open(a.files::backups));
        menu(s,"update","检查更新",Updater.menuSummary(a),()->a.open(this::updates));
        return a.scroll(l);
    }
    private String modeName(int mode){
        return mode==Ui.LIGHT?"浅色":mode==Ui.DARK?"深色":"跟随系统";
    }
    // Draw both palettes in the same geometry so the split preview can show
    // what changes when Android switches between day and night.
    private final class Preview extends View {
        final int mode;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Preview(int mode){super(a);this.mode=mode;}
        private void panel(Canvas c,boolean dark){
            paint.setColor(dark?0xff0a0b0e:0xfff0f2f6);
            c.drawRoundRect(1,1,55,87,11,11,paint);
            paint.setColor(dark?0xfff7f7f9:0xff111215);
            c.drawRoundRect(20,5,36,8,2,2,paint);
            c.drawRoundRect(8,16,29,20,2,2,paint);
            paint.setColor(dark?0xff28292e:Color.WHITE);
            c.drawRoundRect(7,25,49,50,6,6,paint);
            c.drawRoundRect(7,54,49,74,6,6,paint);
            paint.setColor(dark?0xffc6c8ce:0xff555963);
            c.drawRoundRect(12,30,29,33,1,1,paint);
            paint.setColor(0xff0879f8);
            c.drawRoundRect(12,38,44,45,4,4,paint);
            paint.setColor(dark?0xff595c65:0xffc5c8ce);
            c.drawRoundRect(12,59,36,62,1,1,paint);
            c.drawRoundRect(12,66,41,69,1,1,paint);
        }
        @Override protected void onDraw(Canvas c){
            c.save();c.scale(getWidth()/56f,getHeight()/88f);
            panel(c,mode==Ui.DARK);
            if(mode==Ui.SYSTEM){
                c.save();c.clipRect(28,0,56,88);panel(c,true);c.restore();
            }
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.4f);
            paint.setColor(u.dark?0xff85878c:0xff989ba2);
            c.drawRoundRect(1,1,55,87,11,11,paint);
            paint.setStyle(Paint.Style.FILL);c.restore();
        }
    }
    View themes(){
        LinearLayout l=a.page("外观"),s=u.card(),choices=u.row();
        u.pad(s,7,14,7,10);s.addView(choices);l.addView(s);
        for(int mode:new int[]{Ui.LIGHT,Ui.DARK,Ui.SYSTEM}){
            boolean active=u.mode==mode;
            LinearLayout tile=u.col();tile.setGravity(Gravity.CENTER);
            tile.setSelected(active);
            tile.addView(new Preview(mode),u.dp(56),u.dp(88));tile.addView(u.gap(11));
            TextView name=u.text(modeName(mode),15,active?u.blue:u.ink,active);name.setGravity(Gravity.CENTER);
            tile.addView(name);tile.addView(u.gap(10));
            FrameLayout mark=new FrameLayout(a);
            android.graphics.drawable.GradientDrawable circle=u.round(active?u.button:Color.TRANSPARENT,12);
            if(active)mark.addView(u.icon("check",Color.WHITE,16),new FrameLayout.LayoutParams(u.dp(16),u.dp(16),Gravity.CENTER));
            else circle.setStroke(Math.max(1,u.dp(1.3f)),Ui.alpha(u.muted,140));
            mark.setBackground(circle);tile.addView(mark,u.dp(22),u.dp(22));
            Liquid.installAccent(u,tile,active?u.blue:0,18,()->a.appearance(mode,u.glass));
            u.pad(tile,6,10,6,10);
            if(active)FrameLight.illuminate(tile,u,true,EdgeBeam.BLUE);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
            lp.leftMargin=u.dp(3);lp.rightMargin=u.dp(3);
            choices.addView(tile,lp);
        }
        LinearLayout control=u.card();u.pad(control,18,6,18,6);
        Switch toggle=GlassSheet.preference(u,"液态玻璃",u.glass);
        toggle.setOnCheckedChangeListener((v,b)->a.appearance(u.mode,b));
        control.addView(toggle);l.addView(u.gap(16));l.addView(control);
        return a.pageScroll(l);
    }
    View notifications(){
        LinearLayout l=a.page("消息通知");
        boolean[] updating={false};
        boolean initialEnabled=Notifier.isEnabled(a);

        LinearLayout warnCard=u.card();
        TextView warnTitle=u.text("系统通知未开启",17,u.amber,true);
        warnCard.addView(warnTitle);
        warnCard.addView(u.gap(6));
        TextView warnBody=u.text("请前往系统设置允许知返发送通知，才能按时收到复习与后台制题提醒。",14,u.muted,false);
        warnCard.addView(warnBody);
        warnCard.addView(u.gap(14));
        warnCard.addView(u.clearButton("前往系统设置",a::openNoticeSettings));
        View warnGap=u.gap(16);
        boolean showWarn=initialEnabled&&!CalendarSync.isActive(a)&&!Notifier.canPostStudy(a);
        if(showWarn&&Notifier.canPost(a)){
            warnTitle.setText("「学习提醒」渠道已静音");
            warnBody.setText("系统里已关闭「学习提醒」通知渠道，请前往系统设置重新打开，否则定时提醒无法弹出。");
        }
        warnCard.setVisibility(showWarn?View.VISIBLE:View.GONE);
        warnGap.setVisibility(showWarn?View.VISIBLE:View.GONE);
        l.addView(warnCard);
        l.addView(warnGap);

        LinearLayout exactCard=u.card();
        exactCard.addView(u.text("建议开启准点提醒",17,u.amber,true));
        exactCard.addView(u.gap(6));
        exactCard.addView(u.text("当前为省电模糊定时，关掉应用后系统可能延迟 10–60 分钟甚至丢弃提醒。授予「闹钟和提醒」后将启用强力准点闹钟，划掉后台也能按点唤醒。",14,u.muted,false));
        exactCard.addView(u.gap(14));
        exactCard.addView(u.clearButton("开启准点提醒",a::openExactAlarmSettings));
        View exactGap=u.gap(16);
        boolean showExact=initialEnabled&&!CalendarSync.isActive(a)&&Notifier.canPostStudy(a)&&!Notifier.canScheduleExact(a);
        exactCard.setVisibility(showExact?View.VISIBLE:View.GONE);
        exactGap.setVisibility(showExact?View.VISIBLE:View.GONE);
        l.addView(exactCard);
        l.addView(exactGap);

        LinearLayout batteryCard=u.card();
        batteryCard.addView(u.text("建议关闭电池优化",17,u.amber,true));
        batteryCard.addView(u.gap(6));
        batteryCard.addView(u.text("部分安卓与国产系统会在划掉应用后限制后台唤醒。请将知返的电池策略设为「无限制」，并在应用详情中允许后台运行/自启动。",14,u.muted,false));
        batteryCard.addView(u.gap(14));
        LinearLayout batRow=u.row();
        u.weight(batRow,u.clearButton("关闭电池优化",a::openBatterySettings));
        batRow.addView(u.space(10));
        u.weight(batRow,u.button("应用详情 / 自启动",false,a::openAppDetailsSettings));
        batteryCard.addView(batRow);
        View batteryGap=u.gap(16);
        boolean showBattery=initialEnabled&&!CalendarSync.isActive(a)&&Notifier.canPostStudy(a)&&!Notifier.isBatteryUnrestricted(a);
        batteryCard.setVisibility(showBattery?View.VISIBLE:View.GONE);
        batteryGap.setVisibility(showBattery?View.VISIBLE:View.GONE);
        l.addView(batteryCard);
        l.addView(batteryGap);

        LinearLayout master=u.card();
        u.pad(master,18,10,18,14);
        Switch masterSwitch=GlassSheet.preference(u,"开启消息通知",initialEnabled);
        master.addView(masterSwitch);
        master.addView(u.gap(4));
        master.addView(u.text("完全离线运行，重启手机后自动恢复定时提醒。",13,u.muted,false));
        l.addView(master);
        l.addView(u.gap(16));

        final Runnable[] refreshDiag=new Runnable[1];
        final Runnable[] syncRef=new Runnable[1];

        boolean initialCalOn=CalendarSync.isEnabled(a);
        boolean initialCalPerm=CalendarSync.hasPermission(a);
        LinearLayout calCard=u.card();
        u.pad(calCard,18,10,18,14);
        Switch calSwitch=GlassSheet.preference(u,"同步到系统日历（免后台）",initialCalOn);
        calSwitch.setEnabled(initialEnabled);
        calCard.addView(calSwitch);
        calCard.addView(u.gap(4));
        calCard.addView(u.text("将未来 3 天复习与巩固日程写入系统日历。无需开启自启动或后台高耗电，划掉后台也能由系统日历准点弹窗；今日学完后自动取消当日日程。",13,u.muted,false));
        calCard.addView(u.gap(8));
        String initCalErr=Notifier.prefs(a).getString(CalendarSync.KEY_CAL_LAST_ERROR,"").trim();
        int initCalColor=!initCalErr.isEmpty()?u.amber:CalendarSync.isActive(a)?u.blue:u.muted;
        TextView calStatus=u.text(CalendarSync.statusSummary(a),13,initCalColor,false);
        calCard.addView(calStatus);
        LinearLayout calActions=u.row();
        View calActionsGap=u.gap(12);
        boolean[] calTesting={false};
        TextView calTestBtn=u.clearButton("1 分钟后日历测试",()->{
            if(calTesting[0])return;
            calTesting[0]=true;
            a.toast("正在写入系统日历测试…");
            a.worker.execute(()->{
                long at=CalendarSync.scheduleTestEventNow(a);
                a.runOnUiThread(()->{
                    calTesting[0]=false;
                    if(a.isFinishing()||a.isDestroyed())return;
                    if(at>0L){
                        String when=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date(at));
                        a.toast("已写入系统日历测试（"+when+" 提醒），可直接划掉后台等待弹窗");
                    }else{
                        a.toast("写入日历测试失败，请检查日历权限或系统日历应用");
                    }
                    if(refreshDiag[0]!=null)refreshDiag[0].run();
                });
            });
        });
        TextView calOpenBtn=u.button("打开系统日历",false,()->{
            if(!CalendarSync.openSystemCalendar(a,CalendarSync.lastNextMillis(a))){
                a.toast("未找到系统日历应用");
            }
        });
        u.weight(calActions,calTestBtn);
        calActions.addView(u.space(10));
        u.weight(calActions,calOpenBtn);
        boolean showCalActions=initialEnabled&&initialCalOn&&initialCalPerm;
        calActionsGap.setVisibility(showCalActions?View.VISIBLE:View.GONE);
        calActions.setVisibility(showCalActions?View.VISIBLE:View.GONE);
        calCard.addView(calActionsGap);
        calCard.addView(calActions);
        View calManualGap=u.gap(10);
        TextView calManualBtn=u.button("手动写入一条日历（零权限）",false,()->{
            String courseTitle=(a.bank!=null)?a.bank.optString("title","知返复习"):"知返复习";
            String desc="打开知返：zhifan://notice/daily\n"+CalendarSync.EVENT_MARKER;
            if(!CalendarSync.openManualInsert(a,Notifier.dailyMinutes(a),"知返 · 今日复习（"+courseTitle+"）",desc)){
                a.toast("未找到系统日历应用");
            }
        });
        boolean showCalManual=initialEnabled&&!showCalActions;
        calManualGap.setVisibility(showCalManual?View.VISIBLE:View.GONE);
        calManualBtn.setVisibility(showCalManual?View.VISIBLE:View.GONE);
        calCard.addView(calManualGap);
        calCard.addView(calManualBtn);
        calCard.setAlpha(initialEnabled?1f:.48f);
        l.addView(calCard);
        l.addView(u.gap(16));

        calSwitch.setOnCheckedChangeListener((v,checked)->{
            if(updating[0])return;
            if(!checked){
                CalendarSync.setEnabled(a,false);
                a.tabs=null;
                if(syncRef[0]!=null)syncRef[0].run();
                return;
            }
            if(!CalendarSync.hasPermission(a)){
                updating[0]=true;
                calSwitch.setChecked(false);
                updating[0]=false;
                a.requestCalendarPermission(granted->{
                    if(a.isFinishing()||a.isDestroyed())return;
                    if(granted){
                        CalendarSync.setEnabled(a,true);
                        updating[0]=true;
                        calSwitch.setChecked(true);
                        updating[0]=false;
                        a.tabs=null;
                        if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled())
                            FrameLight.illuminate(calCard,u,true,EdgeBeam.BLUE);
                        if(syncRef[0]!=null)syncRef[0].run();
                        CalendarSync.syncAsync(a,true,()->a.runOnUiThread(()->{
                            if(a.isFinishing()||a.isDestroyed())return;
                            a.tabs=null;
                            if(syncRef[0]!=null)syncRef[0].run();
                        }));
                    }else{
                        new GlassSheet(a).setTitle("需要日历权限")
                                .setMessage("授予日历读写权限后，知返会自动将未来 3 天提醒同步到系统日历（不读取你的其他日程）。也可选择零权限手动写入一条重复日程。")
                                .setNegativeButton("暂不",null)
                                .setNeutralButton("手动写一条日历",(d,w)->{
                                    String courseTitle=(a.bank!=null)?a.bank.optString("title","知返复习"):"知返复习";
                                    String desc="打开知返：zhifan://notice/daily\n"+CalendarSync.EVENT_MARKER;
                                    if(!CalendarSync.openManualInsert(a,Notifier.dailyMinutes(a),"知返 · 今日复习（"+courseTitle+"）",desc)){
                                        a.toast("未找到系统日历应用");
                                    }
                                })
                                .setPositiveButton("前往应用详情",(d,w)->a.openAppDetailsSettings())
                                .show();
                        if(syncRef[0]!=null)syncRef[0].run();
                    }
                });
                return;
            }
            CalendarSync.setEnabled(a,true);
            a.tabs=null;
            if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled())
                FrameLight.illuminate(calCard,u,true,EdgeBeam.BLUE);
            if(syncRef[0]!=null)syncRef[0].run();
            CalendarSync.syncAsync(a,true,()->a.runOnUiThread(()->{
                if(a.isFinishing()||a.isDestroyed())return;
                a.tabs=null;
                if(syncRef[0]!=null)syncRef[0].run();
            }));
        });

        LinearLayout schedules=u.card();
        u.pad(schedules,18,10,18,12);
        TimedReminderRow dailyRow=addTimedReminderRow(schedules,"每日复习提醒","今日计划未完成时提醒，已完成自动跳过",
                initialEnabled,Notifier.isDailyOn(a),Notifier.dailyMinutes(a),Notifier.PRESETS_DAILY,
                b->{Notifier.setDailyOn(a,b);a.tabs=null;if(refreshDiag[0]!=null)refreshDiag[0].run();},
                m->{Notifier.setDailyMinutes(a,m);a.tabs=null;if(refreshDiag[0]!=null)refreshDiag[0].run();});
        u.rule(schedules,0);
        TimedReminderRow bedtimeRow=addTimedReminderRow(schedules,"睡前 5 分钟巩固","有今日薄弱题或明日易忘题时提醒，点击直达巩固",
                initialEnabled,Notifier.isBedtimeOn(a),Notifier.bedtimeMinutes(a),Notifier.PRESETS_BEDTIME,
                b->{Notifier.setBedtimeOn(a,b);a.tabs=null;if(refreshDiag[0]!=null)refreshDiag[0].run();},
                m->{Notifier.setBedtimeMinutes(a,m);a.tabs=null;if(refreshDiag[0]!=null)refreshDiag[0].run();});
        u.rule(schedules,0);
        TimedReminderRow guardRow=addTimedReminderRow(schedules,"考前与断签保护","临考未完成计划、连续学习将断签或到期题堆积时提醒",
                initialEnabled,Notifier.isGuardOn(a),Notifier.guardMinutes(a),Notifier.PRESETS_GUARD,
                b->{Notifier.setGuardOn(a,b);a.tabs=null;if(refreshDiag[0]!=null)refreshDiag[0].run();},
                m->{Notifier.setGuardMinutes(a,m);a.tabs=null;if(refreshDiag[0]!=null)refreshDiag[0].run();});
        schedules.setAlpha(initialEnabled?1f:.48f);
        l.addView(schedules);
        l.addView(u.gap(16));

        LinearLayout taskCard=u.card();
        u.pad(taskCard,18,10,18,14);
        Switch aiSwitch=GlassSheet.preference(u,"AI 制题完成通知",Notifier.isAiOn(a));
        aiSwitch.setEnabled(initialEnabled);
        aiSwitch.setOnCheckedChangeListener((v,checked)->{
            if(updating[0])return;
            Notifier.setAiOn(a,checked);
            a.tabs=null;
            if(refreshDiag[0]!=null)refreshDiag[0].run();
        });
        taskCard.addView(aiSwitch);
        taskCard.addView(u.gap(4));
        taskCard.addView(u.text("切到后台等待 AI 生成题库时，完成或出错后发系统通知。",13,u.muted,false));
        taskCard.setAlpha(initialEnabled?1f:.48f);
        l.addView(taskCard);
        LinearLayout diagCard=u.card();
        diagCard.addView(u.text("状态与自测",17,u.ink,true));
        diagCard.addView(u.gap(8));
        TextView nextDiag=u.text(Notifier.nextScheduleSummary(a),13,u.muted,false);
        diagCard.addView(nextDiag);
        diagCard.addView(u.gap(4));
        TextView lastDiag=u.text(Notifier.lastDiagSummary(a),13,u.muted,false);
        diagCard.addView(lastDiag);
        refreshDiag[0]=()->{
            String calErr=Notifier.prefs(a).getString(CalendarSync.KEY_CAL_LAST_ERROR,"").trim();
            calStatus.setText(CalendarSync.statusSummary(a));
            calStatus.setTextColor(!calErr.isEmpty()?u.amber:CalendarSync.isActive(a)?u.blue:u.muted);
            nextDiag.setText(Notifier.nextScheduleSummary(a));
            lastDiag.setText(Notifier.lastDiagSummary(a));
        };
        diagCard.addView(u.gap(14));
        LinearLayout testRow=u.row();
        TextView testNow=u.button("立即发测试通知",false,()->{
            boolean ok=Notifier.postTestNow(a);
            a.toast(ok?"已发送测试通知":"系统通知或渠道未开启");
            nextDiag.setText(Notifier.nextScheduleSummary(a));
            lastDiag.setText(Notifier.lastDiagSummary(a));
        });
        TextView testAlarm=u.button("10 秒后定时测试",false,()->{
            if(!Notifier.canPostStudy(a)){
                a.toast("请先开启系统通知权限与「学习提醒」渠道");
                return;
            }
            if(!Notifier.canScheduleExact(a)){
                new GlassSheet(a).setTitle("未开启准点闹钟权限")
                        .setMessage("当前未授予「闹钟和提醒」权限，关掉应用后 10 秒测试可能被系统延迟 10–60 分钟。建议先开启准点权限再测。")
                        .setPositiveButton("去开启准点权限",(d,w)->a.openExactAlarmSettings())
                        .setNegativeButton("仍预约模糊测试",(d,w)->{
                            long at=Notifier.scheduleTestAlarm(a,10);
                            if(at>0L)a.toast("已预约模糊测试（可能延迟）");
                            else a.toast("当前系统无法创建定时提醒");
                            nextDiag.setText(Notifier.nextScheduleSummary(a));
                            lastDiag.setText(Notifier.lastDiagSummary(a));
                        }).show();
                return;
            }
            long at=Notifier.scheduleTestAlarm(a,10);
            if(at>0L)a.toast("已预约 10 秒后强力准点测试，可直接划掉后台观察");
            else a.toast("当前系统无法创建定时提醒");
            nextDiag.setText(Notifier.nextScheduleSummary(a));
            lastDiag.setText(Notifier.lastDiagSummary(a));
        });
        u.weight(testRow,testNow);
        testRow.addView(u.space(10));
        u.weight(testRow,testAlarm);
        diagCard.addView(testRow);
        l.addView(u.gap(16));
        l.addView(diagCard);
        l.addView(u.gap(14));
        l.addView(u.text("定时提醒会按当前课程的记忆曲线与学习计划动态计算；国产系统若仍收不到，请在应用信息中允许「后台运行 / 自启动」并关闭电池优化。",13,u.muted,false));

        syncRef[0]=()->{
            boolean enabled=Notifier.isEnabled(a);
            boolean calOn=CalendarSync.isEnabled(a);
            boolean calPerm=CalendarSync.hasPermission(a);
            boolean calActive=CalendarSync.isActive(a);
            boolean canPostStudy=Notifier.canPostStudy(a);
            boolean warn=enabled&&!calActive&&!canPostStudy;
            if(warn&&Notifier.canPost(a)){
                warnTitle.setText("「学习提醒」渠道已静音");
                warnBody.setText("系统里已关闭「学习提醒」通知渠道，请前往系统设置重新打开，否则定时提醒无法弹出。");
            }else{
                warnTitle.setText("系统通知未开启");
                warnBody.setText("请前往系统设置允许知返发送通知，才能按时收到复习与后台制题提醒。");
            }
            warnCard.setVisibility(warn?View.VISIBLE:View.GONE);
            warnGap.setVisibility(warn?View.VISIBLE:View.GONE);
            boolean exactWarn=enabled&&!calActive&&canPostStudy&&!Notifier.canScheduleExact(a);
            exactCard.setVisibility(exactWarn?View.VISIBLE:View.GONE);
            exactGap.setVisibility(exactWarn?View.VISIBLE:View.GONE);
            boolean batWarn=enabled&&!calActive&&canPostStudy&&!Notifier.isBatteryUnrestricted(a);
            batteryCard.setVisibility(batWarn?View.VISIBLE:View.GONE);
            batteryGap.setVisibility(batWarn?View.VISIBLE:View.GONE);
            String calErr=Notifier.prefs(a).getString(CalendarSync.KEY_CAL_LAST_ERROR,"").trim();
            calStatus.setText(CalendarSync.statusSummary(a));
            calStatus.setTextColor(!calErr.isEmpty()?u.amber:calActive?u.blue:u.muted);
            boolean calActShow=enabled&&calOn&&calPerm;
            calActionsGap.setVisibility(calActShow?View.VISIBLE:View.GONE);
            calActions.setVisibility(calActShow?View.VISIBLE:View.GONE);
            boolean calManShow=enabled&&!calActShow;
            calManualGap.setVisibility(calManShow?View.VISIBLE:View.GONE);
            calManualBtn.setVisibility(calManShow?View.VISIBLE:View.GONE);
            nextDiag.setText(Notifier.nextScheduleSummary(a));
            lastDiag.setText(Notifier.lastDiagSummary(a));
            boolean anim=android.animation.ValueAnimator.areAnimatorsEnabled();
            if(anim){
                calCard.animate().alpha(enabled?1f:.48f).setDuration(220).setInterpolator(u.smooth).start();
                schedules.animate().alpha(enabled?1f:.48f).setDuration(220).setInterpolator(u.smooth).start();
                taskCard.animate().alpha(enabled?1f:.48f).setDuration(220).setInterpolator(u.smooth).start();
            }else{
                calCard.setAlpha(enabled?1f:.48f);
                schedules.setAlpha(enabled?1f:.48f);
                taskCard.setAlpha(enabled?1f:.48f);
            }
            calSwitch.setEnabled(enabled);
            aiSwitch.setEnabled(enabled);
            dailyRow.sync(enabled,Notifier.isDailyOn(a),Notifier.dailyMinutes(a),false);
            bedtimeRow.sync(enabled,Notifier.isBedtimeOn(a),Notifier.bedtimeMinutes(a),false);
            guardRow.sync(enabled,Notifier.isGuardOn(a),Notifier.guardMinutes(a),false);
        };

        masterSwitch.setOnCheckedChangeListener((v,checked)->{
            if(updating[0])return;
            if(!checked){
                Notifier.setEnabled(a,false);
                a.tabs=null;
                syncRef[0].run();
                return;
            }
            boolean calReady=CalendarSync.isEnabled(a)&&CalendarSync.hasPermission(a);
            if(!calReady&&!Notifier.hasPermission(a)){
                updating[0]=true;
                masterSwitch.setChecked(false);
                updating[0]=false;
                a.requestNoticePermission(granted->{
                    if(granted){
                        Notifier.setEnabled(a,true);
                        updating[0]=true;
                        masterSwitch.setChecked(true);
                        updating[0]=false;
                        a.tabs=null;
                        if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled())
                            FrameLight.illuminate(master,u,true,EdgeBeam.BLUE);
                        syncRef[0].run();
                    }else{
                        Notifier.setEnabled(a,false);
                        a.tabs=null;
                        boolean permanent=android.os.Build.VERSION.SDK_INT>=33
                                &&!a.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS);
                        if(permanent||!Notifier.systemEnabled(a)){
                            new GlassSheet(a).setTitle("需要通知权限")
                                    .setMessage("系统已拒绝通知权限，请前往系统设置手动开启后重试。")
                                    .setNegativeButton("暂不",null)
                                    .setPositiveButton("前往系统设置",(d,w)->a.openNoticeSettings())
                                    .show();
                        }else{
                            a.toast("需要通知权限才能发送提醒");
                        }
                        syncRef[0].run();
                    }
                });
                return;
            }
            Notifier.setEnabled(a,true);
            a.tabs=null;
            if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled())
                FrameLight.illuminate(master,u,true,EdgeBeam.BLUE);
            syncRef[0].run();
            if(!calReady&&!Notifier.canScheduleExact(a)){
                new GlassSheet(a).setTitle("开启准点提醒")
                        .setMessage("授予「闹钟和提醒」权限后，知返将启用强力准点闹钟；或者直接在下方开启「同步到系统日历（免后台）」，划掉后台也能准点送达。")
                        .setNegativeButton("稍后",null)
                        .setPositiveButton("去开启",(d,w)->a.openExactAlarmSettings())
                        .show();
            }
        });
        return a.pageScroll(l);
    }
    private final class TimedReminderRow {
        final Switch sw;
        final LinearLayout timeRow;
        final TextView timeLabel,timeVal;
        final String title;
        final int[] presets;
        final java.util.function.IntConsumer onTime;
        boolean masterEnabled,on;
        int minutes;

        TimedReminderRow(Switch sw,LinearLayout timeRow,TextView timeLabel,TextView timeVal,
                         String title,int[] presets,boolean masterEnabled,boolean on,int minutes,
                         java.util.function.IntConsumer onTime){
            this.sw=sw;this.timeRow=timeRow;this.timeLabel=timeLabel;this.timeVal=timeVal;
            this.title=title;this.presets=presets;this.onTime=onTime;
            this.masterEnabled=masterEnabled;this.on=on;this.minutes=minutes;
        }
        void sync(boolean nextMaster,boolean nextOn,int nextMin,boolean pulseTime){
            masterEnabled=nextMaster;on=nextOn;minutes=nextMin;
            sw.setEnabled(nextMaster);
            boolean active=nextMaster&&nextOn;
            timeLabel.setTextColor(nextOn?u.ink:u.muted);
            timeVal.setText(Notifier.formatTime(nextMin)+" · "+Notifier.periodLabel(nextMin)+"  ›");
            timeVal.setTextColor(active?u.blue:u.muted);
            timeVal.setEnabled(active);
            Liquid.setAccent(u,timeVal,active?u.blue:0,17);
            u.pad(timeVal,12,6,12,6);
            timeRow.setEnabled(active);
            float targetAlpha=(nextMaster&&!nextOn)?.58f:1f;
            if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                timeRow.animate().alpha(targetAlpha).setDuration(180).setInterpolator(u.smooth).start();
                if(pulseTime&&u.glass){
                    FrameLight.illuminate(timeVal,u,true,EdgeBeam.BLUE);
                }
            }else{
                timeRow.setAlpha(targetAlpha);
            }
        }
    }
    private TimedReminderRow addTimedReminderRow(LinearLayout card,String title,String desc,
                                                 boolean masterEnabled,boolean on,int minutes,int[] presets,
                                                 java.util.function.Consumer<Boolean> onToggle,
                                                 java.util.function.IntConsumer onTime){
        LinearLayout block=u.col();
        u.pad(block,0,4,0,4);
        Switch sw=GlassSheet.preference(u,title,on);
        sw.setEnabled(masterEnabled);
        block.addView(sw);
        block.addView(u.text(desc,13,u.muted,false));
        LinearLayout timeRow=u.row();
        u.pad(timeRow,8,10,8,6);
        timeRow.setMinimumHeight(u.dp(44));
        TextView timeLabel=u.text("提醒时间",15,on?u.ink:u.muted,false);
        u.weight(timeRow,timeLabel);
        timeRow.addView(u.space(12));
        boolean activeNow=masterEnabled&&on;
        TextView val=u.text(Notifier.formatTime(minutes)+" · "+Notifier.periodLabel(minutes)+"  ›",14,activeNow?u.blue:u.muted,true);
        val.setGravity(Gravity.CENTER);
        val.setMinHeight(u.dp(34));
        TimedReminderRow holder=new TimedReminderRow(sw,timeRow,timeLabel,val,title,presets,masterEnabled,on,minutes,onTime);
        Runnable openPicker=()->{
            if(!holder.masterEnabled||!holder.on)return;
            TimeSheet.show(a,u,holder.title,holder.minutes,holder.presets,picked->{
                holder.onTime.accept(picked);
                holder.sync(holder.masterEnabled,holder.on,picked,true);
            });
        };
        Liquid.installAccent(u,val,activeNow?u.blue:0,17,openPicker);
        u.pad(val,12,6,12,6);
        val.setEnabled(activeNow);
        timeRow.addView(val);
        Liquid.installGhost(u,timeRow,16,0,1,openPicker);
        sw.setOnCheckedChangeListener((v,checked)->{
            if(!holder.masterEnabled)return;
            onToggle.accept(checked);
            holder.sync(holder.masterEnabled,checked,holder.minutes,false);
        });
        timeRow.setEnabled(masterEnabled&&on);
        if(masterEnabled&&!on)timeRow.setAlpha(.58f);
        LinearLayout.LayoutParams timeLp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        timeLp.leftMargin=-u.dp(8);timeLp.rightMargin=-u.dp(8);
        block.addView(timeRow,timeLp);
        card.addView(block);
        return holder;
    }
    View timeline(){
        JSONObject stage=stage();
        String goal=stage.optString("goal","memory");
        String pageTitle="exam".equals(goal)?"考前安排":"apply".equals(goal)?"解题训练看板":"记忆稳定性阶梯";
        LinearLayout l=a.page(pageTitle);
        JSONArray list=arr(stage,"timeline");
        l.addView(u.text(stage.optString("title"),20,u.ink,true));
        l.addView(u.gap(6));
        l.addView(u.text(Planner.goalTagline(goal),13.5f,u.muted,false));
        l.addView(u.gap(16));
        if("exam".equals(goal)){
            if(list.length()>0){
                for(int i=0;i<list.length();i++){
                    JSONObject step=list.optJSONObject(i);
                    boolean active=stage.optInt("phase")==i;
                    addStageCard(l,active,"截至 "+step.optString("end"),step.optString("task"));
                }
            }else{
                long left=stage.isNull("left")?0L:Math.max(0L,stage.optLong("left",0L));
                int activeIdx=left<=2?2:left<=7?1:0;
                addStageCard(l,activeIdx==0,"距考 8 天及以上 · 一轮重点扫盲","优先推进标星重点与课堂原题，留存目标 93%，建立完整框架。");
                addStageCard(l,activeIdx==1,"距考 3–7 天 · 二轮错题清零","自动预拉取考前留存低于 88% 的已学重点题，强化错题复测。");
                addStageCard(l,activeIdx==2,"距考 0–2 天 · 考前全真抢救","留存目标升至 95%，聚焦高风险重点与薄弱卡，考前回看不断档。");
            }
        }else if("apply".equals(goal)){
            String[] order={"math","quiz","judge","cloze","terms","cards"};
            JSONObject recs=a.records(),timing=a.state.optJSONObject("timing");
            boolean any=false;
            for(String k:order){
                List<String> bucket=new ArrayList<>();
                int practiced=0,weakCnt=0;
                for(JSONObject q:a.lookup.values()){
                    if(q.optBoolean("extra")||!k.equals(Planner.kind(q)))continue;
                    String id=q.optString("id");
                    bucket.add(id);
                    JSONObject r=recs.optJSONObject(id);
                    if(r!=null){practiced++;if(r.optInt("rating",2)<2)weakCnt++;}
                }
                if(bucket.isEmpty())continue;
                any=true;
                int avgSec=timing!=null?timing.optInt(k+"_rev",timing.optInt(k+"_new",0)):0;
                LinearLayout s=u.card(),row=u.row(),copy=u.col();
                u.pad(s,18,14,18,14);
                boolean isPractical="math".equals(k)||"quiz".equals(k)||"judge".equals(k);
                copy.addView(u.text(Planner.label(k)+(isPractical?" · 实战主力":""),16,isPractical?u.blue:u.ink,true));
                copy.addView(u.gap(4));
                String meta="已练 "+practiced+" / "+bucket.size()+" 题 · 薄弱 "+weakCnt+" 题"+(avgSec>0?" · 均时 "+avgSec+"s":"");
                copy.addView(u.text(meta,13,u.muted,false));
                u.weight(row,copy);
                row.addView(u.space(10));
                String title="专项 · "+Planner.label(k);
                row.addView(u.pill("去刷",()->a.start(bucket.size()>15?new ArrayList<>(bucket.subList(0,15)):bucket,title)));
                s.addView(row);
                l.addView(s);l.addView(u.gap(12));
            }
            if(!any){
                LinearLayout s=u.card();s.addView(u.text("当前题库暂无可分组的题目。",15,u.muted,false));l.addView(s);l.addView(u.gap(12));
            }
        }else{
            String[] tierNames={"初学夯实（stage 0–1）","短期巩固（stage 2）","中期跃迁（stage 3）","长期掌握（stage 4–5）"};
            String[] tierDesc={"记忆稳定性 < 3 天，重点建立主动回忆线索","稳定性 3–7 天，即将跨入稳健提取区","稳定性 7–14 天，开始穿插派生变式防背题面","稳定性 ≥ 14 天，按 90% 留存目标长周期抽查"};
            List<List<String>> buckets=new ArrayList<>();
            for(int i=0;i<4;i++)buckets.add(new ArrayList<>());
            JSONObject recs=a.records();
            for(JSONObject q:a.lookup.values()){
                if(q.optBoolean("extra"))continue;
                JSONObject r=recs.optJSONObject(q.optString("id"));
                if(r==null)continue;
                int st=r.optInt("stage",0);
                int idx=st<=1?0:st==2?1:st==3?2:3;
                buckets.get(idx).add(q.optString("id"));
            }
            for(int i=0;i<4;i++){
                List<String> ids=buckets.get(i);
                LinearLayout s=u.card(),row=u.row(),copy=u.col();
                u.pad(s,18,14,18,14);
                copy.addView(u.text(tierNames[i]+" · "+ids.size()+" 题",16,u.ink,true));
                copy.addView(u.gap(4));
                copy.addView(u.text(tierDesc[i],13,u.muted,false));
                u.weight(row,copy);
                if(!ids.isEmpty()){
                    row.addView(u.space(10));
                    String t=tierNames[i];
                    row.addView(u.pill("巩固",()->a.start(ids.size()>15?new ArrayList<>(ids.subList(0,15)):ids,t)));
                }
                s.addView(row);
                l.addView(s);l.addView(u.gap(12));
            }
        }
        l.addView(u.gap(4));
        l.addView(u.clearButton("调整计划",()->a.open(this::settings)));
        return a.pageScroll(l);
    }
    private void addStageCard(LinearLayout parent,boolean active,String headText,String taskText){
        LinearLayout s=u.col();
        if(active){
            android.graphics.drawable.GradientDrawable activeBg=u.well(24,u.blue);
            s.setBackground(activeBg);
            if(activeBg instanceof Surface)((Surface)activeBg).bind(s);
            s.setClipToOutline(true);
            u.floatView(s,u.dark?3f:5f);
            u.pad(s,18,18,18,18);
            LinearLayout top=u.row();
            TextView badge=u.text("当前阶段",12,u.blue,true);
            badge.setBackground(u.well(11,u.blue));
            u.pad(badge,9,3,9,3);
            top.addView(badge);
            top.addView(u.space(8));
            top.addView(u.text(headText,14,u.blue,true));
            s.addView(top);
        }else{
            u.decorateCard(s);
            s.addView(u.text(headText,14,u.muted,true));
        }
        s.addView(u.gap(10));
        s.addView(u.text(taskText,16,u.ink,false));
        parent.addView(s);parent.addView(u.gap(12));
    }
    TextView field(LinearLayout card,String label,String value){
        LinearLayout row=u.row();u.pad(row,8,9,8,9);row.setMinimumHeight(u.dp(54));
        row.addView(u.text(label,16,u.ink,false));row.addView(u.space(14));
        TextView v=u.text(value,15,u.blue,true);v.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);u.weight(row,v);
        row.addView(u.space(7));row.addView(u.icon("right",u.muted,15));
        if(card.getChildCount()>0)u.rule(card,0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        lp.leftMargin=-u.dp(8);lp.rightMargin=-u.dp(8);
        card.addView(row,lp);return v;
    }
    void choose(TextView field,String title,List<String> labels,int[] selection){
        Liquid.installGhost(u,(View)field.getParent(),16,0,2,()->new GlassSheet(a).setTitle(title)
            .setSingleChoiceItems(labels.toArray(new String[0]),selection[0],(dlg,i)->{
                selection[0]=i;field.setText(labels.get(i));dlg.dismiss();
            }).show());
    }
    void multi(LinearLayout card,String label,List<String> labels,List<String> keys,List<String> selected){
        TextView v=field(card,label,selected.isEmpty()?"全部":"已选 "+selected.size()+" 项");
        Liquid.installGhost(u,(View)v.getParent(),16,0,2,()->{
            boolean[] active=new boolean[labels.size()];
            for(int i=0;i<keys.size();i++)active[i]=selected.contains(keys.get(i));
            new GlassSheet(a).setTitle(label).setMultiChoiceItems(labels.toArray(new String[0]),active,(d,i,checked)->active[i]=checked)
                .setPositiveButton("完成",(d,w)->{
                    selected.clear();for(int i=0;i<active.length;i++)if(active[i])selected.add(keys.get(i));
                    v.setText(selected.isEmpty()?"全部":"已选 "+selected.size()+" 项");
                }).setNeutralButton("全部",(d,w)->{selected.clear();v.setText("全部");}).setNegativeButton("取消",null).show();
        });
    }
    void scope(LinearLayout card,List<String> chapters,List<String> kinds){
        List<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        for(int i=1;i<=topics.length();i++)ids.add(""+i);
        for(String k:types)labels.add(Planner.label(k));
        multi(card,"章节范围",strings(topics),ids,chapters);multi(card,"练习题型",labels,new ArrayList<>(types),kinds);
    }
    List<JSONObject> select(List<String> chapters,List<String> kinds,int focus){
        List<JSONObject> pool=new ArrayList<>();
        Set<String> saved=new HashSet<>(strings(arr(a.state,"saved")));
        for(JSONObject q:a.lookup.values()){
            if(q.optBoolean("extra")||!chapters.isEmpty()&&!chapters.contains(q.optString("ch"))||!kinds.isEmpty()&&!kinds.contains(Planner.kind(q)))continue;
            String id=q.optString("id");JSONObject r=a.records().optJSONObject(id);
            if(focus==1&&!q.optBoolean("key")||focus==2&&(r==null||r.optInt("rating")==2)||focus==3&&r!=null||focus==4&&!saved.contains(id)||focus==5&&!Planner.leech(r))continue;
            pool.add(q);
        }
        return pool;
    }
    View free(){
        LinearLayout l=a.page("自由练习");
        List<String> chapters=new ArrayList<>(),kinds=new ArrayList<>();
        if(a.state.has("draft")){
            JSONObject draft=a.state.optJSONObject("draft");
            l.addView(u.button("继续上次 · "+draft.optString("title"),false,()->a.resume(false)));l.addView(u.gap(18));
        }
        LinearLayout card=u.card();u.pad(card,18,5,18,5);
        int[] focus={0},size={0};int[] sizes={5,10,15,20,30,50,5000};
        scope(card,chapters,kinds);
        choose(field(card,"练习范围","全部"),"练习范围",Arrays.asList("全部","只练重点","薄弱题","未练过","我的收藏","易忘顽固题"),focus);
        choose(field(card,"每组题量","5 题"),"每组题量",Arrays.asList("5 题","10 题","15 题","20 题","30 题","50 题","全部"),size);
        l.addView(card);l.addView(u.gap(17));
        l.addView(u.clearButton("开始练习",()->{
            List<JSONObject> pool=select(chapters,kinds,focus[0]);
            if(pool.isEmpty()){a.toast("所选范围内暂无题目，请调整条件");return;}
            a.start(Planner.group(pool,a.records(),sizes[size[0]],arr(bank,"first"),Collections.emptyList(),System.currentTimeMillis()),"自由练习");
        }));
        l.addView(u.gap(25));l.addView(u.text("按题型快练",18,u.ink,true));l.addView(u.gap(12));
        LinearLayout quick=sheet();
        for(String kind:types){
            List<JSONObject> pool=select(Collections.emptyList(),Collections.singletonList(kind),0);
            menu(quick,"cards",Planner.label(kind),Math.min(pool.size(),5)+" 题",()->a.start(Planner.group(pool,a.records(),5,arr(bank,"first"),Collections.emptyList(),System.currentTimeMillis()),Planner.label(kind)));
        }
        l.addView(quick);return a.pageScroll(l);
    }
    View settings(){
        JSONObject profile=a.profile();LinearLayout l=a.page("学习计划"),card=u.card();u.pad(card,17,6,17,6);
        int[] goal={Math.max(0,Arrays.asList(goals).indexOf(profile.optString("goal")))},minutes={profile.optInt("minutes",15)};
        String[] date={profile.optString("date")};
        TextView goalVal=field(card,"学习目标",Planner.goalLabel(goals[goal[0]]));
        TextView day=field(card,"考试日期",date[0].isEmpty()?(goal[0]==0?"未设置":"未设置（仅考前生效）"):date[0]);
        View dayRow=(View)day.getParent();
        TextView modeDescView=u.text("",13.5f,u.blue,false);
        Runnable syncGoalUi=()->{
            boolean isExam=goal[0]==0;
            dayRow.setAlpha(isExam?1f:.58f);
            day.setText(date[0].isEmpty()?(isExam?"未设置":"未设置（仅考前生效）"):date[0]);
            modeDescView.setText("当前模式生效规则："+Planner.goalTagline(goals[goal[0]]));
        };
        Liquid.installGhost(u,(View)goalVal.getParent(),16,0,2,()->new GlassSheet(a).setTitle("学习目标")
            .setSingleChoiceItems(new String[]{"考前冲刺","长期记忆","解题训练"},goal[0],(dlg,i)->{
                goal[0]=i;goalVal.setText(Planner.goalLabel(goals[i]));syncGoalUi.run();dlg.dismiss();
            }).show());
        Liquid.installGhost(u,dayRow,16,0,2,()->{
            LocalDate today=LocalDate.now();
            LocalDate now=date[0].isEmpty()?today.plusWeeks(2):LocalDate.parse(date[0]);
            if(now.isBefore(today))now=today;
            DateSheet.show(a,u,"选择考试日期",now,today,null,picked->{date[0]=picked.toString();syncGoalUi.run();});
        });
        TextView time=field(card,"每天复习",minutes[0]+" 分钟");
        Liquid.installGhost(u,(View)time.getParent(),16,0,2,()->GlassSheet.minutes(a,minutes[0],value->{
            minutes[0]=value;
            time.setText(value+" 分钟");
        }));
        List<String> chapters=strings(arr(profile,"chapters")),kinds=strings(arr(profile,"types"));
        scope(card,chapters,kinds);l.addView(card);l.addView(u.gap(12));
        LinearLayout modeNoteCard=u.card();
        u.pad(modeNoteCard,16,12,16,12);
        modeNoteCard.addView(modeDescView);
        l.addView(modeNoteCard);l.addView(u.gap(12));
        syncGoalUi.run();
        l.addView(u.text("调整后会保留已答记录，重新安排今天到期的复习题。未学新题在首页「按章学习」先看再小测过关后，才会进入每日复习。",14,u.muted,false));l.addView(u.gap(23));
        l.addView(u.clearButton("保存并调整计划",()->{
            if(goal[0]==0&&date[0].compareTo(a.today())<0){a.toast("请先选择今天或未来的考试日期");return;}
            List<JSONObject> pool=select(chapters,kinds,0);
            if(pool.isEmpty()){a.toast("没有匹配的题目，请调整章节或题型");return;}
            if(pool.stream().noneMatch(q->Planner.cost(q)<=minutes[0]*60)){a.toast("目前时间放不下一道题，请增加分钟数");return;}
            JSONObject p=new JSONObject();set(p,"date",date[0]);set(p,"goal",goals[goal[0]]);set(p,"minutes",minutes[0]);
            JSONArray nums=new JSONArray();for(String n:chapters)nums.put(Integer.parseInt(n));
            set(p,"chapters",nums);set(p,"types",new JSONArray(kinds));a.replan(p);
        }));
        return a.pageScroll(l);
    }
    View updates(){
        String curName=Updater.currentVersionName(a);
        int curCode=Updater.currentVersionCode(a);
        LinearLayout l=a.page("检查更新");

        LinearLayout statusCard=u.card();
        LinearLayout head=u.row();
        u.weight(head,u.text("知返·原生",19,u.ink,true));
        TextView badge=u.text("v"+curName+" ("+curCode+")",12,u.blue,true);
        badge.setBackground(u.well(12,u.blue));
        u.pad(badge,9,4,9,4);
        head.addView(badge);
        statusCard.addView(head);
        statusCard.addView(u.gap(10));
        TextView statusLine=u.text(Updater.lastStatusText(a),14,Updater.hasCachedUpdate(a)?u.green:u.muted,false);
        statusCard.addView(statusLine);
        statusCard.addView(u.gap(16));

        boolean[] checking={false};
        TextView[] checkBtnRef=new TextView[1];
        Runnable[] runCheck=new Runnable[1];
        runCheck[0]=()->{
            if(checking[0])return;
            checking[0]=true;
            TextView btn=checkBtnRef[0];
            if(btn!=null)btn.setText("正在检查…");
            Thread thread=new Thread(()->{
                Updater.ReleaseInfo result=null;
                Throwable error=null;
                try{
                    result=Updater.checkNow(a);
                }catch(Exception ex){
                    error=ex;
                }
                final Updater.ReleaseInfo info=result;
                final Throwable failure=error;
                a.runOnUiThread(()->{
                    checking[0]=false;
                    TextView b=checkBtnRef[0];
                    if(b!=null&&b.isAttachedToWindow())b.setText("立即检查更新");
                    if(a.isFinishing()||a.isDestroyed())return;
                    if(failure!=null){
                        String detail=failure.getMessage();
                        if(detail==null||detail.trim().isEmpty())detail="无法连接更新源，请检查网络后重试。";
                        GlassSheet sheet=new GlassSheet(a)
                                .setTitle("检查更新失败")
                                .setMessage(detail)
                                .setNegativeButton("知道了",null)
                                .setPositiveButton("重试",(d,w)->runCheck[0].run());
                        if(Updater.customUrl(a).isEmpty()){
                            sheet.setNeutralButton("打开发布页",(d,w)->{
                                if(!Updater.openInBrowser(a,Updater.DEFAULT_RELEASE_PAGE)){
                                    a.files.copy(Updater.DEFAULT_RELEASE_PAGE);
                                    a.toast("未找到浏览器，已复制链接");
                                }
                            });
                        }
                        sheet.show();
                        return;
                    }
                    Updater.saveResult(a,info);
                    a.tabs=null;
                    if(statusLine.isAttachedToWindow()){
                        statusLine.setText(Updater.lastStatusText(a));
                        statusLine.setTextColor(info.hasUpdate?u.green:u.muted);
                    }
                    if(info.hasUpdate){
                        LinearLayout body=u.col();
                        u.pad(body,6,4,6,8);
                        body.addView(u.text("当前 v"+info.currentVersionName+"  →  新版 v"+info.versionName,15,u.blue,true));
                        String meta=(info.publishedAt.isEmpty()?"":info.publishedAt+"  ·  ")+"来源："+info.sourceLabel;
                        body.addView(u.gap(4));
                        body.addView(u.text(meta,13,u.muted,false));
                        body.addView(u.gap(12));
                        String notes=info.changelog.isEmpty()?"本次更新未附带详细说明。":info.changelog;
                        TextView notesView=u.text(notes,15,u.ink,false);
                        notesView.setLineSpacing(u.dp(4),1f);
                        body.addView(notesView);
                        body.addView(u.gap(12));
                        body.addView(u.text("点击「前往下载」将自动解析免登录 APK 直链并交由系统浏览器下载；建议覆盖安装前在「练习偏好与备份」导出学习记录。",13,u.muted,false));
                        ScrollView scroller=new ScrollView(a);
                        scroller.addView(body,MATCH_PARENT,WRAP_CONTENT);
                        boolean[] downloading={false};
                        GlassSheet sheet=new GlassSheet(a)
                                .setTitle("发现新版本 v"+info.versionName)
                                .setView(scroller)
                                .setNegativeButton("暂不更新",null)
                                .setPositiveButton("前往下载",(d,w)->{
                                    if(downloading[0])return;
                                    downloading[0]=true;
                                    a.toast("正在获取下载直链…");
                                    Thread dl=new Thread(()->{
                                        Updater.DirectLinkResult res=Updater.resolveDirectDownloadNow(a,info);
                                        a.runOnUiThread(()->{
                                            downloading[0]=false;
                                            if(a.isFinishing()||a.isDestroyed())return;
                                            if(!Updater.openInBrowser(a,res.url)){
                                                a.files.copy(res.url);
                                                a.toast("未找到浏览器，已复制下载直链");
                                            }else if(!res.resolvedDirect){
                                                a.toast("已交由浏览器打开下载链接");
                                            }
                                        });
                                    },"zhifan-update-dl");
                                    dl.setDaemon(true);
                                    dl.start();
                                });
                        if(!info.releaseUrl.isEmpty()&&!info.releaseUrl.equals(info.downloadUrl)){
                            sheet.setNeutralButton("发布页",(d,w)->{
                                if(!Updater.openInBrowser(a,info.releaseUrl)){
                                    a.files.copy(info.releaseUrl);
                                    a.toast("未找到浏览器，已复制链接");
                                }
                            });
                        }
                        sheet.show();
                    }else{
                        if(u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled()){
                            FrameLight.illuminate(statusCard,u,true,EdgeBeam.BLUE);
                        }
                        String msg="当前版本 v"+info.currentVersionName+" 已是最新。\n远端版本：v"+info.versionName+"\n检查源："+info.sourceLabel;
                        new GlassSheet(a)
                                .setTitle("已是最新版本")
                                .setMessage(msg)
                                .setPositiveButton("知道了",null)
                                .show();
                    }
                });
            },"zhifan-update");
            thread.setDaemon(true);
            thread.start();
        };
        TextView checkBtn=u.clearButton("立即检查更新",()->runCheck[0].run());
        checkBtnRef[0]=checkBtn;
        statusCard.addView(checkBtn);
        l.addView(statusCard);
        l.addView(u.gap(16));

        LinearLayout sourceCard=u.card();
        sourceCard.addView(u.text("更新源",17,u.ink,true));
        sourceCard.addView(u.gap(6));
        sourceCard.addView(u.text("默认按「jsDelivr CDN → Fastly CDN → GitHub Releases」顺序回退，兼顾国内直连与兜底；也可填写自建的 HTTPS version.json 地址。",13,u.muted,false));
        sourceCard.addView(u.gap(10));
        TextView activeSource=u.text("",13,u.blue,false);
        Runnable syncActive=()->{
            String custom=Updater.customUrl(a);
            activeSource.setText(custom.isEmpty()?"当前：默认多源回退（jsDelivr / Fastly / GitHub）":"当前自定义："+Updater.hostOf(custom));
        };
        syncActive.run();
        sourceCard.addView(activeSource);
        sourceCard.addView(u.gap(10));

        EditText urlInput=new EditText(a);
        urlInput.setText(Updater.customUrl(a));
        urlInput.setHint("留空使用默认源，或填 https://.../version.json");
        urlInput.setTextSize(14);
        urlInput.setTextColor(u.ink);
        urlInput.setHintTextColor(u.muted);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setSingleLine();
        urlInput.setBackground(u.well(16));
        u.pad(urlInput,14,11,14,11);
        sourceCard.addView(urlInput,MATCH_PARENT,WRAP_CONTENT);
        sourceCard.addView(u.gap(12));

        LinearLayout sourceActions=u.row();
        u.weight(sourceActions,u.button("恢复默认",false,()->{
            Updater.setCustomUrl(a,"");
            urlInput.setText("");
            syncActive.run();
            a.toast("已恢复默认更新源");
        }));
        sourceActions.addView(u.space(10));
        u.weight(sourceActions,u.clearButton("保存更新源",()->{
            String normalized;
            try{
                normalized=Updater.normalizeSourceUrl(urlInput.getText().toString());
            }catch(IllegalArgumentException ex){
                a.toast(ex.getMessage());
                return;
            }
            Updater.setCustomUrl(a,normalized);
            urlInput.setText(normalized);
            syncActive.run();
            a.toast(normalized.isEmpty()?"已恢复默认更新源":"已保存自定义更新源");
        }));
        sourceCard.addView(sourceActions);
        l.addView(sourceCard);
        l.addView(u.gap(14));
        l.addView(u.text("不会在后台自动联网，也不申请安装未知来源权限；发现新版后将自动解析免登录 APK 直链并交由系统浏览器下载。",13,u.muted,false));
        return a.pageScroll(l);
    }
}
