package cn.zhifan.nativeapp;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import static android.view.ViewGroup.LayoutParams.*;

public final class MainActivity extends Activity {
    Ui u;
    JSONObject bank,state;
    final Map<String,JSONObject> lookup=new LinkedHashMap<>();
    private TermIndex termIndex;
    SharedPreferences prefs,progress;
    final AnswerFeedback feedback=new AnswerFeedback(this);
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService saveWorker=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicLong saveCommits=new java.util.concurrent.atomic.AtomicLong();
    private static final long SAVE_DEBOUNCE_MS=350L;
    private static final int PAGE_TITLE_TAG = 0x7f09f211;
    private static final int REQ_POST_NOTIFICATIONS=201;
    private static final int REQ_CALENDAR_PERMISSIONS=202;
    private static boolean coldLaunchShown;
    private FrameLayout stage;
    private RevealHost root;
    private BackdropDrawable backdrop;
    private LaunchSplash splash;
    private Motion.Content body;
    private Motion.Dock dock;
    View[] tabs;
    private int tab;
    private final Deque<Supplier<View>> stack=new ArrayDeque<>();
    private final Deque<Integer> offsets=new ArrayDeque<>();
    private Practice practice,parked;
    private Learn.Session learning,parkedLearn;
    private volatile boolean resumed;
    private boolean daily;
    private Pages pages;
    FilesHub files;
    AuthStore authStore;
    CloudClient cloudClient;
    SyncEngine syncEngine;
    private String date;
    private Consumer<Boolean> noticePermissionCallback;
    private Consumer<Boolean> calendarPermissionCallback;
    private String pendingNoticeAction;
    private boolean refreshOnResume;
    private boolean saveDirty;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable midnight=new Runnable(){public void run(){checkDay();}};
    private final Runnable saveTask=()->dispatchSave(false);
    static void set(JSONObject o,String k,Object v){
        try{o.put(k,v);}catch(JSONException e){throw new IllegalStateException(e);}
    }
    static JSONObject obj(JSONObject o,String k){JSONObject v=o.optJSONObject(k);return v==null?new JSONObject():v;}
    static JSONArray arr(JSONObject o,String k){JSONArray v=o.optJSONArray(k);return v==null?new JSONArray():v;}
    static ArrayList<String> strings(JSONArray array){
        ArrayList<String> l=new ArrayList<>();for(int i=0;i<array.length();i++)l.add(array.optString(i));return l;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences("app",MODE_PRIVATE);
        u=new Ui(this,Ui.preference(prefs));
        Notifier.ensureChannels(this);
        pendingNoticeAction=Notifier.extractAction(getIntent());
        boolean playSplash=b==null&&!coldLaunchShown&&pendingNoticeAction==null&&ValueAnimator.areAnimatorsEnabled();
        coldLaunchShown=true;
        if(playSplash&&Build.VERSION.SDK_INT>=31)SplashHandoff.install(this);
        stage=new FrameLayout(this);
        root=new RevealHost(this,false);
        stage.addView(root,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        setContentView(stage);
        files=new FilesHub(this);
        authStore=new AuthStore(this);
        cloudClient=new CloudClient(this,authStore);
        syncEngine=new SyncEngine(this,authStore,cloudClient);
        colors();
        if(playSplash){
            splash=new LaunchSplash(this,u,root,this::removeSplash);
            stage.addView(splash,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
            splash.start();
            files.load(prefs.getString("selected",""),true);
        }else{
            ProgressBar spinner=new ProgressBar(this);
            root.addView(spinner,new FrameLayout.LayoutParams(u.dp(30),u.dp(30),Gravity.CENTER));
            files.load(prefs.getString("selected",""),false);
        }
    }
    private void removeSplash(){
        if(splash==null)return;
        LaunchSplash view=splash;splash=null;
        if(stage!=null)stage.removeView(view);
    }
    void finishSplash(){
        if(splash!=null)splash.dismissImmediately();
    }
    private static final class SplashHandoff {
        static void install(Activity activity){
            activity.getSplashScreen().setOnExitAnimationListener(view->view.remove());
        }
    }
    static Drawable backdropDrawable(Ui u){
        GradientDrawable base=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{u.tint,u.glass?u.mix(u.tint,u.wash,.25f):u.bg,u.glass&&!u.dark?0xffd9e5f5:u.bg,u.wash});
        base.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        if(!u.glass)return base;
        return new BackdropDrawable(u,base);
    }
    /** Breathing flowing-light ribbons behind translucent glass cards; zero per-frame allocations. */
    static final class BackdropDrawable extends Drawable implements View.OnAttachStateChangeListener {
        private final Ui ui;
        private final GradientDrawable base;
        private final boolean dark;
        private final Paint p1=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p2=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p3=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p4=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m1=new Matrix();
        private final Matrix m2=new Matrix();
        private final Matrix m3=new Matrix();
        private final Matrix m4=new Matrix();
        private final float[] sample=new float[4];
        private final int[] vpLoc=new int[2];
        private final Runnable tick=this::invalidateSelf;
        private final RadialGradient g1,g2,g3,g4;
        private View host;
        private int opacity=255;
        BackdropDrawable(Ui u,GradientDrawable base){
            this.ui=u;
            this.base=base;
            this.dark=u.dark;
            float[] stops=new float[]{0f,.28f,.62f,1f};
            g1=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0xff3a8eff,0x94256ee0,0x2e256ee0,0x00256ee0}:new int[]{0xff3296ff,0xa86cb8ff,0x386cb8ff,0x006cb8ff},
                    stops,Shader.TileMode.CLAMP);
            g2=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0xff68c6ff,0x883c82dc,0x283c82dc,0x003c82dc}:new int[]{0xff62beff,0x9c98d4ff,0x3498d4ff,0x0098d4ff},
                    stops,Shader.TileMode.CLAMP);
            g3=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0xff9cd8ff,0x884b96ff,0x284b96ff,0x004b96ff}:new int[]{0xffffffff,0xb0d8f2ff,0x3cd8f2ff,0x00d8f2ff},
                    stops,Shader.TileMode.CLAMP);
            g4=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0xff2d78e6,0x8c1d54b8,0x2a1d54b8,0x001d54b8}:new int[]{0xff4ea4ff,0x9888beff,0x3488beff,0x0088beff},
                    stops,Shader.TileMode.CLAMP);
            p1.setShader(g1);p1.setDither(true);
            p2.setShader(g2);p2.setDither(true);
            p3.setShader(g3);p3.setDither(true);
            p4.setShader(g4);p4.setDither(true);
        }
        void bind(View v){
            unbind();
            if(v==null)return;
            host=v;
            v.addOnAttachStateChangeListener(this);
            if(v.isAttachedToWindow()&&ui.glass)ui.light.register(v,tick);
        }
        void unbind(){
            if(host==null)return;
            host.removeOnAttachStateChangeListener(this);
            ui.light.unregister(host,tick);
            host=null;
        }
        @Override public void onViewAttachedToWindow(View v){
            if(ui.glass)ui.light.register(v,tick);
        }
        @Override public void onViewDetachedFromWindow(View v){
            ui.light.unregister(v,tick);
        }
        @Override protected void onBoundsChange(Rect b){
            super.onBoundsChange(b);
            base.setBounds(b);
        }
        @Override public void draw(Canvas c){
            base.setAlpha(opacity);
            base.draw(c);
            Rect b=getBounds();
            if(b.isEmpty()||opacity==0)return;
            float w=b.width(),h=b.height();
            if(host!=null&&host.isAttachedToWindow()){
                host.getLocationOnScreen(vpLoc);
                ui.light.setViewport(vpLoc[0],vpLoc[1],b.width(),b.height());
            }
            float p,energy,b1,b2,b3,x0,y0,x1,y1,x2,y2,x3,y3;
            if(ui.glass&&ValueAnimator.areAnimatorsEnabled()){
                ui.light.sample(null,sample);
                p=ui.light.phaseSec();
                energy=sample[2];
                b1=ui.light.breath1();b2=ui.light.breath2();b3=ui.light.breath3();
                x0=ui.light.streamX(0);y0=ui.light.streamY(0);
                x1=ui.light.streamX(1);y1=ui.light.streamY(1);
                x2=ui.light.streamX(2);y2=ui.light.streamY(2);
                x3=ui.light.streamX(3);y3=ui.light.streamY(3);
            }else{
                p=0f;energy=.30f;b1=.5f;b2=.97f;b3=.28f;
                x0=.76f;y0=.16f;x1=.29f;y1=.55f;x2=.74f;y2=.49f;x3=.58f;y3=.89f;
            }
            float span=Math.max(w,h);
            float s=opacity/255f;

            // Stream 1: upper-right primary azure ribbon
            m1.setScale(span*(.56f+.08f*b1),span*(.22f+.05f*b2));
            m1.postRotate(-22f+5f*(float)Math.sin(p*.32));
            m1.postTranslate(b.left+w*x0,b.top+h*y0);
            g1.setLocalMatrix(m1);
            p1.setAlpha(Math.round((dark?34f+28f*b1+10f*energy:40f+30f*b1+10f*energy)*s));
            c.drawRect(b,p1);

            // Stream 2: mid-left luminous ice counter-current
            m2.setScale(span*(.50f+.08f*b2),span*(.19f+.04f*b1));
            m2.postRotate(18f+6f*(float)Math.cos(p*.28+.6f));
            m2.postTranslate(b.left+w*x1,b.top+h*y1);
            g2.setLocalMatrix(m2);
            p2.setAlpha(Math.round((dark?26f+22f*b2+8f*energy:34f+26f*b2+8f*energy)*s));
            c.drawRect(b,p2);

            // Stream 3: diagonal silky specular sweep
            m3.setScale(span*(.64f+.10f*b3),span*(.15f+.03f*b3));
            m3.postRotate(-30f+4f*(float)Math.cos(p*.26));
            m3.postTranslate(b.left+w*x2,b.top+h*y2);
            g3.setLocalMatrix(m3);
            p3.setAlpha(Math.round((dark?18f+20f*b3+8f*energy:46f+36f*b3+12f*energy)*s));
            c.drawRect(b,p3);

            // Stream 4: lower dock under-glow
            m4.setScale(span*(.54f+.07f*b1),span*(.24f+.05f*b2));
            m4.postRotate(10f+5f*(float)Math.sin(p*.28+1.8f));
            m4.postTranslate(b.left+w*x3,b.top+h*y3);
            g4.setLocalMatrix(m4);
            p4.setAlpha(Math.round((dark?30f+24f*b2+8f*energy:34f+24f*b1+8f*energy)*s));
            c.drawRect(b,p4);
        }
        @Override public void setAlpha(int alpha){opacity=Math.max(0,Math.min(255,alpha));invalidateSelf();}
        @Override public void setColorFilter(ColorFilter cf){}
        @Override public int getOpacity(){return opacity<255?PixelFormat.TRANSLUCENT:PixelFormat.OPAQUE;}
    }
    View backdropHost(){return root;}
    void colors(){
        // Match platform dialogs and controls to the explicit palette too.
        boolean sysDark=Ui.night(getResources().getConfiguration());
        setTheme(u.dark==sysDark?getApplicationInfo().theme
                :(u.dark?android.R.style.Theme_Material_NoActionBar
                        :android.R.style.Theme_Material_Light_NoActionBar));
        if(Build.VERSION.SDK_INT>=29)root.setForceDarkAllowed(false);
        getWindow().setStatusBarColor(u.tint);getWindow().setNavigationBarColor(u.wash);
        getWindow().getDecorView().setSystemUiVisibility(u.dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if(backdrop!=null){backdrop.unbind();backdrop=null;}
        Drawable bg=backdropDrawable(u);
        root.setBackground(bg);
        if(bg instanceof BackdropDrawable){
            backdrop=(BackdropDrawable)bg;
            backdrop.bind(root);
        }
        if(splash!=null)splash.refreshTheme();
    }
    void appearance(int mode,boolean glass){
        if(mode==u.mode&&glass==u.glass)return;
        prefs.edit().putInt("theme",mode).putBoolean("glass",glass).apply();
        applyAppearance(mode,glass,Ui.night(getResources().getConfiguration()));
    }
    void setGlassGlow(boolean on){
        if(u.glassGlow==on)return;
        u.glassGlow=on;
        prefs.edit().putBoolean("glassGlow",on).apply();
        if(u.light!=null){
            if(!on){
                u.light.clearLiveLight();
                u.light.refresh();
            }else{
                u.light.wake(true);
            }
        }
        if(dock!=null)dock.invalidate();
    }
    void setPowerSaveMotion(boolean on){
        if(u.powerSaveMotion==on)return;
        u.powerSaveMotion=on;
        prefs.edit().putBoolean("powerSaveMotion",on).apply();
        if(u.light!=null)u.light.wake(true);
    }
    void setIconButtons(boolean on){
        if(u.iconButtons==on)return;
        u.iconButtons=on;
        prefs.edit().putBoolean("iconButtons",on).apply();
        if(practice!=null)practice.refreshAppearance();
        if(learning!=null)learning.refreshAppearance();
        if(parked!=null)parked.refreshAppearance();
        if(parkedLearn!=null)parkedLearn.refreshAppearance();
    }
    void setDisplayPref(String key,boolean on){
        boolean changed=false;
        if("showStreak".equals(key)){
            if(u.showStreak!=on){u.showStreak=on;changed=true;}
        }else if("showHomeClock".equals(key)){
            if(u.showHomeClock!=on){u.showHomeClock=on;changed=true;}
        }else if("showExamCountdown".equals(key)){
            if(u.showExamCountdown!=on){u.showExamCountdown=on;changed=true;}
        }
        if(!changed)return;
        prefs.edit().putBoolean(key,on).apply();
        tabs=null;
    }
    void openAppearanceAndFeedback(){
        if(pages!=null)open(pages::themes);
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        if(u!=null&&u.mode==Ui.SYSTEM&&u.dark!=Ui.night(config))
            applyAppearance(Ui.SYSTEM,u.glass,Ui.night(config));
    }
    private void applyAppearance(int mode,boolean glass,boolean night){
        // Keep the palette object shared by existing page factories and rounds.
        // Redrawing must never change the queue or score an answer.
        GlassSelect.dismissActive(this,true);
        u.apply(mode,glass,night);colors();
        if(pages==null)return;
        if(practice!=null){
            practice.refreshAppearance();
            if(dock!=null&&dock.getParent() instanceof FrameLayout){
                FrameLayout host=(FrameLayout)dock.getParent();
                int visibility=dock.getVisibility();
                host.removeView(dock);attachDock(host,0);dock.setVisibility(visibility);
                practice.syncFavoriteGlow();
            }
            tabs=null;
            return;
        }
        if(learning!=null){
            learning.refreshAppearance();
            if(dock!=null&&dock.getParent() instanceof FrameLayout){
                FrameLayout host=(FrameLayout)dock.getParent();
                int visibility=dock.getVisibility();
                host.removeView(dock);attachDock(host,0);dock.setVisibility(visibility);
                learning.syncFavoriteGlow();
            }
            tabs=null;
            return;
        }
        if(parked!=null)parked.refreshAppearance();
        if(parkedLearn!=null)parkedLearn.refreshAppearance();
        int y=getOffset();
        tabs=null;
        View page=stack.isEmpty()?tabRoot():stack.peek().get();
        display(page,0);
        ScrollView scroller=scrollerOf(stack.isEmpty()?tabs[tab]:page);
        if(y!=0&&scroller!=null)scroller.post(()->scroller.scrollTo(0,y));
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        String action=Notifier.extractAction(intent);
        if(action==null)return;
        if(state==null)pendingNoticeAction=action;
        else handleNoticeAction(action);
    }
    void requestNoticePermission(Consumer<Boolean> cb){
        if(Build.VERSION.SDK_INT<33||Notifier.hasPermission(this)){
            cb.accept(true);
            return;
        }
        noticePermissionCallback=cb;
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},REQ_POST_NOTIFICATIONS);
    }
    void requestCalendarPermission(Consumer<Boolean> cb){
        if(CalendarSync.hasPermission(this)){
            cb.accept(true);
            return;
        }
        calendarPermissionCallback=cb;
        requestPermissions(new String[]{Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR},REQ_CALENDAR_PERMISSIONS);
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(requestCode==REQ_POST_NOTIFICATIONS){
            Consumer<Boolean> cb=noticePermissionCallback;
            noticePermissionCallback=null;
            boolean granted=grantResults.length>0&&grantResults[0]==PackageManager.PERMISSION_GRANTED;
            if(cb!=null)cb.accept(granted);
        }else if(requestCode==REQ_CALENDAR_PERMISSIONS){
            Consumer<Boolean> cb=calendarPermissionCallback;
            calendarPermissionCallback=null;
            boolean granted=CalendarSync.hasPermission(this);
            if(!granted&&grantResults.length>=2){
                granted=true;
                for(int r:grantResults){
                    if(r!=PackageManager.PERMISSION_GRANTED){granted=false;break;}
                }
            }
            if(cb!=null)cb.accept(granted);
        }
    }
    void openNoticeSettings(){
        refreshOnResume=true;
        Notifier.openSystemSettings(this);
    }
    void openExactAlarmSettings(){
        refreshOnResume=true;
        Notifier.openExactAlarmSettings(this);
    }
    void openBatterySettings(){
        refreshOnResume=true;
        Notifier.openBatterySettings(this);
    }
    void openAppDetailsSettings(){
        refreshOnResume=true;
        Notifier.openAppDetailsSettings(this);
    }
    boolean inForeground(){return resumed;}
    @Override public boolean dispatchTouchEvent(MotionEvent ev){
        if(u!=null&&u.light!=null)u.light.onTouch(ev.getRawX(),ev.getRawY(),ev.getActionMasked());
        return super.dispatchTouchEvent(ev);
    }
    @Override protected void onDestroy(){
        flushSave();
        if(syncEngine!=null)syncEngine.shutdown();
        if(backdrop!=null){backdrop.unbind();backdrop=null;}
        finishSplash();handler.removeCallbacksAndMessages(null);worker.shutdown();saveWorker.shutdown();super.onDestroy();
    }
    @Override protected void onStop(){flushSave();super.onStop();}
    @Override public void onResume(){
        super.onResume();resumed=true;checkDay();
        if(u!=null&&u.light!=null)u.light.setResumed(true);
        if(refreshOnResume){
            refreshOnResume=false;
            Notifier.syncSchedules(this);
            tabs=null;
            if(state!=null&&!stack.isEmpty())display(stack.peek().get(),0);
        }
        if(practice!=null)practice.setActive(true);
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);
        if(hasFocus&&resumed&&files!=null)files.onWindowFocus();
    }
    @Override public void onPause(){
        resumed=false;
        if(u!=null&&u.light!=null)u.light.setResumed(false);
        if(practice!=null)practice.setActive(false);
        if(learning!=null&&!learning.isPreview())saveLearnDraft(learning.draft());
        flushSave();
        if(state!=null&&CalendarSync.isActive(this))CalendarSync.syncAsync(this,false);
        if(state!=null&&syncEngine!=null)syncEngine.scheduleAutoSync(false);
        feedback.stop();handler.removeCallbacks(midnight);super.onPause();
    }
    private void checkDay(){
        if(state==null)return;
        if(!today().equals(date)){
            prepare();home(0);toast("已更新今天的练习");
        }
        handler.removeCallbacks(midnight);
        java.time.ZonedDateTime d=java.time.ZonedDateTime.now();
        handler.postDelayed(midnight,Math.max(1000,d.toLocalDate().plusDays(1).atStartOfDay(d.getZone()).toInstant().toEpochMilli()-System.currentTimeMillis()+100));
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        files.result(code,result,data);
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    String today(){return Planner.day(System.currentTimeMillis());}
    JSONObject records(){return state.optJSONObject("records");}
    JSONObject todayAnswers(){return obj(state.optJSONObject("days"),date);}
    JSONObject profile(){return state.optJSONObject("profile");}
    JSONObject plan(){return state.optJSONObject("today");}
    String courseId(){return bank.optString("id");}
    void activate(JSONObject data,boolean update){
        flushSave();
        bank=data;
        lookup.clear();
        for(String k:new String[]{"cards","quiz"}){
            JSONArray list=arr(bank,k);
            for(int i=0;i<list.length();i++){JSONObject q=list.optJSONObject(i);lookup.put(q.optString("id"),q);}
        }
        termIndex=TermIndex.build(bank);
        progress=getSharedPreferences("course-"+courseId(),MODE_PRIVATE);
        String stored=progress.getString("state","{}");
        try{state=new JSONObject(stored);}catch(Exception e){
            new GlassSheet(this).setMessage("这份学习记录无法读取，原文件已保留。").setPositiveButton("退出",(d,w)->finish()).setCancelable(false).show();return;
        }
        for(String k:new String[]{"records","days","completedDays","sets","notes","timing","wrongBook"})set(state,k,obj(state,k));
        set(state,"saved",new JSONArray(strings(arr(state,"saved")).stream().filter(lookup::containsKey).collect(java.util.stream.Collectors.toList())));
        set(state,"course",courseId());set(state,"v",1);set(state,"revision",4);set(state,"goal",15);
        set(state,"profile",Planner.config(bank,state.optJSONObject("profile")));
        if(update){
            for(String k:new String[]{"draft","dailyDraft","learnDraft","today","todayLearned"})state.remove(k);
            Iterator<String> keys=records().keys();while(keys.hasNext())if(!lookup.containsKey(keys.next()))keys.remove();
            Iterator<String> noteKeys=obj(state,"notes").keys();while(noteKeys.hasNext())if(!lookup.containsKey(noteKeys.next()))noteKeys.remove();
            Iterator<String> wbKeys=obj(state,"wrongBook").keys();while(wbKeys.hasNext())if(!lookup.containsKey(wbKeys.next()))wbKeys.remove();
        }else{
            Iterator<String> wbKeys=obj(state,"wrongBook").keys();while(wbKeys.hasNext())if(!lookup.containsKey(wbKeys.next()))wbKeys.remove();
        }
        Planner.seedWrongBook(state,lookup.keySet(),System.currentTimeMillis());
        prepare();home(0);checkDay();
        Notifier.syncSchedules(this);
        if(syncEngine!=null){syncEngine.scheduleAutoSync(false);syncEngine.resumePendingImageDownloads();}
        if(pendingNoticeAction!=null){
            String action=pendingNoticeAction;
            pendingNoticeAction=null;
            handleNoticeAction(action);
        }
        if(splash!=null)splash.onContentReady();
    }
    private void handleNoticeAction(String action){
        if(state==null||action==null)return;
        if(Notifier.ACTION_DAILY.equals(action)){
            checkDay();
            if(practice!=null||learning!=null)return;
            home(0);
            if(state.has("dailyDraft")){resume(true);return;}
            JSONArray items=arr(plan(),"items");
            JSONObject answers=todayAnswers();
            List<String> left=new ArrayList<>();
            for(int i=0;i<items.length();i++){
                JSONObject item=items.optJSONObject(i);
                if(item==null)continue;
                String id=item.optString("id");
                if(lookup.containsKey(id)&&!answers.has(id))left.add(id);
            }
            if(!left.isEmpty()){begin(left,"今日复习",true,null);return;}
            String mode=learnMode();
            JSONObject learnProg=Planner.learnProgress(bank,records(),mode,effectiveLearnVariants(mode));
            if(learnProg.optInt("unlearned")>0&&!obj(state,"completedDays").has(date)){
                open(()->Learn.chaptersPage(this));
            }else{
                toast("今日计划已完成");
            }
        }else if(Notifier.ACTION_BEDTIME.equals(action)){
            checkDay();
            Notifier.cancelBedtimeReminder(this);
            if(practice!=null||learning!=null)return;
            home(0);
            List<String> ids=Planner.bedtime(bank,state,System.currentTimeMillis());
            if(ids.isEmpty())toast("当前暂无待巩固的题目");
            else start(ids,"睡前巩固");
        }else if(Notifier.ACTION_AI.equals(action)){
            if(stack.isEmpty())open(files.ai::makerPage);
        }
    }
    private void prepare(){
        date=today();
        if(!date.equals(state.optString("date"))){
            set(state,"date",date);state.remove("draft");state.remove("dailyDraft");state.remove("today");state.remove("todayMinutes");state.remove("todayLearned");
        }
        if(plan()==null||!date.equals(plan().optString("date"))||plan().optInt("v")<2){
            JSONObject rebuilt=Planner.build(bank,state,System.currentTimeMillis(),new JSONArray());
            if(plan()!=null&&date.equals(plan().optString("date"))&&plan().optInt("v")<2)state.remove("dailyDraft");
            set(state,"today",rebuilt);
        }
        // An older version could save a completion mark before a last-answer regrade.
        // Imported history has no local round and must remain intact.
        if(state.has("dailyDraft")&&state.optJSONObject("completedDays").has(date))checkComplete();
        save();
    }
    void replan(JSONObject profile){
        set(state,"profile",Planner.config(bank,profile));state.remove("todayMinutes");
        set(state,"today",Planner.build(bank,state,System.currentTimeMillis(),arr(plan(),"items")));
        state.remove("dailyDraft");
        if(arr(plan(),"items").length()>0)state.optJSONObject("completedDays").remove(date);
        if(bank!=null&&authStore!=null)authStore.recordProfileChange(courseId(),System.currentTimeMillis());
        checkComplete();save();Notifier.syncSchedules(this);home(0);
    }
    void setExamDateQuick(String isoDate){
        JSONObject next;
        try{next=new JSONObject(profile().toString());}catch(Exception e){next=new JSONObject();}
        set(next,"date",isoDate==null?"":isoDate);
        if("exam".equals(next.optString("goal"))){
            replan(next);
        }else{
            set(state,"profile",Planner.config(bank,next));
            if(bank!=null&&authStore!=null)authStore.recordProfileChange(courseId(),System.currentTimeMillis());
            save();Notifier.syncSchedules(this);home(0);
        }
    }
    void setPlanGoalQuick(String goal,String optionalIsoDate){
        JSONObject next;
        try{next=new JSONObject(profile().toString());}catch(Exception e){next=new JSONObject();}
        set(next,"goal",goal);
        if(optionalIsoDate!=null)set(next,"date",optionalIsoDate);
        replan(next);
    }
    float lastTouchX(){return root==null?.5f:root.lastTouchX();}
    float lastTouchY(){return root==null?.5f:root.lastTouchY();}
    void save(){
        if(progress==null||state==null)return;
        if(bank!=null&&authStore!=null)authStore.markDirty(courseId());
        saveDirty=true;
        handler.removeCallbacks(saveTask);
        handler.postDelayed(saveTask,SAVE_DEBOUNCE_MS);
    }
    void flushSave(){dispatchSave(true);}
    boolean hasPendingSave(){return saveDirty;}
    long saveCommitCount(){return saveCommits.get();}
    private void dispatchSave(boolean sync){
        handler.removeCallbacks(saveTask);
        final SharedPreferences target=progress;
        final String snapshot=(saveDirty&&target!=null&&state!=null)?state.toString():null;
        if(snapshot!=null)saveDirty=false;
        if(saveWorker.isShutdown()){
            if(snapshot!=null){target.edit().putString("state",snapshot).commit();saveCommits.incrementAndGet();}
            return;
        }
        Runnable write=snapshot==null?()->{}:()->{
            target.edit().putString("state",snapshot).commit();
            saveCommits.incrementAndGet();
        };
        if(!sync){
            if(snapshot!=null)saveWorker.execute(write);
            return;
        }
        try{saveWorker.submit(write).get(3,TimeUnit.SECONDS);}
        catch(Exception e){
            if(snapshot!=null){target.edit().putString("state",snapshot).commit();saveCommits.incrementAndGet();}
        }
    }
    boolean isStudyingSessionActive(){return practice!=null||learning!=null;}
    void applyCloudUpdatedBank(String cid,JSONObject updatedBank){
        if(bank==null||updatedBank==null||!cid.equals(courseId())||isStudyingSessionActive())return;
        bank=updatedBank;
        lookup.clear();
        for(String k:new String[]{"cards","quiz"}){
            JSONArray list=arr(bank,k);
            for(int i=0;i<list.length();i++){JSONObject q=list.optJSONObject(i);if(q!=null)lookup.put(q.optString("id"),q);}
        }
        termIndex=TermIndex.build(bank);
        if(prefs!=null)prefs.edit().putString("course."+cid,bank.optString("title",cid)).apply();
        tabs=null;
        if(stack.isEmpty())display(tabRoot(),0);
    }
    void applyCloudImagesReady(String cid,JSONObject imageIndex){
        if(bank!=null&&cid!=null&&cid.equals(courseId())&&imageIndex!=null&&imageIndex.length()>0){
            set(bank,"imageIndex",imageIndex);
        }
        if(!isStudyingSessionActive())tabs=null;
    }
    void applyCloudMergedState(String cid,JSONObject mergedState){
        if(bank==null||mergedState==null||!cid.equals(courseId())||isStudyingSessionActive())return;
        state=mergedState;
        for(String k:new String[]{"records","days","completedDays","sets","notes","timing","wrongBook"})set(state,k,obj(state,k));
        set(state,"profile",Planner.config(bank,state.optJSONObject("profile")));
        Planner.seedWrongBook(state,lookup.keySet(),System.currentTimeMillis());
        if(!today().equals(state.optString("date"))||plan()==null||!today().equals(plan().optString("date"))||plan().optInt("v")<2){
            date=today();
            set(state,"date",date);
            set(state,"today",Planner.build(bank,state,System.currentTimeMillis(),new JSONArray()));
        }
        flushSave();
        Notifier.syncSchedules(this);
        tabs=null;
        if(stack.isEmpty())display(tabRoot(),0);
    }
    void restore(JSONObject replacement){
        state=replacement;
        for(String k:new String[]{"records","days","completedDays","sets","notes","timing","wrongBook"})set(state,k,obj(state,k));
        Planner.seedWrongBook(state,lookup.keySet(),System.currentTimeMillis());
        if(bank!=null&&authStore!=null)authStore.touchAllMetaForImport(courseId(),replacement,System.currentTimeMillis());
        prepare();flushSave();Notifier.syncSchedules(this);home(0);toast("已导入这门课的学习记录");
    }
    boolean wrongAutoRemove(){return prefs==null||prefs.getBoolean("wrongAutoRemove",true);}
    int setWrongAutoRemove(boolean on){
        if(prefs!=null)prefs.edit().putBoolean("wrongAutoRemove",on).apply();
        int pruned=0;
        if(on&&state!=null){
            pruned=Planner.pruneMasteredWrong(state);
            tabs=null;
            save();
        }
        return pruned;
    }
    JSONObject wrongBook(){return Planner.wrongBook(state);}
    List<String> activeWrongIds(){return state==null?Collections.emptyList():Planner.wrongIds(state,lookup.keySet(),false,false);}
    void removeWrong(String id){
        if(Planner.removeWrong(state,id)){tabs=null;save();}
    }
    void resetWrong(String id){
        Planner.resetWrongItem(state,id,System.currentTimeMillis());
        tabs=null;save();
    }
    int clearMasteredWrong(){
        int n=Planner.pruneMasteredWrong(state);
        if(n>0){tabs=null;save();}
        return n;
    }
    void recordLearnQuizMiss(String id){
        if(!lookup.containsKey(id))return;
        Planner.updateWrongBook(state,id,0,false,wrongAutoRemove(),System.currentTimeMillis());
        tabs=null;save();
    }
    boolean saved(String id){return strings(arr(state,"saved")).contains(id);}
    void syncFavoriteGlow(boolean saved,boolean burst){
        syncFavoriteGlow(saved,burst,null);
    }
    void syncFavoriteGlow(boolean saved,boolean burst,View starView){
        if(dock!=null)dock.warmNeighbour(saved,burst);
        if(u==null||u.light==null)return;
        float sx=Float.NaN,sy=Float.NaN;
        if(starView!=null&&starView.isAttachedToWindow()&&starView.getWidth()>0&&starView.getHeight()>0){
            int[] pos=new int[2];
            starView.getLocationOnScreen(pos);
            sx=pos[0]+starView.getWidth()*.5f;
            sy=pos[1]+starView.getHeight()*.5f;
        }
        u.light.setStarLight(saved,sx,sy,burst);
    }
    void pulseGlassLight(int tone,View anchor){
        pulseGlassLight(tone,anchor,1);
    }
    void pulseGlassLight(int tone,View anchor,int streak){
        if(u==null||u.light==null||!u.glass||!ValueAnimator.areAnimatorsEnabled())return;
        float dur=tone==EdgeBeam.GREEN?.94f:tone==EdgeBeam.RED?.88f:.86f;
        if(anchor!=null&&anchor.isAttachedToWindow()&&anchor.getWidth()>0&&anchor.getHeight()>0){
            int[] pos=new int[2];
            anchor.getLocationOnScreen(pos);
            u.light.pulseColor(tone,pos[0]+anchor.getWidth()*.5f,pos[1]+anchor.getHeight()*.5f,dur,streak);
            return;
        }
        u.light.pulseColor(tone,Float.NaN,Float.NaN,dur,streak);
        if(anchor!=null){
            // Freshly inflated grade rows have width==0 on the trigger frame; lock exact screen
            // coordinates on the very first layout pass (~4ms later) so the wave radiates cleanly.
            anchor.post(()->{
                if(u!=null&&u.light!=null&&anchor.isAttachedToWindow()&&anchor.getWidth()>0&&anchor.getHeight()>0){
                    int[] pos=new int[2];
                    anchor.getLocationOnScreen(pos);
                    u.light.updatePulseSource(pos[0]+anchor.getWidth()*.5f,pos[1]+anchor.getHeight()*.5f);
                }
            });
        }
    }
    void pulseGlassLightAt(int tone,float screenX,float screenY){
        pulseGlassLightAt(tone,screenX,screenY,1);
    }
    void pulseGlassLightAt(int tone,float screenX,float screenY,int streak){
        if(u==null||u.light==null||!u.glass||!ValueAnimator.areAnimatorsEnabled())return;
        u.light.pulseColor(tone,screenX,screenY,tone==EdgeBeam.GREEN?.94f:tone==EdgeBeam.RED?.88f:.86f,streak);
    }
    void pulseDockEmerald(){
        if(dock!=null)dock.emeraldPulse();
    }
    void pulseDockCrimson(){
        if(dock!=null)dock.crimsonPulse();
    }
    void toggleSaved(String id){
        List<String> saved=strings(arr(state,"saved"));
        boolean nowSaved=!saved.remove(id);
        if(nowSaved)saved.add(id);
        set(state,"saved",new JSONArray(saved));
        if(bank!=null&&authStore!=null)authStore.recordSavedChange(courseId(),id,nowSaved,System.currentTimeMillis());
        save();tabs=null;
    }
    String note(String id){return obj(state,"notes").optString(id,"").trim();}
    void setNote(String id,String text){
        JSONObject notes=obj(state,"notes");
        String val=text==null?"":text.trim();
        if(val.length()>300)val=val.substring(0,300);
        if(val.isEmpty())notes.remove(id);else set(notes,id,val);
        set(state,"notes",notes);
        if(bank!=null&&authStore!=null)authStore.recordNoteChange(courseId(),id,System.currentTimeMillis());
        save();
    }
    List<JSONObject> siblings(JSONObject q){
        String concept=q==null?"":q.optString("concept").trim();
        if(concept.isEmpty())return Collections.emptyList();
        String selfId=q.optString("id");
        List<JSONObject> out=new ArrayList<>();
        for(JSONObject other:lookup.values()){
            if(other.optBoolean("extra"))continue;
            if(selfId.equals(other.optString("id")))continue;
            if(concept.equals(other.optString("concept").trim()))out.add(other);
        }
        out.sort((x,y)->{
            int k=Boolean.compare(y.optBoolean("key"),x.optBoolean("key"));
            return k!=0?k:x.optString("id").compareTo(y.optString("id"));
        });
        return out.size()>6?out.subList(0,6):out;
    }
    void rate(String id,int n){rate(id,n,false,-1);}
    void rate(String id,int n,boolean assisted){rate(id,n,assisted,-1);}
    void rate(String id,int n,boolean assisted,int elapsedSec){
        if(!lookup.containsKey(id))return;
        long time=System.currentTimeMillis();
        JSONObject q=lookup.get(id);
        boolean wasReview=records().has(id);
        int expectedSec=Planner.cost(q,obj(state,"timing"),wasReview);
        set(records(),id,Planner.answer(records().optJSONObject(id),n,time,bank,profile(),assisted,elapsedSec,expectedSec));
        Planner.updateWrongBook(state,id,n,assisted,wrongAutoRemove(),time);
        Planner.updateTiming(obj(state,"timing"),q,wasReview,elapsedSec);
        if(elapsedSec>0&&bank!=null&&authStore!=null)authStore.recordTimingChange(courseId(),time);
        if(n==0)Planner.dampenSiblings(bank,records(),id,time);
        JSONObject days=state.optJSONObject("days"),results=obj(days,date);
        set(results,id,n);set(days,date,results);
        if(!daily)synchronizeDaily(id);
        tabs=null;
    }
    JSONObject recordSnapshot(String id){
        JSONObject r=records().optJSONObject(id);
        if(r==null)return null;
        try{return new JSONObject(r.toString());}catch(Exception e){return null;}
    }
    TermIndex termIndex(){
        if(termIndex==null&&bank!=null)termIndex=TermIndex.build(bank);
        return termIndex;
    }
    void saveActiveSessionDraft(){
        if(practice!=null)saveDraft(practice.draft());
        if(learning!=null&&!learning.isPreview())saveLearnDraft(learning.draft());
    }
    void syncActiveFavoriteGlow(){
        if(practice!=null)practice.syncFavoriteGlow();
        else if(learning!=null)learning.syncFavoriteGlow();
    }
    JSONObject wrongEntrySnapshot(String id){
        JSONObject e=wrongBook().optJSONObject(id);
        if(e==null)return null;
        try{return new JSONObject(e.toString());}catch(Exception ex){return null;}
    }
    void regrade(String id,JSONObject prior,int n){
        regrade(id,prior,wrongEntrySnapshot(id),n);
    }
    void regrade(String id,JSONObject prior,JSONObject priorWrong,int n){
        if(!lookup.containsKey(id))return;
        long time=System.currentTimeMillis();
        set(records(),id,Planner.answer(prior,n,time,bank,profile(),false));
        JSONObject wb=wrongBook();
        if(priorWrong!=null){
            try{wb.put(id,new JSONObject(priorWrong.toString()));}catch(Exception ignored){}
        }else{
            wb.remove(id);
        }
        Planner.updateWrongBook(state,id,n,false,wrongAutoRemove(),time);
        JSONObject days=state.optJSONObject("days"),results=obj(days,date);
        set(results,id,n);set(days,date,results);
        tabs=null;
        save();
    }
    void synchronizeDaily(String id){
        JSONObject d=state.optJSONObject("dailyDraft");if(d==null)return;
        JSONArray queue=arr(d,"queue");
        for(int i=queue.length()-1;i>=0;i--){
            JSONObject turn=queue.optJSONObject(i);
            if(turn!=null&&id.equals(turn.optString("id"))&&turn.optInt("grade",-1)<0&&!turn.optBoolean("repeat")){
                queue.remove(i);set(d,"total",d.optInt("total")-1);
            }
        }
        if(queue.length()==0)state.remove("dailyDraft");
    }
    private boolean allAnswered(JSONArray items){
        if(items.length()==0)return false;
        JSONObject answers=todayAnswers();
        for(int i=0;i<items.length();i++)if(!answers.has(items.optJSONObject(i).optString("id")))return false;
        return true;
    }
    void checkComplete(){
        JSONArray items=arr(plan(),"items");
        if(!allAnswered(items))return;
        JSONObject completed=state.optJSONObject("completedDays");
        JSONObject round=state.optJSONObject("dailyDraft");
        if(round!=null&&!round.optBoolean("complete")){
            if(round.optBoolean("extraPractice"))return;
            JSONArray pending=arr(round,"queue");
            for(int i=0;i<pending.length();i++){
                JSONObject turn=pending.optJSONObject(i);
                if(turn==null||turn.optInt("grade",-1)>=0)continue;
                // Regrading the final correct choice may have added a required retry.
                completed.remove(date);
                return;
            }
        }
        if(completed.has(date))return;
        JSONObject evidence=new JSONObject();set(evidence,"total",items.length());
        set(completed,date,evidence);
        Notifier.cancelStudyReminders(this);
        if(CalendarSync.isActive(this))CalendarSync.syncAsync(this,false);
    }
    void saveDraft(JSONObject draft){
        String key=daily?"dailyDraft":"draft";
        if(draft==null||draft.optBoolean("complete"))state.remove(key);
        else{
            if(daily){
                // Restarting from the summary is optional. Keep it resumable without
                // reopening today's plan or overwriting a separate free-practice draft.
                JSONObject prior=state.optJSONObject(key);
                boolean extra=prior!=null?prior.optBoolean("extraPractice"):
                        state.optJSONObject("completedDays").has(date)&&allAnswered(arr(plan(),"items"));
                if(extra)set(draft,"extraPractice",true);
            }
            set(state,key,draft);
        }
        checkComplete();save();
    }
    void start(List<String> ids,String title){begin(ids,title,false,null);}
    void resume(boolean isDaily){JSONObject d=state.optJSONObject(isDaily?"dailyDraft":"draft");if(d!=null)begin(strings(arr(d,"ids")),d.optString("title"),isDaily,d);}
    String learnMode(){
        if(progress==null)return Planner.LEARN_FULL;
        String mode=progress.getString("learnMode",null);
        if(mode!=null)return Planner.normalizeLearnMode(mode);
        return progress.getBoolean("learnKeyOnly",false)?Planner.LEARN_KEY:Planner.LEARN_FULL;
    }
    void setLearnMode(String mode){
        if(progress==null)return;
        String m=Planner.normalizeLearnMode(mode);
        progress.edit()
                .putString("learnMode",m)
                .putBoolean("learnKeyOnly",Planner.LEARN_KEY.equals(m))
                .apply();
        tabs=null;
    }
    boolean learnKeyOnly(){return Planner.LEARN_KEY.equals(learnMode());}
    void setLearnKeyOnly(boolean on){setLearnMode(on?Planner.LEARN_KEY:Planner.LEARN_FULL);}
    boolean learnIncludeVariants(){return progress!=null&&progress.getBoolean("learnIncludeVariants",false);}
    void setLearnIncludeVariants(boolean on){if(progress!=null)progress.edit().putBoolean("learnIncludeVariants",on).apply();tabs=null;}
    boolean effectiveLearnVariants(String mode){return Planner.LEARN_FULL.equals(Planner.normalizeLearnMode(mode))&&learnIncludeVariants();}
    int lastLearnChapter(){return progress==null?0:progress.getInt("lastLearnChapter",0);}
    void commitLearnedCard(String id,int rating,boolean assisted,boolean hadMiss){
        if(!lookup.containsKey(id))return;
        long time=System.currentTimeMillis();
        set(records(),id,Planner.answerLearned(rating,time,bank,profile(),assisted,hadMiss));
        Planner.updateWrongBook(state,id,hadMiss&&rating==2?1:rating,assisted||hadMiss,wrongAutoRemove(),time);
        JSONObject days=state.optJSONObject("days"),results=obj(days,date);
        int dayRating=hadMiss&&rating==2?1:rating;
        set(results,id,dayRating);set(days,date,results);
        JSONArray todayNew=arr(state,"todayLearned");
        boolean exists=false;
        for(int i=0;i<todayNew.length();i++)if(id.equals(todayNew.optString(i))){exists=true;break;}
        if(!exists){todayNew.put(id);set(state,"todayLearned",todayNew);}
        tabs=null;
        save();
    }
    void commitRollbackCard(String id,int rating,boolean assisted,boolean hadMiss){
        if(!lookup.containsKey(id))return;
        long time=System.currentTimeMillis();
        JSONObject existing=records().optJSONObject(id);
        JSONObject updated=(rating==2&&hadMiss)
                ?Planner.answerLearned(2,time,bank,profile(),true,true)
                :Planner.answer(existing,rating,time,bank,profile(),assisted);
        set(records(),id,updated);
        Planner.updateWrongBook(state,id,hadMiss&&rating==2?1:rating,assisted||hadMiss,wrongAutoRemove(),time);
        JSONObject days=state.optJSONObject("days"),results=obj(days,date);
        int dayRating=hadMiss&&rating==2?1:rating;
        if(results.has(id))dayRating=Math.min(results.optInt(id,2),dayRating);
        set(results,id,dayRating);set(days,date,results);
        tabs=null;
        save();
    }
    void regradeLearnedCard(String id,int rating,boolean assisted,boolean hadMiss){
        commitLearnedCard(id,rating,assisted,hadMiss);
    }
    void commitKnownCard(String id){
        if(!lookup.containsKey(id))return;
        long time=System.currentTimeMillis();
        set(records(),id,Planner.answerKnown(time,bank,profile()));
        JSONObject days=state.optJSONObject("days"),results=obj(days,date);
        set(results,id,2);set(days,date,results);
        tabs=null;
    }
    void onLearnBatchComplete(int chapter,int batchCount){
        if(progress!=null)progress.edit().putInt("lastLearnChapter",chapter).apply();
        state.remove("learnDraft");
        if(arr(plan(),"items").length()==0&&!obj(state,"completedDays").has(date)&&todayAnswers().length()>0){
            JSONObject evidence=new JSONObject();
            set(evidence,"total",Math.max(1,Math.min(batchCount,todayAnswers().length())));
            set(state.optJSONObject("completedDays"),date,evidence);
            Notifier.cancelStudyReminders(this);
            if(CalendarSync.isActive(this))CalendarSync.syncAsync(this,false);
        }
        tabs=null;
        save();
    }
    void saveLearnDraft(JSONObject draft){
        if(draft==null||draft.optBoolean("complete"))state.remove("learnDraft");
        else set(state,"learnDraft",draft);
        save();
    }
    void startLearnBatch(int chapter,boolean keyOnly,List<String> batchIds,JSONObject resumeDraft){
        String mode=keyOnly?Planner.LEARN_KEY:Planner.LEARN_FULL;
        startLearnBatch(chapter,mode,effectiveLearnVariants(mode),batchIds,resumeDraft);
    }
    void startLearnBatch(int chapter,boolean keyOnly,boolean includeVariants,List<String> batchIds,JSONObject resumeDraft){
        startLearnBatch(chapter,keyOnly?Planner.LEARN_KEY:Planner.LEARN_FULL,includeVariants,batchIds,resumeDraft);
    }
    void startLearnBatch(int chapter,String mode,boolean includeVariants,List<String> batchIds,JSONObject resumeDraft){
        if((batchIds==null||batchIds.isEmpty())&&resumeDraft==null){toast("这一章已经学完啦");return;}
        hideKeyboard();
        offsets.push(getOffset());
        parked=null;parkedLearn=null;practice=null;
        String norm=Planner.normalizeLearnMode(mode);
        boolean effVariants=Planner.LEARN_FULL.equals(norm)&&includeVariants;
        learning=new Learn.Session(this,chapter,norm,effVariants,false,batchIds,resumeDraft);
        TabHost host=new TabHost();body=new Motion.Content(this);
        host.addView(body,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        body.addView(learning.view(),MATCH_PARENT,MATCH_PARENT);
        attachDock(host,0);
        learning.syncFavoriteGlow();
        display(host,1);
    }
    void startLearnPreview(int chapter,boolean keyOnly){
        startLearnPreview(chapter,keyOnly?Planner.LEARN_KEY:Planner.LEARN_FULL);
    }
    void startLearnPreview(int chapter,String mode){
        String norm=Planner.normalizeLearnMode(mode);
        boolean effVariants=effectiveLearnVariants(norm);
        List<JSONObject> cards=Planner.chapterCards(bank,chapter,norm,effVariants);
        List<String> ids=new ArrayList<>(cards.size());
        for(JSONObject q:cards)ids.add(q.optString("id"));
        if(ids.isEmpty()){toast("本章暂无可浏览题目");return;}
        hideKeyboard();
        offsets.push(getOffset());
        parked=null;parkedLearn=null;practice=null;
        learning=new Learn.Session(this,chapter,norm,effVariants,true,ids,null);
        TabHost host=new TabHost();body=new Motion.Content(this);
        host.addView(body,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        body.addView(learning.view(),MATCH_PARENT,MATCH_PARENT);
        attachDock(host,0);
        learning.syncFavoriteGlow();
        display(host,1);
    }
    void endLearning(boolean completed){
        if(learning==null)return;
        if(!learning.isPreview()){
            if(completed)saveLearnDraft(null);
            else saveLearnDraft(learning.draft());
        }
        learning=null;parkedLearn=null;tabs=null;syncFavoriteGlow(false,false,null);restorePage();
        if(syncEngine!=null){syncEngine.applyDeferredIfReady();syncEngine.scheduleAutoSync(false);}
    }
    void endLearningToChapters(){
        if(learning==null)return;
        boolean fromChapters=!stack.isEmpty();
        if(!learning.isPreview()){
            if(learning.isComplete())saveLearnDraft(null);
            else saveLearnDraft(learning.draft());
        }
        learning=null;parkedLearn=null;tabs=null;syncFavoriteGlow(false,false,null);
        if(fromChapters){
            restorePage();
        }else{
            hideKeyboard();
            stack.push(()->Learn.chaptersPage(this));
            display(stack.peek().get(),-1);
        }
    }
    void endLearningToHome(){
        if(learning==null)return;
        if(!learning.isPreview())saveLearnDraft(learning.isComplete()?null:learning.draft());
        learning=null;parkedLearn=null;syncFavoriteGlow(false,false,null);home(0);
    }
    void refreshTopPage(){
        if(stack.isEmpty())return;
        display(stack.peek().get(),0);
    }
    void invalidateTabs(){tabs=null;}
    void begin(List<String> ids,String title,boolean isDaily,JSONObject d){
        if(ids.isEmpty()){toast("暂时没有可练习的题目");return;}
        hideKeyboard();
        daily=isDaily;
        offsets.push(getOffset());
        parked=null;parkedLearn=null;learning=null;
        practice=new Practice(this,ids,title,d);
        practice.setActive(resumed);
        TabHost host=new TabHost();body=new Motion.Content(this);
        host.addView(body,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        body.addView(practice.view(),MATCH_PARENT,MATCH_PARENT);
        attachDock(host,0);
        practice.syncFavoriteGlow();
        display(host,1);
    }
    void endPractice(boolean completed){
        if(practice==null)return;
        if(completed)saveDraft(null);else saveDraft(practice.draft());
        practice=null;tabs=null;syncFavoriteGlow(false,false,null);restorePage();
        if(syncEngine!=null){syncEngine.applyDeferredIfReady();syncEngine.scheduleAutoSync(false);}
    }
    void photos(JSONObject q,boolean question){files.photos(q,question);}
    boolean hasPhotos(JSONObject q,boolean question){return !files.photoIds(q,question).isEmpty();}
    void home(int selected){
        practice=null;parked=null;learning=null;parkedLearn=null;stack.clear();offsets.clear();tab=selected;tabs=null;pages=new Pages(this);
        syncFavoriteGlow(false,false,null);
        display(tabRoot(),0);
    }
    private View tabRoot(){
        TabHost host=new TabHost();body=new Motion.Content(this);
        host.addView(body,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        if(tabs==null)tabs=new View[2];
        if(tabs[tab]==null)tabs[tab]=tab==0?pages.home():pages.me();
        View v=tabs[tab];if(v.getParent()!=null)((ViewGroup)v.getParent()).removeView(v);
        v.animate().cancel();v.setAlpha(1);v.setVisibility(View.VISIBLE);v.setTranslationX(0);
        body.addView(v);
        attachDock(host,tab);
        if(parked==null&&parkedLearn==null)warmTabs(host);
        return host;
    }
    // Resolve against the real window (rotation, split-screen), before the
    // first layout. Keep the same dock geometry while a round is parked.
    private final class TabHost extends FrameLayout {
        TabHost(){super(MainActivity.this);}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int w=MeasureSpec.getSize(widthSpec), h=MeasureSpec.getSize(heightSpec);
            if(dock!=null && dock.getParent()==this){
                LayoutParams lp=(LayoutParams)dock.getLayoutParams();
                boolean round=practice!=null||parked!=null||learning!=null||parkedLearn!=null;
                int width=Practice.Page.dockWidth(u,w,round);
                // Only very narrow layouts need to shift the dock left.
                int left=(w-width)/2;
                lp.leftMargin=round?Math.min(left,w-Practice.Page.sideSpace(u)-width):left;
                lp.width=width;
                dock.setVisibility((practice!=null||learning!=null) && Practice.Page.wide(u,w,h)?GONE:VISIBLE);
            }
            super.onMeasure(widthSpec,heightSpec);
        }
    }
    private void attachDock(FrameLayout host,int index){
        // Leave room for the lens to lift and for its rim light to fall off.
        // Keep its touch bounds unchanged, allow the painted glass to protrude.
        host.setClipChildren(false);
        dock=new Motion.Dock(this,index,body);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(WRAP_CONTENT,u.dp(Practice.Page.SIZE),Gravity.LEFT|Gravity.BOTTOM);
        lp.bottomMargin=u.dp(Practice.Page.BOTTOM);host.addView(dock,lp);
    }
    private void warmTabs(FrameLayout host){
        // Pre-layout the second tab while idle so first contact has no view creation.
        FrameLayout owner=body;View[] pool=tabs;
        host.postDelayed(()->{
            if(body!=owner||tabs!=pool||practice!=null||learning!=null||!owner.isAttachedToWindow())return;
            int other=1-tab;
            if(pool[other]!=null)return;
            View v=other==0?pages.home():pages.me();pool[other]=v;
            v.setVisibility(View.INVISIBLE);owner.addView(v);
        },420L);
    }
    void tab(int index){
        if(u!=null&&u.light!=null)u.light.wake();

        if(practice!=null){
            if(index==0)return;
            feedback.stop();
            practice.setActive(false);
            parked=practice;practice=null;
            stack.clear();offsets.clear();tab=0;
            // A grade or favourite invalidates the cached profile. Keep the
            // real round as the outgoing view, even on repeated switches.
            if(tabs==null||tabs[0]!=parked.view()){
                body.finishTab();
                for(int i=body.getChildCount()-1;i>=0;i--)
                    if(body.getChildAt(i)!=parked.view())body.removeViewAt(i);
                tabs=new View[2];
                tabs[0]=parked.view();
            }
        }else if(learning!=null){
            if(index==0)return;
            feedback.stop();
            if(!learning.isPreview())saveLearnDraft(learning.draft());
            parkedLearn=learning;learning=null;
            stack.clear();offsets.clear();tab=0;
            if(tabs==null||tabs[0]!=parkedLearn.view()){
                body.finishTab();
                for(int i=body.getChildCount()-1;i>=0;i--)
                    if(body.getChildAt(i)!=parkedLearn.view())body.removeViewAt(i);
                tabs=new View[2];
                tabs[0]=parkedLearn.view();
            }
        }
        if(index==tab||tabs==null||!stack.isEmpty())return;
        if(index==0&&parked!=null){
            practice=parked;parked=null;offsets.push(0);tabs[0]=practice.view();
            practice.setActive(resumed);
        }else if(index==0&&parkedLearn!=null){
            learning=parkedLearn;parkedLearn=null;offsets.push(0);tabs[0]=learning.view();
        }
        View previous=tabs[tab];
        tab=index;
        if(tabs[tab]==null)tabs[tab]=tab==0?pages.home():pages.me();
        View page=tabs[tab];
        if(page.getParent()!=body){
            if(page.getParent()!=null)((ViewGroup)page.getParent()).removeView(page);
            body.addView(page);
        }
        dock.dirt();
        if(practice!=null)practice.syncFavoriteGlow();
        else if(learning!=null)learning.syncFavoriteGlow();
        else syncFavoriteGlow(false,false,null);
        if(practice!=null||parked!=null||learning!=null||parkedLearn!=null)dock.requestLayout();
        body.select(previous,page,index);
    }
    void display(View content,int direction){
        GlassSelect.dismissActive(this,true);
        if(u!=null&&u.light!=null)u.light.wake();
        feedback.stop();
        if(body!=null)body.finishTab();
        root.present(content,direction);
    }
    static ScrollView scrollerOf(View v){
        if(v instanceof ScrollView)return (ScrollView)v;
        if(v instanceof PageHost)return ((PageHost)v).scroller;
        return null;
    }
    int getOffset(){
        View v=stack.isEmpty()&&tabs!=null?tabs[tab]:root.getChildAt(0);
        ScrollView sv=scrollerOf(v);
        return sv!=null?sv.getScrollY():(v==null?0:v.getScrollY());
    }
    void hideKeyboard(){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(root.getWindowToken(),0);}
    void open(Supplier<View> factory){
        hideKeyboard();offsets.push(getOffset());stack.push(factory);display(factory.get(),1);
    }
    private void restorePage(){
        hideKeyboard();
        int y=offsets.isEmpty()?0:offsets.pop();
        View v=stack.isEmpty()?tabRoot():stack.peek().get();
        display(v,-1);
        ScrollView target=scrollerOf(stack.isEmpty()?tabs[tab]:v);
        if(y!=0&&target!=null)target.post(()->target.scrollTo(0,y));
    }
    @Override public void onBackPressed(){
        if(splash!=null){splash.requestSkip();return;}
        if(GlassSelect.dismissActive(this,false))return;
        if(practice!=null){if(!practice.back())endPractice(practice.draft().optBoolean("complete"));return;}
        if(learning!=null){if(!learning.back())endLearning(learning.isComplete());return;}
        if(!stack.isEmpty()){stack.pop();restorePage();return;}
        if(tab==1){dock.select(0);return;}
        super.onBackPressed();
    }
    LinearLayout page(String title){
        LinearLayout l=u.col();
        u.pad(l,18,76,18,34);
        l.setTag(PAGE_TITLE_TAG,title);
        return l;
    }
    View pageScroll(LinearLayout l){
        Object tag=l.getTag(PAGE_TITLE_TAG);
        if(!(tag instanceof String))return scroll(l);
        return new PageHost(this,l,(String)tag);
    }
    /** Floating Liquid Glass subpage chrome: circular back lens + frosted title capsule over scrolling content. */
    final class PageHost extends FrameLayout {
        final ScrollView scroller;
        private final TopScrim scrim;
        private final HeaderPillDrawable pillBg;
        private final HeaderPillDrawable backBg;
        private final View backFrost;
        private final TextView titlePill;
        private final float fadeDistance;
        private float scrollFraction;
        private final ViewTreeObserver.OnScrollChangedListener scrollListener=this::syncScroll;

        PageHost(MainActivity activity,LinearLayout content,String title){
            super(activity);
            Ui ui=activity.u;
            fadeDistance=Math.max(1f,ui.dp(28));
            scroller=activity.scroll(content);
            addView(scroller,new LayoutParams(MATCH_PARENT,MATCH_PARENT));

            scrim=new TopScrim(ui);
            scrim.setAlpha(0f);
            addView(scrim,new LayoutParams(MATCH_PARENT,ui.dp(98),Gravity.TOP));

            LinearLayout bar=ui.row();
            bar.setClipChildren(false);
            bar.setClipToPadding(false);

            FrameLayout backHost=new FrameLayout(activity);
            backHost.setClipChildren(false);
            backHost.setClipToPadding(false);
            if(ui.glass){
                backFrost=new View(activity);
                backBg=new HeaderPillDrawable(ui);
                backFrost.setBackground(backBg);
                backFrost.setAlpha(0f);
                backHost.addView(backFrost,new LayoutParams(ui.dp(44),ui.dp(44),Gravity.CENTER));
            }else{
                backFrost=null;
                backBg=null;
            }
            FrameLayout back=new FrameLayout(activity);
            back.setContentDescription("返回");
            back.addView(ui.icon("back",ui.ink,20),new LayoutParams(ui.dp(20),ui.dp(20),Gravity.CENTER));
            if(ui.glass){
                Liquid.install(ui,back,ui.surface,Liquid.CLEAR_NEUTRAL,activity::onBackPressed);
            }else{
                back.setBackground(ui.round(ui.surface,22));
                ui.press(back,activity::onBackPressed);
            }
            backHost.addView(back,new LayoutParams(ui.dp(44),ui.dp(44)));
            bar.addView(backHost,new LinearLayout.LayoutParams(ui.dp(44),ui.dp(44)));
            bar.addView(ui.space(10));

            FrameLayout titleWrap=new FrameLayout(activity);
            titleWrap.setClipChildren(false);
            titlePill=ui.text(title,19,ui.ink,true);
            titlePill.setSingleLine();
            titlePill.setEllipsize(android.text.TextUtils.TruncateAt.END);
            titlePill.setGravity(Gravity.CENTER_VERTICAL);
            titlePill.setPivotX(0f);
            ui.pad(titlePill,18,0,18,0);
            if(ui.glass){
                pillBg=new HeaderPillDrawable(ui);
                titlePill.setBackground(pillBg);
                pillBg.bind(titlePill);
                ui.floatView(titlePill,ui.dark?3f:4.5f);
            }else{
                pillBg=null;
                titlePill.setBackground(ui.round(ui.surface,22));
            }
            titleWrap.addView(titlePill,new LayoutParams(WRAP_CONTENT,ui.dp(44),Gravity.START|Gravity.CENTER_VERTICAL));
            bar.addView(titleWrap,new LinearLayout.LayoutParams(0,ui.dp(44),1f));

            LayoutParams barLp=new LayoutParams(MATCH_PARENT,ui.dp(44),Gravity.TOP);
            barLp.leftMargin=ui.dp(18);
            barLp.rightMargin=ui.dp(18);
            barLp.topMargin=ui.dp(12);
            addView(bar,barLp);
            setClipChildren(false);
            if(ui.glass&&ValueAnimator.areAnimatorsEnabled()){
                FrameLight.illuminate(titlePill,ui,true,EdgeBeam.BLUE);
            }
        }
        private void syncScroll(){
            int sy=scroller.getScrollY();
            if(u!=null&&u.light!=null)u.light.onScroll(sy,0);
            float next=Math.max(0f,Math.min(1f,sy/fadeDistance));
            if(Math.abs(next-scrollFraction)<.004f)return;
            scrollFraction=next;
            scrim.setAlpha(next);
            if(pillBg!=null)pillBg.setFraction(next);
            if(backBg!=null)backBg.setFraction(next);
            if(backFrost!=null)backFrost.setAlpha(next*.98f);
            float scale=1f-.035f*next;
            titlePill.setPivotY(titlePill.getHeight()*.5f);
            titlePill.setScaleX(scale);
            titlePill.setScaleY(scale);
        }
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            scroller.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
            syncScroll();
        }
        @Override protected void onDetachedFromWindow(){
            ViewTreeObserver vto=scroller.getViewTreeObserver();
            if(vto.isAlive())vto.removeOnScrollChangedListener(scrollListener);
            super.onDetachedFromWindow();
        }
    }
    private static final class TopScrim extends View {
        private final Ui ui;
        private final Paint paint=new Paint();
        TopScrim(Ui ui){super(ui.c);this.ui=ui;setClickable(false);setFocusable(false);}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
            super.onSizeChanged(w,h,oldw,oldh);
            if(h<=0)return;
            int mid=ui.mix(ui.tint,ui.bg,.35f);
            paint.setShader(ui.glass
                    ? new LinearGradient(0,0,0,h,
                            new int[]{Ui.alpha(ui.tint,ui.dark?250:252),
                                      Ui.alpha(ui.tint,ui.dark?240:244),
                                      Ui.alpha(mid,ui.dark?182:186),
                                      Ui.alpha(mid,0)},
                            new float[]{0f,.48f,.76f,1f},Shader.TileMode.CLAMP)
                    : new LinearGradient(0,0,0,h,
                            new int[]{Ui.alpha(ui.tint,255),
                                      Ui.alpha(ui.tint,248),
                                      Ui.alpha(ui.tint,204),
                                      Ui.alpha(ui.tint,0)},
                            new float[]{0f,.52f,.78f,1f},Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas c){
            c.drawRect(0,0,getWidth(),getHeight(),paint);
        }
    }
    static final class HeaderPillDrawable extends Drawable {
        private final Ui ui;
        private final Paint face=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint caustic=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liveRim=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix causticMat=new Matrix();
        private final Matrix rimMat=new Matrix();
        private final float[] sample=new float[4];
        private final Runnable tick=this::invalidateSelf;
        private LinearGradient causticGrad;
        private RadialGradient liveRimGrad;
        private View host;
        private View.OnAttachStateChangeListener attachListener;
        private float fraction;
        HeaderPillDrawable(Ui ui){
            this.ui=ui;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1f,ui.density*.95f));
            liveRim.setStyle(Paint.Style.STROKE);
            liveRim.setStrokeWidth(Math.max(1f,ui.density*1.15f));
            int hi=ui.dark?0xb8eef6ff:0xeaffffff;
            liveRimGrad=new RadialGradient(0f,0f,1f,hi,hi&0x00ffffff,Shader.TileMode.CLAMP);
            liveRim.setShader(liveRimGrad);
        }
        void bind(View v){
            if(v==null||host==v)return;
            if(host!=null&&attachListener!=null){
                host.removeOnAttachStateChangeListener(attachListener);
                ui.light.unregister(host);
            }
            host=v;
            if(attachListener==null){
                attachListener=new View.OnAttachStateChangeListener(){
                    @Override public void onViewAttachedToWindow(View view){
                        if(ui.glass)ui.light.register(view,tick);
                    }
                    @Override public void onViewDetachedFromWindow(View view){
                        ui.light.unregister(view);
                    }
                };
            }
            v.addOnAttachStateChangeListener(attachListener);
            if(v.isAttachedToWindow()&&ui.glass)ui.light.register(v,tick);
        }
        void setFraction(float f){
            fraction=f;
            invalidateSelf();
        }
        @Override protected void onBoundsChange(Rect b){
            super.onBoundsChange(b);
            if(b.isEmpty())return;
            face.setShader(new LinearGradient(b.left,b.top,b.left,b.bottom,
                    ui.dark?new int[]{0xff282d38,0xff1c202a}:new int[]{0xf2ffffff,0xd8eff6fd,0xe8e8f1fb},
                    ui.dark?null:new float[]{0f,.52f,1f},Shader.TileMode.CLAMP));
            causticGrad=new LinearGradient(b.left,b.top,b.right,b.bottom,
                    ui.dark?new int[]{0x26d8ebff,0x00ffffff,0x1a72b4ff}:new int[]{0xb8ffffff,0x00ffffff,0x4884b8f0},
                    new float[]{0f,.55f,1f},Shader.TileMode.CLAMP);
            caustic.setShader(causticGrad);
            if(!ui.dark)rim.setStrokeWidth(Math.max(1f,ui.density*1.05f));
            rim.setShader(new LinearGradient(b.left,b.top,b.right,b.bottom,
                    ui.dark?new int[]{0x9ee8f2ff,0x3890a8c8,0x78cce4ff}:new int[]{0xffffffff,0x72587aa2,0xe6f4fcff},
                    new float[]{0f,.50f,1f},Shader.TileMode.CLAMP));
        }
        @Override public void draw(Canvas c){
            Rect b=getBounds();
            if(b.isEmpty())return;
            float w=b.width(),h=b.height(),r=h*.5f;
            ui.light.sample(host,sample);
            float dx=sample[0],dy=sample[1],energy=sample[2];
            int baseAlpha=Math.round(212+40*fraction);
            face.setAlpha(baseAlpha);
            c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,face);
            if(causticGrad!=null){
                causticMat.setTranslate(dx*w*.18f,dy*h*.22f);
                causticGrad.setLocalMatrix(causticMat);
            }
            caustic.setAlpha(Math.min(255,Math.round(155+65*fraction+35*energy)));
            c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,caustic);
            float d=rim.getStrokeWidth()*.5f;
            rim.setAlpha(Math.round(175+75*fraction));
            c.drawRoundRect(b.left+d,b.top+d,b.right-d,b.bottom-d,Math.max(0f,r-d),Math.max(0f,r-d),rim);
            if(ui.glass&&ValueAnimator.areAnimatorsEnabled()){
                float ld=liveRim.getStrokeWidth()*.5f;
                float ang=(float)Math.toDegrees(Math.atan2(dy,dx))+90f;
                rimMat.setScale(Math.max(w*.38f,h*.82f),Math.max(h*.34f,14f*ui.density));
                rimMat.postRotate(ang);
                rimMat.postTranslate(b.left+w*.5f+dx*w*.48f,b.top+h*.5f+dy*h*.48f);
                liveRimGrad.setLocalMatrix(rimMat);
                liveRim.setAlpha(Math.min(255,Math.round(255*(.16f+.74f*energy)*(ui.dark?.88f:.96f))));
                c.drawRoundRect(b.left+ld,b.top+ld,b.right-ld,b.bottom-ld,Math.max(0f,r-ld),Math.max(0f,r-ld),liveRim);
                ui.light.drawReactiveGlass(c,host,b.left,b.top,w,h,r,255,false,1.22f);
            }
        }
        @Override public void getOutline(Outline out){
            Rect b=getBounds();
            out.setRoundRect(b,b.height()*.5f);
            out.setAlpha(.55f);
        }
        @Override public void setAlpha(int alpha){}
        @Override public void setColorFilter(ColorFilter cf){}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    ScrollView scroll(LinearLayout l){
        ScrollView v=new ScrollView(this);v.setVerticalScrollBarEnabled(false);v.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        v.setClipToPadding(false);
        v.setOnScrollChangeListener((view,sx,sy,osx,osy)->{if(u!=null&&u.light!=null)u.light.onScroll(sy,sy-osy);});
        v.addView(l,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));return v;
    }
    View questionRow(JSONObject q,String detail){
        return questionRow(q,detail,null,null,null,null);
    }
    View questionRow(JSONObject q,String detail,List<String> highlightTokens,
                     String snippetLabel,String snippetText,
                     Runnable onLongPress){
        LinearLayout r=u.row();u.pad(r,8,13,8,13);
        LinearLayout left=u.col();
        left.addView(u.text(detail,13,u.blue,false));left.addView(u.gap(6));
        String stem=q.optString("stem");
        if(!stem.isEmpty()){left.addView(u.text(stem,14,u.muted,false));left.addView(u.gap(7));}
        String rawQ=q.optString("q").replaceAll("\\{\\{[^}]+\\}\\}","____");
        TextView question=u.text(rawQ,16,u.ink,false);
        if(highlightTokens!=null&&!highlightTokens.isEmpty()){
            applyHighlightSpans(question,highlightTokens,0,u.blue);
        }
        question.setMaxLines(5);question.setEllipsize(android.text.TextUtils.TruncateAt.END);left.addView(question);
        if(snippetText!=null&&!snippetText.isEmpty()){
            left.addView(u.gap(6));
            String prefix=(snippetLabel==null||snippetLabel.isEmpty())?"":(snippetLabel+"：");
            String full=prefix+snippetText;
            TextView snip=u.text(full,13,u.muted,false);
            if(highlightTokens!=null&&!highlightTokens.isEmpty()){
                applyHighlightSpans(snip,highlightTokens,prefix.length(),u.blue);
            }
            snip.setMaxLines(2);snip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            left.addView(snip);
        }
        u.weight(r,left);r.addView(u.space(8));r.addView(u.icon("right",u.muted,15));
        Liquid.installGhost(u,r,16,0,2,()->start(Collections.singletonList(q.optString("id")),Planner.label(Planner.kind(q))));
        if(onLongPress!=null){
            r.setLongClickable(true);
            r.setOnLongClickListener(v->{
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                onLongPress.run();
                return true;
            });
        }
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        lp.leftMargin=-u.dp(8);lp.rightMargin=-u.dp(8);
        r.setLayoutParams(lp);
        return r;
    }
    private static void applyHighlightSpans(TextView tv,List<String> tokens,int minOffset,int color){
        if(tokens==null||tokens.isEmpty())return;
        CharSequence rendered=tv.getText();
        if(rendered==null||rendered.length()<=minOffset)return;
        String target=rendered.toString().substring(minOffset);
        List<int[]> ranges=SearchEngine.findHighlightRanges(target,tokens);
        if(ranges.isEmpty())return;
        android.text.SpannableStringBuilder ssb=new android.text.SpannableStringBuilder(rendered);
        int len=ssb.length();
        for(int[] rng:ranges){
            int s=Math.max(minOffset,Math.min(len,rng[0]+minOffset));
            int e=Math.max(s,Math.min(len,rng[1]+minOffset));
            if(e<=s)continue;
            ssb.setSpan(new android.text.style.ForegroundColorSpan(color),s,e,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ssb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),s,e,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        tv.setText(ssb);
    }
}
