package cn.zhifan.nativeapp;

import android.animation.*;
import android.graphics.*;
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
    private float touch=.5f,origin=.5f;
    private ValueAnimator flight;
    private boolean forward;
    private float progress;
    private int oldAccessibility;
    private Runnable completion;
    private final boolean modal;
    RevealHost(MainActivity activity,boolean modal) {
        super(activity);ui=activity.u;this.modal=modal;wave=new WindowWave(ui);
        setClipChildren(true);
    }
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
        fly(direction>0,start,null);
    }
    void openModal(){
        if(enabled()&&isAttachedToWindow())fly(true,0,null);
    }
    void closeModal(Runnable done){
        if(completion!=null)return;
        if(!enabled()||!isAttachedToWindow()||getWidth()==0){done.run();return;}
        float start=flight==null?1:progress;
        finishFlight();
        if(start<.01f){done.run();return;}
        fly(false,start,done);
    }
    private View upper(){return getChildAt(modal||forward?0:1);}
    private void fly(boolean opening,float start,Runnable done){
        forward=opening;progress=start;completion=done;
        if(opening)origin=touch;
        wave.reset();
        ValueAnimator run=ValueAnimator.ofFloat(0,1);
        flight=run;
        // When a cold frame is late, cap the distance travelled in that
        // frame instead of skipping the curved part of the reveal.
        int duration=opening?510:Math.max(90,Math.round(start*365));
        run.setDuration(duration*3L);
        long[] clock={0,0};
        run.setInterpolator(new LinearInterpolator());
        run.addUpdateListener(a->{
            long now=a.getCurrentPlayTime();
            clock[1]+=Math.max(0,Math.min(27,now-clock[0]));clock[0]=now;
            float t=Math.min(1,(float)clock[1]/duration);
            progress=opening?t:start*(1-t);
            if(t>=1)finishFlight();else invalidate();
        });
        run.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){if(a==flight)finishFlight();}
        });
        run.start();
    }
    private void finishFlight(){
        if(flight==null)return;
        ValueAnimator prev=flight;flight=null;
        prev.removeAllListeners();prev.removeAllUpdateListeners();prev.cancel();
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
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
            touch=Math.max(.18f,Math.min(.82f,e.getY()/Math.max(1,getHeight())));
            if(flight!=null)finishFlight();
        }
        return super.dispatchTouchEvent(e);
    }
    @Override protected void onDetachedFromWindow(){
        completion=null;finishFlight();wave.release();super.onDetachedFromWindow();
    }
    @Override protected void dispatchDraw(Canvas c){
        if(flight==null){super.dispatchDraw(c);return;}
        float t=progress,w=getWidth(),h=getHeight();
        if(w<=0||h<=0)return;
        long time=getDrawingTime();
        if(!modal)drawChild(c,getChildAt(forward?1:0),time);
        View face=upper();
        wave.prepare(face,t);
        if(t<=.001f)return;
        wave.layout(t,w,h,origin);
        c.save();
        wave.behind(c,modal);
        if(getBackground()!=null)getBackground().draw(c);
        if(wave.live())drawChild(c,face,time);
        wave.front(c,w,h);
        c.restore();
    }
}
