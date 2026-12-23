package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.IntConsumer;

/** Liquid Glass 24-hour time picker sheet matching DateSheet and GlassSheet styling. */
final class TimeSheet {
    private static final int VISIBLE_ROWS = 5;
    private static final int ROW_DP = 42;
    private static final int WHEEL_DP = VISIBLE_ROWS * ROW_DP;

    private TimeSheet() {}

    static void show(MainActivity a, Ui u, String title, int initialMinutes,
                     int[] presetMinutes, IntConsumer onPick) {
        int clamped = Math.max(0, Math.min(24 * 60 - 1, initialMinutes));
        int[] chosen = {clamped};

        Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = u.col();
        u.pad(card, 18, 18, 18, 18);

        LinearLayout header = u.row();
        LinearLayout titleCol = u.col();
        titleCol.addView(u.text(title, 18, u.ink, true));
        titleCol.addView(u.gap(4));
        TextView selectedLabel = u.text(formatSubtitle(chosen[0]), 13, u.blue, false);
        titleCol.addView(selectedLabel);
        u.weight(header, titleCol);

        FrameLayout closeBtn = new FrameLayout(a);
        closeBtn.setContentDescription("关闭");
        closeBtn.addView(u.icon("close", u.muted, 15),
                new FrameLayout.LayoutParams(u.dp(15), u.dp(15), Gravity.CENTER));
        Liquid.install(u, closeBtn, u.surface, Liquid.CLEAR_NEUTRAL, dlg::dismiss);
        header.addView(closeBtn, u.dp(34), u.dp(34));
        card.addView(header);

        WheelFrame[] frameRef = new WheelFrame[1];
        WheelColumn[] hourRef = new WheelColumn[1];
        WheelColumn[] minRef = new WheelColumn[1];
        TextView[] presetViews = presetMinutes == null ? new TextView[0] : new TextView[presetMinutes.length];

        Runnable syncUi = () -> {
            selectedLabel.setText(formatSubtitle(chosen[0]));
            if (presetMinutes == null) return;
            for (int i = 0; i < presetMinutes.length; i++) {
                TextView pill = presetViews[i];
                if (pill == null) continue;
                boolean active = presetMinutes[i] == chosen[0];
                pill.setSelected(active);
                pill.setTextColor(active ? u.blue : u.muted);
                Liquid.setAccent(u, pill, active ? u.blue : 0, 18);
                u.pad(pill, 4, 7, 4, 7);
            }
        };

        if (presetMinutes != null && presetMinutes.length > 0) {
            card.addView(u.gap(14));
            LinearLayout presetRow = u.row();
            presetRow.setClipChildren(false);
            for (int i = 0; i < presetMinutes.length; i++) {
                if (i > 0) presetRow.addView(u.space(8));
                final int preset = Math.max(0, Math.min(24 * 60 - 1, presetMinutes[i]));
                String text = Notifier.formatTime(preset);
                TextView pill = u.text(text, 14, u.muted, true);
                pill.setGravity(Gravity.CENTER);
                pill.setMinHeight(u.dp(38));
                Liquid.installAccent(u, pill, 0, 18, () -> {
                    chosen[0] = preset;
                    if (hourRef[0] != null) hourRef[0].setValue(preset / 60, true);
                    if (minRef[0] != null) minRef[0].setValue(preset % 60, true);
                    if (frameRef[0] != null) frameRef[0].pulse();
                    syncUi.run();
                });
                pill.setContentDescription("预设时间 " + text);
                presetViews[i] = pill;
                u.weight(presetRow, pill);
            }
            card.addView(presetRow);
        }

        card.addView(u.gap(16));

        WheelFrame wheelFrame = new WheelFrame(u);
        frameRef[0] = wheelFrame;
        LinearLayout columns = u.row();
        columns.setGravity(Gravity.CENTER);
        u.pad(columns, 12, 0, 12, 0);

        WheelColumn hourWheel = new WheelColumn(u, 24, "小时", chosen[0] / 60, h -> {
            chosen[0] = h * 60 + (chosen[0] % 60);
            wheelFrame.pulse();
            syncUi.run();
        });
        WheelColumn minWheel = new WheelColumn(u, 60, "分钟", chosen[0] % 60, m -> {
            chosen[0] = (chosen[0] / 60) * 60 + m;
            wheelFrame.pulse();
            syncUi.run();
        });
        hourRef[0] = hourWheel;
        minRef[0] = minWheel;

        TextView colon = u.text(":", 26, u.ink, true);
        colon.setGravity(Gravity.CENTER);
        colon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        columns.addView(hourWheel, new LinearLayout.LayoutParams(0, u.dp(WHEEL_DP), 1f));
        columns.addView(colon, new LinearLayout.LayoutParams(u.dp(28), u.dp(WHEEL_DP)));
        columns.addView(minWheel, new LinearLayout.LayoutParams(0, u.dp(WHEEL_DP), 1f));
        wheelFrame.addView(columns, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, u.dp(WHEEL_DP)));
        card.addView(wheelFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, u.dp(WHEEL_DP)));

        syncUi.run();
        card.addView(u.gap(16));

        LinearLayout footer = u.row();
        footer.setClipChildren(false);
        TextView cancel = u.button("取消", false, dlg::dismiss);
        TextView ok = u.clearButton("确定", () -> {
            int finalValue = hourWheel.currentValue() * 60 + minWheel.currentValue();
            dlg.dismiss();
            if (onPick != null) onPick.accept(finalValue);
        });
        u.weight(footer, cancel);
        footer.addView(u.space(10));
        u.weight(footer, ok);
        card.addView(footer);

        GlassSheet.present(dlg, u, card, true);
    }

    private static String formatSubtitle(int minuteOfDay) {
        return Notifier.formatTime(minuteOfDay) + " · " + Notifier.periodLabel(minuteOfDay);
    }

    /** Draws the shared Liquid Glass center selection capsule behind both columns. */
    private static final class WheelFrame extends FrameLayout {
        private final Ui ui;
        private final float rowH;
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint causticPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint specRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF capsule = new RectF();
        private final Matrix mat = new Matrix();
        private final LinearGradient selGrad, rimGrad;
        private final RadialGradient causticGrad, specGrad;
        private final Spring selectPop = new Spring();
        private final float[] lightSample = new float[4];
        private final Runnable lightTick = this::invalidate;
        private float ripplePhase = 1f;
        private boolean scheduled;
        private long lastFrame;
        private final android.view.Choreographer.FrameCallback advance = this::step;

        WheelFrame(Ui ui) {
            super(ui.c);
            this.ui = ui;
            this.rowH = ui.dp(ROW_DP);
            selectPop.snap(1);
            setWillNotDraw(false);
            if (!ui.glass) {
                View well = new View(ui.c);
                well.setBackground(ui.well(18, ui.blue));
                LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(ROW_DP), Gravity.CENTER_VERTICAL);
                lp.leftMargin = ui.dp(8);
                lp.rightMargin = ui.dp(8);
                addView(well, lp);
            }
            shadowPaint.setColor(ui.dark ? 0x36000000 : 0x142a4466);
            specRimPaint.setStyle(Paint.Style.STROKE);
            specRimPaint.setStrokeWidth(Math.max(1f, ui.density * 1.0f));
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, ui.density * 1.1f));

            selGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0x2860bcff, 0x0a267ae8, 0x1a48a8ff}
                            : new int[]{0x2e62bcff, 0x0e2686f5, 0x2048a4ff},
                    new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
            rimGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0xecefffff, 0x7654b0ff, 0x5c2c80e0, 0xc892d4ff}
                            : new int[]{0xffffffff, 0x7c469eff, 0x661e78e0, 0xecbce2ff},
                    new float[]{0f, .34f, .64f, 1f}, Shader.TileMode.CLAMP);
            causticGrad = new RadialGradient(0, 0, 1,
                    new int[]{ui.dark ? 0x285cb8ff : 0x2a389aff, 0},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
            specGrad = new RadialGradient(0, 0, 1,
                    new int[]{ui.dark ? 0xb4ffffff : 0xe6ffffff, 0},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
        }

        void pulse() {
            if (!ui.glass || !ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow()) {
                selectPop.snap(1);
                ripplePhase = 1f;
                return;
            }
            selectPop.x = .94;
            selectPop.v = 2.6;
            ripplePhase = 0f;
            if (!scheduled) {
                scheduled = true;
                lastFrame = 0;
                android.view.Choreographer.getInstance().postFrameCallback(advance);
            }
        }

        private void step(long now) {
            scheduled = false;
            if (!ui.glass || !ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow()) {
                selectPop.snap(1);
                ripplePhase = 1f;
                lastFrame = 0;
                invalidate();
                return;
            }
            double dt = lastFrame == 0 ? 1.0 / 60 : Math.min(1.0 / 30, Math.max(0, (now - lastFrame) * 1e-9));
            lastFrame = now;
            boolean popping = selectPop.step(1, 22, .48, dt);
            if (ripplePhase < 1f) ripplePhase = Math.min(1f, ripplePhase + (float) dt / .42f);
            invalidate();
            if (popping || ripplePhase < 1f) {
                scheduled = true;
                android.view.Choreographer.getInstance().postFrameCallback(advance);
            } else {
                lastFrame = 0;
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (!ui.glass) return;
            float w = getWidth();
            float h = getHeight();
            if (w <= 2f || h <= 2f) return;
            float padX = ui.dp(8);
            float top = (h - rowH) * .5f;
            float bottom = top + rowH;
            float r = rowH * .5f;
            capsule.set(padX, top, w - padX, bottom);
            float cw = capsule.width();
            float scaleY = (float) Math.max(.90, Math.min(1.08, selectPop.x));
            float rEnergy = ripplePhase < 1f
                    ? WindowWave.ramp(ripplePhase, 0f, .16f) * (1f - WindowWave.ramp(ripplePhase, .24f, 1f))
                    : 0f;

            int saved = c.save();
            if (scaleY != 1f) c.scale(1f, scaleY, w * .5f, h * .5f);

            ui.light.sample(this, lightSample);
            float ldx = lightSample[0], ldy = lightSample[1], energy = lightSample[2];
            float breathGain = .55f + .45f * energy;

            float dy = ui.density * 1.4f;
            c.drawRoundRect(padX, top + dy, w - padX, bottom + dy, r, r, shadowPaint);

            mat.setScale(cw, rowH);
            mat.postTranslate(padX, top);
            selGrad.setLocalMatrix(mat);
            fillPaint.setShader(selGrad);
            fillPaint.setAlpha(Math.min(255, Math.round(224 + 18 * energy + 23 * rEnergy)));
            c.drawRoundRect(capsule, r, r, fillPaint);

            mat.setScale(cw * .28f, rowH * .38f);
            mat.postTranslate(padX + cw * (.72f - ldx * .22f), top + rowH * (.88f - ldy * .16f));
            causticGrad.setLocalMatrix(mat);
            causticPaint.setShader(causticGrad);
            causticPaint.setAlpha(Math.min(255, Math.round((140 + 65 * breathGain) + 70 * rEnergy)));
            c.drawRoundRect(capsule, r, r, causticPaint);

            float sd = specRimPaint.getStrokeWidth() * .5f;
            mat.setScale(cw * .42f, rowH * .55f);
            mat.postTranslate(padX + cw * (.5f + ldx * .36f), top + rowH * (.5f + ldy * .46f));
            specGrad.setLocalMatrix(mat);
            specRimPaint.setShader(specGrad);
            specRimPaint.setAlpha(Math.min(255, Math.round((175 + 62 * breathGain) + 40 * rEnergy)));
            c.drawRoundRect(padX + sd, top + sd, w - padX - sd, bottom - sd, r - sd, r - sd, specRimPaint);

            mat.setScale(cw, rowH);
            mat.postTranslate(padX, top);
            rimGrad.setLocalMatrix(mat);
            rimPaint.setShader(rimGrad);
            rimPaint.setAlpha(Math.min(255, Math.round(176 + 32 * breathGain + 48 * rEnergy)));
            float rd = rimPaint.getStrokeWidth() * .5f;
            c.drawRoundRect(padX + rd, top + rd, w - padX - rd, bottom - rd, r - rd, r - rd, rimPaint);

            c.restoreToCount(saved);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (ui.glass && ui.light != null) ui.light.register(this, lightTick);
        }

        @Override protected void onDetachedFromWindow() {
            if (ui.light != null) ui.light.unregister(this);
            if (scheduled) {
                android.view.Choreographer.getInstance().removeFrameCallback(advance);
                scheduled = false;
            }
            lastFrame = 0;
            super.onDetachedFromWindow();
        }
    }

    /** Cyclic inertia wheel column with zero per-frame allocations. */
    private static final class WheelColumn extends View {
        private final Ui ui;
        private final int count;
        private final String unit;
        private final String[] labels;
        private final IntConsumer onChange;
        private final float rowH;
        private final int touchSlop;
        private final int minFlingVelocity;
        private final int maxFlingVelocity;
        private final OverScroller scroller;
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Typeface normalFace = Typeface.create("sans-serif", Typeface.NORMAL);
        private final Typeface boldFace = Typeface.create("sans-serif", Typeface.BOLD);

        private VelocityTracker tracker;
        private float scrollPx;
        private float downY, lastY;
        private boolean dragging;
        private boolean flinging;
        private int lastReported = -1;
        private final Runnable tick = this::stepScroll;

        WheelColumn(Ui ui, int count, String unit, int initial, IntConsumer onChange) {
            super(ui.c);
            this.ui = ui;
            this.count = count;
            this.unit = unit;
            this.onChange = onChange;
            this.rowH = ui.dp(ROW_DP);
            this.labels = new String[count];
            for (int i = 0; i < count; i++) {
                labels[i] = String.format(Locale.US, "%02d", i);
            }
            ViewConfiguration vc = ViewConfiguration.get(ui.c);
            touchSlop = vc.getScaledTouchSlop();
            minFlingVelocity = vc.getScaledMinimumFlingVelocity();
            maxFlingVelocity = vc.getScaledMaximumFlingVelocity();
            scroller = new OverScroller(ui.c);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setFontFeatureSettings("tnum");

            int norm = normalize(initial);
            scrollPx = norm * rowH;
            lastReported = norm;
            setClickable(true);
            setFocusable(true);
            updateContentDescription(norm);
        }

        private int normalize(int index) {
            int r = index % count;
            return r < 0 ? r + count : r;
        }

        int currentValue() {
            return normalize(Math.round(scrollPx / rowH));
        }

        void setValue(int value, boolean animate) {
            int targetIdx = normalize(value);
            float currentIdxF = scrollPx / rowH;
            int currentIdx = Math.round(currentIdxF);
            int delta = targetIdx - normalize(currentIdx);
            if (delta > count / 2) delta -= count;
            if (delta < -count / 2) delta += count;
            float targetPx = (currentIdx + delta) * rowH;

            removeCallbacks(tick);
            flinging = false;
            if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
                scroller.abortAnimation();
                scrollPx = targetIdx * rowH;
                reportIfChanged(targetIdx);
                invalidate();
                return;
            }
            int startY = Math.round(scrollPx);
            int dy = Math.round(targetPx - startY);
            if (dy == 0) {
                reportIfChanged(targetIdx);
                invalidate();
                return;
            }
            scroller.startScroll(0, startY, 0, dy, 240);
            postOnAnimation(tick);
        }

        private void reportIfChanged(int value) {
            if (value == lastReported) return;
            lastReported = value;
            updateContentDescription(value);
            if (onChange != null) onChange.accept(value);
        }

        private void updateContentDescription(int value) {
            setContentDescription(unit + " " + labels[value]);
        }

        private void stepScroll() {
            if (scroller.computeScrollOffset()) {
                scrollPx = scroller.getCurrY();
                reportIfChanged(currentValue());
                invalidate();
                postOnAnimation(tick);
            } else if (flinging) {
                flinging = false;
                snapToNearest(true);
            } else {
                snapToNearest(false);
            }
        }

        private void snapToNearest(boolean animate) {
            int nearestIdx = Math.round(scrollPx / rowH);
            float targetPx = nearestIdx * rowH;
            int value = normalize(nearestIdx);
            if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
                scroller.abortAnimation();
                scrollPx = value * rowH;
                reportIfChanged(value);
                invalidate();
                return;
            }
            int startY = Math.round(scrollPx);
            int dy = Math.round(targetPx - startY);
            if (dy == 0) {
                scrollPx = value * rowH;
                reportIfChanged(value);
                invalidate();
                return;
            }
            scroller.startScroll(0, startY, 0, dy, 160);
            postOnAnimation(tick);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                removeCallbacks(tick);
                flinging = false;
                scroller.abortAnimation();
                if (tracker == null) tracker = VelocityTracker.obtain();
                else tracker.clear();
                tracker.addMovement(e);
                downY = lastY = e.getY();
                dragging = false;
                return true;
            }
            if (tracker != null) tracker.addMovement(e);
            if (action == MotionEvent.ACTION_MOVE) {
                float y = e.getY();
                float dy = lastY - y;
                if (!dragging && Math.abs(y - downY) > touchSlop) {
                    dragging = true;
                }
                if (dragging) {
                    scrollPx += dy;
                    lastY = y;
                    reportIfChanged(currentValue());
                    invalidate();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                if (dragging && tracker != null && ValueAnimator.areAnimatorsEnabled()) {
                    tracker.computeCurrentVelocity(1000, maxFlingVelocity);
                    float vy = tracker.getYVelocity();
                    if (Math.abs(vy) >= minFlingVelocity) {
                        int startY = Math.round(scrollPx);
                        flinging = true;
                        scroller.fling(0, startY, 0, Math.round(-vy), 0, 0,
                                Integer.MIN_VALUE / 4, Integer.MAX_VALUE / 4);
                        postOnAnimation(tick);
                    } else {
                        snapToNearest(true);
                    }
                } else if (dragging) {
                    snapToNearest(false);
                } else {
                    float center = getHeight() * .5f;
                    int step = Math.round((downY - center) / rowH);
                    if (step != 0) {
                        setValue(currentValue() + step, true);
                    }
                    performClick();
                }
                recycleTracker();
                dragging = false;
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                snapToNearest(true);
                recycleTracker();
                dragging = false;
                return true;
            }
            return super.onTouchEvent(e);
        }

        @Override public boolean performClick() {
            return super.performClick();
        }

        private void recycleTracker() {
            if (tracker != null) {
                tracker.recycle();
                tracker = null;
            }
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 1f || h <= 1f) return;
            float cx = w * .5f;
            float cy = h * .5f;
            float exactIndex = scrollPx / rowH;
            int baseIdx = (int) Math.floor(exactIndex);

            for (int offset = -3; offset <= 3; offset++) {
                int rawIdx = baseIdx + offset;
                float dist = (rawIdx - exactIndex) * rowH;
                float y = cy + dist;
                if (y < -rowH || y > h + rowH) continue;
                float normDist = Math.min(1f, Math.abs(dist) / (rowH * 2.4f));
                float focus = 1f - Math.min(1f, Math.abs(dist) / rowH);

                textPaint.setTextSize(ui.density * (17f + 7f * focus));
                textPaint.setTypeface(focus > .45f ? boldFace : normalFace);
                int color;
                if (focus > .55f) {
                    color = ui.dark ? 0xffc8e2ff : 0xff0952b0;
                } else {
                    color = ui.muted;
                }
                int alpha = Math.round(255f * (focus > .55f ? 1f : (1f - normDist * .72f) * .88f));
                textPaint.setColor(Ui.alpha(color, Math.max(36, Math.min(255, alpha))));
                float baseline = y - (textPaint.descent() + textPaint.ascent()) * .5f;
                c.drawText(labels[normalize(rawIdx)], cx, baseline, textPaint);
            }
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(tick);
            scroller.abortAnimation();
            recycleTracker();
            super.onDetachedFromWindow();
        }
    }
}
