package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

/** Snappy two-layer emerald crystal Liquid Glass completion badge.
 * An outer clear crystal shell wraps a translucent emerald jewel core with
 * curved dome speculars, internal bottom caustic bloom, emerald cast glow,
 * a brisk diagonal glint sweep, and live GlassLight rim tracking. */
final class CompletionMark extends View {
    private static final float R_CAP = 36.5f;
    private static final float R_CORE = 33.4f;
    private static final PathInterpolator SPRING_BACK = new PathInterpolator(.18f, .88f, .32f, 1.15f);
    private static final DecelerateInterpolator PRESS_DOWN = new DecelerateInterpolator(1.6f);

    private final Ui ui;
    private final boolean night, glass;
    private final float dp;

    private final Paint contactShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint causticPool = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shellBody = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coreBody = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coreCaustic = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint domeHighlight = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coreRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickInk = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glintBand = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint liveRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final LinearGradient glintGrad;
    private final RadialGradient domeGrad;
    private final RadialGradient liveRimGrad;
    private final Matrix mat = new Matrix();
    private final float[] lightSample = new float[4];
    private final Runnable lightTick = this::invalidate;

    private final Path coreClip = new Path();
    private final Path tick = new Path();
    private final Path fragment = new Path();
    private final Path spark = new Path();
    private final PathMeasure pen;

    private ValueAnimator clock, pressAnim;
    private boolean celebrate, pressed;
    private float durationMs = 560f;
    private float t = 1f;
    private float pressBoost;
    private float touchDx, touchDy;

