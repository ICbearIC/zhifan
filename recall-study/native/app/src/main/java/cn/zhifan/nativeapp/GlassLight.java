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
    private final Choreographer.FrameCallback frame = this::step;

    private boolean resumed = true;
    private boolean scheduled;
    private boolean sleeping;
    private boolean touchDown;
    private long idleSleepMs = DEFAULT_IDLE_SLEEP_MS;
    private long lastActivityMs = SystemClock.uptimeMillis();
    private long frameCount;
    private long lastNs;
    private double timeSec;
    private float targetX, targetY, smoothX, smoothY;
    private float touchPresence;
    private float scrollPhase;
    private float scrollVel;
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
        updateField();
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
        float scrollNorm = (float) Math.sin(scrollPhase * 0.45f) * 0.045f;
        breath1 = softBreath(p * 0.65);
        breath2 = softBreath(p * 0.65 - 1.55);
        breath3 = softBreath(p * 0.65 - 0.78);
        breath = breath1;
        globalDirX = -0.22f + 0.28f * (float) Math.sin(p * 0.40);
        globalDirY = -0.34f + 0.14f * (float) Math.cos(p * 0.40) + scrollVel * 0.26f;

        streamX[0] = 0.80f + 0.09f * (float) Math.sin(p * 0.40);
        streamY[0] = 0.17f + 0.05f * (float) Math.cos(p * 0.34) + scrollNorm * 0.40f;
        streamGlow[0] = 0.44f + 0.56f * breath1;

        streamX[1] = 0.18f + 0.10f * (float) Math.cos(p * 0.36 + 0.8);
        streamY[1] = 0.50f + 0.06f * (float) Math.sin(p * 0.32 + 1.1) - scrollNorm * 0.50f;
        streamGlow[1] = 0.40f + 0.60f * breath2;

        streamX[2] = 0.50f + 0.26f * (float) Math.sin(p * 0.40 - 0.9);
        streamY[2] = 0.38f + 0.14f * (float) Math.cos(p * 0.34 - 0.4) + scrollNorm * 0.65f;
        streamGlow[2] = 0.48f + 0.52f * breath3;

        streamX[3] = 0.46f + 0.18f * (float) Math.sin(p * 0.32 - 2.1);
        streamY[3] = 0.86f + 0.04f * (float) Math.cos(p * 0.30 - 1.2) + scrollNorm * 0.30f;
        streamGlow[3] = 0.42f + 0.58f * softBreath(p * 0.65 - 2.35);
    }

    private boolean active() {
        return resumed && ui.glass && ValueAnimator.areAnimatorsEnabled() && !targets.isEmpty();
    }

    void setResumed(boolean on) {
        resumed = on;
        if (on) {
            wake(false);
        } else {
            sleeping = false;
            stop();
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
            touchPresence = 0f;
            scrollVel = 0f;
            for (int i = 0; i < targets.size(); i++) {
                Entry e = targets.get(i);
                if (e.host.isAttachedToWindow()) e.onTick.run();
            }
        }
    }

    void onTouch(float rawX, float rawY, int actionMasked) {
        if (actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_MOVE) {
            boolean snap = !touchDown && touchPresence < 0.05f;
            touchDown = true;
            targetX = rawX;
            targetY = rawY;
            if (snap) {
                smoothX = rawX;
                smoothY = rawY;
            }
            wake(true);
        } else if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
            touchDown = false;
            wake(true);
        }
    }

    void onScroll(int scrollY, int dy) {
        float denomY = Math.max(1f, 300f * ui.density);
        float denomDy = Math.max(1f, 110f * ui.density);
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

        float pTarget = touchDown ? 1f : 0f;
        float pRate = touchDown ? 15f : 3.2f;
        float pBlend = Math.min(1f, (float) dt * pRate);
        touchPresence += (pTarget - touchPresence) * pBlend;
        if (!touchDown && touchPresence < 0.004f) touchPresence = 0f;

        float tRate = touchDown ? 20f : 6f;
        float tBlend = Math.min(1f, (float) dt * tRate);
        smoothX += (targetX - smoothX) * tBlend;
        smoothY += (targetY - smoothY) * tBlend;

        scrollVel *= (float) Math.exp(-dt * 6.2);
        if (Math.abs(scrollVel) < 0.003f) scrollVel = 0f;

        boolean fast = touchDown || touchPresence > 0.02f || Math.abs(scrollVel) > 0.015f;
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
        timeSec += dt * speed;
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

    /** Writes [dirX, dirY, energy, proxOrGlow] into out4 with zero allocations. */
    void sample(View host, float[] out4) {
        if (!ui.glass || !ValueAnimator.areAnimatorsEnabled()) {
            out4[0] = -0.38f;
            out4[1] = -0.46f;
            out4[2] = 0.30f;
            out4[3] = 0f;
            return;
        }
        float dx = globalDirX;
        float dy = globalDirY;
        float prox = 0f;
        float flowGlow = 0f;
        if (host != null && host.isAttachedToWindow()) {
            host.getLocationOnScreen(loc);
            float hx = loc[0] + host.getWidth() * 0.5f;
            float hy = loc[1] + host.getHeight() * 0.5f;
            float vw = viewportW > 0 ? viewportW : Math.max(1, ui.c.getResources().getDisplayMetrics().widthPixels);
            float vh = viewportH > 0 ? viewportH : Math.max(1, ui.c.getResources().getDisplayMetrics().heightPixels);
            float ux = (hx - viewportLeft) / vw;
            float uy = (hy - viewportTop) / vh;

            float sumX = 0f, sumY = 0f, sumW = 0f, peakW = 0f;
            for (int i = 0; i < STREAM_COUNT; i++) {
                float sx = streamX[i] - ux;
                float sy = streamY[i] - uy;
                float d = (float) Math.hypot(sx, sy);
                float falloff = 1f / (1f + d * d * 2.2f);
                float prio = (i == 2) ? 1.18f : 1.0f;
                float w = streamGlow[i] * falloff * prio;
                float inv = 1f / Math.max(d, 0.20f);
                sumX += sx * inv * w;
                sumY += sy * inv * w;
                sumW += w;
                if (w > peakW) peakW = w;
            }
            float flen = (float) Math.hypot(sumX, sumY);
            if (flen > 0.001f) {
                float mag = Math.min(1f, flen / Math.max(0.28f, sumW * 0.78f));
                float fdx = (sumX / flen) * mag;
                float fdy = (sumY / flen) * mag;
                dx = fdx * 0.78f + globalDirX * 0.22f;
                dy = fdy * 0.78f + (globalDirY - 0.08f) * 0.22f;
            }
            float rawGlow = Liquid.clamp((peakW * 0.78f + sumW * 0.18f - 0.24f) * 1.15f);
            flowGlow = rawGlow * rawGlow * (3f - 2f * rawGlow);

            if (touchPresence > 0.01f) {
                float vx = smoothX - hx;
                float vy = smoothY - hy;
                float dist = (float) Math.hypot(vx, vy);
                prox = 1f / (1f + dist / (220f * ui.density));
                float norm = Math.max(dist, 32f * ui.density);
                float nx = vx / norm;
                float ny = vy / norm;
                float w = touchPresence * (0.28f + 0.72f * prox);
                dx = dx * (1f - w) + nx * w;
                dy = dy * (1f - w) + ny * w;
            }
        }
        float len = (float) Math.hypot(dx, dy);
        if (len > 1f) {
            dx /= len;
            dy /= len;
        }
        float energy = host == null
                ? Liquid.clamp(0.30f + 0.36f * breath + 0.10f * Math.abs(scrollVel))
                : Liquid.clamp(0.22f + 0.54f * flowGlow + 0.10f * breath + 0.26f * touchPresence * prox + 0.10f * Math.abs(scrollVel));
        out4[0] = dx;
        out4[1] = dy;
        out4[2] = energy;
        out4[3] = Math.max(prox, flowGlow);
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
        private final Paint poolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix mat = new Matrix();
        private final float[] sample = new float[4];

        private RadialGradient rimGrad, oppGrad, poolGrad;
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
            rimPaint.setStrokeWidth(Math.max(1f, ui.density * 1.15f));
            oppPaint.setStyle(Paint.Style.STROKE);
            oppPaint.setStrokeWidth(Math.max(1f, ui.density * 1.0f));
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
                        dark ? new int[]{0xc4eef8ff, 0x7098ccff, 0x2068a8ff, 0x0068a8ff}
                             : new int[]{0xf2ffffff, 0x8cc6e6ff, 0x2878beff, 0x0078beff},
                        stops, Shader.TileMode.CLAMP);
                oppGrad = new RadialGradient(0f, 0f, 1f,
                        dark ? new int[]{0x6280c4ff, 0x2e5e9ee8, 0x0c4278c4, 0x004278c4}
                             : new int[]{0x6c82bcf4, 0x3282bcf4, 0x0c82bcf4, 0x0082bcf4},
                        stops, Shader.TileMode.CLAMP);
                poolGrad = new RadialGradient(0f, 0f, 1f,
                        dark ? new int[]{0x2090d0ff, 0x0d68b0ff, 0x034890e8, 0x004890e8}
                             : new int[]{0x2cffffff, 0x148ccaff, 0x056eb4ff, 0x006eb4ff},
                        stops, Shader.TileMode.CLAMP);
            } else {
                int rimHi = Ui.alpha(ui.mix(accent, Color.WHITE, dark ? 0.72f : 0.80f), dark ? 192 : 228);
                int rimMid = Ui.alpha(ui.mix(accent, Color.WHITE, 0.42f), dark ? 104 : 118);
                int rimTail = Ui.alpha(accent, dark ? 30 : 34);
                int oppCol = Ui.alpha(accent, dark ? 108 : 94);
                int poolCol = Ui.alpha(ui.mix(accent, Color.WHITE, dark ? 0.35f : 0.45f), dark ? 36 : 30);
                rimGrad = new RadialGradient(0f, 0f, 1f,
                        new int[]{rimHi, rimMid, rimTail, rimHi & 0x00ffffff},
                        stops, Shader.TileMode.CLAMP);
                oppGrad = new RadialGradient(0f, 0f, 1f,
                        new int[]{oppCol, Ui.alpha(accent, dark ? 52 : 44), Ui.alpha(accent, dark ? 14 : 12), oppCol & 0x00ffffff},
                        stops, Shader.TileMode.CLAMP);
                poolGrad = new RadialGradient(0f, 0f, 1f,
                        new int[]{poolCol, Ui.alpha(poolCol, dark ? 18 : 14), Ui.alpha(poolCol, dark ? 5 : 4), poolCol & 0x00ffffff},
                        stops, Shader.TileMode.CLAMP);
            }
            rimPaint.setShader(rimGrad);
            oppPaint.setShader(oppGrad);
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

            ui.light.sample(host, sample);
            float dirX = sample[0];
            float dirY = sample[1];
            float energy = sample[2];

            float r = radiusPx > 0f ? Math.min(radiusPx, Math.min(w, h) * 0.5f) : Math.min(w, h) * 0.5f;
            float px = w * 0.5f + dirX * w * 0.48f;
            float py = h * 0.5f + dirY * h * 0.48f;
            float ox = w - px;
            float oy = h - py;

            mat.setScale(Math.max(w * 0.52f, h * 0.82f), Math.max(h * 0.64f, 26f * ui.density));
            mat.postTranslate(w * 0.5f + dirX * w * 0.42f, h * 0.5f + dirY * h * 0.40f);
            poolGrad.setLocalMatrix(mat);
            poolPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.30f + 0.70f * energy))));
            c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, poolPaint);

            float ri = rimPaint.getStrokeWidth() * 0.5f;
            mat.setScale(Math.max(w * 0.52f, h * 0.96f), Math.max(h * 0.64f, 26f * ui.density));
            mat.postTranslate(px, py);
            rimGrad.setLocalMatrix(mat);
            rimPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.30f + 0.70f * energy) * (ui.dark ? 0.88f : 0.96f))));
            float rr = Math.max(0f, r - ri);
            c.drawRoundRect(b.left + ri, b.top + ri, b.right - ri, b.bottom - ri, rr, rr, rimPaint);

            float oi = oppPaint.getStrokeWidth() * 0.5f;
            mat.setScale(Math.max(w * 0.44f, h * 0.82f), Math.max(h * 0.56f, 22f * ui.density));
            mat.postTranslate(ox, oy);
            oppGrad.setLocalMatrix(mat);
            oppPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.30f + 0.70f * energy) * 0.66f)));
            float or = Math.max(0f, r - oi);
            c.drawRoundRect(b.left + oi, b.top + oi, b.right - oi, b.bottom - oi, or, or, oppPaint);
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
