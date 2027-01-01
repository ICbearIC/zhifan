package cn.zhifan.nativeapp;

import android.graphics.*;

/** Reflections shared by daylight paper, option wells and action lenses.
 * All gradients are built at layout time. The broad middle is left clear. */
final class GlassFinish {
    static final int PAPER=0, WELL=1, BLUE=2, CLEAR=3, CLEAR_NEUTRAL=4;
    private final Paint face=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curve=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint key, bounce, tintGlow;
    private final float density;
    private final int base,kind;
    private final boolean dark;

    GlassFinish(Ui ui,int color,int kind){
        density=ui.density;
        dark=ui.dark;
        base=color;
        this.kind=kind;
        key=(kind==BLUE||kind==CLEAR||kind==CLEAR_NEUTRAL) ? new Paint(Paint.ANTI_ALIAS_FLAG) : null;
        bounce=key==null?null:new Paint(Paint.ANTI_ALIAS_FLAG);
        tintGlow=(kind==CLEAR||kind==CLEAR_NEUTRAL) ? new Paint(Paint.ANTI_ALIAS_FLAG) : null;
        curve.setStyle(Paint.Style.STROKE);
        rim.setStyle(Paint.Style.STROKE);
    }

    void resize(Rect b){
        if(b.isEmpty())return;
        boolean blue=kind==BLUE, well=kind==WELL, clear=kind==CLEAR, clearNeutral=kind==CLEAR_NEUTRAL;
        boolean small=b.height()<72*density;
        float w=b.width(),h=b.height();
        if(clearNeutral){
            int[] tint=dark
                    ?new int[]{0x2effffff,0x16dce4f0,0x0ec8d2e2,0x14d4dce8,0x24e8eef8}
                    :new int[]{0xd0ffffff,0x64f4f6fa,0x44edf0f6,0x56f0f3f8,0xb4f8faff};
            float across=.08f;
            float ax=across/w, ay=(1-across)/h, scale=1/(ax*ax+ay*ay);
            face.setShader(new LinearGradient(b.left,b.top,b.left+ax*scale,b.top+ay*scale,tint,
                    new float[]{0,.18f,.52f,.84f,1},Shader.TileMode.CLAMP));
            if(key!=null){
                if(dark){
                    pool(key,b.left+.16f*w,b.top+.04f*h,.38f*w,.36f*h,-8,0x2cffffff);
                    pool(bounce,b.right-.18f*w,b.bottom-.04f*h,.40f*w,.36f*h,-6,0x26b8c8dc);
                }else{
                    pool(key,b.left+.16f*w,b.top+.04f*h,.36f*w,.34f*h,-8,0x84ffffff);
                    pool(bounce,b.right-.18f*w,b.bottom-.04f*h,.38f*w,.34f*h,-6,0x3ea8b8cc);
                }
            }
            if(tintGlow!=null){
                pool(tintGlow,b.exactCenterX(),b.exactCenterY(),dark?.42f*w:.40f*w,dark?.68f*h:.66f*h,0,dark?0x18e0e8f4:0x1264748b);
            }
            ax=.59f/w;ay=.41f/h;scale=1/(ax*ax+ay*ay);
            float x=b.left+ax*scale, y=b.top+ay*scale;
            if(dark){
                rim.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0xb8ffffff,0xa0e8eef8,0x70b8c4d8,0x4c8c9ab0,0x447e8ca2,0x4c8c9ab0,0x70b8c4d8,0xa0e8eef8,0xb4ffffff},
                        new float[]{0,.13f,.24f,.33f,.48f,.62f,.74f,.88f,1},Shader.TileMode.CLAMP));
                curve.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0x14141820,0x40e8f0fa,0x1298a8bc,0x34c0cce0,0x14141820,0x1298a8bc,0x40e8f0fa,0x14141820},
                        new float[]{0,.19f,.28f,.44f,.59f,.68f,.78f,1},Shader.TileMode.CLAMP));
                rim.setStrokeWidth(Math.max(1,density*1.0f));
                curve.setStrokeWidth(Math.max(1,density*2.4f));
            }else{
                rim.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0xffffffff,0xfaffffff,0x968098b4,0x745c7490,0x68526a86,0x968098b4,0x745c7490,0xfaffffff,0xffffffff},
                        new float[]{0,.13f,.24f,.33f,.48f,.62f,.74f,.88f,1},Shader.TileMode.CLAMP));
                curve.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0x2c425a76,0xd8ffffff,0x00ffffff,0x48768ea8,0x2c425a76,0x00ffffff,0xd8ffffff,0x2c425a76},
                        new float[]{0,.19f,.28f,.44f,.59f,.68f,.78f,1},Shader.TileMode.CLAMP));
                rim.setStrokeWidth(Math.max(1,density*1.05f));
                curve.setStrokeWidth(Math.max(1,density*2.4f));
            }
            return;
        }
        if(clear){
            int[] tint=dark
                    ?new int[]{0x36c8e4ff,0x1a78b8ff,0x124088e8,0x1866b0ff,0x2ca8d6ff}
                    :new int[]{0xd4f6fbff,0x6cebf4ff,0x48e0edff,0x5ae6f2ff,0xb8f2f9ff};
            float across=.08f;
            float ax=across/w, ay=(1-across)/h, scale=1/(ax*ax+ay*ay);
            face.setShader(new LinearGradient(b.left,b.top,b.left+ax*scale,b.top+ay*scale,tint,
                    new float[]{0,.18f,.52f,.84f,1},Shader.TileMode.CLAMP));
            if(key!=null){
                if(dark){
                    pool(key,b.left+.16f*w,b.top+.04f*h,.38f*w,.36f*h,-8,0x3688ceff);
                    pool(bounce,b.right-.18f*w,b.bottom-.04f*h,.40f*w,.36f*h,-6,0x424ca6ff);
                }else{
                    pool(key,b.left+.16f*w,b.top+.04f*h,.36f*w,.34f*h,-8,0x88ffffff);
                    pool(bounce,b.right-.18f*w,b.bottom-.04f*h,.38f*w,.34f*h,-6,0x584ca2ff);
                }
            }
            if(tintGlow!=null){
                pool(tintGlow,b.exactCenterX(),b.exactCenterY(),dark?.42f*w:.40f*w,dark?.68f*h:.66f*h,0,dark?0x2a4da4ff:0x1e0a74ff);
            }
            ax=.59f/w;ay=.41f/h;scale=1/(ax*ax+ay*ay);
            float x=b.left+ax*scale, y=b.top+ay*scale;
            if(dark){
                rim.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0xc8e8f8ff,0xb6dcf8ff,0x8e62bcff,0x644a9ae8,0x58529ce8,0x644a9ae8,0x8e62bcff,0xb0e2f8ff,0xc2e8f8ff},
                        new float[]{0,.13f,.24f,.33f,.48f,.62f,.74f,.88f,1},Shader.TileMode.CLAMP));
                curve.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0x18142640,0x4ca8dcff,0x164288d8,0x3e5cb4ff,0x18142640,0x164288d8,0x4ca8dcff,0x18142640},
                        new float[]{0,.19f,.28f,.44f,.59f,.68f,.78f,1},Shader.TileMode.CLAMP));
                rim.setStrokeWidth(Math.max(1,density*1.0f));
                curve.setStrokeWidth(Math.max(1,density*2.5f));
            }else{
                rim.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0xffffffff,0xfaffffff,0xac58a4f0,0x8c2a74cc,0x7c3876c4,0xac58a4f0,0x8c2a74cc,0xfaffffff,0xffffffff},
                        new float[]{0,.13f,.24f,.33f,.48f,.62f,.74f,.88f,1},Shader.TileMode.CLAMP));
                curve.setShader(new LinearGradient(b.left,b.top,x,y,
                        new int[]{0x341c5ec0,0xdcffffff,0x00ffffff,0x52348cf8,0x341c5ec0,0x00ffffff,0xdcffffff,0x341c5ec0},
                        new float[]{0,.19f,.28f,.44f,.59f,.68f,.78f,1},Shader.TileMode.CLAMP));
                rim.setStrokeWidth(Math.max(1,density*1.05f));
                curve.setStrokeWidth(Math.max(1,density*2.4f));
            }
            return;
        }
        int[] tint;
        if(blue){
            tint=new int[]{0xff2883f9,0xff086ef0,base,0xff0055c9,0xff187be8};
        }else if(well){
            tint=new int[]{0xcaf6ffff,0x82def3ff,0x6cd2eeff,0x76d9f2ff,0xa8eefaff};
        }else{
            tint=new int[]{0xe6ffffff,Ui.alpha(base,186),Ui.alpha(base,140),Ui.alpha(base,128),Ui.alpha(base,184)};
        }
        // Project both endpoints to opposite corners regardless of aspect ratio.
        // Otherwise the last stop clips diagonally across a very wide choice.
        float across=blue?.05f:well?.18f:.31f;
        float ax=across/w, ay=(1-across)/h, scale=1/(ax*ax+ay*ay);
        face.setShader(new LinearGradient(b.left,b.top,b.left+ax*scale,b.top+ay*scale,tint,
                new float[]{0,.16f,.53f,.87f,1},Shader.TileMode.CLAMP));
        if(key!=null){
            // Local, oblique caustics. Their tails only reach the label at
            // grazing angles, leaving the centre of the lens saturated.
            pool(key,b.left+.14f*w,b.top+.02f*h,.34f*w,.29f*h,-9,0x80daffff);
            pool(bounce,b.right-.17f*w,b.bottom-.035f*h,.36f*w,.31f*h,-7,0x9123daff);
        }

        // Subtle, sheer diagonal specular edge on daylight paper/well:
        // no thick chalky white double-ring — just a crisp 0.85dp icy hairline + soft cool-blue anchor.
        ax=.59f/w;ay=.41f/h;scale=1/(ax*ax+ay*ay);
        float x=b.left+ax*scale, y=b.top+ay*scale;
        if(blue){
            int white=0xe5ffffff, low=0x9220478e, cool=0x948cd9ff, soft=0x678de1ff;
            rim.setShader(new LinearGradient(b.left,b.top,x,y,
                    new int[]{white,white,soft,cool,low,soft,cool,white,white},
                    new float[]{0,.125f,.23f,.31f,.44f,.58f,.71f,.88f,1},Shader.TileMode.CLAMP));
            rim.setStrokeWidth(Math.max(1,density*1f));
            curve.setShader(new LinearGradient(b.left,b.top,x,y,
                    new int[]{0x4202358b,0x6e61e5ff,0x00ffffff,0x6e61e5ff,0x4202358b,0x00ffffff,0x6e61e5ff,0x4202358b},
                    new float[]{0,.19f,.27f,.42f,.59f,.67f,.76f,1},Shader.TileMode.CLAMP));
            curve.setStrokeWidth(Math.max(1,density*3f));
        }else{
            int rimPeak=well?0xa4ffffff:0xb8ffffff;
            int rimSoft=well?0x6cd8edff:0x82e6f3ff;
            int rimCool=well?0x3e6898cc:0x466c9ad0;
            int rimLow=well?0x2c5682b2:0x325884b4;
            rim.setShader(new LinearGradient(b.left,b.top,x,y,
                    new int[]{rimPeak,rimSoft,rimCool,rimLow,rimCool,rimSoft,rimPeak},
                    new float[]{0,.14f,.30f,.50f,.70f,.86f,1},Shader.TileMode.CLAMP));
            rim.setStrokeWidth(Math.max(1,density*(well?.80f:.85f)));
            int innerMist=well?0x28ffffff:0x3cffffff;
            int innerCool=well?0x104a78a8:0x0e4672a0;
            curve.setShader(new LinearGradient(b.left,b.top,x,y,
                    new int[]{innerCool,innerMist,0x00ffffff,innerMist,innerCool,0x00ffffff,innerMist,innerCool},
                    new float[]{0,.18f,.30f,.46f,.60f,.72f,.84f,1},Shader.TileMode.CLAMP));
            curve.setStrokeWidth(Math.max(1,density*(small?1.05f:1.15f)));
        }
    }

    private static void pool(Paint p,float x,float y,float rx,float ry,float angle,int color){
        RadialGradient glow=new RadialGradient(0,0,1,color,color&0x00ffffff,Shader.TileMode.CLAMP);
        Matrix m=new Matrix();
        m.setScale(rx,ry);
        m.postRotate(angle);
        m.postTranslate(x,y);
        glow.setLocalMatrix(m);
        p.setShader(glow);
    }
    private static void fill(Canvas c,Rect b,float r,Paint p,int alpha){
        p.setAlpha(alpha);
        c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,p);
    }
    void draw(Canvas c,Rect bounds,float radius,int alpha){
        fill(c,bounds,radius,face,alpha);
        if(tintGlow!=null)fill(c,bounds,radius,tintGlow,alpha);
        if(key!=null){
            fill(c,bounds,radius,key,alpha);
            fill(c,bounds,radius,bounce,alpha);
        }
        edge(c,bounds,radius,curve,alpha);
        edge(c,bounds,radius,rim,alpha);
    }
    private static void edge(Canvas c,Rect b,float radius,Paint p,int alpha){
        float d=p.getStrokeWidth()*.5f, r=Math.max(0,radius-d);
        p.setAlpha(alpha);
        c.drawRoundRect(b.left+d,b.top+d,b.right-d,b.bottom-d,r,r,p);
    }
}
