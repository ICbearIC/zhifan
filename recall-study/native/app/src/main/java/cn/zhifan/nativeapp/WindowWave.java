package cn.zhifan.nativeapp;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/** 8-directional authentic liquid-glass wave (left/right/top/bottom + 4 diagonal corners)
 * with complete full-travel fluid retraction back into the tap origin. */
final class WindowWave {
    static final int DIR_RIGHT=0,DIR_BOTTOM_RIGHT=1,DIR_BOTTOM=2,DIR_BOTTOM_LEFT=3,
            DIR_LEFT=4,DIR_TOP_LEFT=5,DIR_TOP=6,DIR_TOP_RIGHT=7;
    private static final int COLUMNS=30,ROWS=48;
    private static final PathInterpolator WIDTH=new PathInterpolator(.49f,.055f,.215f,1f);
    private static final PathInterpolator HEIGHT=new PathInterpolator(.34f,.11f,.22f,1f);
    private static final PathInterpolator CLOSE_SWEEP=new PathInterpolator(.38f,.04f,.24f,1f);
    private static final PathInterpolator CLOSE_HEIGHT=new PathInterpolator(.44f,.02f,.28f,1f);
    private final float[] grid=new float[(COLUMNS+1)*(ROWS+1)*2];
    private final float[] corners=new float[8];
    private final Paint soft=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final EdgeBeam beam;
    private final RectF bounds=new RectF();
    private final float dp;
    private final Path crop=new Path();
    private Bitmap sample,blur;
    private Canvas sampleCanvas,blurCanvas;
    private boolean ready,failed,isOpening,drawLive;
    private int dir=DIR_LEFT;
    private float span,top,bottom,left,right,backR,rx,ry,spanX,spanY,sideRx,sideRy,leadRx,leadRy;
    private float pulse,force,phase,meshAlpha,beamPower,closeProgress,underScale=1f;
    private final Ui u;

