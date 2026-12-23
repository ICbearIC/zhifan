package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/** Native counterpart of action-lens.js. Click delivery belongs entirely to Android. */
final class GlassPress implements View.OnTouchListener, View.OnAttachStateChangeListener {
    private static final int TAG = 0x7f09fb38;
    private static final LinearInterpolator LINEAR = new LinearInterpolator();
    private static final PathInterpolator OUT = new PathInterpolator(0, 0, .58f, 1);
    private static final PathInterpolator REBOUND = new PathInterpolator(.19f, .61f, .31f, 1);
    private static final int DOWN = 1, UP = 2, CANCEL = 3;
    private static final int RELEASE_MS = 300;
    private final View view;
    private final float density;
    private final int slop;
    private ValueAnimator clock;
    private boolean quiet, swell, active;
    private int pointer = -1, phase;
    private boolean forward, sweepForward;
    private float baseAlpha, lastAlpha, baseX, baseY;
    private float x = 1, y = 1, alpha = 1, initialX, initialY, initialAlpha;
    private float previousTime, clickX = Float.NaN;
    private float downX, downY, pullX, pullY, releaseX, releaseY, sweep, light, baseZ;
    private float contactX, contactY, releaseLight;
    private Spring pressure, focus;
    private ButtonLens.Light lighting;
    private Actions actions;

    static void attach(View v, Runnable click) { bind(v, click, false, false); }
    static void quiet(View v, Runnable click) { bind(v, click, true, false); }
    static void swell(View v, Runnable click) { bind(v, click, false, true); }

    private static void bind(View v, Runnable click, boolean quiet, boolean swell) {
        GlassPress effect = of(v);
        if (effect.quiet != quiet || effect.swell != swell) effect.reset();
        effect.quiet = quiet;
        effect.swell = swell;
        v.setStateListAnimator(null);
        v.setOnTouchListener(effect);
        v.setOnClickListener(button -> {
            if (click == null) return;
            if (effect.actions == null || !ValueAnimator.areAnimatorsEnabled()) click.run();
            else effect.actions.commit(effect, click);
        });
        v.setFocusable(true);
    }

    private static GlassPress of(View v) {
        Object tag = v.getTag(TAG);
        if (tag instanceof GlassPress) return (GlassPress) tag;
        GlassPress effect = new GlassPress(v);
        v.setTag(TAG, effect);
        return effect;
    }

    private GlassPress(View v) {
        view = v;
        density = v.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
        v.addOnAttachStateChangeListener(this);
    }

    /** Only a click that synchronously replaces the practice footer can transfer
     * its impulse. Scrolling, option selection, swipes and re-layout never do. */
    static final class Actions {
        private final FrameLayout host;
        private final Ui ui;
        private View target;
        private ValueAnimator wake;
        boolean transferring;

