package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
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
            scroll=new FadeScrollView(ui);
            scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setClipToPadding(false);
            scroll.setOnScrollChangeListener((v,sx,sy,osx,osy)->{
                if(ui.light!=null)ui.light.onScroll(sy,sy-osy);
            });
            addView(header,MATCH_PARENT,WRAP_CONTENT);
            addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1f));
            addView(footer,MATCH_PARENT,WRAP_CONTENT);
            ui.pad(header,14,7,14,4);
            ui.pad(scroll,16,6,16,14);
            ui.pad(footer,16,0,16,14);
            footer.setClipChildren(false);footer.setClipToPadding(false);
        }
    }

    /** Hardware DST_OUT alpha-feathered ScrollView: zero overhead on short cards; when a long
     *  card overflows, melts its top/bottom edges smoothly into the live flowing backdrop with
     *  an S-curve feather (zero hard cut line, zero overlap with header or footer). */
    private static final class FadeScrollView extends ScrollView {
        private final float dp;
        private final Paint maskPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix maskMat=new Matrix();
        private final LinearGradient topGrad, botGrad;
        FadeScrollView(Ui ui){
            super(ui.c);
            dp=ui.density;
            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            // Smoothstep 5-stop alpha curve eliminates any visible gradient start seam.
            float[] stops=new float[]{0f,.25f,.50f,.75f,1f};
            topGrad=new LinearGradient(0f,0f,0f,1f,
                    new int[]{0xff000000,0xbc000000,0x5c000000,0x1a000000,0x00000000},
                    stops,Shader.TileMode.CLAMP);
            botGrad=new LinearGradient(0f,0f,0f,1f,
                    new int[]{0x00000000,0x1a000000,0x5c000000,0xbc000000,0xff000000},
                    stops,Shader.TileMode.CLAMP);
        }
        @Override protected void dispatchDraw(Canvas c){
            int w=getWidth(),h=getHeight();
            if(w<=0||h<=0||getChildCount()==0){super.dispatchDraw(c);return;}
            int sy=getScrollY();
            View child=getChildAt(0);
            int maxScroll=child.getBottom()+getPaddingBottom()-h;
            int remain=maxScroll-sy;
            float topFade=sy<=2?0f:Math.min(1f,sy/(22f*dp));
            float botFade=remain<=2?0f:Math.min(1f,remain/(26f*dp));
            if(topFade<=.005f&&botFade<=.005f){
                super.dispatchDraw(c);
                return;
            }
            // Clip vertically to the exact ScrollView viewport while feathering both edges cleanly.
            int layer=c.saveLayer(0f,sy,w,sy+h,null);
            super.dispatchDraw(c);
            if(topFade>.005f){
                float topLen=Math.min(28f*dp,h*.18f);
                maskMat.setScale(1f,topLen);
                maskMat.postTranslate(0f,sy);
                topGrad.setLocalMatrix(maskMat);
                maskPaint.setShader(topGrad);
                maskPaint.setAlpha(Math.round(255f*topFade));
                c.drawRect(0f,sy,w,sy+topLen,maskPaint);
            }
            if(botFade>.005f){
                float botLen=Math.min(54f*dp,h*.28f);
                float y0=sy+h-botLen;
                maskMat.setScale(1f,botLen);
                maskMat.postTranslate(0f,y0);
                botGrad.setLocalMatrix(maskMat);
                maskPaint.setShader(botGrad);
                maskPaint.setAlpha(Math.round(255f*botFade));
                c.drawRect(0f,y0,w,sy+h,maskPaint);
            }
            c.restoreToCount(layer);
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
    private final int[] swipeLoc=new int[2];
    private int pointer=-1,direction,scrollStart;
    private boolean eligible,dragging,committed,interrupted;
    private boolean pullFavEligible,pullFavDragging,pullFavCrossed,pullFavWasSaved;
    private boolean pullConfirmBloom,pullAnimRunning;
    private float pullFavOffset,pullFavRaw,pullProgress,pullOrbAlpha,pullPopRing;
    private long pullLastNs;
    private final int[] pullLoc=new int[2];
    private final Spring pullCardSpring=new Spring();
    private final Spring pullOrbScale=new Spring();
    private final Spring pullStarPop=new Spring();
    private final Choreographer.FrameCallback pullStep=this::stepPullFav;
    private GlassRail pullOrbGlass;
    private boolean pullThemeDark,pullThemeGlass;
    private final Paint pullOrbFlat=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullOrbFlatRim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullRingTrack=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullRingArc=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullRingSheen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullPopPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullStarPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullShadowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullGlowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pullInnerPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pullArcRect=new RectF();
    private final Path pullStarPath=new Path();
    private final Matrix pullMat=new Matrix();
    private RadialGradient pullGlowGrad;
    private RadialGradient pullShadowGrad;
    private RadialGradient pullInnerGoldGrad;
    private RadialGradient pullInnerSpecGrad;
    private final Runnable discardSnapshots=()->{
        if(refraction!=null&&!committed)refraction.release();
    };

    private void syncPullTheme(){
        if(pullGlowGrad!=null&&pullThemeDark==ui.dark&&pullThemeGlass==ui.glass)return;
        pullThemeDark=ui.dark;
        pullThemeGlass=ui.glass;
        pullOrbGlass=ui.glass?new GlassRail(ui,false):null;
        int orbSize=ui.dp(48);
        if(pullOrbGlass!=null)pullOrbGlass.setBounds(0,0,orbSize,orbSize);
        pullOrbFlat.setColor(ui.surface);
        pullOrbFlatRim.setColor(ui.line);
        pullGlowGrad=new RadialGradient(0f,0f,1f,
                new int[]{ui.dark?0x40ffe066:0x36ffca28,ui.dark?0x16ffcc29:0x12ffbe0b,0x00ffc400},
                new float[]{0f,.46f,1f},Shader.TileMode.CLAMP);
        pullGlowPaint.setShader(pullGlowGrad);
        pullShadowGrad=new RadialGradient(0f,0f,1f,
                new int[]{ui.dark?0x72000000:0x38283c54,ui.dark?0x22000000:0x12283c54,0x00000000},
                new float[]{0f,.52f,1f},Shader.TileMode.CLAMP);
        pullShadowPaint.setShader(pullShadowGrad);
        pullInnerGoldGrad=new RadialGradient(0f,0f,1f,
                new int[]{ui.dark?0x58ffe47a:0x52ffd23f,ui.dark?0x22ffcb2b:0x20ffc414,0x00ffc400},
                new float[]{0f,.52f,1f},Shader.TileMode.CLAMP);
        pullInnerSpecGrad=new RadialGradient(0f,0f,1f,
                new int[]{ui.dark?0x44ffffff:0x82ffffff,0x00ffffff},
                new float[]{0f,1f},Shader.TileMode.CLAMP);
    }

    QuestionPager(Ui ui){
        super(ui.c);
        this.ui=ui;
        edge=new SwipeEdge(ui);
        slop=Math.max(ui.dp(7),ViewConfiguration.get(ui.c).getScaledTouchSlop());
        pullOrbFlatRim.setStyle(Paint.Style.STROKE);
        pullOrbFlatRim.setStrokeWidth(Math.max(1f,ui.density*1.0f));
        pullRingTrack.setStyle(Paint.Style.STROKE);
        pullRingTrack.setStrokeWidth(Math.max(1.2f,ui.density*1.5f));
        pullRingTrack.setStrokeCap(Paint.Cap.ROUND);
        pullRingArc.setStyle(Paint.Style.STROKE);
        pullRingArc.setStrokeWidth(Math.max(1.6f,ui.density*2.1f));
        pullRingArc.setStrokeCap(Paint.Cap.ROUND);
        pullRingSheen.setStyle(Paint.Style.STROKE);
        pullRingSheen.setStrokeWidth(Math.max(0.8f,ui.density*0.8f));
        pullRingSheen.setStrokeCap(Paint.Cap.ROUND);
        pullPopPaint.setStyle(Paint.Style.STROKE);
        pullPopPaint.setStrokeWidth(Math.max(1f,ui.density*1.6f));
        pullStarPaint.setStrokeCap(Paint.Cap.ROUND);
        pullStarPaint.setStrokeJoin(Paint.Join.ROUND);
        pullStarPop.snap(1);
        syncPullTheme();
    }

    abstract boolean allowed(int direction);
    abstract boolean useWave(int direction);
    abstract void advance(int direction);
    abstract void onSettled();
    boolean canPullFavorite(){return false;}
    boolean isCurrentFavorited(){return false;}
    void onPullFavorite(float srcScreenX,float srcScreenY){}

    private float pullFavThreshold(){return ui.dp(74);}
    private float pullFavMax(){return ui.dp(92);}
    private float pullOrbCenterY(){
        float top=current==null?0f:current.scroll.getTop();
        return top+Math.max(ui.dp(10),pullFavOffset*.52f);
    }
    private View pullTarget(){
        return current!=null&&current.scroll.getChildCount()>0?current.scroll.getChildAt(0):null;
    }
    private void stopPullLoop(){
        if(pullAnimRunning){
            Choreographer.getInstance().removeFrameCallback(pullStep);
            pullAnimRunning=false;
        }
        pullLastNs=0;
    }
    private void ensurePullLoop(){
        if(!pullAnimRunning&&isAttachedToWindow()&&ValueAnimator.areAnimatorsEnabled()){
            pullAnimRunning=true;
            Choreographer.getInstance().postFrameCallback(pullStep);
        }
    }
    private void resetPullFavImmediate(){
        stopPullLoop();
        if(ui.light!=null)ui.light.clearLiveLight();
        pullFavEligible=pullFavDragging=pullFavCrossed=pullConfirmBloom=false;
        pullFavOffset=pullFavRaw=pullProgress=pullOrbAlpha=0f;
        pullPopRing=1f;
        pullCardSpring.snap(0);
        pullOrbScale.snap(0);
        pullStarPop.snap(1);
        View target=pullTarget();
        if(target!=null)target.setTranslationY(0f);
    }
    private void updatePullFav(float rawDy){
        pullFavRaw=Math.max(0f,rawDy);
        float max=pullFavMax();
        float targetOffset=max*(1f-1f/(1f+pullFavRaw*1.15f/Math.max(1f,max)));
        float targetProgress=Liquid.clamp(pullFavRaw/Math.max(1f,pullFavThreshold()));
        if(!ValueAnimator.areAnimatorsEnabled()){
            pullFavOffset=targetOffset;
            pullProgress=targetProgress;
            pullOrbAlpha=Liquid.clamp(targetOffset/Math.max(1f,ui.dp(18)));
            pullCardSpring.snap(targetOffset);
            pullOrbScale.snap(.72f+.28f*pullOrbAlpha);
        }else{
            pullProgress+=(targetProgress-pullProgress)*.42f;
            if(Math.abs(targetProgress-pullProgress)<.004f)pullProgress=targetProgress;
            pullOrbAlpha=Liquid.clamp(pullFavOffset/Math.max(1f,ui.dp(20)));
            ensurePullLoop();
        }
        View target=pullTarget();
        if(target!=null)target.setTranslationY(pullFavOffset);
        boolean crossed=pullFavRaw>=pullFavThreshold();
        if(crossed!=pullFavCrossed){
            pullFavCrossed=crossed;
            if(crossed){
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                pullPopRing=0f;
                pullStarPop.x=.55;
                pullStarPop.v=6.8;
                pullOrbScale.v+=1.6;
                ensurePullLoop();
            }else{
                pullStarPop.v-=1.2;
            }
        }
        invalidate();
    }
    private void stepPullFav(long now){
        pullAnimRunning=false;
        if(!isAttachedToWindow()||!ValueAnimator.areAnimatorsEnabled()){
            resetPullFavImmediate();
            invalidate();
            return;
        }
        double dt=pullLastNs==0?1.0/60:Math.min(1.0/30,Math.max(0,(now-pullLastNs)*1e-9));
        pullLastNs=now;
        boolean moving=false;
        if(pullFavDragging){
            float max=pullFavMax();
            float desiredOff=max*(1f-1f/(1f+pullFavRaw*1.15f/Math.max(1f,max)));
            float desiredProg=Liquid.clamp(pullFavRaw/Math.max(1f,pullFavThreshold()));
            moving|=pullCardSpring.step(desiredOff,32,.92,dt);
            pullFavOffset=(float)pullCardSpring.x;
            float diff=desiredProg-pullProgress;
            if(Math.abs(diff)>.003f){
                pullProgress+=diff*Math.min(1f,(float)dt*18f);
                moving=true;
            }else pullProgress=desiredProg;
            float desiredAlpha=Liquid.clamp(pullFavOffset/Math.max(1f,ui.dp(20)));
            pullOrbAlpha+=(desiredAlpha-pullOrbAlpha)*Math.min(1f,(float)dt*16f);
            float scaleTarget=pullFavCrossed?1.06f:(.76f+.24f*desiredAlpha);
            moving|=pullOrbScale.step(scaleTarget,22,.56,dt);
            moving|=pullStarPop.step(1.0,22,.42,dt);
            if(pullPopRing<1f){
                pullPopRing=Math.min(1f,pullPopRing+(float)dt/.42f);
                moving=true;
            }
            moving=true;
        }else{
            moving|=pullCardSpring.step(0,19,.84,dt);
            pullFavOffset=(float)pullCardSpring.x;
            if(pullConfirmBloom){
                if(pullFavWasSaved){
                    // Accepted unfavorite: settle gently without golden bloom.
                    moving|=pullOrbScale.step(.84,22,.88,dt);
                    pullOrbAlpha=Math.max(0f,pullOrbAlpha-(float)dt/.18f);
                    if(pullOrbAlpha>.005f)moving=true;
                }else{
                    moving|=pullOrbScale.step(1.24,18,.78,dt);
                    pullOrbAlpha=Math.max(0f,pullOrbAlpha-(float)dt/.21f);
                    if(pullOrbAlpha>.005f)moving=true;
                    if(pullPopRing<1f){
                        pullPopRing=Math.min(1f,pullPopRing+(float)dt/.36f);
                        moving=true;
                    }
                }
            }else{
                moving|=pullOrbScale.step(.65,24,.90,dt);
                pullOrbAlpha=Math.max(0f,pullOrbAlpha-(float)dt/.15f);
                if(pullOrbAlpha>.005f)moving=true;
                pullProgress=Math.max(0f,pullProgress-(float)dt/.14f);
            }
            moving|=pullStarPop.step(1.0,22,.48,dt);
        }
        View target=pullTarget();
        if(target!=null)target.setTranslationY(pullFavOffset);
        if(ui.light!=null){
            if(pullFavDragging&&!pullFavWasSaved&&ui.glass&&ValueAnimator.areAnimatorsEnabled()&&pullOrbAlpha>.02f){
                getLocationOnScreen(pullLoc);
                float sx=pullLoc[0]+getWidth()*.5f;
                float sy=pullLoc[1]+pullOrbCenterY();
                float liveAmt=Liquid.clamp(pullProgress*.78f+(pullFavCrossed?.22f:0f))*Liquid.clamp(pullOrbAlpha);
                ui.light.setLiveLight(EdgeBeam.GOLD,sx,sy,liveAmt);
            }else{
                ui.light.clearLiveLight();
            }
        }
        invalidate();
        if(moving&&isAttachedToWindow()){
            pullAnimRunning=true;
            Choreographer.getInstance().postFrameCallback(pullStep);
        }else{
            pullLastNs=0;
            if(!pullFavDragging){
                pullFavOffset=pullFavRaw=pullProgress=pullOrbAlpha=0f;
                pullConfirmBloom=false;
                pullPopRing=1f;
                if(target!=null)target.setTranslationY(0f);
            }
        }
    }
    private void finishPullFav(boolean accept){
        float orbScreenX=Float.NaN,orbScreenY=Float.NaN;
        if(accept){
            getLocationOnScreen(pullLoc);
            orbScreenX=pullLoc[0]+getWidth()*.5f;
            orbScreenY=pullLoc[1]+pullOrbCenterY();
        }
        releasePointer();
        if(ui.light!=null)ui.light.clearLiveLight();
        pullFavCrossed=false;
        pullConfirmBloom=accept;
        if(!ValueAnimator.areAnimatorsEnabled()){
            resetPullFavImmediate();
            invalidate();
        }else{
            ensurePullLoop();
        }
        if(accept)onPullFavorite(orbScreenX,orbScreenY);
    }
    private void buildStarPath(float cx,float cy,float outerR){
        pullStarPath.reset();
        float innerR=outerR*.46f;
        for(int i=0;i<10;i++){
            double ang=-Math.PI*.5+i*Math.PI/5.0;
            float r=(i&1)==0?outerR:innerR;
            float x=cx+(float)Math.cos(ang)*r;
            float y=cy+(float)Math.sin(ang)*r;
            if(i==0)pullStarPath.moveTo(x,y);
            else pullStarPath.lineTo(x,y);
        }
        pullStarPath.close();
    }
    private void drawPullFavOverlay(Canvas c,int w){
        if(current==null||(pullOrbAlpha<=.006f&&pullFavOffset<=.8f))return;
        syncPullTheme();
        float vis=Liquid.clamp(pullOrbAlpha);
        float prog=Liquid.clamp(pullProgress);
        boolean favoriting=!pullFavWasSaved;
        boolean activeCrossed=pullFavDragging?pullFavCrossed:pullConfirmBloom;
        float orbSize=ui.dp(48);
        float orbR=orbSize*.5f;
        float cx=w*.5f;
        float cy=pullOrbCenterY();
        float scale=Math.max(.45f,(float)(pullOrbScale.x>0?pullOrbScale.x:(.78f+.22f*vis)));
        c.save();
        c.translate(cx,cy);
        c.scale(scale,scale);

        // Soft circular radial aura centered strictly behind the glass orb (no hard rect cutoff).
        if(ui.glass&&favoriting&&vis>.01f&&prog>.05f){
            float auraR=orbR*(1.65f+.78f*prog);
            pullMat.setScale(auraR,auraR);
            pullMat.postTranslate(0f,0f);
            pullGlowGrad.setLocalMatrix(pullMat);
            pullGlowPaint.setAlpha(Math.round(255*vis*(.28f+.72f*prog)));
            c.drawCircle(0f,0f,auraR,pullGlowPaint);
        }

        // Soft ambient drop shadow beneath the floating circular glass orb.
        float sr=orbR*1.65f;
        pullMat.setScale(sr,sr);
        pullMat.postTranslate(0f,ui.dp(3.5f));
        pullShadowGrad.setLocalMatrix(pullMat);
        pullShadowPaint.setAlpha(Math.round(255*vis));
        c.drawCircle(0f,ui.dp(3.5f),sr,pullShadowPaint);

        // Crisp circular Liquid Glass orb (shares GlassRail's optical coating).
        if(pullOrbGlass!=null){
            pullOrbGlass.setAlpha(Math.round(255*vis));
            pullOrbGlass.light(.5f,.18f*prog);
            c.save();
            c.translate(-orbR,-orbR);
            pullOrbGlass.draw(c);
            c.restore();
            // Internal optical sheen + warm golden caustic fill (fills on favorite, drains on unfavorite).
            float fillAmt=favoriting?prog:(1f-prog);
            float innerR=Math.max(1f,orbR-ui.density*1.0f);
            if(fillAmt>.02f){
                pullMat.setScale(innerR*1.25f,innerR*1.25f);
                pullMat.postTranslate(innerR*.22f,innerR*.32f);
                pullInnerGoldGrad.setLocalMatrix(pullMat);
                pullInnerPaint.setShader(pullInnerGoldGrad);
                pullInnerPaint.setAlpha(Math.round(255*vis*fillAmt));
                c.drawCircle(0f,0f,innerR,pullInnerPaint);
            }
            pullMat.setScale(innerR*.95f,innerR*.95f);
            pullMat.postTranslate(-innerR*.28f,-innerR*.36f);
            pullInnerSpecGrad.setLocalMatrix(pullMat);
            pullInnerPaint.setShader(pullInnerSpecGrad);
            pullInnerPaint.setAlpha(Math.round(255*vis*.65f));
            c.drawCircle(0f,0f,innerR,pullInnerPaint);
        }else{
            pullOrbFlat.setAlpha(Math.round(255*vis));
            c.drawCircle(0f,0f,orbR,pullOrbFlat);
            pullOrbFlatRim.setAlpha(Math.round(255*vis));
            float ri=pullOrbFlatRim.getStrokeWidth()*.5f;
            c.drawCircle(0f,0f,Math.max(0f,orbR-ri),pullOrbFlatRim);
        }

        // Embedded progress ring nestled cleanly inside the curved glass bezel.
        float arcR=orbR-ui.dp(2.6f);
        pullArcRect.set(-arcR,-arcR,arcR,arcR);
        pullRingTrack.setColor(Ui.alpha(ui.dark?0xffffffff:0xff5a708c,Math.round((ui.dark?22:24)*vis)));
        c.drawOval(pullArcRect,pullRingTrack);
        if(prog>.008f){
            int arcCol=favoriting?(ui.dark?0xffffd63b:0xfff5b200):(ui.dark?0xffaeb9ca:0xff7a889a);
            pullRingArc.setColor(Ui.alpha(arcCol,Math.round(255*vis)));
            c.drawArc(pullArcRect,-90f,360f*prog,false,pullRingArc);
            if(ui.glass){
                pullRingSheen.setColor(Ui.alpha(0xffffffff,Math.round((favoriting?112:82)*vis)));
                c.drawArc(pullArcRect,-90f,360f*prog,false,pullRingSheen);
            }
        }

        // Delicate dual expanding halo ring when crossing 100% on favorite.
        if(favoriting&&pullPopRing<1f){
            float out=1f-(1f-pullPopRing)*(1f-pullPopRing)*(1f-pullPopRing);
            float pAlpha=WindowWave.ramp(pullPopRing,0f,.12f)*(1f-WindowWave.ramp(pullPopRing,.18f,1f))*vis;
            if(pAlpha>.005f){
                pullPopPaint.setStrokeWidth(Math.max(1f,ui.density*(1.8f-1.0f*out)));
                pullPopPaint.setColor(Ui.alpha(ui.dark?0xfffff0b3:0xffffd43b,Math.round(215*pAlpha)));
                c.drawCircle(0f,0f,orbR+ui.dp(1)+ui.dp(18)*out,pullPopPaint);
                pullPopPaint.setStrokeWidth(Math.max(1f,ui.density*(1.1f-.6f*out)));
                pullPopPaint.setColor(Ui.alpha(0xffffffff,Math.round(145*pAlpha)));
                c.drawCircle(0f,0f,orbR+ui.dp(10)*out,pullPopPaint);
            }
        }

        // Centered 5-point vector star with generous clearance inside the embedded ring.
        float starScale=(float)Math.max(.5,Math.min(1.36,pullStarPop.x));
        float starR=ui.dp(8.4f)*starScale;
        buildStarPath(0f,0f,starR);
        boolean filled=favoriting?activeCrossed:!activeCrossed;
        int starColor=favoriting
                ?(ui.dark?0xffffdc3b:0xffe5a400)
                :(filled?(ui.dark?0xffffdc3b:0xffe5a400):(ui.dark?0xffb8c4d4:0xff64748b));
        pullStarPaint.setStyle(filled?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);
        pullStarPaint.setStrokeWidth(Math.max(1f,ui.density*1.75f));
        pullStarPaint.setColor(Ui.alpha(starColor,Math.round(255*vis)));
        c.drawPath(pullStarPath,pullStarPaint);
        c.restore();
    }

    boolean inTransition(){return committed&&fade<.68f;}

    // A DOWN on the outgoing image can dismiss the wave, but must never
    // become a click on the already-bound question (including its star).
    boolean settleWave(){
        if(!inTransition())return false;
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
        eligible=dragging=pullFavEligible=pullFavDragging=false;pointer=-1;
    }
    private void syncSwipeEmitter(){
        if(ui.light==null)return;
        if(!ui.glass||!ui.glassGlow||direction==0||(!committed&&pull<=.01f)||fade>=.96f){
            ui.light.unregisterEmitter(this);
            return;
        }
        int w=getWidth(),h=getHeight();
        if(w<2||h<2){ui.light.unregisterEmitter(this);return;}
        getLocationOnScreen(swipeLoc);
        int color=ui.dark?0xff46c8ff:0xff1678f5;
        if(!committed){
            float u=1f-Liquid.clamp(fade);
            float charge=pull*u*u*u;
            if(charge<=.01f){
                ui.light.unregisterEmitter(this);
                return;
            }
            float sx=swipeLoc[0]+(direction>0?w:0f);
            float sy=swipeLoc[1]+Math.max(0f,Math.min(h,center));
            ui.light.setLocalEmitter(this,sx,sy,ui.dp(145f+80f*charge),
                    (.24f+.42f*charge)*(ui.dark?1f:.82f),color);
            ui.light.wake(false);
            return;
        }
        if(edge.sampleChordWave(w,h,ocean)){
            float ax=ocean[0],ay=ocean[1],bx=ocean[2],by=ocean[3];
            float nSign=ocean[4],edgeBias=ocean[6],power=ocean[7];
            if(power<=.01f){
                ui.light.unregisterEmitter(this);
                return;
            }
            float cdx=bx-ax,cdy=by-ay;
            float len=(float)Math.sqrt(cdx*cdx+cdy*cdy);
            float nx=len<1f?-direction:(nSign*(cdy/len));
            float ny=len<1f?0f:(-nSign*(cdx/len));
            float midOff=SwipeEdge.oceanOffset(.5f,len,fade,ui.density)+edgeBias;
            float sx=swipeLoc[0]+(ax+bx)*.5f+nx*midOff;
            float sy=swipeLoc[1]+(ay+by)*.5f+ny*midOff;
            ui.light.setLocalEmitter(this,sx,sy,ui.dp(195f),power*(ui.dark?.78f:.64f),color);
            ui.light.wake(false);
        }else{
            ui.light.unregisterEmitter(this);
        }
    }

    private void finish(){
        resetPullFavImmediate();
        releasePointer();
        if(afterglow!=null){afterglow.cancel();afterglow=null;}
        direction=0;pull=fade=0;committed=false;
        clearLight();
    }
    private void clearLight(){
        edge.clear();
        if(ui.light!=null)ui.light.unregisterEmitter(this);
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
        syncSwipeEmitter();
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
            interrupted=inTransition();
            if(afterglow!=null||pointer!=-1)finish();
            // A completed fade must not suppress the next drag. This also
            // covers a cancelled short stroke followed by a full-length one.
            fade=0;
            downX=e.getX();downY=e.getY();
            eligible=current!=null && downY>=current.scroll.getTop() && downY<current.scroll.getBottom();
            if(eligible){
                pointer=e.getPointerId(0);
                scrollStart=current.scroll.getScrollY();
                pullFavEligible=canPullFavorite()&&scrollStart==0;
                pullFavDragging=false;
                pullFavCrossed=false;
                pullConfirmBloom=false;
                stopPullLoop();
                speed=VelocityTracker.obtain();
            }
        }
        if(speed!=null)speed.addMovement(e);
        boolean handled=super.dispatchTouchEvent(e);
        if(pointer<0)return handled;
        int i=e.findPointerIndex(pointer);
        if(i<0||action==MotionEvent.ACTION_CANCEL||e.getPointerCount()!=1){
            if(pullFavDragging)finishPullFav(false);
            else if(dragging)release(false,0f);
            else releasePointer();
            return handled;
        }
        if(pullFavDragging){
            float rawDy=e.getY(i)-downY;
            if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP)
                updatePullFav(rawDy);
            if(action==MotionEvent.ACTION_UP){
                finishPullFav(rawDy>=pullFavThreshold());
            }
            return true;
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
                release(direction!=0&&across&&(flick||far&&toward>-ui.dp(650)),vx);
            }
            return true;
        }
        if(action==MotionEvent.ACTION_UP)releasePointer();
        return handled;
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if(interrupted&&e.getActionMasked()==MotionEvent.ACTION_DOWN)return true;
        if(dragging||pullFavDragging)return true;
        if((!eligible&&!pullFavEligible)||e.getActionMasked()!=MotionEvent.ACTION_MOVE||e.getPointerCount()!=1)return false;
        float rawDx=e.getX()-downX,rawDy=e.getY()-downY;
        float dx=Math.abs(rawDx),dy=Math.abs(rawDy);
        if(eligible&&Math.abs(current.scroll.getScrollY()-scrollStart)>slop){
            eligible=false;
        }
        if(eligible&&dx>slop&&dx>dy*1.28f){
            dragging=true;
            pullFavEligible=false;
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if(pullFavEligible){
            if(current.scroll.getScrollY()>0||rawDy<-slop){
                pullFavEligible=false;
            }else if(rawDy>slop&&rawDy>dx*1.35f){
                pullFavDragging=true;
                eligible=false;
                pullFavWasSaved=isCurrentFavorited();
                pullFavCrossed=false;
                pullConfirmBloom=false;
                pullOrbScale.snap(.68);
                pullStarPop.snap(1);
                pullPopRing=1f;
                ensurePullLoop();
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        if(dy>slop&&dy*1.28f>=dx){
            eligible=false;
        }
        return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        // The empty area under a short card is also a valid drag surface.
        if((eligible||pullFavEligible)&&!dragging&&!pullFavDragging)onInterceptTouchEvent(e);
        return interrupted||dragging||pullFavDragging||eligible||pullFavEligible||super.onTouchEvent(e);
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
    private void release(boolean accept,float vx){
        // Capture the outgoing panel before replacing it so the undulating
        // ocean wave itself transforms Old -> New in place rather than swapping first.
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
        float towardDp=dir!=0?Math.max(0f,(-dir*vx)/Math.max(1f,ui.density)):0f;
        float boost=Liquid.clamp((towardDp-360f)/1600f);
        long durationMs=accept?Math.round(640f-80f*boost):175L;
        direction=dir;committed=accept;pull=amount;fade=accept?.004f:0f;
        ValueAnimator run=ValueAnimator.ofFloat(0,1);
        afterglow=run;
        run.setDuration(durationMs);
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
            drawPullFavOverlay(c,w);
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
        // Single-pass draw: never stack semi-transparent Liquid Glass snapshot on top of
        // live views (which thickens glass alpha). At fade >= 0.86 sampleChordWave returns
        // false once reveal == 1.0 everywhere and wavePower == 0, handing back seamlessly.
        refraction.draw(c,w,h,ocean,ui.density,ui.dark);
    }

    /** 2D ocean-wave liquid distortion mesh with Old->New per-vertex in-place morph and
     * RGB chromatic dispersion spanning the chord between the two splitting edge lights. */
    private static final class Refraction {
        private static final int COLS=30,ROWS=46;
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

        private static float smoothReveal(float d,float span){
            float s=Liquid.clamp((-d+span)/(2f*span));
            return s*s*s*(s*(s*6f-15f)+10f);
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
            float revealSpan=22f*dp;
            float du=.015f;
            float invSlopeDen=1f/(2f*du*Math.max(1f,chordLen));
            float redPeak=dark?64f:32f;
            float bluePeak=dark?72f:36f;
            boolean hasOld=snapOld!=null&&!snapOld.isRecycled()&&fade<.85f;
            boolean doDisp=power>.02f;
            boolean anyOld=false;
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
                    float reveal=smoothReveal(d,revealSpan);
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
                        int oa=Math.round(255f*(1f-reveal*reveal));
                        if(oa>2)anyOld=true;
                        colorsOld[v]=Ui.alpha(0xffffff,oa);
                    }
                    colorsNew[v]=Ui.alpha(0xffffff,Math.round(255f*reveal));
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
            if(hasOld&&anyOld){
                c.drawBitmapMesh(snapOld,COLS,ROWS,mesh,0,colorsOld,0,meshPaint);
            }
            c.drawBitmapMesh(snapNew,COLS,ROWS,mesh,0,colorsNew,0,meshPaint);
            if(doDisp){
                Paint dpPaint=dark?dispDark:dispLight;
                c.drawBitmapMesh(hasOld&&anyOld?snapOld:snapNew,COLS,ROWS,meshR,0,colorsR,0,dpPaint);
                c.drawBitmapMesh(snapNew,COLS,ROWS,meshB,0,colorsB,0,dpPaint);
            }
        }
    }

    private void drawPanelDirect(Canvas c){
        super.dispatchDraw(c);
    }
}
