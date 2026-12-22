package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

/** Dead-flat mirror-clear emerald Liquid Glass pane matching Checkbox.tsx's
 * flat-center bevel optics and the app's GlassFinish buttons: all refraction,
 * bevel shading, and crisp specular highlights live strictly on the thin outer
 * edge while the face stays flat, crystal-clear, and un-frosted. */
final class CompletionMark extends View {
    private static final float R_CAP = 36.5f;

    private final Paint ambientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dropShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flatFace = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickInk = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flatSheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bevelStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint causticArc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF causticRect = new RectF(-(R_CAP - 2.4f), -(R_CAP - 2.4f), R_CAP - 2.4f, R_CAP - 2.4f);

    private final Path tick = new Path();
    private final Path fragment = new Path();
    private final Path spark = new Path();
    private final PathMeasure pen;

    private final boolean night, glass;
    private final float dp;
    private ValueAnimator clock, pressAnim;
    private boolean celebrate, pressed;
    private float t = 1f;
    private float pressBoost;

    CompletionMark(Ui u) {
        super(u.c);
        dp = u.density;
        night = u.dark;
        glass = u.glass;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(true);

        // Clean checkmark proportions matching Checkbox.tsx beneath the flat glass pane.
        tick.moveTo(-14.5f, 1.0f);
        tick.lineTo(-5.6f, 9.9f);
        tick.quadTo(-4.4f, 11.1f, -3.2f, 9.8f);
        tick.lineTo(15.6f, -11.0f);
        pen = new PathMeasure(tick, false);

        spark.moveTo(0f, -1f);
        spark.quadTo(.12f, -.12f, .86f, 0f);
        spark.quadTo(.12f, .12f, 0f, 1f);
        spark.quadTo(-.12f, .12f, -.86f, 0f);
        spark.quadTo(-.12f, -.12f, 0f, -1f);
        spark.close();

        // Restrained emerald card aura + tight floating drop shadow.
        ambientPaint.setShader(new RadialGradient(0f, 2f, 48f,
                new int[]{night ? 0x3624e072 : 0x241ac460, 0x001ac460},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));

        dropShadow.setShader(new RadialGradient(0f, 4f, R_CAP + 4f,
                new int[]{0x52000000, 0x20000000, 0x00000000},
                new float[]{0f, .74f, 1f}, Shader.TileMode.CLAMP));

        // Dead-flat, crystal-clear emerald plane — zero radial curve, zero milky fog.
        if (glass) {
            flatFace.setShader(new LinearGradient(-26f, -34f, 26f, 34f,
                    night ? new int[]{0x4a3ef086, 0x3028d86c, 0x2a20c45e, 0x3e34e67a}
                          : new int[]{0xa274f8a8, 0x8034d86e, 0x7428c860, 0x945ef296},
                    new float[]{0f, .34f, .68f, 1f}, Shader.TileMode.CLAMP));
        } else {
            flatFace.setColor(night ? 0xff22c56e : 0xff18b25f);
        }

        // Pure crisp white checkmark — zero outline or halo.
        tickInk.setStyle(Paint.Style.STROKE);
        tickInk.setStrokeJoin(Paint.Join.ROUND);
        tickInk.setStrokeCap(Paint.Cap.ROUND);
        tickInk.setStrokeWidth(5.0f);
        tickInk.setColor(Color.WHITE);

        // Straight planar diagonal mirror sheen (overhead light band on flat glass).
        flatSheen.setShader(new LinearGradient(-36f, -36f, 36f, 36f,
                night ? new int[]{0x28ffffff, 0x06ffffff, 0x00ffffff, 0x1cffffff, 0x00ffffff, 0x16d8ffea}
                      : new int[]{0x52ffffff, 0x14ffffff, 0x00ffffff, 0x30ffffff, 0x00ffffff, 0x26ffffff},
                new float[]{0f, .24f, .44f, .51f, .59f, 1f}, Shader.TileMode.CLAMP));

        // Thin outer flat-pane optical bevel (matching GlassFinish.java).
        bevelStroke.setStyle(Paint.Style.STROKE);
        bevelStroke.setStrokeWidth(2.6f);
        bevelStroke.setShader(new LinearGradient(-34f, -34f, 34f, 34f,
                night ? new int[]{0x1c082616, 0x62e2fff0, 0x1228c868, 0x4a52f094, 0x18082616, 0x1228c868, 0x62e2fff0, 0x1c082616}
                      : new int[]{0x220c4828, 0xc8ffffff, 0x00ffffff, 0x4c44dc84, 0x220c4828, 0x00ffffff, 0xc8ffffff, 0x220c4828},
                new float[]{0f, .19f, .28f, .44f, .59f, .68f, .78f, 1f}, Shader.TileMode.CLAMP));

        // Razor-thin bottom-edge internal caustic sliver (peaks at 90° = 0.25 clockwise from 3 o'clock).
        causticArc.setStyle(Paint.Style.STROKE);
        causticArc.setStrokeCap(Paint.Cap.ROUND);
        causticArc.setStrokeWidth(1.5f);
        causticArc.setShader(new SweepGradient(0f, 0f,
                new int[]{0x00e6fff2, 0x00e6fff2, 0xb8e6fff2, 0x00e6fff2, 0x00e6fff2},
                new float[]{0f, .15f, .25f, .35f, 1f}));

        // Sharp mirror-cut outer rim (pure white key at 10:30, cool cyan-mint bounce at 1:30, bright mint at 4:30).
        outerRim.setStyle(Paint.Style.STROKE);
        outerRim.setStrokeWidth(1.25f);
        outerRim.setShader(new SweepGradient(0f, 0f,
                new int[]{0x783ce882, 0xdce2fff0, 0x783ce882, 0x4224a85a, 0x909effcb, 0xffffffff, 0x783ce882, 0x9070e8ff, 0x783ce882},
                new float[]{0f, .125f, .26f, .39f, .51f, .625f, .75f, .86f, 1f}));

        fxPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    void play(boolean particles) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        if (clock != null) clock.cancel();
        celebrate = particles;
        clock = ValueAnimator.ofFloat(0f, 1f);
        clock.setInterpolator(new LinearInterpolator());
        clock.setDuration(celebrate ? 1450 : 1050);
        clock.addUpdateListener(a -> {
            t = a.getAnimatedFraction();
            invalidate();
        });
        t = 0f;
        clock.start();
    }

