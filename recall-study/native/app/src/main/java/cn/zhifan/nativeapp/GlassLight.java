package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Random;

/** Shared dynamic tracking and breathing optical light controller for Liquid Glass surfaces.
 * Uses a single native-vsync Choreographer tick while awake, automatically eases out and sleeps
 * at 0 Hz after inactivity, with visibility culling and zero per-frame allocations. */
final class GlassLight {
    static final long DEFAULT_IDLE_SLEEP_MS = 12_000L;
    private static final int TAG_SHEEN = 0x7f09fb41;
    static final int STREAM_COUNT = 4;
    private static final float SLEEP_EASE_SEC = 2.4f;

    private static final class Entry {
        final View host;
        final Runnable onTick;
        Entry(View host, Runnable onTick) {
            this.host = host;
            this.onTick = onTick;
        }
    }

    private final Ui ui;
    private final ArrayList<Entry> targets = new ArrayList<>();
    private final int[] loc = new int[2];
    private final float[] compat8 = new float[8];
    private final Choreographer.FrameCallback frame = this::step;
    private final Random rng = new Random();
    private final int sessionSalt;
    private final float[] streamPhase = new float[STREAM_COUNT];

    // Two independent smooth polar-arc wanderers (primitive arrays, zero per-frame allocs).
    private final float[] wSAng = new float[2], wTAng = new float[2], wCurAng = new float[2];
    private final float[] wSa = new float[2], wTa = new float[2];
    private final float[] wSp0 = new float[2], wSp1 = new float[2];
    private final float[] wAge = new float[2], wDur = new float[2];
    private final float[] wCurAmp = new float[2], wCurSpread = new float[2];

    private boolean resumed = true;
    private int suspendDepth;
    private boolean scheduled;
    private boolean sleeping;
    private boolean touchDown;
    private boolean scrollGesture;
    private long idleSleepMs = DEFAULT_IDLE_SLEEP_MS;
    private long lastActivityMs = SystemClock.uptimeMillis();
    private long frameCount;
    private long lastNs;
    private double timeSec;
    private float downX, downY;
    private float targetX, targetY, smoothX, smoothY;
    private float touchPresence;
    private float scrollPhase;
    private float scrollVel;
    private float scrollTilt;
    private float breath = 0.5f;
    private float breath1 = 0.5f;
    private float breath2 = 0.5f;
    private float breath3 = 0.5f;
    private float globalDirX = -0.34f;
    private float globalDirY = -0.44f;
    private final float[] streamX = new float[STREAM_COUNT];
    private final float[] streamY = new float[STREAM_COUNT];
    private final float[] streamGlow = new float[STREAM_COUNT];
    private int viewportLeft, viewportTop, viewportW, viewportH;

    GlassLight(Ui ui) {
        this.ui = ui;
        sessionSalt = rng.nextInt();
        for (int i = 0; i < STREAM_COUNT; i++) {
            streamPhase[i] = rng.nextFloat() * 6.2831853f;
        }
        pickWanderTarget(0, true);
        pickWanderTarget(1, true);
        updateField();
    }

    private void pickWanderTarget(int idx, boolean initial) {
        if (idx == 0) {
            // Primary key angle drifts calmly within upper skylight arc [-2.65, -0.50] rad.
            if (initial) {
                wCurAng[0] = -2.35f + rng.nextFloat() * 1.55f;
                wCurAmp[0] = 0.48f + rng.nextFloat() * 0.34f;
                wCurSpread[0] = 0.92f + rng.nextFloat() * 0.24f;
            }
            wSAng[0] = wCurAng[0];
            wSa[0] = wCurAmp[0];
            wSp0[0] = wCurSpread[0];
            float delta = (rng.nextFloat() * 2f - 1f) * 0.85f;
            wTAng[0] = clamp(wCurAng[0] + delta, -2.65f, -0.50f);
            wTa[0] = 0.38f + rng.nextFloat() * 0.54f;
            wSp1[0] = 0.86f + rng.nextFloat() * 0.38f;
            wAge[0] = 0f;
            wDur[0] = 5.5f + rng.nextFloat() * 5.0f;
        } else {
            // Secondary cool bounce angle offset relative to theta1 + PI within [-0.65, +0.65] rad.
            if (initial) {
                wCurAng[1] = (rng.nextFloat() * 2f - 1f) * 0.45f;
                wCurAmp[1] = 0.35f + rng.nextFloat() * 0.32f;
                wCurSpread[1] = 0.92f + rng.nextFloat() * 0.22f;
            }
            wSAng[1] = wCurAng[1];
            wSa[1] = wCurAmp[1];
            wSp0[1] = wCurSpread[1];
            wTAng[1] = (rng.nextFloat() * 2f - 1f) * 0.65f;
            wTa[1] = 0.25f + rng.nextFloat() * 0.53f;
            wSp1[1] = 0.86f + rng.nextFloat() * 0.34f;
            wAge[1] = 0f;
            wDur[1] = 6.5f + rng.nextFloat() * 5.5f;
        }
    }

