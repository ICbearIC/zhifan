package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.Switch;

/** Liquid Glass track and crystal-lens thumb drawables for native android.widget.Switch.
 * Shares GlassFinish's restrained asymmetric diagonal mirror rim and hollow translucent glass grammar
 * with zero per-frame allocations and full degradation when glass or animations are disabled. */
final class GlassSwitch {
    private static final float TRACK_W_DP = 62f;
    private static final float TRACK_H_DP = 32f;
    private static final float THUMB_W_DP = 31f;
    private static final float THUMB_H_DP = 30f;
    private static final int CHECK_MS = 280;
    private static final int PRESS_IN_MS = 135;
    private static final int PRESS_OUT_MS = 220;
    private static final float[] GAUSS_STOPS = new float[]{0f, 0.30f, 0.64f, 1f};
    private static final float[] RIM_STOPS = new float[]{0f, 0.13f, 0.24f, 0.33f, 0.48f, 0.62f, 0.74f, 0.88f, 1f};
    private static final float[] CURVE_STOPS = new float[]{0f, 0.19f, 0.28f, 0.44f, 0.59f, 0.68f, 0.78f, 1f};
    private static final LinearInterpolator LINEAR = new LinearInterpolator();

    private GlassSwitch() {}

    static void install(Ui u, Switch sw) {
        sw.setShowText(false);
        sw.setSplitTrack(false);
        sw.setThumbTintList(null);
        sw.setTrackTintList(null);

        if (!u.glass) {
            sw.setSwitchMinWidth(u.dp(52));
            int[][] states = {{android.R.attr.state_checked}, {}};
            GradientDrawable track = new GradientDrawable();
            track.setColor(new ColorStateList(states, new int[]{u.button, Ui.alpha(u.muted, u.dark ? 78 : 68)}));
            track.setStroke(Math.max(1, u.dp(1)), Ui.alpha(u.line, 180));
            track.setCornerRadius(u.dp(15));
            track.setSize(u.dp(52), u.dp(30));
            sw.setTrackDrawable(track);

            GradientDrawable thumb = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.WHITE, u.dark ? 0xffedf3fc : 0xfffcfdff, u.dark ? 0xffd5e1f2 : 0xffe6edf7});
            thumb.setShape(GradientDrawable.OVAL);
            thumb.setSize(u.dp(24), u.dp(24));
            sw.setThumbDrawable(new InsetDrawable(thumb, u.dp(3)));
            return;
        }

        sw.setSwitchMinWidth(u.dp(TRACK_W_DP));
        final Track track = new Track(u, sw);
        final Thumb thumb = new Thumb(u, sw);
        sw.setTrackDrawable(track);
        sw.setThumbDrawable(thumb);

        final Runnable lightTick = () -> {
            track.invalidateSelf();
            thumb.invalidateSelf();
        };
        View.OnAttachStateChangeListener listener = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                u.light.register(v, lightTick);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                u.light.unregister(v, lightTick);
                track.cancel();
                thumb.cancel();
            }
        };
        sw.addOnAttachStateChangeListener(listener);
        if (sw.isAttachedToWindow()) {
            u.light.register(sw, lightTick);
        }
    }

    private static boolean hasAttr(int[] stateSet, int attr) {
        if (stateSet == null) return false;
        for (int i = 0; i < stateSet.length; i++) {
            if (stateSet[i] == attr) return true;
        }
        return false;
    }

    /** Computes the end coordinate matching GlassFinish's 0.59 / 0.41 asymmetric diagonal angle. */
    private static LinearGradient diagShader(float left, float top, float w, float h, int[] colors, float[] stops) {
        float ax = 0.59f / Math.max(1f, w);
        float ay = 0.41f / Math.max(1f, h);
        float scale = 1f / (ax * ax + ay * ay);
        return new LinearGradient(left, top, left + ax * scale, top + ay * scale, colors, stops, Shader.TileMode.CLAMP);
    }

    static final class Track extends Drawable {
        private final Ui ui;
        private final Switch host;
        private final boolean dark;
        private final float d;

        private final Paint offFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint offShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint offRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint onFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint onCurve = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint onRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pressVeil = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liveRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final RectF rect = new RectF();
        private final Matrix liveMat = new Matrix();
        private final float[] sample = new float[4];
        private RadialGradient liveRimGrad;

        private boolean checked;
        private boolean pressed;
        private boolean enabled = true;
        private boolean initialized;
        private float checkFrac;
        private float pressFrac;
        private ValueAnimator checkAnim;
        private ValueAnimator pressAnim;
        private int opacity = 255;

        Track(Ui ui, Switch host) {
            this.ui = ui;
            this.host = host;
            this.dark = ui.dark;
            this.d = ui.density;
            this.checked = host.isChecked();
            this.checkFrac = checked ? 1f : 0f;

            offFill.setDither(true);
            onFill.setDither(true);

            offShadow.setStyle(Paint.Style.STROKE);
            offShadow.setStrokeWidth(Math.max(1f, d * 1.2f));
            offRim.setStyle(Paint.Style.STROKE);
            offRim.setStrokeWidth(Math.max(1f, d * (dark ? 0.95f : 1.05f)));
            onCurve.setStyle(Paint.Style.STROKE);
            onCurve.setStrokeWidth(Math.max(1f, d * 1.8f));
            onRim.setStyle(Paint.Style.STROKE);
            onRim.setStrokeWidth(Math.max(1f, d * 0.95f));
            liveRim.setStyle(Paint.Style.STROKE);
            liveRim.setStrokeWidth(Math.max(1f, d * 0.95f));

            pressVeil.setColor(dark ? 0xffb8dcff : Color.WHITE);
            liveRimGrad = new RadialGradient(0f, 0f, 1f,
                    dark ? new int[]{0xb0e8f6ff, 0x5c96c6f6, 0x18609ce8, 0x00609ce8}
                         : new int[]{0xd8ffffff, 0x70c4e2fa, 0x1e78b4ea, 0x0078b4ea},
                    GAUSS_STOPS, Shader.TileMode.CLAMP);
            liveRim.setShader(liveRimGrad);
        }

        void cancel() {
            if (checkAnim != null) { checkAnim.cancel(); checkAnim = null; }
            if (pressAnim != null) { pressAnim.cancel(); pressAnim = null; }
        }

        private void animateCheck(boolean next) {
            final float start = checkFrac;
            final float target = next ? 1f : 0f;
            if (checkAnim != null) { checkAnim.cancel(); checkAnim = null; }
            if (!initialized || !host.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
                checkFrac = target;
                invalidateSelf();
                return;
            }
            checkAnim = ValueAnimator.ofFloat(0f, 1f);
            checkAnim.setDuration(CHECK_MS);
            checkAnim.setInterpolator(LINEAR);
            checkAnim.addUpdateListener(a -> {
                float t = (Float) a.getAnimatedValue();
                checkFrac = start + (target - start) * ui.smooth.getInterpolation(t);
                invalidateSelf();
            });
            checkAnim.start();
        }

        private void animatePress(boolean next) {
            float target = next ? 1f : 0f;
            if (pressAnim != null) { pressAnim.cancel(); pressAnim = null; }
            if (!initialized || !host.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
                pressFrac = target;
                invalidateSelf();
                return;
            }
            pressAnim = ValueAnimator.ofFloat(pressFrac, target);
            pressAnim.setDuration(next ? PRESS_IN_MS : PRESS_OUT_MS);
            pressAnim.setInterpolator(ui.smooth);
            pressAnim.addUpdateListener(a -> {
                pressFrac = (Float) a.getAnimatedValue();
                invalidateSelf();
            });
            pressAnim.start();
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] stateSet) {
            boolean nextChecked = hasAttr(stateSet, android.R.attr.state_checked);
            boolean nextPressed = hasAttr(stateSet, android.R.attr.state_pressed);
            boolean nextEnabled = hasAttr(stateSet, android.R.attr.state_enabled);
            boolean changed = false;
            if (!initialized) {
                checked = nextChecked;
                pressed = nextPressed;
                enabled = nextEnabled;
                checkFrac = nextChecked ? 1f : 0f;
                pressFrac = nextPressed ? 1f : 0f;
                initialized = true;
                invalidateSelf();
                return true;
            }
            if (nextChecked != checked) {
                checked = nextChecked;
                animateCheck(nextChecked);
                changed = true;
            }
            if (nextPressed != pressed) {
                pressed = nextPressed;
                animatePress(nextPressed);
                changed = true;
            }
            if (nextEnabled != enabled) {
                enabled = nextEnabled;
                invalidateSelf();
                changed = true;
            }
            return changed;
        }

        @Override protected void onBoundsChange(Rect b) {
            super.onBoundsChange(b);
            if (b.isEmpty()) return;
            float l = b.left, t = b.top, bot = b.bottom;
            float w = b.width(), h = b.height(), rad = h * 0.5f;

            clipPath.reset();
            rect.set(b);
            clipPath.addRoundRect(rect, rad, rad, Path.Direction.CW);

            // OFF: clean hollow translucent glass trough
            offFill.setShader(new LinearGradient(l, t, l, bot,
                    dark ? new int[]{0x560b1018, 0x420f1520, 0x50141c28}
                         : new int[]{0x3c5c789c, 0x267490b2, 0x346682a4},
                    new float[]{0f, 0.50f, 1f}, Shader.TileMode.CLAMP));
            offShadow.setShader(new LinearGradient(l, t, l, bot,
                    dark ? new int[]{0x44000000, 0x12000000, 0x00000000}
                         : new int[]{0x32223854, 0x0e223854, 0x00223854},
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            offRim.setShader(diagShader(l, t, w, h,
                    dark ? new int[]{0x98ffffff, 0x7ce0eaf6, 0x4c9cb0c8, 0x327688a0, 0x2c6c7e96, 0x327688a0, 0x4c9cb0c8, 0x7ce0eaf6, 0x90ffffff}
                         : new int[]{0xffffffff, 0xe4ffffff, 0x8c6882a2, 0x6e506a8a, 0x62466080, 0x8c6882a2, 0x6e506a8a, 0xe8ffffff, 0xffffffff},
                    RIM_STOPS));

            // ON: restrained hollow-center translucent sapphire glass matching GlassFinish.CLEAR
            onFill.setShader(new LinearGradient(l, t, l, bot,
                    dark ? new int[]{0x8c2e92ff, 0x701670e2, 0x980c58c4}
                         : new int[]{0xa22488f6, 0x8a0c6ee2, 0xac065ad0},
                    new float[]{0f, 0.50f, 1f}, Shader.TileMode.CLAMP));
            onCurve.setShader(diagShader(l, t, w, h,
                    dark ? new int[]{0x14142640, 0x3ca8dcff, 0x104288d8, 0x2e5cb4ff, 0x14142640, 0x104288d8, 0x3ca8dcff, 0x14142640}
                         : new int[]{0x1c1e64c8, 0x6cffffff, 0x00ffffff, 0x2a3a92ff, 0x1c1e64c8, 0x00ffffff, 0x6cffffff, 0x1c1e64c8},
                    CURVE_STOPS));
            onRim.setShader(diagShader(l, t, w, h,
                    dark ? new int[]{0xc8e8f8ff, 0xa8dcf8ff, 0x7662bcff, 0x4e4a9ae8, 0x44529ce8, 0x4e4a9ae8, 0x7662bcff, 0xa4e2f8ff, 0xc0e8f8ff}
                         : new int[]{0xffffffff, 0xe4f4fcff, 0x98509cf0, 0x782a68be, 0x6c366eb8, 0x98509cf0, 0x782a68be, 0xe4f4fcff, 0xffffffff},
                    RIM_STOPS));
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            float alphaScale = (opacity / 255f) * (enabled ? 1f : 0.48f);
            if (alphaScale <= 0.004f) return;

            float w = b.width(), h = b.height(), rad = h * 0.5f;
            float offA = (1f - 0.85f * checkFrac) * alphaScale;
            float onA = checkFrac * alphaScale;

            // 1. Hollow recessed glass trough
            if (offA > 0.004f) {
                rect.set(b.left, b.top, b.right, b.bottom);
                offFill.setAlpha(Math.min(255, Math.round(255f * offA)));
                c.drawRoundRect(rect, rad, rad, offFill);

                float si = offShadow.getStrokeWidth() * 0.5f;
                rect.set(b.left + si, b.top + si, b.right - si, b.bottom - si);
                offShadow.setAlpha(Math.min(255, Math.round(255f * offA)));
                c.drawRoundRect(rect, Math.max(0f, rad - si), Math.max(0f, rad - si), offShadow);

                float ori = offRim.getStrokeWidth() * 0.5f;
                rect.set(b.left + ori, b.top + ori, b.right - ori, b.bottom - ori);
                offRim.setAlpha(Math.min(255, Math.round(255f * offA)));
                c.drawRoundRect(rect, Math.max(0f, rad - ori), Math.max(0f, rad - ori), offRim);
            }

            // 2. Smooth horizontal liquid sapphire flood clipped inside capsule
            if (onA > 0.004f) {
                int sc = c.save();
                c.clipPath(clipPath);
                float floodRight = b.left + w * (0.30f + 0.70f * checkFrac);
                rect.set(b.left, b.top, floodRight, b.bottom);
                onFill.setAlpha(Math.min(255, Math.round(255f * onA)));
                c.drawRoundRect(rect, rad, rad, onFill);
                c.restoreToCount(sc);

                float ci = onCurve.getStrokeWidth() * 0.5f;
                rect.set(b.left + ci, b.top + ci, b.right - ci, b.bottom - ci);
                onCurve.setAlpha(Math.min(255, Math.round(255f * onA)));
                c.drawRoundRect(rect, Math.max(0f, rad - ci), Math.max(0f, rad - ci), onCurve);

                float ri = onRim.getStrokeWidth() * 0.5f;
                rect.set(b.left + ri, b.top + ri, b.right - ri, b.bottom - ri);
                onRim.setAlpha(Math.min(255, Math.round(255f * onA)));
                c.drawRoundRect(rect, Math.max(0f, rad - ri), Math.max(0f, rad - ri), onRim);
            }

            // 3. Quiet press shimmer veil
            if (pressFrac > 0.004f) {
                rect.set(b.left, b.top, b.right, b.bottom);
                pressVeil.setAlpha(Math.min(255, Math.round(255f * alphaScale * 0.08f * pressFrac)));
                c.drawRoundRect(rect, rad, rad, pressVeil);
            }

            // 4. Restrained live GlassLight directional rim catchlight
            if (ui.glass && ui.light != null && ValueAnimator.areAnimatorsEnabled()) {
                ui.light.sample(host, sample);
                float dx = sample[0], dy = sample[1], energy = sample[2];
                float lri = liveRim.getStrokeWidth() * 0.5f;
                liveMat.setScale(Math.max(w * 0.48f, 24f * d), Math.max(h * 0.72f, 20f * d));
                liveMat.postTranslate(b.centerX() + dx * w * 0.46f, b.centerY() + dy * h * 0.46f);
                liveRimGrad.setLocalMatrix(liveMat);
                float strength = (dark ? 0.42f : 0.48f) + 0.14f * checkFrac;
                liveRim.setAlpha(Math.min(255, Math.round(255f * alphaScale * strength * (0.30f + 0.70f * energy))));
                rect.set(b.left + lri, b.top + lri, b.right - lri, b.bottom - lri);
                c.drawRoundRect(rect, Math.max(0f, rad - lri), Math.max(0f, rad - lri), liveRim);
            }
        }

        @Override public int getIntrinsicWidth() { return ui.dp(TRACK_W_DP); }
        @Override public int getIntrinsicHeight() { return ui.dp(TRACK_H_DP); }
        @Override public void setAlpha(int alpha) { opacity = Math.max(0, Math.min(255, alpha)); invalidateSelf(); }
        @Override public int getAlpha() { return opacity; }
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static final class Thumb extends Drawable {
        private final Ui ui;
        private final Switch host;
        private final boolean dark;
        private final float d;

        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pearlPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lensVeil = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerBevel = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liveRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pill = new RectF();
        private final Matrix mat = new Matrix();
        private final float[] sample = new float[4];

        private final RadialGradient shadowGrad;
        private final RadialGradient liveRimGrad;
        private LinearGradient pearlGrad;
        private LinearGradient innerBevelGrad;
        private LinearGradient rimGrad;
        private float lastW = -1f, lastH = -1f;

        private boolean checked;
        private boolean pressed;
        private boolean enabled = true;
        private boolean initialized;
        private float checkFrac;
        private float pressFrac;
        private float travelStretch;
        private float travelClear;
        private ValueAnimator travelAnim;
        private ValueAnimator pressAnim;
        private int opacity = 255;

        Thumb(Ui ui, Switch host) {
            this.ui = ui;
            this.host = host;
            this.dark = ui.dark;
            this.d = ui.density;
            this.checked = host.isChecked();
            this.checkFrac = checked ? 1f : 0f;

            shadowPaint.setDither(true);
            pearlPaint.setDither(true);

            innerBevel.setStyle(Paint.Style.STROKE);
            innerBevel.setStrokeWidth(Math.max(1f, d * 1.6f));
            rimPaint.setStyle(Paint.Style.STROKE);
            liveRim.setStyle(Paint.Style.STROKE);
            liveRim.setStrokeWidth(Math.max(1f, d * 0.95f));

            lensVeil.setColor(dark ? 0x1ad8eeff : 0x1cffffff);
            shadowGrad = new RadialGradient(0f, 0f, 1f,
                    dark ? new int[]{0x58000610, 0x2a000816, 0x0a000a1c, 0x00000000}
                         : new int[]{0x4a182c48, 0x22203652, 0x08263e5e, 0x00263e5e},
                    GAUSS_STOPS, Shader.TileMode.CLAMP);
            liveRimGrad = new RadialGradient(0f, 0f, 1f,
                    dark ? new int[]{0xbceaf6ff, 0x6298c8f4, 0x18609ce8, 0x00609ce8}
                         : new int[]{0xe0ffffff, 0x76c4e2fa, 0x1e78b4ea, 0x0078b4ea},
                    GAUSS_STOPS, Shader.TileMode.CLAMP);

            shadowPaint.setShader(shadowGrad);
            liveRim.setShader(liveRimGrad);
        }

        void cancel() {
            if (travelAnim != null) { travelAnim.cancel(); travelAnim = null; }
            if (pressAnim != null) { pressAnim.cancel(); pressAnim = null; }
            travelStretch = 0f;
            travelClear = 0f;
        }

        private void animateCheck(boolean next) {
            final float start = checkFrac;
            final float target = next ? 1f : 0f;
            if (travelAnim != null) { travelAnim.cancel(); travelAnim = null; }
            if (!initialized || !host.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
                checkFrac = target;
                travelStretch = 0f;
                travelClear = 0f;
                invalidateSelf();
                return;
            }
            travelAnim = ValueAnimator.ofFloat(0f, 1f);
            travelAnim.setDuration(CHECK_MS);
            travelAnim.setInterpolator(LINEAR);
            travelAnim.addUpdateListener(a -> {
                float t = (Float) a.getAnimatedValue();
                checkFrac = start + (target - start) * ui.smooth.getInterpolation(t);
                if (t < 0.65f) {
                    travelStretch = (float) Math.sin(Math.PI * (t / 0.65f));
                } else {
                    float u = (t - 0.65f) / 0.35f;
                    float w = (float) Math.sin(Math.PI * u) * (1f - u);
                    travelStretch = -0.22f * w;
                }
                travelClear = (float) Math.sin(Math.PI * Math.min(1f, t / 0.80f)) * 0.68f;
                invalidateSelf();
            });
            travelAnim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    travelStretch = 0f;
                    travelClear = 0f;
                    invalidateSelf();
                }
                @Override public void onAnimationCancel(Animator animation) {
                    travelStretch = 0f;
                    travelClear = 0f;
                }
            });
            travelAnim.start();
        }

        private void animatePress(boolean next) {
            float target = next ? 1f : 0f;
            if (pressAnim != null) { pressAnim.cancel(); pressAnim = null; }
            if (!initialized || !host.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
                pressFrac = target;
                invalidateSelf();
                return;
            }
            pressAnim = ValueAnimator.ofFloat(pressFrac, target);
            pressAnim.setDuration(next ? PRESS_IN_MS : PRESS_OUT_MS);
            pressAnim.setInterpolator(ui.smooth);
            pressAnim.addUpdateListener(a -> {
                pressFrac = (Float) a.getAnimatedValue();
                invalidateSelf();
            });
            pressAnim.start();
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] stateSet) {
            boolean nextChecked = hasAttr(stateSet, android.R.attr.state_checked);
            boolean nextPressed = hasAttr(stateSet, android.R.attr.state_pressed);
            boolean nextEnabled = hasAttr(stateSet, android.R.attr.state_enabled);
            boolean changed = false;
            if (!initialized) {
                checked = nextChecked;
                pressed = nextPressed;
                enabled = nextEnabled;
                checkFrac = nextChecked ? 1f : 0f;
                pressFrac = nextPressed ? 1f : 0f;
                travelStretch = 0f;
                travelClear = 0f;
                initialized = true;
                invalidateSelf();
                return true;
            }
            if (nextChecked != checked) {
                checked = nextChecked;
                animateCheck(nextChecked);
                changed = true;
            }
            if (nextPressed != pressed) {
                pressed = nextPressed;
                animatePress(nextPressed);
                changed = true;
            }
            if (nextEnabled != enabled) {
                enabled = nextEnabled;
                invalidateSelf();
                changed = true;
            }
            return changed;
        }

        private void ensureShaders(RectF r) {
            float w = r.width(), h = r.height();
            if (Math.abs(w - lastW) < 0.35f && Math.abs(h - lastH) < 0.35f
                    && pearlGrad != null && rimGrad != null && innerBevelGrad != null) return;
            lastW = w;
            lastH = h;
            pearlGrad = new LinearGradient(0f, r.top, 0f, r.bottom,
                    dark ? new int[]{0xedf4faff, 0xdbe8f2fc, 0xced8e7f7}
                         : new int[]{0xf6ffffff, 0xe8f8fbff, 0xe0eef5fc},
                    new float[]{0f, 0.50f, 1f}, Shader.TileMode.CLAMP);
            innerBevelGrad = diagShader(r.left, r.top, w, h,
                    dark ? new int[]{0x14141820, 0x40e8f0fa, 0x1298a8bc, 0x34c0cce0, 0x14141820, 0x1298a8bc, 0x40e8f0fa, 0x14141820}
                         : new int[]{0x384a6484, 0xc8ffffff, 0x00ffffff, 0x446c84a2, 0x384a6484, 0x00ffffff, 0xc8ffffff, 0x384a6484},
                    CURVE_STOPS);
            rimGrad = diagShader(r.left, r.top, w, h,
                    dark ? new int[]{0xf6fbfeff, 0xdcebf8ff, 0x6c90b6dc, 0x486e92bc, 0x406488b2, 0x486e92bc, 0x6c90b6dc, 0xd8eaf8ff, 0xf2fbfeff}
                         : new int[]{0xffffffff, 0xf6ffffff, 0x926e88a6, 0x74546e8e, 0x684a6484, 0x926e88a6, 0x74546e8e, 0xf2ffffff, 0xffffffff},
                    RIM_STOPS);
            pearlPaint.setShader(pearlGrad);
            innerBevel.setShader(innerBevelGrad);
            rimPaint.setShader(rimGrad);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            float alphaScale = (opacity / 255f) * (enabled ? 1f : 0.62f);
            if (alphaScale <= 0.004f) return;

            // Rest 25.6×23.6 dp -> press swell 29.6×26.8 dp; subtle horizontal stretch mid-toggle.
            float stretchX = Math.max(2.0f * pressFrac, 1.8f * Math.max(0f, travelStretch))
                    + (travelStretch < 0f ? travelStretch * 1.0f : 0f);
            float stretchY = 1.6f * pressFrac - 0.40f * Math.max(0f, travelStretch)
                    + (travelStretch < 0f ? -travelStretch * 1.4f : 0f);
            float ix = Math.max(0.7f, 2.7f - stretchX) * d;
            float iy = Math.max(1.5f, 3.2f - stretchY) * d;
            pill.set(b.left + ix, b.top + iy, b.right - ix, b.bottom - iy);
            float w = pill.width(), h = pill.height();
            if (w <= 1f || h <= 1f) return;
            float rad = h * 0.5f;
            float cx = pill.centerX(), cy = pill.centerY();
            float clearness = Liquid.clamp(Math.max(pressFrac, travelClear));

            ensureShaders(pill);

            // 1. Soft grounded contact shadow
            float shRx = w * (0.55f + 0.06f * clearness);
            float shRy = h * (0.56f + 0.08f * clearness);
            mat.setScale(shRx, shRy);
            mat.postTranslate(cx, cy + (1.4f + 0.5f * clearness) * d);
            shadowGrad.setLocalMatrix(mat);
            shadowPaint.setAlpha(Math.min(255, Math.round(255f * alphaScale * (0.88f + 0.12f * clearness))));
            c.drawRect(b.left - d * 2f, b.top - d, b.right + d * 2f, b.bottom + d * 3f, shadowPaint);

            // 2. Clean crystal pill body (opens to 18% hollow liquid lens on press/slide)
            float pearlAlpha = alphaScale * (1f - 0.82f * clearness);
            if (pearlAlpha > 0.004f) {
                pearlPaint.setAlpha(Math.min(255, Math.round(255f * pearlAlpha)));
                c.drawRoundRect(pill, rad, rad, pearlPaint);
            }

            // 3. Subtle clear glass coating veil while pressed or gliding
            if (clearness > 0.004f) {
                lensVeil.setAlpha(Math.min(255, Math.round(255f * alphaScale * clearness)));
                c.drawRoundRect(pill, rad, rad, lensVeil);
            }

            // 4. Subtle inner curved bevel (quiet at rest, sharper on hollow lens)
            float bi = innerBevel.getStrokeWidth() * 0.5f + 0.3f * d;
            float br = Math.max(0f, rad - bi);
            innerBevel.setAlpha(Math.min(255, Math.round(255f * alphaScale * (0.22f + 0.60f * clearness))));
            c.drawRoundRect(pill.left + bi, pill.top + bi, pill.right - bi, pill.bottom - bi, br, br, innerBevel);

            // 5. Razor-sharp asymmetric diagonal mirror rim (0.95 dp rest -> 1.25 dp lens)
            rimPaint.setStrokeWidth(Math.max(1f, d * (0.95f + 0.30f * clearness)));
            float ri = rimPaint.getStrokeWidth() * 0.5f;
            float rr = Math.max(0f, rad - ri);
            rimPaint.setAlpha(Math.min(255, Math.round(255f * alphaScale * (0.86f + 0.14f * clearness))));
            c.drawRoundRect(pill.left + ri, pill.top + ri, pill.right - ri, pill.bottom - ri, rr, rr, rimPaint);

            // Restrained live GlassLight directional rim catchlight
            if (ui.glass && ui.light != null && ValueAnimator.areAnimatorsEnabled()) {
                ui.light.sample(host, sample);
                float dx = sample[0], dy = sample[1], energy = sample[2];
                float lri = liveRim.getStrokeWidth() * 0.5f;
                float lrr = Math.max(0f, rad - lri);
                mat.setScale(w * 0.54f, h * 0.54f);
                mat.postTranslate(cx + dx * w * 0.44f, cy + dy * h * 0.44f);
                liveRimGrad.setLocalMatrix(mat);
                liveRim.setAlpha(Math.min(255, Math.round(255f * alphaScale * (0.24f + 0.34f * energy))));
                c.drawRoundRect(pill.left + lri, pill.top + lri, pill.right - lri, pill.bottom - lri, lrr, lrr, liveRim);
            }
        }

        @Override public int getIntrinsicWidth() { return ui.dp(THUMB_W_DP); }
        @Override public int getIntrinsicHeight() { return ui.dp(THUMB_H_DP); }
        @Override public void setAlpha(int alpha) { opacity = Math.max(0, Math.min(255, alpha)); invalidateSelf(); }
        @Override public int getAlpha() { return opacity; }
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
