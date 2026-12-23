package cn.zhifan.nativeapp;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;
import static cn.zhifan.nativeapp.MainActivity.*;

final class FilesHub {
    static final int IMPORT=111,RECORDS=112,BIND=113,EXPORT=114,PROGRESS=115,TEMPLATE=116,AI_TEXT=117,AI_IMAGES=118,AI_PDF=119,AI_EXPORT_PDF=120;
    static final int MB=1024*1024;
    final MainActivity a;
    final Photos images;
    final AiMaker ai;
    String bundledId,bundledTitle;
    private JSONObject preview;
    private boolean appending;
    private int added;
    private String importNotice="";
    FilesHub(MainActivity a){this.a=a;images=new Photos(a);ai=new AiMaker(a);}
    List<String> photoIds(JSONObject q,boolean question){return images.ids(q,question);}
    void photos(JSONObject q,boolean question){images.show(q,question);}
    static byte[] read(InputStream stream,int mb) throws Exception{
        if(stream==null)throw new IOException("无法打开所选文件");
        try(InputStream input=stream;ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];int n;
            while((n=input.read(buf))!=-1){
                if(bytes.size()+n>mb*MB)throw new IOException("文件超出 "+mb+" MiB 限制");
                bytes.write(buf,0,n);
            }
            return bytes.toByteArray();
        }
    }
    String asset(String file)throws Exception{return new String(read(a.getAssets().open(file),48),UTF_8);}
    void copy(String text){
        ((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("知返",text));a.toast("已复制");
    }
    <T> void work(Callable<T> background,Consumer<T> success){
        work(GlassSheet.busy(a),background,success);
    }
    <T> void work(Dialog busy,Callable<T> background,Consumer<T> success){
        Runnable show=()->{if(busy!=null&&!a.isFinishing()&&!a.isDestroyed())busy.show();};
        View decor=a.getWindow().getDecorView();
        if(busy!=null)decor.postDelayed(show,260);
        a.worker.execute(()->{
            T result=null;Throwable error=null;
            try{result=background.call();}catch(Exception|OutOfMemoryError ex){error=ex;}
            final T value=result;final Throwable issue=error;
            a.runOnUiThread(()->{
                if(busy!=null){decor.removeCallbacks(show);if(busy.isShowing())busy.dismiss();}
                if(a.isFinishing()||a.isDestroyed())return;
                if(issue==null){success.accept(value);return;}
                a.finishSplash();
                String detail=issue.getMessage();
                if(issue instanceof OutOfMemoryError)detail="图片过多，请压缩图片后分批导入。";
                final String message=detail==null?"无法处理文件，请核对内容。":detail.substring(0,Math.min(detail.length(),400));
                GlassSheet d=new GlassSheet(a).setTitle("操作未完成").setMessage(message).setPositiveButton("知道了",null);
                if(a.bank==null&&bundledId!=null)d.setNeutralButton("打开内置题库",(v,w)->load(""));
                else if(issue instanceof IllegalArgumentException)d.setNeutralButton("复制修正指令",(v,w)->copy("请修正刚才的题库，错误信息为「"+message+"」。请保持课程名、题干和所有原题不变，只输出修正后的完整 JSON。"));
                d.show();
            });
        });
    }
    AtomicFile file(String id){
        if(!id.matches("[A-Za-z][a-zA-Z0-9_-]{0,127}"))throw new IllegalArgumentException("课程 ID 无效");
        return new AtomicFile(new File(a.getFilesDir(),"bank-"+id+".json"));
    }
    JSONObject existing(String id)throws Exception{
        if(!a.prefs.contains("course."+id))return null;
        return new JSONObject(new String(read(file(id).openRead(),48),UTF_8));
    }
    void load(String id){
        load(id,false);
    }
    void load(String id,boolean silent){
        work(silent?null:GlassSheet.busy(a),()->{
            JSONObject builtin=null;
            if(bundledId==null||id.equals(bundledId)||id.isEmpty()){
                builtin=new JSONObject(asset("course.json"));bundledId=builtin.getString("id");bundledTitle=builtin.getString("title");
            }
            if(id.isEmpty()||id.equals(bundledId))return builtin;
            JSONObject data=existing(id);if(data==null)throw new IOException("这份题库没有保存在本机。");return data;
        },b->{a.prefs.edit().putString("selected",b.optString("id")).apply();a.activate(b,false);});
    }
    void install(JSONObject data){
        String id=data.optString("id");
        if(id.equals(bundledId)){a.toast("请使用独立的课程 ID，内置题库保持原样");return;}
        work(()->{
            byte[] bytes=data.toString().getBytes(UTF_8);
            if(bytes.length>48*MB)throw new IOException("合并后超过 48 MiB，请压缩图片或拆分课程");
            AtomicFile store=file(id);FileOutputStream output=store.startWrite();
            try{output.write(bytes);store.finishWrite(output);}catch(Exception e){store.failWrite(output);throw e;}
            return data;
        },b->{
            a.prefs.edit().putString("course."+id,b.optString("title")).putString("selected",id).apply();
            preview=null;importNotice="";a.activate(b,true);a.toast("已导入 "+count(b)+" 道题");
        });
    }
    int count(JSONObject data){return data==null?0:arr(data,"cards").length()+arr(data,"quiz").length();}
    void parse(Callable<String> readData){
        parse(readData,null);
    }
    void parse(Callable<String> readData,View confirmation){
        work(()->{
            String text=readData.call();String title=BankIO.aiTitle(text);
            JSONObject existing=title==null?null:existing(BankIO.aiId(title));
            JSONObject data=BankIO.parse(text,existing);
            data.remove("photoSet");
            if(data.optString("id").equals(bundledId)){
                data.put("id",("copy-"+bundledId).substring(0,Math.min(128,5+bundledId.length())));
                data.put("title",data.optString("title")+" · 导入版");
            }
            appending=existing!=null;added=count(data)-count(existing);importNotice="";return data;
        },data->{preview=data;showImport(confirmation);});
    }
    void showMerged(JSONObject data,boolean isAppending,int addedCount,String notice,View confirmation){
        preview=data;
        appending=isAppending;
        added=addedCount;
        importNotice=notice==null?"":notice.trim();
        showImport(confirmation);
    }
    void showImport(){showImport(null);}
    private void showImport(View confirmation){
        JSONObject b=preview;if(b==null)return;
        Ui u=a.u;
        boolean replacement=!appending&&a.prefs.contains("course."+b.optString("id"));
        LinearLayout l=u.col();u.pad(l,6,6,6,14);
        TextView title=u.text(b.optString("title"),20,u.ink,true);
        if(confirmation!=null&&added>0){
            LinearLayout heading=u.row();
            heading.addView(confirmation,u.dp(30),u.dp(30));
            heading.addView(u.space(6));u.weight(heading,title);l.addView(heading);
        }else l.addView(title);
        l.addView(u.gap(6));
        l.addView(u.text(arr(b,"topics").length()+" 章  ·  "+count(b)+" 题  ·  "+obj(b,"images").length()+" 张图片",14,u.muted,false));
        if(importNotice!=null&&!importNotice.isEmpty()){
            l.addView(u.gap(10));l.addView(u.text(importNotice,14,u.amber,false));
        }
        if(replacement||appending){
            l.addView(u.gap(10));l.addView(u.text(replacement?"将替换同 ID 题库，保留相同题号的进度。请先确认已备份。":"追加 "+added+" 题，已跳过重复题。",14,replacement?u.red:u.green,false));
        }
        if(!b.optString("aiProgress").isEmpty()){l.addView(u.gap(10));l.addView(u.text(b.optString("aiProgress"),14,u.muted,false));}
        List<String> missing=BankIO.missingImages(b);
        if(!missing.isEmpty()){
            l.addView(u.gap(10));l.addView(u.text("还需匹配 "+missing.size()+" 张图，按文件名选择原图\n"+String.join("\n",missing.subList(0,Math.min(5,missing.size()))),14,u.amber,false));
        }
        for(String k:new String[]{"cards","quiz"}){
            JSONArray rows=arr(b,k);if(rows.length()==0)continue;
            JSONObject q=rows.optJSONObject(appending?rows.length()-1:0);
            String question=q.optString("stem");l.addView(u.gap(14));
            l.addView(u.text(Planner.label(Planner.kind(q))+"  "+q.optString("ref"),13,u.blue,true));
            l.addView(u.text((question.isEmpty()?"":question+"\n")+q.optString("q"),16,u.ink,false));
            if(!Planner.kind(q).equals("cloze"))l.addView(u.text(q.has("options")?arr(q,"options").optString(q.optInt("answer")):q.optString("a"),15,u.green,false));
        }
        GlassSheet builder=new GlassSheet(a)
            .setTitle("检查题库").setView(a.scroll(l)).setNegativeButton("取消",(d,w)->{preview=null;importNotice="";});
        if(!missing.isEmpty())builder.setNeutralButton("匹配图片",(d,w)->pick(BIND));
        builder.setPositiveButton(missing.isEmpty()?"确认导入":"暂缺图片并导入",(d,w)->install(b));
        builder.setOnCancelListener(d->{preview=null;importNotice="";}).show();
    }
    View banks(){
        Ui u=a.u;LinearLayout l=a.page("我的题库"),s=u.card();
        LinearLayout list=u.col();s.addView(list);courseRow(list,bundledId,bundledTitle,true);
        TreeMap<String,?> keys=new TreeMap<>(a.prefs.getAll());
        for(String key:keys.keySet())if(key.startsWith("course."))courseRow(list,key.substring(7),a.prefs.getString(key,""),false);
        l.addView(s);l.addView(u.gap(17));s=u.card();
        s.addView(u.text("用 AI 整理题库",19,u.ink,true));s.addView(u.gap(9));
        s.addView(u.text("可直接接入通用 API（豆包方舟、DeepSeek、OpenAI 等）一键制题，也可复制提示词发给豆包后粘贴结果。",15,u.muted,false));s.addView(u.gap(17));
        s.addView(u.clearButton("AI 直接制题（API）",()->a.open(ai::makerPage)));s.addView(u.gap(10));
        s.addView(u.button("复制提示词",false,()->work(()->asset("prompt.txt"),this::copy)));s.addView(u.gap(10));
        LinearLayout row=u.row();
        u.weight(row,u.button("粘贴 AI 结果",false,()->{
            ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip=cm.getPrimaryClip();
            CharSequence value=clip==null||clip.getItemCount()==0?null:clip.getItemAt(0).getText();
            if(value==null||value.length()==0){a.toast("请先复制 AI 返回的完整题库");return;}
            parse(value::toString);
        }));row.addView(u.space(10));u.weight(row,u.button("导入文件",false,()->pick(IMPORT)));s.addView(row);
        l.addView(s);l.addView(u.gap(17));l.addView(u.button("导出当前题库（含图）",false,()->pick(EXPORT)));l.addView(u.gap(8));
        l.addView(u.button("下载标准 JSON 模板",false,()->pick(TEMPLATE)));return a.pageScroll(l);
    }
    void courseRow(LinearLayout list,String id,String title,boolean builtin){
        Ui u=a.u;if(list.getChildCount()>0)u.rule(list,0);LinearLayout r=u.row();u.pad(r,8,12,8,12);
        boolean active=id.equals(a.courseId());LinearLayout t=u.col();
        t.addView(u.text(title,17,u.ink,true));t.addView(u.gap(5));t.addView(u.text(builtin?"内置题库":"本机题库",13,u.muted,false));
        u.weight(r,t);
        if(active){
            TextView badge=u.text("使用中",12,u.blue,true);
            badge.setBackground(u.well(12,u.blue));
            u.pad(badge,9,4,9,4);
            r.addView(badge);
            r.addView(u.space(8));
        }
        r.addView(u.icon(active?"check":"right",active?u.blue:u.muted,18));
        if(!active)Liquid.installGhost(u,r,16,0,2,()->load(id));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin=-u.dp(8);lp.rightMargin=-u.dp(8);
        list.addView(r,lp);
    }
    View backups(){
        Ui u=a.u;LinearLayout l=a.page("练习偏好与备份"),card=u.card();
        LinearLayout heading=u.row();
        u.weight(heading,u.text("答对反馈",19,u.ink,true));
        heading.addView(u.text(android.animation.ValueAnimator.areAnimatorsEnabled()?"点选预览":"系统动画已关闭",13,u.muted,false));
        card.addView(heading);card.addView(u.gap(14));
        card.addView(feedbackOptions());
        l.addView(card);l.addView(u.gap(18));card=u.card();
        card.addView(u.text("学习记录",19,u.ink,true));card.addView(u.gap(8));
        card.addView(u.text(a.bank.optString("title")+"  ·  已练 "+a.records().length()+" 题",15,u.blue,false));card.addView(u.gap(11));
        card.addView(u.text("记录保存在本机，包含进度、计划、收藏和回顾日历。旧版用户可先在原应用导出记录，再在这里导入。同一门课只需迁移一次。",15,u.muted,false));card.addView(u.gap(18));
        LinearLayout row=u.row();u.weight(row,u.clearButton("导出记录",()->pick(PROGRESS)));row.addView(u.space(10));u.weight(row,u.button("导入记录",false,()->pick(RECORDS)));
        card.addView(row);l.addView(card);l.addView(u.gap(18));l.addView(u.text("知返·原生   2.1.6   ·   离线使用",14,u.muted,false));return a.pageScroll(l);
    }
    private View feedbackOptions(){
        return new SegmentedGlass(a.u,AnswerFeedback.Style.values());
    }
    /** Translucent segmented control with a spring-driven Liquid Glass thumb matching ButtonLens press physics. */
    private final class SegmentedGlass extends FrameLayout {
        private final Ui u;
        private final AnswerFeedback.Style[] styles;
        private final View thumb;
        private final Liquid thumbLiquid;
        private final TextView[] labels;
        private final Spring posSpring=new Spring();
        private final Spring pressure=new Spring();
        private final int slop;
        private final android.view.Choreographer.FrameCallback frame=this::step;
        private ButtonLens.Light lighting;
        private boolean scheduled,held,dragging;
        private int pointer=-1;
        private float downX,fingerX,fingerY,pullX,pullY,releasePhase=1f,releaseLight;
        private boolean sweepRight;
        private long lastFrame;
        private int selectedIndex;
        private int slotWidth;
        SegmentedGlass(Ui u,AnswerFeedback.Style[] styles){
            super(a);
            this.u=u;
            this.styles=styles;
            slop=ViewConfiguration.get(a).getScaledTouchSlop();
            setBackground(u.well(27));
            u.pad(this,4,4,4,4);
            setClipChildren(false);
            setClipToPadding(false);

            thumb=new View(a);
            if(u.glass){
                thumbLiquid=new Liquid(u,u.surface,Liquid.CLEAR);
                thumb.setBackground(thumbLiquid);
                GlassLight.attachSheen(u,thumb,u.blue,0f);
                u.floatView(thumb,u.dark?2.5f:3.5f);
            }else{
                thumbLiquid=null;
                thumb.setBackground(u.round(u.surface,23));
            }
            addView(thumb,new LayoutParams(0,u.dp(48),Gravity.START|Gravity.CENTER_VERTICAL));

            LinearLayout row=u.row();
            labels=new TextView[styles.length];
            AnswerFeedback.Style current=a.feedback.choice();
            for(int i=0;i<styles.length;i++){
                if(styles[i]==current)selectedIndex=i;
                final int idx=i;
                TextView option=u.text(styles[i].title,16,u.muted,true);
                option.setGravity(Gravity.CENTER);
                option.setMinHeight(u.dp(48));
                option.setFocusable(true);
                option.setOnClickListener(v->{
                    a.prefs.edit().putString(AnswerFeedback.KEY,styles[idx].name()).apply();
                    select(idx,true);
                    a.feedback.play(null);
                });
                labels[i]=option;
                u.weight(row,option);
            }
            addView(row,new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,u.dp(48)));
            row.setTranslationZ(u.dp(5f));
            select(selectedIndex,false);
        }
        private boolean animated(){return u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled();}
        private void select(int idx,boolean animate){
            boolean changed=idx!=selectedIndex;
            if(changed)sweepRight=idx>selectedIndex;
            selectedIndex=idx;
            for(int i=0;i<labels.length;i++){
                boolean active=i==idx;
                labels[i].setSelected(active);
                labels[i].setTextColor(active?u.blue:u.muted);
            }
            if(slotWidth<=0)return;
            float target=idx*slotWidth;
            if(!animate||!animated()||!isAttachedToWindow()){
                stopSpring();
                posSpring.snap(target);
                pressure.snap(0);
                releasePhase=1f;pullX=pullY=0f;lighting=null;
                thumb.setTranslationX(target);
                applyLens(0f,0f);
                return;
            }
            if(changed){
                releasePhase=0f;
                releaseLight=.9f;
                if(lighting==null)lighting=new ButtonLens.Light();
                ensureTick();
            }
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                pointer=e.getPointerId(0);
                downX=fingerX=e.getX();
                fingerY=e.getY();
                pullX=pullY=0f;
                dragging=false;
                held=true;
                if(animated()){
                    lighting=new ButtonLens.Light();
                    releasePhase=1f;
                    applyLens(.34f,0f);
                    ensureTick();
                }
            }else if(pointer>=0){
                int idx=e.findPointerIndex(pointer);
                boolean lost=idx<0||action==MotionEvent.ACTION_CANCEL
                        ||(action==MotionEvent.ACTION_POINTER_UP&&idx==e.getActionIndex());
                if(!lost&&action==MotionEvent.ACTION_MOVE){
                    fingerX=e.getX(idx);
                    fingerY=e.getY(idx);
                    if(!dragging&&Math.abs(fingerX-downX)>slop)dragging=true;
                    if(animated()){
                        pullX=4f*u.density*(float)Math.tanh((fingerX-downX)/(24f*u.density));
                        pullY=1.6f*u.density*(float)Math.tanh((fingerY-u.dp(28))/(16f*u.density));
                        applyLens(Math.max(.34f,Liquid.clamp((float)pressure.x)),0f);
                        ensureTick();
                    }
                }
                if(lost||action==MotionEvent.ACTION_UP){
                    boolean wasDragging=dragging;
                    held=false;
                    dragging=false;
                    pointer=-1;
                    if(!lost&&wasDragging&&slotWidth>0){
                        float local=fingerX-getPaddingLeft();
                        int dest=Math.max(0,Math.min(styles.length-1,(int)(local/slotWidth)));
                        if(dest!=selectedIndex){
                            sweepRight=dest>selectedIndex;
                            labels[dest].performClick();
                        }
                    }
                    if(animated()){
                        releasePhase=0f;
                        releaseLight=Math.max(.4f,Liquid.clamp((float)pressure.x));
                        pressure.v+=4.2*(1-Liquid.clamp((float)pressure.x));
                        ensureTick();
                    }else{
                        pullX=pullY=0f;
                        applyLens(0f,0f);
                    }
                    if(wasDragging){
                        MotionEvent cancel=MotionEvent.obtain(e);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        return true;
                    }
                }
            }
            return super.dispatchTouchEvent(e);
        }
        private void ensureTick(){
            if(!scheduled&&isAttachedToWindow()){
                scheduled=true;
                lastFrame=0;
                android.view.Choreographer.getInstance().postFrameCallback(frame);
            }
        }
        private void applyLens(float glow,float sweep){
            if(thumbLiquid==null)return;
            float hx=fingerX-getPaddingLeft()-thumb.getTranslationX();
            float hy=fingerY-getPaddingTop();
            thumbLiquid.setHotspot(hx,hy);
            thumbLiquid.motion(pullX,pullY,sweep,sweepRight,Liquid.clamp((float)pressure.x),lighting);
            thumbLiquid.setLevel(Math.round(Liquid.clamp(glow)*10000));
        }
        private void step(long now){
            scheduled=false;
            if(!isAttachedToWindow()||!animated()){
                stopSpring();
                float target=selectedIndex*slotWidth;
                posSpring.snap(target);
                pressure.snap(0);
                releasePhase=1f;pullX=pullY=0f;lighting=null;
                thumb.setTranslationX(target);
                applyLens(0f,0f);
                return;
            }
            double dt=lastFrame==0?1.0/60:Math.min(1.0/30,Math.max(0,(now-lastFrame)*1e-9));
            lastFrame=now;
            double target=dragging&&slotWidth>0
                    ?Math.max(0,Math.min((styles.length-1)*slotWidth,fingerX-getPaddingLeft()-slotWidth*.5f))
                    :selectedIndex*slotWidth;
            boolean moving=posSpring.step(target,dragging?34:24,dragging?.84:.70,dt);
            boolean pressing=pressure.step(held?1:0,held?28:23,held?.72:.58,dt);
            boolean lit=held&&lighting!=null&&lighting.advance((float)dt);
            thumb.setTranslationX((float)posSpring.x);
            float force=Liquid.clamp((float)pressure.x);
            float glow;
            float sweep=0f;
            if(held){
                glow=.34f+.66f*force;
            }else{
                if(releasePhase<1f)releasePhase=Math.min(1f,releasePhase+(float)dt/.28f);
                sweep=releasePhase;
                float flash=1f-Liquid.smooth(sweep);
                glow=Math.max(force,releaseLight*flash);
                float tail=(float)(Math.cos(sweep*12.0)*Math.exp(-sweep*4.2));
                pullX*=tail;pullY*=tail;
                if(sweep>=1f){pullX=pullY=0f;lighting=null;}
            }
            applyLens(glow,sweep);
            if(held||moving||pressing||lit||releasePhase<1f){
                scheduled=true;
                android.view.Choreographer.getInstance().postFrameCallback(frame);
            }else{
                posSpring.snap(target);
                pressure.snap(0);
                thumb.setTranslationX((float)target);
                pullX=pullY=0f;lighting=null;
                applyLens(0f,0f);
                lastFrame=0;
            }
        }
        private void stopSpring(){
            if(scheduled){
                android.view.Choreographer.getInstance().removeFrameCallback(frame);
                scheduled=false;
            }
            lastFrame=0;
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            int inner=Math.max(0,r-l-getPaddingLeft()-getPaddingRight());
            int w=styles.length==0?0:inner/styles.length;
            if(w!=slotWidth&&w>0){
                slotWidth=w;
                LayoutParams lp=(LayoutParams)thumb.getLayoutParams();
                lp.width=w;
                thumb.setLayoutParams(lp);
                stopSpring();
                float target=selectedIndex*w;
                posSpring.snap(target);
                thumb.setTranslationX(target);
            }
        }
        @Override protected void onDetachedFromWindow(){
            stopSpring();
            GlassLight.detachSheen(thumb);
            super.onDetachedFromWindow();
        }
    }
    void pick(int code){
        boolean create=code>=EXPORT;
        Intent i=new Intent(create?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        i.setType(create?"application/json":code==BIND?"image/*":"*/*");i.addCategory(Intent.CATEGORY_OPENABLE);
        if(create)i.putExtra(Intent.EXTRA_TITLE,code==TEMPLATE?"题库模板.json":(code==EXPORT?"知返-题库-":"知返-记录-")+a.courseId()+"-"+a.today()+".json");
        if(code==BIND)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{a.startActivityForResult(i,code);}catch(ActivityNotFoundException e){a.toast("未找到系统文件选择器");}
    }
    String name(Uri uri)throws Exception{
        try(Cursor c=a.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())return c.getString(0);
        }
        throw new IOException("无法读取图片文件名");
    }
    byte[] input(Uri uri,int limit)throws Exception{
        if(!"content".equals(uri.getScheme()))throw new IOException("请使用系统文件选择器");
        return read(a.getContentResolver().openInputStream(uri),limit);
    }
    void result(int code,int result,Intent data){
        if(code==AI_TEXT||code==AI_IMAGES||code==AI_PDF||code==AI_EXPORT_PDF){ai.onActivityResult(code,result,data);return;}
        if(result!=Activity.RESULT_OK||data==null){if(code==BIND)showImport();return;}
        if(a.state==null){a.toast("请重新选择文件");return;}
        Uri uri=data.getData();
        if(code==BIND){
            if(preview==null){a.toast("请重新导入题库再匹配图片");return;}
            JSONObject b=preview;
            work(()->{
                List<Uri> uris=new ArrayList<>();ClipData clip=data.getClipData();
                if(clip!=null){for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());}
                else if(uri!=null)uris.add(uri);
                Map<String,String> urls=new LinkedHashMap<>();long bytes=0;
                for(Uri f:uris){
                    byte[] raw=input(f,8);bytes+=raw.length;if(bytes>36*MB)throw new IOException("图片过多，请分批选择");
                    android.graphics.BitmapFactory.Options opt=new android.graphics.BitmapFactory.Options();opt.inJustDecodeBounds=true;
                    android.graphics.BitmapFactory.decodeByteArray(raw,0,raw.length,opt);
                    if(opt.outWidth<=0||opt.outHeight<=0)throw new IOException("无法识别图片");
                    String label=name(f);if(urls.containsKey(label))throw new IOException("同名图片请只选择一份");
                    urls.put(label,"data:"+opt.outMimeType+";base64,"+Base64.getEncoder().encodeToString(raw));
                }
                return BankIO.bindImages(b,urls);
            },n->{a.toast("已匹配 "+n+" 张图");showImport();});
        }else if(uri!=null&&code==IMPORT)parse(()->new String(input(uri,48),UTF_8));
        else if(uri!=null&&code==RECORDS){
            work(()->Backup.parse(new String(input(uri,5),UTF_8),a.bank,a.lookup.keySet()),b->
                new GlassSheet(a).setTitle("导入 "+obj(b,"records").length()+" 道题的记录？")
                .setMessage("这会替换本课程的进度、学习计划和收藏。其他课程不受影响。")
                .setNegativeButton("取消",null).setPositiveButton("确认导入",(d,w)->a.restore(b)).show());
        }else if(uri!=null&&(code==EXPORT||code==TEMPLATE||code==PROGRESS)){
            work(()->{
                String s=code==TEMPLATE?asset("template.json"):code==PROGRESS?Backup.export(a.state).toString():images.exportBank().toString();
                if(!"content".equals(uri.getScheme()))throw new IOException("请使用系统文件选择器");
                try(OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("文件无法写入");out.write(s.getBytes(UTF_8));
                }
                return "导出完成";
            },a::toast);
        }
    }
}
