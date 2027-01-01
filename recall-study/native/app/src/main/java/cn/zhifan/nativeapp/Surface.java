package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Shared lighting for sheets, small controls and the rim of the study paper.
 * The middle stays almost flat so a full page of type remains easy to read. */
final class Surface extends GradientDrawable {
    private final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inside=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint face,keyPool,bouncePool;
    private final Matrix poolMatrix;
    private final Paint liveRim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint liveOpp=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint liveGlint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint livePool=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix liveMat=new Matrix();
    private final float[] sample=new float[8];
    private final Runnable tick=this::invalidateSelf;
    private RadialGradient liveRimGrad,liveOppGrad,liveGlintGrad,livePoolGrad;
    private View host;
    private View.OnAttachStateChangeListener attachListener;
    private final Ui ui;
    private final float corner;
    private final GlassFinish finish;
    private final int accent;
    private final int base;

    Surface(Ui u,int base,float radius) {
        this(u,base,radius,0);
    }
    Surface(Ui u,int base,float radius,int accent) {
        ui=u;corner=radius;this.accent=accent;this.base=base;
        setCornerRadius(corner);
        liveRim.setStyle(Paint.Style.STROKE);
        liveRim.setStrokeWidth(Math.max(1f,u.density*(u.dark?1.10f:.90f)));
        liveOpp.setStyle(Paint.Style.STROKE);
        liveOpp.setStrokeWidth(Math.max(1f,u.density*.85f));
        liveGlint.setStyle(Paint.Style.STROKE);
        liveGlint.setStrokeWidth(Math.max(1f,u.density*.90f));
        finish=accent==0&&!u.dark?new GlassFinish(u,base,base==u.bg?GlassFinish.WELL:GlassFinish.PAPER):null;
        if(finish!=null){
            face=keyPool=bouncePool=null;poolMatrix=null;
            setColor(Color.TRANSPARENT);return;
        }
        if(accent!=0){
            face=new Paint(Paint.ANTI_ALIAS_FLAG);
            keyPool=new Paint(Paint.ANTI_ALIAS_FLAG);
            bouncePool=new Paint(Paint.ANTI_ALIAS_FLAG);
            poolMatrix=new Matrix();
            setColor(Color.TRANSPARENT);
            rim.setStyle(Paint.Style.STROKE);
            inside.setStyle(Paint.Style.STROKE);
            return;
        }
        face=keyPool=bouncePool=null;poolMatrix=null;
        setOrientation(Orientation.TL_BR);
        if(base==u.bg){
            // Dark recessed well: deeper translucent cavity with subtle bottom catchlight.
            int top=0xff10131a, mid=0xff12151e, bot=0xff151923;
            setColors(new int[]{Ui.alpha(top,218),Ui.alpha(mid,208),Ui.alpha(bot,214)});
        }else{
            // Dark glass card: cool translucent slate-blue tint letting backdrop glow breathe.
            int light=u.mix(base,0xffd6e6ff,.075f);
            int shade=u.mix(base,0xff5a7396,.05f);
            setColors(new int[]{Ui.alpha(light,228),Ui.alpha(base,216),Ui.alpha(shade,224)});
        }
        rim.setStyle(Paint.Style.STROKE);
        inside.setStyle(Paint.Style.STROKE);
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
    private void initLiveShaders(){
        boolean dark=ui.dark;
        float[] gStops=new float[]{0f,.30f,.64f,1f};
        if(accent==0){
            liveRimGrad=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0x98e4f3ff,0x529ad0ff,0x165a9ce8,0x005a9ce8}
                        :new int[]{0xa4ffffff,0x6484c2fa,0x1e4e94e0,0x004e94e0},
                    gStops,Shader.TileMode.CLAMP);
            liveOppGrad=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0x6e68b4ff,0x364f8ae0,0x0e3e68c0,0x003e68c0}
                        :new int[]{0x68589ce8,0x305c98e0,0x0c4c84d0,0x004c84d0},
                    gStops,Shader.TileMode.CLAMP);
            liveGlintGrad=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0xdcf2fbff,0x64a8dcff,0x1464a8ff,0x0064a8ff}
                        :new int[]{0xb8ffffff,0x6ecaeaff,0x1668b4ff,0x0068b4ff},
                    gStops,Shader.TileMode.CLAMP);
            livePoolGrad=new RadialGradient(0f,0f,1f,
                    dark?new int[]{0x1888c8ff,0x0958a2ee,0x024286e0,0x004286e0}
                        :new int[]{0x28ffffff,0x1470b8f8,0x054894e6,0x004894e6},
                    gStops,Shader.TileMode.CLAMP);
        }else{
            int rimCol=Ui.alpha(ui.mix(accent,Color.WHITE,dark?.72f:.78f),dark?156:196);
            int oppCol=Ui.alpha(accent,dark?92:78);
            int glintCol=Ui.alpha(ui.mix(accent,Color.WHITE,dark?.86f:.92f),dark?212:240);
            int poolCol=Ui.alpha(ui.mix(accent,Color.WHITE,dark?.32f:.42f),dark?14:11);
            liveRimGrad=new RadialGradient(0f,0f,1f,
                    new int[]{rimCol,Ui.alpha(rimCol,dark?80:98),Ui.alpha(accent,dark?22:24),rimCol&0x00ffffff},
                    gStops,Shader.TileMode.CLAMP);
            liveOppGrad=new RadialGradient(0f,0f,1f,
                    new int[]{oppCol,Ui.alpha(accent,dark?42:34),Ui.alpha(accent,dark?10:8),oppCol&0x00ffffff},
                    gStops,Shader.TileMode.CLAMP);
            liveGlintGrad=new RadialGradient(0f,0f,1f,
                    new int[]{glintCol,Ui.alpha(glintCol,dark?90:108),Ui.alpha(accent,dark?20:22),glintCol&0x00ffffff},
                    gStops,Shader.TileMode.CLAMP);
            livePoolGrad=new RadialGradient(0f,0f,1f,
                    new int[]{poolCol,Ui.alpha(poolCol,dark?7:5),Ui.alpha(poolCol,dark?2:2),poolCol&0x00ffffff},
                    gStops,Shader.TileMode.CLAMP);
        }
        liveRim.setShader(liveRimGrad);
        liveOpp.setShader(liveOppGrad);
        liveGlint.setShader(liveGlintGrad);
        livePool.setShader(livePoolGrad);
        livePool.setDither(true);
    }
    @Override protected void onBoundsChange(Rect box) {
        super.onBoundsChange(box);
        if(box.isEmpty()||ui==null)return;
        initLiveShaders();
        if(finish!=null){finish.resize(box);return;}
        int w=box.width(),h=box.height();
        boolean small=h<ui.dp(70);
        float lens=small?1:.82f;
        rim.setStrokeWidth(Math.max(1,ui.density*(small?.92f:.85f)));
        inside.setStrokeWidth(ui.density*(small?2.2f:3.2f));
        if(accent!=0){
            // Thin clear-ice semantic glass card: crisp frosted-white/obsidian center + asymmetric
            // 0.59/0.41 diagonal specular rim (never heavy solid-painted blue/yellow slabs).
            int[] tint=ui.dark
                    ?new int[]{
                        Ui.alpha(ui.mix(0xff1e222b,accent,.13f),228),
                        Ui.alpha(ui.mix(0xff171a22,accent,.07f),214),
                        Ui.alpha(ui.mix(0xff1c202a,accent,.14f),224)}
                    :new int[]{
                        0xe2ffffff,
                        Ui.alpha(ui.mix(Color.WHITE,accent,.06f),192),
                        Ui.alpha(ui.mix(Color.WHITE,accent,.11f),206)};
            face.setShader(new LinearGradient(box.left,box.top,box.right,box.bottom,tint,
                new float[]{0f,.52f,1f},Shader.TileMode.CLAMP));

            int keyCol=ui.dark?Ui.alpha(ui.mix(accent,Color.WHITE,.82f),24):0x84ffffff;
            int bounceCol=ui.dark?Ui.alpha(accent,28):Ui.alpha(accent,28);
            setPool(keyPool,box.left+.18f*w,box.top+.02f*h,.38f*w,.26f*h,-8,keyCol);
            setPool(bouncePool,box.right-.18f*w,box.bottom-.03f*h,.34f*w,.28f*h,-6,bounceCol);

            float ax=.59f/Math.max(1,w), ay=.41f/Math.max(1,h), sc=1f/(ax*ax+ay*ay);
            float ex=box.left+ax*sc, ey=box.top+ay*sc;
            rim.setStrokeWidth(Math.max(1f,ui.density*.85f));
            inside.setStrokeWidth(Math.max(1f,ui.density*(small?1.10f:1.25f)));
            if(ui.dark){
                rim.setShader(new LinearGradient(box.left,box.top,ex,ey,
                    new int[]{
                        Ui.alpha(ui.mix(accent,Color.WHITE,.86f),196),
                        Ui.alpha(ui.mix(accent,Color.WHITE,.32f),116),
                        Ui.alpha(accent,54),
                        Ui.alpha(ui.mix(accent,Color.WHITE,.52f),156)},
                    new float[]{0f,.28f,.62f,1f},Shader.TileMode.CLAMP));
                inside.setShader(new LinearGradient(box.left,box.top,ex,ey,
                    new int[]{
                        Ui.alpha(ui.mix(accent,Color.WHITE,.65f),26),
                        Ui.alpha(accent,6),
                        Ui.alpha(accent,18)},
                    new float[]{0f,.50f,1f},Shader.TileMode.CLAMP));
            }else{
                rim.setShader(new LinearGradient(box.left,box.top,ex,ey,
                    new int[]{
                        0xb8ffffff,
                        0x96f0f8ff,
                        Ui.alpha(ui.mix(accent,Color.WHITE,.34f),84),
                        Ui.alpha(accent,54),
                        Ui.alpha(ui.mix(accent,Color.WHITE,.40f),96),
                        0xb4ffffff},
                    new float[]{0f,.14f,.34f,.54f,.76f,1f},Shader.TileMode.CLAMP));
                inside.setShader(new LinearGradient(box.left,box.top,ex,ey,
                    new int[]{
                        0x44ffffff,
                        Ui.alpha(accent,10),
                        0x34ffffff},
                    new float[]{0f,.50f,1f},Shader.TileMode.CLAMP));
            }
            return;
        }
        if(colorsMatchWell(ui)){
            // Recessed dark well: dimmer upper edge, gentle lower catchlight.
            inside.setStrokeWidth(ui.density*1.8f);
            rim.setShader(new LinearGradient(0,0,w,h,
                new int[]{Ui.alpha(0xffc8dcff,48),Ui.alpha(0xff8ea6c8,28),Ui.alpha(0xff9bb6dc,38),Ui.alpha(0xffd2e4ff,72)},
                new float[]{0,.36f,.68f,1},Shader.TileMode.CLAMP));
            inside.setShader(new LinearGradient(0,0,w*.65f,h,
                new int[]{Ui.alpha(0xff000000,32),Ui.alpha(0xff101622,12),Ui.alpha(0xff7ca0d0,12),Ui.alpha(0xffc8dcff,20)},
                new float[]{0,.30f,.72f,1},Shader.TileMode.CLAMP));
            return;
        }
        // Dark glass card: asymmetric ice-white/cool-blue directional rim & 2.4dp bevel.
        inside.setStrokeWidth(ui.density*2.4f);
        int topRim=Ui.alpha(0xffeaf4ff,Math.round(134*lens));
        int midRim=Ui.alpha(0xff9eb6d6,Math.round(52*lens));
        int lowRim=Ui.alpha(0xff8aa6cb,Math.round(40*lens));
        int endRim=Ui.alpha(0xffd8eaff,Math.round(118*lens));
        rim.setShader(new LinearGradient(0,0,w,h,new int[]{topRim,midRim,lowRim,endRim},
            new float[]{0,.36f,.67f,1},Shader.TileMode.CLAMP));
        inside.setShader(new LinearGradient(0,0,w*.62f,h,new int[]{
            Ui.alpha(0xffeef6ff,30),Ui.alpha(0xff8aa8d0,10),Ui.alpha(0xff7090b8,8),
            Ui.alpha(0xff84a4cc,12),Ui.alpha(0xffd8ecff,22)},
            new float[]{0,.22f,.62f,.84f,1},Shader.TileMode.CLAMP));
    }
    private boolean colorsMatchWell(Ui u){
        int[] cs=getColors();
        return cs!=null&&cs.length>0&&(cs[0]&0xffffff)==0x10131a&&u.dark;
    }
    private void setPool(Paint p,float x,float y,float rx,float ry,float angle,int color){
        RadialGradient glow=new RadialGradient(0,0,1,color,color&0x00ffffff,Shader.TileMode.CLAMP);
        poolMatrix.setScale(Math.max(1f,rx),Math.max(1f,ry));
        poolMatrix.postRotate(angle);
        poolMatrix.postTranslate(x,y);
        glow.setLocalMatrix(poolMatrix);
        p.setShader(glow);
    }
    @Override public void draw(Canvas c){
        if(finish!=null){
            finish.draw(c,getBounds(),corner,getAlpha());
            super.draw(c); // optional semantic stroke, e.g. today's calendar cell
            drawLive(c);
            return;
        }
        if(accent!=0){
            Rect b=getBounds();
            int a=getAlpha();
            face.setAlpha(a);
            c.drawRoundRect(b.left,b.top,b.right,b.bottom,corner,corner,face);
            keyPool.setAlpha(a);
            c.drawRoundRect(b.left,b.top,b.right,b.bottom,corner,corner,keyPool);
            bouncePool.setAlpha(a);
            c.drawRoundRect(b.left,b.top,b.right,b.bottom,corner,corner,bouncePool);
            stroke(c,inside);stroke(c,rim);
            drawLive(c);
            return;
        }
        super.draw(c);
        stroke(c,inside);stroke(c,rim);
        drawLive(c);
    }
    private void drawLive(Canvas c){
        if(!ui.glass||ui.light==null||liveRimGrad==null||!ValueAnimator.areAnimatorsEnabled())return;
        Rect b=getBounds();
        int w=b.width(),h=b.height(),a=getAlpha();
        if(w<=0||h<=0||a<=0)return;
        ui.light.sampleSurface(host,sample);
        float p1x=sample[0],p1y=sample[1],p1Energy=sample[2],p1Spread=sample[3];
        float p2x=sample[4],p2y=sample[5],p2Energy=sample[6],glint=sample[7];
        float baseVis=a/255f;
        float cx=b.left+w*.5f,cy=b.top+h*.5f;
        float ang1=(float)Math.toDegrees(Math.atan2(p1y,p1x))+90f;
        float ang2=(float)Math.toDegrees(Math.atan2(p2y,p2x))+90f;

        if(accent==0){
            liveMat.setScale(Math.max(w*.56f,108f*ui.density)*p1Spread,Math.max(h*.72f,86f*ui.density));
            liveMat.postRotate(ang1);
            liveMat.postTranslate(cx+p1x*w*.50f,cy+p1y*h*.50f);
            livePoolGrad.setLocalMatrix(liveMat);
            livePool.setAlpha(Math.min(255,Math.round(255f*baseVis*(0.16f+0.72f*p1Energy))));
            c.drawRoundRect(b.left,b.top,b.right,b.bottom,corner,corner,livePool);
        }else if(h<ui.dp(90)){
            liveMat.setScale(Math.max(w*.44f,52f*ui.density)*p1Spread,Math.max(h*.48f,38f*ui.density));
            liveMat.postRotate(ang1);
            liveMat.postTranslate(cx+p1x*w*.38f,cy+p1y*h*.34f);
            livePoolGrad.setLocalMatrix(liveMat);
            livePool.setAlpha(Math.min(255,Math.round(255f*baseVis*(0.16f+0.72f*p1Energy))));
            c.drawRoundRect(b.left,b.top,b.right,b.bottom,corner,corner,livePool);
        }

        float ri=liveRim.getStrokeWidth()*.5f;
        liveMat.setScale(Math.max(w*.50f,76f*ui.density)*p1Spread,Math.max(h*.34f,30f*ui.density));
        liveMat.postRotate(ang1);
        liveMat.postTranslate(cx+p1x*w*.50f,cy+p1y*h*.50f);
        liveRimGrad.setLocalMatrix(liveMat);
        liveRim.setAlpha(Math.min(255,Math.round(255f*baseVis*(0.14f+0.78f*p1Energy)*(ui.dark?.86f:.94f))));
        float rr=Math.max(0f,corner-ri);
        c.drawRoundRect(b.left+ri,b.top+ri,b.right-ri,b.bottom-ri,rr,rr,liveRim);

        float oi=liveOpp.getStrokeWidth()*.5f;
        liveMat.setScale(Math.max(w*.46f,66f*ui.density),Math.max(h*.32f,28f*ui.density));
        liveMat.postRotate(ang2);
        liveMat.postTranslate(cx+p2x*w*.50f,cy+p2y*h*.50f);
        liveOppGrad.setLocalMatrix(liveMat);
        liveOpp.setAlpha(Math.min(255,Math.round(255f*baseVis*(0.08f+0.64f*p2Energy))));
        float or=Math.max(0f,corner-oi);
        c.drawRoundRect(b.left+oi,b.top+oi,b.right-oi,b.bottom-oi,or,or,liveOpp);

        if(glint>0.02f){
            float gi=liveGlint.getStrokeWidth()*.5f;
            liveMat.setScale(Math.max(w*.26f,42f*ui.density),Math.max(h*.18f,16f*ui.density));
            liveMat.postRotate(ang1);
            liveMat.postTranslate(cx+p1x*w*.50f,cy+p1y*h*.50f);
            liveGlintGrad.setLocalMatrix(liveMat);
            liveGlint.setAlpha(Math.min(255,Math.round(255f*baseVis*glint*(ui.dark?.76f:.88f))));
            float gr=Math.max(0f,corner-gi);
            c.drawRoundRect(b.left+gi,b.top+gi,b.right-gi,b.bottom-gi,gr,gr,liveGlint);
        }

        // Thick-acrylic internal lightguide behind all card & option text (zero surface border painting).
        float gain = w < 220f * ui.density ? 1.20f : 1.02f;
        ui.light.drawReactiveGlass(c,host,b.left,b.top,w,h,corner,a,false,gain);
    }
    private void stroke(Canvas c,Paint p){
        Rect b=getBounds();float inset=p.getStrokeWidth()*.5f;
        p.setAlpha(getAlpha());
        float r=Math.max(0,corner-inset);
        c.drawRoundRect(b.left+inset,b.top+inset,b.right-inset,b.bottom-inset,r,r,p);
    }
    @Override public void getOutline(Outline out){out.setRoundRect(getBounds(),corner);out.setAlpha(.73f);}
}
