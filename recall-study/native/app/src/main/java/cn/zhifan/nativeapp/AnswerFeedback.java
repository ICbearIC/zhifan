package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.Random;

import static cn.zhifan.nativeapp.WindowWave.ramp;

/** One non-interactive window overlay shared by real answers and settings previews. */
final class AnswerFeedback extends Drawable {
    enum Style {
        GLOW("辉光"), CONFETTI("礼花"), OFF("关闭");
        final String title;
        Style(String title) { this.title = title; }
    }

    static final String KEY = "answerEffect";
    private final MainActivity a;
    private final ValueAnimator timer = ValueAnimator.ofFloat(0, 1);
    private final Random rng = new Random();
    private float asymSign = 1f;
    private View window, mark;
    private Confetti paper;
    private Glow glow;
    private float progress;
    private boolean hasExplicitOrigin;
    private float originScreenX, originScreenY;
    private final int[] pos = new int[2], offset = new int[2];

    AnswerFeedback(MainActivity activity) {
        a = activity;
        timer.setInterpolator(new LinearInterpolator());
        timer.addUpdateListener(v -> { progress = v.getAnimatedFraction(); invalidateSelf(); });
        timer.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                window.getOverlay().remove(AnswerFeedback.this);
                window = mark = null;
                paper = null;
                glow = null;
            }
        });
    }

    Style choice() {
        String saved = a.prefs.getString(KEY, null);
        for (Style s : Style.values()) if (s.name().equals(saved)) return s;
        // The old boolean enabled glow in 2.0.9, despite the "礼花" label.
        return a.prefs.getBoolean("confetti", true) ? Style.GLOW : Style.OFF;
    }

    Style activeStyle() {
        return ValueAnimator.areAnimatorsEnabled() ? choice() : Style.OFF;
    }

    void stop() { timer.cancel(); }

    void play(View check) {
        play(check, 1);
    }

    void play(View check, int streak) {
        stop();
        Style style = activeStyle();
        if (style == Style.OFF) return;
        View host = a.findViewById(android.R.id.content);
        if (host == null || !host.isAttachedToWindow() || host.getWidth() == 0 || host.getHeight() == 0) return;
        window = host;
        hasExplicitOrigin = false;
        if (style == Style.CONFETTI) {
            paper = new Confetti(a.u);
            timer.setDuration(1300);
        } else {
            mark = check;
            float streakBoost = Math.min(4, Math.max(0, streak - 1)) * 0.25f;
            asymSign = -asymSign;
            glow = new Glow(a.u, EdgeBeam.GREEN, false, rng, asymSign, streakBoost);
            long dur = Math.round(915 + streakBoost * 75 + (rng.nextFloat() * 2f - 1f) * 35);
            timer.setDuration(dur);
            // Settings preview (check == null) also launches the acrylic internal lightguide.
            if (check == null) a.pulseGlassLight(EdgeBeam.GREEN, null, streak);
        }
        progress = 0;
        setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(this);
        timer.start();
    }

    void playAt(float screenX, float screenY, int streak) {
        stop();
        Style style = activeStyle();
        if (style == Style.OFF) return;
        View host = a.findViewById(android.R.id.content);
        if (host == null || !host.isAttachedToWindow() || host.getWidth() == 0 || host.getHeight() == 0) return;
        window = host;
        mark = null;
        hasExplicitOrigin = !Float.isNaN(screenX) && !Float.isNaN(screenY);
        originScreenX = screenX;
        originScreenY = screenY;
        if (style == Style.CONFETTI) {
            paper = new Confetti(a.u);
            timer.setDuration(1300);
        } else {
            float streakBoost = Math.min(4, Math.max(0, streak - 1)) * 0.25f;
            asymSign = -asymSign;
            glow = new Glow(a.u, EdgeBeam.GREEN, false, rng, asymSign, streakBoost);
            long dur = Math.round(915 + streakBoost * 75 + (rng.nextFloat() * 2f - 1f) * 35);
            timer.setDuration(dur);
        }
        progress = 0;
        setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(this);
        timer.start();
    }

    void playGold(View anchor) {
        stop();
        if (activeStyle() == Style.OFF) return;
        View host = a.findViewById(android.R.id.content);
        if (host == null || !host.isAttachedToWindow() || host.getWidth() == 0 || host.getHeight() == 0) return;
        window = host;
        mark = anchor;
        hasExplicitOrigin = false;
        paper = null;
        asymSign = -asymSign;
        glow = new Glow(a.u, EdgeBeam.GOLD, false, rng, asymSign, 0.15f);
        timer.setDuration(Math.round(805 + (rng.nextFloat() * 2f - 1f) * 35));
        progress = 0;
        setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(this);
        timer.start();
    }

    void playGoldAt(float screenX, float screenY) {
        stop();
        if (activeStyle() == Style.OFF) return;
        View host = a.findViewById(android.R.id.content);
        if (host == null || !host.isAttachedToWindow() || host.getWidth() == 0 || host.getHeight() == 0) return;
        window = host;
        mark = null;
        hasExplicitOrigin = true;
        originScreenX = screenX;
        originScreenY = screenY;
        paper = null;
        asymSign = -asymSign;
        glow = new Glow(a.u, EdgeBeam.GOLD, true, rng, asymSign, 0.15f);
        timer.setDuration(Math.round(805 + (rng.nextFloat() * 2f - 1f) * 35));
        progress = 0;
        setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(this);
        timer.start();
    }

    @Override public void draw(Canvas c) {
        float w = getBounds().width(), h = getBounds().height();
        if (paper != null) paper.draw(c, w, h, progress);
        if (glow == null) return;
        float x = -1, y = h * .85f;
        if (hasExplicitOrigin) {
            window.getLocationOnScreen(offset);
            x = originScreenX - offset[0];
            y = originScreenY - offset[1];
        } else if (mark != null && mark.isAttachedToWindow() && mark.getWidth() > 0 && mark.isShown()) {
            mark.getLocationOnScreen(pos);
            window.getLocationOnScreen(offset);
            x = pos[0] - offset[0] + mark.getWidth() * .5f;
            y = pos[1] - offset[1] + mark.getHeight() * .5f;
        }
        glow.draw(c, w, h, progress, x, y);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** Crystal-clear flowing screen-edge ribbon (EdgeBeam) with organic stagger, airy edge
     *  caustic, and delicate white-core sparkles — zero heavy fog spilling onto reading cards. */
    private static final class Glow {
        private static final int MAX_EDGE_GLINTS = 14;
        private static final int MAX_RADIAL_GLINTS = 10;
        private final EdgeBeam beam;
        private final boolean gold, fromTopPull;
        private final float dp, seed, asym, streakBoost;
        private final float sideDelay0, sideDelay1, floorBias;
        private final int mint, ice, edgeCount, radialCount;
        private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RadialGradient fade;
        private final Matrix matrix = new Matrix();
        // Precomputed per-trigger organic sparkle orbits (zero per-frame allocs).
        private final float[] spDelay = new float[2 * MAX_EDGE_GLINTS];
        private final float[] spInset = new float[2 * MAX_EDGE_GLINTS];
        private final float[] spYFrac = new float[2 * MAX_EDGE_GLINTS];
        private final float[] spDrift = new float[2 * MAX_EDGE_GLINTS];
        private final float[] spSize = new float[2 * MAX_EDGE_GLINTS];
        private final float[] spSway = new float[2 * MAX_EDGE_GLINTS];
        private final float[] radAng = new float[MAX_RADIAL_GLINTS];
        private final float[] radDist = new float[MAX_RADIAL_GLINTS];
        private final float[] radSize = new float[MAX_RADIAL_GLINTS];
        private final float[] radSpin = new float[MAX_RADIAL_GLINTS];

        Glow(Ui u, int tone, boolean fromTopPull, Random rng, float asymSign, float streakBoost) {
            dp = u.density;
            gold = tone == EdgeBeam.GOLD;
            this.fromTopPull = fromTopPull;
            this.streakBoost = Liquid.clamp(streakBoost);
            seed = rng.nextFloat() * 6.2831853f;
            asym = asymSign * (0.45f + rng.nextFloat() * 0.55f);
            float stagger = 0.032f + rng.nextFloat() * 0.036f;
            sideDelay0 = asym >= 0f ? 0f : stagger;
            sideDelay1 = asym >= 0f ? stagger : 0f;
            floorBias = (rng.nextFloat() * 2f - 1f) * 0.06f;

            mint = gold ? (u.dark ? 0xffffdc58 : 0xfff5b818) : (u.dark ? 0xff4df5a8 : 0xff0ec878);
            ice = gold ? (u.dark ? 0xfffffae0 : 0xffffe580) : (u.dark ? 0xffeafff7 : 0xff6ef5b8);
            int core = gold ? (u.dark ? 0xfffff8d4 : 0xfffff0b0) : (u.dark ? 0xffd2ffee : 0xff8efad0);
            beam = new EdgeBeam(u).tone(tone).variation(seed, asym, this.streakBoost);
            fade = new RadialGradient(0, 0, 1,
                    new int[]{core, Ui.alpha(mint, gold ? 76 : 92), Ui.alpha(mint, 0)},
                    new float[]{0, .28f, 1}, Shader.TileMode.CLAMP);
            halo.setShader(fade);
            ink.setStrokeCap(Paint.Cap.ROUND);

            edgeCount = gold ? (fromTopPull ? 10 : 11) : (11 + Math.round(3f * this.streakBoost));
            radialCount = gold ? 7 : (8 + Math.round(2f * this.streakBoost));
            for (int side = 0; side < 2; side++) {
                for (int i = 0; i < edgeCount; i++) {
                    int idx = side * MAX_EDGE_GLINTS + i;
                    float baseY = (i + 0.25f + rng.nextFloat() * 0.55f) / edgeCount;
                    spDelay[idx] = (side == 0 ? sideDelay0 : sideDelay1) + rng.nextFloat() * 0.36f;
                    spInset[idx] = 5f + rng.nextFloat() * 20f;
                    spYFrac[idx] = baseY;
                    spDrift[idx] = 20f + rng.nextFloat() * 32f;
                    spSize[idx] = (gold ? 1.5f : 1.7f) + rng.nextFloat() * (2.2f + 0.4f * this.streakBoost);
                    spSway[idx] = rng.nextFloat() * 6.2831853f;
                }
            }
            float baseRot = rng.nextFloat() * 6.2831853f;
            float spinDir = asym >= 0f ? 1f : -1f;
            for (int i = 0; i < radialCount; i++) {
                float jitter = (rng.nextFloat() * 2f - 1f) * (float) (Math.PI / radialCount * 0.42);
                radAng[i] = baseRot + (float) (i * Math.PI * 2.0 / radialCount) + jitter;
                radDist[i] = 20f + rng.nextFloat() * (22f + 6f * this.streakBoost);
                radSize[i] = (gold ? 1.7f : 2.0f) + rng.nextFloat() * (2.0f + 0.4f * this.streakBoost);
                radSpin[i] = spinDir * (0.12f + rng.nextFloat() * 0.16f);
            }
        }

        private void light(Canvas c, float x, float y, float rx, float ry, float strength) {
            if (strength <= .005f) return;
            matrix.setScale(rx, ry);
            matrix.postTranslate(x, y);
            fade.setLocalMatrix(matrix);
            halo.setAlpha(Math.round(255 * Liquid.clamp(strength)));
            c.drawRect(x - rx, y - ry, x + rx, y + ry, halo);
        }

        private void gleam(Canvas c, float x, float y, float r, float brightness) {
            ink.setColor(Ui.alpha(ice, Math.round(230 * brightness)));
            ink.setStrokeWidth(Math.max(1, r * .30f));
            c.drawLine(x, y - r, x, y + r, ink);
            c.drawLine(x - r * .70f, y, x + r * .70f, y, ink);
            ink.setColor(Ui.alpha(Color.WHITE, Math.round(252 * brightness)));
            c.drawCircle(x, y, r * .28f, ink);
        }

        private float organicEase(float u, float phaseOff) {
            float c = Liquid.clamp(u);
            float surge = 1f - (float) Math.pow(1f - c, 1.75);
            float breath = 0.032f * (float) Math.sin(c * Math.PI * 2.2 + seed + phaseOff) * (float) Math.sin(c * Math.PI);
            return Liquid.clamp(surge + breath);
        }

        void draw(Canvas c, float w, float h, float t, float cx, float cy) {
            float ignite = ramp(t, 0, .08f);
            float pulse = ignite * (1 - ramp(t, .22f, .92f));
            // Tight airy edge reach so flowing border stays razor-crisp and crystal-clear (never hazy).
            float reach = Math.min(58 * dp, w * .13f);

            if (gold && fromTopPull) {
                float sx = cx >= 0 ? cx : w * .5f;
                float sy = cy >= 0 ? Math.max(h * .04f, Math.min(h * .42f, cy)) : h * .14f;
                beam.screenFrom(c, w, h, sx, 0f, .94f * ignite, t, true, null);
                float breathTop = 0.92f + 0.12f * (float) Math.sin(t * 7.5f + seed);
                light(c, sx, 0f, w * .42f, h * .07f, .20f * pulse * breathTop);
                for (int side = 0; side < 2; side++) {
                    float delay = side == 0 ? sideDelay0 : sideDelay1;
                    float fall = organicEase(ramp(t, delay + .02f, .82f), side * 1.4f);
                    float y = sy + (h - sy) * .84f * fall;
                    float x = side == 0 ? w : 0;
                    float swell = 0.88f + 0.18f * (float) Math.sin(t * 8.2f + seed + side * 1.8f);
                    light(c, x, y, reach * .72f, h * .28f, pulse * .34f * swell);
                    light(c, x, y, reach * .18f, h * .16f, pulse * .52f * swell);
                    for (int i = 0; i < edgeCount; i++) {
                        int idx = side * MAX_EDGE_GLINTS + i;
                        float p = Liquid.clamp((t - spDelay[idx]) / .54f);
                        float power = ramp(p, 0, .18f) * (1 - ramp(p, .34f, 1));
                        if (power <= .01f) continue;
                        float sway = (float) Math.sin(p * Math.PI * 1.6 + spSway[idx]) * 4.5f * dp;
                        float d = (spInset[idx] + 7f * p) * dp + sway;
                        float py = h * (.04f + spYFrac[idx] * .76f) + spDrift[idx] * dp * p;
                        if (py > h) continue;
                        float px = side == 0 ? w - d : d;
                        gleam(c, px, py, dp * spSize[idx] * power, power * 0.92f);
                    }
                }
                if (t < .64f) {
                    float spread = 1 - (float) Math.pow(1 - t / .64f, 2.7);
                    float alpha = ignite * (1 - ramp(t, .16f, .64f));
                    ink.setStyle(Paint.Style.FILL);
                    for (int i = 0; i < radialCount; i++) {
                        double angle = radAng[i] + radSpin[i] * spread;
                        float radius = dp * (16f + radDist[i] * spread);
                        gleam(c, sx + radius * (float) Math.cos(angle),
                                sy - dp * 10f * spread + radius * (float) Math.sin(angle),
                                dp * radSize[i] * alpha, alpha * 0.92f);
                    }
                }
                return;
            }

            float origin = Math.max(h * .13f, Math.min(h * .92f, cy));
            int nearSide = (gold && cx >= 0 && cx < w * .5f) ? -1 : 1;
            if (!gold) {
                float gIgnite = ramp(t, 0, .06f);
                float gPulse = gIgnite * (1 - ramp(t, .30f, .96f));
                float beamT = t < .38f ? t * .82f : .3116f + (t - .38f) / .62f * .6884f;
                beam.screen(c, w, h, 1, origin, 1.0f * gIgnite, beamT, true);
                float floorWave = 0.90f + 0.16f * (float) Math.sin(t * 7.8f + seed);
                light(c, w * (.53f + floorBias), h, w * .56f, h * .09f, (.24f + .05f * streakBoost) * gPulse * floorWave);
                for (int side = 0; side < 2; side++) {
                    float delay = side == 0 ? sideDelay0 : sideDelay1;
                    float rise = organicEase(ramp(t, delay, .84f), side * 1.6f);
                    float start = side == 0 ? origin : Math.max(origin, h * .72f);
                    float y = start * (1 - rise);
                    float x = side == 0 ? w : 0;
                    float swell = 0.88f + 0.18f * (float) Math.sin(t * 8.4f + seed + side * 1.9f);
                    light(c, x, y, reach * .82f, h * .32f, gPulse * .44f * swell);
                    light(c, x, y, reach * .18f, h * .20f, gPulse * (.68f + .06f * streakBoost) * swell);
                    for (int i = 0; i < edgeCount; i++) {
                        int idx = side * MAX_EDGE_GLINTS + i;
                        float p = Liquid.clamp((t - spDelay[idx]) / .56f);
                        float power = ramp(p, 0, .16f) * (1 - ramp(p, .36f, 1));
                        if (power <= .01f) continue;
                        float sway = (float) Math.sin(p * Math.PI * 1.7 + spSway[idx]) * 4.8f * dp;
                        float d = (spInset[idx] + 8f * p) * dp + sway;
                        float py = h * (.97f - spYFrac[idx] * .84f) - spDrift[idx] * dp * p;
                        if (py < 0) continue;
                        float px = side == 0 ? w - d : d;
                        gleam(c, px, py, dp * spSize[idx] * power, Math.min(1f, power));
                    }
                }
                if (cx < 0 || t >= .72f) return;
                float spread = 1 - (float) Math.pow(1 - t / .72f, 2.75);
                float alpha = gIgnite * (1 - ramp(t, .22f, .72f));
                light(c, cx, cy, dp * 38, dp * 38, alpha * .46f);
                ink.setStyle(Paint.Style.STROKE);
                ink.setColor(Ui.alpha(mint, Math.round(210 * alpha)));
                ink.setStrokeWidth(dp * (2.3f - 1.35f * spread));
                c.drawCircle(cx, cy, dp * (10 + (30 + 5f * streakBoost) * spread), ink);
                ink.setStyle(Paint.Style.FILL);
                for (int i = 0; i < radialCount; i++) {
                    double angle = radAng[i] + radSpin[i] * spread;
                    float radius = dp * (14f + radDist[i] * spread);
                    gleam(c, cx + radius * (float) Math.cos(angle), cy + radius * (float) Math.sin(angle),
                            dp * radSize[i] * alpha, Math.min(1f, alpha));
                }
                return;
            }
            beam.screen(c, w, h, nearSide, origin, .94f * ignite, t, true);
            float floorX = cx >= 0 ? cx : w * .53f;
            light(c, floorX, h, w * .40f, h * .08f, .20f * pulse);
            for (int side = 0; side < 2; side++) {
                boolean isNear = (side == 0 && nearSide > 0) || (side == 1 && nearSide < 0);
                float delay = isNear ? 0f : (.042f + Math.abs(asym) * .035f);
                float rise = organicEase(ramp(t, delay, .80f), side * 1.5f);
                float start = isNear ? origin : Math.max(origin, h * .72f);
                float y = start * (1 - rise);
                float x = side == 0 ? w : 0;
                float swell = 0.88f + 0.18f * (float) Math.sin(t * 8.0f + seed + side * 1.7f);
                light(c, x, y, reach * .72f, h * .30f, pulse * .36f * swell);
                light(c, x, y, reach * .18f, h * .18f, pulse * .52f * swell);
                for (int i = 0; i < edgeCount; i++) {
                    int idx = side * MAX_EDGE_GLINTS + i;
                    float p = Liquid.clamp((t - spDelay[idx]) / .54f);
                    float power = ramp(p, 0, .18f) * (1 - ramp(p, .34f, 1));
                    if (power <= .01f) continue;
                    float sway = (float) Math.sin(p * Math.PI * 1.6 + spSway[idx]) * 4.5f * dp;
                    float d = (spInset[idx] + 7f * p) * dp + sway;
                    float py = h * (.97f - spYFrac[idx] * .82f) - spDrift[idx] * dp * p;
                    if (py < 0) continue;
                    float px = side == 0 ? w - d : d;
                    gleam(c, px, py, dp * spSize[idx] * power, power * 0.92f);
                }
            }
            if (cx < 0 || t >= .66f) return;
            float spread = 1 - (float) Math.pow(1 - t / .66f, 2.7);
            float alpha = ignite * (1 - ramp(t, .17f, .66f));
            ink.setStyle(Paint.Style.FILL);
            for (int i = 0; i < radialCount; i++) {
                double angle = radAng[i] + radSpin[i] * spread;
                float radius = dp * (19f + radDist[i] * spread);
                gleam(c, cx + radius * (float) Math.cos(angle), cy + radius * (float) Math.sin(angle),
                        dp * radSize[i] * alpha, alpha * 0.92f);
            }
        }
    }
}
