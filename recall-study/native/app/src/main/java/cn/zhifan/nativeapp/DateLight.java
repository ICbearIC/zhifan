package cn.zhifan.nativeapp;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.View;
import android.widget.LinearLayout;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/** Soft reciprocal illumination for the date picker and the history calendar.
 * Sample a Gaussian in local coordinates so the grid needs no offscreen blur
 * and so only the light, never the text or the underlying glass, diffuses. */
final class DateLight {
    static final int BLUE = 1, GREEN = 2, ICE = 3;
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Matrix transform = new Matrix();
    private final RadialGradient[] colors;
    private final int[] sources;
    private final int first;
    private final boolean dark;
    private final int inset;
    private final Paint feather = new Paint(Paint.DITHER_FLAG);

    // Allocate real pixels inside the grid's display list. The matching negative
    // margins borrow the existing empty space, preserving cell and hit positions.
    void attach(LinearLayout parent, View grid) {
        parent.setClipToPadding(false);
        parent.setClipChildren(false);
        grid.setPadding(inset,inset,inset,inset);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(-inset,-inset,-inset,-inset);
        parent.addView(grid,lp);
    }

    DateLight(Ui u, int days, int firstOffset) {
        dark = u.dark;
        inset = u.dp(12);
        feather.setShader(new LinearGradient(0,0,inset,0,
                new int[]{0x00ffffff,0x24ffffff,0x80ffffff,0xdbffffff,0xffffffff},
                null,Shader.TileMode.CLAMP));
        feather.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        sources = new int[days + 1];
        first = firstOffset;
        colors = new RadialGradient[]{
                null,
                gaussian(dark ? 0xff5eb5ff : 0xff1477ef),
                gaussian(dark ? 0xff50efa2 : 0xff07c87a),
                gaussian(dark ? 0xffbfdfff : 0xff6baefa)
        };
    }

    private static RadialGradient gaussian(int color) {
        int[] stops = new int[25];
        // Last stop is 3.5 standard deviations out. Force the tail transparent.
        for (int i=0; i<stops.length; i++) {
            double r = 3.5 * i / (stops.length - 1);
            stops[i] = Ui.alpha(color, (int)Math.round(255*Math.exp(-.5*r*r)));
        }
        stops[stops.length-1] = Ui.alpha(color, 0);
        return new RadialGradient(0,0,1,stops,null,Shader.TileMode.CLAMP);
    }

    void source(int day, int hue) { sources[day] = hue; }

    private void pool(Canvas c, RectF lens, int hue, float x, float y, float sx, float sy, float alpha) {
        transform.setScale(3.5f*sx, 3.5f*sy);
        transform.postTranslate(x,y);
        RadialGradient tint = colors[hue];
        tint.setLocalMatrix(transform);
        light.setShader(tint);
        light.setAlpha(Math.min(255,Math.round(alpha)));
        if (lens == null) {
            c.drawRect(x-3.5f*sx, y-3.5f*sy, x+3.5f*sx, y+3.5f*sy, light);
        } else {
            float radius = lens.height()*.5f;
            c.drawRoundRect(lens,radius,radius,light);
        }
    }

    // Every lens contributes to one continuous background before the glass is drawn.
    void diffuse(Canvas c, float w, float h, float gapX, float gapY, int selected, float pulse) {
        float width = 7*w + 6*gapX;
        int rows = (first + sources.length-2)/7 + 1;
        float height = rows*h + (rows-1)*gapY;
        int layer = -1;
        for (int day=1; day<sources.length; day++) {
            int color = sources[day];
            if (color==0) continue;
            if (layer<0) layer=c.saveLayer(-inset,-inset,width+inset,height+inset,null);
            int idx = first + day - 1;
            float x = idx%7 * (w+gapX) + w*.5f;
            float y = idx/7 * (h+gapY) + h*.5f;
            float energy = day==selected ? pulse : 0;
            float radius = .365f + .055f*energy;
            float alpha = (dark ? 52 : 42) + (day==selected ? 15 : 0) + energy*28;
            pool(c,null,color,x,y,radius*w,radius*h,color==ICE ? alpha*.53f : alpha);
        }
        if(layer<0)return;
        // Taper only the outer light, never the card background or labels.
        // Each strip starts at the outer canvas boundary and fades inwards.
        fade(c,-inset,-inset,0,height+2*inset);
        fade(c,width+inset,height+inset,180,height+2*inset);
        fade(c,width+inset,-inset,90,width+2*inset);
        fade(c,-inset,height+inset,-90,width+2*inset);
        c.restoreToCount(layer);
    }

    private void fade(Canvas c,float x,float y,float angle,float length) {
        int save=c.save();
        c.translate(x,y);
        c.rotate(angle);
        c.drawRect(0,0,inset,length,feather);
        c.restoreToCount(save);
    }

    // At a facing edge the neighbouring colour becomes a soft, anisotropic
    // reflection. Opposite sides borrow each other's hue, even across a week.
    void reflect(Canvas c, RectF lens, int day, int selected, float pulse) {
        int col = (first+day-1)%7;
        if (col>0) returnLight(c,lens,day,day-1,-1,0,selected,pulse);
        if (col<6) returnLight(c,lens,day,day+1, 1,0,selected,pulse);
        returnLight(c,lens,day,day-7,0,-1,selected,pulse);
        returnLight(c,lens,day,day+7,0, 1,selected,pulse);
    }

    private void returnLight(Canvas c, RectF lens, int day, int other, int dx, int dy,
                             int selected, float pulse) {
        if (other<1 || other>=sources.length || sources[other]==0) return;
        int hue = sources[other];
        float w=lens.width(), h=lens.height();
        float x=lens.centerX()+dx*w*.495f, y=lens.centerY()+dy*h*.495f;
        // Preserve the local status hue, especially on completed (green) dates.
        float gain = hue==ICE ? .28f : hue==sources[day] ? .37f : .44f;
        if (sources[day]==GREEN && hue!=GREEN) gain *= .85f;
        if (day==selected || other==selected) gain *= 1f+.16f*pulse;
        pool(c,lens,hue,x,y,w*(dx==0 ? .31f : .155f),h*(dy==0 ? .31f : .155f),
                (dark ? 88 : 70)*gain);
        pool(c,lens,hue,x,y,w*(dx==0 ? .21f : .054f),h*(dy==0 ? .21f : .054f),
                (dark ? 88 : 74)*gain);
    }
}