    private void advanceWanderers(float dt) {
        if (dt <= 0f) return;
        for (int i = 0; i < 2; i++) {
            wAge[i] += dt;
            if (wAge[i] >= wDur[i]) {
                wCurAng[i] = wTAng[i];
                wCurAmp[i] = wTa[i];
                wCurSpread[i] = wSp1[i];
                pickWanderTarget(i, false);
            }
            float f = Liquid.clamp(wAge[i] / Math.max(0.1f, wDur[i]));
            float e = f * f * f * (f * (f * 6f - 15f) + 10f);
            wCurAng[i] = wSAng[i] + (wTAng[i] - wSAng[i]) * e;
            wCurAmp[i] = wSa[i] + (wTa[i] - wSa[i]) * e;
            wCurSpread[i] = wSp0[i] + (wSp1[i] - wSp0[i]) * e;
        }
    }

    private static int mixHash(int x) {
        x ^= x >>> 16;
        x *= 0x7feb352d;
        x ^= x >>> 15;
        x *= 0x846ca68b;
        x ^= x >>> 16;
        return x;
    }

    private static float unitHash(int h) {
        return (h & 0x00ffffff) / (float) 0x01000000;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    void setViewport(int left, int top, int w, int h) {
        if (w <= 0 || h <= 0) return;
        viewportLeft = left;
        viewportTop = top;
        viewportW = w;
        viewportH = h;
    }

    float streamX(int i) { return streamX[i]; }
    float streamY(int i) { return streamY[i]; }
    float breath1() { return breath1; }
    float breath2() { return breath2; }
    float breath3() { return breath3; }

    private static float softBreath(double phase) {
        double raw = 0.5 - 0.5 * Math.cos(phase);
        float s = (float) (raw * raw * (3.0 - 2.0 * raw));
        return Liquid.clamp(s + 0.08f * (float) Math.sin(phase));
    }

    private void updateField() {
        double p = timeSec;
        float scrollNorm = (float) Math.sin(scrollPhase * 0.35f) * 0.035f;
        breath1 = softBreath(p * 0.19 + streamPhase[0]);
        breath2 = softBreath(p * 0.29 + streamPhase[1]);
        breath3 = softBreath(p * 0.13 + streamPhase[2]);
        breath = Liquid.clamp(breath1 * 0.55f + breath2 * 0.45f);
        float w0x = (float) Math.cos(wCurAng[0]);
        float w0y = (float) Math.sin(wCurAng[0]);
        float w1x = (float) Math.cos(wCurAng[0] + Math.PI + wCurAng[1]);
        float w1y = (float) Math.sin(wCurAng[0] + Math.PI + wCurAng[1]);
        globalDirX = w0x;
        globalDirY = w0y;

        streamX[0] = 0.78f + 0.09f * (float) Math.sin(p * 0.13 + streamPhase[0]) + 0.05f * w0x;
        streamY[0] = 0.18f + 0.06f * (float) Math.cos(p * 0.29 + streamPhase[0]) + scrollNorm * 0.35f;
        streamGlow[0] = 0.30f + 0.70f * breath1 * (0.55f + 0.45f * wCurAmp[0]);

        streamX[1] = 0.20f + 0.10f * (float) Math.cos(p * 0.19 + streamPhase[1]) + 0.05f * w1x;
        streamY[1] = 0.50f + 0.07f * (float) Math.sin(p * 0.41 + streamPhase[1]) - scrollNorm * 0.40f;
        streamGlow[1] = 0.28f + 0.72f * breath2 * (0.55f + 0.45f * wCurAmp[1]);

        streamX[2] = 0.50f + 0.22f * (float) Math.sin(p * 0.13 + streamPhase[2]) + 0.06f * w0x;
        streamY[2] = 0.38f + 0.12f * (float) Math.cos(p * 0.29 + streamPhase[2]) + scrollNorm * 0.50f;
        streamGlow[2] = 0.32f + 0.68f * breath3;

        streamX[3] = 0.48f + 0.16f * (float) Math.sin(p * 0.19 + streamPhase[3]) + 0.05f * w1y;
        streamY[3] = 0.84f + 0.05f * (float) Math.cos(p * 0.41 + streamPhase[3]) + scrollNorm * 0.25f;
        streamGlow[3] = 0.28f + 0.72f * softBreath(p * 0.29 + streamPhase[3]);
    }

    private boolean active() {
        return suspendDepth == 0 && resumed && ui.glass && ValueAnimator.areAnimatorsEnabled() && !targets.isEmpty();
    }

    void setResumed(boolean on) {
        resumed = on;
        if (on) {
            wake(false);
        } else {
            sleeping = false;
            stop();
            touchDown = false;
            scrollGesture = false;
            touchPresence = 0f;
            scrollVel = 0f;
            scrollTilt = 0f;
        }
    }

    void setSuspended(boolean on) {
        if (on) {
            if (suspendDepth++ == 0) stop();
        } else if (suspendDepth > 0 && --suspendDepth == 0) {
            if (active()) ensureScheduled(false);
        }
    }

    void wake() {
        wake(false);
    }

    void wake(boolean fastNow) {
        lastActivityMs = SystemClock.uptimeMillis();
        sleeping = false;
        if (active()) {
            ensureScheduled(fastNow);
        }
    }

    boolean isSleeping() {
        return sleeping;
    }

    boolean isScheduled() {
        return scheduled;
    }

    long tickCount() {
        return frameCount;
    }

    float phaseSec() {
        return (float) timeSec;
    }

    void setIdleSleepMs(long ms) {
        idleSleepMs = Math.max(100L, ms);
    }

    int countForHost(View host) {
        int n = 0;
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).host == host) n++;
        }
        return n;
    }

    void refresh() {
        if (active()) {
            wake(false);
        } else {
            sleeping = false;
            stop();
            touchDown = false;
            scrollGesture = false;
            touchPresence = 0f;
            scrollVel = 0f;
            scrollTilt = 0f;
            for (int i = 0; i < targets.size(); i++) {
                Entry e = targets.get(i);
                if (e.host.isAttachedToWindow()) e.onTick.run();
            }
        }
    }

    void onTouch(float rawX, float rawY, int actionMasked) {
        if (actionMasked == MotionEvent.ACTION_DOWN) {
            boolean snap = !touchDown && touchPresence < 0.05f;
            touchDown = true;
            scrollGesture = false;
            downX = rawX;
            downY = rawY;
            targetX = rawX;
            targetY = rawY;
            if (snap) {
                smoothX = rawX;
                smoothY = rawY;
            }
            wake(true);
        } else if (actionMasked == MotionEvent.ACTION_MOVE) {
            if (!scrollGesture && Math.hypot(rawX - downX, rawY - downY) > 12f * ui.density) {
                scrollGesture = true;
            }
            targetX = rawX;
            targetY = rawY;
            wake(true);
        } else if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
            touchDown = false;
            scrollGesture = false;
            wake(true);
        }
    }

    void onScroll(int scrollY, int dy) {
        scrollGesture = true;
        float denomY = Math.max(1f, 300f * ui.density);
        float denomDy = Math.max(1f, 220f * ui.density);
        scrollPhase = scrollY / denomY;
        float next = scrollVel + dy / denomDy;
        if (next > 1f) next = 1f;
        else if (next < -1f) next = -1f;
        scrollVel = next;
        wake(true);
    }

    float scrollPhase() {
        return scrollPhase;
    }

    void register(View host, Runnable onTick) {
        if (host == null || onTick == null) return;
        for (int i = 0; i < targets.size(); i++) {
            Entry e = targets.get(i);
            if (e.host == host && e.onTick == onTick) {
                if (!sleeping) ensureScheduled(false);
                return;
            }
        }
        targets.add(new Entry(host, onTick));
        wake(false);
    }

    void unregister(View host) {
        for (int i = targets.size() - 1; i >= 0; i--) {
            if (targets.get(i).host == host) targets.remove(i);
        }
        if (targets.isEmpty()) stop();
    }

    void unregister(View host, Runnable onTick) {
        for (int i = targets.size() - 1; i >= 0; i--) {
            Entry e = targets.get(i);
            if (e.host == host && e.onTick == onTick) targets.remove(i);
        }
        if (targets.isEmpty()) stop();
    }

    private void ensureScheduled(boolean fastNow) {
        if (!active()) return;
        if (!scheduled) {
            scheduled = true;
            Choreographer.getInstance().postFrameCallback(frame);
        }
    }

    private void stop() {
        if (scheduled) {
            Choreographer.getInstance().removeFrameCallback(frame);
            scheduled = false;
        }
        lastNs = 0;
    }

    private void step(long now) {
        scheduled = false;
        if (!active()) {
            lastNs = 0;
            return;
        }
        double dt = lastNs == 0 ? 1.0 / 60.0 : Math.min(1.0 / 30.0, Math.max(0.0, (now - lastNs) * 1e-9));
        lastNs = now;

        float pTarget = (touchDown && !scrollGesture) ? 1f : 0f;
        float pRate = touchDown ? 7f : 2.6f;
        float pBlend = Math.min(1f, (float) dt * pRate);
        touchPresence += (pTarget - touchPresence) * pBlend;
        if (pTarget == 0f && touchPresence < 0.004f) touchPresence = 0f;

        float tRate = touchDown ? 10f : 4f;
        float tBlend = Math.min(1f, (float) dt * tRate);
        smoothX += (targetX - smoothX) * tBlend;
        smoothY += (targetY - smoothY) * tBlend;

        scrollVel *= (float) Math.exp(-dt * 4.2);
        if (Math.abs(scrollVel) < 0.003f) scrollVel = 0f;
        float tiltTarget = clamp(scrollVel * 0.24f, -0.24f, 0.24f);
        float tiltBlend = Math.min(1f, (float) dt * 4.5f);
        scrollTilt += (tiltTarget - scrollTilt) * tiltBlend;
        if (scrollVel == 0f && Math.abs(scrollTilt) < 0.002f) scrollTilt = 0f;

        boolean fast = (touchDown && !scrollGesture) || touchPresence > 0.02f
                || Math.abs(scrollVel) > 0.015f || Math.abs(scrollTilt) > 0.008f;
        long nowMs = SystemClock.uptimeMillis();
        if (fast) {
            lastActivityMs = nowMs;
            sleeping = false;
        }
        long idleMs = Math.max(0L, nowMs - lastActivityMs);
        if (!fast && idleMs >= idleSleepMs) {
            sleeping = true;
            lastNs = 0;
            return;
        }

        float easeWindow = Math.min(SLEEP_EASE_SEC, idleSleepMs * 0.00045f);
        float remainSec = Math.max(0f, (idleSleepMs - idleMs) * 0.001f);
        float speed = 1f;
        if (!fast && easeWindow > 0.05f && remainSec < easeWindow) {
            float u = remainSec / easeWindow;
            speed = 0.06f + 0.94f * u * u * (3f - 2f * u);
        }
        float stepDt = (float) (dt * speed);
        timeSec += stepDt;
        advanceWanderers(stepDt);
        updateField();

        boolean dispatched = false;
        for (int i = targets.size() - 1; i >= 0; i--) {
            Entry e = targets.get(i);
            View v = e.host;
            if (!v.isAttachedToWindow()) {
                targets.remove(i);
                continue;
            }
            if (!v.isShown() || v.getWidth() <= 0 || v.getHeight() <= 0) continue;
            e.onTick.run();
            dispatched = true;
        }
        if (dispatched) frameCount++;
        if (active() && !sleeping) {
            scheduled = true;
            Choreographer.getInstance().postFrameCallback(frame);
        }
    }

    /** Writes [p1x, p1y, p1Energy, p1Spread, p2x, p2y, p2Energy, glint] into out8 with zero allocations. */
    void sampleSurface(View host, float[] out8) {
        if (!ui.glass || !ValueAnimator.areAnimatorsEnabled()) {
            out8[0] = -0.38f;
            out8[1] = -0.46f;
            out8[2] = 0.28f;
            out8[3] = 1.0f;
            out8[4] = 0.42f;
            out8[5] = 0.36f;
            out8[6] = 0.16f;
            out8[7] = 0.0f;
            return;
        }
        int baseHash = (host == null ? 0 : System.identityHashCode(host)) ^ sessionSalt;
        float seedA = unitHash(mixHash(baseHash + 17)) * 6.2831853f;
        float seedB = unitHash(mixHash(baseHash + 131)) * 6.2831853f;
        float seedRate = 0.82f + unitHash(mixHash(baseHash + 409)) * 0.36f;
        float seedBias = (unitHash(mixHash(baseHash + 997)) - 0.5f) * 0.60f;
        double t = timeSec;

        float flowGlow = 0.25f;
        float prox2 = 0f;
        float ux = 0.5f, uy = 0.5f;
        boolean attached = host != null && host.isAttachedToWindow();
        if (attached) {
            host.getLocationOnScreen(loc);
            float hx = loc[0] + host.getWidth() * 0.5f;
            float hy = loc[1] + host.getHeight() * 0.5f;
            float vw = viewportW > 0 ? viewportW : Math.max(1, ui.c.getResources().getDisplayMetrics().widthPixels);
            float vh = viewportH > 0 ? viewportH : Math.max(1, ui.c.getResources().getDisplayMetrics().heightPixels);
            ux = (hx - viewportLeft) / vw;
            uy = (hy - viewportTop) / vh;

            float sumW = 0f, peakW = 0f;
            for (int i = 0; i < STREAM_COUNT; i++) {
                float sx = streamX[i] - ux;
                float sy = streamY[i] - uy;
                float d = (float) Math.hypot(sx, sy);
                float falloff = 1f / (1f + d * d * 2.2f);
                float prio = (i == 2) ? 1.18f : 1.0f;
                float w = streamGlow[i] * falloff * prio;
                sumW += w;
                if (w > peakW) peakW = w;
            }
            float rawGlow = Liquid.clamp((peakW * 0.78f + sumW * 0.18f - 0.22f) * 1.18f);
            flowGlow = rawGlow * rawGlow * (3f - 2f * rawGlow);
        }

        // Smooth polar-arc skylight reflection: zero origin singularity, zero 180-deg flip.
        float parallax = (uy - 0.5f) * 0.44f + (ux - 0.5f) * 0.16f;
        float sway1 = 0.22f * (float) Math.sin(t * 0.17 * seedRate + seedA)
                + 0.10f * (float) Math.sin(t * 0.31 + seedB);
        float theta1 = wCurAng[0] + seedBias + parallax + sway1 + scrollTilt;

        // Localized stationary touch nudge (disabled during scroll drags).
        if (attached && touchPresence > 0.01f) {
            float hx = loc[0] + host.getWidth() * 0.5f;
            float hy = loc[1] + host.getHeight() * 0.5f;
            float vx = smoothX - hx;
            float vy = smoothY - hy;
            float dist = (float) Math.hypot(vx, vy);
            float prox = 1f / (1f + dist / (160f * ui.density));
            prox2 = prox * prox;
            if (dist > 4f * ui.density) {
                float touchAng = (float) Math.atan2(vy, vx);
                float dAng = (float) Math.atan2(Math.sin(touchAng - theta1), Math.cos(touchAng - theta1));
                theta1 += clamp(dAng, -0.45f, 0.45f) * touchPresence * prox2 * 0.55f;
            }
        }

        float p1x = (float) Math.cos(theta1);
        float p1y = (float) Math.sin(theta1);
        float env1Raw = 0.50f + 0.30f * (float) Math.sin(t * 0.19 * seedRate + seedA)
                + 0.18f * (float) Math.sin(t * 0.31 + seedB * 1.5f);
        float env1 = WindowWave.ramp(env1Raw, 0.08f, 0.96f);
        float p1Energy = clamp(0.16f + 0.36f * env1 * (0.50f + 0.50f * wCurAmp[0])
                + 0.22f * flowGlow + 0.12f * Math.abs(scrollTilt) + 0.20f * touchPresence * prox2, 0f, 1f);
        float p1Spread = clamp(wCurSpread[0] + 0.12f * (float) Math.sin(t * 0.23 + seedB), 0.80f, 1.32f);

        // Soft opposing cool bounce light drifting calmly relative to theta1 + PI.
        float theta2 = theta1 + (float) Math.PI + wCurAng[1]
                + 0.28f * (float) Math.sin(t * 0.13 * seedRate + seedB);
        float p2x = (float) Math.cos(theta2);
        float p2y = (float) Math.sin(theta2);
        float env2Raw = 0.45f + 0.34f * (float) Math.sin(t * 0.16 * seedRate + seedB + 1.8f)
                + 0.18f * (float) Math.cos(t * 0.29 + seedA);
        float p2Energy = clamp(WindowWave.ramp(env2Raw, 0.14f, 0.94f)
                * (0.40f + 0.60f * wCurAmp[1]) * 0.72f, 0f, 1f);

        // Restrained staggered micro-glint: calm and rare, never strobing while scrolling.
        float gRaw = 0.52f * (float) Math.sin(t * 0.23 * seedRate + seedA * 1.4f)
                + 0.48f * (float) Math.sin(t * 0.37 + seedB * 1.9f);
        float glint = Math.max(WindowWave.ramp(gRaw, 0.62f, 0.96f) * 0.58f, touchPresence * prox2 * 0.45f);

        out8[0] = p1x;
        out8[1] = p1y;
        out8[2] = p1Energy;
        out8[3] = p1Spread;
        out8[4] = p2x;
        out8[5] = p2y;
        out8[6] = p2Energy;
        out8[7] = glint;
    }

    /** Writes [dirX, dirY, energy, proxOrGlow] into out4 with zero allocations. */
    void sample(View host, float[] out4) {
        sampleSurface(host, compat8);
        out4[0] = compat8[0];
        out4[1] = compat8[1];
        out4[2] = compat8[2];
        out4[3] = Math.max(compat8[6], compat8[7]);
    }

    static void attachSheen(Ui u, View v, int accent, float radiusDp) {
        if (v == null) return;
        detachSheen(v);
        if (!u.glass) return;
        AmbientSheen sheen = new AmbientSheen(u, v, accent, radiusDp);
        v.setTag(TAG_SHEEN, sheen);
        v.getOverlay().add(sheen);
        v.addOnAttachStateChangeListener(sheen);
        v.addOnLayoutChangeListener(sheen);
        if (v.getWidth() > 0 && v.getHeight() > 0) {
            sheen.setBounds(0, 0, v.getWidth(), v.getHeight());
        }
        if (v.isAttachedToWindow()) {
            u.light.register(v, sheen.tick);
        }
    }

    static void updateSheen(Ui u, View v, int accent, float radiusDp) {
        if (v == null) return;
        Object tag = v.getTag(TAG_SHEEN);
        if (!u.glass) {
            detachSheen(v);
            return;
        }
        if (tag instanceof AmbientSheen) {
            ((AmbientSheen) tag).update(accent, radiusDp);
        } else {
            attachSheen(u, v, accent, radiusDp);
        }
    }

    static void detachSheen(View v) {
        if (v == null) return;
        Object tag = v.getTag(TAG_SHEEN);
        if (tag instanceof AmbientSheen) {
            AmbientSheen sheen = (AmbientSheen) tag;
            v.removeOnAttachStateChangeListener(sheen);
            v.removeOnLayoutChangeListener(sheen);
            sheen.ui.light.unregister(v);
            v.getOverlay().remove(sheen);
            v.setTag(TAG_SHEEN, null);
        }
    }

    /** Resting ambient sheen overlay for Liquid buttons/pills so ButtonLens stays
     * deterministic while idle glass still breathes and tracks the fingertip. */
    static final class AmbientSheen extends Drawable
            implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        private final Ui ui;
        private final View host;
        private final Runnable tick;
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint oppPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint poolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix mat = new Matrix();
        private final float[] sample = new float[8];

        private RadialGradient rimGrad, oppGrad, glintGrad, poolGrad;
        private int accent;
        private float radiusPx;
        private int alpha = 255;

        AmbientSheen(Ui ui, View host, int accent, float radiusDp) {
            this.ui = ui;
            this.host = host;
            this.tick = () -> {
                if (this.host.getBackground() instanceof Liquid && this.host.getBackground().getLevel() > 6200) return;
                invalidateSelf();
            };
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, ui.density * 1.1f));
            oppPaint.setStyle(Paint.Style.STROKE);
            oppPaint.setStrokeWidth(Math.max(1f, ui.density * 0.95f));
            glintPaint.setStyle(Paint.Style.STROKE);
            glintPaint.setStrokeWidth(Math.max(1f, ui.density * 0.95f));
            poolPaint.setDither(true);
            update(accent, radiusDp);
        }

        void update(int nextAccent, float radiusDp) {
            accent = nextAccent;
            radiusPx = radiusDp > 0f ? ui.dp(radiusDp) : 0f;
            boolean dark = ui.dark;
            float[] stops = new float[]{0f, 0.30f, 0.64f, 1f};
            if (accent == 0) {
                rimGrad = new RadialGradient(0f, 0f, 1f,
                        dark ? new int[]{0xa0e4f4ff, 0x5492c6ff, 0x165a9ce8, 0x005a9ce8}
                             : new int[]{0xf0ffffff, 0x88c2e2ff, 0x2472b8f8, 0x0072b8f8},
                        stops, Shader.TileMode.CLAMP);
                oppGrad = new RadialGradient(0f, 0f, 1f,
                        dark ? new int[]{0x7068b4ff, 0x34508ae0, 0x0c3c68c0, 0x003c68c0}
                             : new int[]{0x746aa8ec, 0x3664a0e4, 0x0c5088d0, 0x005088d0},
                        stops, Shader.TileMode.CLAMP);
                glintGrad = new RadialGradient(0f, 0f, 1f,
                        dark ? new int[]{0xdcf2fbff, 0x60a4daff, 0x1460a4ff, 0x0060a4ff}
                             : new int[]{0xffffffff, 0x90c8eaff, 0x1c66b0ff, 0x0066b0ff},
                        stops, Shader.TileMode.CLAMP);
                poolGrad = new RadialGradient(0f, 0f, 1f,
                        dark ? new int[]{0x1888c8ff, 0x0958a2ee, 0x024286e0, 0x004286e0}
                             : new int[]{0x28ffffff, 0x1288c6ff, 0x0468b0ff, 0x0068b0ff},
                        stops, Shader.TileMode.CLAMP);
            } else {
                int rimHi = Ui.alpha(ui.mix(accent, Color.WHITE, dark ? 0.72f : 0.80f), dark ? 168 : 216);
                int rimMid = Ui.alpha(ui.mix(accent, Color.WHITE, 0.42f), dark ? 86 : 108);
                int rimTail = Ui.alpha(accent, dark ? 24 : 30);
                int oppCol = Ui.alpha(accent, dark ? 98 : 88);
                int glintHi = Ui.alpha(ui.mix(accent, Color.WHITE, dark ? 0.86f : 0.92f), dark ? 216 : 244);
                int poolCol = Ui.alpha(ui.mix(accent, Color.WHITE, dark ? 0.35f : 0.45f), dark ? 28 : 26);
                rimGrad = new RadialGradient(0f, 0f, 1f,
                        new int[]{rimHi, rimMid, rimTail, rimHi & 0x00ffffff},
                        stops, Shader.TileMode.CLAMP);
                oppGrad = new RadialGradient(0f, 0f, 1f,
                        new int[]{oppCol, Ui.alpha(accent, dark ? 44 : 40), Ui.alpha(accent, dark ? 12 : 10), oppCol & 0x00ffffff},
                        stops, Shader.TileMode.CLAMP);
                glintGrad = new RadialGradient(0f, 0f, 1f,
                        new int[]{glintHi, Ui.alpha(glintHi, dark ? 92 : 112), Ui.alpha(accent, dark ? 22 : 24), glintHi & 0x00ffffff},
                        stops, Shader.TileMode.CLAMP);
                poolGrad = new RadialGradient(0f, 0f, 1f,
                        new int[]{poolCol, Ui.alpha(poolCol, dark ? 14 : 12), Ui.alpha(poolCol, dark ? 4 : 3), poolCol & 0x00ffffff},
                        stops, Shader.TileMode.CLAMP);
            }
            rimPaint.setShader(rimGrad);
            oppPaint.setShader(oppGrad);
            glintPaint.setShader(glintGrad);
            poolPaint.setShader(poolGrad);
            invalidateSelf();
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0 || !ui.glass || !host.isEnabled() || !ValueAnimator.areAnimatorsEnabled()) return;
            float pressGlow = (host.getBackground() instanceof Liquid)
                    ? host.getBackground().getLevel() * 0.0001f : 0f;
            float vis = (1f - Liquid.clamp(pressGlow * 1.6f)) * host.getAlpha() * (alpha / 255f);
            if (vis <= 0.01f) return;

            ui.light.sampleSurface(host, sample);
            float p1x = sample[0], p1y = sample[1], p1Energy = sample[2], p1Spread = sample[3];
            float p2x = sample[4], p2y = sample[5], p2Energy = sample[6], glint = sample[7];
            float ang1 = (float) Math.toDegrees(Math.atan2(p1y, p1x)) + 90f;
            float ang2 = (float) Math.toDegrees(Math.atan2(p2y, p2x)) + 90f;

            float r = radiusPx > 0f ? Math.min(radiusPx, Math.min(w, h) * 0.5f) : Math.min(w, h) * 0.5f;
            float cx = b.left + w * 0.5f;
            float cy = b.top + h * 0.5f;
            float px = cx + p1x * w * 0.49f;
            float py = cy + p1y * h * 0.49f;
            float ox = cx + p2x * w * 0.49f;
            float oy = cy + p2y * h * 0.49f;

            mat.setScale(Math.max(w * 0.48f, h * 0.78f) * p1Spread, Math.max(h * 0.54f, 20f * ui.density));
            mat.postRotate(ang1);
            mat.postTranslate(cx + p1x * w * 0.40f, cy + p1y * h * 0.38f);
            poolGrad.setLocalMatrix(mat);
            poolPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.16f + 0.74f * p1Energy))));
            c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, poolPaint);

            float ri = rimPaint.getStrokeWidth() * 0.5f;
            mat.setScale(Math.max(w * 0.50f, h * 0.96f) * p1Spread, Math.max(h * 0.42f, 20f * ui.density));
            mat.postRotate(ang1);
            mat.postTranslate(px, py);
            rimGrad.setLocalMatrix(mat);
            rimPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.14f + 0.78f * p1Energy) * (ui.dark ? 0.86f : 0.94f))));
            float rr = Math.max(0f, r - ri);
            c.drawRoundRect(b.left + ri, b.top + ri, b.right - ri, b.bottom - ri, rr, rr, rimPaint);

            float oi = oppPaint.getStrokeWidth() * 0.5f;
            mat.setScale(Math.max(w * 0.46f, h * 0.86f), Math.max(h * 0.38f, 18f * ui.density));
            mat.postRotate(ang2);
            mat.postTranslate(ox, oy);
            oppGrad.setLocalMatrix(mat);
            oppPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.08f + 0.64f * p2Energy))));
            float or = Math.max(0f, r - oi);
            c.drawRoundRect(b.left + oi, b.top + oi, b.right - oi, b.bottom - oi, or, or, oppPaint);

            if (glint > 0.02f) {
                float gi = glintPaint.getStrokeWidth() * 0.5f;
                mat.setScale(Math.max(w * 0.24f, h * 0.48f), Math.max(h * 0.22f, 12f * ui.density));
                mat.postRotate(ang1);
                mat.postTranslate(px, py);
                glintGrad.setLocalMatrix(mat);
                glintPaint.setAlpha(Math.min(255, Math.round(255f * vis * glint * (ui.dark ? 0.72f : 0.78f))));
                float gr = Math.max(0f, r - gi);
                c.drawRoundRect(b.left + gi, b.top + gi, b.right - gi, b.bottom - gi, gr, gr, glintPaint);
            }
        }

        @Override public void onViewAttachedToWindow(View v) {
            if (v.getWidth() > 0 && v.getHeight() > 0) setBounds(0, 0, v.getWidth(), v.getHeight());
            ui.light.register(v, tick);
        }

        @Override public void onViewDetachedFromWindow(View v) {
            ui.light.unregister(v);
        }

        @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                             int ol, int ot, int or, int ob) {
            setBounds(0, 0, Math.max(0, r - l), Math.max(0, b - t));
        }

        @Override public void setAlpha(int a) {
            if (alpha != a) {
                alpha = a;
                invalidateSelf();
            }
        }

        @Override public int getAlpha() { return alpha; }
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
