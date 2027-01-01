package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;

import static cn.zhifan.nativeapp.WindowWave.ramp;

/** Frameless living streak flame modeled on ClozeText + ClozeFlame:
 * dynamically swells and contracts in size, renders a multi-layered S-wave
 * drawBitmapMesh fluid fire body with twin licking tongues, glowing ember bed,
 * incandescent core, and 7 rising sparks, and broadcasts its live fluctuating
 * size & sway to GlassLight.LocalEmitter so neighboring Liquid Glass frames
 * dynamically refract its warm firelight. */
final class StreakFlame extends View {
    private static final int N = 30, STRIDE = N + 1;
    private static final float[] LEVEL = {0f, .09f, .19f, .31f, .44f, .57f, .71f, .85f, 1.0f};
    private static final Bitmap WHITE = solid();

    private final Ui ui;
    private final int days;
    private final float d;
    private final int widthPx, heightPx;

    private final Paint meshPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plumeGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coreGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emberBed = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ember = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path fallbackPath = new Path();
    private final float[] point = new float[2 * STRIDE * LEVEL.length];
    private final int[] color = new int[STRIDE * LEVEL.length];
    private final Rect visibleRect = new Rect();
    private final int[] loc = new int[2];

    private final int outerCol, midCol, goldCol, coreCol, emberCol, emberHotCol, emitterCol;

    private final Runnable lightTick = () -> {
        if (isShown() && getWindowVisibility() == VISIBLE && getLocalVisibleRect(visibleRect)) {
            invalidate();
        }
    };

    private final GlassLight.EmitterSampler emitterSampler = this::sampleEmitter;

    private void sampleEmitter(float sec, GlassLight.LocalEmitter out) {
        if (days <= 0 || !ui.glass || !ui.glassGlow || !isShown() || getWindowVisibility() != VISIBLE
                || getWidth() <= 0 || getHeight() <= 0 || !getLocalVisibleRect(visibleRect)) {
            out.active = false;
            out.energy = 0f;
            return;
        }
        getLocationOnScreen(loc);
        float surge01 = flameSurge01(sec);
        float swayFrac = flameSwayFrac(sec);
        float w = getWidth(), h = getHeight();
        out.screenX = loc[0] + w * (.52f + .16f * swayFrac);
        out.screenY = loc[1] + h * (.58f - .10f * surge01);
        // Calibrated candle reach: intense on adjacent pill (~30 dp), warm glint on upper card
        // corner (~100 dp), fading cleanly to untouched cool crystal across the rest of the screen.
        out.radiusPx = d * (96f + 34f * surge01);
        out.energy = (ui.dark ? 0.64f : 0.78f) + (ui.dark ? 0.36f : 0.22f) * surge01;
        out.color = emitterCol;
        out.active = true;
    }

    private static Bitmap solid() {
        Bitmap b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        return b;
    }

    /** Normalized [0..1] live fire surge combining three incommensurate thermal frequencies
     *  so the flame visibly swells, flares, and relaxes organically without mechanical loops. */
    static float flameSurge01(float seconds) {
        float s = 0.50f
                + 0.28f * (float) Math.sin(seconds * 2.15f)
                + 0.15f * (float) Math.sin(seconds * 3.85f + 1.15f)
                + 0.07f * (float) Math.sin(seconds * 6.40f + 2.45f);
        return Liquid.clamp(s);
    }

    private static float flameSwayFrac(float seconds) {
        return 0.62f * (float) Math.sin(seconds * 2.45f)
                + 0.38f * (float) Math.sin(seconds * 4.35f + 0.85f);
    }

