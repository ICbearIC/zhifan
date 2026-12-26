package cn.zhifan.nativeapp;

import android.animation.*;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

/**
 * Only the leading edge moves. The new page is always child 0, with the
 * previous page temporarily retained for the part still visible underneath.
 * The clipping path, foreground lighting and background dim share one clock.
 */
final class RevealHost extends FrameLayout {
    private final Ui ui;
    private final WindowWave wave;
    private float touchX=.5f,touchY=.5f,originX=.5f,originY=.5f;
    private float downPxX,downPxY,downRawX=.5f,downRawY=.5f;
    private boolean touchDragged;
    private long lastTouchDownMs,lastTouchUpMs,lastTouchCancelMs;
    private ValueAnimator flight;
    private boolean forward;
    private float progress;
    private int oldAccessibility;
    private Runnable completion;
    private final boolean modal;
    private boolean lightSuspended;
    RevealHost(MainActivity activity,boolean modal) {
        super(activity);ui=activity.u;this.modal=modal;wave=new WindowWave(ui);
        setClipChildren(true);
    }
    float lastTouchX(){return touchX;}
    float lastTouchY(){return touchY;}
    void setInitialOrigin(float x,float y){
        touchX=originX=clampOriginX(x);
        touchY=originY=clampOriginY(y);
    }
    private static float clampOriginX(float x){return Math.max(.06f,Math.min(.94f,x));}
    private static float clampOriginY(float y){return Math.max(.06f,Math.min(.94f,y));}
    private boolean enabled(){return ui.glass&&ValueAnimator.areAnimatorsEnabled();}
    private LayoutParams full(){return new LayoutParams(MATCH_PARENT,MATCH_PARENT);}
    void present(View next,int direction){
        boolean reverse=flight!=null&&forward&&direction<0;
        float start=reverse?progress:direction>0?0:1;
        finishFlight();
        if(getChildCount()==0||direction==0||!enabled()||getWidth()==0||start<=.005f&&direction<0){
            removeAllViews();addView(next,full());return;
        }
        View old=getChildAt(0);
        if(old==next)return;
        oldAccessibility=old.getImportantForAccessibility();
        old.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(next,0,full());
        fly(direction>0,start,null,reverse);
    }
    void openModal(){
        if(enabled()&&isAttachedToWindow())fly(true,0,null,false);
    }
    void closeModal(Runnable done){
        if(completion!=null)return;
        if(!enabled()||!isAttachedToWindow()||getWidth()==0){done.run();return;}
        boolean reverse=flight!=null&&forward;
        float start=flight==null?1:progress;
        finishFlight();
        if(start<.01f){done.run();return;}
        fly(false,start,done,reverse);
    }
    private void resolveCloseOrigin(){
        long now=SystemClock.uptimeMillis();
        boolean notCancelled=lastTouchCancelMs<lastTouchDownMs;
        boolean recentTap=!touchDragged&&notCancelled&&(
                (lastTouchUpMs>=lastTouchDownMs&&lastTouchUpMs>0&&now-lastTouchUpMs<=90L)
                ||(lastTouchDownMs>0&&now-lastTouchDownMs<=90L));
        if(recentTap){
            originX=touchX;
            originY=touchY;
        }else if(lastTouchCancelMs>=lastTouchDownMs&&lastTouchCancelMs>0
                &&now-lastTouchCancelMs<=500L&&(downRawX<=.12f||downRawX>=.88f)){
            originX=downRawX<=.12f?.06f:.94f;
            originY=clampOriginY(downRawY);
        }else if(modal){
            originX=.90f;
            originY=.90f;
        }else{
            originX=.08f;
            originY=.08f;
        }
        lastTouchDownMs=lastTouchUpMs=lastTouchCancelMs=0L;
    }
    private void suspendLight(boolean on){
        if(lightSuspended==on||ui.light==null)return;
        lightSuspended=on;
        ui.light.setSuspended(on);
    }
    private View upper(){return getChildAt(modal||forward?0:1);}
    private void fly(boolean opening,float start,Runnable done,boolean reverse){
        forward=opening;progress=start;completion=done;
        if(opening){
            if(!modal){
                originX=touchX;
                originY=touchY;
                lastTouchUpMs=lastTouchCancelMs=0L;
            }
        }else if(!reverse){
            resolveCloseOrigin();
        }
        wave.reset();
        ValueAnimator run=ValueAnimator.ofFloat(0,1);
        flight=run;
        // When a cold frame is late, cap the distance travelled in that
        // frame instead of skipping the curved part of the reveal.
        int duration=opening?490:Math.max(150,Math.round(start*390));
        run.setDuration(duration*3L);
        long[] clock={0,0,0};
        run.setInterpolator(new LinearInterpolator());
        run.addUpdateListener(a->{
            long now=a.getCurrentPlayTime();
            if(clock[2]==0){
                clock[0]=now;clock[1]=0;clock[2]=1;
            }else{
                long cap=opening?27L:30L;
                clock[1]+=Math.max(0,Math.min(cap,now-clock[0]));
                clock[0]=now;
            }
            float t=Math.min(1,(float)clock[1]/duration);
            progress=opening?t:start*(1-t);
            if(t>=1)finishFlight();else invalidate();
        });
        run.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){if(a==flight)finishFlight();}
        });
        suspendLight(true);
        run.start();
    }
    private void finishFlight(){
        if(flight==null){suspendLight(false);return;}
        ValueAnimator prev=flight;flight=null;
        prev.removeAllListeners();prev.removeAllUpdateListeners();prev.cancel();
        suspendLight(false);
        wave.reset();
        if(!modal&&getChildCount()>1){
            View old=getChildAt(1);
            old.setImportantForAccessibility(oldAccessibility);
            removeViewAt(1);
        }
        Runnable end=completion;completion=null;invalidate();
        if(end!=null)end.run();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(completion!=null)return true;
        int action=e.getActionMasked();
        float w=Math.max(1,getWidth()),h=Math.max(1,getHeight());
        if(action==MotionEvent.ACTION_DOWN){
            downPxX=e.getX();
            downPxY=e.getY();
            downRawX=e.getX()/w;
            downRawY=e.getY()/h;
            touchX=clampOriginX(downRawX);
            touchY=clampOriginY(downRawY);
            touchDragged=false;
            lastTouchDownMs=SystemClock.uptimeMillis();
            if(flight!=null)finishFlight();
        }else if(action==MotionEvent.ACTION_MOVE){
            if(!touchDragged&&Math.hypot(e.getX()-downPxX,e.getY()-downPxY)>ui.dp(12)){
                touchDragged=true;
            }
        }else if(action==MotionEvent.ACTION_UP){
            if(!touchDragged){
                touchX=clampOriginX(e.getX()/w);
                touchY=clampOriginY(e.getY()/h);
            }
            lastTouchUpMs=SystemClock.uptimeMillis();
        }else if(action==MotionEvent.ACTION_CANCEL){
            lastTouchCancelMs=SystemClock.uptimeMillis();
        }
        return super.dispatchTouchEvent(e);
    }
    @Override protected void onDetachedFromWindow(){
        completion=null;finishFlight();suspendLight(false);wave.release();super.onDetachedFromWindow();
    }
    @Override protected void dispatchDraw(Canvas c){
        if(flight==null){super.dispatchDraw(c);return;}
        float t=progress,w=getWidth(),h=getHeight();
        if(w<=0||h<=0)return;
        long time=getDrawingTime();
        View face=upper();
        wave.prepare(face,getBackground(),t,forward);
        if(t<=.001f){
            if(!modal)drawChild(c,getChildAt(forward?1:0),time);
            return;
        }
        wave.layout(t,w,h,originX,originY,forward);
        if(!modal){
            View under=getChildAt(forward?1:0);
            float us=forward?1f:wave.underScale();
            if(us<.999f){
                c.save();
                c.scale(us,us,w*.5f,h*.5f);
                drawChild(c,under,time);
                c.restore();
            }else{
                drawChild(c,under,time);
            }
        }
        if(!wave.visible())return;
        int saved=wave.behind(c,modal);
        if(wave.live()){
            if(getBackground()!=null)getBackground().draw(c);
            drawChild(c,face,time);
        }
        wave.front(c,w,h,saved);
    }
}
