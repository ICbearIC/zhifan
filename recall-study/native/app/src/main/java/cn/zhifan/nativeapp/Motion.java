package cn.zhifan.nativeapp;
import android.animation.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

final class Motion {
    // Share a hardware display list between the page and a small clipped
    // glass strip. No second traversal of the page and no GPU readback.
    static final class Content extends FrameLayout {
        final OpticalLayer optics;
        final int reserve;
        final TabLight light;
        boolean overlap;
        Content(MainActivity a){
            super(a);reserve=a.u.dp(73);
            light=a.u.glass?new TabLight(a.u):null;
            optics=android.os.Build.VERSION.SDK_INT>=31&&a.u.glass?new OpticalLayer(a.u):null;
        }
        // Only this content layer travels. The dock and the window stay
        // mounted. A reversal starts at the currently drawn position.
        private boolean crossing;
        private View home,profile;
        private int destination;
        private long lastFrame;
        private final Spring.Travel travel=new Spring.Travel();
        private final Choreographer.FrameCallback tick=this::advance;

        void select(View old,View page,int index){
            boolean reverse=crossing && (index==0?home:profile)==page
                    &&(index==0?profile:home)==old;
            if(!reverse)finishTab();
            if(old==null||old==page||old.getParent()!=this||getWidth()==0
                    ||!ValueAnimator.areAnimatorsEnabled()||!isAttachedToWindow()){
                finishTab();
                if(old!=null&&page!=old)rest(old,false);
                rest(page,true);
                return;
            }
            home=index==0?page:old;
            profile=index==1?page:old;
            destination=index;
            page.setVisibility(VISIBLE);
            page.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            old.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if(!reverse){
                // Same spring and first frame as Dock.step. Keep a separate unit
                // travel so dragging the dock can preview without opening a page.
                travel.reset(1-index);
                crossing=true;
                lastFrame=0;
                position(1-index);
                Choreographer.getInstance().postFrameCallback(tick);
            }
        }
        private void advance(long now){
            if(!crossing)return;
            if(!isAttachedToWindow()||!ValueAnimator.areAnimatorsEnabled()){
                finishTab();return;
            }
            double dt=lastFrame==0?1.0/60:Math.min(1.0/30,Math.max(0,(now-lastFrame)*1e-9));
            lastFrame=now;
            if(!travel.step(destination,1,false,dt)){
                finishTab();return;
            }
            position(Liquid.clamp((float)travel.travel.x));
            Choreographer.getInstance().postFrameCallback(tick);
        }
        private void position(float fraction){
            place(home,fraction,-1);
            place(profile,1-fraction,1);
            invalidate();
        }
        private void place(View page,float distance,int side){
            float t=Liquid.clamp(distance);
            page.setTranslationX(side*getWidth()*t);
            if(page instanceof Practice.Page)((Practice.Page)page).pinFavorite(t);
        }
        private void rest(View page,boolean show){
            page.setVisibility(show?VISIBLE:INVISIBLE);
            page.setTranslationX(0);
            if(page instanceof Practice.Page)((Practice.Page)page).pinFavorite(0);
            page.setAlpha(1);
            page.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
        void finishTab(){
            if(crossing){
                Choreographer.getInstance().removeFrameCallback(tick);
                crossing=false;
                invalidate();
            }
            if(home!=null)rest(home,destination==0);
            if(profile!=null)rest(profile,destination==1);
            home=profile=null;
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event){
            // A direct touch belongs to the selected page, even mid-flight.
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&crossing)finishTab();
            return super.dispatchTouchEvent(event);
        }
        @Override protected void onDetachedFromWindow(){
            finishTab();
            super.onDetachedFromWindow();
        }
        boolean reachesDock(){
            for(int i=0;i<getChildCount();i++){
                View child=getChildAt(i);
                if(child.getVisibility()!=VISIBLE || !(child instanceof ScrollView))continue;
                View list=((ScrollView)child).getChildAt(0);
                if(list!=null&&list.getBottom()-list.getPaddingBottom()-child.getScrollY()>getHeight()-reserve)return true;
            }
            return false;
        }
        @Override protected void dispatchDraw(Canvas c){
            boolean now=optics!=null&&c.isHardwareAccelerated()&&getWidth()>0&&getHeight()>0&&reachesDock();
            if(overlap!=now){
                overlap=now;
                if(getParent() instanceof ViewGroup){
                    ViewGroup parent=(ViewGroup)getParent();
                    for(int i=0;i<parent.getChildCount();i++)if(parent.getChildAt(i) instanceof Dock)((Dock)parent.getChildAt(i)).dirt();
                }
            }
            if(now){
                optics.page.setPosition(0,0,getWidth(),getHeight());
                Canvas list=optics.page.beginRecording(getWidth(),getHeight());
                try{super.dispatchDraw(list);}finally{optics.page.endRecording();}
                c.drawRenderNode(optics.page);
            }else super.dispatchDraw(c);
            if(crossing && light!=null)
                light.draw(c,getWidth(),getHeight(),travel.travel);
        }
    }
    @android.annotation.TargetApi(31)
    static final class OpticalLayer {
        final RenderNode page=new RenderNode("Study page"),strip=new RenderNode("Dock frost");
        final int margin;
        final RenderEffect soft;
        DockRefraction refraction;
        OpticalLayer(Ui u){
            margin=u.dp(20);
            page.setClipToBounds(true);
            strip.setClipToBounds(true);
            float softness=Math.max(1,u.density*2.50f);
            soft=RenderEffect.createBlurEffect(softness,softness,Shader.TileMode.CLAMP);
            strip.setRenderEffect(soft);
            if(android.os.Build.VERSION.SDK_INT>=33){
                try{ refraction=new DockRefraction(u.density,soft); }
                catch(RuntimeException unsupported){ useSoftLayer(); }
            }
        }
        private void useSoftLayer(){
            refraction=null;
            strip.setRenderEffect(soft);
        }
        boolean warp(int w,int h,float cx,float half,float radius,float lift){
            if(refraction==null||android.os.Build.VERSION.SDK_INT<33)return false;
            try{
                refraction.apply(strip,margin,w,h,cx,half,radius,lift);
                return true;
            }catch(RuntimeException unsupported){
                useSoftLayer();return false;
            }
        }
        void frost(Canvas c,View v,int color,boolean dirty){
            if(!page.hasDisplayList())return;
            int w=v.getWidth(),h=v.getHeight();
            if(dirty||!strip.hasDisplayList()){
                strip.setPosition(-margin,-margin,w+margin,h+margin);
                Canvas section=strip.beginRecording(w+2*margin,h+2*margin);
                try{
                    section.clipRect(0,0,w+2*margin,h+2*margin);
                    section.drawColor(color);section.translate(margin-v.getLeft(),margin-v.getTop());
                    section.drawRenderNode(page);
                }finally{strip.endRecording();}
            }
            c.drawRenderNode(strip);
        }
    }
    // Both independent controls sit at the same elevation, with the same
    // outline, glyph weight and selected inset. Only the tint differs.
    private static final int RAIL_INSET=5, RAIL_ICON=20;
    private static void dockShadow(View v,Ui u){
        v.setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View view,Outline out){
                out.setRoundRect(0,0,view.getWidth(),view.getHeight(),view.getHeight()*.5f);
            }
        });
        v.setElevation(u.dp(5));
        if(android.os.Build.VERSION.SDK_INT>=28){
            v.setOutlineAmbientShadowColor(0x60475e76);
            v.setOutlineSpotShadowColor(0x76516a86);
        }
    }
    private static int railInk(Ui u,boolean on){
        if(!u.glass)return on?u.blue:u.ink;
        if(on)return u.dark?0xfffafbff:0xff141b28;
        return u.dark?0xffb6b9c2:0xff555e6c;
    }

    static final class Favorite extends FrameLayout {
        private View empty,filled;
        private GlassRail shell;
        private Ui ui;
        private boolean isSaved,held,scheduled;
        private int pointer=-1,slop;
        private float downX,downY,touchX,touchY,pullTargetX,pullTargetY;
        private float savedBlend,burstPhase=1;
        private long last;
        private final Spring press=new Spring(),wobbleX=new Spring(),wobbleY=new Spring();
        private final Spring pullX=new Spring(),pullY=new Spring(),starPop=new Spring();
        private final Choreographer.FrameCallback advance=this::step;
        private final Paint washPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lightPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flashPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint haloPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flarePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sparkPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix shaderMat=new Matrix();
        private RadialGradient washGrad,lightGrad,flashGrad,haloGrad;

        Favorite(Ui u){
            super(u.c);
            ui=u;
            slop=ViewConfiguration.get(u.c).getScaledTouchSlop();
            starPop.snap(1);
            setWillNotDraw(false);
            setClipChildren(false);
            rimPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setColor(0xffffe566);
            flarePaint.setStyle(Paint.Style.STROKE);
            flarePaint.setColor(0xe8fff099);
            sparkPaint.setStyle(Paint.Style.STROKE);
            sparkPaint.setStrokeCap(Paint.Cap.ROUND);
            sparkPaint.setColor(0xffffdc2e);
        }
        @Override public CharSequence getAccessibilityClassName(){
            return android.widget.Button.class.getName();
        }
        private boolean animated(){return ui!=null&&ui.glass&&ValueAnimator.areAnimatorsEnabled();}
        private static float rubber(float d,float reach){
            float a=Math.abs(d);
            if(a<.01f)return 0;
            float mag=reach*(1-1/(1+a*.55f/reach));
            return d<0?-mag:mag;
        }
        void style(Ui u,Runnable click){
            reset();
            ui=u;
            slop=ViewConfiguration.get(u.c).getScaledTouchSlop();
            removeAllViews();
            dockShadow(this,u);
            shell=null;
            if(u.glass){
                // Clear glass matching the adjacent dock; the bright yellow star
                // and burst glow supply all colour without tinting the shell.
                shell=new GlassRail(u,false);
                setBackground(shell);
            }else{
                setBackground(u.round(u.surface,30));
            }
            setStateListAnimator(null);
            setFocusable(true);
            setOnClickListener(v->click.run());
            setOnTouchListener((v,e)->handleTouch(e));

            washGrad=new RadialGradient(0,0,1,
                    new int[]{u.dark?0x46ffca28:0x52ffe066,u.dark?0x18ffb300:0x22ffcf33},
                    new float[]{0,1},Shader.TileMode.CLAMP);
            washPaint.setShader(washGrad);
            rimPaint.setColor(u.dark?0x68ffd84d:0x82ffc820);
            rimPaint.setStrokeWidth(Math.max(1,u.density*1.1f));
            lightGrad=new RadialGradient(0,0,1,
                    new int[]{u.dark?0x48ffffff:0x88ffffff,0x00ffffff},
                    new float[]{0,1},Shader.TileMode.CLAMP);
            lightPaint.setShader(lightGrad);
            flashGrad=new RadialGradient(0,0,1,
                    new int[]{0xd8fff6b3,0x98ffd426,0x00ffc400},
                    new float[]{0,.52f,1},Shader.TileMode.CLAMP);
            flashPaint.setShader(flashGrad);
            haloGrad=new RadialGradient(0,0,1,
                    new int[]{0x70ffe047,0x34ffcc1a,0x00ffc400},
                    new float[]{0,.45f,1},Shader.TileMode.CLAMP);
            haloPaint.setShader(haloGrad);
            flarePaint.setStrokeWidth(Math.max(1,u.density*1.8f));
            sparkPaint.setStrokeWidth(Math.max(1,u.density*1.8f));

            int size=u.dp(RAIL_ICON);
            empty=u.icon("star",u.dark?0xffffd43b:0xffe5a400,RAIL_ICON);
            ((Ui.Glyph)empty).paint.setStrokeWidth(2.0f);
            filled=u.icon("starFill",u.dark?0xffffd633:0xffffbe0b,RAIL_ICON);
            ((Ui.Glyph)filled).paint.setStrokeWidth(1.8f);
            addView(empty,new LayoutParams(size,size,Gravity.CENTER));
            addView(filled,new LayoutParams(size,size,Gravity.CENTER));
            savedBlend=isSaved?1:0;
            burstPhase=1;
            starPop.snap(1);
            applyState();
        }
        private boolean handleTouch(MotionEvent e){
            if(!isEnabled()||!animated()){
                if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)reset();
                return false;
            }
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                pointer=e.getPointerId(0);
                downX=touchX=e.getX();downY=touchY=e.getY();
                pullTargetX=pullTargetY=0;
                held=true;
                if(shell!=null)shell.setHotspot(touchX,touchY);
                schedule();
            }else if(pointer>=0){
                int idx=e.findPointerIndex(pointer);
                boolean lost=idx<0||action==MotionEvent.ACTION_CANCEL
                        ||(action==MotionEvent.ACTION_POINTER_UP&&idx==e.getActionIndex());
                if(!lost&&action==MotionEvent.ACTION_MOVE){
                    touchX=e.getX(idx);touchY=e.getY(idx);
                    if(touchX<-slop||touchY<-slop||touchX>=getWidth()+slop||touchY>=getHeight()+slop){
                        lost=true;
                    }else{
                        float reach=ui.dp(3.5f);
                        pullTargetX=rubber(touchX-downX,reach);
                        pullTargetY=rubber(touchY-downY,reach);
                        if(shell!=null)shell.setHotspot(touchX,touchY);
                        schedule();
                    }
                }
                if(lost||action==MotionEvent.ACTION_UP){
                    pointer=-1;held=false;pullTargetX=pullTargetY=0;
                    schedule();
                }
            }
            return false;
        }
        void saved(boolean on){saved(on,false);}
        void saved(boolean on,boolean animate){
            isSaved=on;
            setContentDescription(on?"取消收藏":"收藏本题");
            setSelected(on);
            if(empty==null||filled==null)return;
            if(!animate||!animated()){
                savedBlend=on?1:0;burstPhase=1;starPop.snap(1);
                applyState();invalidate();
                return;
            }
            if(on){
                burstPhase=0;
                wobbleX.v+=3.8;wobbleY.v+=2.2;
                starPop.x=.52;starPop.v=5.2;
            }else{
                burstPhase=1;
                wobbleX.v-=1.6;wobbleY.v+=1.2;
                starPop.x=.86;starPop.v=1.6;
            }
            schedule();
        }
        private void schedule(){
            if(!animated()){reset();return;}
            if(!scheduled&&isAttachedToWindow()){
                scheduled=true;Choreographer.getInstance().postFrameCallback(advance);
            }
        }
        private void reset(){
            if(scheduled)Choreographer.getInstance().removeFrameCallback(advance);
            scheduled=held=false;pointer=-1;last=0;
            pullTargetX=pullTargetY=0;
            press.snap(0);wobbleX.snap(0);wobbleY.snap(0);pullX.snap(0);pullY.snap(0);starPop.snap(1);
            savedBlend=isSaved?1:0;burstPhase=1;
            applyState();invalidate();
        }
        private void step(long now){
            scheduled=false;
            if(!animated()||!isAttachedToWindow()){reset();return;}
            double dt=last==0?1.0/60:Math.min(1.0/30,Math.max(0,(now-last)*1e-9));
            last=now;
            boolean m1=press.step(held?1:0,16,.6,dt);
            boolean m2=wobbleX.step(0,17,.42,dt);
            boolean m3=wobbleY.step(0,12,.34,dt);
            boolean m4=pullX.step(pullTargetX,held?26:16,held?.9:.55,dt);
            boolean m5=pullY.step(pullTargetY,held?26:16,held?.9:.55,dt);
            boolean m6=starPop.step(1,20,.40,dt);
            float targetBlend=isSaved?1:0;
            if(savedBlend!=targetBlend){
                float rate=isSaved?9.5f:7.5f;
                savedBlend+=(targetBlend-savedBlend)*Math.min(1,(float)dt*rate);
                if(Math.abs(savedBlend-targetBlend)<.004f)savedBlend=targetBlend;
            }
            boolean blending=savedBlend!=targetBlend;
            if(burstPhase<1)burstPhase=Math.min(1,burstPhase+(float)dt/.56f);
            applyState();invalidate();
            if(held||m1||m2||m3||m4||m5||m6||blending||burstPhase<1)schedule();
            else last=0;
        }
        private void applyState(){
            float p=(float)Math.max(-.15,Math.min(1.18,press.x));
            setScaleX(1+.08f*p+.035f*(float)wobbleX.x);
            setScaleY(1+.08f*p+.042f*(float)wobbleY.x);
            setTranslationX((float)pullX.x);
            setTranslationY((float)pullY.x);
            if(shell!=null)shell.setLevel(Math.round(Liquid.clamp(p)*10000));
            if(empty==null||filled==null)return;
            float t=Liquid.smooth(savedBlend);
            float pop=(float)Math.max(.4f,Math.min(1.38f,starPop.x));
            if(savedBlend>=.999f&&Math.abs(pop-1)<.002f){
                empty.setVisibility(INVISIBLE);empty.setAlpha(0);empty.setScaleX(1);empty.setScaleY(1);
                filled.setVisibility(VISIBLE);filled.setAlpha(1);filled.setScaleX(1);filled.setScaleY(1);
            }else if(savedBlend<=.001f&&Math.abs(pop-1)<.002f){
                filled.setVisibility(INVISIBLE);filled.setAlpha(0);filled.setScaleX(1);filled.setScaleY(1);
                empty.setVisibility(VISIBLE);empty.setAlpha(1);empty.setScaleX(1);empty.setScaleY(1);
            }else{
                empty.setVisibility(t<.995f?VISIBLE:INVISIBLE);
                empty.setAlpha(1-t);
                float es=.72f+.28f*(1-t);
                empty.setScaleX(es);empty.setScaleY(es);
                filled.setVisibility(t>.005f?VISIBLE:INVISIBLE);
                filled.setAlpha(t);
                filled.setScaleX(pop);filled.setScaleY(pop);
            }
        }
        @Override protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight();
            if(w<=0||h<=0||ui==null)return;
            float cx=w*.5f,cy=h*.5f,r=Math.min(cx,cy);
            if(savedBlend>.004f&&washGrad!=null){
                shaderMat.setScale(r,r);shaderMat.postTranslate(cx,cy);
                washGrad.setLocalMatrix(shaderMat);
                washPaint.setAlpha(Math.round(255*Liquid.clamp(savedBlend)));
                c.drawCircle(cx,cy,r-ui.density*.6f,washPaint);
                rimPaint.setAlpha(Math.round((ui.dark?104:130)*Liquid.clamp(savedBlend)));
                float inset=rimPaint.getStrokeWidth()*.5f+ui.density*.8f;
                c.drawCircle(cx,cy,Math.max(0,r-inset),rimPaint);
            }
            float p=Liquid.clamp((float)press.x);
            if(p>.01f&&ui.glass&&lightGrad!=null){
                float lx=Float.isNaN(touchX)?cx:Math.max(0,Math.min(w,touchX));
                float ly=Float.isNaN(touchY)?cy:Math.max(0,Math.min(h,touchY));
                float lr=r*1.4f;
                shaderMat.setScale(lr,lr);shaderMat.postTranslate(lx,ly);
                lightGrad.setLocalMatrix(shaderMat);
                lightPaint.setAlpha(Math.round(255*p));
                c.drawCircle(cx,cy,r-ui.density*.5f,lightPaint);
            }
            if(burstPhase<1&&flashGrad!=null&&haloGrad!=null){
                float t=burstPhase;
                float out=1-(1-t)*(1-t)*(1-t);
                float haloFade=WindowWave.ramp(t,0,.14f)*(1-WindowWave.ramp(t,.22f,1));
                if(haloFade>.004f){
                    float hr=r*(.85f+.70f*out);
                    shaderMat.setScale(hr,hr);shaderMat.postTranslate(cx,cy);
                    haloGrad.setLocalMatrix(shaderMat);
                    haloPaint.setAlpha(Math.round(255*haloFade));
                    c.drawCircle(cx,cy,hr,haloPaint);
                }
                float ringFade=WindowWave.ramp(t,0,.10f)*(1-WindowWave.ramp(t,.18f,.96f));
                if(ringFade>.004f){
                    ringPaint.setStrokeWidth(Math.max(1,ui.density*(2.1f-1.3f*out)));
                    ringPaint.setAlpha(Math.round(215*ringFade));
                    c.drawCircle(cx,cy,r*(.48f+.96f*out),ringPaint);
                }
                float flashFade=WindowWave.ramp(t,0,.10f)*(1-WindowWave.ramp(t,.12f,.70f));
                if(flashFade>.004f){
                    shaderMat.setScale(r,r);shaderMat.postTranslate(cx,cy);
                    flashGrad.setLocalMatrix(shaderMat);
                    flashPaint.setAlpha(Math.round(255*flashFade));
                    c.drawCircle(cx,cy,r-ui.density*.5f,flashPaint);
                    flarePaint.setAlpha(Math.round(235*flashFade));
                    float fi=flarePaint.getStrokeWidth()*.5f+ui.density*.7f;
                    c.drawCircle(cx,cy,Math.max(0,r-fi),flarePaint);
                }
                if(t<.85f){
                    float st=t/.85f;
                    float se=1-(1-st)*(1-st);
                    float sFade=WindowWave.ramp(st,0,.16f)*(1-WindowWave.ramp(st,.32f,1));
                    if(sFade>.004f){
                        sparkPaint.setStrokeWidth(Math.max(1,ui.density*(2.0f-1.0f*se)));
                        sparkPaint.setAlpha(Math.round(240*sFade));
                        float r0=r*(.90f+.44f*se);
                        float r1=r*(.96f+.56f*se);
                        for(int i=0;i<8;i++){
                            double ang=i*(Math.PI/4)-Math.PI/2;
                            float cos=(float)Math.cos(ang),sin=(float)Math.sin(ang);
                            c.drawLine(cx+cos*r0,cy+sin*r0,cx+cos*r1,cy+sin*r1,sparkPaint);
                        }
                    }
                }
            }
        }
        @Override protected void onDetachedFromWindow(){
            reset();
            super.onDetachedFromWindow();
        }
    }

    static final class Dock extends LinearLayout {
        final MainActivity a;
        final Ui u;
        int selected;
        float pos, down;
        boolean dragging,held,scheduled;
        int pointer=-1;
        long last;
        float target;
        final Spring.Travel spring=new Spring.Travel();
        final Choreographer.FrameCallback advance=this::step;
        final Paint contactShadow=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        Bitmap halo;
        final RectF shadowBounds=new RectF();
        final Paint counterLight=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint contrast=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Matrix reflection=new Matrix();
        final RadialGradient counter=new RadialGradient(0,0,1,0xeaffffff,0x00ffffff,Shader.TileMode.CLAMP);
        final Paint underGlass=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
        Bitmap caustic;
        final RectF glassBox=new RectF();
        final Paint pressureLight=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Matrix lighting=new Matrix();
        final RadialGradient highlight=new RadialGradient(0,0,1,0x8cffffff,0,Shader.TileMode.CLAMP);
        final Paint selection=new Paint(Paint.ANTI_ALIAS_FLAG);
        final EdgeBeam reflectionBeam;
        float touchX,lightPhase=1,emergence=1;
        float warmBurst=1,warmAmbient,warmTarget,emeraldBurst=1;
        final Paint warmBody=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint warmRim=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint emeraldBody=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint emeraldRim=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Matrix warmMat=new Matrix();
        final RadialGradient warmGlow;
        final RadialGradient warmRimGlow;
        final RadialGradient emeraldGlow;
        final RadialGradient emeraldRimGlow;
        int originSide=-1;
        boolean reversed;
        void warmNeighbour(boolean saved,boolean burst){
            warmTarget=saved?1:0;
            if(!animated()){
                warmAmbient=warmTarget;warmBurst=1;invalidate();return;
            }
            if(burst)warmBurst=0;
            schedule();
        }
        void emeraldPulse(){
            if(!animated())return;
            emeraldBurst=0;schedule();
        }
        // A tap travels from the old selection. A hold on the other
        // segment grows glass locally without navigating until release.
        final Runnable holdOther=this::openAtPress;
        void openAtPress(){
            if(pointer==-1||dragging||!animated())return;
            int slot=down<getWidth()*.5f?0:1;
            if(slot==selected)return;
            originSide=selected;
            emergence=0;held=true;target=pos=slot;
            spring.reset(slot*cellDp());
            shine(slot==0);schedule();
        }
        void shine(boolean left){
            reversed=left;lightPhase=0;
        }
        float cellDp(){return Math.max(1,(getWidth()-2*getPaddingLeft())*.5f/u.density);}
        boolean animated(){return u.glass&&ValueAnimator.areAnimatorsEnabled();}
        void schedule(){
            if(!animated()){
                reset();return;
            }
            if(!scheduled&&isAttachedToWindow()){
                scheduled=true;Choreographer.getInstance().postFrameCallback(advance);
            }
        }
        void reset(){
            if(scheduled)Choreographer.getInstance().removeFrameCallback(advance);
            removeCallbacks(holdOther);
            originSide=-1;emergence=lightPhase=1;
            warmBurst=1;warmAmbient=warmTarget;emeraldBurst=1;
            scheduled=held=dragging=false;pointer=-1;last=0;
            spring.reset(selected*cellDp());pos=target=selected;invalidate();
        }
        void step(long now){
            scheduled=false;
            if(!animated()||!isAttachedToWindow()){reset();return;}
            double dt=last==0?1.0/60:Math.min(1.0/30,Math.max(0,(now-last)*1e-9));
            last=now;float cell=cellDp();
            boolean more=spring.step(target*cell,cell,held,dt);
            pos=(float)(spring.travel.x/cell);
            invalidate();
            lightPhase=Math.min(1,lightPhase+(float)dt/.38f);
            emergence=Math.min(1,emergence+(float)dt/.17f);
            if(emergence>=1)originSide=-1;
            warmBurst=Math.min(1,warmBurst+(float)dt/.62f);
            emeraldBurst=Math.min(1,emeraldBurst+(float)dt/.46f);
            if(warmAmbient!=warmTarget){
                warmAmbient+=(warmTarget-warmAmbient)*Math.min(1,(float)dt*(warmTarget>warmAmbient?8f:6f));
                if(Math.abs(warmAmbient-warmTarget)<.004f)warmAmbient=warmTarget;
            }
            if(more||lightPhase<1||emergence<1||warmBurst<1||emeraldBurst<1||warmAmbient!=warmTarget)schedule();else last=0;
        }
        final Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
        final Content behind;
        final GlassRail shell;
        final Path clip=new Path(), inner=new Path(), shape=new Path();
        Bitmap resting,active;
        boolean labelsReady;
        final int nx=84,ny=22;
        final float[] mesh=new float[2*(nx+1)*(ny+1)];
        private final float[] lightSample=new float[4];
        private final Runnable lightTick=this::onLightTick;
        private void onLightTick(){
            if(!u.glass||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
            u.light.sample(Dock.this,lightSample);
            shell.ambient(.5f+lightSample[0]*.42f,lightSample[2]);
            invalidate();
        }
        final android.view.ViewTreeObserver.OnScrollChangedListener scrolled=this::scrolled;
        void scrolled(){dirty=true;behind.invalidate();invalidate();}
        boolean dirty=true;
        void dirt(){dirty=true;invalidate();}
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            getViewTreeObserver().addOnScrollChangedListener(scrolled);
            if(u.glass)u.light.register(this,lightTick);
        }
        @Override protected void onDetachedFromWindow(){
            u.light.unregister(this,lightTick);
            getViewTreeObserver().removeOnScrollChangedListener(scrolled);reset();super.onDetachedFromWindow();
        }
        // Keep the real child clicks. Only take over once a primary pointer has
        // crossed the same 8 dp threshold as the original pointer capture.
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                pointer=e.getPointerId(0);down=touchX=e.getX();dragging=false;
                removeCallbacks(holdOther);
                if(animated()){
                    if((down<getWidth()*.5f?0:1)==selected){
                        held=true;shine(selected==0);schedule();
                    }else postDelayed(holdOther,120);
                }
            }else if(pointer>=0){
                int i=e.findPointerIndex(pointer);
                boolean lost=i<0||action==MotionEvent.ACTION_CANCEL||
                    action==MotionEvent.ACTION_POINTER_UP&&pointer==e.getPointerId(e.getActionIndex());
                if(!lost&&action==MotionEvent.ACTION_MOVE){
                    touchX=e.getX(i);
                    if(dragging||Math.abs(touchX-down)>u.dp(8)){
                        // Reduced motion affects rendering only. Drag capture and
                        // release hit-testing remain available in every theme.
                        if(!dragging){
                            removeCallbacks(holdOther);
                            if(!held)shine(touchX<down);
                        }
                        dragging=true;
                        if(animated()){
                            held=true;
                            target=Liquid.clamp(2*touchX/getWidth()-.5f);
                            schedule();
                        }
                    }
                }
                if(lost||action==MotionEvent.ACTION_UP){
                    removeCallbacks(holdOther);
                    boolean captured=dragging;
                    if(held&&animated()){
                        if(!lost&&touchX!=down)reversed=touchX<down;
                        lightPhase=Math.min(lightPhase,.49f);
                    }
                    pointer=-1;held=false;target=selected;
                    if(!lost&&captured){
                        float x=e.getX(i),y=e.getY(i),f=x/getWidth();
                        if(y>=-u.dp(16)&&y<=getHeight()+u.dp(16)&&x>=-u.dp(12)&&x<=getWidth()+u.dp(12)&&Math.abs(f-.5f)>=.07f){
                            int dest=f>.5f?1:0;
                            if(dest!=selected)getChildAt(dest).performClick();
                        }
                    }
                    if(captured||spring.lift.x!=0||selected!=pos||lightPhase<1)schedule();
                    if(captured||lost){
                        MotionEvent cancel=MotionEvent.obtain(e);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);cancel.recycle();
                        dragging=false;return true;
                    }
                }
            }
            return super.dispatchTouchEvent(e);
        }
        final View[] icons=new View[2];
        final TextView[] labels=new TextView[2];
        Dock(MainActivity a,int index,Content behind){
            super(a);this.a=a;this.behind=behind;u=a.u;target=pos=selected=index;
            shell=new GlassRail(u,false);reflectionBeam=new EdgeBeam(u);
            warmGlow=new RadialGradient(0,0,1,
                    new int[]{u.dark?0xffffd23f:0xffffdf6e,0x80ffc824,0x00ffbe00},
                    new float[]{0,.48f,1},Shader.TileMode.CLAMP);
            warmRimGlow=new RadialGradient(0,0,1,
                    new int[]{0xfffff6c2,0xffffcf33,0x00ffc400},
                    new float[]{0,.42f,1},Shader.TileMode.CLAMP);
            warmBody.setShader(warmGlow);
            warmRim.setStyle(Paint.Style.STROKE);
            warmRim.setShader(warmRimGlow);
            emeraldGlow=new RadialGradient(0,0,1,
                    new int[]{u.dark?0xff4ce89f:0xff28cc7a,0x661cc470,0x0016b868},
                    new float[]{0,.48f,1},Shader.TileMode.CLAMP);
            emeraldRimGlow=new RadialGradient(0,0,1,
                    new int[]{0xffe6fff2,0xff4ee89d,0x0018c06c},
                    new float[]{0,.45f,1},Shader.TileMode.CLAMP);
            emeraldBody.setShader(emeraldGlow);
            emeraldRim.setStyle(Paint.Style.STROKE);
            emeraldRim.setShader(emeraldRimGlow);
            selection.setColor(u.dark?0xff404145:0xffffffff);
            setWillNotDraw(false);setClipChildren(false);setClipToPadding(false);
            dockShadow(this,u);
            u.pad(this,RAIL_INSET,RAIL_INSET,RAIL_INSET,RAIL_INSET);
            for(int i=0;i<2;i++){
                final int page=i;
                LinearLayout hit=u.row();hit.setGravity(Gravity.CENTER);
                String name=i==0?"练习":"我";
                hit.addView(icons[i]=u.icon(i==0?"book":"person",u.ink,RAIL_ICON),u.dp(RAIL_ICON),u.dp(RAIL_ICON));
                hit.addView(new View(a),u.dp(7),1);
                TextView label=labels[i]=u.text(name,14,u.ink,true);
                label.setSingleLine();label.setGravity(Gravity.CENTER);
                label.setTextSize(Math.min(14f,18f/getResources().getConfiguration().fontScale));
                hit.addView(label,WRAP_CONTENT,WRAP_CONTENT);
                hit.setOnClickListener(v->select(page));hit.setFocusable(true);
                addView(hit,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
            }
            syncLabels();
        }
        int tabColor(boolean on){return railInk(u,on);}
        void syncLabels(){
            for(int i=0;i<2;i++){
                boolean on=selected==i;
                getChildAt(i).setSelected(on);icons[i].setSelected(on);
                int color=tabColor(on);
                ((Ui.Glyph)icons[i]).paint.setColor(color);icons[i].invalidate();
                labels[i].setTextColor(color);
            }
        }
        void select(int index){
            if(index==selected){
                for(int i=0;i<behind.getChildCount();i++){
                    View v=behind.getChildAt(i);
                    if(v.getVisibility()==VISIBLE&&v instanceof ScrollView)((ScrollView)v).smoothScrollTo(0,0);
                }
                return;
            }
            if(animated()&&Math.abs(pos-index)>.12f)shine(index<pos);
            selected=index;target=index;held=false;
            syncLabels();a.tab(index);dirt();schedule();
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e){return dragging;}
        @Override public boolean onTouchEvent(MotionEvent e){return true;}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            if(w<=0||h<=0)return;
            reset();
            int m=getPaddingLeft();
            clip.reset();clip.addRoundRect(0,0,w,h,h*.5f,h*.5f,Path.Direction.CW);
            float bevel=Math.min(h*.25f,u.dp(6));
            inner.reset();inner.addRoundRect(bevel,bevel,w-bevel,h-bevel,h*.5f-bevel,h*.5f-bevel,Path.Direction.CW);
            if(!u.glass)return;
            pressureLight.setShader(highlight);counterLight.setShader(counter);
            int tint=u.dark?0xff121823:0xfff4f8fc;
            contrast.setShader(new RadialGradient(0,0,1,
                    new int[]{Ui.alpha(tint,95),Ui.alpha(tint,68),Ui.alpha(tint,0)},
                    new float[]{0,.43f,1},Shader.TileMode.CLAMP));
            shell.setBounds(0,0,w,h);
            caustic=GlassRail.lensLip(Math.max(1,(w-2*m)/2),Math.max(1,h-2*m),u.dark);
            halo=makeHalo(caustic.getWidth(),caustic.getHeight());
            resting=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            active=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            labelsReady=false;dirt();
        }
        // Only the exposed area casts a shadow. Filling the centre here
        // would tint the transmitted background on every pressure frame.
        Bitmap makeHalo(int w,int h){
            int pad=u.dp(22);
            Bitmap b=Bitmap.createBitmap(w+pad*2,h+pad*2,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(b);
            Paint blur=new Paint(Paint.ANTI_ALIAS_FLAG);
            blur.setColor(u.dark?0xad000000:0x55334861);
            blur.setMaskFilter(new BlurMaskFilter(u.dp(9),BlurMaskFilter.Blur.NORMAL));
            c.drawRoundRect(pad,pad+u.dp(3),pad+w,pad+h+u.dp(3),h*.5f,h*.5f,blur);
            blur.setMaskFilter(null);blur.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            c.drawRoundRect(pad,pad,pad+w,pad+h,h*.5f,h*.5f,blur);
            b.prepareToDraw();return b;
        }
        // One hardware page strip feeds both surfaces. Use a continuous
        // normal field where available; older renderers sample the same strip
        // through nested cross sections, without drawing the page again.
        boolean frost(Canvas c,float cx,float hx,float hy,float pressure){
            boolean warped=false;
            int w=getWidth(),h=getHeight();
            if(behind.overlap&&behind.optics!=null&&c.isHardwareAccelerated()){
                warped=behind.optics.warp(w,h,cx,hx,hy,pressure);
                c.save();c.clipPath(clip);
                if(warped)behind.optics.frost(c,this,u.wash,dirty);
                else{
                    c.save();c.scale(1.067f,1.27f,w*.5f,h*.5f);
                    behind.optics.frost(c,this,u.wash,dirty);c.restore();
                    c.clipPath(inner);behind.optics.frost(c,this,u.wash,false);
                }
                c.restore();
            }else if(behind.optics==null){
                filter.setColor(Ui.alpha(u.wash,153));c.drawRoundRect(0,0,w,h,h,h,filter);
                filter.setAlpha(255);
            }
            dirty=false;
            float glint=.21f+.58f*pos;
            shell.light(glint+(touchX/w-glint)*pressure*.64f,pressure);
            float r=hy/(1+.043f*pressure),half=hx/(1+.012f*pressure);
            shape.rewind();shape.addRoundRect(cx-half,h*.5f-r,cx+half,h*.5f+r,r,r,Path.Direction.CW);
            c.save();c.clipOutPath(shape);shell.draw(c);c.restore();
            return warped;
        }
        private static final float[] inset={0,.055f,.123f,.211f,.325f,.44f};
        private static final float[] zoom={-.19f,-.11f,.051f,.095f,.035f,0};
        void refract(Canvas c,float cx,float cy,float hx,float hy,float pressure,boolean warped){
            shape.rewind();
            shape.addRoundRect(-hx,-hy,hx,hy,hy,hy,Path.Direction.CW);
            c.save();c.clipPath(shape);
            if(behind.overlap&&behind.optics!=null&&c.isHardwareAccelerated()){
                c.save();
                if(warped){
                    if(pressure>0){c.translate(-cx,-cy);behind.optics.frost(c,this,u.wash,false);}
                }else{
                    for(int pass=0;pass<inset.length;pass++){
                        float d=hy*inset[pass];
                        if(pass!=0){
                            shape.rewind();
                            shape.addRoundRect(-hx+d,-hy+d,hx-d,hy-d,hy-d,hy-d,Path.Direction.CW);
                            c.clipPath(shape);
                        }
                        float swing=zoom[pass]*(1+.34f*pressure),center=1+.08f*pressure;
                        c.save();c.scale(center+swing*.71f,center+swing*1.58f);c.translate(-cx,-cy);
                        behind.optics.frost(c,this,u.wash,false);
                        c.restore();
                    }
                }
                c.restore();
            }
            c.translate(-cx,-cy);
            shell.transmitted(c,cx,hx,hy,getPaddingLeft(),pressure);
            c.restore();
        }
        float lift(){return Liquid.clamp((float)spring.lift.x);}
        float swell(){return (float)Math.max(-.08,Math.min(1.12,spring.lift.x));}
        @Override protected void onDraw(Canvas c){
            if(u.glass&&resting!=null&&!labelsReady){
                paintKeys(resting,false);paintKeys(active,true);
                syncLabels();labelsReady=true;
            }
            float m=getPaddingLeft(),w=(getWidth()-2*m)*.5f,h=getHeight()-2*m;
            float x=m+w*pos;
            if(!u.glass){
                filter.setColor(u.surface);c.drawRoundRect(0,0,getWidth(),getHeight(),h,h,filter);
                filter.setColor(u.soft);c.drawRoundRect(x,m,x+w,m+h,h,h,filter);return;
            }
            float level=lift(),s=swell(),open=Liquid.smooth(emergence);
            float baseX=x+w*.5f,cy=m+h*.5f;
            float cx=baseX+(down-baseX)*(1-open);
            float hx=w*.5f*(1+.105f*s)*(.49f+.51f*open),hy=h*.5f*(1+.29f*s)*(.55f+.45f*open);
            c.save();
            c.scale(1+.012f*level,1+.043f*level,getWidth()*.5f,getHeight()*.5f);
            boolean warped=frost(c,cx,hx,hy,level);
            c.restore();
            float pulse=WindowWave.ramp(lightPhase,0,.21f)*(1-WindowWave.ramp(lightPhase,.45f,1));
            if(originSide>=0){
                float edge=m+originSide*w;
                selection.setAlpha(Math.round(218*(1-open)));
                c.drawRoundRect(edge,m,edge+w,m+h,h*.5f,h*.5f,selection);
            }
            c.save();c.translate(cx,cy);
            glassBox.set(-hx,-hy,hx,hy);
            float px=u.dp(22)*hx*2/caustic.getWidth(),py=u.dp(22)*hy*2/caustic.getHeight();
            shadowBounds.set(-hx-px,-hy-py,hx+px,hy+py);
            contactShadow.setAlpha(Math.round((37+167*level)*open));
            c.drawBitmap(halo,null,shadowBounds,contactShadow);
            refract(c,cx,cy,hx,hy,level,warped);
            // The resting highlight dissolves as the lens opens. The
            // refracted background stays visible in a thin band at rest.
            selection.setAlpha(Math.round((u.dark?212:239)*open*(1-.95f*Liquid.smooth(level))));
            c.drawRoundRect(glassBox,hy,hy,selection);
            underGlass.setAlpha(Math.round((28+220*level)*open));
            c.drawBitmap(caustic,null,glassBox,underGlass);
            if(level>.002f){
                float offset=Math.min(hx*.82f,Math.max(-hx*.82f,touchX-cx));
                float focus=pointer>=0?offset:(reversed?-.53f:.53f)*hx;
                lighting.setScale(hx*.8f,hy*.83f);lighting.postTranslate(focus,-hy);
                highlight.setLocalMatrix(lighting);
                pressureLight.setAlpha(Math.round(level*(u.dark?56:153)));
                c.drawRoundRect(glassBox,hy,hy,pressureLight);
                reflection.setScale(hx*.68f,hy*.58f);reflection.postTranslate(-focus,hy);
                counter.setLocalMatrix(reflection);counterLight.setAlpha(Math.round(level*(u.dark?34:103)));
                c.drawRoundRect(glassBox,hy,hy,counterLight);
            }
            float edgeTravel=Liquid.clamp(Math.abs((float)spring.travel.v)/480f);
            float glimmer=Math.max(pulse,((u.dark?.36f:.54f)+.33f*edgeTravel)*level)*open;
            if(glimmer>.005f){
                if(reversed)c.scale(-1,1);
                c.translate(-hx,-hy);
                reflectionBeam.tab(c,2*hx,2*hy,.19f+.65f*(held?.5f*lightPhase+.5f*Liquid.clamp(pos):lightPhase),
                        glimmer*(u.dark?.98f:1.12f));
            }
            c.restore();
            float burstEnergy=WindowWave.ramp(warmBurst,0,.14f)*(1-WindowWave.ramp(warmBurst,.16f,1));
            float warmEnergy=Math.max(warmAmbient*(u.dark?.22f:.18f),burstEnergy);
            if(warmEnergy>.004f){
                float dw=getWidth(),dh=getHeight();
                c.save();c.clipPath(clip);
                warmMat.setScale(dw*(.28f+.24f*burstEnergy),dh*(.85f+.35f*burstEnergy));
                warmMat.postTranslate(dw,dh*.5f);
                warmGlow.setLocalMatrix(warmMat);
                warmBody.setAlpha(Math.round(255*warmEnergy*(u.dark?.44f:.50f)));
                c.drawRoundRect(0,0,dw,dh,dh*.5f,dh*.5f,warmBody);
                c.restore();
                float rimStroke=u.dp(1.5f+1.2f*burstEnergy);
                float rimRadius=dh*(.72f+.45f*burstEnergy);
                warmMat.setScale(rimRadius,rimRadius);
                warmMat.postTranslate(dw-u.dp(2),dh*.5f);
                warmRimGlow.setLocalMatrix(warmMat);
                warmRim.setStrokeWidth(rimStroke);
                warmRim.setAlpha(Math.round(255*warmEnergy*(u.dark?.86f:.92f)));
                float hs=rimStroke*.5f;
                c.drawRoundRect(hs,hs,dw-hs,dh-hs,dh*.5f-hs,dh*.5f-hs,warmRim);
            }
            float greenEnergy=WindowWave.ramp(emeraldBurst,0,.16f)*(1-WindowWave.ramp(emeraldBurst,.20f,1));
            if(greenEnergy>.004f){
                float dw=getWidth(),dh=getHeight();
                c.save();c.clipPath(clip);
                warmMat.setScale(dw*(.36f+.22f*greenEnergy),dh*(.72f+.28f*greenEnergy));
                warmMat.postTranslate(dw*.62f,0);
                emeraldGlow.setLocalMatrix(warmMat);
                emeraldBody.setAlpha(Math.round(255*greenEnergy*(u.dark?.34f:.38f)));
                c.drawRoundRect(0,0,dw,dh,dh*.5f,dh*.5f,emeraldBody);
                c.restore();
                float gs=u.dp(1.2f+.9f*greenEnergy);
                float gr=dw*(.34f+.22f*greenEnergy);
                warmMat.setScale(gr,gr);
                warmMat.postTranslate(dw*.62f,u.dp(1));
                emeraldRimGlow.setLocalMatrix(warmMat);
                emeraldRim.setStrokeWidth(gs);
                emeraldRim.setAlpha(Math.round(255*greenEnergy*(u.dark?.72f:.80f)));
                float hgs=gs*.5f;
                c.drawRoundRect(hgs,hgs,dw-hgs,dh-hgs,dh*.5f-hgs,dh*.5f-hgs,emeraldRim);
            }
            if(behind.overlap&&level>.01f){
                contrast.setAlpha(Math.round(245*level));
                for(int i=0;i<2;i++){
                    c.save();c.translate(m+w*(i+.5f),cy);
                    c.scale(w*.55f,h*.46f);
                    c.drawCircle(0,0,1,contrast);
                    c.restore();
                }
            }
        }
        // Capture glyphs exactly once per layout. The original views still own
        // the hit targets and the accessibility labels.
        private void paintKeys(Bitmap b,boolean on){
            Canvas c=new Canvas(b);
            for(int i=0;i<2;i++){
                View key=getChildAt(i);
                int color=tabColor(on);
                ((Ui.Glyph)icons[i]).paint.setColor(color);icons[i].setSelected(on);labels[i].setTextColor(color);
                c.save();c.translate(key.getLeft(),key.getTop());key.draw(c);c.restore();
            }
        }
        @Override protected void dispatchDraw(Canvas c){
            if(!u.glass||resting==null||(lift()<=.001f&&Math.abs(selected-pos)<.001f)){super.dispatchDraw(c);return;}
            float p=lift();
            int w=getWidth(),h=getHeight();float m=getPaddingLeft(),cell=(w-2*m)*.5f,cx=m+cell*(pos+.5f),cy=h*.5f;
            float open=Liquid.smooth(emergence);
            cx+=(down-cx)*(1-open);
            float radius=(cy-m)*(1+.29f*swell())*(.55f+.45f*open);
            float half=cell*.5f*(1+.105f*swell())*(.49f+.51f*open);
            float flat=Math.max(0,half-radius);
            shape.rewind();shape.addRoundRect(cx-half,cy-radius,cx+half,cy+radius,radius,radius,Path.Direction.CW);
            // Both colour passes sample the same continuous surface. A
            // character crossing the rim changes colour without losing strokes.
            float band=radius*.65f;
            int k=0;
            for(int j=0;j<=ny;j++)for(int i=0;i<=nx;i++){
                float x=i*(float)w/nx,y=j*(float)h/ny,dx=x-cx,dy=y-cy;
                float ax=dx-Math.max(-flat,Math.min(flat,dx));
                float dist=(float)Math.sqrt(ax*ax+dy*dy);
                float inner=radius-dist;
                float mag=.091f*p*Liquid.smooth((inner+.24f*band)/(1.14f*band));
                float lip=GlassRail.lobe((inner-.14f*band)/(.92f*band));
                float bend=band*.21f*lip*p/Math.max(1,dist);
                mesh[k++]=x+dx*mag+ax*bend;mesh[k++]=y+dy*(mag+bend);
            }
            c.save();c.clipOutPath(shape);c.drawBitmapMesh(resting,nx,ny,mesh,0,null,0,filter);c.restore();
            c.save();c.clipPath(shape);c.drawBitmapMesh(active,nx,ny,mesh,0,null,0,filter);c.restore();
        }
    }
    static final class Ring extends FrameLayout {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Ui u;final float ratio;final float width;
        Ring(Ui u,int done,int total,boolean big){
            super(u.c);this.u=u;ratio=total==0?0:(float)done/total;setWillNotDraw(false);width=u.dp(big?5.5f:1.7f);
            p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
            if(big){
                LinearLayout t=u.row();t.setGravity(Gravity.CENTER);
                t.addView(u.text(""+done,total<100?21:17,u.ink,true));t.addView(u.text("/"+total,total<100?13:11,u.muted,false));addView(t,new LayoutParams(MATCH_PARENT,MATCH_PARENT));
            }else if(done==total&&total!=0){
                addView(u.icon("check",Color.WHITE,13),new LayoutParams(u.dp(13),u.dp(13),Gravity.CENTER));
            }
            setContentDescription("已完成 "+done+" 题，共 "+total+" 题");
        }
        protected void onDraw(Canvas g){
            float r=(getWidth()-width-2)/2,h=getWidth()/2f;
            p.setColor(u.dark ? (width > u.dp(3) ? 0xff3b4250 : 0xff545d6e)
                    : (width > u.dp(3) ? 0xffcdd9e8 : 0xffb7c4d4));
            g.drawCircle(h,h,r,p);
            if(ratio>=1&&width<=u.dp(3)){p.setStyle(Paint.Style.FILL);p.setColor(0xff15a358);g.drawCircle(h,h,h,p);p.setStyle(Paint.Style.STROKE);return;}
            p.setColor(ratio>=1?(u.dark?u.green:0xff18b25f):u.blue);
            if(ratio>0)g.drawArc(h-r,h-r,h+r,h+r,-90,360*ratio,false,p);
        }
    }
    // Same independent size and rim tracks as panels.js. The child always has
    // its natural dimensions. Only the outer crop and following rows move.
    static final class Fold extends FrameLayout {
        private static final PathInterpolator IN=new PathInterpolator(.29f,.13f,.22f,1);
        private static final PathInterpolator OUT=new PathInterpolator(.32f,.02f,.32f,1);
        private final Ui u;
        private final Path crop=new Path();
        private EdgeBeam beam;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private int natural,widthSpec;
        private float glow;
        private float insetL,insetT,insetR,insetB,radiusDp=16f;
        private boolean topRounded;
        private ValueAnimator motion;
        float fraction;
        boolean open;
        Fold(Ui u){
            super(u.c);this.u=u;setVisibility(GONE);setClipChildren(true);
        }
        Fold contour(float lDp,float tDp,float rDp,float bDp,float radiusDp,boolean topRounded){
            insetL=lDp;insetT=tDp;insetR=rDp;insetB=bDp;
            this.radiusDp=radiusDp;this.topRounded=topRounded;
            return this;
        }
        void toggle(){
            open=!open;
            if(!u.glass||!ValueAnimator.areAnimatorsEnabled()){settle();return;}
            if(motion!=null){
                // Reverse the original timeline, including the easing and the glow.
                // Before the first frame there's no distance left to travel back.
                if(fraction==(open?1f:0f))settle();else motion.reverse();
                return;
            }
            setVisibility(VISIBLE);
            View parent=getParent() instanceof View?(View)getParent():null;
            int w=parent==null?getWidth():parent.getWidth()-parent.getPaddingLeft()-parent.getPaddingRight();
            if(w<=0||getChildCount()==0){settle();return;}
            measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.UNSPECIFIED);
            if(natural<=0){settle();return;}
            if(beam==null)beam=new EdgeBeam(u);
            FoldRim.get(u,Math.max(1,w-u.dp(insetL)-u.dp(insetR)),radiusDp); // Prepare the two static strips before the animation clock starts.
            final boolean opening=open;
            motion=ValueAnimator.ofFloat(0,1);
            motion.setDuration(duration(natural/u.density,opening));
            motion.setInterpolator(new LinearInterpolator());
            motion.addUpdateListener(v->{
                float t=v.getAnimatedFraction();
                fraction=opening?IN.getInterpolation(t):1-OUT.getInterpolation(t);
                glow=light(opening?t:1-t);
                requestLayout();invalidate();
            });
            motion.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator animation){
                    if(animation==motion){motion=null;settle();}
                }
            });
            motion.start();
        }
        static long duration(float dp,boolean opening){
            return Math.round(Math.min(405,265+dp*.135)*(opening?1:.83));
        }
        static float light(float t){
            if(t<.24f)return t/.24f;
            if(t<.52f)return 1-.31f*(t-.24f)/.28f;
            return t<.94f?.69f*(.94f-t)/.42f:0;
        }
        private void settle(){
            if(motion!=null){
                motion.removeAllListeners();motion.removeAllUpdateListeners();motion.cancel();motion=null;
            }
            fraction=open?1:0;glow=0;
            setVisibility(open?VISIBLE:GONE);
            requestLayout();invalidate();
        }
        @Override protected void onDetachedFromWindow(){
            if(motion!=null)settle();
            super.onDetachedFromWindow();
        }
        @Override protected void onMeasure(int w,int h){
            if(motion==null||natural==0||w!=widthSpec||getChildCount()==0||getChildAt(0).isLayoutRequested()){
                super.onMeasure(w,MeasureSpec.UNSPECIFIED);
                natural=getMeasuredHeight();widthSpec=w;
            }
            setMeasuredDimension(getMeasuredWidth(),Math.round(natural*fraction));
        }
        @Override protected void dispatchDraw(Canvas g){
            int h=getHeight(),w=getWidth();
            if(h<=0||w<=0)return;
            if(motion==null){super.dispatchDraw(g);return;}
            float cl=u.dp(insetL),ct=u.dp(insetT),cr=w-u.dp(insetR),cb=h-u.dp(insetB);
            int cw=Math.round(cr-cl),ch=Math.round(cb-ct);
            if(cw<=2||ch<=2){
                g.save();g.clipRect(0,0,w,h);
                super.dispatchDraw(g);
                g.restore();
                return;
            }
            float r=u.dp(radiusDp);
            float effR=Math.min(r,Math.min(cw,ch)*.5f);
            crop.rewind();
            if(topRounded)crop.addRoundRect(cl,ct,cr,cb,effR,effR,Path.Direction.CW);
            else crop.addRoundRect(cl,ct-effR,cr,cb,effR,effR,Path.Direction.CW);
            g.save();g.clipPath(crop);
            super.dispatchDraw(g);
            if(glow>0){
                paint.setAlpha(Math.round(glow*134));
                g.save();g.translate(cl,ct);
                FoldRim.get(u,cw,radiusDp).draw(g,ch,paint,topRounded);
                if(topRounded){
                    beam.draw(g,cw,0,ch,effR,effR,effR,fraction,glow,1-fraction,.96f);
                }else{
                    g.clipRect(0,0,cw,ch);
                    beam.draw(g,cw,-effR,ch,effR,effR,effR,fraction,glow,1-fraction,.96f);
                }
                g.restore();
            }
            g.restore();
        }
    }
}
