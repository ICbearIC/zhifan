package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The same card stays readable until release. Only the edge reacts to a drag. */
abstract class QuestionPager extends FrameLayout {
    static class Panel extends LinearLayout {
        final LinearLayout header, footer;
        final ScrollView scroll;
        Panel(Ui ui) {
            super(ui.c);
            setOrientation(VERTICAL);
            header=ui.col();footer=ui.col();
            scroll=new ScrollView(ui.c);
            scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setClipToPadding(false);
            addView(header,MATCH_PARENT,WRAP_CONTENT);
            addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1f));
            addView(footer,MATCH_PARENT,WRAP_CONTENT);
            ui.pad(header,14,7,14,4);
            ui.pad(scroll,16,6,16,14);
            ui.pad(footer,16,0,16,14);
            footer.setClipChildren(false);footer.setClipToPadding(false);
        }
    }

    private final Ui ui;
    private final int slop;
    private final SwipeEdge edge;
    private Refraction refraction;
    private VelocityTracker speed;
    private ValueAnimator afterglow;
    private Panel current;
    private float downX,downY,center,pull,fade;
    private final float[] ocean=new float[8];
    private int pointer=-1,direction,scrollStart;
    private boolean eligible,dragging,committed,interrupted;
    private final Runnable discardSnapshots=()->{
        if(refraction!=null&&!committed)refraction.release();
    };

    QuestionPager(Ui ui){
        super(ui.c);
        this.ui=ui;
        edge=new SwipeEdge(ui);
        slop=Math.max(ui.dp(7),ViewConfiguration.get(ui.c).getScaledTouchSlop());
    }

    abstract boolean allowed(int direction);
    abstract boolean useWave(int direction);
    abstract void advance(int direction);
    abstract void onSettled();

    boolean inTransition(){return committed;}

    // A DOWN on the outgoing image can dismiss the wave, but must never
    // become a click on the already-bound question (including its star).
    boolean settleWave(){
        if(!committed)return false;
        finish();
        return true;
    }

    void display(Panel page){
        finish();
        removeAllViews();
        current=page;
        addView(page,MATCH_PARENT,MATCH_PARENT);
    }
    private void releasePointer(){
        if(speed!=null){speed.recycle();speed=null;}
        eligible=dragging=false;pointer=-1;
    }
    private void finish(){
        releasePointer();
        if(afterglow!=null)afterglow.cancel();
        direction=0;pull=fade=0;committed=false;
        clearLight();
    }
    private void clearLight(){
        edge.clear();
        if(refraction!=null){
            refraction.invalidate();
            removeCallbacks(discardSnapshots);
            // Retain only small buffers for an immediate reverse swipe. Content
            // is never reused: both faces are drawn again on every new wave.
            if(refraction.bytes()>16*1024*1024)refraction.release();
            else if(refraction.bytes()>0)postDelayed(discardSnapshots,1500);
        }
        invalidate();
    }
    private void dispose(){
        finish();
        removeCallbacks(discardSnapshots);
        if(refraction!=null)refraction.release();
    }
    private void paintEdge(){
        edge.show(this,direction,center,pull,fade,committed);
        if(committed)invalidate();
    }
    @Override protected void onDetachedFromWindow(){
        dispose();super.onDetachedFromWindow();
    }
    @Override protected void onVisibilityChanged(View changed,int visibility){
        super.onVisibilityChanged(changed,visibility);
        if(visibility!=VISIBLE&&current!=null)dispose();
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        super.onSizeChanged(w,h,ow,oh);
        if(ow>0&&oh>0&&(w!=ow||h!=oh))dispose();
    }

    // Interception cancels a pending option or cloze click. Track before the
    // intercepting MOVE, since Android delivers that event as CANCEL to the child.
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            interrupted=committed;
            if(afterglow!=null||pointer!=-1)finish();
            // A completed fade must not suppress the next drag. This also
            // covers a cancelled short stroke followed by a full-length one.
            fade=0;
            downX=e.getX();downY=e.getY();
            eligible=current!=null && downY>=current.scroll.getTop() && downY<current.scroll.getBottom();
            if(eligible){
                pointer=e.getPointerId(0);
                scrollStart=current.scroll.getScrollY();
                speed=VelocityTracker.obtain();
            }
        }
        if(speed!=null)speed.addMovement(e);
        boolean handled=super.dispatchTouchEvent(e);
        if(pointer<0)return handled;
        int i=e.findPointerIndex(pointer);
        if(i<0||action==MotionEvent.ACTION_CANCEL||e.getPointerCount()!=1){
            if(dragging)release(false);else releasePointer();
            return handled;
        }
        if(dragging){
            float dx=e.getX(i)-downX;
            if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP)
                drag(dx,e.getY(i));
            if(action==MotionEvent.ACTION_UP){
                speed.computeCurrentVelocity(1000,ui.dp(6000));
                float vx=speed.getXVelocity(pointer);
                float toward=Math.signum(dx)*vx;
                float distance=Math.abs(dx);
                boolean flick=toward>=ui.dp(740)&&distance>=Math.max(3*slop,ui.dp(34));
                boolean far=distance>=limit();
                boolean across=distance>Math.abs(e.getY(i)-downY)*1.28f;
                release(direction!=0&&across&&(flick||far&&toward>-ui.dp(650)));
            }
            return true;
        }
        if(action==MotionEvent.ACTION_UP)releasePointer();
        return handled;
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if(interrupted&&e.getActionMasked()==MotionEvent.ACTION_DOWN)return true;
        if(dragging)return true;
        if(!eligible||e.getActionMasked()!=MotionEvent.ACTION_MOVE||e.getPointerCount()!=1)return false;
        float dx=Math.abs(e.getX()-downX),dy=Math.abs(e.getY()-downY);
        if(Math.abs(current.scroll.getScrollY()-scrollStart)>slop||dy>slop&&dy*1.28f>=dx){
            eligible=false;return false;
        }
        if(dx>slop&&dx>dy*1.28f){
            dragging=true;
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        }
        return dragging;
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        // The empty area under a short card is also a valid drag surface.
        if(eligible&&!dragging)onInterceptTouchEvent(e);
        return interrupted||dragging||eligible||super.onTouchEvent(e);
    }

    private float limit(){
        return Math.max(ui.dp(52),Math.min(ui.dp(90),(getWidth()-ui.dp(32))*.16f));
    }
    private void drag(float dx,float y){
        int dir=dx<0?1:dx>0?-1:0;
        direction=dir!=0&&allowed(dir)?dir:0;
        float distance=Math.abs(dx);
        // Crossing the commit threshold is only the first part of the
        // charge. A longer stroke must still build a brighter, wider pool.
        pull=0;
        if(ui.glass&&ValueAnimator.areAnimatorsEnabled()&&direction!=0){
            float start=slop*.5f;
            float reach=Math.max(limit()*1.55f,getWidth()*.60f);
            pull=.60f*Liquid.smooth((distance-start)/(limit()-start))
                    +.40f*Liquid.smooth((distance-start)/(reach-start));
        }
        center=y;
        paintEdge();
    }
    private void release(boolean accept){
        // Capture the outgoing panel before replacing it so the undulating
        // ocean wave itself transforms Old -> New rather than swapping first.
        int dir=direction;
        // A summary has its own live card and badge entrance. Never snapshot
        // it while transparent, or spend a frame capturing an unused panel.
        float amount=accept&&!useWave(dir)?0f:pull;
        Bitmap oldSnap=null;
        if(accept&&amount>0&&ui.glass&&ValueAnimator.areAnimatorsEnabled()&&getWidth()>1&&getHeight()>1){
            if(refraction==null)refraction=new Refraction();
            oldSnap=refraction.captureOld(this,getWidth(),getHeight());
            if(oldSnap==null)amount=0f;
        }
        releasePointer();
        if(accept)advance(dir);
        if(amount<=0||!ValueAnimator.areAnimatorsEnabled()){
            if(oldSnap!=null&&!oldSnap.isRecycled())oldSnap.recycle();
            finish();
            if(accept)onSettled();
            return;
        }
        if(oldSnap!=null)refraction.snapOld=oldSnap;
        direction=dir;committed=accept;pull=amount;fade=accept?.006f:0f;
        ValueAnimator run=ValueAnimator.ofFloat(0,1);
        afterglow=run;
        run.setDuration(accept?680:155);
        run.setInterpolator(new LinearInterpolator());
        run.addUpdateListener(a->{float f=a.getAnimatedFraction();fade=accept&&f<.001f?.001f:f;paintEdge();});
        run.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                if(afterglow==a){
                    afterglow=null;direction=0;pull=fade=0;committed=false;clearLight();
                    if(accept)onSettled();
                }
            }
        });
        if(accept)paintEdge();
        run.start();
    }

    @Override protected void dispatchDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        if(w<2||h<2||!edge.sampleChordWave(w,h,ocean)){
            super.dispatchDraw(c);
            return;
        }
        if(refraction==null)refraction=new Refraction();
        if(!refraction.ensure(this,w,h)){
            float strength=edge.bend();
            c.save();
            c.scale(1+.006f*strength,1+.004f*strength,w*.5f,h*.5f);
            super.dispatchDraw(c);
            c.restore();
            return;
        }
        refraction.draw(c,w,h,ocean,ui.density,ui.dark);
    }

    /** 2D ocean-wave liquid distortion mesh with Old->New per-vertex reveal and
     * RGB chromatic dispersion spanning the chord between the two splitting edge lights. */
    private static final class Refraction {
        private static final int COLS=26,ROWS=40;
        private static final int VERTS=(COLS+1)*(ROWS+1);
        private final float[] mesh=new float[VERTS*2];
        private final float[] meshR=new float[VERTS*2];
        private final float[] meshB=new float[VERTS*2];
        private final int[] colorsOld=new int[VERTS];
        private final int[] colorsNew=new int[VERTS];
        private final int[] colorsR=new int[VERTS];
        private final int[] colorsB=new int[VERTS];
        private final Paint meshPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Paint dispDark=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Paint dispLight=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private Bitmap snapOld,snapNew;
        private int capW,capH;
        private boolean failed;

        Refraction(){
            dispDark.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        }

        Bitmap captureOld(QuestionPager pager,int w,int h){
            Bitmap buffer=snapOld;
            snapOld=null; // display() may release the previous pair during advance().
            return capture(pager,w,h,buffer);
        }

        private static Bitmap capture(QuestionPager pager,int w,int h,Bitmap buffer){
            float scale=Math.min(1f,2400f/Math.max(w,h));
            int bw=Math.max(2,Math.round(w*scale)),bh=Math.max(2,Math.round(h*scale));
            try{
                if(buffer!=null&&buffer.getWidth()==bw&&buffer.getHeight()==bh){
                    buffer.eraseColor(Color.TRANSPARENT);
                }else{
                    if(buffer!=null)buffer.recycle();
                    buffer=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);
                }
                Canvas sc=new Canvas(buffer);
                sc.scale(bw/(float)w,bh/(float)h);
                drawElevationShadows(sc,pager,pager.ui.dark);
                pager.drawPanelDirect(sc);
                return buffer;
            }catch(IllegalArgumentException|OutOfMemoryError ex){
                if(buffer!=null&&!buffer.isRecycled())buffer.recycle();
                return null;
            }
        }

        private static void drawElevationShadows(Canvas c,ViewGroup root,boolean dark){
            Paint sp=new Paint(Paint.ANTI_ALIAS_FLAG);
            RectF rect=new RectF();
            walkShadows(c,root,0f,0f,dark,sp,rect);
        }

        private static void walkShadows(Canvas c,ViewGroup group,float ox,float oy,
                                        boolean dark,Paint sp,RectF rect){
            for(int i=0;i<group.getChildCount();i++){
                View v=group.getChildAt(i);
                if(v.getVisibility()!=View.VISIBLE||v.getAlpha()<=.02f)continue;
                int vw=v.getWidth(),vh=v.getHeight();
                if(vw<=0||vh<=0)continue;
                float x=ox+v.getLeft()+v.getTranslationX();
                float y=oy+v.getTop()+v.getTranslationY();
                float elev=v.getElevation()+v.getTranslationZ();
                if(elev>.5f){
                    Drawable bg=v.getBackground();
                    float r;
                    if(bg instanceof GradientDrawable){
                        r=((GradientDrawable)bg).getCornerRadius();
                    }else{
                        r=Math.min(vw,vh)*.5f;
                    }
                    float outAlpha=(bg instanceof Liquid?.48f:.73f)*v.getAlpha();
                    int ambA=Math.round((dark?14f:6f)*outAlpha);
                    if(ambA>0){
                        rect.set(x,y,x+vw,y+vh);
                        sp.setColor(Ui.alpha(0x304056,ambA));
                        sp.setMaskFilter(new BlurMaskFilter(Math.max(1f,elev*1.15f),BlurMaskFilter.Blur.NORMAL));
                        c.drawRoundRect(rect,r,r,sp);
                    }
                    int spotA=Math.round((dark?36f:16f)*outAlpha);
                    if(spotA>0){
                        float dy=elev*.52f;
                        rect.set(x,y+dy,x+vw,y+vh+dy);
                        sp.setColor(Ui.alpha(0x3a5269,spotA));
                        sp.setMaskFilter(new BlurMaskFilter(Math.max(1f,elev*1.65f),BlurMaskFilter.Blur.NORMAL));
                        c.drawRoundRect(rect,r,r,sp);
                    }
                    sp.setMaskFilter(null);
                }
                if(v instanceof ViewGroup){
                    boolean clip=v instanceof ScrollView;
                    if(clip){
                        c.save();
                        c.clipRect(x,y,x+vw,y+vh);
                    }
                    walkShadows(c,(ViewGroup)v,x-v.getScrollX(),y-v.getScrollY(),dark,sp,rect);
                    if(clip)c.restore();
                }
            }
        }

        int bytes(){
            return (snapOld==null?0:snapOld.getAllocationByteCount())
                    +(snapNew==null?0:snapNew.getAllocationByteCount());
        }

        void invalidate(){
            capW=capH=0;
            failed=false;
        }

        void release(){
            if(snapOld!=null)snapOld.recycle();
            if(snapNew!=null)snapNew.recycle();
            snapOld=snapNew=null;
            invalidate();
        }

        boolean ensure(QuestionPager pager,int w,int h){
            if(failed)return false;
            float scale=Math.min(1f,2400f/Math.max(w,h));
            int bw=Math.max(2,Math.round(w*scale)),bh=Math.max(2,Math.round(h*scale));
            if(snapNew!=null&&!snapNew.isRecycled()&&capW==bw&&capH==bh)return true;
            invalidate();
            snapNew=capture(pager,w,h,snapNew);
            if(snapNew==null){failed=true;return false;}
            capW=snapNew.getWidth();
            capH=snapNew.getHeight();
            return true;
        }

        void draw(Canvas c,int w,int h,float[] chord,float dp,boolean dark){
            float ax=chord[0],ay=chord[1],bx=chord[2],by=chord[3];
            float nSign=chord[4],fade=chord[5],edgeBias=chord[6],power=chord[7];
            float cdx=bx-ax,cdy=by-ay;
            float chordLen=(float)Math.sqrt(cdx*cdx+cdy*cdy);
            float tx,ty;
            if(chordLen<1f){
                tx=0f;ty=1f;
            }else{
                tx=cdx/chordLen;ty=cdy/chordLen;
            }
            float nx=nSign*ty,ny=-nSign*tx;
            float invL=chordLen<1f?0f:1f/chordLen;
            float sigma=64f*dp;
            float invS2=1f/(sigma*sigma);
            float pinSpan=12f*dp;
            float revealSpan=16f*dp;
            float du=.015f;
            float invSlopeDen=1f/(2f*du*Math.max(1f,chordLen));
            float redPeak=dark?64f:32f;
            float bluePeak=dark?72f:36f;
            boolean hasOld=snapOld!=null&&!snapOld.isRecycled();
            boolean doDisp=power>.05f;
            int k=0,v=0;
            for(int j=0;j<=ROWS;j++){
                float vy=h*(j/(float)ROWS);
                float pinY=WindowWave.ramp(Math.min(vy,h-vy),0f,pinSpan);
                for(int i=0;i<=COLS;i++){
                    float vx=w*(i/(float)COLS);
                    float pin=pinY*WindowWave.ramp(Math.min(vx,w-vx),0f,pinSpan);
                    float rx=vx-ax,ry=vy-ay;
                    float u=chordLen<1f?.5f:(rx*tx+ry*ty)*invL;
                    float dPerp=rx*nx+ry*ny;
                    float wOff=SwipeEdge.oceanOffset(u,chordLen,fade,dp)+edgeBias;
                    float d=dPerp-wOff;
                    float reveal=WindowWave.ramp(-d,-revealSpan,revealSpan);
                    float dx=0f,dy=0f,split=0f,env=0f;
                    float wnx=nx,wny=ny;
                    if(pin>.001f){
                        float g=(float)Math.exp(-d*d*invS2);
                        if(g>.003f){
                            float wPrev=SwipeEdge.oceanOffset(u-du,chordLen,fade,dp);
                            float wNext=SwipeEdge.oceanOffset(u+du,chordLen,fade,dp);
                            float slope=(wNext-wPrev)*invSlopeDen;
                            float invNLen=1f/(float)Math.sqrt(1f+slope*slope);
                            wnx=(nx-slope*tx)*invNLen;
                            wny=(ny-slope*ty)*invNLen;
                            float uNorm=d/sigma;
                            float dispN=power*g*(5.2f*dp-3.6f*dp*uNorm);
                            float heave=power*g*(2.0f*dp)*(float)Math.sin(1.85*Math.PI*u-3.4*fade);
                            dx=(wnx*dispN+tx*heave)*pin;
                            dy=(wny*dispN+ty*heave)*pin;
                            if(doDisp&&g>.01f){
                                env=power*g*pin;
                                split=2.0f*dp*env;
                            }
                        }
                    }
                    float bxOut=vx+dx,byOut=vy+dy;
                    mesh[k]=bxOut;
                    mesh[k+1]=byOut;
                    if(hasOld){
                        colorsOld[v]=Ui.alpha(0xffffff,Math.round(255f*(1f-reveal*reveal)));
                        colorsNew[v]=Ui.alpha(0xffffff,Math.round(255f*reveal));
                    }
                    if(doDisp){
                        meshR[k]=bxOut+wnx*split;
                        meshR[k+1]=byOut+wny*split;
                        meshB[k]=bxOut-wnx*split;
                        meshB[k+1]=byOut-wny*split;
                        float rWeight=hasOld?(1f-reveal*.65f):1f;
                        float bWeight=hasOld?(.35f+reveal*.65f):1f;
                        colorsR[v]=env>0f?Ui.alpha(0xffff5088,Math.round(redPeak*env*rWeight)):0;
                        colorsB[v]=env>0f?Ui.alpha(0xff28e4ff,Math.round(bluePeak*env*bWeight)):0;
                    }
                    k+=2;
                    v++;
                }
            }
            if(hasOld){
                c.drawBitmapMesh(snapOld,COLS,ROWS,mesh,0,colorsOld,0,meshPaint);
                c.drawBitmapMesh(snapNew,COLS,ROWS,mesh,0,colorsNew,0,meshPaint);
            }else{
                c.drawBitmapMesh(snapNew,COLS,ROWS,mesh,0,null,0,meshPaint);
            }
            if(doDisp){
                Paint dpPaint=dark?dispDark:dispLight;
                c.drawBitmapMesh(hasOld?snapOld:snapNew,COLS,ROWS,meshR,0,colorsR,0,dpPaint);
                c.drawBitmapMesh(snapNew,COLS,ROWS,meshB,0,colorsB,0,dpPaint);
            }
        }
    }

    private void drawPanelDirect(Canvas c){
        super.dispatchDraw(c);
    }
}
