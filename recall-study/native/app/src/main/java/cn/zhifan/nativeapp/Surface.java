package cn.zhifan.nativeapp;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;

/** Shared lighting for sheets, small controls and the rim of the study paper.
 * The middle stays almost flat so a full page of type remains easy to read. */
final class Surface extends GradientDrawable {
    private final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inside=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Ui ui;
    private final float corner;
    private final GlassFinish finish;
    private final int accent;

    Surface(Ui u,int base,float radius) {
        this(u,base,radius,0);
    }
    Surface(Ui u,int base,float radius,int accent) {
        ui=u;corner=radius;this.accent=accent;
        setCornerRadius(corner);
        finish=accent==0&&!u.dark?new GlassFinish(u,base,base==u.bg?GlassFinish.WELL:GlassFinish.PAPER):null;
        if(finish!=null){setColor(Color.TRANSPARENT);return;}
        setOrientation(Orientation.TL_BR);
        if(accent!=0){
            int fill=u.mix(base,accent,u.dark?.18f:.11f);
            int light=u.mix(fill,Color.WHITE,u.dark?.045f:.18f);
            int shade=u.mix(fill,accent,u.dark?.08f:.06f);
            setColors(new int[]{Ui.alpha(light,u.dark?248:242),Ui.alpha(fill,u.dark?242:232),Ui.alpha(shade,u.dark?244:238)});
        }else{
            int light=u.mix(base,Color.WHITE,.048f);
            int shade=u.mix(base,0xff65728a,.025f);
            setColors(new int[]{Ui.alpha(light,252),Ui.alpha(base,246),Ui.alpha(shade,246)});
        }
        rim.setStyle(Paint.Style.STROKE);
        inside.setStyle(Paint.Style.STROKE);
    }
    @Override protected void onBoundsChange(Rect box) {
        super.onBoundsChange(box);
        if(box.isEmpty()||ui==null)return;
        if(finish!=null){finish.resize(box);return;}
        int w=box.width(),h=box.height();
        boolean small=h<ui.dp(70);
        float lens=small?1:.82f;
        rim.setStrokeWidth(Math.max(1,ui.density*(small?.92f:.85f)));
        inside.setStrokeWidth(ui.density*(small?2.2f:3.2f));
        if(accent!=0){
            int bright=Ui.alpha(ui.mix(accent,Color.WHITE,ui.dark?.48f:.35f),ui.dark?176:148);
            int mid=Ui.alpha(accent,ui.dark?118:104);
            int soft=Ui.alpha(accent,ui.dark?96:86);
            rim.setShader(new LinearGradient(0,0,w,h,new int[]{bright,mid,soft,bright},
                new float[]{0,.36f,.68f,1},Shader.TileMode.CLAMP));
            inside.setShader(new LinearGradient(0,0,w*.65f,h,new int[]{
                Ui.alpha(Color.WHITE,26),Ui.alpha(accent,10),Ui.alpha(accent,12),
                Ui.alpha(accent,14),Ui.alpha(Color.WHITE,20)},
                new float[]{0,.24f,.60f,.82f,1},Shader.TileMode.CLAMP));
            return;
        }
        int pale=Ui.alpha(Color.WHITE,Math.round(92*lens));
        int mid=Ui.alpha(0xffc6dcf8,Math.round(52*lens));
        int cool=Ui.alpha(0xffb8d4f4,Math.round(44*lens));
        rim.setShader(new LinearGradient(0,0,w,h,new int[]{pale,mid,cool,pale},
            new float[]{0,.36f,.67f,1},Shader.TileMode.CLAMP));
        inside.setShader(new LinearGradient(0,0,w*.62f,h,new int[]{
            Ui.alpha(Color.WHITE,22),Ui.alpha(0xff9bb4d4,8),Ui.alpha(0xff8cacd0,10),
            Ui.alpha(0xff87a4c8,12),Ui.alpha(Color.WHITE,18)},
            new float[]{0,.21f,.64f,.83f,1},Shader.TileMode.CLAMP));
    }
    @Override public void draw(Canvas c){
        if(finish!=null){
            finish.draw(c,getBounds(),corner,getAlpha());
            super.draw(c); // optional semantic stroke, e.g. today's calendar cell
            return;
        }
        super.draw(c);
        stroke(c,inside);stroke(c,rim);
    }
    private void stroke(Canvas c,Paint p){
        Rect b=getBounds();float inset=p.getStrokeWidth()*.5f;
        p.setAlpha(getAlpha());
        float r=Math.max(0,corner-inset);
        c.drawRoundRect(b.left+inset,b.top+inset,b.right-inset,b.bottom-inset,r,r,p);
    }
    @Override public void getOutline(Outline out){out.setRoundRect(getBounds(),corner);out.setAlpha(.73f);}
}