    WindowWave(Ui ui){
        dp=ui.density;u=ui;
        beam=new EdgeBeam(ui);
    }
    static float ramp(float t,float a,float b){return Liquid.smooth((t-a)/(b-a));}
    static int direction(float originX,float originY){
        return direction(originX,originY,9f,16f);
    }
    static int direction(float originX,float originY,float w,float h){
        float rw=w>0f?w:9f;
        float rh=h>0f?h:16f;
        float px=Liquid.clamp(originX)*rw;
        float py=Liquid.clamp(originY)*rh;
        float dL=px,dR=rw-px,dT=py,dB=rh-py;
        float dH=Math.min(dL,dR);
        float dV=Math.min(dT,dB);
        boolean right=dR<dL;
        boolean bottom=dB<dT;
        float minDim=Math.min(rw,rh);
        float cornerBand=minDim*.28f;
        if(dH<=cornerBand&&dV<=cornerBand
                &&Math.max(dH,dV)<=Math.min(dH,dV)*2.4f+minDim*.06f){
            if(right)return bottom?DIR_BOTTOM_RIGHT:DIR_TOP_RIGHT;
            return bottom?DIR_BOTTOM_LEFT:DIR_TOP_LEFT;
        }
        if(dH<=dV)return right?DIR_RIGHT:DIR_LEFT;
        return bottom?DIR_BOTTOM:DIR_TOP;
    }
    void reset(){ready=failed=false;}
    void release(){reset();sample=blur=null;sampleCanvas=blurCanvas=null;}
    void layout(float t,float w,float h,float originX,float originY,boolean opening){
        t=Liquid.clamp(t);
        phase=t;
        isOpening=opening;
        dir=direction(originX,originY,w,h);
        float open=0f,height=0f,settle=0f,round=0f;
        float c=0f,sweep=0f,hSweep=0f,bowIn=0f;
        if(opening){
            closeProgress=0f;
            underScale=1f;
            open=WIDTH.getInterpolation(Math.min(1f,t/.79f));
            height=HEIGHT.getInterpolation(Math.min(1f,t/.69f));
            settle=1f-ramp(t,.56f,.97f);
            round=1f-ramp(t,.34f,.71f);
            float surge=ramp(t,.018f,.24f)*(1f-ramp(t,.39f,.83f));
            float tail=ramp(t,.55f,.72f)*(1f-ramp(t,.72f,1f));
            pulse=surge+.36f*tail;
            force=ramp(t,0f,.18f)*(1f-ramp(t,.37f,.74f));
            drawLive=!ready||phase>.39f;
            meshAlpha=phase<.78f?(1f-ramp(phase,.39f,.78f)):0f;
            beamPower=1.16f;
        }else{
            c=1f-t;
            closeProgress=c;
            sweep=CLOSE_SWEEP.getInterpolation(c);
            hSweep=CLOSE_HEIGHT.getInterpolation(c);
            bowIn=ramp(c,0f,.22f);
            float tailFade=1f-ramp(c,.80f,1f);
            float frostIn=ramp(c,.06f,.38f);
            pulse=ramp(c,0f,.16f)*(1f-ramp(c,.76f,1f));
            force=.72f*ramp(c,.04f,.22f)*(1f-ramp(c,.74f,1f));
            beamPower=1.10f;
            underScale=.978f+.022f*sweep;
            if(ready){
                drawLive=c<.38f;
                meshAlpha=c<.38f?frostIn:tailFade;
            }else{
                drawLive=tailFade>.004f;
                meshAlpha=0f;
            }
        }
        if(dir==DIR_LEFT||dir==DIR_RIGHT){
            float anchorY=Math.max(.14f,Math.min(.86f,originY));
            if(opening){
                span=Math.max(1f,open*w);
                float free=h*.92f*(1f-height);
                top=free*anchorY;
                bottom=h-free*(1f-anchorY);
                float hBox=Math.max(1f,bottom-top);
                float r=Math.min(span*.12f,dp*24f)*settle;
                float rawRx=Math.max(r,Math.min(span*.86f,Math.min(w*.44f,dp*212f))*round);
                float rawRy=Math.max(r,hBox*.5f*(1f-ramp(t,.37f,.68f)));
                backR=Math.min(r,Math.min(span,hBox)*.5f);
                rx=Math.min(Math.max(0f,span-backR),rawRx);
                ry=Math.min(hBox*.5f,rawRy);
            }else{
                span=Math.max(1f,w*(1f-sweep));
                float free=h*.72f*hSweep;
                top=free*anchorY;
                bottom=h-free*(1f-anchorY);
                float hBox=Math.max(1f,bottom-top);
                float r=Math.min(span*.14f,dp*24f)*bowIn;
                float rawRx=Math.max(r,Math.min(span*.86f,Math.min(w*.42f,dp*196f))*bowIn);
                float rawRy=Math.max(r,hBox*.48f*bowIn);
                backR=Math.min(r,Math.min(span,hBox)*.5f);
                rx=Math.min(Math.max(0f,span-backR),rawRx);
                ry=Math.min(hBox*.5f,rawRy);
            }
            if(dir==DIR_RIGHT){
                bounds.set(w-span,top,w,bottom);
                corners[0]=corners[6]=rx;corners[1]=corners[7]=ry;
                corners[2]=corners[3]=corners[4]=corners[5]=backR;
            }else{
                bounds.set(0f,top,span,bottom);
                corners[0]=corners[1]=corners[6]=corners[7]=backR;
                corners[2]=corners[4]=rx;corners[3]=corners[5]=ry;
            }
        }else if(dir==DIR_TOP||dir==DIR_BOTTOM){
            float anchorX=Math.max(.16f,Math.min(.84f,originX));
            if(opening){
                span=Math.max(1f,open*h);
                float free=w*.92f*(1f-height);
                left=free*anchorX;
                right=w-free*(1f-anchorX);
                float wBox=Math.max(1f,right-left);
                float r=Math.min(span*.12f,dp*24f)*settle;
                float rawRy=Math.max(r,Math.min(span*.86f,Math.min(h*.36f,dp*224f))*round);
                float rawRx=Math.max(r,wBox*.5f*(1f-ramp(t,.37f,.68f)));
                backR=Math.min(r,Math.min(span,wBox)*.5f);
                ry=Math.min(Math.max(0f,span-backR),rawRy);
                rx=Math.min(wBox*.5f,rawRx);
            }else{
                span=Math.max(1f,h*(1f-sweep));
                float free=w*.72f*hSweep;
                left=free*anchorX;
                right=w-free*(1f-anchorX);
                float wBox=Math.max(1f,right-left);
                float r=Math.min(span*.14f,dp*24f)*bowIn;
                float rawRy=Math.max(r,Math.min(span*.86f,Math.min(h*.34f,dp*208f))*bowIn);
                float rawRx=Math.max(r,wBox*.48f*bowIn);
                backR=Math.min(r,Math.min(span,wBox)*.5f);
                ry=Math.min(Math.max(0f,span-backR),rawRy);
                rx=Math.min(wBox*.5f,rawRx);
            }
            if(dir==DIR_TOP){
                bounds.set(left,0f,right,span);
                corners[0]=corners[1]=corners[2]=corners[3]=backR;
                corners[4]=corners[6]=rx;corners[5]=corners[7]=ry;
            }else{
                bounds.set(left,h-span,right,h);
                corners[0]=corners[2]=rx;corners[1]=corners[3]=ry;
                corners[4]=corners[5]=corners[6]=corners[7]=backR;
            }
        }else{
            if(opening){
                float openX=WIDTH.getInterpolation(Math.min(1f,t/.78f));
                float openY=HEIGHT.getInterpolation(Math.min(1f,t/.74f));
                spanX=Math.max(2f,openX*w);
                spanY=Math.max(2f,openY*h);
                float cRound=1f-ramp(t,.34f,.74f);
                backR=Math.min(Math.min(spanX,spanY)*.12f,dp*20f)*settle;
                leadRx=Math.max(backR,Math.min(spanX*.82f,w*.62f)*cRound);
                leadRy=Math.max(backR,Math.min(spanY*.82f,h*.62f)*cRound);
                sideRx=Math.max(backR,Math.min(Math.max(0f,spanX-Math.max(backR,leadRx)),Math.min(spanX*.34f,dp*78f)*cRound));
                sideRy=Math.max(backR,Math.min(Math.max(0f,spanY-Math.max(backR,leadRy)),Math.min(spanY*.34f,dp*78f)*cRound));
            }else{
                spanX=Math.max(2f,w*(1f-sweep));
                spanY=Math.max(2f,h*(1f-hSweep));
                backR=Math.min(Math.min(spanX,spanY)*.12f,dp*20f)*bowIn;
                leadRx=Math.max(backR,Math.min(spanX*.82f,w*.58f)*bowIn);
                leadRy=Math.max(backR,Math.min(spanY*.82f,h*.58f)*bowIn);
                sideRx=Math.max(backR,Math.min(Math.max(0f,spanX-Math.max(backR,leadRx)),Math.min(spanX*.32f,dp*72f)*bowIn));
                sideRy=Math.max(backR,Math.min(Math.max(0f,spanY-Math.max(backR,leadRy)),Math.min(spanY*.32f,dp*72f)*bowIn));
            }
            if(dir==DIR_TOP_LEFT){
                bounds.set(0f,0f,spanX,spanY);
                corners[0]=corners[1]=backR;
                corners[2]=sideRx;corners[3]=sideRy;
                corners[4]=leadRx;corners[5]=leadRy;
                corners[6]=sideRx;corners[7]=sideRy;
            }else if(dir==DIR_TOP_RIGHT){
                bounds.set(w-spanX,0f,w,spanY);
                corners[0]=sideRx;corners[1]=sideRy;
                corners[2]=corners[3]=backR;
                corners[4]=sideRx;corners[5]=sideRy;
                corners[6]=leadRx;corners[7]=leadRy;
            }else if(dir==DIR_BOTTOM_RIGHT){
                bounds.set(w-spanX,h-spanY,w,h);
                corners[0]=leadRx;corners[1]=leadRy;
                corners[2]=sideRx;corners[3]=sideRy;
                corners[4]=corners[5]=backR;
                corners[6]=sideRx;corners[7]=sideRy;
            }else{
                bounds.set(0f,h-spanY,spanX,h);
                corners[0]=sideRx;corners[1]=sideRy;
                corners[2]=leadRx;corners[3]=leadRy;
                corners[4]=sideRx;corners[5]=sideRy;
                corners[6]=corners[7]=backR;
            }
        }
        crop.rewind();
        crop.addRoundRect(bounds,corners,Path.Direction.CW);
    }
    // The soft plane is a private reduced-resolution drawing, not a screen
    // capture. One per transition, discarded on leaving the window. Never read
    // back GPU pixels. The settled screen always uses its original native views.
    void prepare(View page,Drawable bg,float t,boolean opening){
        if(ready||failed||(opening&&t>.8f))return;
        int w=page.getWidth(),h=page.getHeight();
        if(w<1||h<1)return;
        float factor=Math.max(3f,Math.max(dp*1.65f,Math.max(w,h)/560f));
        int sw=Math.max(2,(int)(w/factor)),sh=Math.max(2,(int)(h/factor));
        if(sample==null||sample.getWidth()!=sw||sample.getHeight()!=sh){
            sample=Bitmap.createBitmap(sw,sh,Bitmap.Config.ARGB_8888);
            blur=Bitmap.createBitmap(Math.max(1,sw/2),Math.max(1,sh/2),Bitmap.Config.ARGB_8888);
            sampleCanvas=new Canvas(sample);blurCanvas=new Canvas(blur);
        }
        sample.eraseColor(u.bg);
        sampleCanvas.save();
        try{
            sampleCanvas.scale((float)sw/w,(float)sh/h);
            if(bg!=null){
                bg.setBounds(0,0,w,h);
                bg.draw(sampleCanvas);
            }
            sampleCanvas.translate(-page.getScrollX(),-page.getScrollY());
            page.draw(sampleCanvas);
        }catch(IllegalArgumentException hardwareOnly){
            failed=true;return;
        }finally{sampleCanvas.restore();}
        soft.setAlpha(255);
        bounds.set(0,0,blur.getWidth(),blur.getHeight());blurCanvas.drawBitmap(sample,null,bounds,soft);
        bounds.set(0,0,sw,sh);sampleCanvas.drawBitmap(blur,null,bounds,soft);
        sample.prepareToDraw();ready=true;
    }
    float underScale(){return underScale;}
    boolean visible(){return phase>.001f&&(drawLive||meshAlpha>.004f||pulse>.004f);}
    boolean live(){return drawLive;}
    int behind(Canvas c,boolean dialog){
        float dimFade=isOpening?1f:(1f-ramp(closeProgress,.62f,.98f));
        if(!dialog&&pulse*dimFade>.004f)c.drawColor(Ui.alpha(Color.BLACK,Math.round((u.dark?106:62)*pulse*dimFade)));
        int saved=c.save();
        c.clipPath(crop);
        if(!isOpening&&!ready){
            float f=1f-ramp(closeProgress,.80f,1f);
            if(f<.995f)c.saveLayerAlpha(bounds,Math.round(Liquid.clamp(f)*255f));
        }
        return saved;
    }
    void front(Canvas c,float w,float h,int saved){
        if(ready&&meshAlpha>.005f){
            distort(w,h);
            soft.setAlpha(Math.round(Liquid.clamp(meshAlpha)*255f));
            c.drawBitmapMesh(sample,COLUMNS,ROWS,grid,0,null,0,soft);
        }
        c.restoreToCount(saved);
        if(pulse<=.004f)return;
        if(dir==DIR_LEFT){
            beam.draw(c,span,top,bottom,backR,rx,ry,phase,pulse,force,beamPower);
        }else if(dir==DIR_RIGHT){
            c.save();c.translate(w,0f);c.scale(-1f,1f);
            beam.draw(c,span,top,bottom,backR,rx,ry,phase,pulse,force,beamPower);
            c.restore();
        }else if(dir==DIR_TOP){
            c.save();c.rotate(90f);c.scale(1f,-1f);
            beam.draw(c,span,left,right,backR,ry,rx,phase,pulse,force,beamPower);
            c.restore();
        }else if(dir==DIR_BOTTOM){
            c.save();c.translate(0f,h);c.rotate(-90f);
            beam.draw(c,span,left,right,backR,ry,rx,phase,pulse,force,beamPower);
            c.restore();
        }else if(dir==DIR_TOP_LEFT){
            beam.drawCorner(c,spanX,spanY,backR,sideRx,sideRy,leadRx,leadRy,phase,pulse,force,beamPower);
        }else if(dir==DIR_TOP_RIGHT){
            c.save();c.translate(w,0f);c.scale(-1f,1f);
            beam.drawCorner(c,spanX,spanY,backR,sideRx,sideRy,leadRx,leadRy,phase,pulse,force,beamPower);
            c.restore();
        }else if(dir==DIR_BOTTOM_LEFT){
            c.save();c.translate(0f,h);c.scale(1f,-1f);
            beam.drawCorner(c,spanX,spanY,backR,sideRx,sideRy,leadRx,leadRy,phase,pulse,force,beamPower);
            c.restore();
        }else{
            c.save();c.translate(w,h);c.scale(-1f,-1f);
            beam.drawCorner(c,spanX,spanY,backR,sideRx,sideRy,leadRx,leadRy,phase,pulse,force,beamPower);
            c.restore();
        }
    }
    private void distort(float w,float h){
        if(dir==DIR_LEFT||dir==DIR_RIGHT){
            boolean fromRight=dir==DIR_RIGHT;
            float band=Math.min(w*.34f,dp*134f);
            float dirX=fromRight?-1f:1f;
            int k=0;
            for(int j=0;j<=ROWS;j++){
                float py=j*h/ROWS;
                float z=(py-Math.max(top+ry,Math.min(bottom-ry,py)))/Math.max(1f,ry);
                z=Math.max(-1f,Math.min(1f,z));
                float bow=(float)Math.sqrt(Math.max(0f,1f-z*z));
                float wall=fromRight?(w-span+rx*(1f-bow)):(span-rx*(1f-bow));
                float nearest=Math.min(py-top,bottom-py);
                float vert=(py<(top+bottom)*.5f?-1f:1f)*(1f-ramp(nearest,0f,band*.72f));
                for(int i=0;i<=COLUMNS;i++){
                    float px=i*w/COLUMNS;
                    float distortion=1f-ramp(Math.abs(wall-px),0f,band);
                    float edgeFade=fromRight?ramp(w-px,0f,band):ramp(px,0f,band);
                    float displacement=force*band*distortion;
                    float bentX=px+dirX*displacement*(.08f+.25f*bow)*edgeFade;
                    float bentY=py+displacement*.135f*z+force*band*.105f*vert;
                    grid[k++]=Math.max(0f,Math.min(w,bentX));
                    grid[k++]=Math.max(0f,Math.min(h,bentY));
                }
            }
            return;
        }
        if(dir==DIR_TOP||dir==DIR_BOTTOM){
            boolean fromBottom=dir==DIR_BOTTOM;
            float band=Math.min(h*.26f,dp*142f);
            float dirY=fromBottom?-1f:1f;
            int k=0;
            for(int j=0;j<=ROWS;j++){
                float py=j*h/ROWS;
                float edgeFade=fromBottom?ramp(h-py,0f,band):ramp(py,0f,band);
                for(int i=0;i<=COLUMNS;i++){
                    float px=i*w/COLUMNS;
                    float z=(px-Math.max(left+rx,Math.min(right-rx,px)))/Math.max(1f,rx);
                    z=Math.max(-1f,Math.min(1f,z));
                    float bow=(float)Math.sqrt(Math.max(0f,1f-z*z));
                    float wallY=fromBottom?(h-span+ry*(1f-bow)):(span-ry*(1f-bow));
                    float nearest=Math.min(px-left,right-px);
                    float horiz=(px<(left+right)*.5f?-1f:1f)*(1f-ramp(nearest,0f,band*.72f));
                    float distortion=1f-ramp(Math.abs(wallY-py),0f,band);
                    float displacement=force*band*distortion;
                    float bentX=px+displacement*.135f*z+force*band*.105f*horiz;
                    float bentY=py+dirY*displacement*(.08f+.25f*bow)*edgeFade;
                    grid[k++]=Math.max(0f,Math.min(w,bentX));
                    grid[k++]=Math.max(0f,Math.min(h,bentY));
                }
            }
            return;
        }
        boolean fromRight=dir==DIR_TOP_RIGHT||dir==DIR_BOTTOM_RIGHT;
        boolean fromBottom=dir==DIR_BOTTOM_LEFT||dir==DIR_BOTTOM_RIGHT;
        float dirX=fromRight?-1f:1f;
        float dirY=fromBottom?-1f:1f;
        float band=Math.min(Math.min(w,h)*.34f,dp*138f);
        float invSx=1f/Math.max(1f,spanX);
        float invSy=1f/Math.max(1f,spanY);
        int k=0;
        for(int j=0;j<=ROWS;j++){
            float py=j*h/ROWS;
            float ly=fromBottom?(h-py):py;
            float fy=ramp(ly,0f,band*.85f);
            float ny=ly*invSy;
            for(int i=0;i<=COLUMNS;i++){
                float px=i*w/COLUMNS;
                float lx=fromRight?(w-px):px;
                float fx=ramp(lx,0f,band*.85f);
                float nx=lx*invSx;
                float dist=(float)Math.hypot(nx,ny);
                float waveFront=1f-ramp(Math.abs(dist-1f)*Math.min(spanX,spanY),0f,band);
                float pin=fx*fy;
                float mag=force*band*waveFront*pin*.24f;
                float len=Math.max(1e-4f,dist);
                float bentX=px+dirX*mag*(nx/len);
                float bentY=py+dirY*mag*(ny/len);
                grid[k++]=Math.max(0f,Math.min(w,bentX));
                grid[k++]=Math.max(0f,Math.min(h,bentY));
            }
        }
    }
}
