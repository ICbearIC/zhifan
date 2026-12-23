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
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;

/** Shared dynamic tracking and breathing optical light controller for Liquid Glass surfaces.
 * Uses a single Choreographer tick (~30fps idle breath, 60fps while touching/scrolling),
 * visibility culling, and zero per-frame shader allocations. */
final class GlassLight {
    private static final int TAG_SHEEN = 0x7f09fb41;
    private static final long FAST_INTERVAL_NS = 32_000_000L;
    private static final long FAST_DELAY_MS = 32L;
    private static final long IDLE_INTERVAL_NS = 50_000_000L;
    private static final long IDLE_DELAY_MS = 50L;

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
    private boolean touchDown;
    private long lastNs;
    private long lastDispatchNs;
    private double timeSec;
    private float targetX, targetY, smoothX, smoothY;
    private float touchPresence;
    private float scrollPhase;
    private float scrollVel;
    private float breath = 0.5f;
    private float globalDirX = -0.34f;
    private float globalDirY = -0.44f;

    GlassLight(Ui ui) {
        this.ui = ui;
    }

    private boolean active() {
        return resumed && ui.glass && ValueAnimator.areAnimatorsEnabled() && !targets.isEmpty();
    }

    void setResumed(boolean on) {
        resumed = on;
        if (on) {
            ensureScheduled(false);
        } else {
            stop();
        }
    }

    void refresh() {
        if (active()) {
            ensureScheduled(false);
        } else {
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
            if (active()) ensureScheduled(true);
        } else if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
            touchDown = false;
            if (active()) ensureScheduled(true);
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
        if (active()) ensureScheduled(true);
    }

    float scrollPhase() {
        return scrollPhase;
    }

    void register(View host, Runnable onTick) {
        if (host == null || onTick == null) return;
        for (int i = 0; i < targets.size(); i++) {
            Entry e = targets.get(i);
            if (e.host == host && e.onTick == onTick) {
                ensureScheduled(false);
                return;
            }
        }
        targets.add(new Entry(host, onTick));
        ensureScheduled(false);
    }

    void unregister(View host) {
        for (int i = targets.size() - 1; i >= 0; i--) {
            if (targets.get(i).host == host) targets.remove(i);
        }
        if (targets.isEmpty()) stop();
    }

    private void ensureScheduled(boolean fastNow) {
        if (!active()) return;
        if (fastNow && scheduled) {
            Choreographer.getInstance().removeFrameCallback(frame);
            scheduled = false;
        }
        if (!scheduled) {
            scheduled = true;
            Choreographer.getInstance().postFrameCallbackDelayed(frame, fastNow ? FAST_DELAY_MS : IDLE_DELAY_MS);
        }
    }

    private void stop() {
        if (scheduled) {
            Choreographer.getInstance().removeFrameCallback(frame);
            scheduled = false;
        }
        lastNs = 0;
        lastDispatchNs = 0;
    }

    private void step(long now) {
        scheduled = false;
        if (!active()) {
            lastNs = 0;
            lastDispatchNs = 0;
            return;
        }
        double dt = lastNs == 0 ? 1.0 / 60.0 : Math.min(1.0 / 30.0, Math.max(0.0, (now - lastNs) * 1e-9));
        lastNs = now;
        timeSec += dt;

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

        breath = 0.5f + 0.5f * (float) Math.sin(timeSec * 1.42);
        float drift = (float) Math.cos(timeSec * 0.88 + 0.65);
        globalDirX = -0.34f + 0.30f * drift;
        globalDirY = -0.44f + 0.16f * (float) Math.sin(timeSec * 1.42 + 0.4) + scrollVel * 0.32f;

        boolean fast = touchDown || touchPresence > 0.02f || Math.abs(scrollVel) > 0.015f;
        long intervalNs = fast ? FAST_INTERVAL_NS : IDLE_INTERVAL_NS;
        if (now - lastDispatchNs >= intervalNs) {
            lastDispatchNs = now;
            for (int i = targets.size() - 1; i >= 0; i--) {
                Entry e = targets.get(i);
                View v = e.host;
                if (!v.isAttachedToWindow()) {
                    targets.remove(i);
                    continue;
                }
                if (!v.isShown() || v.getWidth() <= 0 || v.getHeight() <= 0) continue;
                e.onTick.run();
            }
        }
        if (active()) {
            scheduled = true;
            Choreographer.getInstance().postFrameCallbackDelayed(frame, fast ? FAST_DELAY_MS : IDLE_DELAY_MS);
        }
    }

