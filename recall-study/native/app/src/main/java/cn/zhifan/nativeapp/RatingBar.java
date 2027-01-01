package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A single surface with three native, equally sized actions. The moving lens is
 * decorative and cannot receive taps or change the grade under a moving finger. */
final class RatingBar extends FrameLayout {
    private final Ui u;
    private final LinearLayout cells;
    private final FrameLayout indicator;
    private final View lens;
    private final TextView[] labelViews;
    private final Paint divider = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix glowMat = new Matrix();
    private final Path pillPath = new Path();
    private final RectF pillRect = new RectF();
    private final RadialGradient[] toneGrads = new RadialGradient[3];
    private final int[] toneColors = new int[3];
    private final int[] tapLoc = new int[2];
    private final Runnable lightTick = this::invalidate;
    private final Spring light = new Spring(), position = new Spring();
    private final ValueAnimator clock = ValueAnimator.ofFloat(0, 1);
    private final int inset;
    private float last, destination;
    private float tapX = Float.NaN, tapY = Float.NaN;
    private int pressed = -1, activeCell = -1, choice = -1;

    RatingBar(Ui ui, GlassPress.Actions actions, String[] labels, View[] faces, IntConsumer select) {
        super(ui.c);
        u = ui;
        inset = u.dp(4);
        labelViews = new TextView[labels.length];
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setMotionEventSplittingEnabled(false);
        setMinimumHeight(u.dp(52));
        setBackground(u.glass ? new Liquid(u,u.surface,Liquid.CLEAR) : u.round(u.surface, 36));
        u.floatView(this, 5);
        divider.setStrokeWidth(Math.max(1, u.density * .65f));
        divider.setStrokeCap(Paint.Cap.ROUND);
        divider.setColor(Ui.alpha(u.ink, u.dark ? 46 : 36));

        toneColors[0] = u.dark ? 0xffff6b76 : 0xffe03e4d;
        toneColors[1] = u.dark ? 0xffffd854 : 0xffe69f00;
        toneColors[2] = u.dark ? 0xff44f0a0 : 0xff0fb86b;
        for (int i = 0; i < 3; i++) {
            int tc = toneColors[i];
            int core = u.mix(Color.WHITE, tc, u.dark ? .34f : .26f);
            toneGrads[i] = new RadialGradient(0f, 0f, 1f,
                    new int[]{Ui.alpha(core, u.dark ? 132 : 162), Ui.alpha(tc, u.dark ? 78 : 88), Ui.alpha(tc, 0)},
                    new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
        }
        pressGlow.setDither(true);

        // The outer glass continues the reveal gesture. The smaller lens
        // stays invisible until the learner touches a specific choice.
        indicator = new FrameLayout(u.c);
        indicator.setAlpha(0);
        indicator.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        indicator.setClipChildren(false);
        lens = new View(u.c);
        int accent = u.dark ? 0xff2b2c31 : u.soft;
        lens.setBackground(u.glass ? new Liquid(u, accent, Liquid.LENS) : u.round(u.soft, 36));
        indicator.addView(lens, MATCH_PARENT, MATCH_PARENT);
        addView(indicator, 0, 0);
        if (u.glass) {
            // callOnClick runs this synchronous handoff without replaying touch
            // events, click sounds or accessibility notifications.
            GlassPress.attach(lens, () -> select.accept(choice));
            lens.setClickable(false);
            lens.setFocusable(false);
            actions.add(lens, this, true);
        }
        cells = u.row();
        cells.setMotionEventSplittingEnabled(false);
        addView(cells, MATCH_PARENT, WRAP_CONTENT);
        boolean narrow = getResources().getConfiguration().screenWidthDp < 375;
        int size = u.dp(narrow ? 17 : 19);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            LinearLayout cell = u.row();
            cell.setGravity(Gravity.CENTER);
            cell.setMinimumHeight(u.dp(52));
            u.pad(cell, 2, 7, 2, 7);
            TextView text = u.text(labels[i], narrow ? 14 : 15, u.ink, false);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setGravity(Gravity.CENTER);
            labelViews[i] = text;
            cell.addView(faces[i], size, size);
            cell.addView(u.space(narrow ? 3 : 5));
            cell.addView(text, WRAP_CONTENT, WRAP_CONTENT);
            cell.setFocusable(true);
            cell.setOnClickListener(v -> {
                choice = index;
                v.getLocationOnScreen(tapLoc);
                tapX = tapLoc[0] + v.getWidth() * .5f;
                tapY = tapLoc[1] + v.getHeight() * .5f;
                if (u.glass) {
                    indicator.setTranslationX(center(index));
                    lens.callOnClick();
                } else select.accept(index);
            });
            cell.setOnTouchListener((v, event) -> touch(index, v, event));
            cells.addView(cell, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        }
        clock.setDuration(540);
        clock.setInterpolator(new LinearInterpolator());
        clock.addUpdateListener(a -> tick(a.getAnimatedFraction() * a.getDuration()));
    }

    float lastTapX() { return tapX; }
    float lastTapY() { return tapY; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (u.glass && u.light != null) u.light.register(this, lightTick);
    }

    @Override protected void onMeasure(int w, int h) {
        super.onMeasure(w, h);
        int width = Math.max(1, getMeasuredWidth() / 3 - 2*inset);
        int height = Math.max(1, getMeasuredHeight() - 2*inset);
        indicator.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        indicator.setTranslationY(inset);
        if (pressed < 0 && !clock.isRunning()) indicator.setTranslationX(center(1));
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h * .5f;
        if (u.glass && ValueAnimator.areAnimatorsEnabled() && u.light != null) {
            // Participates in the shared crystal acrylic internal lightguide (star glow & answer waves).
            u.light.drawReactiveGlass(c, this, 0f, 0f, w, h, r, 255, false, 1.26f);
        }
        divider.setAlpha(Math.round((u.dark ? 46 : 36)*cells.getAlpha()));
        float y = h*.5f;
        float half = u.dp(10);
        for (int i = 1; i < 3; i++) {
            float x = w*i/3f;
            c.drawLine(x, y-half, x, y+half, divider);
        }
    }

    @Override protected void dispatchDraw(Canvas c) {
        int count = getChildCount();
        long drawingTime = getDrawingTime();
        // Draw child 0 (indicator / Liquid.LENS), layer crisp translucent semantic glow OVER the
        // opaque lens body and strictly BEHIND child 1 (cells: icons & labels) so it pops cleanly.
        if (count > 0) drawChild(c, getChildAt(0), drawingTime);
        float p = Liquid.clamp((float) light.x);
        int w = getWidth(), h = getHeight();
        if (u.glass && ValueAnimator.areAnimatorsEnabled() && p > 0.01f
                && activeCell >= 0 && activeCell < toneGrads.length && w > 0 && h > 0) {
            float iw = indicator.getWidth(), ih = indicator.getHeight();
            if (iw > 1f && ih > 1f) {
                float sx = indicator.getScaleX(), sy = indicator.getScaleY();
                float gx = indicator.getTranslationX() + iw * .5f;
                float gy = indicator.getTranslationY() + ih * .5f;
                float hw = iw * .5f * sx, hh = ih * .5f * sy;
                int saved = c.save();
                pillRect.set(gx - hw, gy - hh, gx + hw, gy + hh);
                pillPath.rewind();
                pillPath.addRoundRect(pillRect, hh, hh, Path.Direction.CW);
                c.clipPath(pillPath);
                glowMat.setScale(hw * 1.15f, hh * 1.35f);
                glowMat.postTranslate(gx, gy);
                toneGrads[activeCell].setLocalMatrix(glowMat);
                pressGlow.setShader(toneGrads[activeCell]);
                pressGlow.setAlpha(Math.round(255f * p));
                c.drawRect(pillRect, pressGlow);
                c.restoreToCount(saved);
            }
        }
        for (int i = 1; i < count; i++) drawChild(c, getChildAt(i), drawingTime);
    }

    void revealLabels(){
        cells.setAlpha(0);
        cells.setTranslationY(u.dp(3));
        cells.animate().alpha(1).translationY(0).setDuration(200).setInterpolator(u.smooth)
                .setUpdateListener(a->invalidate()).start();
    }

    private float center(int i) {
        return (i + .5f) * getWidth() / 3f - indicator.getWidth() * .5f;
    }

    private boolean touch(int i, View cell, MotionEvent event) {
        int action = event.getActionMasked();
        boolean over = event.getX() >= 0 && event.getX() <= cell.getWidth()
                && event.getY() >= 0 && event.getY() <= cell.getHeight();
        if (action == MotionEvent.ACTION_DOWN) {
            pressed = i;
            activeCell = i;
            destination = center(i);
            float offset = (event.getX() - cell.getWidth()*.5f)*.19f;
            position.snap(inside(destination+offset));
            light.snap(.34);
            cell.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            update();
            run();
        } else if (pressed == i) {
            if (action == MotionEvent.ACTION_MOVE && over) {
                float offset = (event.getX() - cell.getWidth()*.5f)*.18f;
                destination = inside(center(i)+offset);
                if (!clock.isRunning()) run();
            } else if (!over || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                pressed = -1;
                destination = center(i);
                run();
            }
        }
        if (u.glass && pressed == i && over) {
            lens.getBackground().setHotspot(cell.getLeft() + event.getX() - indicator.getTranslationX(),
                    event.getY() - inset);
        }
        // Let Android decide whether release was inside the original hit area.
        return false;
    }

    private float inside(float x) {
        return Math.max(2*u.density, Math.min(getWidth()-indicator.getWidth()-2*u.density, x));
    }

    private void run() {
        clock.cancel();
        last = 0;
        if (u.glass && ValueAnimator.areAnimatorsEnabled()) clock.start();
        else {
            light.snap(pressed < 0 ? 0 : 1);
            position.snap(pressed < 0 ? destination : center(pressed));
            update();
        }
    }

    private void tick(float ms) {
        double dt = Math.max(0, ms-last)/1000d;
        last = ms;
        boolean lit = light.step(pressed < 0 ? 0 : 1, pressed < 0 ? 32 : 29, pressed < 0 ? 1 : .71, dt);
        boolean moving = position.step(destination, 36, .84, dt);
        update();
        if (!lit && !moving) clock.cancel();
    }

    private void update() {
        float p = (float) light.x;
        float clamped = Liquid.clamp(p);
        // The cells own touch input, so drive the decorative lens from the
        // same spring as the rail without adding an independent animator.
        if (u.glass) {
            lens.getBackground().setLevel(ValueAnimator.areAnimatorsEnabled()
                    ? Math.round(10000 * clamped) : 0);
        }
        indicator.setTranslationX((float) position.x);
        indicator.setAlpha(clamped);
        indicator.setScaleX(.93f + .07f*p);
        indicator.setScaleY(.86f + .14f*p);
        for (int i = 0; i < cells.getChildCount(); i++) {
            View child = cells.getChildAt(i);
            float k = (i == activeCell) ? clamped : 0f;
            float sc = 1f - 0.032f * k;
            child.setScaleX(sc);
            child.setScaleY(sc);
            if (i < labelViews.length && labelViews[i] != null && i < toneColors.length) {
                labelViews[i].setTextColor(k > 0.02f
                        ? u.mix(u.ink, toneColors[i], k * (u.dark ? 0.86f : 0.78f))
                        : u.ink);
            }
        }
        if (clamped <= 0.004f && pressed < 0) activeCell = -1;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        if (u.light != null) u.light.unregister(this, lightTick);
        clock.cancel();
        pressed = -1;
        activeCell = -1;
        light.snap(0);
        indicator.setAlpha(0);
        for (int i = 0; i < cells.getChildCount(); i++) {
            View child = cells.getChildAt(i);
            child.setScaleX(1f);
            child.setScaleY(1f);
            if (i < labelViews.length && labelViews[i] != null) labelViews[i].setTextColor(u.ink);
        }
        super.onDetachedFromWindow();
    }
}