    private void animatePress(boolean down) {
        if (pressed == down) return;
        pressed = down;
        if (!glass || !ValueAnimator.areAnimatorsEnabled()) {
            pressBoost = down ? 1f : 0f;
            invalidate();
            return;
        }
        if (pressAnim != null) pressAnim.cancel();
        pressAnim = ValueAnimator.ofFloat(pressBoost, down ? 1f : 0f);
        pressAnim.setDuration(down ? 160 : 340);
        pressAnim.setInterpolator(down ? new DecelerateInterpolator() : new OvershootInterpolator(1.6f));
        pressAnim.addUpdateListener(a -> {
            pressBoost = (Float) a.getAnimatedValue();
            invalidate();
        });
        pressAnim.start();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            animatePress(true);
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            animatePress(false);
            if (action == MotionEvent.ACTION_UP) performClick();
            return true;
        }
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    @Override protected void onDetachedFromWindow() {
        if (clock != null) clock.cancel();
        if (pressAnim != null) pressAnim.cancel();
        pressed = false;
        pressBoost = 0f;
        t = 1f;
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        c.save();
        c.translate(w * .5f, h * .5f);
        float scale = Math.min(dp, Math.min(w / 155f, h / 132f));
        c.scale(scale, scale);

        // Unhurried, cohesive spring curves shared by the flat glass disc.
        float fillP;
        float capScale;
        if (t >= 1f) {
            fillP = 1f;
            capScale = 1f;
        } else {
            float ft = Liquid.clamp(t / .62f);
            fillP = 1f - (1f + 5.2f * ft) * (float) Math.exp(-5.2f * ft);
            float rise = Liquid.smooth(Liquid.clamp(t / .24f));
            float u = Liquid.clamp((t - .14f) / .86f);
            float bounce = (float) Math.sin(u * Math.PI * 2.0) * (float) Math.exp(-3.6 * u);
            capScale = .80f + .20f * rise + .30f * bounce;
        }
        float lensScale = capScale + .12f * pressBoost;
        float drawn = t >= 1f ? 1f : Liquid.smooth((t - .22f) / .44f);
        float vis = t >= 1f ? 1f : Liquid.clamp(t / .18f);

        // 1. Restrained emerald card aura.
        if (glass) {
            float auraAlpha = Math.min(1f, .86f * fillP + .18f * pressBoost);
            ambientPaint.setAlpha(Math.round(255f * auraAlpha));
            c.drawCircle(0f, 2f, 48f, ambientPaint);
        }

        // 2. Subtle emerald / mint / ice refractive glints during celebration only.
        if (celebrate && t < 1f) scatter(c);

        // 3. Flat mirror-clear emerald glass disc floating cleanly above the card.
        c.save();
        c.scale(lensScale, lensScale);

        if (glass) {
            dropShadow.setAlpha(Math.round(255f * vis));
            c.drawCircle(0f, 4f, R_CAP + 4f, dropShadow);
        }

        if (fillP > .005f) {
            flatFace.setAlpha(Math.round(255f * fillP));
            c.drawCircle(0f, 0f, R_CAP, flatFace);
        }

        // Pure crisp white checkmark sitting flat beneath the planar mirror sheen.
        if (drawn > .01f) {
            fragment.rewind();
            pen.getSegment(0f, pen.getLength() * drawn, fragment, true);
            tickInk.setAlpha(Math.round(255f * Math.min(1f, drawn * 1.4f)));
            c.drawPath(fragment, tickInk);
        }

        if (glass) {
            // Flat diagonal mirror reflection sheen.
            flatSheen.setAlpha(Math.round(255f * Math.min(1f, vis * (1f + .16f * pressBoost))));
            c.drawCircle(0f, 0f, R_CAP, flatSheen);

            // Thin outer flat-pane optical bevel.
            bevelStroke.setAlpha(Math.round(255f * vis));
            c.drawCircle(0f, 0f, R_CAP - 2.1f, bevelStroke);

            // Razor-thin bottom-edge internal caustic sliver.
            causticArc.setAlpha(Math.round(255f * vis));
            c.drawArc(causticRect, 54f, 72f, false, causticArc);

            // Crisp mirror-cut outer rim.
            outerRim.setAlpha(Math.round(255f * Math.min(1f, vis * (1f + .2f * pressBoost))));
            c.drawCircle(0f, 0f, R_CAP - .6f, outerRim);
        }

        c.restore();
        c.restore();
    }