    /** Writes [dirX, dirY, energy, prox] into out4 with zero allocations. */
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
        if (host != null && touchPresence > 0.01f && host.isAttachedToWindow()) {
            host.getLocationOnScreen(loc);
            float vx = smoothX - (loc[0] + host.getWidth() * 0.5f);
            float vy = smoothY - (loc[1] + host.getHeight() * 0.5f);
            float dist = (float) Math.hypot(vx, vy);
            prox = 1f / (1f + dist / (220f * ui.density));
            float norm = Math.max(dist, 32f * ui.density);
            float nx = vx / norm;
            float ny = vy / norm;
            float w = touchPresence * (0.28f + 0.72f * prox);
            dx = dx * (1f - w) + nx * w;
            dy = dy * (1f - w) + ny * w;
        }
        float len = (float) Math.hypot(dx, dy);
        if (len > 1f) {
            dx /= len;
            dy /= len;
        }
        float energy = Liquid.clamp(0.28f + 0.42f * breath + 0.30f * touchPresence * prox + 0.14f * Math.abs(scrollVel));
        out4[0] = dx;
        out4[1] = dy;
        out4[2] = energy;
        out4[3] = prox;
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
            update(accent, radiusDp);
        }

        void update(int nextAccent, float radiusDp) {
            accent = nextAccent;
            radiusPx = radiusDp > 0f ? ui.dp(radiusDp) : 0f;
            boolean dark = ui.dark;
            int rimHi = accent == 0
                    ? (dark ? 0xb4eef5ff : 0xe6ffffff)
                    : Ui.alpha(ui.mix(accent, Color.WHITE, dark ? 0.72f : 0.80f), dark ? 192 : 228);
            int rimMid = accent == 0
                    ? (dark ? 0x38b8cce8 : 0x52dcecff)
                    : Ui.alpha(ui.mix(accent, Color.WHITE, 0.35f), dark ? 78 : 88);
            int oppCol = accent == 0
                    ? (dark ? 0x589ec4f0 : 0x7098c2f0)
                    : Ui.alpha(accent, dark ? 112 : 96);
            int poolCol = accent == 0
                    ? (dark ? 0x24dce8ff : 0x20ffffff)
                    : Ui.alpha(ui.mix(accent, Color.WHITE, dark ? 0.35f : 0.45f), dark ? 38 : 32);

            rimGrad = new RadialGradient(0f, 0f, 1f,
                    new int[]{rimHi, rimMid, rimHi & 0x00ffffff},
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);
            oppGrad = new RadialGradient(0f, 0f, 1f,
                    new int[]{oppCol, oppCol & 0x00ffffff},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
            poolGrad = new RadialGradient(0f, 0f, 1f,
                    new int[]{poolCol, poolCol & 0x00ffffff},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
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

            if (accent != 0) {
                mat.setScale(Math.max(w * 0.42f, h * 0.65f), Math.max(h * 0.55f, 20f * ui.density));
                mat.postTranslate(w * 0.5f + dirX * w * 0.34f, h * 0.5f + dirY * h * 0.30f);
                poolGrad.setLocalMatrix(mat);
                poolPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.45f + 0.55f * energy))));
                c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, poolPaint);
            }

            float ri = rimPaint.getStrokeWidth() * 0.5f;
            mat.setScale(Math.max(w * 0.44f, h * 0.85f), Math.max(h * 0.58f, 22f * ui.density));
            mat.postTranslate(px, py);
            rimGrad.setLocalMatrix(mat);
            rimPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.40f + 0.60f * energy) * (ui.dark ? 0.82f : 0.95f))));
            float rr = Math.max(0f, r - ri);
            c.drawRoundRect(b.left + ri, b.top + ri, b.right - ri, b.bottom - ri, rr, rr, rimPaint);

            float oi = oppPaint.getStrokeWidth() * 0.5f;
            mat.setScale(Math.max(w * 0.38f, h * 0.72f), Math.max(h * 0.50f, 18f * ui.density));
            mat.postTranslate(ox, oy);
            oppGrad.setLocalMatrix(mat);
            oppPaint.setAlpha(Math.min(255, Math.round(255f * vis * (0.40f + 0.60f * energy) * 0.58f)));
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
