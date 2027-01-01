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
import android.graphics.drawable.LayerDrawable;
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
    private final float w, dp, beamPower;
    private final float baseRadius;
    private final boolean capsuleRadius;
    private final Matrix shadeMatrix = new Matrix();
    private float h, radius, left, rx, ry;
    private final ValueAnimator flight = ValueAnimator.ofFloat(0, 1);
    private float scale;
    private int alpha = 255;
    private float intensity;

    static void illuminate(View card, Ui ui, boolean opening) {
        illuminate(card, ui, opening, EdgeBeam.BLUE);
    }

    static void illuminate(View card, Ui ui, boolean opening, int tone) {
        if (card == null || !ui.glass || !ValueAnimator.areAnimatorsEnabled()) return;
        if (card.isAttachedToWindow() && card.getWidth() > 0 && card.getHeight() > 0 && !card.isLayoutRequested()) {
            new FrameLight(card, ui, opening, tone);
            return;
        }
        final boolean[] fired = {false};
        final View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                if (fired[0]) return;
                fired[0] = true;
                v.removeOnLayoutChangeListener(this);
                if (r > l && b > t && v.isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled())
                    new FrameLight(v, ui, opening, tone);
            }
        };
        card.addOnLayoutChangeListener(listener);
        card.post(() -> {
            if (fired[0]) return;
            fired[0] = true;
            card.removeOnLayoutChangeListener(listener);
            if (card.isAttachedToWindow() && card.getWidth() > 0 && card.getHeight() > 0
                    && ValueAnimator.areAnimatorsEnabled()) {
                new FrameLight(card, ui, opening, tone);
            }
        });
    }

    private FrameLight(View card, Ui ui, boolean opening, int tone) {
        host = card;
        this.opening = opening;
        w = card.getWidth();
        dp = ui.density;
        beamPower = tone == EdgeBeam.RED ? .62f : tone == EdgeBeam.GOLD ? .90f : .86f;
        Drawable bg = card.getBackground();
        capsuleRadius = isCapsuleBackground(bg);
        baseRadius = resolveRadius(bg, ui, w, card.getHeight());
        radius = Math.min(baseRadius, Math.min(w, Math.max(1, card.getHeight())) * .5f);
        int arc = tone == EdgeBeam.GREEN ? (ui.dark ? 0xff2ce08a : 0xff14a85e)
                : tone == EdgeBeam.RED ? (ui.dark ? 0xffff6e76 : 0xffd9414a)
                : tone == EdgeBeam.GOLD ? (ui.dark ? 0xffffd852 : 0xfff5aa12)
                : (ui.dark ? 0xff419aff : 0xff095fe7);
        int white = tone == EdgeBeam.GREEN ? (ui.dark ? 0xffc6ffe2 : 0xff7ef2b8)
                : tone == EdgeBeam.RED ? (ui.dark ? 0xffffcfd2 : 0xffffa6ac)
                : tone == EdgeBeam.GOLD ? (ui.dark ? 0xfffffae6 : 0xfffff0b3)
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

    private static boolean isCapsuleBackground(Drawable bg) {
        if (bg instanceof MainActivity.HeaderPillDrawable) return true;
        if (bg instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) bg;
            for (int i = ld.getNumberOfLayers() - 1; i >= 0; i--) {
                if (isCapsuleBackground(ld.getDrawable(i))) return true;
            }
        }
        return false;
    }

    private static float resolveRadius(Drawable bg, Ui ui, float w, float h) {
        if (bg instanceof GradientDrawable) {
            float r = ((GradientDrawable) bg).getCornerRadius();
            if (r > 0f) return r;
        }
        if (bg instanceof Liquid) {
            return ((Liquid) bg).cornerRadiusPx(Math.max(1, Math.round(w)), Math.max(1, Math.round(h)));
        }
        if (bg instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) bg;
            for (int i = ld.getNumberOfLayers() - 1; i >= 0; i--) {
                Drawable layer = ld.getDrawable(i);
                if (layer != null) return resolveRadius(layer, ui, w, h);
            }
        }
        if (bg instanceof MainActivity.HeaderPillDrawable) {
            return Math.min(w, h) * .5f;
        }
        return ui.dp(24);
    }

    private void resize(int height) {
        h = height;
        radius = capsuleRadius ? Math.min(w, h) * .5f : Math.min(baseRadius, Math.min(w, h) * .5f);
        left = rx = ry = radius;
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
        scale = 1f;
        left = rx = ry = radius;
        intensity = WindowWave.ramp(p, 0f, .18f) * (1f - WindowWave.ramp(p, .34f, 1f)) * .92f;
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
        top.setAlpha(Math.round(opacity * .12f));
        bottom.setAlpha(Math.round(opacity * .10f));
        glint.setAlpha(Math.round(opacity * .90f));
        face(c, radius, radius, opacity);
        if (opening) beam.draw(c, w, 0, h, radius, radius, radius, phase, opacity / 255f, 1 - WindowWave.ramp(phase, .16f, .72f), beamPower);
    }

    private void face(Canvas c, float x, float y, float opacity) {
        c.save(); c.clipRect(w * .56f, 0, w, h * .44f);
        c.drawRoundRect(0, 0, w, h, x, y, top); c.restore();
        c.save(); c.clipRect(0, h * .67f, w * .33f, h);
        c.drawRoundRect(0, 0, w, h, x, y, bottom); c.restore();
        sides.setAlpha(Math.round(opacity * .07f));
        inset(c, sides, x, y, 9);
        sides.setAlpha(Math.round(opacity * .14f));
        inset(c, sides, x, y, 4.5f);
        inset(c, glint, x, y, 1.5f);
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