    private void shine(Canvas c, float x, float y, float size, int color) {
        c.save();
        c.translate(x, y);
        c.scale(size, size);
        fxPaint.setStyle(Paint.Style.FILL);
        fxPaint.setColor(color);
        c.drawPath(spark, fxPaint);
        c.restore();
    }

    private void scatter(Canvas c) {
        for (int i = 0; i < 16; i++) {
            float p = Liquid.clamp((t - .38f - (i % 5) * .026f) / .58f);
            if (p <= 0f || p >= 1f) continue;
            double a = i * 2.39996 - .69;
            float out = 1f - (1f - p) * (1f - p) * (1f - p);
            float x = (float) Math.cos(a) * (35f + (20f + (i * 19) % 34) * out);
            float y = (float) Math.sin(a) * (34f + (12f + (i * 7) % 14) * out) + 7f * p * p - 3f;
            float bright = Liquid.smooth(p * 6f) * (1f - Liquid.smooth((p - .28f) / .72f));
            int tint = i % 3 == 0 ? (night ? 0xffdbfff0 : 0xff28cc7a)
                    : i % 2 == 0 ? (night ? 0xff7ef4c8 : 0xff16b868)
                    : (night ? 0xffa8f0ff : 0xff3ab2c8);
            int color = Ui.alpha(tint, Math.round(210f * bright));
            if (i % 4 == 0) {
                shine(c, x, y, (2.6f + (i % 3) * .8f) * bright, color);
            } else {
                fxPaint.setColor(color);
                fxPaint.setStyle(Paint.Style.STROKE);
                fxPaint.setStrokeWidth(1.1f + (i % 2) * .5f);
                float d = (1f - p) * .072f;
                c.drawLine(x * (1f - d), y * (1f - d), x, y, fxPaint);
            }
        }
    }
}
