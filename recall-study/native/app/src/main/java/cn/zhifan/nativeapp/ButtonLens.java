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
        float age, hold;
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
            hold+=seconds;
            age=Math.min(1,age+seconds/duration);
            return age<1;
        }
    }

    Light light;
    private boolean dark, tinted, neutral, wake, accented, ghost;
    private int customAccent;
    private float maxRadiusPx,insetX,insetY;
    private final float dp;
    private Paint body, touchPool, rim;
    private Path contour;
    private Matrix matrix, poolMatrix;
    private RadialGradient touchPoolGrad;
    private float[] edgeX, edgeY, vertices;
    private int[] colors;
    private float w,h,r,contact,contactY,tilt,load,dx,dy,phase,spread;
    private boolean directed,restCached,tallRect,isCapsule;

    private void ensureBuffers(){
        if(edgeX!=null)return;
        body=new Paint(Paint.ANTI_ALIAS_FLAG);
        touchPool=new Paint(Paint.ANTI_ALIAS_FLAG);
        rim=new Paint(Paint.ANTI_ALIAS_FLAG);
        contour=new Path();
        matrix=new Matrix();
        poolMatrix=new Matrix();
        edgeX=new float[STRIDE];
        edgeY=new float[STRIDE];
        vertices=new float[2*ROWS*STRIDE];
        colors=new int[ROWS*STRIDE];
    }

    ButtonLens(Ui u,int kind){
        this(u,kind,0,0f,0f,0f);
    }

    ButtonLens(Ui u,int kind,int accent,float radiusDp){
        this(u,kind,accent,radiusDp,0f,0f);
    }

    ButtonLens(Ui u,int kind,int accent,float radiusDp,float insetXDp,float insetYDp){
        dp=u.density;
        dark=u.dark;
        neutral=kind==Liquid.CLEAR_NEUTRAL;
        tinted=kind==Liquid.TINT;
        wake=kind==Liquid.WAKE;
        accented=kind==Liquid.ACCENT&&accent!=0;
        ghost=kind==Liquid.GHOST;
        customAccent=accent;
        maxRadiusPx=radiusDp>0f?u.dp(radiusDp):0f;
        insetX=insetXDp>0f?u.dp(insetXDp):0f;
        insetY=insetYDp>0f?u.dp(insetYDp):0f;
    }

    boolean isGhost(){return ghost;}

    float outlineRadius(Rect b){
        return outlineRadius(b.width(),b.height());
    }

    float outlineRadius(int width,int height){
        float bw=Math.max(1f,width-2f*insetX);
        float bh=Math.max(1f,height-2f*insetY);
        float max=Math.min(bw,bh)*.5f;
        return maxRadiusPx>0f?Math.min(maxRadiusPx,max):max;
    }

    void setAccent(Ui u,int accent,float radiusDp){
        setAccent(u,accent,radiusDp,0f,0f);
    }

    void setAccent(Ui u,int accent,float radiusDp,float insetXDp,float insetYDp){
        dark=u.dark;
        tinted=false;
        wake=false;
        ghost=false;
        if(accent==0){
            neutral=true;
            accented=false;
            customAccent=0;
        }else{
            neutral=false;
            accented=true;
            customAccent=accent;
        }
        maxRadiusPx=radiusDp>0f?u.dp(radiusDp):0f;
        insetX=insetXDp>0f?u.dp(insetXDp):0f;
        insetY=insetYDp>0f?u.dp(insetYDp):0f;
        w=-1;
        restCached=false;
    }

    void setGhost(Ui u,float radiusDp,float insetXDp,float insetYDp){
        dark=u.dark;
        tinted=false;
        neutral=false;
        wake=false;
        accented=false;
        ghost=true;
        customAccent=0;
        maxRadiusPx=radiusDp>0f?u.dp(radiusDp):0f;
        insetX=insetXDp>0f?u.dp(insetXDp):0f;
        insetY=insetYDp>0f?u.dp(insetYDp):0f;
        w=-1;
        restCached=false;
    }

    private static int mix(int a,int b,float p){
        return Color.rgb(
                (int)(Color.red(a)*(1-p)+Color.red(b)*p),
                (int)(Color.green(a)*(1-p)+Color.green(b)*p),
                (int)(Color.blue(a)*(1-p)+Color.blue(b)*p));
    }

    private void resize(int width,int height){
        restCached=false;
        w=width;h=height;
        float halfMin=Math.min(w,h)*.5f;
        r=maxRadiusPx>0f?Math.min(maxRadiusPx,halfMin):halfMin;
        tallRect=h>w*1.15f;
        if(wake)return;
        int[] palette;
        if(tinted){
            palette=new int[]{0xff368ff5,0xff1978ef,0xff0966df,0xff0962d3,0xff2582ef};
        }else if(ghost){
            palette=dark?new int[]{0x3c9ad8ff,0x2462b8ff,0x1a4696ee,0x2462b8ff,0x368cd0ff}
                        :new int[]{0x88e8f8ff,0x4cc8ecff,0x34b4e6ff,0x4cc8ecff,0x76dcf6ff};
        }else if(accented){
            palette=dark
                    ?new int[]{
                        Ui.alpha(mix(customAccent,Color.WHITE,.22f),54),
                        Ui.alpha(customAccent,32),
                        Ui.alpha(customAccent,22),
                        Ui.alpha(customAccent,34),
                        Ui.alpha(mix(customAccent,Color.WHITE,.14f),56)}
                    :new int[]{
                        Ui.alpha(mix(Color.WHITE,customAccent,.12f),214),
                        Ui.alpha(mix(Color.WHITE,customAccent,.24f),136),
                        Ui.alpha(mix(Color.WHITE,customAccent,.30f),98),
                        Ui.alpha(mix(Color.WHITE,customAccent,.24f),128),
                        Ui.alpha(mix(Color.WHITE,customAccent,.12f),198)};
        }else if(dark){
            palette=neutral?new int[]{0x2ce8f0fc,0x16d2dce8,0x0f161e2a,0x1a424e60,0x2c6e7e94}
                           :new int[]{0x44a8dcff,0x2654a8ff,0x1e2c76e8,0x284e9eff,0x4088ccff};
        }else{
            palette=neutral?new int[]{0xe0f9ffff,0x86e6f9ff,0x58daf4ff,0x6ee2f8ff,0xc4f2feff}
                           :new int[]{0xd4f4ffff,0x76d6f4ff,0x4cc2ecff,0x62d0f4ff,0xb8eafaff};
        }
        float ax=.12f/Math.max(1,w),ay=.88f/Math.max(1,h),len=ax*ax+ay*ay;
        body.setShader(new LinearGradient(0,0,ax/len,ay/len,palette,
                new float[]{0,.18f,.54f,.85f,1},Shader.TileMode.CLAMP));
        int poolCenter=tinted?0x70b8f0ff
                :neutral?(dark?0x48e6eef8:0x78dcf4ff)
                :accented?Ui.alpha(mix(customAccent,Color.WHITE,dark?.56f:.58f),dark?96:104)
                :(dark?0x6692d4ff:0x78c8ecff);
        touchPoolGrad=new RadialGradient(0f,0f,1f,poolCenter,poolCenter&0x00ffffff,Shader.TileMode.CLAMP);
        touchPool.setShader(touchPoolGrad);
    }

    // The contacted patch rises, drawing a little volume from the shoulders.
    // A brief pair of smaller ripples takes the load away on release.
    private float profile(float x,float y){
        float d;
        if(tallRect){
            float nx=(x-contact)/Math.max(1f,w*.78f);
            float ny=(y-contactY)/Math.max(1f,h*.65f);
            d=(float)Math.hypot(nx,ny);
        }else{
            d=(x-contact)/Math.min(w*.68f,h*1.68f);
        }
        float main=GlassRail.lobe(d);
        float shoulders=GlassRail.lobe(d*.61f);
        float result=load*(1.46f*main-.54f*shoulders+.08f);
        if(phase>0&&phase<1){
            float travel=(directed&&!tallRect)?d:Math.abs(d);
            result+=.54f*GlassRail.lobe((travel-spread)/.88f)*(1-phase)*Liquid.smooth(phase*6);
        }
        return result;
    }

    private float horizontal(float x,float f){
        float side=(x-w*.5f)/Math.max(1,w*.5f);
        return x+dx*(.38f+.62f*f)+side*dp*(.56f*load+2.4f*f);
    }

    private float vertical(float y,float f){
        float halfH=Math.max(1f,h*.5f);
        float v=(y-halfH)/halfH;
        float maxLift=(ghost&&!tallRect)?15f*dp:26f*dp;
        float liftScale=Math.min(halfH,maxLift);
        return y+dy*(.22f+.78f*f)+liftScale*(.158f*v+.05f*tilt)*f;
    }

    private void point(int i,float x,float y){
        float f=profile(x,y);
        edgeX[i]=horizontal(x,f);
        edgeY[i]=vertical(y,f);
    }

    private void shape(){
        float halfMin=Math.min(w,h)*.5f;
        isCapsule=r>=halfMin*.998f&&w>=h;
        if(isCapsule){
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
        }else{
            // Clockwise rounded-rect perimeter with exact same N=2*(COLS+CAPS) vertex stride.
            final int ARC=10,SIDE=12;
            float rr=Math.min(r,halfMin*.99f);
            float topW=Math.max(0f,w-2*rr);
            float sideH=Math.max(0f,h-2*rr);
            for(int i=0;i<=COLS;i++){
                float x=rr+topW*i/COLS;
                point(i,x,0);
                point(COLS+CAPS+i,w-x,h);
            }
            for(int k=1;k<=ARC;k++){
                double a=(Math.PI*.5)*k/ARC;
                float sin=(float)Math.sin(a),cos=(float)Math.cos(a);
                point(COLS+k,w-rr+rr*sin,rr-rr*cos);
                point(2*COLS+CAPS+k,rr-rr*sin,h-rr+rr*cos);
            }
            for(int k=1;k<=SIDE;k++){
                float t=(float)k/SIDE;
                point(COLS+ARC+k,w,rr+sideH*t);
                point(2*COLS+CAPS+ARC+k,0,h-rr-sideH*t);
            }
            for(int k=1;k<ARC;k++){
                double a=(Math.PI*.5)*k/ARC;
                float sin=(float)Math.sin(a),cos=(float)Math.cos(a);
                point(COLS+ARC+SIDE+k,w-rr+rr*cos,h-rr+rr*sin);
                point(2*COLS+CAPS+ARC+SIDE+k,rr-rr*cos,rr-rr*sin);
            }
        }
        edgeX[N]=edgeX[0];edgeY[N]=edgeY[0];
        contour.rewind();
        contour.moveTo(edgeX[0],edgeY[0]);
        for(int i=1;i<N;i++)contour.lineTo(edgeX[i],edgeY[i]);
        contour.close();
    }

    private void row(int i,int layer,float nx,float ny,float depth,int color,float opacity){
        if(!isCapsule&&depth>0f){
            // Smoothly compress inner mesh depth below the corner center so narrow rounded-rect corners never fold.
            float limit=Math.min(r*.88f,Math.min(w,h)*.45f);
            float threshold=limit*.55f;
            if(depth>threshold){
                float excess=depth-threshold;
                float headroom=limit-threshold;
                depth=threshold+headroom*(excess/(excess+headroom));
            }
        }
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
        float top=back+unit*(.68f*swing-.34f*lean+.39f*offset);
        float bottom=front-unit*(.52f*swing+.26f*elevation+.24f*lean+.88f*offset);
        float balance=Math.max(-1,Math.min(1,elevation+.41f*tilt));
        float scale=Math.min(dp,Math.max(1f,Math.min(w,h)*.5f)*.055f);
        int shadow=accented?mix(customAccent,dark?0x050812:0x182028,dark?.58f:.36f)
                :dark?(neutral?0x050812:0x061a42):tinted?0x0e3587:neutral?0x2c6eb8:0x1c5aa8;
        int cool=accented?mix(customAccent,Color.WHITE,dark?.38f:.34f)
                :neutral?(dark?0xb4c6dc:0x74c6ff):tinted?0x82eaff:(dark?0x74c6ff:0x5cb8ff);
        float coolBoost=accented?1.68f:(!neutral&&!tinted&&!wake)?1.55f:(neutral&&!dark)?1.32f:1f;
        float base=(wake||ghost)?0:1;
        float holdBreath=(light!=null&&glow>0)?.09f*(float)Math.sin(light.hold*4.4f):0f;
        float roll=glow*(.38f*elevation+.19f*lean+holdBreath);
        float fingerX=contact+dx*.5f;
        float fingerY=contactY+dy*.5f;
        for(int i=0;i<=N;i++){
            // Project the light against the local normal of the *bent* rim.
            // A change of slope squeezes the light, even under a still finger.
            int prev=i==0?N-1:i-1,next=i==N?1:i+1;
            float nx,ny;
            if(isCapsule){
                nx=edgeY[next]-edgeY[prev];
                ny=edgeX[prev]-edgeX[next];
            }else{
                float t1x=edgeX[i]-edgeX[prev],t1y=edgeY[i]-edgeY[prev];
                float l1=(float)Math.sqrt(Math.max(1e-6f,t1x*t1x+t1y*t1y));
                float t2x=edgeX[next]-edgeX[i],t2y=edgeY[next]-edgeY[i];
                float l2=(float)Math.sqrt(Math.max(1e-6f,t2x*t2x+t2y*t2y));
                float tx=t1x/l1+t2x/l2;
                float ty=t1y/l1+t2y/l2;
                nx=ty;
                ny=-tx;
            }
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
            float nearFinger=tallRect
                    ?GlassRail.lobe((float)Math.hypot(
                            (x-fingerX)/Math.max(w*.75f,24f*dp),
                            (edgeY[i]-fingerY)/Math.max(h*.42f,30f*dp)))
                    :GlassRail.lobe((x-fingerX)/(unit*.95f));
            float power=(.70f+.30f*balance*(1-2*lower))*(1+.08f*holdBreath);
            float span=focus*(.73f+.25f*(1-power)+.23f*swing*ny);
            float band=GlassRail.lobe(s/span);
            float flash=GlassRail.lobe((s+.12f*ny*elevation)/(.38f*span));
            float echo=GlassRail.lobe((s-.57f*ny-.26f*elevation)/(.61f*span));
            float intensity=glow*power;
            float key=intensity*(.75f*band+.45f*flash+.42f*echo)+.30f*glow*nearFinger;
            float fill=intensity*(.6f*band+.69f*echo)+.18f*glow*nearFinger;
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
            row(i,6,nx,ny,depth+scale*(.8f+fill),cool,(.064f*ambient+.45f*fill)*coolBoost);
            row(i,7,nx,ny,depth+scale*(2.3f+2.3f*fill),cool,(.022f*ambient+.19f*fill)*coolBoost);
            row(i,8,nx,ny,depth+scale*(4.8f+5.2f*fill),cool,0);
        }
    }

    void draw(Canvas c,Rect bounds,int alpha,float x,float y,float glow,float force,
              float pullX,float pullY,float release,boolean forward){
        phase=wake?0:release;
        load=wake?0:force;
        dx=wake?0:pullX;dy=wake?0:pullY;
        boolean resting=glow==0&&load==0&&dx==0&&dy==0&&phase==0;
        if((ghost||wake)&&resting)return;
        ensureBuffers();
        int bw=Math.max(1,Math.round(bounds.width()-2f*insetX));
        int bh=Math.max(1,Math.round(bounds.height()-2f*insetY));
        if(w!=bw||h!=bh)resize(bw,bh);
        int saved=c.save();
        float left=bounds.left+insetX;
        float top=bounds.top+insetY;
        c.translate(left,top);
        contact=Float.isNaN(x)?w*.5f:Math.max(0,Math.min(w,x-left));
        contactY=Float.isNaN(y)?h*.5f:Math.max(0,Math.min(h,y-top));
        tilt=2*Liquid.clamp(contactY/Math.max(1f,h))-1;
        directed=forward;
        spread=2.6f*release*(2-release);
        float holdBreath=(light!=null&&glow>0)?.09f*(float)Math.sin(light.hold*4.4f):0f;
        float turn=light==null?0:light.angle+light.drift*(light.age*(2-light.age)+.46f*release);
        turn+=.53f*load+dx/(8*dp)+dy/(6*dp)+holdBreath;
        if(!resting||!restCached){
            shape();
            reflections(glow,turn,release);
            restCached=resting;
        }
        if(!wake){
            int bodyAlpha=ghost?Math.round(alpha*Liquid.clamp(glow)):alpha;
            if(bodyAlpha>0){
                matrix.setTranslate(0,h*.074f*glow*(float)Math.cos(turn));
                body.getShader().setLocalMatrix(matrix);
                body.setAlpha(bodyAlpha);
                c.drawPath(contour,body);
            }
            if(glow>.01f&&touchPoolGrad!=null){
                float prx=Math.max(w*.46f,h*1.15f);
                float pry=Math.max(h*.82f,24f*dp);
                poolMatrix.setScale(prx,pry);
                poolMatrix.postTranslate(contact+dx*.45f,contactY+dy*.35f);
                touchPoolGrad.setLocalMatrix(poolMatrix);
                touchPool.setAlpha(Math.round(alpha*Liquid.clamp(glow*.82f)));
                c.drawPath(contour,touchPool);
            }
        }
        rim.setAlpha(alpha);
        c.drawBitmapMesh(WHITE,N,ROWS-1,vertices,0,colors,0,rim);
        c.restoreToCount(saved);
    }
}
