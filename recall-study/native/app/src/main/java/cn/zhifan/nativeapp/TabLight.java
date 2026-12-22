package cn.zhifan.nativeapp;

import android.graphics.*;

/** A soft reflection where the two pages meet, and its return on the lower
 * glass. Its intensity follows the same velocity as the moving selection. */
final class TabLight {
    private final Paint reflected=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bloom=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix field=new Matrix();
    private final float density;
    private final boolean night;
    TabLight(Ui ui){
        density=ui.density;
        night=ui.dark;
        int blue=night?0xff619dff:0xff248dff;
        int mint=night?0xff8be6ff:0xff66cdff;
        int clear=Ui.alpha(blue,0);
        reflected.setShader(new LinearGradient(-1,0,1,0,new int[]{
                clear,Ui.alpha(blue,24),Ui.alpha(mint,52),
                Ui.alpha(0xfff7fdff,night?52:156),Ui.alpha(blue,38),clear},
                new float[]{0,.28f,.443f,.50f,.64f,1},Shader.TileMode.CLAMP));
        bloom.setShader(new RadialGradient(0,0,1,new int[]{
                Ui.alpha(mint,night?112:142),Ui.alpha(blue,night?55:66),clear},
                new float[]{0,.32f,1},Shader.TileMode.CLAMP));
    }
    void draw(Canvas c,float w,float h,Spring spring){
        float pos=Liquid.clamp((float)spring.x);
        float v=(float)spring.v;
        float gain=Liquid.clamp(Math.abs(v)*.105f);
        if(gain<.002f || w<=0 || h<=0)return;
        // Both page edges travel together. A broad translucent lobe catches
        // their seam while the focus at the bottom moves with the dock lens.
        float seam=w*(1-pos);
        float radius=Math.min(w*.34f,172*density);
        field.setScale(radius*(.78f+.22f*gain),1);
        field.postTranslate(seam,0);
        reflected.getShader().setLocalMatrix(field);
        reflected.setAlpha(Math.round(218*gain));
        c.drawRect(seam-radius,0,seam+radius,h,reflected);
        float cx=w*.5f+(pos-.5f)*Math.min(104*density,.29f*w);
        field.setScale(Math.min(w*.60f,250*density),Math.min(h*.49f,316*density));
        field.postTranslate(cx,h-35*density);
        bloom.getShader().setLocalMatrix(field);
        bloom.setAlpha(Math.round(224*gain));
        c.drawRect(0,0,w,h,bloom);
    }
}
