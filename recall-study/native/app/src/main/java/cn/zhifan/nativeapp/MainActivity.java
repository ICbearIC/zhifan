package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.app.*;
import android.os.*;
import android.content.*;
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
import java.util.function.Supplier;
import static android.view.ViewGroup.LayoutParams.*;

public final class MainActivity extends Activity {
    Ui u;
    JSONObject bank,state;
    final Map<String,JSONObject> lookup=new LinkedHashMap<>();
    SharedPreferences prefs,progress;
    final AnswerFeedback feedback=new AnswerFeedback(this);
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static boolean coldLaunchShown;
    private FrameLayout stage;
    private RevealHost root;
    private LaunchSplash splash;
    private Motion.Content body;
    private Motion.Dock dock;
    private View[] tabs;
    private int tab;
    private final Deque<Supplier<View>> stack=new ArrayDeque<>();
    private final Deque<Integer> offsets=new ArrayDeque<>();
    private Practice practice,parked;
    private boolean resumed;
    private boolean daily;
    private Pages pages;
    FilesHub files;
    private String date;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable midnight=new Runnable(){public void run(){checkDay();}};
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
        boolean playSplash=b==null&&!coldLaunchShown&&ValueAnimator.areAnimatorsEnabled();
        coldLaunchShown=true;
        if(playSplash&&Build.VERSION.SDK_INT>=31)SplashHandoff.install(this);
        stage=new FrameLayout(this);
        root=new RevealHost(this,false);
        stage.addView(root,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        setContentView(stage);
        files=new FilesHub(this);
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
    static GradientDrawable backdropDrawable(Ui u){
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{u.tint,u.glass?u.mix(u.tint,u.wash,.25f):u.bg,u.glass&&!u.dark?0xffedf1f8:u.bg,u.wash});
        bg.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return bg;
    }
    void colors(){
        // Match platform dialogs and controls to the explicit palette too.
        setTheme(u.dark?android.R.style.Theme_Material_NoActionBar:getApplicationInfo().theme);
        if(Build.VERSION.SDK_INT>=29)root.setForceDarkAllowed(false);
        getWindow().setStatusBarColor(u.tint);getWindow().setNavigationBarColor(u.wash);
        getWindow().getDecorView().setSystemUiVisibility(u.dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        root.setBackground(backdropDrawable(u));
        if(splash!=null)splash.refreshTheme();
    }
    void appearance(int mode,boolean glass){
        if(mode==u.mode&&glass==u.glass)return;
        prefs.edit().putInt("theme",mode).putBoolean("glass",glass).apply();
        applyAppearance(mode,glass,Ui.night(getResources().getConfiguration()));
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        if(u!=null&&u.mode==Ui.SYSTEM&&u.dark!=Ui.night(config))
            applyAppearance(Ui.SYSTEM,u.glass,Ui.night(config));
    }
    private void applyAppearance(int mode,boolean glass,boolean night){
        // Keep the palette object shared by existing page factories and rounds.
        // Redrawing must never change the queue or score an answer.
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
        if(parked!=null)parked.refreshAppearance();
        int y=getOffset();
        tabs=null;
        View page=stack.isEmpty()?tabRoot():stack.peek().get();
        display(page,0);
        View scroller=stack.isEmpty()?tabs[tab]:page;
        if(y!=0)scroller.post(()->scroller.scrollTo(0,y));
    }
    @Override protected void onDestroy(){finishSplash();handler.removeCallbacksAndMessages(null);worker.shutdown();super.onDestroy();}
    @Override public void onResume(){
        super.onResume();resumed=true;checkDay();
        if(practice!=null)practice.setActive(true);
    }
    @Override public void onPause(){
        resumed=false;
        if(practice!=null)practice.setActive(false);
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
        bank=data;
        lookup.clear();
        for(String k:new String[]{"cards","quiz"}){
            JSONArray list=arr(bank,k);
            for(int i=0;i<list.length();i++){JSONObject q=list.optJSONObject(i);lookup.put(q.optString("id"),q);}
        }
        progress=getSharedPreferences("course-"+courseId(),MODE_PRIVATE);
        String stored=progress.getString("state","{}");
        try{state=new JSONObject(stored);}catch(Exception e){
            new GlassSheet(this).setMessage("这份学习记录无法读取，原文件已保留。").setPositiveButton("退出",(d,w)->finish()).setCancelable(false).show();return;
        }
        for(String k:new String[]{"records","days","completedDays","sets","notes","timing"})set(state,k,obj(state,k));
        set(state,"saved",new JSONArray(strings(arr(state,"saved")).stream().filter(lookup::containsKey).collect(java.util.stream.Collectors.toList())));
        set(state,"course",courseId());set(state,"v",1);set(state,"revision",4);set(state,"goal",15);
        set(state,"profile",Planner.config(bank,state.optJSONObject("profile")));
        if(update){
            for(String k:new String[]{"draft","dailyDraft","today"})state.remove(k);
            Iterator<String> keys=records().keys();while(keys.hasNext())if(!lookup.containsKey(keys.next()))keys.remove();
            Iterator<String> noteKeys=obj(state,"notes").keys();while(noteKeys.hasNext())if(!lookup.containsKey(noteKeys.next()))noteKeys.remove();
        }
        prepare();home(0);checkDay();
        if(splash!=null)splash.onContentReady();
    }
    private void prepare(){
        date=today();
        if(!date.equals(state.optString("date"))){
            set(state,"date",date);state.remove("draft");state.remove("dailyDraft");state.remove("today");state.remove("todayMinutes");
        }
        if(plan()==null||!date.equals(plan().optString("date")))set(state,"today",Planner.build(bank,state,System.currentTimeMillis(),new JSONArray()));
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
        checkComplete();save();home(0);
    }
    void save(){progress.edit().putString("state",state.toString()).apply();}
    void restore(JSONObject replacement){
        state=replacement;prepare();home(0);toast("已导入这门课的学习记录");
    }
    boolean saved(String id){return strings(arr(state,"saved")).contains(id);}
    void syncFavoriteGlow(boolean saved,boolean burst){
        if(dock!=null)dock.warmNeighbour(saved,burst);
    }
    void pulseDockEmerald(){
        if(dock!=null)dock.emeraldPulse();
    }
    void toggleSaved(String id){
        List<String> saved=strings(arr(state,"saved"));
        if(!saved.remove(id))saved.add(id);set(state,"saved",new JSONArray(saved));save();tabs=null;
    }
    String note(String id){return obj(state,"notes").optString(id,"").trim();}
    void setNote(String id,String text){
        JSONObject notes=obj(state,"notes");
        String val=text==null?"":text.trim();
        if(val.length()>300)val=val.substring(0,300);
        if(val.isEmpty())notes.remove(id);else set(notes,id,val);
        set(state,"notes",notes);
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
        Planner.updateTiming(obj(state,"timing"),q,wasReview,elapsedSec);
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
    void regrade(String id,JSONObject prior,int n){
        if(!lookup.containsKey(id))return;
        long time=System.currentTimeMillis();
        set(records(),id,Planner.answer(prior,n,time,bank,profile(),false));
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
    void begin(List<String> ids,String title,boolean isDaily,JSONObject d){
        if(ids.isEmpty()){toast("暂时没有可练习的题目");return;}
        hideKeyboard();
        daily=isDaily;
        offsets.push(getOffset());
        parked=null;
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
        practice=null;tabs=null;restorePage();
    }
    void photos(JSONObject q,boolean question){files.photos(q,question);}
    boolean hasPhotos(JSONObject q,boolean question){return !files.photoIds(q,question).isEmpty();}
    void home(int selected){
        practice=null;parked=null;stack.clear();offsets.clear();tab=selected;tabs=null;pages=new Pages(this);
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
        if(parked==null)warmTabs(host);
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
                boolean round=practice!=null||parked!=null;
                int width=Practice.Page.dockWidth(u,w,round);
                // Only very narrow layouts need to shift the dock left.
                int left=(w-width)/2;
                lp.leftMargin=round?Math.min(left,w-Practice.Page.sideSpace(u)-width):left;
                lp.width=width;
                dock.setVisibility(practice!=null && Practice.Page.wide(u,w,h)?GONE:VISIBLE);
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
        host.postOnAnimation(()->{
            if(body!=owner||tabs!=pool||practice!=null||!owner.isAttachedToWindow())return;
            int other=1-tab;
            if(pool[other]!=null)return;
            View v=other==0?pages.home():pages.me();pool[other]=v;
            v.setVisibility(View.INVISIBLE);owner.addView(v);
        });
    }
    void tab(int index){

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
        }
        if(index==tab||tabs==null||!stack.isEmpty())return;
        if(index==0&&parked!=null){
            practice=parked;parked=null;offsets.push(0);tabs[0]=practice.view();
            practice.setActive(resumed);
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
        else if(dock!=null)dock.warmNeighbour(false,false);
        if(practice!=null||parked!=null)dock.requestLayout();
        body.select(previous,page,index);
    }
    void display(View content,int direction){
        feedback.stop();
        if(body!=null)body.finishTab();
        root.present(content,direction);
    }
    int getOffset(){
        View v=stack.isEmpty()&&tabs!=null?tabs[tab]:root.getChildAt(0);
        return v==null?0:v.getScrollY();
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
        View target=stack.isEmpty()?tabs[tab]:v;
        if(y!=0)target.post(()->target.scrollTo(0,y));
    }
    @Override public void onBackPressed(){
        if(splash!=null){splash.requestSkip();return;}
        if(practice!=null){if(!practice.back())endPractice(practice.draft().optBoolean("complete"));return;}
        if(!stack.isEmpty()){stack.pop();restorePage();return;}
        if(tab==1){dock.select(0);return;}
        super.onBackPressed();
    }
    LinearLayout page(String title){
        LinearLayout l=u.col();u.pad(l,18,15,18,34);
        LinearLayout h=u.row();
        FrameLayout back=new FrameLayout(this);back.setBackground(u.round(u.surface,24));back.setContentDescription("返回");
        back.addView(u.icon("back",u.ink,21),new FrameLayout.LayoutParams(u.dp(21),u.dp(21),Gravity.CENTER));
        u.press(back,this::onBackPressed);
        h.addView(back,new LinearLayout.LayoutParams(u.dp(44),u.dp(44)));h.addView(u.space(13));
        u.weight(h,u.text(title,24,u.ink,true));l.addView(h);l.addView(u.gap(20));return l;
    }
    ScrollView scroll(LinearLayout l){
        ScrollView v=new ScrollView(this);v.setVerticalScrollBarEnabled(false);v.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        v.setClipToPadding(false);
        v.addView(l,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));return v;
    }
    View questionRow(JSONObject q,String detail){
        LinearLayout r=u.row();u.pad(r,0,13,0,13);
        LinearLayout left=u.col();
        left.addView(u.text(detail,13,u.blue,false));left.addView(u.gap(6));
        String stem=q.optString("stem");
        if(!stem.isEmpty()){left.addView(u.text(stem,14,u.muted,false));left.addView(u.gap(7));}
        TextView question=u.text(q.optString("q").replaceAll("\\{\\{[^}]+\\}\\}","____"),16,u.ink,false);
        question.setMaxLines(5);question.setEllipsize(android.text.TextUtils.TruncateAt.END);left.addView(question);
        u.weight(r,left);r.addView(u.space(8));r.addView(u.icon("right",u.muted,15));
        u.press(r,()->start(Collections.singletonList(q.optString("id")),Planner.label(Planner.kind(q))));
        return r;
    }
}