        Actions(FrameLayout root, Ui ui) { host = root; this.ui = ui; }
        void clear() {
            target = null;
            if (wake != null) wake.cancel();
        }
        void add(View button, View destination, boolean forward) {
            if (!(button.getBackground() instanceof Liquid)) return;
            GlassPress effect = of(button);
            effect.actions = this;
            effect.forward = forward;
            target = destination;
        }
        private void commit(GlassPress old, Runnable click) {
            View v = old.view;
            int[] origin = new int[2];
            v.getLocationOnScreen(origin);
            int w = Math.round(v.getWidth() * v.getScaleX());
            int h = Math.round(v.getHeight() * v.getScaleY());
            float contact = Float.isNaN(old.clickX) ? origin[0] + w * .5f : old.clickX;
            // Capture before click.run() detaches and resets the old control.
            final float glint = old.swell && old.focus != null && !Float.isNaN(old.clickX)
                    ? origin[0] + (float)old.focus.x : contact;
            ButtonLens.Light lighting = old.lighting != null ? old.lighting : new ButtonLens.Light();
            double lift = old.pressure == null ? .65 : old.pressure.x;
            double velocity = old.pressure == null ? 0 : old.pressure.v;
            float driftX = old.pullX, driftY = old.pullY;
            float y = old.swell ? old.contactY : h*.5f;
            old.clickX = Float.NaN;
            transferring = true;
            try { click.run(); } finally { transferring = false; }
            if (!host.isAttachedToWindow() || v.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) return;
            // With no incoming control (e.g. a multiple-choice question), let
            // the outgoing rim finish, without covering the question or text.
            if (target == null) {
                illuminate(origin, w, h, glint, old.forward, lighting);
                return;
            }
            target.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View b, int l, int top, int r, int bottom,
                                                     int ol, int ot, int or, int ob) {
                    b.removeOnLayoutChangeListener(this);
                    if (b != target || !b.isEnabled() || !ValueAnimator.areAnimatorsEnabled()) return;
                    GlassPress fresh = of(b);
                    if (fresh.active || !(b.getBackground() instanceof Liquid)) return;
                    b.getLocationOnScreen(origin);
                    fresh.contactX = Math.max(0, Math.min(b.getWidth(), glint-origin[0]));
                    fresh.contactY = y;
                    if (fresh.focus != null) fresh.focus.snap(fresh.contactX);
                    b.getBackground().setHotspot(fresh.contactX, y);
                    fresh.lighting = lighting;
                    fresh.swell = true;
                    fresh.pressure = new Spring();
                    fresh.pressure.snap(lift);
                    fresh.pressure.v = velocity;
                    fresh.pullX = driftX;
                    fresh.pullY = driftY;
                    fresh.animate(UP, old.forward);
                }
            });
        }

        private void illuminate(int[] origin, int w, int h, float contact, boolean right, ButtonLens.Light lighting) {
            if (w <= 0 || h <= 0) return;
            Liquid rim = new Liquid(ui, ui.blue, Liquid.WAKE);
            int[] window = new int[2];
            host.getLocationOnScreen(window);
            host.getOverlay().add(rim);
            wake = ValueAnimator.ofFloat(0,1);
            wake.setInterpolator(LINEAR);
            wake.setDuration(RELEASE_MS);
            wake.addUpdateListener(a -> {
                if (!host.isAttachedToWindow()) {
                    a.cancel();
                    return;
                }
                int x = origin[0]-window[0], y = origin[1]-window[1];
                rim.setBounds(x,y,x+w,y+h);
                rim.setHotspot(contact-window[0],y+h*.5f);
                float t = a.getAnimatedFraction();
                rim.motion(0,0,t,right,0,lighting);
                rim.setLevel(Math.round(10000 * flash(t)));
            });
            wake.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    host.getOverlay().remove(rim);
                    if (a == wake) wake = null;
                }
            });
            wake.start();
        }
    }

    private static float mix(float a, float b, float t) { return a + t*(b-a); }

    private static float flash(float t) {
        return 1 - Liquid.smooth(t);
    }

    private void animate(int state) {
        animate(state, forward);
    }

    private void animate(int state, boolean right) {
        boolean incoming = !active && state == UP;
        if (!active) {
            active = true;
            baseAlpha = lastAlpha = view.getAlpha();
            baseX = view.getScaleX();
            baseY = view.getScaleY();
            baseZ = view.getTranslationZ();
        }
        if (clock == null) {
            clock = ValueAnimator.ofFloat(0f, 1f);
            clock.setInterpolator(LINEAR);
            clock.addUpdateListener(a -> step(a.getAnimatedFraction() * a.getDuration()));
        }
        clock.cancel();
        if (!quiet && pressure == null) pressure = new Spring();
        phase = state;
        sweepForward = state == UP && right;
        previousTime = 0;
        sweep = 0;
        releaseX = pullX;
        releaseY = pullY;
        releaseLight = light;
        if (!quiet) {
            if (state == DOWN) {
                // The contact has its own light even if UP arrives before vsync.
                light = .34f;
                apply();
            } else if (state == UP && swell) {
                // A normal tap keeps its velocity. Seed only the new control
                // when a click has already replaced the pressed view.
                if (incoming) {
                    if (pressure.x < .25) pressure.v = Math.max(pressure.v, 16);
                    light = releaseLight = .92f;
                    apply();
                } else {
                    pressure.v += 5.5 * (1 - Liquid.clamp((float)pressure.x));
                }
            }
        }
        initialX = x;
        initialY = y;
        initialAlpha = alpha;
        // One frame source for the CSS transform and the longer optical spring.
        // Stop as soon as both settle, including when Android slows animations.
        clock.setDuration(quiet ? state==DOWN ? 78 : state==UP ? 124 : 84 : 1200);
        clock.start();
    }

    private void step(float ms) {
        if (!view.isEnabled() || !ValueAnimator.areAnimatorsEnabled()) {
            reset();
            return;
        }
        if (quiet) {
            float f = OUT.getInterpolation(ms/clock.getDuration());
            float shrink = Math.min(.010f, 1.8f*density / Math.max(1,Math.max(view.getWidth(),view.getHeight())));
            x = y = mix(initialX, phase == DOWN ? 1-shrink : 1, f);
            alpha = mix(initialAlpha, phase == DOWN ? .86f : 1, f);
            apply();
            if (ms >= clock.getDuration() && phase != DOWN) active = false;
            return;
        }
        boolean down = phase == DOWN;
        double dt = Math.max(0,ms-previousTime)/1000d;
        boolean running = pressure.step(down ? 1 : 0, down ? 28 : phase == UP ? 23 : 30,
                down ? .72 : phase == UP ? .58 : .86, dt);
        if (focus != null) running |= focus.step(contactX, 48, .88, dt);
        if (down && lighting != null) running |= lighting.advance((float)dt);
        previousTime = ms;
        float force = Liquid.clamp((float)pressure.x);
        if (down) light = .34f + .66f*force;
        else {
            sweep = phase == UP ? Math.min(1,ms/RELEASE_MS) : 0;
            light = phase == UP ? Math.max(force, releaseLight*flash(sweep)) :
                    Math.max(force, releaseLight*flash(Math.min(1,ms/125)));
            float tail = phase == UP ? (float)(Math.cos(ms*.026)*Math.exp(-ms*.016)) :
                    1-OUT.getInterpolation(Math.min(1,ms/115));
            pullX = releaseX*tail;
            pullY = releaseY*tail;
            if (sweepForward) pullX += 3.2f*density*(float)Math.sin(sweep*Math.PI*1.45)*(1-sweep);
        }
        if (swell) {
            x = y = alpha = 1;
            apply();
            if ((!running && (down || ms >= RELEASE_MS)) || ms >= clock.getDuration()) {
                clock.cancel();
                if (phase != DOWN) reset();
            }
            return;
        }
        int duration = phase == UP ? 232 : 85;
        float t = Math.min(1, ms/duration);
        if (phase == UP) {
            // WAAPI applies easing before the keyframe offsets. Alpha has just
            // two samples and therefore interpolates over the entire sequence.
            float p = REBOUND.getInterpolation(t);
            if (p <= .34f) {
                x = mix(.956f,1.015f,p/.34f);
                y = mix(.865f,1.079f,p/.34f);
            } else if (p <= .64f) {
                x = mix(1.015f,.997f,(p-.34f)/.30f);
                y = mix(1.079f,.981f,(p-.34f)/.30f);
            } else {
                x = mix(.997f,1,(p-.64f)/.36f);
                y = mix(.981f,1,(p-.64f)/.36f);
            }
            alpha = mix(.81f,1,p);
        } else {
            float f = OUT.getInterpolation(t);
            x = mix(initialX, phase == DOWN ? .969f : 1, f);
            y = mix(initialY, phase == DOWN ? .906f : 1, f);
            alpha = mix(initialAlpha,1,f);
        }
        apply();
        if (t >= 1 && (!running || ms >= clock.getDuration())) {
            clock.cancel();
            if (phase != DOWN) reset();
        }
    }

    private void apply() {
        float push = quiet || pressure == null ? 0 : (float)pressure.x;
        if (!quiet) {
            Drawable lens = view.getBackground();
            if (lens instanceof Liquid) {
                if (focus != null) lens.setHotspot((float)focus.x,contactY);
                ((Liquid)lens).motion(pullX, pullY, sweep, sweepForward,push,lighting);
                view.setTranslationZ(baseZ - Math.min(2*density, view.getElevation()*.6f)*push);
            }
            if (lens != null) lens.setLevel(Math.round(Liquid.clamp(light)*10000));
        }
        if (swell) return; // The lens deforms, never the label or hit bounds.
        view.setScaleX(baseX * x * (1 + .008f*push));
        view.setScaleY(baseY * y * (1 + .030f*push));
        if (Math.abs(view.getAlpha() - lastAlpha) > .001f) baseAlpha = view.getAlpha();
        lastAlpha = baseAlpha * alpha;
        view.setAlpha(lastAlpha);
    }

    @Override public boolean onTouch(View v, MotionEvent event) {
        int action = event.getActionMasked();
        if (!v.isEnabled() || !ValueAnimator.areAnimatorsEnabled()) {
            reset();
            if (v.getBackground() instanceof Liquid) {
                boolean pressed = v.isEnabled() && (action == MotionEvent.ACTION_DOWN ||
                        action == MotionEvent.ACTION_MOVE && v.isPressed());
                if (pressed) v.getBackground().setHotspot(event.getX(), event.getY());
                v.getBackground().setLevel(pressed ? 5500 : 0);
            }
            return false;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            pointer = event.getPointerId(0);
            clickX = Float.NaN;
            downX = event.getRawX();
            downY = event.getRawY();
            pullX = pullY = 0;
            if (swell) {
                lighting = new ButtonLens.Light();
                if (focus == null) focus = new Spring();
                contactX = event.getX();
                contactY = event.getY();
                focus.snap(contactX);
            }
            if (!quiet && v.getBackground()!=null) v.getBackground().setHotspot(event.getX(), event.getY());
            animate(DOWN);
        } else if (pointer != -1) {
            int i = event.findPointerIndex(pointer);
            boolean cancel = i < 0 || action == MotionEvent.ACTION_CANCEL ||
                    (action == MotionEvent.ACTION_POINTER_UP && i == event.getActionIndex());
            if (!cancel && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
                float px = event.getX(i), py = event.getY(i);
                cancel = px < -slop || py < -slop || px >= v.getWidth()+slop || py >= v.getHeight()+slop;
                if (!cancel && !quiet && v.getBackground() instanceof Liquid && i == 0) {
                    contactX = px;
                    contactY = py;
                    pullX = 4*density*(float)Math.tanh((event.getRawX()-downX)/(24*density));
                    pullY = 1.8f*density*(float)Math.tanh((event.getRawY()-downY)/(16*density));
                    if (swell && !clock.isRunning() && action == MotionEvent.ACTION_MOVE) {
                        previousTime = 0;
                        clock.start();
                    }
                    apply();
                }
            }
            if (cancel || action == MotionEvent.ACTION_UP) {
                pointer = -1;
                if (!cancel) clickX = event.getRawX();
                animate(cancel ? CANCEL : UP);
            }
        }
        return false;
    }

    private void reset() {
        pointer = -1;
        clickX = Float.NaN;
        if (!active) {
            if (view.getBackground() instanceof Liquid) view.getBackground().setLevel(0);
            return;
        }
        clock.cancel();
        if (pressure != null) pressure.snap(0);
        lighting = null;
        light = sweep = pullX = pullY = 0;
        x = y = alpha = 1;
        apply();
        active = false;
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { reset(); }
}

