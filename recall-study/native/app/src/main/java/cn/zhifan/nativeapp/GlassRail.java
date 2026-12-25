package cn.zhifan.nativeapp;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.LruCache;

/**
 * Transparent glass around the whole control. The wide, shallow face is clear,
 * then the curved lip inverts the environment at grazing angles. Cache only the
 * optical coating, never the content underneath. One small map per size/palette.
 */
final class GlassRail extends Drawable {
    private static final LruCache<String,Bitmap> maps=new LruCache<>(6);
    private final Ui ui;
    private final boolean controls;
    private final Paint coating=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Paint glint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientGlint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RadialGradient spot=new RadialGradient(0,0,1,0xffffffff,0x00ffffff,Shader.TileMode.CLAMP);
    private final RadialGradient ambientSpot;
    private final Matrix matrix=new Matrix();
    private Bitmap map;
    // Only the navigation rail needs a moving optical field. The controls
    // share its clear coating but have no permanently selected segment.
    private static final int U=100,V=36;
    private float[] lensMesh;
    private float lastCenter=Float.NaN,lastHalf,lastRadius;
    private float focus=.28f,pressure;
    private float ambientFocus=.5f,ambientEnergy;
    GlassRail(Ui ui,boolean controls){
        this.ui=ui;this.controls=controls;
        glint.setStyle(Paint.Style.STROKE);
        glint.setShader(spot);
        ambientSpot=new RadialGradient(0,0,1,
                ui.dark?new int[]{0xffc4e8ff,0x8a7cbef8,0x265494e8,0x005494e8}
                       :new int[]{0xffffffff,0x98c8e6ff,0x2e7cbcf8,0x007cbcf8},
                new float[]{0f,.30f,.64f,1f},Shader.TileMode.CLAMP);
        ambientGlint.setStyle(Paint.Style.STROKE);
        ambientGlint.setShader(ambientSpot);
    }
    @Override protected void onBoundsChange(Rect b){
        if(b.isEmpty())return;
        int w=b.width(),h=b.height();
        String key=w+"x"+h+":"+ui.dark+":"+controls;

        lastCenter=Float.NaN;
        map=maps.get(key);
        if(map==null){
            map=bake(w,h,ui.dark,controls,false);
            maps.put(key,map);map.prepareToDraw();
        }
    }
    static float sat(float x){return x<=0?0:Math.min(1,x);}
    static float lobe(float x){
        float q=sat(1-x*x);
        return q*q;
    }
    // Blend a reflected light over a partially transmitting surface. Keep the
    // channels premultiplied until the last step, including fractional pixels.
    private static final class Pixel {
        float a,r,g,b;
        void base(int color,float opacity){
            a=r=g=b=0;over(color,opacity);
        }
        void over(int color,float opacity){
            float f=sat(opacity),s=1-f;
            r=r*s+((color>>16)&255)*f;
            g=g*s+((color>>8)&255)*f;
            b=b*s+(color&255)*f;
            a=a*s+f;
        }
        int argb(float coverage){
            if(a<.001f)return 0;
            return Color.argb(Math.round(255*sat(a*coverage)),Math.round(r/a),Math.round(g/a),Math.round(b/a));
        }
    }
    // A thin, translucent surface at rest. The moving lens has a separate
    // optical profile, so its brighter highlights can disappear on landing.
    private static Bitmap bake(int w,int h,boolean night,boolean compact,boolean lens){
        int[] data=new int[w*h];
        Pixel px=new Pixel();
        float r=Math.min(w,h)*.5f,flat=w*.5f-r,step=(lens?44f:54f)/h;
        for(int j=0,k=0;j<h;j++){
            float y=j+.5f-h*.5f, v=y/r;
            for(int i=0;i<w;i++,k++){
                float x=i+.5f-w*.5f,u=x*2/w;
                float ax=x-Math.max(-flat,Math.min(flat,x));
                float len=(float)Math.sqrt(ax*ax+y*y);
                float inside=r-len;
                if(inside<=-.5f)continue;
                float d=Math.max(0,inside*step);
                float nx=ax/Math.max(.01f,len),ny=y/Math.max(.01f,len);
                float arc=lobe((.66f*nx-.74f*ny+.22f*u)/.48f);
                float edge=lobe((u-.56f*ny)/.55f)*Math.abs(ny);
                float key=sat(arc+.82f*edge);
                if(lens){
                    // Only present during lift. The steep side reflects a
                    // small window while the centre transmits the page.
                    px.base(night?0x7e9bc0:0xfbfdff,night?.052f:.13f);
                    float opposite=lobe((.57f*nx+.83f*ny-.18f*u)/.49f);
                    float depth=1.3f+1.22f*opposite+.6f*ny;
                    px.over(night?0x02040a:0x264567,(night?.58f:.20f)*(.25f+.75f*opposite)*lobe((d-depth)/2.1f));
                    px.over(night?0xb6dfff:0xffffff,(night?.32f:.75f)*opposite*lobe((d-depth-1.7f)/2.25f));
                    px.over(0xffffff,(.17f+.83f*key)*lobe((d-.51f)/(.63f+.37f*key)));
                    px.over(0xd6ebff,(night?.11f:.29f)*key*lobe((d-1.7f)/5.9f));
                }else{
                    px.base(night?0x24252a:0xe4e8ef,compact?.70f:night?.76f:.72f);
                    px.over(0xffffff,(night?.022f:.19f)*lobe((v+.66f-.26f*u)/.72f));
                    if(!night){
                        float returnLight=lobe((.56f*nx+.83f*ny-.18f*u)/.62f);
                        px.over(0x375782,.15f*returnLight*lobe((d-1.46f)/1.8f));
                        px.over(0xffffff,.58f*returnLight*lobe((d-2.9f)/1.96f));
                    }
                    px.over(0xffffff,(night?.26f:.96f)*(.08f+.92f*key)*lobe((d-.33f)/.8f));
                    px.over(night?0x000000:0x485c72,(night?.15f:.19f)*(1-key)*lobe(d/.88f));
                }
                data[k]=px.argb(sat(inside+.5f));
            }
        }
        return Bitmap.createBitmap(data,w,h,Bitmap.Config.ARGB_8888);
    }
    // Refract the actual rail texture under the lens, including at rest.
    // Scale around the lens to account for the spring's pressure component,
    // then compress a band along the capsule normal. Its derivative stays
    // positive so there are no folded triangles or sudden inset seams.
    void transmitted(Canvas c,float cx,float half,float radius,float gap,float lift){
        if(map==null||controls)return;
        if(lensMesh==null)lensMesh=new float[2*(U+1)*(V+1)];
        if(cx!=lastCenter||half!=lastHalf||radius!=lastRadius){
            lastCenter=cx;lastHalf=half;lastRadius=radius;
            float w=getBounds().width(),h=getBounds().height(),cy=h*.5f;
            float sx=half/Math.max(1,(w-gap*2)*.25f);
            float sy=radius/Math.max(1,cy-gap);
            float flat=Math.max(0,half-radius),unit=Math.min(radius*.34f,ui.density*9);
            int k=0;
            for(int j=0;j<=V;j++){
                float dy=(j*h/V-cy)*sy;
                for(int i=0;i<=U;i++){
                    float dx=(i*w/U-cx)*sx;
                    float ax=dx-Math.max(-flat,Math.min(flat,dx));
                    float len=(float)Math.sqrt(ax*ax+dy*dy);
                    float bend=.95f*unit*Liquid.smooth(.5f+.5f*(len-radius)/unit)/Math.max(1,len);
                    lensMesh[k++]=cx+dx-ax*bend;
                    lensMesh[k++]=cy+dy-dy*bend;
                }
            }
        }
        int old=coating.getAlpha();
        coating.setAlpha(Math.round(old*(1-.58f*lift)));
        c.drawBitmapMesh(map,U,V,lensMesh,0,null,0,coating);
        coating.setAlpha(old);
    }