    StreakFlame(Ui ui, int days) {
        super(ui.c);
        this.ui = ui;
        this.days = Math.max(0, days);
        this.d = ui.density;
        this.widthPx = ui.dp(26);
        this.heightPx = ui.dp(28);

        outerCol = ui.dark ? 0xffff3e12 : 0xffdc340a;
        midCol = ui.dark ? 0xffff7e1c : 0xffff6e10;
        goldCol = ui.dark ? 0xffffc438 : 0xffffb222;
        coreCol = ui.dark ? 0xfffff8d4 : 0xfffff3ba;
        emberCol = ui.dark ? 0xffff8c2a : 0xffe84e10;
        emberHotCol = ui.dark ? 0xffffec9e : 0xffffbd38;
        emitterCol = ui.dark ? 0xffff8e28 : 0xffff7a18;

        int aura = ui.dark ? 0xffff6c1a : 0xffff6214;
        halo.setShader(new RadialGradient(0f, 0f, 1f,
                new int[]{Ui.alpha(aura, ui.dark ? 220 : 196), Ui.alpha(aura, ui.dark ? 96 : 82), Ui.alpha(aura, 0)},
                new float[]{0f, .48f, 1f}, Shader.TileMode.CLAMP));
        plumeGlow.setShader(new RadialGradient(0f, 0f, 1f,
                new int[]{Ui.alpha(goldCol, 238), Ui.alpha(midCol, 195), Ui.alpha(outerCol, 118), Ui.alpha(outerCol, 0)},
                new float[]{0f, .34f, .68f, 1f}, Shader.TileMode.CLAMP));
        coreGlow.setShader(new RadialGradient(0f, 0f, 1f,
                new int[]{Color.WHITE, Ui.alpha(coreCol, 238), Ui.alpha(goldCol, 128), Ui.alpha(midCol, 0)},
                new float[]{0f, .34f, .68f, 1f}, Shader.TileMode.CLAMP));
        emberBed.setShader(new LinearGradient(-1f, 0f, 1f, 0f,
                new int[]{0x00ff7a18, Ui.alpha(midCol, 175), Ui.alpha(coreCol, 235), Ui.alpha(midCol, 175), 0x00ff7a18},
                new float[]{0f, .24f, .50f, .76f, 1f}, Shader.TileMode.CLAMP));

        glyph.setStrokeCap(Paint.Cap.ROUND);
        glyph.setStrokeJoin(Paint.Join.ROUND);
        glyph.setStrokeWidth(2.0f);
        buildFallbackFlame();
    }

