package cn.zhifan.nativeapp;

import android.graphics.*;
import static android.graphics.Shader.TileMode.CLAMP;

/** The two foldGlow strips from panels.css. Rasterize just the small gradients
 * once per screen width/theme. The cache never holds an Activity or a View. */
final class FoldRim {
    private static FoldRim cached;
    private final int theme, width, radiusKey;
    private final float density;
    private final Bitmap top, bottom;

    static FoldRim get(Ui u,int width) {
        return get(u,width,16f);
    }

    static FoldRim get(Ui u,int width,float radiusDp) {
        int rKey=Math.max(1,Math.round(radiusDp*4f));
        if(cached==null||cached.width!=width||cached.theme!=u.theme||cached.density!=u.density||cached.radiusKey!=rKey)
            cached=new FoldRim(u,width,radiusDp,rKey);
        return cached;
    }

    private FoldRim(Ui u,int width,float radiusDp,int rKey){
        this.width=width;theme=u.theme;density=u.density;radiusKey=rKey;
        int arc=u.dark?0xff419aff:0xff095fe7;
        int white=u.dark?0xffaaddff:0xff73c6ff;
        int soft=u.dark?0xff212730:0xfff2f2f6;
        float r=Math.max(0f,radiusDp*density);
        top=Bitmap.createBitmap(width,Math.max(u.dp(94),Math.round(r*2.2f)),Bitmap.Config.ARGB_8888);
        bottom=Bitmap.createBitmap(width,Math.max(u.dp(46),Math.round(r*1.4f)),Bitmap.Config.ARGB_8888);

        Canvas c=new Canvas(top);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        float h=top.getHeight();
        ellipse(c,p,.94f*width,-.15f*h,.64f*width,.68f*h,
                new int[]{Ui.alpha(white,92),Ui.alpha(white,0)},null);
        ellipse(c,p,.04f*width,0,.70f*width,1.10f*h,
                new int[]{Ui.alpha(arc,33),Ui.alpha(arc,0)},new float[]{0,.8f});
        inset(c,p,arc,true,r);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        p.setShader(new LinearGradient(0,h*.08f,0,h,Color.BLACK,Color.TRANSPARENT,CLAMP));
        c.drawPaint(p);

        c=new Canvas(bottom);h=bottom.getHeight();
        p.setXfermode(null);
        p.setShader(new LinearGradient(0,h*.05f,0,h*.96f,Ui.alpha(soft,0),soft,CLAMP));
        c.drawPaint(p);
        ellipse(c,p,.42f*width,0,.76f*width,h,
                new int[]{Ui.alpha(arc,0),Ui.alpha(arc,31),Ui.alpha(white,143),Ui.alpha(arc,102)},
                new float[]{.55f,.83f,.96f,1});
        inset(c,p,arc,false,r);
        top.prepareToDraw();bottom.prepareToDraw();
    }

    private static void ellipse(Canvas c,Paint p,float x,float y,float rx,float ry,int[] colors,float[] stops){
        RadialGradient gradient=new RadialGradient(0,0,1,colors,stops,CLAMP);
        Matrix m=new Matrix();m.setScale(rx,ry);m.postTranslate(x,y);
        gradient.setLocalMatrix(m);p.setShader(gradient);c.drawPaint(p);
    }

    private void inset(Canvas c,Paint p,int arc,boolean upper,float r){
        float h=c.getHeight();
        // A soft inset shadow and a 1.5 dp hairline on the rounded leading edge.
        p.setShader(null);p.setStyle(Paint.Style.STROKE);
        p.setColor(Ui.alpha(arc,upper?232:140));p.setStrokeWidth(5*density);
        p.setMaskFilter(new BlurMaskFilter((upper?4.5f:5)*density,BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(-5*density,upper?-2*density:-r,width+5*density,upper?h+r:h,r,r,p);
        p.setMaskFilter(null);p.setStrokeWidth(3*density);p.setColor(Ui.alpha(arc,upper?145:191));
        c.drawRoundRect(0,upper?0:-r,width,upper?h+r:h,r,r,p);
        p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);
    }

    void draw(Canvas c,int height,Paint p){
        draw(c,height,p,true);
    }

    void draw(Canvas c,int height,Paint p,boolean drawTop){
        if(drawTop)c.drawBitmap(top,0,0,p);
        c.drawBitmap(bottom,0,height-bottom.getHeight(),p);
    }
}
