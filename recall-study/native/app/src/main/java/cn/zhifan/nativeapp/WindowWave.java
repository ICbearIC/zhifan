package cn.zhifan.nativeapp;

import android.graphics.*;
import android.view.View;
import android.view.animation.PathInterpolator;

/** One opening phase shared by the crop, the refracted text and the light.
 * Width and height have different rise times. The light outlives the displacement. */
final class WindowWave {
    private static final int COLUMNS=30,ROWS=48;
    private static final PathInterpolator WIDTH=new PathInterpolator(.49f,.055f,.215f,1);
    private static final PathInterpolator HEIGHT=new PathInterpolator(.34f,.11f,.22f,1);
    private final float[] grid=new float[(COLUMNS+1)*(ROWS+1)*2];
    private final float[] corners=new float[8];
    private final Paint soft=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final EdgeBeam beam;
    private final RectF bounds=new RectF();
    private final float dp;
    private final Path crop=new Path();
    private Bitmap sample,blur;
    private Canvas sampleCanvas,blurCanvas;
    private boolean ready,failed;
    private float x,top,bottom,rx,ry,pulse,force,phase;
    private final Ui u;

    WindowWave(Ui ui){
        dp=ui.density;u=ui;
        beam=new EdgeBeam(ui);
    }
    static float ramp(float t,float a,float b){return Liquid.smooth((t-a)/(b-a));}
    void reset(){ready=failed=false;}
    void release(){reset();sample=blur=null;sampleCanvas=blurCanvas=null;}
    void layout(float t,float w,float h,float origin){
        phase=t;
        float open=WIDTH.getInterpolation(Math.min(1,t/.79f));
        float height=HEIGHT.getInterpolation(Math.min(1,t/.69f));
        float settle=1-ramp(t,.56f,.97f);
        float surge=ramp(t,.018f,.24f)*(1-ramp(t,.39f,.83f));
        float tail=ramp(t,.55f,.72f)*(1-ramp(t,.72f,1));
        pulse=surge+.36f*tail;
        force=ramp(t,0,.18f)*(1-ramp(t,.37f,.74f));
        x=Math.max(1,open*w);
        float free=h*.92f*(1-height);
        top=free*origin;bottom=h-free*(1-origin);
        float r=Math.min(x*.12f,dp*24)*settle;
        float round=1-ramp(t,.34f,.71f);
        rx=Math.max(r,Math.min(x*.86f,Math.min(w*.44f,dp*212))*round);
        ry=Math.max(r,(bottom-top)*.5f*(1-ramp(t,.37f,.68f)));
        corners[0]=corners[1]=corners[6]=corners[7]=r;
        corners[2]=corners[4]=rx;corners[3]=corners[5]=ry;
        bounds.set(0,top,x,bottom);
        crop.rewind();crop.addRoundRect(bounds,corners,Path.Direction.CW);
    }
    void behind(Canvas c,boolean dialog){
        if(!dialog)c.drawColor(Ui.alpha(Color.BLACK,Math.round((u.dark?106:62)*pulse)));
        c.save();
        c.clipPath(crop);
    }
    // The soft plane is a private reduced-resolution drawing, not a screen
    // capture. One per transition, discarded on leaving the window. Never read
    // back GPU pixels. The settled screen always uses its original native views.
    void prepare(View page,float t){
        if(ready||failed||t>.8f)return;
        int w=page.getWidth(),h=page.getHeight();
        if(w<1||h<1)return;
        float factor=Math.max(3,Math.max(dp*1.75f,Math.max(w,h)/560f));
        int sw=Math.max(2,(int)(w/factor)),sh=Math.max(2,(int)(h/factor));
        if(sample==null||sample.getWidth()!=sw||sample.getHeight()!=sh){
            sample=Bitmap.createBitmap(sw,sh,Bitmap.Config.ARGB_8888);
            blur=Bitmap.createBitmap(Math.max(1,sw/3),Math.max(1,sh/3),Bitmap.Config.ARGB_8888);
            sampleCanvas=new Canvas(sample);blurCanvas=new Canvas(blur);
        }
        sample.eraseColor(u.bg);
        sampleCanvas.save();
        try{
            sampleCanvas.scale((float)sw/w,(float)sh/h);
            sampleCanvas.translate(-page.getScrollX(),-page.getScrollY());
            page.draw(sampleCanvas);
        }catch(IllegalArgumentException hardwareOnly){
            // Certain platform bitmaps are hardware-only. Keep the shaped
            // transition and skip the refracted copy in this case.
            failed=true;return;
        }finally{sampleCanvas.restore();}
        soft.setAlpha(255);
        bounds.set(0,0,blur.getWidth(),blur.getHeight());blurCanvas.drawBitmap(sample,null,bounds,soft);
        bounds.set(0,0,sw,sh);sampleCanvas.drawBitmap(blur,null,bounds,soft);
        sample.prepareToDraw();ready=true;
    }
    boolean live(){return !ready||phase>.39f;}
    void front(Canvas c,float w,float h){
        if(ready&&phase<.78f){
            distort(w,h);
            soft.setAlpha(Math.round(255*(1-ramp(phase,.39f,.78f))));
            c.drawBitmapMesh(sample,COLUMNS,ROWS,grid,0,null,0,soft);
        }
        c.restore();
        beam.draw(c,x,top,bottom,corners[0],rx,ry,phase,pulse,force,1.16f);
    }
    private void distort(float w,float h){
        float band=Math.min(w*.34f,dp*134);
        int k=0;
        for(int j=0;j<=ROWS;j++){
            float y=j*h/ROWS;
            float z=(y-Math.max(top+ry,Math.min(bottom-ry,y)))/Math.max(1,ry);
            z=Math.max(-1,Math.min(1,z));
            float bow=(float)Math.sqrt(Math.max(0,1-z*z));
            float wall=x-rx*(1-bow);
            float nearest=Math.min(y-top,bottom-y);
            float vert=(y<(top+bottom)*.5f?-1:1)*(1-ramp(nearest,0,band*.72f));
            for(int i=0;i<=COLUMNS;i++){
                float px=i*w/COLUMNS;
                float distortion=1-ramp(Math.abs(wall-px),0,band);
                // Pull the blurred face around the normal of the liquid front
                // and relax it continuously. Never displace the reading layer.
                float displacement=force*band*distortion;
                float bent=px+displacement*(.08f+.25f*bow)*ramp(px,0,band);
                grid[k++]=bent;
                grid[k++]=y+displacement*.135f*z+force*band*.105f*vert;
            }
        }
    }
}
