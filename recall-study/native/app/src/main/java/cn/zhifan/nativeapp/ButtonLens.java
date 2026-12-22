package cn.zhifan.nativeapp;

import android.graphics.*;

/** A transparent face with a shallow curved rim. Only the outline and the
 * reflected light deform. The native label and hit target stay in place. */
final class ButtonLens {
    private static final int COLS=112, CAPS=32, N=2*(COLS+CAPS), STRIDE=N+1, ROWS=9;
    // A white texel lets Canvas interpolate vertex colours on Android 8+.
    private static final Bitmap WHITE=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888);
    static { WHITE.eraseColor(Color.WHITE); }

    /** Sample once on contact. Adjacent presses see different parts of the
     * same light source. A replacement footer inherits the exact sample. */
    static final class Light {
        private static float last=(float)(Math.random()*2*Math.PI), previous=last;
        final float angle, width, drift, duration, offset;
        float age;
        Light(){
            // Avoid both immediate repeats and a regular left/right alternation.
            float next=last;
            for(int i=0;i<6;i++){
                next=(last+1.44f+3.4f*(float)Math.random())%(float)(2*Math.PI);
                if(Math.cos(next-previous)<.38)break;
            }
            previous=last;
            last=next;
            offset=(float)Math.random()-.5f;
            width=.83f+.57f*(float)Math.random();
            drift=(Math.random()<.5?-1:1)*(.95f+.60f*(float)Math.random());
            // Space the arcs at mid-travel so opposite drifts don't repeatedly
            // converge on the same spot during short taps.
            angle=last-.48f*drift;
            duration=.56f+.24f*(float)Math.random();
        }
        boolean advance(float seconds){
            age=Math.min(1,age+seconds/duration);
            return age<1;
        }
    }

    Light light;
    private final boolean dark, tinted, neutral, wake;
    private final float dp;
    private final Paint body=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path contour=new Path();
    private final Matrix matrix=new Matrix();
    private final float[] edgeX=new float[STRIDE], edgeY=new float[STRIDE];
    private final float[] vertices=new float[2*ROWS*STRIDE];
    private final int[] colors=new int[ROWS*STRIDE];
    private float w,h,r,contact,tilt,load,dx,dy,phase,spread;
    private boolean directed,restCached;

    ButtonLens(Ui u,int kind){
        dp=u.density;
        dark=u.dark;
        neutral=kind==Liquid.CLEAR_NEUTRAL;
        tinted=kind==Liquid.TINT;
        wake=kind==Liquid.WAKE;
    }

    private void resize(int width,int height){
        restCached=false;
        w=width;h=height;r=Math.min(w,h)*.5f;
        if(wake)return;
        int[] colors=tinted?new int[]{0xff368ff5,0xff1978ef,0xff0966df,0xff0962d3,0xff2582ef}:
                dark?new int[]{0x30e7f2ff,0x19dbe9ff,0x11162436,0x1f49576a,0x32778fae}:
                neutral?new int[]{0xb8ffffff,0x6cffffff,0x32edf3fc,0x33d1dce9,0x82ffffff}:
                new int[]{0xc0ffffff,0x66fcffff,0x1ef5f9ff,0x34bcd4ea,0x9affffff};
        float ax=.12f/w,ay=.88f/h,len=ax*ax+ay*ay;
        body.setShader(new LinearGradient(0,0,ax/len,ay/len,colors,
                new float[]{0,.18f,.54f,.85f,1},Shader.TileMode.CLAMP));
    }

    // The contacted patch rises, drawing a little volume from the shoulders.
    // A brief pair of smaller ripples takes the load away on release.
    private float profile(float x){
        float d=(x-contact)/Math.min(w*.68f,h*1.68f);
        float main=GlassRail.lobe(d);
        float shoulders=GlassRail.lobe(d*.61f);
        float result=load*(1.46f*main-.54f*shoulders+.08f);
        if(phase>0&&phase<1){
            float travel=directed?d:Math.abs(d);
            result+=.54f*GlassRail.lobe((travel-spread)/.88f)*(1-phase)*Liquid.smooth(phase*6);
        }
        return result;
    }

    private float horizontal(float x,float f){
        float side=(x-w*.5f)/Math.max(1,w*.5f);
        return x+dx*(.38f+.62f*f)+side*dp*(.56f*load+2.4f*f);
    }

    private float vertical(float y,float f){
        float v=(y-h*.5f)/r;
        return y+dy*(.22f+.78f*f)+r*(.158f*v+.05f*tilt)*f;
    }

    private void point(int i,float x,float y){
        float f=profile(x);
        edgeX[i]=horizontal(x,f);
        edgeY[i]=vertical(y,f);
    }

    private void shape(){
        for(int i=0;i<=COLS;i++){
            float x=r+(w-2*r)*i/COLS;
            point(i,x,0);
            point(COLS+CAPS+i,w-x,h);
        }
        for(int i=1;i<CAPS;i++){
            double a=Math.PI*i/CAPS;
            float x=r*(float)Math.sin(a),y=r*(float)Math.cos(a);
            point(COLS+i,w-r+x,r-y);
            point(2*COLS+CAPS+i,r-x,r+y);
        }
        edgeX[N]=edgeX[0];edgeY[N]=edgeY[0];
        contour.rewind();
        contour.moveTo(edgeX[0],edgeY[0]);
        for(int i=1;i<N;i++)contour.lineTo(edgeX[i],edgeY[i]);
        contour.close();
    }

    private void row(int i,int layer,float nx,float ny,float depth,int color,float opacity){
        int k=i+layer*STRIDE;
        vertices[2*k]=edgeX[i]-depth*nx;
        vertices[2*k+1]=edgeY[i]-depth*ny;
        colors[k]=Ui.alpha(color,Math.round(255*Liquid.clamp(opacity)));
    }

    private void reflections(float glow,float turn,float release){
        float swing=(float)Math.sin(turn), elevation=(float)Math.cos(turn);
        float focus=light==null?1:light.width;
        float unit=Math.min(h,w*.35f);
        float travel=release*(2-release);
        float front=contact+(w-contact)*travel;
        float back=directed?front:contact*(1-travel);
        float lean=dx/(4*dp);
        float offset=light==null?0:light.offset;
        float top=back+unit*(.82f*swing-.37f*lean+.43f*offset);
        float bottom=front-unit*(.62f*swing+.31f*elevation+.26f*lean+.95f*offset);
        float balance=Math.max(-1,Math.min(1,elevation+.41f*tilt));
        float scale=Math.min(dp,r*.055f);
        int shadow=dark?0x04091a:tinted?0x0e3587:neutral?0x4e647b:0x315886;
        int cool=neutral?0xc1d4e2:dark?0x98dafe:tinted?0x82eaff:0x8bc1ea;
        float base=wake?0:1;
        float roll=glow*(.38f*elevation+.19f*lean);
        for(int i=0;i<=N;i++){
            // Project the light against the local normal of the *bent* rim.
            // A change of slope squeezes the light, even under a still finger.
            int prev=i==0?N-1:i-1,next=i==N?1:i+1;
            float nx=edgeY[next]-edgeY[prev],ny=edgeX[prev]-edgeX[next];
            float inv=1/(float)Math.sqrt(Math.max(.0001f,nx*nx+ny*ny));
            nx*=inv;ny*=inv;
            float x=edgeX[i],lower=(ny+1)*.5f;
            float u=x/w-.5f;
            float sky=GlassRail.lobe((u-.29f*ny+.50f*nx-.15f*glow*swing)/.39f);
            float side=GlassRail.lobe((nx*(.76f+roll*.54f)-ny*(.65f-roll*.60f))/.38f);
            float reverse=GlassRail.lobe((nx*.84f+ny*.56f-roll*.46f)/.48f);
            float ambient=base*Liquid.clamp(.84f*sky+.92f*side+.43f*reverse);
            // A window and its weaker return meet different parts of the
            // bevel. The offset rolls through the two rounded ends.
            float pos=top+(bottom-top)*lower;
            float s=(x-pos)/unit+.81f*nx;
            float power=.70f+.30f*balance*(1-2*lower);
            float span=focus*(.73f+.25f*(1-power)+.23f*swing*ny);
            float band=GlassRail.lobe(s/span);
            float flash=GlassRail.lobe((s+.12f*ny*elevation)/(.38f*span));
            float echo=GlassRail.lobe((s-.57f*ny-.26f*elevation)/(.61f*span));
            float intensity=glow*power;
            float key=intensity*(.75f*band+.45f*flash+.42f*echo);
            float fill=intensity*(.6f*band+.69f*echo);
            float bright=Liquid.clamp(ambient*(1-.44f*glow)+key);
            float width=scale*(.55f+.42f*bright+.38f*key);
            float depth=width+scale*(1.1f+1.25f*ambient+1.85f*fill+.72f*intensity*echo);
            float opacity=base*.17f+.64f*bright+.35f*key;
            float shadowAlpha=base*(.063f+.16f*(1-ambient))+(.25f*key+.09f*fill);
            // A narrow grazing reflection, its dark underside and a more
            // diffuse caustic inside. Fade both ends of each radial section.
            row(i,0,nx,ny,-.46f*scale,Color.WHITE,0);
            row(i,1,nx,ny,.07f*scale,Color.WHITE,opacity);
            row(i,2,nx,ny,width*.76f,Color.WHITE,opacity*(.48f+.51f*bright));
            row(i,3,nx,ny,width+.23f*scale,shadow,shadowAlpha);
            row(i,4,nx,ny,depth-.62f*scale,shadow,shadowAlpha*.31f);
            row(i,5,nx,ny,depth,0xf7fdff,.24f*ambient+.76f*key+.39f*fill);
            row(i,6,nx,ny,depth+scale*(.8f+fill),cool,.064f*ambient+.45f*fill);
            row(i,7,nx,ny,depth+scale*(2.3f+2.3f*fill),cool,.022f*ambient+.19f*fill);
            row(i,8,nx,ny,depth+scale*(4.8f+5.2f*fill),cool,0);
        }
    }

    void draw(Canvas c,Rect bounds,int alpha,float x,float y,float glow,float force,
              float pullX,float pullY,float release,boolean forward){
        if(w!=bounds.width()||h!=bounds.height())resize(bounds.width(),bounds.height());
        int saved=c.save();
        c.translate(bounds.left,bounds.top);
        contact=Float.isNaN(x)?w*.5f:Math.max(0,Math.min(w,x-bounds.left));
        tilt=2*Liquid.clamp((y-bounds.top)/h)-1;
        directed=forward;
        phase=wake?0:release;
        spread=2.6f*release*(2-release);
        load=wake?0:force;
        dx=wake?0:pullX;dy=wake?0:pullY;
        float turn=light==null?0:light.angle+light.drift*(light.age*(2-light.age)+.46f*release);
        turn+=.53f*load+dx/(8*dp)+dy/(6*dp);
        boolean resting=glow==0&&load==0&&dx==0&&dy==0&&phase==0;
        if(!resting||!restCached){
            shape();
            reflections(glow,turn,release);
            restCached=resting;
        }
        if(!wake){
            matrix.setTranslate(0,h*.074f*glow*(float)Math.cos(turn));
            body.getShader().setLocalMatrix(matrix);
            body.setAlpha(alpha);
            c.drawPath(contour,body);
        }
        rim.setAlpha(alpha);
        c.drawBitmapMesh(WHITE,N,ROWS-1,vertices,0,colors,0,rim);
        c.restoreToCount(saved);
    }
}
