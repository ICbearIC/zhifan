package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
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
    private final Paint divider = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Spring light = new Spring(), position = new Spring();
    private final ValueAnimator clock = ValueAnimator.ofFloat(0, 1);
    private final int inset;
    private float last, destination;
    private int pressed = -1, choice = -1;

    RatingBar(Ui ui, GlassPress.Actions actions, String[] labels, View[] faces, IntConsumer select) {
        super(ui.c);
        u = ui;
        inset = u.dp(4);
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
            cell.addView(faces[i], size, size);
            cell.addView(u.space(narrow ? 3 : 5));
            cell.addView(text, WRAP_CONTENT, WRAP_CONTENT);
            cell.setFocusable(true);
            cell.setOnClickListener(v -> {
                choice = index;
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
        divider.setAlpha(Math.round((u.dark ? 46 : 36)*cells.getAlpha()));
        float y = getHeight()*.5f;
        float half = u.dp(10);
        for (int i = 1; i < 3; i++) {
            float x = getWidth()*i/3f;
            c.drawLine(x, y-half, x, y+half, divider);
        }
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
            destination = center(i);
            float offset = (event.getX() - cell.getWidth()*.5f)*.19f;
            position.snap(inside(destination+offset));
            light.snap(.34);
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
        // The cells own touch input, so drive the decorative lens from the
        // same spring as the rail without adding an independent animator.
        if (u.glass) {
            lens.getBackground().setLevel(ValueAnimator.areAnimatorsEnabled()
                    ? Math.round(10000 * Liquid.clamp(p)) : 0);
        }
        indicator.setTranslationX((float) position.x);
        indicator.setAlpha(Math.max(0,Math.min(1,p)));
        indicator.setScaleX(.93f + .07f*p);
        indicator.setScaleY(.86f + .14f*p);
    }

    @Override protected void onDetachedFromWindow() {
        clock.cancel();
        pressed = -1;
        light.snap(0);
        indicator.setAlpha(0);
        super.onDetachedFromWindow();
    }
}

