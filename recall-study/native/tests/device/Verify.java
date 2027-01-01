package cn.zhifan.nativeapp;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.ScrollView;
import android.widget.TextView;
import android.os.*;
import org.json.*;
import java.util.*;
import java.io.*;

/** Compiled only in the isolated .tests APK; the installed app has no test entry points. */
public final class Verify extends Instrumentation {
    MainActivity a;
    int count;
    boolean unitOnly,lightOnly,lensOnly,buttonsOnly,auditOnly,rewardOnly,menuOnly,polishOnly, motionOnly,showcaseOnly,swipeOnly,glassOnly,dockOnly,thumbOnly,learnOnly,glass;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        unitOnly=b!=null&&"true".equalsIgnoreCase(b.getString("unitOnly"));
        lightOnly=b!=null&&"true".equalsIgnoreCase(b.getString("lightDemo"));
        lensOnly=b!=null&&"true".equalsIgnoreCase(b.getString("lensDemo"));
        buttonsOnly=b!=null&&"true".equalsIgnoreCase(b.getString("buttons"));
        auditOnly=b!=null&&"true".equalsIgnoreCase(b.getString("audit"));
        rewardOnly=b!=null&&"true".equalsIgnoreCase(b.getString("rewardDemo"));
        menuOnly=b!=null&&"true".equalsIgnoreCase(b.getString("menuDemo"));
        polishOnly=b!=null&&"true".equalsIgnoreCase(b.getString("polishDemo"));
        motionOnly=b!=null&&"true".equalsIgnoreCase(b.getString("motion"));
        showcaseOnly=b!=null&&"true".equalsIgnoreCase(b.getString("showcase"));
        swipeOnly=b!=null&&"true".equalsIgnoreCase(b.getString("swipeDemo"));
        glassOnly=b!=null&&"true".equalsIgnoreCase(b.getString("glassDemo"));
        dockOnly=b!=null&&"true".equalsIgnoreCase(b.getString("dockDemo"));
        thumbOnly=b!=null&&"true".equalsIgnoreCase(b.getString("thumbDemo"));
        learnOnly=b!=null&&"true".equalsIgnoreCase(b.getString("learnDemo"));
        glass=b==null||!"false".equalsIgnoreCase(b.getString("glass"));
        start();
    }
    void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        count++;
    }
    private void onMain(Runnable f){
        Throwable[] failure={null};
        runOnMainSync(()->{try{f.run();}catch(Throwable t){failure[0]=t;}});
        if(failure[0]!=null)throw new AssertionError(failure[0]);
    }
    private void drainMain(){
        java.util.concurrent.CountDownLatch latch=new java.util.concurrent.CountDownLatch(1);
        onMain(()->Choreographer.getInstance().postFrameCallback(t->
                new Handler(Looper.getMainLooper()).post(latch::countDown)));
        try{latch.await(2,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException ignored){}
    }
    void ui(Runnable f){
        onMain(f);
        drainMain();
    }
    View root(){return a.getWindow().getDecorView();}
    View find(View v,String text){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(text.equals(v.getContentDescription())||v instanceof TextView&&text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){
            ViewGroup p=(ViewGroup)v;for(int i=0;i<p.getChildCount();i++){View f=find(p.getChildAt(i),text);if(f!=null)return f;}
        }
        return null;
    }
    void tap(String label){
        ui(()->{
            View v=find(root(),label);check(v!=null,"Missing: "+label);
            while(v!=null&&!v.isClickable())v=v.getParent() instanceof View?(View)v.getParent():null;
            check(v!=null&&v.performClick(),"Cannot tap: "+label);
        });SystemClock.sleep(305);
    }
    void swipe(boolean toRight){
        int width=root().getWidth(), height=root().getHeight();
        long start=SystemClock.uptimeMillis();
        for(int i=0;i<=12;i++){
            float t=i/12f;
            MotionEvent e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),i==0?MotionEvent.ACTION_DOWN:i==12?MotionEvent.ACTION_UP:MotionEvent.ACTION_MOVE,
                width*(toRight?.18f+.62f*t:.8f-.62f*t),height*.44f,0);
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            sendPointerSync(e);e.recycle();SystemClock.sleep(14);
        }
        SystemClock.sleep(350);
        drainMain();
    }
    void snapshot(String file){
        SystemClock.sleep(240);
        ui(()->{
            View v=root();
            Bitmap bmp=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(bmp));
            try(FileOutputStream out=new FileOutputStream(new File(a.getExternalFilesDir(null),file+".png"))){bmp.compress(Bitmap.CompressFormat.PNG,96,out);}
            catch(IOException e){throw new AssertionError(e);}
            bmp.recycle();
        });
    }
    void launch(){
        Intent it=new Intent(getTargetContext(),MainActivity.class);it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
        ActivityMonitor mon=addMonitor(MainActivity.class.getName(),null,false);
        getTargetContext().startActivity(it);
        a=(MainActivity)waitForMonitorWithTimeout(mon,15000);
        removeMonitor(mon);
        check(a!=null,"launch timeout");
        for(int i=0;i<100;i++){drainMain();if(a.state!=null)break;SystemClock.sleep(100);}
        check(a.state!=null,"no state");
        ui(()->a.finishSplash());
    }
    // Wait for the worker's posted UI callback, not a guessed time for parsing or bitmap decoding.
    void awaitWorker()throws Exception{
        a.worker.submit(()->{}).get(15,java.util.concurrent.TimeUnit.SECONDS);
        drainMain();
    }
    void dialogTap(String label){
        ui(()->{
            for(View window:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                if(window==root()||!window.isShown())continue;
                View action=find(window,label);
                if(action!=null){check(action.performClick(),"dialog action "+label);return;}
            }
            throw new AssertionError("missing dialog action "+label);
        });
    }
    String solid(int color){
        Bitmap bitmap=Bitmap.createBitmap(16,12,Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes);bitmap.recycle();
        return "data:image/png;base64,"+Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
    View photo(View view,String description){
        if(description.equals(view.getContentDescription())&&view.isClickable())return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View image=photo(group.getChildAt(i),description);
                if(image!=null)return image;
            }
        }
        return null;
    }
    void checkPhoto(String button,String title,int color)throws Exception{
        if(Build.VERSION.SDK_INT<29)return; // WindowInspector is public from API 29.
        tap(button);awaitWorker();
        ui(()->{
            for(View window:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                if(window==root()||!window.isShown())continue;
                View image=photo(window,title);
                if(image==null)continue;
                checkClose(window);
                Bitmap pixel=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
                Canvas canvas=new Canvas(pixel);
                canvas.translate(-image.getWidth()/2f,-image.getHeight()/2f);
                image.draw(canvas);
                check(pixel.getPixel(0,0)==color,"decoded native photo "+title);
                pixel.recycle();return;
            }
            throw new AssertionError("missing photo "+title);
        });
        dialogTap("关闭");
    }
    private static final String FIXTURE_ID="verify-fixture";
    private static final String FIXTURE_TITLE="回归测试课";
    private static final int FIXTURE_TOTAL=22, FIXTURE_CARDS=19, FIXTURE_IMAGES=2;
    private JSONObject buildFixtureBank()throws Exception{
        JSONArray cards=new JSONArray(),quiz=new JSONArray();
        // Chapter 1: 4 core items (terms + 2 quiz + cloze) + 1 derived variant for Learn flow checks.
        cards.put(new JSONObject().put("id","t01").put("ch",1).put("kind","terms").put("key",true)
                .put("concept","核心概念1").put("stem","公共题干一。").put("q","什么是核心概念1？")
                .put("a","核心概念1的标准定义答案文本。")
                .put("imageIds",new JSONArray().put("ref1")).put("ref","P1"));
        cards.put(new JSONObject().put("id","g001").put("ch",1).put("kind","cloze").put("key",true)
                .put("concept","挖空概念1")
                .put("q","能量守恒定律指出能量既不会{{凭空产生}}也不会{{凭空消失}}，只会{{相互转化}}。")
                .put("ref","P4"));
        cards.put(new JSONObject().put("id","v01").put("ch",1).put("kind","cloze")
                .put("variant",true).put("sourceType","变式").put("concept","核心概念1")
                .put("q","核心概念1的派生特征是{{特征一}}与{{特征二}}。").put("ref","P5"));
        quiz.put(new JSONObject().put("id","p27a").put("ch",1).put("key",true).put("concept","单选概念A")
                .put("q","单选测试题 A？")
                .put("options",new JSONArray().put("正确选项A").put("干扰选项B").put("干扰选项C").put("干扰选项D"))
                .put("answer",0).put("why","A 是正确答案。").put("ref","P2"));
        quiz.put(new JSONObject().put("id","p27b").put("ch",1).put("key",true).put("concept","单选概念D")
                .put("q","型号 6-QA-105 表示什么含义？")
                .put("options",new JSONArray().put("干扰项1").put("干扰项2").put("干扰项3").put("6 节串联起动型 105 A·h"))
                .put("answer",3).put("why","D 是正确答案。").put("ref","P3"));
        // Chapter 2: 15 terms (t02..t16) + p29a + g026 for scrolling, thumb, polish, swipe, and audit suites.
        for(int i=2;i<=16;i++){
            String id=String.format(Locale.ROOT,"t%02d",i);
            cards.put(new JSONObject().put("id",id).put("ch",2).put("kind","terms").put("key",i<=6)
                    .put("concept","概念"+i).put("stem","公共题干"+i+"。")
                    .put("q","什么是术语"+i+"？")
                    .put("a","术语"+i+"的标准定义与核心说明。").put("ref","P"+(i+4)));
        }
        cards.put(new JSONObject().put("id","g026").put("ch",2).put("kind","cloze").put("key",true)
                .put("concept","挖空概念2")
                .put("q","6-QA-105 表示{{起动型}}、{{干式荷电}}、额定容量{{105 A·h}}。")
                .put("imageIds",new JSONArray().put("ref1").put("ref2")).put("ref","P21"));
        quiz.put(new JSONObject().put("id","p29a").put("ch",2).put("concept","单选概念C")
                .put("q","单选测试题 C？")
                .put("options",new JSONArray().put("干扰项1").put("干扰项2").put("正确项C").put("干扰项4"))
                .put("answer",2).put("why","C 是正确答案。").put("ref","P20"));
        JSONArray plan=new JSONArray()
                .put(new JSONArray().put("2027-01-05").put("阶段1").put("基础梳理").put(new JSONObject().put("title","基础巩固")))
                .put(new JSONArray().put("2027-01-19").put("阶段2").put("综合冲刺").put(new JSONObject().put("title","考前冲刺")));
        return new JSONObject()
                .put("id",FIXTURE_ID).put("title",FIXTURE_TITLE)
                .put("topics",new JSONArray().put("基础概念").put("进阶应用"))
                .put("exam",new JSONObject().put("date","2027-01-20").put("plan",plan))
                .put("cards",cards).put("quiz",quiz)
                .put("images",new JSONObject().put("ref1",solid(Color.BLUE)).put("ref2",solid(Color.GREEN)));
    }
    private void installFixtureBank(Context c)throws Exception{
        FilesHub.saveLocalBank(c,buildFixtureBank());
        c.getSharedPreferences("app",0).edit()
                .putString("course."+FIXTURE_ID,FIXTURE_TITLE)
                .putString("selected",FIXTURE_ID).commit();
    }
    private void cleanupFixtureBanks(Context c){
        FilesHub.deleteLocalBank(c,FIXTURE_ID,"example-deck",true);
        FilesHub.deleteLocalBank(c,"verify-photos","example-deck",true);
    }
    private void seedDueRecords(String... ids)throws Exception{
        long due=System.currentTimeMillis()-3600_000L;
        long time=due-86400_000L;
        for(String id:ids){
            JSONObject r=new JSONObject().put("rating",2).put("stage",1).put("clean",1)
                    .put("misses",0).put("lastMiss",0).put("time",time).put("due",due)
                    .put("d",5.0).put("s",1.5);
            MainActivity.set(a.records(),id,r);
        }
        a.save();
    }
    void checkCourseSwitch()throws Exception{
        String builtin=a.courseId(), originalTitle=a.bank.getString("title");
        int builtinSize=a.lookup.size();
        String progress=Backup.export(a.state).toString();
        String title="测试图卡";
        JSONObject q=new JSONObject().put("id","t01").put("ch",1).put("kind","terms")
                .put("stem","观察题图。").put("q","图中是什么颜色？").put("a","蓝色")
                .put("figureIds",new JSONArray().put("front")).put("imageIds",new JSONArray().put("back"));
        JSONObject bank=new JSONObject().put("id","verify-photos").put("title",title)
                .put("topics",new JSONArray().put("颜色")).put("cards",new JSONArray().put(q))
                .put("images",new JSONObject().put("front",solid(Color.BLUE)).put("back",solid(Color.GREEN)));
        if(Build.VERSION.SDK_INT>=29){
            ui(()->a.files.parse(bank::toString));awaitWorker();
            check(a.courseId().equals(builtin)&&a.files.existing("verify-photos")==null,"preview does not save");
            dialogTap("确认导入");
        }else{
            JSONObject validated=BankIO.parse(bank.toString(),null);
            ui(()->a.files.install(validated));
        }
        awaitWorker();
        check(a.courseId().equals("verify-photos")&&a.lookup.size()==1,"activate imported bank");
        check(a.records().length()==0&&a.todayAnswers().length()==0,"same question ID isolated by course");
        check(a.files.existing(a.courseId()).optJSONObject("images")==null&&BankIO.imageCount(a.files.existing(a.courseId()))==2,"persist split image index");
        check(new Photos(a).exportBank().getJSONObject("images").length()==2,"export reassembles split images");
        ui(()->{
            try{
                JSONObject item=new JSONObject().put("id","t01").put("section","terms").put("sec",48).put("why","阶段必练");
                MainActivity.set(a.plan(),"items",new JSONArray().put(item));
            }catch(JSONException e){throw new AssertionError(e);}
            a.begin(Collections.singletonList("t01"),"今日复习",true,null);
        });
        SystemClock.sleep(300);
        check(find(root(),"观察题图。")!=null&&find(root(),"查看题图")!=null,"shared prompt and figure");
        check(find(root(),"查看参考原图")==null&&find(root(),"蓝色")==null,"answer side hidden");
        checkPhoto("查看题图","题目图",Color.BLUE);
        tap("收藏本题");tap("查看答案");
        check(find(root(),"蓝色")!=null&&find(root(),"查看参考原图")!=null,"answer side revealed");
        checkPhoto("查看参考原图","参考图",Color.GREEN);
        SystemClock.sleep(300);
        tap("记住了");tap("完成");
        check(a.saved("t01")&&a.records().getJSONObject("t01").getInt("rating")==2,"new bank saved");
        JSONObject backup=Backup.export(a.state);
        JSONObject blank=Backup.parse(new JSONObject(backup.toString()).put("saved",new JSONArray())
                .put("records",new JSONObject()).put("days",new JSONObject()).toString(),a.bank,a.lookup.keySet());
        ui(()->a.restore(blank));
        check(!a.saved("t01")&&a.records().length()==0&&a.plan().getJSONArray("items").length()==0&&a.plan().optInt("unlearned")==1,"restore blank state");
        JSONObject restored=Backup.parse(backup.toString(),a.bank,a.lookup.keySet());
        ui(()->a.restore(restored));launch();
        check(a.courseId().equals("verify-photos")&&a.saved("t01")&&a.todayAnswers().getInt("t01")==2,"restore persisted");
        check(a.state.getJSONObject("completedDays").has(a.today()),"calendar restored");
        tap("我的");tap("我的题库");tap(originalTitle);awaitWorker();
        check(a.courseId().equals(builtin)&&a.lookup.size()==builtinSize,"switch back to built-in course");
        check(Backup.export(a.state).toString().equals(progress),"original progress unchanged");
    }
    void checkSaveLightAndBackdrop()throws Exception{
        // 1. Debounced background save coalesces bursts & flushSave persists synchronously.
        ui(()->a.flushSave());
        long before=a.saveCommitCount();
        ui(()->{
            for(int i=0;i<5;i++)a.save();
            check(a.hasPendingSave(),"rapid saves stay pending inside debounce window");
        });
        SystemClock.sleep(520);
        ui(()->a.flushSave());
        check(!a.hasPendingSave(),"flush clears dirty flag");
        check(a.saveCommitCount()==before+1,"5 rapid saves coalesce to 1 commit, delta="+(a.saveCommitCount()-before));
        ui(()->{
            a.setNote("t01","flush-probe-ok");
            a.flushSave();
            check(!a.hasPendingSave(),"note flush clears dirty flag");
            check(a.progress.getString("state","").contains("flush-probe-ok"),"flush persisted synchronously");
            a.setNote("t01","");
            a.flushSave();
        });

        // 2. GlassLight idle sleep stops Choreographer (0 Hz) when powerSaveMotion is on, and wakes without phase jump.
        boolean animators=android.animation.ValueAnimator.areAnimatorsEnabled();
        if(a.u.glass&&animators){
            boolean oldPowerSave=a.u.powerSaveMotion;
            try{
                ui(()->{
                    a.u.powerSaveMotion=true;
                    a.u.light.setIdleSleepMs(450L);
                    a.u.light.wake();
                    check(!a.u.light.isSleeping()&&a.u.light.isScheduled(),"GlassLight wakes and schedules");
                });
                SystemClock.sleep(750);
                long[] atSleep=new long[1];
                float[] phaseAtSleep=new float[1];
                ui(()->{
                    check(a.u.light.isSleeping()&&!a.u.light.isScheduled(),"GlassLight sleeps at 0 Hz after idle");
                    atSleep[0]=a.u.light.tickCount();
                    phaseAtSleep[0]=a.u.light.phaseSec();
                });
                SystemClock.sleep(280);
                ui(()->check(a.u.light.tickCount()==atSleep[0],"zero ticks while sleeping"));
                ui(()->{
                    a.u.light.wake();
                    check(!a.u.light.isSleeping()&&a.u.light.isScheduled(),"GlassLight wakes immediately");
                    check(Math.abs(a.u.light.phaseSec()-phaseAtSleep[0])<0.05f,"phase preserved across sleep/wake");
                });
                SystemClock.sleep(180);
                ui(()->check(a.u.light.tickCount()>atSleep[0],"ticks resume after wake"));
            }finally{
                ui(()->{
                    a.u.powerSaveMotion=oldPowerSave;
                    a.u.light.setIdleSleepMs(GlassLight.DEFAULT_IDLE_SLEEP_MS);
                    a.u.light.wake();
                });
            }
        }

        // 3. BackdropDrawable animates live & degrades cleanly across Dark / !glass / System without target leaks.
        if(a.u.glass){
            int oldMode=a.u.mode;
            boolean oldGlass=a.u.glass;
            try{
                Bitmap frame1=Bitmap.createBitmap(64,128,Bitmap.Config.ARGB_8888);
                Bitmap frame2=Bitmap.createBitmap(64,128,Bitmap.Config.ARGB_8888);
                try{
                    ui(()->{
                        View host=a.backdropHost();
                        check(host.getBackground() instanceof MainActivity.BackdropDrawable,"glass uses BackdropDrawable");
                        check(a.u.light.countForHost(host)==1,"single GlassLight registration for backdrop");
                        android.graphics.drawable.Drawable bg=host.getBackground();
                        bg.setBounds(0,0,64,128);
                        bg.draw(new Canvas(frame1));
                        a.u.light.wake();
                    });
                    if(animators){
                        SystemClock.sleep(450);
                        ui(()->{
                            android.graphics.drawable.Drawable bg=a.backdropHost().getBackground();
                            bg.setBounds(0,0,64,128);
                            bg.draw(new Canvas(frame2));
                        });
                        int diff=0;
                        for(int y=0;y<128;y+=4)for(int x=0;x<64;x+=4)
                            if(frame1.getPixel(x,y)!=frame2.getPixel(x,y))diff++;
                        check(diff>0,"backdrop flowing light advances over time");
                    }
                    ui(()->{
                        a.home(0);
                        a.u.light.wake();
                    });
                    SystemClock.sleep(120);
                    ui(()->{
                        View host=a.backdropHost();
                        android.graphics.drawable.Drawable bg=host.getBackground();
                        bg.setBounds(0,0,host.getWidth(),host.getHeight());
                        bg.draw(new Canvas(frame1));
                        View top=find(root(),"更多练习  ›");
                        if(top==null)top=find(root(),"按章学习");
                        if(top==null)top=find(root(),"今日复习");
                        View bot=dock(root());
                        check(top!=null&&bot!=null,"top and dock views attached for reflection sampling");
                        int[] tp=new int[2],bp=new int[2];
                        top.getLocationOnScreen(tp);
                        bot.getLocationOnScreen(bp);
                        check(bp[1]-tp[1]>200,"top and dock vertically separated");
                        float[] sTop=new float[4],sBot=new float[4];
                        a.u.light.sample(top,sTop);
                        a.u.light.sample(bot,sBot);
                        double dirDelta=Math.hypot(sTop[0]-sBot[0],sTop[1]-sBot[1]);
                        float energyDelta=Math.abs(sTop[2]-sBot[2]);
                        check(dirDelta>0.02||energyDelta>0.01f,
                                "glass reflections spatially coupled to flowing light (dirDelta="+dirDelta+", energyDelta="+energyDelta+")");
                    });
                }finally{
                    frame1.recycle();
                    frame2.recycle();
                }
                ui(()->{
                    a.appearance(Ui.DARK,true);
                    View host=a.backdropHost();
                    check(host.getBackground() instanceof MainActivity.BackdropDrawable,"dark glass uses BackdropDrawable");
                    check(a.u.light.countForHost(host)==1,"no backdrop leak across dark switch");
                    android.widget.Switch sw=GlassSheet.preference(a.u,"液态玻璃测试开关",false);
                    check(sw.getTrackDrawable() instanceof GlassSwitch.Track,"glass switch uses GlassSwitch.Track");
                    check(sw.getThumbDrawable() instanceof GlassSwitch.Thumb,"glass switch uses GlassSwitch.Thumb");
                    ViewGroup vg=(ViewGroup)host;
                    vg.addView(sw);
                    check(a.u.light.countForHost(sw)==1,"glass switch registers with GlassLight on attach");
                    sw.toggle();
                    check(sw.isChecked(),"glass switch toggles cleanly");
                    android.graphics.drawable.Drawable thumb=sw.getThumbDrawable();
                    Bitmap swBmp=Bitmap.createBitmap(160,80,Bitmap.Config.ARGB_8888);
                    Canvas swCanvas=new Canvas(swBmp);
                    int tw=Math.max(1,thumb.getIntrinsicWidth()),th=Math.max(1,thumb.getIntrinsicHeight());
                    thumb.setBounds(0,0,tw,th);
                    thumb.draw(swCanvas);
                    thumb.setBounds(60,0,60+tw,th);
                    thumb.draw(swCanvas);
                    swBmp.recycle();
                    vg.removeView(sw);
                    check(a.u.light.countForHost(sw)==0,"glass switch unregisters cleanly on detach");
                });
                ui(()->{
                    a.appearance(Ui.LIGHT,false);
                    View host=a.backdropHost();
                    check(!(host.getBackground() instanceof MainActivity.BackdropDrawable),"non-glass drops BackdropDrawable");
                    check(a.u.light.countForHost(host)==0,"non-glass unregisters backdrop");
                    check(!a.u.light.isScheduled(),"non-glass stops GlassLight");
                    android.widget.Switch flat=GlassSheet.preference(a.u,"平实开关",true);
                    check(!(flat.getTrackDrawable() instanceof GlassSwitch.Track),"non-glass switch uses flat track");
                    check(!(flat.getThumbDrawable() instanceof GlassSwitch.Thumb),"non-glass switch uses flat thumb");
                    check(a.u.light.countForHost(flat)==0,"non-glass switch skips GlassLight");
                });
            }finally{
                ui(()->{
                    a.appearance(oldMode,oldGlass);
                    View host=a.backdropHost();
                    check(a.u.light.countForHost(host)==(oldGlass?1:0),"restored backdrop target count");
                });
            }
        }
    }
    void checkSystemAppearance(String answer) throws Exception{
        android.content.res.Configuration real = new android.content.res.Configuration(a.getResources().getConfiguration());
        check(a.u.mode==Ui.SYSTEM,"fresh install follows Android");
        String before=a.state.toString();
        for(boolean night:new boolean[]{true,false}){
            android.content.res.Configuration sample=new android.content.res.Configuration(real);
            sample.uiMode=(sample.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    | (night?android.content.res.Configuration.UI_MODE_NIGHT_YES:android.content.res.Configuration.UI_MODE_NIGHT_NO);
            ui(()->a.onConfigurationChanged(sample));
            check(a.u.dark==night,"palette follows a live system change");
            check(find(root(),answer)!=null&&find(root(),"遮住答案")!=null,"theme retains revealed term");
            check(a.state.toString().equals(before),"theme must not mutate session or grades");
            snapshot(night?"night-rating":"light-rating");
        }
        ui(()->a.onConfigurationChanged(real));
        check(a.u.dark==Ui.night(real),"restored actual palette");
    }
    private TextView findStartingWith(View v,String prefix){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(v instanceof TextView&&((TextView)v).getText().toString().startsWith(prefix))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup p=(ViewGroup)v;
            for(int i=0;i<p.getChildCount();i++){
                TextView f=findStartingWith(p.getChildAt(i),prefix);
                if(f!=null)return f;
            }
        }
        return null;
    }
    private void tapStartingWith(String prefix){
        ui(()->{
            View v=findStartingWith(root(),prefix);check(v!=null,"Missing prefix: "+prefix);
            while(v!=null&&!v.isClickable())v=v.getParent() instanceof View?(View)v.getParent():null;
            check(v!=null&&v.performClick(),"Cannot tap prefix: "+prefix);
        });SystemClock.sleep(320);
    }
    private void tapSwitch(String label){
        ui(()->{
            View v=find(root(),label);check(v!=null,"Missing switch: "+label);
            check(v instanceof android.widget.Switch,"Expected Switch: "+label);
            ((android.widget.Switch)v).toggle();
        });SystemClock.sleep(240);
    }
    private String currentLearnQuizId(){
        try{
            JSONObject d=a.state.optJSONObject("learnDraft");
            if(d==null)return null;
            JSONArray q=d.optJSONArray("quizQueue");
            if(q==null||q.length()==0)return null;
            return q.getJSONObject(0).optString("id");
        }catch(Exception e){return null;}
    }
    private void checkLearnFlow()throws Exception{
        check(FIXTURE_ID.equals(a.courseId()),"learn flow requires fixture bank");
        check(a.records().length()==0,"learn flow starts clean");
        check(find(root(),"按章学习")!=null&&find(root(),"选择章节 ›")!=null&&find(root(),"今日暂无复习")!=null,
                "home prioritizes Learn when review is empty");
        tap("选择章节 ›");
        check(find(root(),"极速考点")!=null&&find(root(),"重点精学")!=null&&find(root(),"完整主干")!=null
                &&find(root(),"浏览包含派生变式")!=null,"learn 3-tier mode controls present");
        tapSwitch("浏览包含派生变式");
        check(a.learnIncludeVariants(),"includeVariants enabled");
        tapSwitch("浏览包含派生变式");
        check(!a.learnIncludeVariants(),"includeVariants disabled");
        tap("极速考点");
        check(Planner.LEARN_CONCEPT.equals(a.learnMode())&&find(root(),"浏览包含派生变式")==null,"concept mode selected and hides variant switch");
        tap("重点精学");
        check(Planner.LEARN_KEY.equals(a.learnMode())&&a.learnKeyOnly()&&find(root(),"浏览包含派生变式")==null,"key mode selected");
        tap("完整主干");
        check(Planner.LEARN_FULL.equals(a.learnMode())&&!a.learnKeyOnly()&&find(root(),"浏览包含派生变式")!=null,"full mode restored");

        tap("第 1 章  基础概念");
        check(a.records().length()==0&&find(root(),"本来就会")!=null,"browse starts without writing records");
        // Mark known on first card, then navigate back and undo to verify zero premature writes.
        tap("本来就会");
        check(a.records().length()==0,"mark known does not commit during browse");
        swipe(true);
        check(find(root(),"撤销已会")!=null,"undo known available after swipe back");
        tap("撤销已会");
        check(find(root(),"本来就会")!=null&&a.records().length()==0,"undo known keeps records empty");
        // Mark first card known and walk to the end of the 4-card core batch.
        tap("本来就会");
        for(int i=0;i<5;i++){
            if(findStartingWith(root(),"开始本批小测")!=null)break;
            tap("下一张");
        }
        check(findStartingWith(root(),"开始本批小测 · 3 题")!=null,"3 cards queued after 1 mark-known");
        // Exit to verify learnDraft persistence & resume row on chapters page.
        tap("返回");
        check(a.state.has("learnDraft"),"learnDraft saved on exit");
        check(find(root(),"继续上次学习")!=null,"chapters page displays resume row");
        tap("继续上次学习");
        check(a.records().length()==0,"resume keeps mark-known uncommitted");
        for(int i=0;i<5;i++){
            if(findStartingWith(root(),"开始本批小测")!=null)break;
            tap("下一张");
        }
        tapStartingWith("开始本批小测");
        check(a.records().length()==1,"mark-known commits when entering quiz");
        int quizStartSize=a.state.optJSONObject("learnDraft").optJSONArray("quizQueue").length();
        check(quizStartSize==4,"variant v01 auto-probed into quiz (3 core + 1 variant), got "+quizStartSize);

        boolean missedOnce=false;
        for(int step=0;step<14;step++){
            if(find(root(),"第 1 章已学完")!=null)break;
            String qid=currentLearnQuizId();
            check(qid!=null,"active quiz turn id at step "+step);
            JSONObject q=a.lookup.get(qid);
            JSONArray opts=q.optJSONArray("options");
            if(opts!=null){
                int ans=q.optInt("answer");
                if(!missedOnce){
                    missedOnce=true;
                    int wrong=(ans+1)%opts.length();
                    tap(opts.getString(wrong));
                    check(!a.records().has(qid),"wrong quiz answer must not write records");
                    check(findStartingWith(root(),"错题稍后重测")!=null,"wrong answer schedules retest");
                }else{
                    tap(opts.getString(ans));
                }
                tap(find(root(),"完成本批")!=null?"完成本批":"下一题");
            }else if("cloze".equals(Planner.kind(q))){
                tap("核对全部");
                SystemClock.sleep(320);
                tap("记住了");
            }else{
                tap("查看答案");
                SystemClock.sleep(320);
                tap("记住了");
            }
        }
        check(find(root(),"第 1 章已学完")!=null,"chapter summary reached");
        check(a.records().length()==5,"all 4 core + 1 variant committed after quiz");
        check(a.state.optJSONArray("todayLearned").length()>=4,"todayLearned populated");
        check(a.state.optJSONObject("completedDays").has(a.today()),"calendar lit after learn batch");
        tap("回章节列表");
        check(find(root(),"已学完 · 点击考前速览")!=null,"completed chapter shows preview hint");
        String snapshotRecords=a.records().toString();
        tap("第 1 章  基础概念");
        for(int i=0;i<8;i++){
            if(find(root(),"完成速览")!=null){tap("完成速览");break;}
            tap("下一张");
        }
        check(snapshotRecords.equals(a.records().toString()),"preview mode must not mutate records");
        ui(()->a.onBackPressed());
        SystemClock.sleep(200);
    }
    private String learnDemo()throws Exception{
        Context c=getTargetContext();
        check(c.getPackageName().endsWith(".tests"),"learn isolation");
        SharedPreferences prefs=c.getSharedPreferences("app",0);
        String oldSelected=prefs.getString("selected",null);
        boolean hadGlass=prefs.contains("glass"),oldGlass=prefs.getBoolean("glass",true);
        try{
            prefs.edit().clear().putBoolean("confetti",false).putBoolean("glass",glass).commit();
            cleanupFixtureBanks(c);
            installFixtureBank(c);
            launch();
            checkLearnFlow();
            return "Native learn flow passed: "+count+" checks\n";
        }finally{
            try{if(a!=null)ui(()->a.finish());}
            finally{
                cleanupFixtureBanks(c);
                SharedPreferences.Editor ed=prefs.edit();
                if(oldSelected==null)ed.remove("selected");else ed.putString("selected",oldSelected);
                if(hadGlass)ed.putBoolean("glass",oldGlass);else ed.remove("glass");
                ed.commit();
            }
        }
    }
    void runTests()throws Exception{
        Context c=getTargetContext();
        check(c.getPackageName().endsWith(".tests"),"isolation");
        BankIOChecks.check(c);FormulaTextChecks.check(c);PlannerChecks.check(c);BackupChecks.check(c);AiCancelChecks.check();NoticeChecks.check(c);UpdateChecks.check(c);CloudSyncChecks.check(c);SearchAndWrongChecks.checkCore();TermAndReviewChecks.checkCore();
        c.getSharedPreferences("app",0).edit().clear().putBoolean("confetti",false).commit();
        cleanupFixtureBanks(c);
        try{
            // First verify the public default bundled example-deck.
            launch();
            check("example-deck".equals(a.courseId())&&a.lookup.size()>=2,"default bundled example deck");
            check(a.feedback.choice()==AnswerFeedback.Style.OFF,"respect disabled legacy effect");
            ui(()->a.finish());

            // Install synthetic fixture course and run Learn flow from a clean 0-record state.
            installFixtureBank(c);
            launch();
            checkLearnFlow();
            ui(()->a.finish());

            // Reset fixture state and seed due review records to exercise v2.2 review & legacy flows.
            c.getSharedPreferences("course-"+FIXTURE_ID,0).edit().clear().commit();
            launch();
            // Always exercise the first phase, including when the bundled January 2027 date has passed.
            JSONObject profile=new JSONObject().put("goal","exam").put("minutes",15)
                    .put("date",java.time.LocalDate.now().plusDays(18).toString());
            ui(()->{
                try{
                    seedDueRecords("t01","t02","t03","t04","p27a","p27b","g001");
                    MainActivity.set(a.state,"todayLearned",new JSONArray().put("t01").put("t02").put("t03").put("t04"));
                }
                catch(Exception e){throw new AssertionError(e);}
                a.replan(profile);
            });
            check(Planner.stage(a.bank,a.profile(),a.today()).getInt("phase")==0,"relative first exam phase");
            check(a.feedback.choice()==AnswerFeedback.Style.OFF,"respect disabled legacy effect");
            check(a.lookup.size()==FIXTURE_TOTAL,"question count");
            check(a.hasPhotos(a.lookup.get("t01"),false),"source photo");
            check(!a.hasPhotos(a.lookup.get("t01"),true),"photo hidden");
            JSONObject export=new Photos(a).exportBank();
            check(export.getJSONObject("images").length()==FIXTURE_IMAGES,"all pictures");
            check(BankIO.parse(export.toString(),null).getJSONArray("cards").length()==FIXTURE_CARDS,"export/import");
            snapshot("home");
            check(find(root(),"设置考试倒计时")==null,"exam countdown placeholder hidden when date set");
            String courseTitle=a.bank.optString("title");
            check(find(root(),"切换题库")==null,"title drawer initially folded");
            tap(courseTitle);
            check(find(root(),"切换题库")!=null&&find(root(),"长期记忆")!=null&&find(root(),"考前冲刺")!=null,"title drawer expands on tap");
            snapshot("home-title-open");
            tap("长期记忆");
            check(find(root(),"设置考试倒计时")==null,"exam countdown hidden in memory mode");
            tap(courseTitle);
            tap("考前冲刺");
            check(find(root(),"切换题库")==null,"title drawer collapses after switching back to exam mode");
            if(Pages.isBedtimeAutoWindow()){
                check(find(root(),"睡前 5 分钟巩固")!=null&&find(root(),"去巩固")==null,"bedtime folded during active review");
                tap("睡前 5 分钟巩固");
                check(find(root(),"去巩固")!=null&&find(root(),"今日新学全刷 · 4 题")!=null,"bedtime expands on tap");
                snapshot("home-bedtime-open");
                tap("睡前 5 分钟巩固");
            }
            tap("更多练习  ›");
            String firstGroup=find(root(),"到期复习")!=null?"到期复习":find(root(),"薄弱题复测")!=null?"薄弱题复测":"名词解释";
            if(find(root(),firstGroup)!=null){tap(firstGroup);snapshot("fold");tap(firstGroup);}
            ui(()->a.onBackPressed());SystemClock.sleep(200);
            tap("我的");snapshot("me");
            for(String label:new String[]{"学习计划","考前安排","练习回顾","学习记录","明日预告","我的题库","考点卡库","错题本","我的收藏"}){
                if(find(root(),label)==null&&label.equals("考前安排"))continue;
                tap(label);
                ui(()->a.onBackPressed());SystemClock.sleep(200);
            }
            tap("设置");
            for(String label:new String[]{"外观与反馈","消息通知","记录与备份","检查更新"}){
                tap(label);
                if(label.equals("消息通知")){
                    check(find(root(),"开启消息通知")!=null,"notice master switch");
                    check(find(root(),"每日复习提醒")!=null,"notice daily row");
                    check(find(root(),"立即发测试通知")!=null,"notice instant test button");
                    check(find(root(),"10 秒后定时测试")!=null,"notice timed test button");
                }
                if(label.equals("检查更新")){
                    check(find(root(),"立即检查更新")!=null,"update check button");
                    check(find(root(),"保存更新源")!=null,"update save source button");
                }
                if(label.equals("外观与反馈")){
                    check(find(root(),"玻璃导光反馈")!=null,"glass glow switch present");
                    check(find(root(),"关闭").isSelected(),"off selected");
                    tap("礼花");check(a.feedback.choice()==AnswerFeedback.Style.CONFETTI,"enable from disabled");
                    tap("关闭");check(a.feedback.getCallback()==null,"off cancels effect immediately");
                    check(a.records().length()==7,"preview never scores");
                }
                ui(()->a.onBackPressed());SystemClock.sleep(200);
            }
            ui(()->a.onBackPressed());SystemClock.sleep(200);
            tap("练习");tap("开始复习");snapshot("daily");
            tap("我的");tap("练习");check(find(root(),"跳过")!=null,"resume from bottom tabs");
            String first=a.state.getJSONObject("dailyDraft").getJSONArray("queue").getJSONObject(0).getString("id");
            swipe(false);check(!first.equals(a.state.getJSONObject("dailyDraft").getJSONArray("queue").getJSONObject(0).getString("id")),"swipe next");
            swipe(true);check(first.equals(a.state.getJSONObject("dailyDraft").getJSONArray("queue").getJSONObject(0).getString("id")),"swipe undo");
            tap("跳过");tap("上题");tap(find(root(),"返回练习")!=null?"返回练习":"返回");
            check(a.state.has("dailyDraft")&&a.records().length()==7,"skip not scored");
            launch();check(a.state.has("dailyDraft"),"draft survived");
            tap("继续复习");tap(find(root(),"返回练习")!=null?"返回练习":"返回");
            ui(()->a.start(Arrays.asList("t01","p27a","g001"),"专项练习"));
            String term=a.lookup.get("t01").optString("a");
            check(find(root(),term)==null,"term sealed");
            check(find(root(),a.lookup.get("t01").getString("q")).getGlobalVisibleRect(new Rect()),"visible term prompt");tap("查看答案");
            check(find(root(),term)!=null&&find(root(),term).getGlobalVisibleRect(new Rect()),"visible verbatim answer");snapshot("term");checkSystemAppearance(term);
            tap("遮住答案");check(find(root(),term)==null,"hide");
            tap("查看答案");SystemClock.sleep(300);tap("有点模糊");check(a.records().optJSONObject("t01").optInt("rating")==1,"rating 1");
            // Choose a wrong option by text in case choice order is shuffled on review.
            JSONObject qA=a.lookup.get("p27a");
            tap(qA.getJSONArray("options").getString((qA.optInt("answer")+1)%4));
            check(a.records().optJSONObject("p27a").optInt("rating")==0,"wrong");
            Rect rect=new Rect();View next=find(root(),"下一题");
            check(next!=null&&next.getGlobalVisibleRect(rect)&&rect.height()>=a.u.dp(45),"pinned CTA");
            snapshot("wrong");tap("下一题");tap("核对全部");tap("全部遮住");tap("核对全部");SystemClock.sleep(300);tap("记住了");
            check(a.records().optJSONObject("g001").optInt("rating")==2,"cloze");
            tap("返回练习");tap("我的");tap("练习回顾");snapshot("calendar");
            ui(()->a.open(()->new Recap(a).day(a.today())));snapshot("review");tap("只练弱项 · 2 题");
            check(a.state.getJSONObject("draft").getJSONArray("ids").length()==2,"filter weak");
            launch();check(a.records().length()==7,"records after relaunch");
            check(a.todayAnswers().length()==3,"day after relaunch");
            ui(()->{
                JSONObject item=new JSONObject();
                MainActivity.set(item,"id","p27b");
                MainActivity.set(a.plan(),"items",new JSONArray().put(item));
                a.state.remove("dailyDraft");
                a.begin(Collections.singletonList("p27b"),"今日复习",true,null);
            });
            SystemClock.sleep(300);
            JSONObject qB=a.lookup.get("p27b");
            tap(qB.getJSONArray("options").getString(qB.optInt("answer")));
            check(a.state.getJSONObject("completedDays").getJSONObject(a.today()).optInt("total")==1,"completed calendar");
            tap("查看小结");tap("完成");
            tap("我的");tap("练习回顾");snapshot("completed");
            checkCourseSwitch();
            checkSaveLightAndBackdrop();
        }finally{
            try{if(a!=null)ui(()->a.finish());}
            finally{cleanupFixtureBanks(c);}
        }
    }
    // Optional real touch comparison. Keep the normal verification path and its screenshots separate.
    private long origin;
    private final StringBuilder inputs=new StringBuilder();
    private long elapsed(){return SystemClock.uptimeMillis()-origin;}
    private void until(long ms){long remaining=ms-elapsed();if(remaining>0)SystemClock.sleep(remaining);}
    private Motion.Dock dock(View view){
        if(view instanceof Motion.Dock)return (Motion.Dock)view;
        if(view instanceof ViewGroup){
            ViewGroup g=(ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++){
                Motion.Dock d=dock(g.getChildAt(i));if(d!=null)return d;
            }
        }
        return null;
    }
    private Point center(String label){
        Point p=new Point();
        ui(()->{
            View target="我的".equals(label)||"练习".equals(label)
                    ?dock(root()).getChildAt("我的".equals(label)?1:0):find(root(),label);
            check(target!=null&&target.isShown()&&target.getGlobalVisibleRect(new Rect()),"hidden "+label);
            int[] xy=new int[2];target.getLocationOnScreen(xy);
            p.set(xy[0]+target.getWidth()/2,xy[1]+target.getHeight()/2);
        });
        return p;
    }
    private void pointer(long down,int action,float x,float y){
        MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try{sendPointerSync(e);}finally{e.recycle();}
    }
    private void touch(long at,String label,int hold,boolean cancel){
        Point p=center(label);until(at);
        inputs.append(" ").append(label).append(cancel?"(cancel)":"").append("@").append(elapsed());
        long down=SystemClock.uptimeMillis();
        pointer(down,MotionEvent.ACTION_DOWN,p.x,p.y);
        until(down-origin+hold);
        pointer(down,cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,p.x,p.y);
    }
    private void drag(long at,String from,String to){
        Point p=center(from),q=center(to);until(at);
        inputs.append(" drag-").append(to).append("@").append(elapsed());
        long down=SystemClock.uptimeMillis();
        pointer(down,MotionEvent.ACTION_DOWN,p.x,p.y);
        // Wall-clock progression keeps the drag speed stable under a slow emulator.
        for(int i=1;i<=36;i++){
            long tick=down-origin+40+i*560/36;
            if(elapsed()>tick+15&&i<36)continue;
            until(tick);
            float f=i/36f;
            pointer(down,MotionEvent.ACTION_MOVE,p.x+(q.x-p.x)*f,p.y+(q.y-p.y)*f);
        }
        until(down-origin+630);pointer(down,MotionEvent.ACTION_UP,q.x,q.y);
    }
    private void expect(long at,String label){
        until(at);ui(()->check(find(root(),label)!=null,"missing after touch: "+label));
    }
    private String motion()throws Exception{
        long launched=SystemClock.uptimeMillis();
        Context c=getTargetContext();
        check(c.getPackageName().endsWith(".tests"),"motion isolation");
        SharedPreferences prefs=c.getSharedPreferences("app",0);
        String oldSelected=prefs.getString("selected",null);
        boolean hadGlass=prefs.contains("glass"),oldGlass=prefs.getBoolean("glass",true);
        HandlerThread metrics=new HandlerThread("motion-metrics");
        List<long[]> frames=Collections.synchronizedList(new ArrayList<>());
        Window.OnFrameMetricsAvailableListener listener=(window,frame,lost)->frames.add(new long[]{
                frame.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)/1_000_000,
                frame.getMetric(FrameMetrics.TOTAL_DURATION),lost});
        boolean attached=false;
        try{
            installFixtureBank(c);
            prefs.edit().putBoolean("glass",glass).commit();
            c.getSharedPreferences("course-"+FIXTURE_ID,0).edit().remove("state").commit();
            launch();
            JSONObject profile=new JSONObject().put("goal","exam").put("minutes",15)
                    .put("date",java.time.LocalDate.now().plusDays(17).toString());
            ui(()->{
                try{seedDueRecords("t01","t02","t03","t04","p27a","p27b","g001");}
                catch(Exception e){throw new AssertionError(e);}
                a.replan(profile);
                // Start with the first term to exercise the reveal controls without grading a choice.
                JSONArray items=a.plan().optJSONArray("items"),ordered=new JSONArray();
                for(boolean terms:new boolean[]{true,false})for(int i=0;i<items.length();i++){
                    JSONObject item=items.optJSONObject(i);
                    if(terms=="terms".equals(item.optString("section")))ordered.put(item);
                }
                MainActivity.set(a.plan(),"items",ordered);
                a.home(0);
            });
            if(root().isHardwareAccelerated()){
                metrics.start();
                ui(()->a.getWindow().addOnFrameMetricsAvailableListener(listener,new Handler(metrics.getLooper())));
                attached=true;
            }
            // Keep launch and first layout outside the gesture trace. Include the
            // entire first opening in a recording even on a slow emulator.
            drainMain();
            SystemClock.sleep(1060);
            frames.clear();
            origin=SystemClock.uptimeMillis();
            android.util.Log.i("ZhifanMotion","ready uptimeMs="+origin);
            long[] boundaries=new long[6];
            touch(250,"名词解释",80,false);
            until(690);touch(700,"名词解释",80,false);expect(1040,"开始复习");
            until(1100);boundaries[1]=elapsed();
            for(int i=0;i<4;i++){
                boolean right=i%2==0;
                touch(1160+500*i,right?"我的":"练习",85,false);
                expect(1490+500*i,right?"我的题库":"开始复习");
            }
            until(3100);boundaries[2]=elapsed();
            drag(3150,"练习","我的");expect(4010,"我的题库");
            drag(4150,"我的","练习");expect(5010,"开始复习");
            until(5100);boundaries[3]=elapsed();
            touch(5150,"开始复习",160,false);expect(5650,"查看答案");
            touch(5750,"查看答案",175,false);expect(6210,"遮住答案");
            // ACTION_CANCEL is essential: exercise spring release without submitting any rating.
            touch(6250,"没记住",145,true);
            touch(6630,"有点模糊",145,true);
            touch(7010,"记住了",145,true);
            touch(7500,"遮住答案",95,false);expect(7980,"查看答案");
            until(8100);boundaries[4]=elapsed();
            // Measure the held lens separately from page navigation, card
            // morphs and grading. The drag ends in CANCEL and never scores.
            dragReveal(8270,true);
            until(9770);boundaries[5]=elapsed();
            check(find(root(),"查看答案")!=null,"cancel must keep the term sealed");
            check(a.records().length()==0&&a.todayAnswers().length()==0,"motion must not score");
            StringBuilder report=new StringBuilder("Native motion passed; glass=").append(glass)
                    .append(" launchToReadyMs=").append(origin-launched).append(" originUptimeMs=").append(origin)
                    .append("\nTouch start offsets ms:").append(inputs).append("\n");
            String[] stages={"fold","switch","drag","buttons","lens"};
            long[] details={boundaries[3],5750,6250,7500,boundaries[4]};
            synchronized(frames){
                for(int i=0;i<stages.length;i++){
                    List<Long> ns=new ArrayList<>();long lost=0;int over=0;
                    for(long[] frame:frames){
                        long at=frame[0]-origin;
                        if(at<boundaries[i]||at>=boundaries[i+1]||frame[1]<=0)continue;
                        ns.add(frame[1]);lost+=frame[2];if(frame[1]>16_666_667L)over++;
                    }
                    report.append(stages[i]).append(" ").append(boundaries[i]).append("..").append(boundaries[i+1]).append(" ms");
                    if(ns.isEmpty()){report.append(" no FrameMetrics samples\n");continue;}
                    Collections.sort(ns);
                    report.append(String.format(Locale.US," frames=%d p50=%.2fms p95=%.2fms over16.7ms=%d droppedReports=%d%n",
                            ns.size(),ns.get((ns.size()-1)/2)/1e6,ns.get((int)Math.ceil(ns.size()*.95)-1)/1e6,over,lost));
                }
                report.append("Button frames over 16.7ms / total:");
                String[] actions={"start","reveal","rating","hide"};
                for(int i=0;i<actions.length;i++){
                    int total=0,late=0;
                    for(long[] frame:frames){
                        long at=frame[0]-origin;
                        if(at<details[i]||at>=details[i+1]||frame[1]<=0)continue;
                        total++;
                        if(frame[1]>16_666_667L)late++;
                    }
                    report.append(' ').append(actions[i]).append('=').append(late).append('/').append(total);
                }
                report.append('\n');
            }
            return report.toString();
        }finally{
            if(attached)ui(()->a.getWindow().removeOnFrameMetricsAvailableListener(listener));
            metrics.quitSafely();
            if(a!=null)ui(()->a.finish());
            cleanupFixtureBanks(c);
            SharedPreferences.Editor restore=prefs.edit().putString("selected",oldSelected);
            if(hadGlass)restore.putBoolean("glass",oldGlass);else restore.remove("glass");
            restore.commit();
        }
    }
    private void showTap(long at,String label){
        // Resolve the hit target only after the preceding window has settled.
        until(at);
        touch(at,label,95,false);
    }
    private void checkMode(long at,int expected){
        until(at);
        ui(()->{
            android.content.res.Configuration config=a.getResources().getConfiguration();
            boolean night=(config.uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    ==android.content.res.Configuration.UI_MODE_NIGHT_YES;
            check(a.u.mode==expected&&a.prefs.getInt("theme",99)==expected,"theme selection "+expected);
            check(a.u.dark==(expected==Ui.DARK||expected==Ui.SYSTEM&&night),"resolved palette "+expected);
            check(find(root(),"液态玻璃")!=null&&a.u.glass,"appearance page retained");
        });
    }
    private void checkRatingBar(){
        ui(()->{
            View bar=null;
            for(String label:new String[]{"没记住","有点模糊","记住了"}){
                View v=find(root(),label);
                check(v!=null&&v.getGlobalVisibleRect(new Rect()),"visible rating: "+label);
                while(v!=null&&!(v instanceof RatingBar))v=v.getParent() instanceof View?(View)v.getParent():null;
                check(v!=null&&(bar==null||bar==v),"one shared rating surface");
                bar=v;
            }
        });
    }
    // Deliver only to the isolated activity. Never inject a gesture into another
    // window if the emulator loses focus while capturing a recording.
    private void cardEvent(long down,int action,float x,float y){
        cardEvent(down,action,x,y,null);
    }
    private void cardEvent(long down,int action,float x,float y,Runnable held){
        onMain(()->{
            boolean releasing=action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL;
            if(held!=null&&releasing)held.run();
            MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{a.dispatchTouchEvent(event);}finally{event.recycle();}
            if(held!=null&&!releasing)held.run();
        });
    }
    // Sample immediately after every move and again just before release. The
    // checks run in the dispatch callback so they do not delay a quick flick.
    private Runnable heldCheck;
    private long stroke(long at,String label,int duration,float start,float end,float y,
                        float dy,float via,boolean cancel){
        until(at);
        float width=root().getWidth(),height=root().getHeight();
        long down=SystemClock.uptimeMillis();
        inputs.append(' ').append(label).append('@').append(elapsed());
        cardEvent(down,MotionEvent.ACTION_DOWN,width*start,y*height);
        int steps=Math.max(5,duration/16);
        for(int i=1;i<=steps;i++){
            long tick=down-origin+(long)i*duration/steps;
            if(i<steps&&elapsed()>tick+15)continue;
            until(tick);
            float t=i/(float)steps,f=t,from=start,to=end;
            // A direction change with the same pointer still held down.
            if(via>0){
                if(t<.45f){to=via;f=t/.45f;}
                else{from=via;f=(t-.45f)/.55f;}
            }
            if(duration>100)f=f*f*(3-2*f);
            cardEvent(down,MotionEvent.ACTION_MOVE,width*(from+(to-from)*f),height*(y+t*dy),heldCheck);
        }
        if(duration>100)until(down-origin+duration+35);
        if(label.equals("skip")||label.equals("reverse"))checkCharge(end<start,y);
        long release=elapsed();
        cardEvent(down,cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,width*end,height*(y+dy),heldCheck);
        return release;
    }
    // Read a thin strip in the isolated window immediately before release.
    // This catches a stale "fade = 1" after a previous cancel or commit.
    private void checkCharge(boolean right,float y){
        onMain(()->{
            if(!a.u.glass||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
            View content=a.findViewById(android.R.id.content);
            int[] origin=new int[2];
            content.getLocationInWindow(origin);
            int width=a.u.dp(16);
            Bitmap pixels=Bitmap.createBitmap(width,1,Bitmap.Config.ARGB_8888);
            Canvas strip=new Canvas(pixels);
            strip.translate(right?width-content.getWidth():0,origin[1]-y*root().getHeight());
            content.draw(strip);
            int peak=0;
            for(int x=0;x<width;x++){
                int pixel=pixels.getPixel(x,0);
                peak=Math.max(peak,Color.blue(pixel)-Color.red(pixel));
            }
            pixels.recycle();
            check(peak>65,"no blue charge before release on "+(right?"right":"left")+" edge: "+peak);
        });
    }
    private void checkQueue(List<String> ids,int offset){
        JSONObject draft=a.state.optJSONObject("draft");
        JSONArray pending=draft.optJSONArray("queue"),trail=draft.optJSONArray("trail");
        check(pending.length()==ids.size()&&trail.length()==offset,"queue size or trail");
        for(int i=0;i<ids.size();i++){
            JSONObject entry=pending.optJSONObject(i);
            check(ids.get((i+offset)%ids.size()).equals(entry.optString("id"))
                    &&entry.optInt("grade",-1)<0&&!entry.optBoolean("open")&&!entry.has("pick"),"queue order or grade");
        }
        for(int i=0;i<offset;i++)check(ids.get(i).equals(trail.optJSONObject(i).optString("id")),"trail order");
        check(a.records().length()==0&&a.todayAnswers().length()==0,"unintended score");
    }
    private void checkTurn(long at,List<String> ids,int offset){
        until(at);
        ui(()->{
            String prompt=a.lookup.get(ids.get(offset)).optString("q");
            View card=find(root(),prompt);
            check(card!=null&&card.getGlobalVisibleRect(new Rect()),"settled prompt at "+at);
            ViewParent parent=card.getParent();
            while(parent!=null&&!(parent instanceof QuestionPager.Panel))parent=parent.getParent();
            check(parent instanceof QuestionPager.Panel&&parent.getParent() instanceof QuestionPager,"question panel");
            QuestionPager.Panel panel=(QuestionPager.Panel)parent;
            QuestionPager pager=(QuestionPager)panel.getParent();
            int[] before=new int[2],text=new int[2],now=new int[2];
            panel.scroll.getLocationOnScreen(before);
            card.getLocationOnScreen(text);
            heldCheck=()->{
                check(pager.getChildCount()==1&&pager.getChildAt(0)==panel&&card.isShown(),"neighbor preview or panel replaced at "+at+"ms before "+inputs);
                // The viewport must stay still. A vertical touch may scroll the text inside it.
                panel.scroll.getLocationOnScreen(now);
                check(Arrays.equals(before,now)&&panel.scroll.getTranslationX()==0&&panel.scroll.getAlpha()==1,
                        "card moved or faded before release");
                card.getLocationOnScreen(now);
                check(now[0]==text[0],"prompt shifted horizontally before release");
                checkQueue(ids,offset);
            };
            heldCheck.run();
        });
    }
    /** Optional test and recording, run with -e swipeDemo true on a portrait emulator. */
    private String swipeDemo(long started){
        List<String> ids=Arrays.asList("t14","t15","p27a");
        ui(()->a.start(ids,"专项练习"));
        origin=SystemClock.uptimeMillis();
        android.util.Log.i("ZhifanSwipe","ready uptimeMs="+origin);
        checkTurn(850,ids,0);
        stroke(1050,"short",345,.60f,.49f,.45f,0,0,false);
        checkTurn(1780,ids,0);
        stroke(1900,"skip",540,.79f,.16f,.45f,0,0,false);
        checkTurn(2840,ids,1);
        stroke(2980,"reverse",680,.52f,.88f,.45f,0,.17f,false);
        checkTurn(4060,ids,0);
        stroke(4170,"first",295,.30f,.65f,.45f,0,0,false);
        checkTurn(4870,ids,0);
        stroke(4970,"flick",70,.62f,.44f,.45f,0,0,false);
        checkTurn(5450,ids,1);
        stroke(5540,"vertical",310,.63f,.57f,.58f,-.28f,0,false);
        checkTurn(6240,ids,1);
        stroke(6350,"cancel",395,.74f,.28f,.45f,0,0,true);
        checkTurn(7150,ids,1);
        stroke(7280,"choice",540,.79f,.16f,.45f,0,0,false);
        checkTurn(8230,ids,2);
        // Start on a live answer row and verify that dragging cancels its click.
        float optionY=center("B").y/(float)root().getHeight();
        stroke(8390,"over-option",500,.20f,.82f,optionY,0,0,false);
        checkTurn(9300,ids,1);
        stroke(9630,"restore",550,.17f,.79f,.45f,0,0,false);
        checkTurn(10600,ids,0);
        localGesture(10680,"查看答案","查看答案",75,0);
        until(11350);
        checkRatingBar();
        ui(()->{
            JSONObject entry=a.state.optJSONObject("draft").optJSONArray("queue").optJSONObject(0);
            check("t14".equals(entry.optString("id"))&&entry.optBoolean("open")
                    &&find(root(),"遮住答案")!=null,"restored question accepts reveal");
            check(a.records().length()==0&&a.todayAnswers().length()==0,"revealing must not grade");
        });
        return "Native swipe passed: "+count+" checks; launchToReadyMs="+(origin-started)
                +" originUptimeMs="+origin+" elapsedMs="+elapsed()+"\nGesture offsets ms:"+inputs+"\n";
    }
    private int screenMidY(View view){
        int[] point=new int[2];view.getLocationOnScreen(point);
        return point[1]+view.getHeight()/2;
    }
    // Scroll real question rows under the dock, stopping with a long line of
    // type beneath the lens. Measure again after the in-place theme change.
    private void scrollBeneathGlass(long at,String id){
        until(at);
        int[] range=new int[2];
        ScrollView[] list=new ScrollView[1];
        ui(()->{
            View row=find(root(),a.lookup.get(id).optString("stem"));
            check(row!=null&&row.isShown()&&row.getHeight()>0,"expanded term "+id);
            ViewParent p=row.getParent();
            while(p!=null&&!(p instanceof ScrollView))p=p.getParent();
            check(p instanceof ScrollView,"term list");
            list[0]=(ScrollView)p;
            range[0]=list[0].getScrollY();
            range[1]=screenMidY(row)-screenMidY(dock(root()));
            check(range[1]>a.u.dp(60),"enough scroll room "+id);
        });
        inputs.append(" scroll-").append(id).append('@').append(elapsed());
        for(int i=1;i<=120;i++){
            long tick=at+16L*i;
            if(i<120&&elapsed()>tick+15)continue;
            until(tick);
            float t=i/120f;
            int y=range[0]+Math.round(range[1]*t*t*(3-2*t));
            runOnMainSync(()->list[0].scrollTo(0,y));
        }
        ui(()->check(Math.abs(a.getOffset()-range[0]-range[1])<=1,"text beneath dock "+id));
    }
    private void dragGlassHome(long at){
        until(at);
        Point start=center("练习"),other=center("我的");
        int y=a.getOffset();
        long down=SystemClock.uptimeMillis();
        inputs.append(" lens@").append(elapsed());
        cardEvent(down,MotionEvent.ACTION_DOWN,start.x,start.y);
        // Lift, ease to the centre, hold the glass still and slide back.
        for(int i=1;i<=84;i++){
            long tick=down-origin+16L*i;
            if(i<84&&elapsed()>tick+15)continue;
            until(tick);
            float t=Math.max(0,Math.min(1,Math.min((i-6)/31f,(80-i)/31f)));
            float x=start.x+(other.x-start.x)*.5f*t*t*(3-2*t);
            cardEvent(down,MotionEvent.ACTION_MOVE,x,start.y);
        }
        cardEvent(down,MotionEvent.ACTION_UP,start.x,start.y);
        until(at+1690);
        ui(()->{
            check(dock(root()).getChildAt(0).isSelected(),"returned to practice");
            check(y==a.getOffset(),"dock drag retained scroll");
        });
    }
    private void showTermList(JSONObject profile){
        ui(()->{
            a.replan(profile);
            JSONArray items=new JSONArray();
            for(int i=1;i<=16;i++){
                String id=String.format(Locale.ROOT,"t%02d",i);
                JSONObject item=new JSONObject();
                MainActivity.set(item,"id",id);MainActivity.set(item,"section","terms");
                MainActivity.set(item,"sec",Planner.cost(a.lookup.get(id)));
                MainActivity.set(item,"why","阶段必练");
                items.put(item);
            }
            MainActivity.set(a.plan(),"items",items);a.home(0);
        });
    }
    /** Isolated glass recording (-e glassDemo true). No device theme changes. */
    private String glassDemo(long started,JSONObject profile){
        showTermList(profile);
        origin=SystemClock.uptimeMillis();
        android.util.Log.i("ZhifanGlass","ready uptimeMs="+origin);
        until(620);
        Point title=center("名词解释");
        long down=SystemClock.uptimeMillis();
        cardEvent(down,MotionEvent.ACTION_DOWN,title.x,title.y);
        until(down-origin+90);cardEvent(down,MotionEvent.ACTION_UP,title.x,title.y);
        scrollBeneathGlass(1400,"t06");
        dragGlassHome(3870);
        until(5850);
        ui(()->a.appearance(Ui.DARK,true));
        inputs.append(" dark@").append(elapsed());
        scrollBeneathGlass(6450,"t10");
        dragGlassHome(8950);
        until(11500);
        ui(()->{
            check(a.u.dark&&a.u.glass,"dark glass");
            check(!a.state.has("dailyDraft")&&a.records().length()==0&&a.todayAnswers().length()==0,
                    "glass pass must not answer questions");
        });
        return "Native glass passed: "+count+" checks; launchToReadyMs="+(origin-started)
                +" originUptimeMs="+origin+" elapsedMs="+elapsed()+"\nGesture offsets ms:"+inputs+"\n";
    }
    private void checkDock(long at,int mode,int selected){
        until(at);
        ui(()->{
            Motion.Dock bar=dock(root());
            check(bar!=null&&bar.isShown()&&bar.getGlobalVisibleRect(new Rect()),"visible dock");
            check(a.u.dark==(mode==Ui.DARK)&&a.u.mode==mode&&a.u.glass,"dock appearance");
            for(int i=0;i<2;i++){
                View hit=bar.getChildAt(i);
                check(hit.isSelected()==(i==selected),"dock selection "+i+" at "+at);
                View label=find(hit,i==0?"练习":"我的");
                check(label!=null&&label.isShown()&&label.getGlobalVisibleRect(new Rect()),"visible tab "+i);
            }
            View page=find(root(),selected==0?"开始复习":"我的题库");
            check(page!=null&&page.isShown()&&page.getGlobalVisibleRect(new Rect()),"visible page at "+at);
        });
    }
    // Use the measured control centre and deliver only to this test Activity.
    private void localGesture(long at,String from,String to,int hold,int travel){
        until(at);
        Point p=center(from),q=travel==0?p:center(to);
        int[] window=new int[2];
        ui(()->root().getLocationOnScreen(window));
        long down=SystemClock.uptimeMillis();
        inputs.append(' ').append(travel==0?"tap-":"drag-").append(to).append('@').append(elapsed());
        cardEvent(down,MotionEvent.ACTION_DOWN,p.x-window[0],p.y-window[1]);
        int steps=(travel+15)/16;
        for(int i=1;i<=steps;i++){
            long tick=at+hold+(long)i*travel/steps;
            if(i<steps&&elapsed()>tick+15)continue;
            until(tick);
            float t=i/(float)steps,f=t*t*(3-2*t);
            cardEvent(down,MotionEvent.ACTION_MOVE,
                    p.x+(q.x-p.x)*f-window[0],p.y+(q.y-p.y)*f-window[1]);
        }
        until(at+hold+travel+(travel>0?35:0));
        cardEvent(down,MotionEvent.ACTION_UP,q.x-window[0],q.y-window[1]);
    }
    // Preview the unselected side without changing pages. Try cancelling,
    // retracting back to the first tab and finally releasing on the second.
    private void otherTabHold(int end) {
        Point a0=center("练习"),b=center("我的");
        int[] window=new int[2];
        ui(()->root().getLocationOnScreen(window));
        long down=SystemClock.uptimeMillis();
        cardEvent(down,MotionEvent.ACTION_DOWN,b.x-window[0],b.y-window[1]);
        SystemClock.sleep(400);
        ui(()->{
            Motion.Dock bar=dock(root());
            check(bar.selected==0&&bar.getChildAt(0).isSelected(),"holding must not select");
            if(bar.animated())check(bar.held&&bar.pos>.94f&&bar.lift()>.75f,"press opens over target");
        });
        if(end==1)cardEvent(down,MotionEvent.ACTION_MOVE,a0.x-window[0],a0.y-window[1]);
        cardEvent(down,end==0?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,
                  (end==1?a0.x:b.x)-window[0],b.y-window[1]);
        SystemClock.sleep(540);
        checkDock(0,Ui.DARK,end==2?1:0);
        ui(()->{
            Motion.Dock bar=dock(root());
            check(!bar.held&&!bar.dragging&&!bar.scheduled&&Math.abs(bar.pos-bar.selected)<.001f,
                   "settled after press "+end);
        });
    }
    private void checkTabReversal(JSONObject profile){
        showTermList(profile);
        tap("名词解释");
        SystemClock.sleep(280);
        int[] offset=new int[1];
        ui(()->{
            Motion.Content content=dock(root()).behind;
            for(int i=0;i<content.getChildCount();i++){
                View page=content.getChildAt(i);
                if(page.isShown())page.scrollTo(0,a.u.dp(60));
            }
            offset[0]=a.getOffset();
            check(offset[0]>0,"expanded practice page should scroll");
        });
        localGesture(elapsed(),"我的","我的",45,0);
        SystemClock.sleep(35);
        onMain(()->check(dock(root()).selected==1,"first tab change accepted"));
        localGesture(elapsed(),"练习","练习",40,0);
        checkDock(elapsed()+510,Ui.DARK,0);
        ui(()->{
            Motion.Content content=dock(root()).behind;
            int visible=0;
            for(int i=0;i<content.getChildCount();i++){
                View page=content.getChildAt(i);
                if(page.isShown()){
                    visible++;
                    check(page.getAlpha()==1&&page.getTranslationX()==0,"tab still moving or faded");
                    check(page.getScrollY()==offset[0]&&a.getOffset()==offset[0],"practice scroll lost");
                }
            }
            check(visible==1&&find(content,"我的题库")==null,"only practice visible after reversal");
        });
    }
    /** A matched light/dark recording of the dock (-e dockDemo true). */
    private String dockDemo(long started,JSONObject profile){
        ui(()->a.replan(profile));
        origin=SystemClock.uptimeMillis();
        android.util.Log.i("ZhifanDock","ready uptimeMs="+origin);
        for(int i=0;i<2;i++){
            long base=i*5750L;
            int mode=i==0?Ui.LIGHT:Ui.DARK;
            until(base);
            ui(()->a.appearance(mode,true));
            inputs.append(mode==Ui.LIGHT?" light@":" dark@").append(elapsed());
            checkDock(base+440,mode,0);
            localGesture(base+800,"我的","我的",95,0);
            checkDock(base+1350,mode,1);
            localGesture(base+1640,"练习","练习",95,0);
            checkDock(base+2200,mode,0);
            localGesture(base+2490,"练习","我的",280,1270);
            checkDock(base+4520,mode,1);
            localGesture(base+4750,"我的","练习",30,155);
            checkDock(base+5400,mode,0);
        }
        until(11500);
        for(int i=0;i<3;i++)otherTabHold(i);
        checkTabReversal(profile);
        ui(()->check(!a.state.has("dailyDraft")&&a.records().length()==0&&a.todayAnswers().length()==0,
                "dock pass must not begin or score a session"));
        return "Native dock passed: "+count+" checks; launchToReadyMs="+(origin-started)
                +" originUptimeMs="+origin+" elapsedMs="+elapsed()+"\nGesture offsets ms:"+inputs+"\n";
    }
    // p27a has been skipped once. Starting a fresh round instead of restoring
    // this draft would incorrectly open p27a rather than the 6-QA-105 question.
    private void prepareThumbRound(JSONObject profile)throws JSONException{
        List<String> ids=Arrays.asList("p27a","p27b","t15","t14","g026");
        JSONArray items=new JSONArray(),queue=new JSONArray();
        for(int i=0;i<ids.size();i++){
            JSONObject q=a.lookup.get(ids.get(i));
            items.put(new JSONObject().put("id",ids.get(i)).put("section",Planner.kind(q))
                    .put("sec",Planner.cost(q)).put("why","阶段必练"));
            queue.put(new JSONObject().put("id",ids.get((i+1)%ids.size())));
        }
        JSONObject draft=new JSONObject().put("course",a.courseId()).put("title","今日复习")
                .put("ids",new JSONArray(ids)).put("queue",queue)
                .put("trail",new JSONArray().put(new JSONObject().put("id","p27a")))
                .put("index",0).put("total",ids.size()).put("complete",false);
        ui(()->{
            a.replan(profile);
            MainActivity.set(a.plan(),"items",items);
            MainActivity.set(a.state,"dailyDraft",draft);
            a.save();a.home(0);
        });
    }
    private void clearOfStar(Rect star,View control,String label){
        Rect bounds=new Rect();
        if(control!=null&&control.getGlobalVisibleRect(bounds))
            check(!Rect.intersects(star,bounds),"favorite overlaps "+label+" "+star+" vs "+bounds);
    }
    private void checkThumb(long at,String id,boolean saved,boolean answered){
        until(at);
        ui(()->{
            JSONObject turn=a.state.optJSONObject("dailyDraft").optJSONArray("queue").optJSONObject(0);
            JSONObject q=a.lookup.get(id);
            check(id.equals(turn.optString("id"))&&find(root(),q.optString("q"))!=null,"current question "+id);
            check(a.saved(id)==saved,"saved state "+id+" at "+at);
            int scores=answered?1:0;
            check(a.records().length()==scores&&a.todayAnswers().length()==scores
                    &&(!answered||a.todayAnswers().optInt("p27b")==2),"unexpected answer at "+at);
            if(!answered||!"p27b".equals(id))check(!turn.has("grade")&&!turn.has("pick"),"unintended choice");
            if(!answered)check(!turn.optBoolean("open")&&find(root(),"下一题")==null,"choice opened before answer");
            View button=find(root(),saved?"取消收藏":"收藏本题");
            Rect star=new Rect();
            check(button instanceof android.widget.FrameLayout&&button.isClickable()&&button.isEnabled()
                    &&button.getGlobalVisibleRect(star),"visible independent favorite");
            check(star.width()>=a.u.dp(48)&&star.height()>=a.u.dp(48),"favorite below 48dp "+star);
            check(star.centerX()>=root().getWidth()*.70f&&star.centerY()>=root().getHeight()*.67f,
                    "favorite outside lower right "+star);
            Motion.Dock bar=dock(root());
            check(bar!=null&&bar.isShown()&&bar.selected==0,"practice dock visible");
            clearOfStar(star,bar,"navigation");
            for(String label:new String[]{"A","B","C","D","下一题","查看答案","遮住答案","没记住"}){
                View v=find(root(),label);
                if(v==null)continue;
                // Option badges sit at the left of a full-width tappable row.
                if(label.length()==1&&v.getParent() instanceof View)v=(View)v.getParent();
                if("没记住".equals(label))
                    while(!(v instanceof RatingBar)&&v.getParent() instanceof View)v=(View)v.getParent();
                clearOfStar(star,v,label);
            }
            String answer=q.optString("why",q.optString("a"));
            if(!answer.isEmpty())clearOfStar(star,find(root(),answer),"answer text");
        });
    }
    private void thumbTap(long at,String label){
        localGesture(at,label,label,115,0);
    }
    // Use host coordinates: the simulated window may extend beyond the device.
    private Rect withinHost(ViewGroup host,View v){
        // offsetDescendantRectToMyCoords expects *content* coordinates.
        // Centered single-line TextViews can have a large internal scrollX.
        Rect r=new Rect(0,0,v.getWidth(),v.getHeight());
        r.offset(v.getScrollX(),v.getScrollY());
        host.offsetDescendantRectToMyCoords(v,r);
        return r;
    }
    private void layoutHost(ViewGroup host,int left,int top,int w,int h){
        host.forceLayout();
        host.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        host.layout(left,top,left+w,top+h);
    }
    private void checkThumbLayouts(){
        // Complete all four layouts and restore the live host in one UI turn
        // before another frame is drawn. Leave display metrics untouched.
        ui(()->{
            Motion.Dock bar=dock(root());
            ViewGroup host=(ViewGroup)bar.getParent();
            View star=find(host,"取消收藏"),ratings=find(host,"没记住");
            while(ratings!=null&&!(ratings instanceof RatingBar))
                ratings=ratings.getParent() instanceof View?(View)ratings.getParent():null;
            check(star!=null&&ratings!=null,"active favorite and rating bar");
            int x=host.getLeft(),y=host.getTop(),width=host.getWidth(),height=host.getHeight();
            try{
                for(int[] size:new int[][]{{320,620},{360,720},{390,790},{680,360}}){
                    int w=a.u.dp(size[0]),h=a.u.dp(size[1]);
                    String at=" at "+size[0]+"x"+size[1]+"dp";
                    layoutHost(host,x,y,w,h);
                    Rect window=new Rect(0,0,w,h),button=withinHost(host,star),answer=withinHost(host,ratings);
                    check(star.isShown()&&button.width()==a.u.dp(54)&&button.height()==a.u.dp(54)
                            &&window.contains(button)&&button.centerX()>.7f*w&&button.centerY()>.67f*h,
                            "54dp favorite in lower right"+at+" "+button);
                    check(ratings.isShown()&&window.contains(answer)&&!Rect.intersects(answer,button),
                            "answer bar clear of favorite"+at+" "+answer+" "+button);
                    if(w>h){
                        check(bar.getVisibility()!=View.VISIBLE,"hidden landscape dock"+at);
                        continue;
                    }
                    Rect navigation=withinHost(host,bar);
                    check(bar.isShown()&&window.contains(navigation)&&button.left-navigation.right>=a.u.dp(10),
                            "dock gap below 10dp"+at+" "+navigation+" "+button);
                    for(int i=0;i<2;i++){
                        TextView label=bar.labels[i];
                        String name=i==0?"练习":"我的";
                        int space=label.getWidth()-label.getCompoundPaddingLeft()-label.getCompoundPaddingRight();
                        check(label.isShown()&&name.contentEquals(label.getText())&&label.getLineCount()==1
                                &&label.getLayout().getEllipsisCount(0)==0&&label.getPaint().measureText(name)<=space+1
                                &&withinHost(host,bar.getChildAt(i)).contains(withinHost(host,label)),
                                "clipped dock label "+name+at+" button="+withinHost(host,bar.getChildAt(i))
                                        +" label="+withinHost(host,label)+" available="+space+" width="+label.getPaint().measureText(name)
                                        +" lines="+label.getLineCount()+" scroll="+label.getScrollX()+" shown="+label.isShown());
                    }
                }
            }finally{
                layoutHost(host,x,y,width,height);
            }
        });
    }
    /** Isolated daily round and thumb-reach checks (-e thumbDemo true). */
    private String thumbDemo(long started,JSONObject profile)throws JSONException{
        prepareThumbRound(profile);
        origin=SystemClock.uptimeMillis();
        android.util.Log.i("ZhifanThumb","ready uptimeMs="+origin);
        expect(650,"继续复习");
        JSONObject quiz=a.lookup.get("p27b");
        check(!a.u.dark&&quiz.optString("q").contains("6-QA-105"),"light 6-QA-105 fixture");
        thumbTap(1200,"继续复习");
        checkThumb(2100,"p27b",false,false);
        thumbTap(2900,"收藏本题");
        checkThumb(3540,"p27b",true,false);
        thumbTap(4050,"我的");
        expect(4650,"我的收藏");
        ui(()->{
            View row=(View)find(root(),"我的收藏").getParent();
            check(find(row,"1 题")!=null&&a.saved("p27b"),"one favorite shown on profile");
            check(find(root(),"取消收藏")==null&&find(root(),"收藏本题")==null,"no star on profile");
        });
        thumbTap(5400,"练习");
        checkThumb(6000,"p27b",true,false);
        thumbTap(6450,"取消收藏");
        checkThumb(7100,"p27b",false,false);
        thumbTap(7520,"收藏本题");
        checkThumb(8130,"p27b",true,false);
        String correct=String.valueOf((char)('A'+quiz.optInt("answer")));
        ui(()->{
            View row=(View)find(root(),correct).getParent();
            row.requestRectangleOnScreen(new Rect(0,0,row.getWidth(),row.getHeight()),false);
        });
        checkThumb(8500,"p27b",true,false);
        thumbTap(8650,correct);
        expect(9370,"下一题");
        checkThumb(9600,"p27b",true,true);
        thumbTap(10450,"下一题");
        checkThumb(11100,"t15",false,true);
        until(11850);
        ui(()->a.appearance(Ui.DARK,true));
        inputs.append(" dark@").append(elapsed());
        checkThumb(12380,"t15",false,true);
        thumbTap(12760,"收藏本题");
        checkThumb(13400,"t15",true,true);
        thumbTap(13960,"查看答案");
        expect(14600,"遮住答案");
        checkRatingBar();
        checkThumb(15400,"t15",true,true);
        ui(()->check(a.u.dark&&a.saved("p27b")&&find(root(),a.lookup.get("t15").optString("a"))!=null,
                "dark term answer and retained choice favorite"));
        checkThumbLayouts();
        return "Native thumb passed: "+count+" checks; launchToReadyMs="+(origin-started)
                +" originUptimeMs="+origin+" elapsedMs="+elapsed()+"\nGesture offsets ms:"+inputs+"\n";
    }
    /** Optional recordings. Test preferences and progress are restored in finally. */
    private void checkClose(View window){
        View close=find(window,"关闭");
        Rect area=new Rect(),target=new Rect();
        check(window.getGlobalVisibleRect(area)&&close!=null&&close.getGlobalVisibleRect(target),"image close is visible");
        check(target.width()>=a.u.dp(48)&&target.height()>=a.u.dp(48)
                &&target.centerX()>area.left+.72f*area.width()&&target.centerY()>area.top+.7f*area.height(),
                "image close too high or small "+target);
    }

    private TextView spanText(View v){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(v instanceof TextView){
            CharSequence text=((TextView)v).getText();
            if(text instanceof android.text.Spanned && ((android.text.Spanned)text)
                    .getSpans(0,text.length(),android.text.style.ClickableSpan.class).length==3)return (TextView)v;
        }
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                TextView answer=spanText(g.getChildAt(i));
                if(answer!=null)return answer;
            }
        }
        return null;
    }
    private void clickGap(long at,int slot){
        until(at);
        int[] location=new int[2];
        ui(()->{
            TextView v=spanText(root());
            check(v!=null,"expected a 3-gap cloze, slot "+slot);
            android.text.Spanned text=(android.text.Spanned)v.getText();
            android.text.style.ClickableSpan[] spans=text.getSpans(0,text.length(),android.text.style.ClickableSpan.class);
            Arrays.sort(spans,Comparator.comparingInt(text::getSpanStart));
            int start=text.getSpanStart(spans[slot]),end=text.getSpanEnd(spans[slot]);
            android.text.Layout layout=v.getLayout();
            int line=layout.getLineForOffset(start);
            float left=layout.getPrimaryHorizontal(start);
            float right=layout.getLineForOffset(end)==line?layout.getPrimaryHorizontal(end):layout.getLineRight(line);
            v.getLocationOnScreen(location);
            location[0]+=v.getTotalPaddingLeft()-v.getScrollX()+Math.round((left+right)*.5f);
            location[1]+=v.getTotalPaddingTop()-v.getScrollY()+(layout.getLineTop(line)+layout.getLineBottom(line))/2;
        });
        long down=SystemClock.uptimeMillis();
        pointer(down,MotionEvent.ACTION_DOWN,location[0],location[1]);
        SystemClock.sleep(70);
        pointer(down,MotionEvent.ACTION_UP,location[0],location[1]);
        inputs.append(" gap").append(slot+1).append('@').append(elapsed());
    }
    private String polishDemo(JSONObject profile)throws Exception{
        JSONObject q=a.lookup.get("g026");
        JSONArray items=new JSONArray().put(new JSONObject().put("id","g026")
                .put("section",Planner.kind(q)).put("sec",Planner.cost(q)).put("why","阶段必练"));
        ui(()->{
            a.replan(profile);
            MainActivity.set(a.plan(),"items",items);
            a.home(0);
        });
        origin=SystemClock.uptimeMillis();
        touch(700,"开始复习",740,false);
        expect(2050,"核对全部");
        touch(2320,"核对全部",680,true);
        expect(3230,"核对全部");
        clickGap(3650,0);
        expect(4130,"全部遮住");
        clickGap(4570,1);
        expect(5010,"核对全部");
        clickGap(5450,2);
        expect(5950,"记住了");
        check(find(root(),"核对全部")==null&&a.records().length()==0,"auto-check does not score");
        clickGap(6510,1);
        expect(7050,"核对全部");
        ui(()->{
            TextView blanks=spanText(root());
            String text=blanks.getText().toString();
            check(text.contains("起动型")&&text.contains("105 A·h")&&!text.contains("干式荷电"),"rehide one answer");
        });
        clickGap(7530,1);
        expect(8000,"记住了");
        if(Build.VERSION.SDK_INT>=29){
            touch(8370,"查看参考原图",95,false);
            until(9200);
            ui(()->{
                for(View w:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                    if(w==root()||!w.isShown()||find(w,"关闭")==null)continue;
                    checkClose(w);
                    check(find(w,"下一张")!=null,"multi-image navigation");
                    return;
                }
                throw new AssertionError("gallery missing");
            });
            dialogTap("下一张");until(10250);dialogTap("关闭");
        }
        until(10800);
        ui(()->a.appearance(Ui.DARK,true));
        expect(11250,"全部遮住");
        touch(11400,"全部遮住",80,false);
        expect(11850,"核对全部");
        clickGap(12320,1);
        touch(13100,"核对全部",540,false);
        expect(14100,"记住了");
        check(a.todayAnswers().length()==0,"no record until explicit grade");
        touch(14450,"记住了",90,false);
        expect(15150,"本轮完成");until(16250);
        check(a.records().length()==1&&a.records().optJSONObject("g026").optInt("rating")==2,"single score");
        return "Native polish passed: "+count+" checks; elapsedMs="+elapsed()+" "+inputs;
    }

    private void pressSheet(long at,String name){
        until(at);
        Point p=new Point();
        ui(()->{
            for(View w:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                if(w==root()||!w.isShown())continue;
                View v=find(w,name);
                if(v==null)continue;
                int[] xy=new int[2];v.getLocationOnScreen(xy);
                p.set(xy[0]+v.getWidth()/2,xy[1]+v.getHeight()/2);
                check(v.getGlobalVisibleRect(new Rect()),"sheet entry not visible "+name);
                return;
            }
            throw new AssertionError("missing sheet entry "+name);
        });
        long down=SystemClock.uptimeMillis();
        pointer(down,MotionEvent.ACTION_DOWN,p.x,p.y);
        SystemClock.sleep(75);
        pointer(down,MotionEvent.ACTION_UP,p.x,p.y);
    }
    private String menuDemo(JSONObject profile)throws Exception{
        check(Build.VERSION.SDK_INT>=29,"menu demo requires WindowInspector");
        ui(()->{
            a.replan(profile);
            for(int i=0;i<=17;i++){
                if(i%8==6)continue;
                String date=java.time.LocalDate.now().minusDays(i).toString();
                JSONObject day=new JSONObject();
                MainActivity.set(day,"g026",i%3==1?1:2);
                MainActivity.set(day,"t15",2);
                MainActivity.set(a.state.optJSONObject("days"),date,day);
                if(i%3!=1){
                    JSONObject done=new JSONObject();
                    MainActivity.set(done,"total",2);
                    MainActivity.set(a.state.optJSONObject("completedDays"),date,done);
                }
            }
            a.home(0);
        });
        origin=SystemClock.uptimeMillis();
        localGesture(670,"我的","我的",95,0);expect(1290,"学习计划");
        touch(1520,"学习计划",90,false);expect(2150,"每天复习");
        touch(2350,"学习目标",85,false);
        pressSheet(3500,"长期记忆");expect(3920,"长期记忆");
        touch(4200,"每天复习",80,false);
        pressSheet(5100,"30 分钟");pressSheet(5700,"完成");expect(6200,"30 分钟");
        touch(6350,"练习题型",90,false);
        pressSheet(7170,"名词解释");pressSheet(7780,"完成");expect(8200,"已选 1 项");
        touch(8400,"考试日期",85,false);
        pressSheet(9660,"今天");pressSheet(10420,"取消");
        until(10740);tap("返回");expect(11450,"练习回顾");
        touch(11650,"练习回顾",85,false);expect(12300,"手动选择日期");
        until(13450);ui(()->a.appearance(Ui.DARK,true));
        expect(14250,"手动选择日期");
        touch(14800,"手动选择日期",100,false);
        pressSheet(15950,"取消");until(16500);
        check("exam".equals(a.profile().optString("goal"))&&a.profile().optInt("minutes")==15,
                "leaving unsaved settings must preserve profile");
        check(a.records().length()==0,"review stays read only");
        return "Native menu passed: "+count+" checks; elapsedMs="+elapsed()+" "+inputs;
    }

    /** Exercise the actual selector, a correct choice, and the last self-rated answer. */
    private String rewardDemo() {
        ui(()->{
            a.home(1);
            a.openAppearanceAndFeedback();
        });
        origin=SystemClock.uptimeMillis();
        expect(650,"答对反馈");
        ui(()->check(find(root(),"辉光").isSelected(),"legacy glow on by default"));
        touch(950,"礼花",80,false);
        until(1220);onMain(()->check(a.feedback.getCallback()!=null,"paper preview"));
        touch(2360,"关闭",80,false);
        until(2680);ui(()->check(a.feedback.getCallback()==null,"preview stopped"));
        touch(2990,"辉光",85,false);
        until(3210);onMain(()->check(a.feedback.choice()==AnswerFeedback.Style.GLOW&&a.feedback.getCallback()!=null,"glow preview"));
        until(4170);ui(()->{
            check(a.records().length()==0&&a.todayAnswers().length()==0,"preview is read-only");
            a.start(java.util.Arrays.asList("p27b","t15"),"专项练习");
        });
        String correct=String.valueOf((char)('A'+a.lookup.get("p27b").optInt("answer")));
        expect(4900,correct);
        touch(5530,correct,80,false);
        until(5760);onMain(()->check(a.feedback.getCallback()!=null,"glow launched on choice"));
        expect(6060,"下一题");
        ui(()->check(a.todayAnswers().optInt("p27b")==2,"correct grade on choice"));
        touch(6980,"下一题",80,false);
        expect(7720,"查看答案");
        localGesture(8030,"我的","我的",90,0);expect(8750,"设置");
        until(8900);tap("设置");expect(9250,"外观与反馈");
        tap("外观与反馈");expect(9610,"答对反馈");
        until(9790);ui(()->a.appearance(Ui.DARK,true));
        expect(10200,"礼花");
        ui(()->check(find(root(),"辉光").isSelected(),"selection survives rebuild"));
        touch(10520,"礼花",90,false);
        until(12100);tap("返回");expect(12400,"外观与反馈");
        tap("返回");expect(12700,"我的题库");
        localGesture(12900,"练习","练习",90,0);expect(13500,"查看答案");
        touch(13720,"查看答案",90,false);expect(14400,"记住了");
        touch(14900,"记住了",90,false);until(15200);
        onMain(()->check(a.feedback.choice()==AnswerFeedback.Style.CONFETTI&&a.feedback.getCallback()!=null,
                "parked practice uses new choice on final self-rating"));
        expect(15700,"本轮完成");until(16700);
        ui(()->check(a.feedback.getCallback()==null&&a.records().length()==2&&a.todayAnswers().optInt("t15")==2,
                "removed overlay and two real grades"));
        return "Native reward passed: "+count+" checks; elapsedMs="+elapsed()+" "+inputs;
    }

    // Measure the actual footer. Both strokes stay inside it, with the second
    // traversing the same path in reverse before an explicit cancellation.
    private void dragReveal(long at,boolean cancel){
        dragReveal(at,cancel,cancel,180,42,1050);
    }
    private void dragReveal(long at,boolean cancel,boolean reverse,int hold,int steps,int duration){
        Rect bounds=new Rect();
        onMain(()->{
            View v=find(root(),"查看答案");
            check(v!=null&&v.getGlobalVisibleRect(bounds),"visible reveal button");
        });
        float cx=bounds.exactCenterX(),cy=bounds.exactCenterY(),w=bounds.width(),h=bounds.height();
        float start=cx-.184f*w,end=cx+.213f*w;
        until(at);
        long down=SystemClock.uptimeMillis();
        inputs.append(" pull@").append(elapsed());
        cardEvent(down,MotionEvent.ACTION_DOWN,reverse?end:start,cy);
        for(int i=1;i<=steps;i++){
            long tick=at+hold+17*i;
            if(i<steps&&elapsed()>tick+15)continue;
            until(tick);
            float t=reverse?1-i/(float)steps:i/(float)steps;
            cardEvent(down,MotionEvent.ACTION_MOVE,start+(end-start)*t,cy+.115f*h*(float)Math.sin(2*Math.PI*t));
        }
        until(at+duration);
        inputs.append(cancel?" cancel@":" release@").append(elapsed());
        cardEvent(down,cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,reverse?start:end,cy);
    }

    /** Same contact and path on every take, including the final reveal (-e lightDemo true). */
    private String lightDemo(long started){
        check(a.u.glass&&!a.u.dark&&android.animation.ValueAnimator.areAnimatorsEnabled(),"light demo needs animations");
        ui(()->a.start(Arrays.asList("t01","t02"),"按钮反馈"));
        origin=SystemClock.uptimeMillis();
        android.util.Log.i("ZhifanLight","ready uptimeMs="+origin);
        for(int theme=0;theme<2;theme++){
            if(theme==1){
                localGesture(5600,"遮住答案","遮住答案",60,0);
                expect(6000,"查看答案");
                inputs.append(" dark@").append(elapsed());
                ui(()->{a.appearance(Ui.DARK,true);check(a.u.dark&&a.u.glass,"dark glass");});
            }
            long first=theme==0?600:6400;
            for(int i=0;i<4;i++){
                long at=first+1200*i;
                expect(at-100,"查看答案");
                dragReveal(at,i<3,false,360,20,800);
            }
            expect(first+4900,"有点模糊");
            ui(()->check(a.records().length()==0&&a.todayAnswers().length()==0,"light demo must not grade"));
        }
        until(11400);
        return "Native light passed: "+count+" checks; launchToReadyMs="+(origin-started)
                +" originUptimeMs="+origin+" elapsedMs="+elapsed()+"\nGesture offsets ms:"+inputs+"\n";
    }

    /** Isolated recording (-e lensDemo true). All gestures stay in the test window. */
    private String lensDemo(long started,JSONObject profile)throws Exception{
        check(a.u.glass&&!a.u.dark&&android.animation.ValueAnimator.areAnimatorsEnabled(),"lens demo needs animations");
        JSONArray items=new JSONArray();
        for(String id:new String[]{"t01","t02","p27b","t15"}){
            JSONObject q=a.lookup.get(id);
            items.put(new JSONObject().put("id",id).put("section",Planner.kind(q)).put("sec",Planner.cost(q)));
        }
        ui(()->{a.replan(profile);MainActivity.set(a.plan(),"items",items);a.home(0);});
        SystemClock.sleep(630);
        origin=SystemClock.uptimeMillis();
        android.util.Log.i("ZhifanLens","ready uptimeMs="+origin);
        expect(450,"开始复习");
        localGesture(1400,"开始复习","开始复习",340,0);
        expect(2420,"查看答案");dragReveal(2730,false);
        expect(4350,"有点模糊");localGesture(4660,"有点模糊","有点模糊",165,0);
        expect(5260,"查看答案");localGesture(5640,"查看答案","查看答案",65,0);
        expect(6150,"记住了");localGesture(6520,"记住了","记住了",100,0);
        String answer=String.valueOf((char)('A'+a.lookup.get("p27b").optInt("answer")));
        expect(7300,answer);localGesture(7680,answer,answer,90,0);
        expect(8340,"下一题");localGesture(8870,"下一题","下一题",200,0);
        expect(9450,"查看答案");
        until(9870);inputs.append(" dark@").append(elapsed());ui(()->a.appearance(Ui.DARK,true));
        expect(10400,"查看答案");dragReveal(10700,true);
        expect(12200,"查看答案");localGesture(12550,"查看答案","查看答案",220,0);
        expect(13300,"有点模糊");
        ui(()->{
            JSONObject scores=a.todayAnswers();
            check(a.u.dark&&a.u.glass,"dark glass");
            check(scores.length()==3&&scores.optInt("t01")==1&&scores.optInt("t02")==2
                    &&scores.optInt("p27b")==2&&!scores.has("t15"),"reveal and cancel cannot grade");
        });
        until(14100);
        return "Native lens passed: "+count+" checks; launchToReadyMs="+(origin-started)
                +" originUptimeMs="+origin+" elapsedMs="+elapsed()+"\nGesture offsets ms:"+inputs+"\n";
    }

    private Bitmap buttonFace(View button){
        int pad=a.u.dp(9);
        Bitmap face=Bitmap.createBitmap(button.getWidth()+pad*2,button.getHeight()+pad*2,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(face);
        canvas.translate(pad,pad);
        button.getBackground().draw(canvas);
        return face;
    }

    private int topEdge(Bitmap face,int x){
        for(int y=0;y<face.getHeight()/2;y++)
            if(Color.alpha(face.getPixel(x,y))>35)return y;
        throw new AssertionError("missing glass boundary");
    }

    /** Run with -e buttons true, portrait, at 0.5x or 1x. Only dispatch into this Activity. */
    private String buttons(){
        check(a.u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled(),"buttons need glass and animations");
        origin=SystemClock.uptimeMillis();
        ui(()->a.start(Arrays.asList("t01","t02"),"按钮反馈"));
        SystemClock.sleep(550);
        snapshot("buttons-rest");
        Point p=center("查看答案");
        int[] window=new int[2];
        View[] target=new View[1];
        Bitmap[] face=new Bitmap[3];
        onMain(()->{
            root().getLocationOnScreen(window);
            target[0]=find(root(),"查看答案");
            face[0]=buttonFace(target[0]);
        });
        p.offset(-window[0],-window[1]);
        View button=target[0];
        long down=SystemClock.uptimeMillis();
        cardEvent(down,MotionEvent.ACTION_DOWN,p.x,p.y,()->{
            face[2]=buttonFace(button);
            Bitmap repeat=buttonFace(button);
            check(face[2].sameAs(repeat),"redrawing a still highlight must not flicker");
            repeat.recycle();
        });
        SystemClock.sleep(300);
        snapshot("buttons-held");
        onMain(()->{
            check(button.isAttachedToWindow()&&button.getBackground().getLevel()>0,"long hold must stay lit");
            face[1]=buttonFace(button);
            int mid=face[1].getWidth()/2,side=face[1].getWidth()/5;
            int lift=topEdge(face[0],mid)-topEdge(face[1],mid);
            int shoulder=topEdge(face[0],side)-topEdge(face[1],side);
            check(lift-shoulder>=a.u.dp(1.5f),"contact must bend the local contour");
            check(Math.abs(button.getScaleX()-1)<.001f&&Math.abs(button.getScaleY()-1)<.001f,
                    "the label must keep its original scale");
            inputs.append(" localLiftPx=").append(lift).append(" shoulderPx=").append(shoulder);
        });
        int dx=a.u.dp(16);
        for(int i=1;i<=4;i++){
            cardEvent(down,MotionEvent.ACTION_MOVE,p.x+i*dx/4f,p.y);
            SystemClock.sleep(18);
        }
        snapshot("buttons-pull");
        onMain(()->{
            Bitmap pulled=buttonFace(button);
            check(!face[1].sameAs(pulled),"drag must change the painted surface");
            pulled.recycle();face[1].recycle();
            check(Math.abs(button.getTranslationX())<=a.u.dp(6)&&Math.abs(button.getTranslationY())<=a.u.dp(6),
                    "drag moved the button out of reach");
        });
        cardEvent(down,MotionEvent.ACTION_CANCEL,p.x+dx,p.y);
        SystemClock.sleep(850);
        ui(()->{
            check(button==find(root(),"查看答案")&&find(root(),"有点模糊")==null,"cancel must not reveal");
            check(button.getBackground().getLevel()==0&&Math.abs(button.getScaleX()-1)<.001f
                    &&Math.abs(button.getScaleY()-1)<.001f&&Math.abs(button.getTranslationX())<.1f
                    &&Math.abs(button.getTranslationY())<.1f,"cancel must restore the button");
            Bitmap restored=buttonFace(button);
            check(face[0].sameAs(restored),"cancel left a glint or deformation");
            restored.recycle();face[0].recycle();
        });

        // Check before returning to the looper, even if UP follows within one display frame.
        down=SystemClock.uptimeMillis();
        cardEvent(down,MotionEvent.ACTION_DOWN,p.x,p.y,()->{
            int level=button.getBackground().getLevel();
            check(level>0,"short tap needs an immediate highlight");
            Bitmap next=buttonFace(button);
            check(!face[2].sameAs(next),"two taps at the same point repeated the same reflection");
            next.recycle();face[2].recycle();
            inputs.append(" downLevel=").append(level);
        });
        SystemClock.sleep(12);
        cardEvent(down,MotionEvent.ACTION_UP,p.x,p.y);
        long release=elapsed();
        until(release+85);
        // Deliver an actual second press to the new rating row while its guard is active.
        Point rating=new Point();
        onMain(()->{
            View label=find(root(),"有点模糊");
            check(label!=null&&label.getWidth()>0&&find(root(),a.lookup.get("t01").optString("a"))!=null,
                    "short tap must reveal the answer and rating controls");
            label.getLocationInWindow(window);
            rating.set(window[0]+label.getWidth()/2,window[1]+label.getHeight()/2);
        });
        down=SystemClock.uptimeMillis();
        cardEvent(down,MotionEvent.ACTION_DOWN,rating.x,rating.y);
        SystemClock.sleep(30);
        cardEvent(down,MotionEvent.ACTION_UP,rating.x,rating.y);
        long gap=elapsed()-release;
        check(gap<260,"second tap missed the guard: "+gap+"ms");
        SystemClock.sleep(360);
        checkRatingBar();
        ui(()->check(a.records().length()==0&&a.todayAnswers().length()==0,"double tap must not score"));
        int[] peak={0};
        ViewTreeObserver.OnPreDrawListener incoming=()->{
            View next=find(root(),"查看答案");
            if(next!=null&&next.getBackground() instanceof Liquid)
                peak[0]=Math.max(peak[0],next.getBackground().getLevel());
            return true;
        };
        onMain(()->root().getViewTreeObserver().addOnPreDrawListener(incoming));
        try{
            localGesture(elapsed(),"有点模糊","有点模糊",55,0);
            SystemClock.sleep(500);
        }finally{
            onMain(()->root().getViewTreeObserver().removeOnPreDrawListener(incoming));
        }
        ui(()->{
            check(peak[0]>0,"incoming answer control must receive the release light");
            inputs.append(" nextLevel=").append(peak[0]);
            check(a.records().length()==1&&a.todayAnswers().optInt("t01",-1)==1,"one deliberate rating");
            check(find(root(),a.lookup.get("t02").optString("q"))!=null&&find(root(),"查看答案")!=null,
                    "rating must advance to next sealed term");
        });
        return "Native buttons passed: "+count+" checks; secondTapMs="+gap+inputs+"\n";
    }

    /** Run with -e audit true in portrait with animations at 0.5x or 1x. */
    private String audit(JSONObject profile)throws Exception{
        check(a.u.glass&&!a.u.dark&&android.animation.ValueAnimator.areAnimatorsEnabled(),
                "audit needs light glass and enabled animations");
        origin=SystemClock.uptimeMillis();
        List<String> ids=Arrays.asList("p27a","p29a");
        ui(()->a.start(ids,"专项练习"));
        SystemClock.sleep(650);
        // Same option coordinates, but A is correct only on the first question.
        auditEarlyTap(ids,false,"A");
        auditEarlyTap(ids,true,"收藏本题");
        long released=stroke(elapsed(),"forward",135,.78f,.20f,.46f,0,0,false);
        ui(()->checkQueue(ids,1));
        stroke(released+75,"back",135,.20f,.78f,.46f,0,0,false);
        SystemClock.sleep(850);
        ui(()->checkQueue(ids,0));
        localGesture(elapsed(),"收藏本题","收藏本题",90,0);
        SystemClock.sleep(300);
        ui(()->check(a.saved("p27a")&&!a.saved("p29a"),"favorite works again after reversal"));
        tap("返回");

        JSONObject quiz=a.lookup.get("p27b");
        JSONArray items=new JSONArray().put(new JSONObject().put("id","p27b")
                .put("section",Planner.kind(quiz)).put("sec",Planner.cost(quiz)));
        ui(()->{
            a.replan(profile);
            MainActivity.set(a.plan(),"items",items);
            a.home(0);
        });
        SystemClock.sleep(450);
        tap("开始复习");
        // Neither visible segment alone qualifies for updateTiming (3 s minimum).
        // The two together do, but counting the time on the other tab inflates the EMA.
        SystemClock.sleep(1550);
        tap("我的");
        expect(elapsed(),"我的收藏");
        SystemClock.sleep(4100);
        tap("练习");
        // Exercise the same pause/resume callbacks without stealing focus from the test window.
        ui(()->callActivityOnPause(a));
        try{SystemClock.sleep(4000);}
        finally{ui(()->callActivityOnResume(a));}
        SystemClock.sleep(1550);
        auditMorph(quiz.getJSONArray("options").getString(quiz.getInt("answer")),true);
        int seconds=a.state.getJSONObject("timing").optInt("quiz_new",-1);
        JSONObject low=new JSONObject(),high=new JSONObject();
        Planner.updateTiming(low,quiz,false,3);
        Planner.updateTiming(high,quiz,false,5);
        check(seconds>=low.getInt("quiz_new")&&seconds<=high.getInt("quiz_new"),
                "expected only foreground time in quiz_new, got "+seconds);
        check(a.state.getJSONObject("completedDays").has(a.today()),"last correct answer completes daily plan");
        tap("返回");
        expect(elapsed(),"今日复习已完成");
        check(find(root(),"还剩 0 次练习 · 约 1 分钟")==null,"finished daily must not show zero remaining");
        tap("查看本轮解析");
        tap("有点犹豫 / 蒙对的？标为模糊");
        JSONArray queue=a.state.getJSONObject("dailyDraft").getJSONArray("queue");
        check(queue.length()==2&&queue.getJSONObject(1).optBoolean("repeat")
                &&queue.getJSONObject(1).optInt("grade",-1)<0&&a.todayAnswers().optInt("p27b")==1,
                "downgrade adds one pending repeat");
        tap("返回");
        check(!a.state.getJSONObject("completedDays").has(a.today()),"repeat reopens calendar day");
        tap("继续复习");
        tap("下一题");
        // Pick by text, since a repeated option can change position.
        tap(quiz.getJSONArray("options").getString(quiz.getInt("answer")));
        check(a.state.getJSONObject("completedDays").has(a.today()),"finishing repeat restores completion");
        auditSummary();
        tap("再练一遍");
        tap("返回");
        check(a.state.getJSONObject("completedDays").has(a.today())&&
                a.state.getJSONObject("dailyDraft").optBoolean("extraPractice"),
                "optional practice must not reopen completed day");
        tap("继续加练");
        check(find(root(),quiz.getString("q"))!=null,"resume optional practice");
        tap("返回");

        ui(()->a.start(Collections.singletonList("g026"),"专项练习"));
        SystemClock.sleep(550);
        auditMorph("核对全部",true);
        check(!a.state.getJSONObject("draft").getJSONArray("queue").getJSONObject(0).optBoolean("usedHint"),
                "initial reveal is unassisted");
        clickGap(elapsed(),1);
        SystemClock.sleep(450);
        JSONObject turn=a.state.getJSONObject("draft").getJSONArray("queue").getJSONObject(0);
        check(!turn.optBoolean("open")&&turn.getJSONArray("shown").length()==2&&turn.optBoolean("usedHint"),
                "rehiding just one revealed slot marks assistance");
        clickGap(elapsed(),1);
        SystemClock.sleep(450);
        turn=a.state.getJSONObject("draft").getJSONArray("queue").getJSONObject(0);
        check(turn.optBoolean("open")&&turn.optBoolean("usedHint")&&!a.records().has("g026"),
                "auto-reveal preserves assistance without grading");
        tap("记住了");
        JSONObject record=a.records().getJSONObject("g026");
        JSONObject expected=Planner.answer(null,2,record.getLong("time"),a.bank,a.profile(),true);
        check(record.getDouble("s")==expected.getDouble("s")&&record.getLong("due")==expected.getLong("due"),
                "single slot rehide applies assisted schedule");
        tap("完成");
        ui(()->a.start(Collections.singletonList("g001"),"专项练习"));
        SystemClock.sleep(550);
        tap("核对全部");
        SystemClock.sleep(200);
        auditMorph("全部遮住",false);
        check(a.state.getJSONObject("completedDays").has(a.today()),"unrelated practice retains completion");
        return "Native audit passed: "+count+" checks; quiz_new="+seconds+" elapsedMs="+elapsed()+"\n"+inputs+"\n";
    }

    private void auditEarlyTap(List<String> ids,boolean right,String label){
        Point p=center(label);
        int[] window=new int[2];
        ui(()->root().getLocationOnScreen(window));
        p.offset(-window[0],-window[1]);
        long release=stroke(elapsed(),"before-"+label,155,right?.20f:.78f,right?.78f:.20f,.46f,0,0,false);
        until(release+80);
        long down=SystemClock.uptimeMillis();
        cardEvent(down,MotionEvent.ACTION_DOWN,p.x,p.y);
        until(down-origin+100);
        cardEvent(down,MotionEvent.ACTION_UP,p.x,p.y);
        inputs.append(" downAfterRelease=").append(down-origin-release).append("ms");
        SystemClock.sleep(750);
        ui(()->{
            check(!a.saved("p27a")&&!a.saved("p29a"),"no favorite through transition");
            checkQueue(ids,right?0:1);
        });
    }

    // Sample the measured card in each drawn frame, not its requested LayoutParams.
    private void auditMorph(String action,boolean grow){
        List<Integer> heights=new ArrayList<>();
        QuestionPager[] pager=new QuestionPager[1];
        ViewTreeObserver.OnDrawListener trace=()->{
            QuestionPager.Panel panel=(QuestionPager.Panel)pager[0].getChildAt(0);
            if(panel!=null)heights.add(panel.scroll.getChildAt(0).getHeight());
        };
        onMain(()->{
            View v=find(root(),action);
            while(v!=null&&!(v instanceof QuestionPager))v=v.getParent() instanceof View?(View)v.getParent():null;
            check(v!=null,"missing pager for "+action);
            pager[0]=(QuestionPager)v;
            trace.onDraw();
            pager[0].getViewTreeObserver().addOnDrawListener(trace);
        });
        try{tap(action);SystemClock.sleep(220);}
        finally{onMain(()->pager[0].getViewTreeObserver().removeOnDrawListener(trace));}
        int start=heights.get(0),end=heights.get(heights.size()-1);
        Set<Integer> middle=new HashSet<>();
        for(int h:heights)if(h>Math.min(start,end)&&h<Math.max(start,end))middle.add(h);
        check((grow?end>start:end<start)&&middle.size()>=2,"missing measured height transition "+action+": "+heights);
        inputs.append(' ').append(action).append(" heights=").append(start).append('/').append(middle.size()).append('/').append(end);
    }

    // A visible View alone does not ensure the old/new bitmap overlay is showing the title.
    private void auditSummary()throws Exception{
        SystemClock.sleep(400);
        long release=stroke(elapsed(),"summary",170,.78f,.20f,.46f,0,0,false);
        until(release+300);
        Bitmap pixels=Bitmap.createBitmap(200,24,Bitmap.Config.ARGB_8888);
        java.util.concurrent.CountDownLatch copied=new java.util.concurrent.CountDownLatch(1);
        int[] status={-1};
        onMain(()->{
            View title=find(root(),"本轮完成");
            check(title!=null&&title.getGlobalVisibleRect(new Rect()),"visible summary title");
            ViewGroup card=(ViewGroup)title.getParent();
            check(card.getAlpha()>.95f&&card.getChildAt(0) instanceof CompletionMark
                    &&card.getChildAt(0).getGlobalVisibleRect(new Rect()),"summary and badge enter together");
            int[] p=new int[2];
            title.getLocationInWindow(p);
            Rect r=new Rect(p[0],p[1],p[0]+title.getWidth(),p[1]+title.getHeight());
            PixelCopy.request(a.getWindow(),r,pixels,code->{status[0]=code;copied.countDown();},
                    new Handler(Looper.getMainLooper()));
        });
        check(copied.await(2,java.util.concurrent.TimeUnit.SECONDS)&&status[0]==PixelCopy.SUCCESS,
                "summary PixelCopy "+status[0]);
        int ink=0;
        for(int y=0;y<pixels.getHeight();y++)for(int x=0;x<pixels.getWidth();x++)
            if(Color.green(pixels.getPixel(x,y))<100)ink++;
        pixels.recycle();
        check(ink>30,"blank summary while swiping, dark pixels="+ink);
        inputs.append(" titleInk=").append(ink);
    }

    private String showcase()throws Exception{
        Context c=getTargetContext();
        check("cn.zhifan.nativeapp.tests".equals(c.getPackageName()),"showcase isolation");
        SharedPreferences prefs=c.getSharedPreferences("app",0);
        String selected=prefs.getString("selected",null);
        boolean hadGlass=prefs.contains("glass"),oldGlass=prefs.getBoolean("glass",true);
        boolean hadTheme=prefs.contains("theme");int oldTheme=prefs.getInt("theme",Ui.SYSTEM);
        String effect=prefs.getString(AnswerFeedback.KEY,null);
        boolean hadLegacy=prefs.contains("confetti"),legacy=prefs.getBoolean("confetti",true);
        long started=SystemClock.uptimeMillis();
        try{
            installFixtureBank(c);
            prefs.edit().putInt("theme",Ui.LIGHT).putBoolean("glass",true)
                    .remove(AnswerFeedback.KEY).remove("confetti").commit();
            c.getSharedPreferences("course-"+FIXTURE_ID,0).edit().remove("state").commit();
            launch();
            if(lightOnly)return lightDemo(started);
            if(buttonsOnly)return buttons();
            if(swipeOnly)return swipeDemo(started);
            JSONObject profile=new JSONObject().put("goal","exam").put("minutes",15)
                    .put("date",java.time.LocalDate.now().plusDays(17).toString());
            if(auditOnly)return audit(profile);
            if(lensOnly)return lensDemo(started,profile);
            if(rewardOnly)return rewardDemo();
            if(menuOnly)return menuDemo(profile);
            if(polishOnly)return polishDemo(profile);
            if(glassOnly)return glassDemo(started,profile);
            if(dockOnly)return dockDemo(started,profile);
            if(thumbOnly)return thumbDemo(started,profile);
            ui(()->{
                try{seedDueRecords("t01","t02","t03","t04","p27a","p27b","g001");}
                catch(Exception e){throw new AssertionError(e);}
                a.replan(profile);
                JSONArray items=a.plan().optJSONArray("items"),ordered=new JSONArray();
                for(boolean terms:new boolean[]{true,false})for(int i=0;i<items.length();i++){
                    JSONObject item=items.optJSONObject(i);
                    if(terms=="terms".equals(item.optString("section")))ordered.put(item);
                }
                check("terms".equals(ordered.optJSONObject(0).optString("section")),"term first");
                MainActivity.set(a.plan(),"items",ordered);
                a.home(0);
            });
            origin=SystemClock.uptimeMillis();
            android.util.Log.i("ZhifanShowcase","ready uptimeMs="+origin);
            showTap(800,"我的");expect(1330,"学习记录");
            showTap(1510,"学习记录");expect(2110,"近七天");
            showTap(2580,"返回");expect(3150,"我的题库");
            showTap(3390,"设置");expect(3700,"外观与反馈");
            showTap(3900,"外观与反馈");expect(4200,"液态玻璃");
            showTap(4400,"深色");checkMode(4790,Ui.DARK);
            showTap(5100,"跟随系统");checkMode(5580,Ui.SYSTEM);
            showTap(5840,"浅色");checkMode(6280,Ui.LIGHT);
            showTap(6550,"返回");expect(6850,"外观与反馈");
            showTap(7000,"返回");expect(7250,"我的题库");
            showTap(7330,"练习");expect(7780,"开始复习");
            showTap(7970,"开始复习");expect(8560,"查看答案");
            showTap(8760,"查看答案");expect(9360,"遮住答案");
            checkRatingBar();
            // Cancel all three gestures so the same answer remains visible throughout.
            touch(9490,"没记住",200,true);
            touch(9900,"有点模糊",200,true);
            touch(10310,"记住了",200,true);
            showTap(10900,"遮住答案");expect(11420,"查看答案");
            until(11650);
            check(a.records().length()==7&&a.todayAnswers().length()==0,"showcase must not score");
            return "Native showcase passed: "+count+" checks; launchToReadyMs="+(origin-started)
                    +" originUptimeMs="+origin+" elapsedMs="+elapsed()+"\nTouch start offsets ms:"+inputs+"\n";
        }finally{
            try{if(a!=null)ui(()->a.finish());}
            finally{
                cleanupFixtureBanks(c);
                SharedPreferences.Editor restore=prefs.edit().putString("selected",selected);
                if(hadGlass)restore.putBoolean("glass",oldGlass);else restore.remove("glass");
                if(hadTheme)restore.putInt("theme",oldTheme);else restore.remove("theme");
                restore.putString(AnswerFeedback.KEY,effect);
                if(hadLegacy)restore.putBoolean("confetti",legacy);else restore.remove("confetti");
                restore.commit();
            }
        }
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            if(unitOnly){
                Context c=getTargetContext();
                check(c.getPackageName().endsWith(".tests"),"isolation");
                BankIOChecks.check(c);FormulaTextChecks.check(c);PlannerChecks.check(c);BackupChecks.check(c);AiCancelChecks.check();NoticeChecks.check(c);UpdateChecks.check(c);CloudSyncChecks.check(c);SearchAndWrongChecks.checkCore();TermAndReviewChecks.checkCore();OpticalAndFavoriteChecks.check(c);
                result.putString("stream","\nNative unit checks passed: "+count+"\n");
            }
            else if(learnOnly)result.putString("stream","\n"+learnDemo());
            else if(lightOnly||lensOnly||buttonsOnly||auditOnly||rewardOnly||menuOnly||polishOnly||swipeOnly||showcaseOnly||glassOnly||dockOnly||thumbOnly)result.putString("stream","\n"+showcase());
            else if(motionOnly)result.putString("stream","\n"+motion());
            else{runTests();result.putString("stream","\nNative UI checks passed: "+count+"\n");}
            finish(Activity.RESULT_OK,result);
        }
        catch(Throwable err){result.putString("stream","\nFAILED after "+count+"\n"+android.util.Log.getStackTraceString(err));finish(Activity.RESULT_CANCELED,result);}
    }
}