    private void buildFallbackFlame() {
        fallbackPath.reset();
        fallbackPath.moveTo(12.6f, 2.8f);
        fallbackPath.cubicTo(16.5f, 6.2f, 18.8f, 9.8f, 18.8f, 14.0f);
        fallbackPath.cubicTo(18.8f, 18.1f, 15.8f, 21.0f, 12.0f, 21.0f);
        fallbackPath.cubicTo(8.2f, 21.0f, 5.2f, 18.1f, 5.2f, 14.0f);
        fallbackPath.cubicTo(5.2f, 11.4f, 6.6f, 9.1f, 8.2f, 7.6f);
        fallbackPath.cubicTo(8.0f, 9.5f, 9.0f, 10.5f, 9.8f, 10.1f);
        fallbackPath.cubicTo(10.6f, 7.8f, 11.2f, 5.0f, 12.6f, 2.8f);
        fallbackPath.close();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(widthPx, w), resolveSize(heightPx, h));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (days > 0 && ui.glass && ui.light != null && r > l && b > t) {
            ui.light.refreshEmitter(this);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (days > 0 && ui.glass && ValueAnimator.areAnimatorsEnabled() && ui.light != null) {
            ui.light.register(this, lightTick);
            ui.light.registerEmitter(this, emitterSampler);
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (ui.light != null) {
            ui.light.unregister(this, lightTick);
            ui.light.unregisterEmitter(this);
        }
        super.onDetachedFromWindow();
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        boolean animated = days > 0 && ui.glass && ValueAnimator.areAnimatorsEnabled();
        float seconds = animated && ui.light != null ? ui.light.phaseSec() : 0.42f;
        drawAt(c, seconds);
    }

    void drawAt(Canvas c, float seconds) {
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;

        if (days == 0 || !ui.glass) {
            int save = c.save();
            float s = Math.min(w, h) / 24f;
            c.translate((w - 24f * s) * .5f, (h - 24f * s) * .5f);
            c.scale(s, s);
            if (days == 0) {
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(2.0f);
                glyph.setColor(ui.muted);
                c.drawPath(fallbackPath, glyph);
            } else {
                glyph.setStyle(Paint.Style.FILL_AND_STROKE);
                glyph.setStrokeWidth(0.9f);
                glyph.setColor(ui.dark ? 0xffff944d : 0xffe85d1a);
                c.drawPath(fallbackPath, glyph);
            }
            c.restoreToCount(save);
            return;
        }

        float surge01 = flameSurge01(seconds);
        float sizeScale = 0.84f + 0.34f * surge01;   // visible dynamic flame height growth (0.84x -> 1.18x)
        float widthScale = 0.91f + 0.18f * surge01;  // natural lateral breath (0.91x -> 1.09x)
        float phase = seconds * 2.85f;
        float tier = days >= 7 ? 1.06f : 1.0f;

        float cx = w * .50f;
        float baseY = h * .89f;
        float half = w * .34f * tier * widthScale;
        float reach = h * .79f * tier * sizeScale;

        int save = c.save();
        c.translate(cx, baseY);

        // 1) Dynamic warm ambient heat bloom radiating into the frameless header air
        float bloomGain = .74f + .36f * surge01;
        light(c, halo, 0f, -reach * .32f, half * 1.85f, reach * .68f, (ui.dark ? .60f : .38f) * bloomGain);
        light(c, halo, 0f, -reach * .06f, half * 1.18f, reach * .24f, (ui.dark ? .72f : .48f) * bloomGain);

        // Subtle ClozeText-inspired glowing ember foot anchoring the frameless fire
        c.save();
        c.translate(0f, .2f * d);
        c.scale(half * .82f, d);
        emberBed.setAlpha(Math.round(255f * ((ui.dark ? .66f : .52f) + .26f * surge01)));
        c.drawRect(-1f, -.65f, 1f, .55f, emberBed);
        c.restore();

        // 2) High-res 30x9 drawBitmapMesh fluid fire body (ClozeFlame mesh language + traveling S-wave)
        for (int i = 0; i <= N; i++) {
            float u = 2f * i / N - 1f;
            float flank = 1f - u * u;
            float curl = (float) Math.sin(u * 4.2f + phase * 1.45f);
            float tip = sq(wave(u * 6.6f + 1.05f * curl + phase * 1.35f));
            float ripple = sq(wave(u * 13.8f - phase * 1.95f));
            float ray = sq(sq(wave(u * 19.0f + .85f * phase + curl)));

            // Natural asymmetric flame crown (primary tall tongue + slight right-center rise)
            float crownBias = .82f + .24f * (float) Math.exp(-sq((u - .10f) / .46f));
            float colReach = reach * (.46f + .54f * (float) Math.sqrt(Math.max(0f, flank)))
                    * crownBias * (.88f + .16f * tip + .07f * ripple);
            float edgeSoft = (float) Math.pow(Math.max(0f, flank), 0.56);

            for (int j = 0; j < LEVEL.length; j++) {
                float v = LEVEL[j];
                int k = j * STRIDE + i;
                // Curved teardrop profile: plump convex fire belly tapering into a curling wisp tip
                float belly = (float) Math.sin(Math.PI * Math.pow(v, 0.55));
                float widthProfile = Math.max(.05f, 1.08f * belly * (1f - .24f * v));
                // Upward-traveling S-wave deflection (base rooted, tip dances freely)
                float spine = half * (.18f * (float) Math.sin(phase * 1.55f - v * 3.1f)
                        + .11f * (float) Math.sin(phase * 2.85f - v * 4.4f + .8f)
                        + .12f * v * (1f - v)) * (float) Math.pow(v, 1.15);
                float x = u * half * widthProfile + spine;
                float y = -colReach * v;

                float hot = GlassRail.lobe((v - .26f) / .33f) * flank;
                float body = (1f - ramp(v, .64f, 1.0f)) * ramp(v, 0f, .06f);
                float bodyGain = (.90f * body + .45f * hot) * (.80f + .20f * tip + .16f * ray);
                float alpha = Liquid.clamp(edgeSoft * bodyGain * (ui.dark ? 1.10f : 1.14f));

                int hue1 = ui.mix(outerCol, midCol, Liquid.clamp(.20f * body + .78f * hot + .22f * tip));
                int hue2 = ui.mix(hue1, goldCol, Liquid.clamp(.38f * hot + .36f * tip + .24f * ripple));
                int tint = ui.mix(hue2, coreCol, Liquid.clamp((.22f + .58f * ray + .18f * ripple) * hot));

                point[2 * k] = x;
                point[2 * k + 1] = y;
                color[k] = Ui.alpha(tint, Math.round(255f * alpha));
            }
        }
        meshPaint.setColor(Color.WHITE);
        c.drawBitmapMesh(WHITE, N, LEVEL.length - 1, point, 0, color, 0, meshPaint);

        // 3) Twin asymmetric organic licking side tongues (out of phase with main crown)
        float leftLick = .5f + .5f * (float) Math.sin(phase * 2.25f + 1.0f);
        float lx = -half * (.48f + .10f * (float) Math.sin(phase * 1.65f));
        float ly = -reach * (.40f + .18f * leftLick);
        light(c, plumeGlow, lx, ly, half * .36f, reach * (.28f + .10f * leftLick), ui.dark ? .80f : .74f);

        float rightWisp = .5f + .5f * (float) Math.sin(phase * 2.65f + 3.2f);
        float rxW = half * (.42f + .08f * (float) Math.cos(phase * 1.8f));
        float ryW = -reach * (.34f + .14f * rightWisp);
        light(c, plumeGlow, rxW, ryW, half * .28f, reach * (.22f + .08f * rightWisp), ui.dark ? .68f : .62f);

        float tipSway = half * (.20f * (float) Math.sin(phase * 1.55f - 2.6f)
                + .11f * (float) Math.sin(phase * 2.85f - 3.6f));
        light(c, plumeGlow, tipSway + half * .06f, -reach * (.68f + .10f * surge01),
                half * .36f, reach * .32f, ui.dark ? .76f : .68f);

        // 4) Luminous molten belly + incandescent white-gold teardrop core
        float corePulse = .80f + .26f * surge01 + .08f * (float) Math.sin(phase * 3.1f);
        float bellySway = half * .07f * (float) Math.sin(phase * 1.55f - .8f);
        light(c, plumeGlow, 0f, -reach * .23f, half * .76f, reach * .31f, ui.dark ? .72f : .66f);
        light(c, coreGlow, bellySway, -reach * .26f, half * .48f, reach * .32f, (ui.dark ? 1.0f : .92f) * corePulse);

        // 5) 7 buoyant rising ember sparks lifting cleanly above the frameless fire crown
        for (int i = 0; i < 7; i++) {
            float speed = .54f + .14f * (i % 3);
            float f = (seconds * speed + .38197f * i) % 1f;
            if (f < 0f) f += 1f;
            float mx = half * (.76f * (float) Math.sin(2.35f * i + .6f) * (1f - .25f * f)
                    + .30f * (float) Math.sin(phase * 1.40f + i * 1.75f)) + tipSway * (.28f + .64f * f);
            float my = -reach * (.28f + 1.18f * f);
            float life = 4f * f * (1f - f) * (.76f + .32f * surge01);
            float r = d * (.46f + .18f * (i % 3));
            light(c, halo, mx, my, r * 3.2f, r * 3.2f, life * (ui.dark ? .64f : .48f));
            ember.setColor(i % 2 == 0 ? emberHotCol : emberCol);
            ember.setAlpha(Math.round(250f * Liquid.clamp(life)));
            c.drawCircle(mx, my, r, ember);
        }

        c.restoreToCount(save);
    }

    private static float wave(float angle) {
        return .5f + .5f * (float) Math.cos(angle);
    }

    private static float sq(float a) {
        return a * a;
    }

    private static void light(Canvas c, Paint p, float x, float y, float rx, float ry, float strength) {
        if (strength < .005f || rx <= 0f || ry <= 0f) return;
        p.setAlpha(Math.round(255f * Liquid.clamp(strength)));
        int save = c.save();
        c.translate(x, y);
        c.scale(rx, ry);
        c.drawCircle(0f, 0f, 1f, p);
        c.restoreToCount(save);
    }
}
