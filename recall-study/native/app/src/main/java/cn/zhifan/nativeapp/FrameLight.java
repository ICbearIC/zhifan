package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/** The short frameLight sweep from panels.js. The overlay has no hit area,
 * and neither the reading surface nor its controls are transformed. */
final class FrameLight extends Drawable implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
    private static final PathInterpolator OUT = new PathInterpolator(0, 0, .58f, 1);
    private final Paint top = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bottom = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final EdgeBeam beam;
    private float phase;
    private final Paint sides = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final View host;
    private final boolean opening;
    private final float w, radius, dp, beamPower;
    private final Matrix shadeMatrix = new Matrix();
    private float h, left, rx, ry;
    private final ValueAnimator flight = ValueAnimator.ofFloat(0, 1);
    private float scale;
    private int alpha = 255;
    private float intensity;

    static void illuminate(View card, Ui ui, boolean opening) {
        illuminate(card, ui, opening, EdgeBeam.BLUE);
    }

    static void illuminate(View card, Ui ui, boolean opening, int tone) {
        if (!ui.glass || !ValueAnimator.areAnimatorsEnabled()) return;
        // The incoming card has just replaced the outgoing face. Wait for its
        // first measurement to account for long answers and the fixed footer.
        card.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                v.removeOnLayoutChangeListener(this);
                if (r > l && b > t && v.isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled())
                    new FrameLight(v, ui, opening, tone);
            }
        });
    }

    private FrameLight(View card, Ui ui, boolean opening, int tone) {
        host = card;
        this.opening = opening;
        w = card.getWidth();
        dp = ui.density;
        beamPower = tone == EdgeBeam.RED ? .62f : .86f;
        radius = card.getBackground() instanceof GradientDrawable
                ? ((GradientDrawable)card.getBackground()).getCornerRadius() : ui.dp(24);
        int arc = tone == EdgeBeam.GREEN ? (ui.dark ? 0xff2ce08a : 0xff14a85e)
                : tone == EdgeBeam.RED ? (ui.dark ? 0xffff6e76 : 0xffd9414a)
                : (ui.dark ? 0xff419aff : 0xff095fe7);
        int white = tone == EdgeBeam.GREEN ? (ui.dark ? 0xffc6ffe2 : 0xff7ef2b8)
                : tone == EdgeBeam.RED ? (ui.dark ? 0xffffcfd2 : 0xffffa6ac)
                : (ui.dark ? 0xffaaddff : 0xff73c6ff);
        top.setShader(new RadialGradient(0, 0, 1, arc, Ui.alpha(arc,0), Shader.TileMode.CLAMP));
        bottom.setShader(new RadialGradient(0, 0, 1, arc, Ui.alpha(arc,0), Shader.TileMode.CLAMP));
        beam = new EdgeBeam(ui).tone(tone);
        glint.setStyle(Paint.Style.STROKE);
        glint.setStrokeWidth(dp * 3);
        glint.setShader(new LinearGradient(0, 0, 0, 10*dp, white, Ui.alpha(white,0), Shader.TileMode.CLAMP));
        sides.setStyle(Paint.Style.STROKE);
        sides.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{arc, Ui.alpha(arc,0), Ui.alpha(arc,0), arc}, new float[]{0,.18f,.82f,1},
                Shader.TileMode.CLAMP));
        resize(card.getHeight());
        card.addOnLayoutChangeListener(this);
        card.addOnAttachStateChangeListener(this);
        card.getOverlay().add(this);
        flight.setDuration(opening ? 330 : 280);
        flight.setInterpolator(OUT);
        flight.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            if (opening) update(f);
            else updateClose(f);
        });
        flight.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { remove(); }
        });
        flight.start();
    }

    private void falloff(Paint paint, float x, float y, float stop) {
        shadeMatrix.setScale(w*stop*1.414214f, h*stop*1.414214f);
        shadeMatrix.postTranslate(x, y);
        paint.getShader().setLocalMatrix(shadeMatrix);
    }

    private void resize(int height) {
        h = height;
        falloff(top, w, 0, .31f);
        falloff(bottom, 0, h, .23f);
        setBounds(0, 0, (int)w, height);
    }

    @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                         int ol, int ot, int or, int ob) {
        if (r - l != w || b <= t) {
            flight.cancel();
        } else if (b - t != h) {
            // Keep the bottom corners and leading edge on the resizing paper.
            resize(b - t);
            if (opening) update(phase);
            else updateClose(phase);
        }
    }

    private void update(float p) {
        phase = p;
        if (p < .17f) {
            float t = p/.17f;
            scale = .64f + .27f*t;
            intensity = .69f*t;
            left = 18*dp;
            rx = Math.min(w*.5f,w*(.55f-.34f*t));
            ry = h*(.50f-.14f*t);
        } else if (p < .44f) {
            float t = (p-.17f)/.27f;
            scale = .91f + .09f*t;
            intensity = .69f + .22f*t;
            left = 18*dp + (radius - 18*dp)*t;
            rx = .21f*w*(1-t) + radius*t;
            ry = .36f*h*(1-t) + radius*t;
        } else {
            scale = 1;
            intensity = .91f*(1-p)/.56f;
            left = rx = ry = radius;
        }
        invalidateSelf();
    }

    private void updateClose(float p) {
        phase = p;
        scale = 1f;
        left = rx = ry = radius;
        intensity = .58f * WindowWave.ramp(p, 0f, .24f) * (1f - WindowWave.ramp(p, .28f, 1f));
        invalidateSelf();
    }

    @Override public void draw(Canvas c) {
        if (intensity <= 0) return;
        float opacity = alpha * intensity;
        c.save();
        c.scale(scale,1); // transform-origin: left center
        top.setAlpha(Math.round(opacity*.12f));
        bottom.setAlpha(Math.round(opacity*.10f));
        glint.setAlpha(Math.round(opacity*.90f));
        if(scale==1) {
            face(c,radius,radius,opacity);
        } else {
            // Only the advancing edge is elliptical. Two hardware round rects
            // with non-overlapping scissor boxes avoid rasterizing a card-sized
            // asymmetric path and its stencil on each frame.
            float split=w-rx;
            c.save();c.clipRect(0,0,split,h);
            face(c,left,left,opacity);c.restore();
            c.save();c.clipRect(split,0,w,h);
            face(c,rx,ry,opacity);c.restore();
        }
        if (opening) beam.draw(c,w,0,h,left,rx,ry,phase,opacity/255f,1-WindowWave.ramp(phase,.16f,.64f),beamPower);
        c.restore();
    }

    private void face(Canvas c, float x, float y, float opacity) {
        if(scale==1) {
            c.drawRect(w*.56f,0,w,h*.44f,top);
            c.drawRect(0,h*.67f,w*.33f,h,bottom);
        } else {
            c.save();c.clipRect(w*.56f,0,w,h*.44f);
            c.drawRoundRect(0,0,w,h,x,y,top);c.restore();
            c.save();c.clipRect(0,h*.67f,w*.33f,h);
            c.drawRoundRect(0,0,w,h,x,y,bottom);c.restore();
        }
        sides.setAlpha(Math.round(opacity*.07f));
        inset(c,sides,x,y,9);
        sides.setAlpha(Math.round(opacity*.14f));
        inset(c,sides,x,y,4.5f);
        inset(c,glint,x,y,1.5f);
    }

    private void inset(Canvas c, Paint paint, float x, float y, float width) {
        float d=width*dp*.5f;
        paint.setStrokeWidth(d*2);
        c.drawRoundRect(d,d,w-d,h-d,Math.max(0,x-d),Math.max(0,y-d),paint);
    }

    private void remove() {
        host.removeOnLayoutChangeListener(this);
        host.removeOnAttachStateChangeListener(this);
        host.getOverlay().remove(this);
    }

    @Override public void onViewDetachedFromWindow(View v) { flight.cancel(); }
    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
    @Override public int getAlpha() { return alpha; }
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

