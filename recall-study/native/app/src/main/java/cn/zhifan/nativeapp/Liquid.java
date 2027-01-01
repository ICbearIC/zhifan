package cn.zhifan.nativeapp;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** The command capsule and the smaller, separate lens within a rating bar. */
final class Liquid extends Drawable {
    static final int TINT=0,LENS=3,CLEAR=4,CLEAR_NEUTRAL=5,WAKE=6,ACCENT=7,GHOST=8;
    private final ButtonLens button;
    private final Paint body, glow, edge;
    private final Matrix light;
    private final float density;
    private final boolean paper;
    private float lightX=Float.NaN,lightY;
    private float pullX,pullY,release,force;
    private boolean forward;
    private int opacity=255;

    Liquid(Ui u,int color,int kind){
        this(u,color,kind,0,0f,0f,0f);
    }
    Liquid(Ui u,int color,int kind,int accent,float radiusDp){
        this(u,color,kind,accent,radiusDp,0f,0f);
    }
    Liquid(Ui u,int color,int kind,int accent,float radiusDp,float insetXDp,float insetYDp){
        density=u.density;
        paper=!u.dark;
        button=kind==LENS?null:new ButtonLens(u,kind,accent,radiusDp,insetXDp,insetYDp);
        if(button!=null){
            body=glow=edge=null;
            light=null;
            return;
        }
        body=new Paint(Paint.ANTI_ALIAS_FLAG);
        glow=new Paint(Paint.ANTI_ALIAS_FLAG);
        edge=new Paint(Paint.ANTI_ALIAS_FLAG);
        light=new Matrix();
        body.setColor(color);
        edge.setStyle(Paint.Style.STROKE);
        // On paper use a blue edge instead of trying to brighten white.
        boolean bright=u.dark;
        int ice=bright?0xffd7f5ff:0xff0053cf;
        int blue=bright?0xff70baff:0xff007af9;
        int fade=Ui.alpha(blue,0);
        edge.setShader(new RadialGradient(0,0,1,
                new int[]{ice,Ui.alpha(blue,194),fade},
                new float[]{0,.39f,1},Shader.TileMode.CLAMP));
        glow.setShader(new RadialGradient(0,0,1,
                new int[]{Ui.alpha(blue,bright?88:105),Ui.alpha(blue,bright?30:39),fade},
                new float[]{0,.32f,1},Shader.TileMode.CLAMP));
    }
    static void install(Ui u,View v,int color,int kind,Runnable click){
        if(kind==CLEAR||kind==CLEAR_NEUTRAL){
            if(!u.glass){
                android.graphics.drawable.GradientDrawable flat=new android.graphics.drawable.GradientDrawable();
                flat.setColor(u.dark?0xff262830:0xffeef2f8);
                flat.setCornerRadius(u.dp(30));
                flat.setStroke(Math.max(1,u.dp(1)),u.line);
                v.setBackground(flat);u.press(v,click);return;
            }
            v.setBackground(new Liquid(u,color,kind));
            u.floatView(v,kind==CLEAR?(u.dark?3f:4f):(u.dark?2.5f:3.5f));
            GlassLight.attachSheen(u,v,kind==CLEAR?u.blue:0,0f);
            GlassPress.swell(v,click);
            return;
        }
        if(!u.glass){v.setBackground(u.round(color,30));u.press(v,click);return;}
        v.setBackground(new Liquid(u,color,kind));u.floatView(v,kind==TINT?4:2.8f);
        if(kind!=WAKE&&kind!=LENS)GlassLight.attachSheen(u,v,kind==TINT?color:0,0f);
        GlassPress.swell(v,click);
    }
    static void installAccent(Ui u,View v,int accent,float radiusDp,Runnable click){
        if(!u.glass){
            v.setBackground(u.well(radiusDp,accent));
            if(click!=null)u.press(v,click);
            return;
        }
        int kind=accent==0?CLEAR_NEUTRAL:ACCENT;
        v.setBackground(new Liquid(u,u.surface,kind,accent,radiusDp));
        u.floatView(v,accent==0?(u.dark?1.8f:2.6f):(u.dark?2.2f:3.2f));
        GlassLight.attachSheen(u,v,accent,radiusDp);
        if(click!=null)GlassPress.swell(v,click);
    }
    /** Non-interactive 3D ButtonLens liquid-glass badge for key status chips (replaces flat 2D wells). */
    static void installBadge(Ui u,View v,int accent,float radiusDp){
        if(!u.glass){
            v.setBackground(u.well(radiusDp,accent));
            return;
        }
        int tint=accent;
        if(accent==u.green)tint=u.dark?0xff3be296:0xff14b866;
        else if(accent==u.red)tint=u.dark?0xffff6c76:0xffe83e48;
        else if(accent==u.amber)tint=u.dark?0xffffc04d:0xfff08a18;
        else if(accent==u.blue)tint=u.dark?0xff64adff:0xff0a78f0;
        int kind=tint==0?CLEAR_NEUTRAL:ACCENT;
        v.setBackground(new Liquid(u,u.surface,kind,tint,radiusDp));
        u.floatView(v,tint==0?(u.dark?1.4f:2.0f):(u.dark?1.8f:2.6f));
        GlassLight.attachSheen(u,v,tint,radiusDp);
    }
    static void installGhost(Ui u,View v,float radiusDp,Runnable click){
        installGhost(u,v,radiusDp,0f,0f,click);
    }
    static void installGhost(Ui u,View v,float radiusDp,float insetXDp,float insetYDp,Runnable click){
        if(!u.glass){
            if(click!=null)u.press(v,click);
            return;
        }
        v.setBackground(new Liquid(u,u.surface,GHOST,0,radiusDp,insetXDp,insetYDp));
        if(click!=null)GlassPress.swell(v,click);
    }
    static void setGhost(Ui u,View v,float radiusDp,float insetXDp,float insetYDp){
        if(!u.glass){
            v.setBackground(null);
            return;
        }
        if(v.getBackground() instanceof Liquid){
            ((Liquid)v.getBackground()).updateGhost(u,radiusDp,insetXDp,insetYDp);
            GlassLight.detachSheen(v);
        }
    }
    static void setAccent(Ui u,View v,int accent,float radiusDp){
        setAccent(u,v,accent,radiusDp,0f,0f);
    }
    static void setAccent(Ui u,View v,int accent,float radiusDp,float insetXDp,float insetYDp){
        if(!u.glass){
            v.setBackground(u.well(radiusDp,accent));
            return;
        }
        if(v.getBackground() instanceof Liquid){
            ((Liquid)v.getBackground()).updateAccent(u,accent,radiusDp,insetXDp,insetYDp);
            GlassLight.updateSheen(u,v,accent,radiusDp);
        }
    }
    float cornerRadiusPx(int width,int height){
        return button!=null?button.outlineRadius(width,height):Math.min(width,height)*.5f;
    }
    void updateAccent(Ui u,int accent,float radiusDp,float insetXDp,float insetYDp){
        if(button==null)return;
        button.setAccent(u,accent,radiusDp,insetXDp,insetYDp);
        invalidateSelf();
    }
    void updateGhost(Ui u,float radiusDp,float insetXDp,float insetYDp){
        if(button==null)return;
        button.setGhost(u,radiusDp,insetXDp,insetYDp);
        invalidateSelf();
    }
    @Override public void getOutline(Outline out){
        Rect b=getBounds();
        float r=button!=null?button.outlineRadius(b):b.height()*.5f;
        out.setRoundRect(b,r);
        out.setAlpha(button!=null&&button.isGhost()?0f:.44f);
    }
    @Override public void setAlpha(int a){if(opacity!=a){opacity=a;invalidateSelf();}}
    @Override public int getAlpha(){return opacity;}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public void setColorFilter(ColorFilter f){if(body!=null)body.setColorFilter(f);invalidateSelf();}
    @Override public void setHotspot(float x,float y){lightX=x;lightY=y;if(getLevel()>0)invalidateSelf();}
    void motion(float dx,float dy,float sweep,boolean right,float pressure,ButtonLens.Light lighting){
        if(button!=null)button.light=lighting;
        if(force==pressure&&dx==pullX&&dy==pullY&&release==sweep&&forward==right)return;
        force=pressure;pullX=dx;pullY=dy;release=sweep;forward=right;
        invalidateSelf();
    }
    @Override protected boolean onLevelChange(int level){invalidateSelf();return true;}
    private void capsule(Canvas c,Paint p,float inset){
        Rect b=getBounds();float r=b.height()*.5f-inset;
        c.drawRoundRect(b.left+inset,b.top+inset,b.right-inset,b.bottom-inset,r,r,p);
    }