    CompletionMark(Ui u) {
        super(u.c);
        ui = u;
        dp = u.density;
        night = u.dark;
        glass = u.glass;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(true);

        coreClip.addCircle(0f, 0f, R_CORE, Path.Direction.CW);

        // Clean, optically centered checkmark matching Checkbox proportions.
        tick.moveTo(-13.8f, .8f);
        tick.lineTo(-5.0f, 9.6f);
        tick.quadTo(-3.8f, 10.8f, -2.6f, 9.5f);
        tick.lineTo(14.8f, -10.0f);
        pen = new PathMeasure(tick, false);

        // Sharp 4-point crystal diamond spark.
        spark.moveTo(0f, -1f);
        spark.quadTo(.14f, -.14f, .88f, 0f);
        spark.quadTo(.14f, .14f, 0f, 1f);
        spark.quadTo(-.14f, .14f, -.88f, 0f);
        spark.quadTo(-.14f, -.14f, 0f, -1f);
        spark.close();

        // Tight neutral contact shadow + luminous emerald caustic cast pool beneath disc.
        contactShadow.setShader(new RadialGradient(0f, 3.0f, R_CAP + 2.5f,
                new int[]{night ? 0x42000000 : 0x160a2418, night ? 0x1c000000 : 0x0a0a2418, 0x00000000},
                new float[]{0f, .72f, 1f}, Shader.TileMode.CLAMP));

        causticPool.setShader(new RadialGradient(0f, 6.5f, R_CAP + 8f,
                new int[]{night ? 0x4224f088 : 0x2c14c86c, night ? 0x1e18c86e : 0x1414c86c, 0x0014c86c},
                new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP));

        // Outer clear crystal Fresnel shell wrapping the emerald core.
        shellBody.setShader(new LinearGradient(-R_CAP, -R_CAP, R_CAP, R_CAP,
                night ? new int[]{0x42eafff4, 0x1498ecc4, 0x0a409a70, 0x2e6effbe}
                      : new int[]{0xd8ffffff, 0x62d8f8e8, 0x389ce6c0, 0x8cd0ffea},
                new float[]{0f, .34f, .68f, 1f}, Shader.TileMode.CLAMP));

        // Inner translucent emerald jewel core (zero chalky pastel milk).
        if (glass) {
            coreBody.setShader(new LinearGradient(-24f, -30f, 24f, 30f,
                    night ? new int[]{0xbe34f298, 0xb214b868, 0xaa0b7e46, 0xc222d87e}
                          : new int[]{0xd42ce288, 0xe212ba66, 0xee0a9450, 0xdc1ec874},
                    new float[]{0f, .34f, .70f, 1f}, Shader.TileMode.CLAMP));
        } else {
            coreBody.setColor(night ? 0xff22c56e : 0xff18b25f);
        }

        // Luminous emerald-cyan internal refraction pool (lower-right inside core).
        coreCaustic.setShader(new RadialGradient(8f, 17f, 21f,
                new int[]{night ? 0x7664ffbe : 0x6c88ffcb, night ? 0x2c24dc88 : 0x2834e894, 0x0064ffbe},
                new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP));

        // Curved optical dome highlight (upper-left inside core; unit radius scaled in onDraw).
        domeGrad = new RadialGradient(0f, 0f, 1f,
                new int[]{night ? 0x46eafff4 : 0x62ffffff, night ? 0x1ceafff4 : 0x28ffffff, 0x00ffffff},
                new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
        domeHighlight.setShader(domeGrad);

        // Delicate hairline separating emerald core from clear crystal wall.
        coreRim.setStyle(Paint.Style.STROKE);
        coreRim.setStrokeWidth(.85f);
        coreRim.setShader(new LinearGradient(-R_CORE, -R_CORE, R_CORE, R_CORE,
                night ? new int[]{0xa8f0fff8, 0x3664f0a8, 0x20188c52, 0x809effd0}
                      : new int[]{0xdcffffff, 0x6494f8c6, 0x381ca460, 0xaeccffe6},
                new float[]{0f, .32f, .68f, 1f}, Shader.TileMode.CLAMP));

        // Suspended white checkmark with subtle optical depth shadow beneath it.
        tickShadow.setStyle(Paint.Style.STROKE);
        tickShadow.setStrokeJoin(Paint.Join.ROUND);
        tickShadow.setStrokeCap(Paint.Cap.ROUND);
        tickShadow.setStrokeWidth(5.2f);
        tickShadow.setColor(0x44043d20);

        tickInk.setStyle(Paint.Style.STROKE);
        tickInk.setStrokeJoin(Paint.Join.ROUND);
        tickInk.setStrokeCap(Paint.Cap.ROUND);
        tickInk.setStrokeWidth(4.8f);
        tickInk.setColor(Color.WHITE);

        // Crisp diagonal specular glint sweep (unit width translated in onDraw).
        glintGrad = new LinearGradient(-1f, -1f, 1f, 1f,
                new int[]{0x00ffffff, 0x00ffffff, 0x84f2fff8, 0x28a8ffda, 0x00ffffff},
                new float[]{0f, .32f, .50f, .64f, 1f}, Shader.TileMode.CLAMP);
        glintBand.setShader(glintGrad);

        // Static mirror-cut outer crystal rim (10:30 white key, 4:30 cyan-emerald return).
        outerRim.setStyle(Paint.Style.STROKE);
        outerRim.setStrokeWidth(1.15f);
        outerRim.setShader(new SweepGradient(0f, 0f,
                night ? new int[]{0x583ef098, 0xd4e8fff4, 0x4822a866, 0x2e167c4c, 0x9082ffd0, 0xffffffff, 0x6040e89c, 0x9882f0ff, 0x583ef098}
                      : new int[]{0x6424c876, 0xd6ffffff, 0x5218a862, 0x38127a48, 0xa89effd4, 0xffffffff, 0x7258ea9e, 0xa8a8f4ff, 0x6424c876},
                new float[]{0f, .125f, .25f, .38f, .50f, .625f, .75f, .875f, 1f}));

        // Live GlassLight tracking rim highlight (zero allocations in onDraw).
        liveRim.setStyle(Paint.Style.STROKE);
        liveRim.setStrokeWidth(1.35f);
        int liveHi = night ? 0xeafffff8 : 0xffffffff;
        liveRimGrad = new RadialGradient(0f, 0f, 1f,
                new int[]{liveHi, Ui.alpha(night ? 0x6effc4 : 0xa6ffd6, night ? 110 : 128), liveHi & 0x00ffffff},
                new float[]{0f, .46f, 1f}, Shader.TileMode.CLAMP);
        liveRim.setShader(liveRimGrad);

        ringPaint.setStyle(Paint.Style.STROKE);
        fxPaint.setStyle(Paint.Style.FILL);
    }

    void play(boolean particles) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        if (clock != null) clock.cancel();
        celebrate = particles;
        durationMs = celebrate ? 720f : 560f;
        clock = ValueAnimator.ofFloat(0f, 1f);
        clock.setInterpolator(new LinearInterpolator());
        clock.setDuration((long) durationMs);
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
            if (!down) {
                touchDx = 0f;
                touchDy = 0f;
            }
            invalidate();
            return;
        }
        if (pressAnim != null) pressAnim.cancel();
        pressAnim = ValueAnimator.ofFloat(pressBoost, down ? 1f : 0f);
        pressAnim.setDuration(down ? 110 : 240);
        pressAnim.setInterpolator(down ? PRESS_DOWN : SPRING_BACK);
        pressAnim.addUpdateListener(a -> {
            pressBoost = (Float) a.getAnimatedValue();
            invalidate();
        });
        pressAnim.start();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            float hw = Math.max(1f, getWidth() * .5f);
            float hh = Math.max(1f, getHeight() * .5f);
            touchDx = Math.max(-1f, Math.min(1f, (e.getX() - hw) / hw));
            touchDy = Math.max(-1f, Math.min(1f, (e.getY() - hh) / hh));
            if (action == MotionEvent.ACTION_DOWN) animatePress(true);
            else invalidate();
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

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (glass) ui.light.register(this, lightTick);
    }

    @Override protected void onDetachedFromWindow() {
        ui.light.unregister(this);
        if (clock != null) clock.cancel();
        if (pressAnim != null) pressAnim.cancel();
        pressed = false;
        pressBoost = 0f;
        touchDx = 0f;
        touchDy = 0f;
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

        boolean settled = t >= 1f;
        float ms = settled ? durationMs : t * durationMs;

        // 1. Crisp single-snap arrival (0..320ms, zero multi-bounce jelly wobble).
        float vis = settled ? 1f : Liquid.clamp(ms / 90f);
        float capScale;
        if (settled || ms >= 320f) {
            capScale = 1f;
        } else {
            float s = ms * .001f;
            capScale = 1f - .26f * (float) Math.exp(-13.5 * s) * (float) Math.cos(11.5 * s);
            if (ms > 280f) {
                float blend = (ms - 280f) / 40f;
                capScale = capScale + (1f - capScale) * blend;
            }
        }
        float lensScale = capScale * (1f - .055f * pressBoost);

        // 2. Whip-draw checkmark (85..310ms, fast ease-out-quart) + brief lock pulse (280..440ms).
        float drawn;
        if (settled || ms >= 310f) {
            drawn = 1f;
        } else {
            float u = Liquid.clamp((ms - 85f) / 225f);
            float inv = 1f - u;
            drawn = 1f - inv * inv * inv * inv;
        }
        float lockPulse = 0f;
        if (!settled && ms >= 280f && ms < 440f) {
            float lu = (ms - 280f) / 160f;
            lockPulse = (float) Math.sin(lu * Math.PI);
        }

        // 3. Expanding emerald-ice optical shock-ring (40..360ms, glass only).
        if (glass && !settled && ms >= 40f && ms < 360f) {
            float ru = (ms - 40f) / 320f;
            float inv = 1f - ru;
            float ease = 1f - inv * inv * inv;
            float ringR = R_CAP * (.88f + .56f * ease);
            float ringAlpha = Liquid.smooth(ru * 5f) * (1f - ru) * (1f - ru);
            ringPaint.setStrokeWidth(1.5f - 1.1f * ease);
            ringPaint.setColor(Ui.alpha(night ? 0xa4ffd6 : 0x20d67e,
                    Math.round((night ? 185f : 165f) * ringAlpha)));
            c.drawCircle(0f, 0f, ringR, ringPaint);
        }

        // 4. Refined celebration diamond glints (120..680ms).
        if (celebrate && !settled && ms >= 120f && ms < 680f) scatter(c, ms);

        // 5. Two-layer crystal emerald disc.
        c.save();
        c.scale(lensScale, lensScale);

        if (glass) {
            // Tinted emerald caustic cast shadow + tight contact depth.
            causticPool.setAlpha(clampAlpha(255f * vis * (1f - .2f * pressBoost + .18f * lockPulse)));
            c.drawCircle(0f, 6.5f, R_CAP + 8f, causticPool);

            contactShadow.setAlpha(clampAlpha(255f * vis * (1f - .16f * pressBoost)));
            c.drawCircle(0f, 3.0f, R_CAP + 2.5f, contactShadow);

            // Outer clear crystal shell.
            shellBody.setAlpha(clampAlpha(255f * vis));
            c.drawCircle(0f, 0f, R_CAP, shellBody);
        }

        // Inner translucent emerald jewel core.
        coreBody.setAlpha(clampAlpha(255f * vis));
        c.drawCircle(0f, 0f, R_CORE, coreBody);

        if (glass) {
            int cc = c.save();
            c.clipPath(coreClip);

            // Internal bottom-right caustic refraction pool.
            coreCaustic.setAlpha(clampAlpha(255f * vis * (.92f + .16f * lockPulse)));
            c.drawCircle(0f, 0f, R_CORE, coreCaustic);

            // Curved upper-left optical dome specular (shifts subtly with fingertip).
            float hx = -9f + touchDx * 6.5f * Math.max(0f, pressBoost);
            float hy = -18f + touchDy * 5.0f * Math.max(0f, pressBoost);
            mat.setScale(24f, 14f);
            mat.postRotate(-18f);
            mat.postTranslate(hx, hy);
            domeGrad.setLocalMatrix(mat);
            domeHighlight.setAlpha(clampAlpha(255f * vis * (1f + .18f * lockPulse)));
            c.drawCircle(0f, 0f, R_CORE, domeHighlight);

            // Brisk diagonal crystal glint sweep (170..520ms).
            if (!settled && ms >= 170f && ms < 520f) {
                float gu = (ms - 170f) / 350f;
                float shift = -68f + 136f * Liquid.smooth(gu);
                float gFade = (float) Math.sin(gu * Math.PI);
                mat.setScale(22f, 22f);
                mat.postTranslate(shift, shift);
                glintGrad.setLocalMatrix(mat);
                glintBand.setAlpha(clampAlpha(255f * gFade));
                c.drawCircle(0f, 0f, R_CORE, glintBand);
            }

            c.restoreToCount(cc);

            // Delicate hairline separating emerald core from clear crystal wall.
            coreRim.setAlpha(Math.round(255f * vis));
            c.drawCircle(0f, 0f, R_CORE - .4f, coreRim);
        }

        // Suspended crisp checkmark (subtle emerald depth shadow + pure white stroke).
        if (drawn > .01f) {
            fragment.rewind();
            pen.getSegment(0f, pen.getLength() * drawn, fragment, true);
            int inkAlpha = Math.round(255f * Math.min(1f, drawn * 1.8f));
            if (glass) {
                c.save();
                c.translate(0f, 1.3f);
                tickShadow.setAlpha(Math.round(inkAlpha * .28f));
                c.drawPath(fragment, tickShadow);
                c.restore();
            }
            tickInk.setStrokeWidth(4.8f + .35f * lockPulse);
            tickInk.setAlpha(inkAlpha);
            c.drawPath(fragment, tickInk);
        }

        if (glass) {
            // Static mirror-cut outer crystal rim.
            outerRim.setAlpha(Math.round(255f * vis * Math.min(1f, 1f + .16f * lockPulse)));
            c.drawCircle(0f, 0f, R_CAP - .55f, outerRim);

            // Live GlassLight tracking & breathing rim reflection.
            if (ValueAnimator.areAnimatorsEnabled()) {
                ui.light.sample(this, lightSample);
                float dirX = lightSample[0];
                float dirY = lightSample[1];
                float energy = lightSample[2];
                if (pressBoost > .02f) {
                    dirX = dirX * (1f - pressBoost * .6f) + touchDx * (pressBoost * .6f);
                    dirY = dirY * (1f - pressBoost * .6f) + touchDy * (pressBoost * .6f);
                }
                float len = (float) Math.hypot(dirX, dirY);
                if (len > 1f) {
                    dirX /= len;
                    dirY /= len;
                }
                mat.setScale(28f, 28f);
                mat.postTranslate(dirX * R_CAP * .94f, dirY * R_CAP * .94f);
                liveRimGrad.setLocalMatrix(mat);
                float liveAlpha = vis * (.36f + .64f * energy) * (night ? .92f : .96f);
                liveRim.setAlpha(Math.min(255, Math.round(255f * liveAlpha)));
                c.drawCircle(0f, 0f, R_CAP - .68f, liveRim);
            }
        }

        c.restore();
        c.restore();
    }

    private static int clampAlpha(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    private void scatter(Canvas c, float ms) {
        fxPaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 10; i++) {
            float delay = (i % 4) * 24f;
            float p = Liquid.clamp((ms - 120f - delay) / 480f);
            if (p <= 0f || p >= 1f) continue;
            double a = i * (2.0 * Math.PI / 10.0) - .52 + (i % 2 == 0 ? .12 : -.10);
            float inv = 1f - p;
            float out = 1f - inv * inv * inv;
            float dist = R_CAP * .96f + (18f + (i % 3) * 9f) * out;
            float x = (float) Math.cos(a) * dist;
            float y = (float) Math.sin(a) * dist;
            float bright = Liquid.smooth(p * 6f) * (1f - Liquid.smooth((p - .25f) / .75f));
            int tint = i % 3 == 0 ? (night ? 0xffe8fff6 : 0xff16c872)
                    : i % 2 == 0 ? (night ? 0xff7ef8c6 : 0xff0fa860)
                    : (night ? 0xffa4f4ff : 0xff32c8b4);
            fxPaint.setColor(Ui.alpha(tint, Math.round(225f * bright)));
            float size = (2.8f + (i % 3) * .85f) * (.55f + .45f * bright);
            c.save();
            c.translate(x, y);
            c.rotate(p * 32f * (i % 2 == 0 ? 1f : -1f));
            c.scale(size, size);
            c.drawPath(spark, fxPaint);
            c.restore();
        }
    }
}
