package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** The moving bead means work is ongoing. Only collected batches fill the outer
 * ring. A separate, short-lived check belongs to the validated preview. */
final class GenerationMark extends View {
    private final Ui u;
    private final boolean ready;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tick = new Path();
    private final ValueAnimator clock = ValueAnimator.ofFloat(0, 1);
    private float processed;

    GenerationMark(Ui ui, boolean ready) {
        super(ui.c);
        u = ui;
        this.ready = ready;
        if (ready) setContentDescription("已生成，待检查");
        else setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        clock.setInterpolator(new LinearInterpolator());
        clock.setDuration(ready ? 420 : 1100);
        if (!ready) clock.setRepeatCount(ValueAnimator.INFINITE);
        clock.addUpdateListener(a -> invalidate());
    }

    void processed(int done, int total) {
        processed = (float) done / total;
        invalidate();
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (!visible) clock.cancel();
        else if (!clock.isStarted() && ValueAnimator.areAnimatorsEnabled() && (!ready || u.glass))
            clock.start();
    }

    @Override protected void onDetachedFromWindow() {
        clock.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        int ink = ready ? u.green : u.blue;
        boolean animate = clock.isRunning() && ValueAnimator.areAnimatorsEnabled();
        float ms = animate ? clock.getCurrentPlayTime() : 420;
        float merge = ready || !u.glass ? 1 : Liquid.smooth(ms / 330f);
        float scale = Math.min(getWidth(), getHeight()) / 48f;
        c.save();
        c.translate(getWidth() * .5f, getHeight() * .5f);
        c.scale(scale, scale);
        c.translate(-4 * (1 - merge), 0);
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(Ui.alpha(ink, u.dark ? 32 : 22));
        c.drawCircle(0, 0, 16, pen);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(2.5f);
        pen.setColor(Ui.alpha(ink, ready ? 145 : 62));
        c.drawCircle(0, 0, 16, pen);
        pen.setColor(ink);
        if (ready) {
            float t = Liquid.smooth((ms - 85) / 260);
            float first = Math.min(1, t / .36f), last = Math.max(0, (t - .36f) / .64f);
            tick.rewind();
            tick.moveTo(-8, 0);
            tick.lineTo(-8 + first * 5, first * 5);
            if (last > 0) tick.lineTo(-3 + last * 11, 5 - last * 11);
            pen.setStrokeWidth(3.6f);
            c.drawPath(tick, pen);
        } else {
            if (processed > 0) c.drawArc(-16, -16, 16, 16, -90, 360 * processed, false, pen);
            // A small droplet joins the rim and then runs along its inside.
            float spin = Math.max(0, ms - (u.glass ? 330 : 0)) * 360 / 1100;
            c.rotate(-25 + spin);
            float x = 24 - 13 * merge;
            if (merge > .12f && merge < .82f) {
                pen.setStrokeWidth(3f * Liquid.smooth((merge - .12f) / .35f));
                c.drawLine(16, 0, x, 0, pen);
            }
            pen.setStrokeWidth(2);
            if (merge > .5f) c.drawArc(-11, -11, 11, 11, 0, -120 * (merge - .5f), false, pen);
            pen.setStyle(Paint.Style.FILL);
            c.drawCircle(x, 0, 4 - 1.6f * merge, pen);
        }
        c.restore();
    }
}
