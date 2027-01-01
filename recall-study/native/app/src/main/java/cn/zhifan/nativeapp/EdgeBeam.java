package cn.zhifan.nativeapp;

import android.graphics.*;

/** A variable width ribbon following a rounded window. Distances are measured
 * on the moving outline. The two reflections travel in opposite directions. */
final class EdgeBeam {
    static final int BLUE=0,GREEN=1,RED=2,GOLD=3;
    private static final int FLAT=30,TURN=24,SIDE=44,BACK=10;
    private static final int N=2*(FLAT+TURN+SIDE+BACK),STRIDE=N+1,ROWS=11;
    private static final Bitmap WHITE=white();
    private static Bitmap white(){
        Bitmap pixel=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888);
        pixel.eraseColor(Color.WHITE);return pixel;
    }
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final float[] x=new float[STRIDE],y=new float[STRIDE];
    private final float[] nx=new float[STRIDE],ny=new float[STRIDE],length=new float[STRIDE];
    private final float[] vertices=new float[2*ROWS*STRIDE];
    private final int[] colors=new int[ROWS*STRIDE];
    private final Ui ui;
    private int count,tone=BLUE;
    private float varSeed,varAsym,varSwell;

    EdgeBeam(Ui u){ui=u;}
    EdgeBeam tone(int t){tone=t;return this;}
    EdgeBeam variation(float seed,float asym,float swell){
        varSeed=seed;
        varAsym=Math.max(-1f,Math.min(1f,asym));
        varSwell=Math.max(0f,Math.min(1f,swell));
        return this;
    }
    private void point(float a,float b,float dx,float dy){
        int i=count++;
        x[i]=a;y[i]=b;nx[i]=dx;ny[i]=dy;
        if(i>0){
            float p=a-x[i-1],q=b-y[i-1];
            length[i]=length[i-1]+(float)Math.sqrt(p*p+q*q);
        }
    }
    private void line(float a,float b,float dx,float dy,int n){
        float left=x[count-1],top=y[count-1];
        for(int i=1;i<=n;i++)point(left+(a-left)*i/n,top+(b-top)*i/n,dx,dy);
    }
    private void bend(float a,float b,float rx,float ry,int quadrant,int n){
        for(int i=1;i<=n;i++){
            double theta=(quadrant+i/(double)n)*Math.PI*.5;
            float dx=(float)Math.cos(theta),dy=(float)Math.sin(theta);
            point(a+rx*dx,b+ry*dy,dx,dy);
        }
    }
    private static float spot(float distance,float perimeter,float before,float after){
        // The outline is closed. Let both tails continue through its first
        // vertex instead of dropping abruptly at the start of the top edge.
        if(distance>perimeter*.5f)distance-=perimeter;
        else if(distance<-perimeter*.5f)distance+=perimeter;
        float a=distance/(distance<0?before:after);
        if(Math.abs(a)>=1)return 0;
        float f=1-a*a;return f*f;
    }
    private void row(int i,int layer,float d,int color,float alpha){
        int k=i+layer*STRIDE;
        vertices[2*k]=x[i]-nx[i]*d;vertices[2*k+1]=y[i]-ny[i]*d;
        colors[k]=Ui.alpha(color,Math.round(Liquid.clamp(alpha)*255));
    }
    void draw(Canvas c,float width,float top,float bottom,float left,float rx,float ry,
              float phase,float pulse,float force,float power){
        ribbon(c,width,top,bottom,left,rx,ry,phase,pulse,force,power,false);
    }
    /** Volumetric rim light for a Top-Left anchored diagonal corner wave.
     * Caller mirrors canvas transforms for Top-Right, Bottom-Left, and Bottom-Right. */
    void drawCorner(Canvas c,float width,float height,float anchorR,
                    float sideRx,float sideRy,float leadRx,float leadRy,
                    float phase,float pulse,float force,float power){
        if(pulse<.004f||width<4f||height<4f)return;
        anchorR=Math.min(anchorR,Math.min(width,height)*.25f);
        leadRx=Math.min(leadRx,width*.82f);
        leadRy=Math.min(leadRy,height*.82f);
        sideRx=Math.min(sideRx,Math.max(0f,width-Math.max(anchorR,leadRx)));
        sideRy=Math.min(sideRy,Math.max(0f,height-Math.max(anchorR,leadRy)));
        count=0;
        point(anchorR,0f,0f,-1f);
        line(width-sideRx,0f,0f,-1f,FLAT);
        bend(width-sideRx,sideRy,sideRx,sideRy,-1,TURN);
        line(width,height-leadRy,1f,0f,SIDE);
        bend(width-leadRx,height-leadRy,leadRx,leadRy,0,TURN);
        line(sideRx,height,0f,1f,FLAT);
        bend(sideRx,height-sideRy,sideRx,sideRy,1,BACK);
        line(0f,anchorR,-1f,0f,SIDE);
        bend(anchorR,anchorR,anchorR,anchorR,2,BACK);
        float perimeter=length[N];
        float crest=length[FLAT+TURN+SIDE+TURN/2];
        float upper=length[FLAT+TURN/2];
        float lower=length[FLAT+2*TURN+SIDE+FLAT+BACK/2];
        float s=WindowWave.ramp(phase,.19f,.83f);
        float primary=crest+(upper-crest)*Math.min(1f,.38f+1.08f*s);
        float secondary=crest+(lower-crest)*Math.min(1f,.30f+1.16f*s);
        float backSpot=perimeter-anchorR*1.4f-(height-anchorR)*(.16f+.46f*s);
        float dp=ui.density,unit=Math.min(dp*148f,Math.min(width,height)*.58f);
        int deep=tone==GREEN?(ui.dark?0x14b86a:0x0e9453)
                :tone==RED?(ui.dark?0xd94b54:0xc4313b)
                :tone==GOLD?(ui.dark?0xefa00a:0xe69808)
                :(ui.dark?0x247fff:0x034fd6);
        int cold=tone==GREEN?(ui.dark?0x4ce89f:0x16c470)
                :tone==RED?(ui.dark?0xff828a:0xeb5660)
                :tone==GOLD?(ui.dark?0xffd642:0xffbf1a)
                :(ui.dark?0x64ccff:0x007afb);
        int hot=tone==GREEN?(ui.dark?0xe8fff4:0x8ef5c4)
                :tone==RED?(ui.dark?0xffecee:0xffb3b8)
                :tone==GOLD?(ui.dark?0xfffff6d6:0xffffea94)
                :(ui.dark?0xecfdff:0x65caff);
        int trEnd=FLAT+TURN;
        int brEnd=FLAT+2*TURN+SIDE;
        int blEnd=FLAT+2*TURN+SIDE+FLAT+BACK;
        for(int i=0;i<=N;i++){
            float at=length[i];
            float a=spot(at-primary,perimeter,unit*.82f,unit*1.54f);
            float b=spot(at-secondary,perimeter,unit*1.32f,unit*.74f);
            float d=spot(at-backSpot,perimeter,unit*.78f,unit*.54f);
            float bright=Math.min(1f,a+.93f*b+.56f*d);
            float curve=Math.abs(nx[i]*ny[i])*2f;
            float front=Liquid.clamp(((x[i]/width+y[i]/height)*.5f-.28f)*1.9f);
            float band=force*front;
            float flare=Liquid.clamp(bright+.48f*curve*band);
            float opacity=pulse*power;
            float core=dp*(.33f+flare*flare*2.25f+.65f*band);
            float shine=opacity*(.05f+.91f*flare+.11f*band);
            float haze=opacity*(.045f+.60f*flare+.29f*band);
            float reach=dp*(6f+23f*bright+force*(17f+front*22f));
            if(!ui.dark){
                core*=1f+bright*.085f;
                shine*=1.09f;
                haze*=1.08f;
            }
            float radius;
            if(i<=trEnd)radius=Math.min(sideRx,sideRy);
            else if(i<=brEnd)radius=Math.min(leadRx,leadRy);
            else if(i<=blEnd)radius=Math.min(sideRx,sideRy);
            else radius=anchorR;
            float limit=Math.min(width,height)*.43f;
            float outer=Math.min(limit,reach*.33f);
            if(curve>.001f)limit=Math.min(limit,Math.max(dp*4f,radius*.96f));
            float inside=Math.min(limit,reach);
            core=Math.min(core,inside*.36f);
            float tail=inside-core;
            row(i,0,-outer,deep,0f);
            row(i,1,-outer*.46f,deep,haze*.135f);
            row(i,2,-outer*.18f,cold,haze*.4f);
            row(i,3,-core*.32f,deep,shine*.88f);
            row(i,4,core*.38f,hot,shine);
            row(i,5,core,cold,shine*.93f);
            row(i,6,core+tail*.055f,deep,haze);
            row(i,7,core+tail*.15f,cold,haze*.76f);
            row(i,8,core+tail*.36f,cold,haze*.40f);
            row(i,9,core+tail*.67f,deep,haze*.13f);
            row(i,10,inside,deep,0f);
        }
        c.drawBitmapMesh(WHITE,N,ROWS-1,vertices,0,colors,0,paint);
    }
    private void buildScreenPerimeter(float w,float h,float r){
        count=0;
        point(r,0,0,-1);
        line(w-r,0,0,-1,FLAT);
        bend(w-r,r,r,r,-1,TURN);
        line(w,h-r,1,0,SIDE);
        bend(w-r,h-r,r,r,0,TURN);
        line(r,h,0,1,FLAT);
        bend(r,h-r,r,r,1,BACK);
        line(0,r,-1,0,SIDE);
        bend(r,r,r,r,2,BACK);
    }
    private float nearestArcLength(float ox,float oy){
        int best=0;
        float bestD2=Float.MAX_VALUE;
        for(int i=0;i<N;i++){
            float dx=x[i]-ox,dy=y[i]-oy;
            float d2=dx*dx+dy*dy;
            if(d2<bestD2){bestD2=d2;best=i;}
        }
        int prev=(best-1+N)%N,next=(best+1)%N;
        float bestS=length[best];
        float candD2=bestD2;
        for(int n=0;n<2;n++){
            int a=n==0?prev:best,b=n==0?best:next;
            float sx=x[b]-x[a],sy=y[b]-y[a];
            float seg2=sx*sx+sy*sy;
            if(seg2>1e-4f){
                float f=Liquid.clamp(((ox-x[a])*sx+(oy-y[a])*sy)/seg2);
                float px=x[a]+sx*f-ox,py=y[a]+sy*f-oy;
                float d2=px*px+py*py;
                if(d2<candD2){
                    candD2=d2;
                    float segLen=(b==0?length[N]:length[b])-length[a];
                    bestS=length[a]+segLen*f;
                }
            }
        }
        float total=length[N];
        while(bestS<0f)bestS+=total;
        while(bestS>=total)bestS-=total;
        return bestS;
    }
    private void samplePerimeter(float s,float[] out,int off){
        float total=length[N];
        while(s<0f)s+=total;
        while(s>=total)s-=total;
        int lo=0,hi=N;
        while(lo+1<hi){
            int mid=(lo+hi)>>>1;
            if(length[mid]<=s)lo=mid;else hi=mid;
        }
        float seg=Math.max(1e-4f,length[hi]-length[lo]);
        float f=Liquid.clamp((s-length[lo])/seg);
        out[off]=x[lo]+(x[hi]-x[lo])*f;
        out[off+1]=y[lo]+(y[hi]-y[lo])*f;
        float enx=nx[lo]+(nx[hi]-nx[lo])*f;
        float eny=ny[lo]+(ny[hi]-ny[lo])*f;
        float nLen=(float)Math.hypot(enx,eny);
        if(nLen>1e-4f){enx/=nLen;eny/=nLen;}
        out[off+2]=enx;
        out[off+3]=eny;
    }
    // The screen rim grows both ways from the entry side. A committed swipe
    // joins the two tips on the opposite edge. Cancellation only retracts them.
    void screen(Canvas c,float w,float h,int side,float y,float pull,float t,boolean accepted){
        if(side==0||pull<=0||w<2||h<2||t>=1)return;
        float dp=ui.density,r=Math.min(dp*21,Math.min(w,h)*.18f);
        buildScreenPerimeter(w,h,r);
        float total=length[N],half=total*.5f;
        float origin=length[FLAT+TURN]+Math.max(0,Math.min(h-2*r,y-r));
        float sweep=accepted?WindowWave.ramp(t,0,.48f):0;
        float energy=accepted?1-WindowWave.ramp(t,.32f,1):1-Liquid.smooth(t);
        float level=accepted?pull+(1-pull)*WindowWave.ramp(t,0,.14f):pull;
        float start=dp*74+level*(half*.48f-dp*74);
        float front=accepted?start+(half*1.13f-start)*sweep:start*energy;
        int blue=tone==GREEN?(ui.dark?0x16ba6c:0x109654)
                :tone==RED?(ui.dark?0xd94b54:0xc4313b)
                :tone==GOLD?(ui.dark?0xefa00a:0xe69808)
                :(ui.dark?0x247bff:0x034fdd);
        int sky=tone==GREEN?(ui.dark?0x52eb9e:0x18c773)
                :tone==RED?(ui.dark?0xff828a:0xeb5660)
                :tone==GOLD?(ui.dark?0xffd642:0xffbf1a)
                :(ui.dark?0x48bfff:0x0082ff);
        int ice=tone==GREEN?(ui.dark?0xebfff6:0x94f7c8)
                :tone==RED?(ui.dark?0xffecee:0xffb3b8)
                :tone==GOLD?(ui.dark?0xfffff6d6:0xffffea94)
                :(ui.dark?0xedffff:0x6fdcff);
        boolean organic=varSeed!=0f||varAsym!=0f||varSwell!=0f;
        float echoFront=front-half*.34f;
        float echoWeight=organic?(0.24f+0.16f*varSwell)*WindowWave.ramp(t,.18f,.36f)*(1f-WindowWave.ramp(t,.56f,1f)):0f;
        for(int i=0;i<=N;i++){
            float delta=length[i]-origin;
            if(delta>half)delta-=total;
            if(delta<-half)delta+=total;
            float d=Math.abs(delta);
            float armFront=organic?front+(delta>=0f?varAsym:-varAsym)*dp*38f:front;
            float spread=Math.min(dp*107,half*.15f);
            float open=1-WindowWave.ramp(d,armFront-spread,armFront+spread);
            float near=GlassRail.lobe(d/(dp*168));
            float tip=GlassRail.lobe((d-armFront+spread*.55f)/spread);
            float echoTip=echoWeight>0.01f?echoWeight*GlassRail.lobe((d-echoFront)/(spread*.88f)):0f;
            float waveMod=organic?(.86f+.28f*(.5f+.5f*(float)Math.sin(delta/(dp*108f)-t*9.2f+varSeed)))*(1f+.12f*varSwell):1f;
            float turn=Math.abs(nx[i]*ny[i])*2;
            float glint=Liquid.clamp(near*(1-.69f*sweep)+tip+echoTip+.36f*turn)*waveMod;
            float light=energy*level*open*(organic?(.92f+.16f*waveMod):1f);
            float core=dp*(.79f+1.86f*glint+.66f*sweep);
            float glow=light*(.44f+.51f*glint+.12f*sweep);
            float span=Math.min(turn>0?r*.96f:dp*43,dp*(17+16*glint+8*sweep));
            float tail=span-core;
            row(i,0,0,blue,.94f*light);
            row(i,1,core*.31f,sky,light);
            row(i,2,core*.66f,ice,light*(.6f+.46f*glint));
            row(i,3,core,sky,glow);
            row(i,4,core+tail*.043f,blue,glow*.83f);
            row(i,5,core+tail*.108f,sky,glow*.61f);
            row(i,6,core+tail*.22f,sky,glow*.4f);
            row(i,7,core+tail*.38f,blue,glow*.22f);
            row(i,8,core+tail*.56f,blue,glow*.10f);
            row(i,9,core+tail*.78f,blue,glow*.04f);
            row(i,10,span,blue,0);
        }
        c.save();
        if(side<0){c.translate(w,0);c.scale(-1,1);}
        c.drawBitmapMesh(WHITE,N,ROWS-1,vertices,0,colors,0,paint);
        c.restore();
    }
    /** Crisp screen bezel ribbon matching screen(), projected to the nearest perimeter
     * point of (originX, originY) so top pull-down and bottom-right triggers stay exact. */
    void screenFrom(Canvas c,float w,float h,float originX,float originY,
                    float pull,float t,boolean accepted,float[] outCrests){
        if(pull<=0||w<2||h<2||t>=1)return;
        float dp=ui.density,r=Math.min(dp*21,Math.min(w,h)*.18f);
        buildScreenPerimeter(w,h,r);
        float total=length[N],half=total*.5f;
        float origin=nearestArcLength(originX,originY);
        float sweep=accepted?WindowWave.ramp(t,0,.48f):0;
        float energy=accepted?1-WindowWave.ramp(t,.32f,1):1-Liquid.smooth(t);
        float level=accepted?pull+(1-pull)*WindowWave.ramp(t,0,.14f):pull;
        float start=dp*74+level*(half*.48f-dp*74);
        float front=accepted?start+(half*1.13f-start)*sweep:start*energy;
        float crestDist=Math.min(half,front);
        if(outCrests!=null&&outCrests.length>=8){
            samplePerimeter(origin+crestDist,outCrests,0);
            samplePerimeter(origin-crestDist,outCrests,4);
        }
        int blue=tone==GREEN?(ui.dark?0x16ba6c:0x109654)
                :tone==RED?(ui.dark?0xd94b54:0xc4313b)
                :tone==GOLD?(ui.dark?0xefa00a:0xe69808)
                :(ui.dark?0x247bff:0x034fdd);
        int sky=tone==GREEN?(ui.dark?0x52eb9e:0x18c773)
                :tone==RED?(ui.dark?0xff828a:0xeb5660)
                :tone==GOLD?(ui.dark?0xffd642:0xffbf1a)
                :(ui.dark?0x48bfff:0x0082ff);
        int ice=tone==GREEN?(ui.dark?0xebfff6:0x94f7c8)
                :tone==RED?(ui.dark?0xffecee:0xffb3b8)
                :tone==GOLD?(ui.dark?0xfffff6d6:0xffffea94)
                :(ui.dark?0xedffff:0x6fdcff);
        float maxSpan=Math.min(w,h)*.38f;
        boolean organic=varSeed!=0f||varAsym!=0f||varSwell!=0f;
        float echoFront=front-half*.34f;
        float echoWeight=organic?(0.24f+0.16f*varSwell)*WindowWave.ramp(t,.18f,.36f)*(1f-WindowWave.ramp(t,.56f,1f)):0f;
        for(int i=0;i<=N;i++){
            float delta=length[i]-origin;
            if(delta>half)delta-=total;
            if(delta<-half)delta+=total;
            float d=Math.abs(delta);
            float armFront=organic?front+(delta>=0f?varAsym:-varAsym)*dp*38f:front;
            float spread=Math.min(dp*107,half*.15f);
            float open=1-WindowWave.ramp(d,armFront-spread,armFront+spread);
            float near=GlassRail.lobe(d/(dp*168));
            float tip=GlassRail.lobe((d-armFront+spread*.55f)/spread);
            float echoTip=echoWeight>0.01f?echoWeight*GlassRail.lobe((d-echoFront)/(spread*.88f)):0f;
            float waveMod=organic?(.86f+.28f*(.5f+.5f*(float)Math.sin(delta/(dp*108f)-t*9.2f+varSeed)))*(1f+.12f*varSwell):1f;
            float turn=Math.abs(nx[i]*ny[i])*2;
            float glint=Liquid.clamp(near*(1-.69f*sweep)+tip+echoTip+.36f*turn)*waveMod;
            float light=energy*level*open*(organic?(.92f+.16f*waveMod):1f);
            float core=dp*(.79f+1.86f*glint+.66f*sweep);
            float glow=light*(.44f+.51f*glint+.12f*sweep);
            float span=Math.min(maxSpan,Math.min(turn>0?r*.96f:dp*43,dp*(17+16*glint+8*sweep)));
            float tail=Math.max(dp,span-core);
            row(i,0,0,blue,.94f*light);
            row(i,1,core*.31f,sky,light);
            row(i,2,core*.66f,ice,light*(.6f+.46f*glint));
            row(i,3,core,sky,glow);
            row(i,4,core+tail*.043f,blue,glow*.83f);
            row(i,5,core+tail*.108f,sky,glow*.61f);
            row(i,6,core+tail*.22f,sky,glow*.4f);
            row(i,7,core+tail*.38f,blue,glow*.22f);
            row(i,8,core+tail*.56f,blue,glow*.10f);
            row(i,9,core+tail*.78f,blue,glow*.04f);
            row(i,10,span,blue,0);
        }
        c.drawBitmapMesh(WHITE,N,ROWS-1,vertices,0,colors,0,paint);
    }
    void tab(Canvas c,float w,float h,float phase,float alpha){
        ribbon(c,w,0,h,h*.5f,h*.5f,h*.5f,phase,alpha,0,1,true);
    }
    private void ribbon(Canvas c,float width,float top,float bottom,float left,float rx,float ry,
              float phase,float pulse,float force,float power,boolean small){
        float h=bottom-top;
        if(pulse<.004f||width<2||h<2)return;
        count=0;
        left=Math.min(left,Math.min(width,h)*.5f);
        rx=Math.min(width-left,rx);ry=Math.min(h*.5f,ry);
        point(left,top,0,-1);
        line(width-rx,top,0,-1,FLAT);
        bend(width-rx,top+ry,rx,ry,-1,TURN);
        line(width,bottom-ry,1,0,SIDE);
        bend(width-rx,bottom-ry,rx,ry,0,TURN);
        line(left,bottom,0,1,FLAT);
        bend(left,bottom-left,left,left,1,BACK);
        line(0,top+left,-1,0,SIDE);
        bend(left,top+left,left,left,2,BACK);
        float upper=length[FLAT+TURN/2],lower=length[FLAT+TURN+SIDE+TURN/2];
        float half=(upper+lower)*.5f;
        float s=WindowWave.ramp(phase,.19f,.83f);
        float primary=half+(upper-half)*Math.min(1,.40f+1.12f*s)-width*.68f*s*s;
        float secondary=half+(lower-half)*Math.min(1,.26f+1.25f*s)+width*.53f*s*s;
        float perimeter=length[N];
        float leftSpot=perimeter-left*1.6f-h*(.19f+.59f*s);
        float dp=ui.density,unit=Math.min(dp*146,Math.min(h,width)*.58f);
        if(small)unit=h*.74f;
        int deep=tone==GREEN?(ui.dark?0x14b86a:0x0e9453)
                :tone==RED?(ui.dark?0xd94b54:0xc4313b)
                :tone==GOLD?(ui.dark?0xefa00a:0xe69808)
                :(ui.dark?0x247fff:0x034fd6);
        int cold=tone==GREEN?(ui.dark?0x4ce89f:0x16c470)
                :tone==RED?(ui.dark?0xff828a:0xeb5660)
                :tone==GOLD?(ui.dark?0xffd642:0xffbf1a)
                :(ui.dark?0x64ccff:0x007afb);
        int hot=tone==GREEN?(ui.dark?0xe8fff4:0x8ef5c4)
                :tone==RED?(ui.dark?0xffecee:0xffb3b8)
                :tone==GOLD?(ui.dark?0xfffff6d6:0xffffea94)
                :(ui.dark?0xecfdff:0x65caff);
        for(int i=0;i<=N;i++){
            float at=length[i];
            float a=spot(at-primary,perimeter,unit*.76f,unit*1.62f);
            float b=spot(at-secondary,perimeter,unit*1.25f,unit*.67f);
            float d=spot(at-leftSpot,perimeter,unit*.86f,unit*.57f);
            float bright=Math.min(1,a+.93f*b+.69f*d);
            float curve=Math.abs(nx[i]*ny[i])*2;
            float front=Liquid.clamp((x[i]/width-.29f)*1.8f);
            float band=force*front;
            float flare=Liquid.clamp(bright+.46f*curve*band);
            float opacity=pulse*power;
            float core=dp*(.33f+flare*flare*2.25f+.65f*band);
            float shine=opacity*(.05f+.91f*flare+.11f*band);
            float haze=opacity*(.045f+.60f*flare+.29f*band);
            float reach=dp*(6+23*bright+force*(17+front*22));
            if(small){
                // The dock uses the same travelling peaks as an opening
                // window, reduced to a narrow edge with a short falloff.
                core=dp*(.29f+.89f*bright);
                shine=opacity*(.022f+.95f*bright);
                haze=opacity*(.012f+.43f*bright);
                reach=dp*(2+7*bright);
            }
            if(!ui.dark){
                // White paper already supplies the highlight. Keep a
                // saturated blue shoulder and spend width on the peaks only.
                core*=1+bright*(small?.38f:.085f);
                shine*=small?1.26f:1.09f;
                haze*=small?1.44f:1.08f;
            }
            // Prevent the inner halo from crossing itself at tight corners.
            float radius=i<=FLAT||i>=FLAT+2*TURN+SIDE?left:Math.min(rx,ry);
            float limit=Math.min(width,h)*.43f;
            float outer=Math.min(limit,reach*.33f);
            if(curve>.001f)limit=Math.min(limit,radius*.96f);
            float inside=Math.min(limit,reach);
            core=Math.min(core,inside*.36f);
            float tail=inside-core;
            row(i,0,-outer,deep,0);
            row(i,1,-outer*.46f,deep,haze*.135f);
            row(i,2,-outer*.18f,cold,haze*.4f);
            row(i,3,-core*.32f,deep,shine*.88f);
            row(i,4,core*.38f,hot,shine);
            row(i,5,core,cold,shine*.93f);
            row(i,6,core+tail*.055f,deep,haze);
            row(i,7,core+tail*.15f,cold,haze*.76f);
            row(i,8,core+tail*.36f,cold,haze*.40f);
            row(i,9,core+tail*.67f,deep,haze*.13f);
            row(i,10,inside,deep,0);
        }
        c.drawBitmapMesh(WHITE,N,ROWS-1,vertices,0,colors,0,paint);
    }
}