    // The selected pill reflects the light sources a second time inside
    // its rounded lip. Cache the thin coating; it never contains label pixels.
    static Bitmap lensLip(int w,int h,boolean night){
        String key="lens:"+w+"x"+h+":"+night;
        Bitmap cached=maps.get(key);
        if(cached!=null)return cached;
        Bitmap b=bake(w,h,night,false,true);
        b.prepareToDraw();maps.put(key,b);
        return b;
    }
    @Override public void setHotspot(float x,float y){
        focus=sat(x/Math.max(1,getBounds().width()));
    }
    @Override protected boolean onLevelChange(int level){
        pressure=sat(level*.0001f);invalidateSelf();return true;
    }
    void light(float x,float amount){
        focus=sat(x);pressure=sat(amount);
    }
    void ambient(float x,float energy){
        ambientFocus=sat(x);ambientEnergy=sat(energy);
    }
    private void reflectAmbient(Canvas c,float x,float y,float power){
        Rect b=getBounds();
        float h=b.height(),w=b.width(),s=ui.density;
        matrix.setScale(w*.28f,h*.40f);
        matrix.postTranslate(w*x,y);ambientSpot.setLocalMatrix(matrix);
        ambientGlint.setStrokeWidth(s*1.25f);
        ambientGlint.setAlpha(Math.round(coating.getAlpha()*power));
        float inset=ambientGlint.getStrokeWidth()*.63f;
        c.drawRoundRect(inset,inset,w-inset,h-inset,h*.5f,h*.5f,ambientGlint);
    }
    private void reflect(Canvas c,float x,float y,float power){
        Rect b=getBounds();
        float h=b.height(),w=b.width(),s=ui.density;
        matrix.setScale(w*(.135f+.06f*pressure),h*.31f);
        matrix.postTranslate(w*x,y);spot.setLocalMatrix(matrix);
        glint.setStrokeWidth(s*(1.05f+.35f*pressure));
        glint.setAlpha(Math.round(coating.getAlpha()*power));
        float inset=glint.getStrokeWidth()*.63f;
        c.drawRoundRect(inset,inset,w-inset,h-inset,h*.5f,h*.5f,glint);
    }
    @Override public void draw(Canvas c){
        if(map==null)return;
        Rect b=getBounds();
        c.drawBitmap(map,null,b,coating);
        c.save();c.translate(b.left,b.top);
        float p=(ui.dark?.065f:.165f)+.32f*pressure;
        reflect(c,focus,0,p);reflect(c,1-focus,b.height(),p*.86f);
        if(ambientEnergy>.02f){
            float ap=(ui.dark?.24f:.28f)*ambientEnergy*(1f-.55f*pressure);
            reflectAmbient(c,ambientFocus,0,ap);
            reflectAmbient(c,.5f+(ambientFocus-.5f)*.65f,b.height(),ap*.78f);
        }
        c.restore();
    }
    @Override public void getOutline(Outline o){
        Rect b=getBounds();
        o.setRoundRect(b,b.height()*.5f);o.setAlpha(.68f);
    }
    @Override public void setAlpha(int alpha){coating.setAlpha(alpha);invalidateSelf();}
    @Override public int getAlpha(){return coating.getAlpha();}
    @Override public void setColorFilter(ColorFilter filter){coating.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