    // Project each spot onto the rounded edge and align its long axis with
    // the tangent. A narrow halo falls inward without crossing the label.
    private void glint(Canvas c,float x,boolean lower,float reach,float amount){
        Rect b=getBounds();
        float r=Math.min(b.width(),b.height())*.5f;
        x=Math.max(b.left+.11f*r,Math.min(b.right-.11f*r,x));
        float dx=x-Math.max(b.left+r,Math.min(b.right-r,x));
        float dy=(float)Math.sqrt(Math.max(0,r*r-dx*dx));
        float y=b.exactCenterY()+(lower?dy:-dy);
        float angle=(float)Math.toDegrees(Math.atan2(lower?-dx:dx,dy));
        int alpha=Math.round(opacity*amount);
        light.setScale(reach*1.14f,r*.53f);
        light.postRotate(angle);
        light.postTranslate(x,y);
        glow.getShader().setLocalMatrix(light);
        glow.setAlpha(alpha);
        capsule(c,glow,0);

        light.setScale(reach,r*.62f);
        light.postRotate(angle);
        light.postTranslate(x,y);
        edge.getShader().setLocalMatrix(light);
        edge.setStrokeWidth(Math.max(1,density*(paper?.68f+.81f*amount:.48f+.57f*amount)));
        edge.setAlpha(alpha);
        capsule(c,edge,edge.getStrokeWidth()*.5f);
    }

    @Override public void draw(Canvas c){
        Rect b=getBounds();
        if(b.isEmpty()||opacity==0)return;
        float p=getLevel()*.0001f;
        if(button!=null){
            button.draw(c,b,opacity,lightX,lightY,p,force,pullX,pullY,release,forward);
            return;
        }
        body.setAlpha(opacity);
        capsule(c,body,0);
        if(p<=.002f)return;
        float x=Float.isNaN(lightX)?b.exactCenterX():lightX;
        float w=b.width(),h=b.height();
        float lower=smooth((lightY-b.top-h*.45f)/(.35f*h));
        float reach=Math.min(w*.32f,h*1.48f)*(.62f+.38f*p);
        // A shorter reflection travels along the opposite corner. Cross-fade
        // the two as the contact moves down instead of changing edges abruptly.
        float echo=b.right-h*.26f;
        glint(c,x+(b.left+h*.26f-x)*lower,false,reach*(1-.46f*lower),p*(1-.43f*lower));
        glint(c,echo+(x-echo)*lower,true,reach*(.54f+.46f*lower),p*(.57f+.43f*lower));
    }
    static float clamp(float t){return Math.max(0,Math.min(1,t));}
    static float smooth(float t){t=clamp(t);return t*t*(3-2*t);}
}
