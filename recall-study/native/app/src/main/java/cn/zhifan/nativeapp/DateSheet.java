package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.function.Consumer;

/** Liquid Glass date picker sheet matching 知返's dark/light theme and capsule calendar. */
final class DateSheet {
    private static final String WEEK_LABELS = "一二三四五六日";

    private DateSheet() {}

    static void show(MainActivity a, Ui u, String title, LocalDate initial,
                     LocalDate minDate, LocalDate maxDate, Consumer<LocalDate> onPick) {
        LocalDate today = LocalDate.now();
        LocalDate start = clamp(initial == null ? today : initial, minDate, maxDate);
        LocalDate[] chosen = {start};
        YearMonth[] displayMonth = {YearMonth.from(start)};
        boolean[] pickingMonth = {false};
        int[] pickerYear = {displayMonth[0].getYear()};

        Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = u.col();
        u.pad(card, 18, 18, 18, 18);

        // Header: title + live selected subtitle on left, optional 今天 pill + close circle on right
        LinearLayout header = u.row();
        LinearLayout titleCol = u.col();
        titleCol.addView(u.text(title, 18, u.ink, true));
        titleCol.addView(u.gap(4));
        TextView selectedLabel = u.text(formatSelected(chosen[0]), 13, u.blue, false);
        titleCol.addView(selectedLabel);
        u.weight(header, titleCol);

        LinearLayout body = u.col();
        // Let the scroll viewport extend into the existing card gutter.
        u.pad(body,12,0,12,12);
        body.setClipChildren(false);
        Runnable[] rebuildRef = new Runnable[1];

        boolean todayAllowed = !before(today, minDate) && !after(today, maxDate);
        if (todayAllowed) {
            TextView todayPill = u.text("今天", 12, u.blue, true);
            todayPill.setGravity(Gravity.CENTER);
            todayPill.setMinimumHeight(u.dp(32));
            Liquid.install(u,todayPill,u.surface,Liquid.CLEAR,() -> {
                chosen[0] = today;
                displayMonth[0] = YearMonth.from(today);
                pickerYear[0] = today.getYear();
                pickingMonth[0] = false;
                selectedLabel.setText(formatSelected(chosen[0]));
                rebuildRef[0].run();
            });
            u.pad(todayPill, 10, 5, 10, 5);
            header.addView(todayPill);
            header.addView(u.space(8));
        }

        FrameLayout closeBtn = new FrameLayout(a);
        closeBtn.setContentDescription("关闭");
        closeBtn.addView(u.icon("close", u.muted, 15),
                new FrameLayout.LayoutParams(u.dp(15), u.dp(15), Gravity.CENTER));
        Liquid.install(u, closeBtn, u.surface, Liquid.CLEAR_NEUTRAL, dlg::dismiss);
        header.addView(closeBtn, u.dp(34), u.dp(34));

        card.addView(header);
        card.addView(u.gap(16));
        android.widget.ScrollView scroller = a.scroll(body);
        scroller.setClipToPadding(false);
        u.pad(scroller, 0, 7, 0, 7);
        LinearLayout.LayoutParams viewport = new LinearLayout.LayoutParams(-1,-2,1f);
        viewport.leftMargin = viewport.rightMargin = -u.dp(12);
        card.addView(scroller, viewport);
        card.addView(u.gap(6));

        // Footer: equal-weight CLEAR_NEUTRAL cancel + CLEAR blue confirm
        LinearLayout footer = u.row();
        footer.setClipChildren(false);
        TextView cancel = u.button("取消", false, dlg::dismiss);
        TextView ok = u.clearButton("确定", () -> {
            dlg.dismiss();
            if (onPick != null) onPick.accept(chosen[0]);
        });
        u.weight(footer, cancel);
        footer.addView(u.space(10));
        u.weight(footer, ok);
        card.addView(footer);

        rebuildRef[0] = () -> {
            body.removeAllViews();
            LinearLayout navBar = u.row();
            navBar.setGravity(Gravity.CENTER_VERTICAL);

            boolean prevEnabled = pickingMonth[0]
                    ? (minDate == null ? pickerYear[0] > 1000 : pickerYear[0] > minDate.getYear())
                    : isMonthAllowed(displayMonth[0].minusMonths(1), minDate, maxDate);
            boolean nextEnabled = pickingMonth[0]
                    ? (maxDate == null ? pickerYear[0] < 9999 : pickerYear[0] < maxDate.getYear())
                    : isMonthAllowed(displayMonth[0].plusMonths(1), minDate, maxDate);

            navBar.addView(navArrow(a, u, false, prevEnabled, pickingMonth[0] ? "上一年" : "上个月", () -> {
                if (pickingMonth[0]) {
                    pickerYear[0]--;
                } else {
                    displayMonth[0] = displayMonth[0].minusMonths(1);
                }
                rebuildRef[0].run();
                nudge(u, body, -12);
            }), u.dp(36), u.dp(36));

            LinearLayout centerWrap = u.row();
            centerWrap.setGravity(Gravity.CENTER);
            LinearLayout pill = u.row();
            pill.setGravity(Gravity.CENTER);
            pill.setMinimumHeight(u.dp(36));
            pill.setContentDescription("切换年月");
            String pillText = pickingMonth[0]
                    ? pickerYear[0] + " 年"
                    : displayMonth[0].getYear() + " 年 " + displayMonth[0].getMonthValue() + " 月";
            pill.addView(u.text(pillText, 16, u.ink, true));
            pill.addView(u.space(4));
            View chevron = u.icon("chevronDown", u.blue, 14);
            if (pickingMonth[0]) chevron.setRotation(180f);
            pill.addView(chevron);
            Liquid.install(u, pill, u.surface, Liquid.CLEAR_NEUTRAL, () -> {
                if (pickingMonth[0]) {
                    pickingMonth[0] = false;
                } else {
                    pickerYear[0] = displayMonth[0].getYear();
                    pickingMonth[0] = true;
                }
                rebuildRef[0].run();
            });
            u.pad(pill, 14, 7, 11, 7);
            centerWrap.addView(pill);
            u.weight(navBar, centerWrap);

            navBar.addView(navArrow(a, u, true, nextEnabled, pickingMonth[0] ? "下一年" : "下个月", () -> {
                if (pickingMonth[0]) {
                    pickerYear[0]++;
                } else {
                    displayMonth[0] = displayMonth[0].plusMonths(1);
                }
                rebuildRef[0].run();
                nudge(u, body, 12);
            }), u.dp(36), u.dp(36));

            body.addView(navBar);
            body.addView(u.gap(13));

            if (!pickingMonth[0]) {
                LinearLayout week = u.row();
                for (int i = 0; i < 7; i++) {
                    TextView w = u.text(String.valueOf(WEEK_LABELS.charAt(i)), 12, u.muted, false);
                    w.setGravity(Gravity.CENTER);
                    u.weight(week, w);
                }
                body.addView(week);
                body.addView(u.gap(8));

                PickerGrid[] gridRef = new PickerGrid[1];
                PickerGrid grid = new PickerGrid(u, displayMonth[0], chosen[0], today, minDate, maxDate, picked -> {
                    chosen[0] = picked;
                    selectedLabel.setText(formatSelected(picked));
                    if (gridRef[0] != null) gridRef[0].select(picked);
                });
                gridRef[0] = grid;
                grid.daylight.attach(body, grid);
            } else {
                for (int r = 0; r < 4; r++) {
                    if (r > 0) body.addView(u.gap(8));
                    LinearLayout row = u.row();
                    for (int col = 0; col < 3; col++) {
                        if (col > 0) row.addView(u.space(8));
                        int m = r * 3 + col + 1;
                        YearMonth ym = YearMonth.of(pickerYear[0], m);
                        boolean enabled = isMonthAllowed(ym, minDate, maxDate);
                        boolean current = ym.equals(displayMonth[0]);
                        TextView cell = u.text(m + " 月", 15, current ? u.blue : u.ink, current);
                        cell.setGravity(Gravity.CENTER);
                        cell.setMinimumHeight(u.dp(42));
                        if (!enabled) {
                            cell.setBackground(u.well(16));
                            cell.setAlpha(.32f);
                        } else {
                            Liquid.installAccent(u, cell, current ? u.blue : 0, 16, () -> {
                                displayMonth[0] = ym;
                                pickingMonth[0] = false;
                                rebuildRef[0].run();
                            });
                        }
                        u.pad(cell, 8, 8, 8, 8);
                        u.weight(row, cell);
                    }
                    body.addView(row);
                }
            }
        };
        rebuildRef[0].run();

        GlassSheet.present(dlg, u, card, true);
    }

    private static View navArrow(MainActivity a, Ui u, boolean next, boolean enabled,
                                 String desc, Runnable onClick) {
        FrameLayout hit = new FrameLayout(a);
        hit.setContentDescription(desc);
        hit.addView(u.icon(next ? "right" : "left", enabled ? u.blue : u.muted, 18),
                new FrameLayout.LayoutParams(u.dp(18), u.dp(18), Gravity.CENTER));
        if (!enabled) {
            hit.setBackground(u.well(18));
            hit.setAlpha(.36f);
        } else {
            Liquid.install(u, hit, u.surface, Liquid.CLEAR_NEUTRAL, onClick);
        }
        return hit;
    }

    private static void nudge(Ui u, View v, int dpShift) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        v.setTranslationX(u.dp(dpShift));
        v.animate().translationX(0f).setDuration(175).setInterpolator(u.smooth).start();
    }

    private static String formatSelected(LocalDate d) {
        int dow = d.getDayOfWeek().getValue() - 1;
        return d.getYear() + "年" + d.getMonthValue() + "月" + d.getDayOfMonth() + "日 · 周" + WEEK_LABELS.charAt(dow);
    }

    private static boolean before(LocalDate d, LocalDate min) {
        return min != null && d.isBefore(min);
    }

    private static boolean after(LocalDate d, LocalDate max) {
        return max != null && d.isAfter(max);
    }

    private static LocalDate clamp(LocalDate d, LocalDate min, LocalDate max) {
        if (before(d, min)) return min;
        if (after(d, max)) return max;
        return d;
    }

    private static boolean isMonthAllowed(YearMonth ym, LocalDate min, LocalDate max) {
        if (ym.getYear() < 1000 || ym.getYear() > 9999) return false;
        LocalDate first = ym.atDay(1);
        LocalDate last = ym.atEndOfMonth();
        if (min != null && last.isBefore(min)) return false;
        if (max != null && first.isAfter(max)) return false;
        return true;
    }

    /** 36 dp full-capsule Liquid Glass day picker grid (zero per-frame allocations). */
    private static final class PickerGrid extends FrameLayout {
        private final Ui ui;
        private final YearMonth ym;
        private final int firstOffset, length, rows;
        private final boolean[] enabledDays;
        private final View[] hits;
        private int selectedDay = -1, todayDay = -1;
        private float cellW, cellH, gapX, gapY, radius;
        private float ripplePhase = 1f;
        private boolean scheduled;
        private long last;
        private final Spring selectPop = new Spring();
        private final Choreographer.FrameCallback advance = this::step;

        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint causticPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint specRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final DateLight daylight;
        private final Paint numPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cellRect = new RectF();
        private final Matrix mat = new Matrix();

        private final LinearGradient selGrad, todayGrad, rimBlueGrad, rimClearGrad;
        private final RadialGradient causticBotBlue, causticBotClear;
        private final RadialGradient specSpotGrad;

        PickerGrid(Ui ui, YearMonth ym, LocalDate selected, LocalDate today,
                   LocalDate minDate, LocalDate maxDate, Consumer<LocalDate> onTap) {
            super(ui.c);
            this.ui = ui;
            this.ym = ym;
            this.firstOffset = ym.atDay(1).getDayOfWeek().getValue() - 1;
            this.length = ym.lengthOfMonth();
            this.rows = (firstOffset + length + 6) / 7;
            this.gapX = ui.dp(5f);
            this.gapY = ui.dp(6f);
            this.cellH = ui.dp(36f);
            this.radius = this.cellH * .5f;
            this.enabledDays = new boolean[length + 1];
            this.hits = new View[length + 1];
            this.daylight = new DateLight(ui,length,firstOffset);
            if (YearMonth.from(selected).equals(ym)) selectedDay = selected.getDayOfMonth();
            if (YearMonth.from(today).equals(ym)) todayDay = today.getDayOfMonth();

            selectPop.snap(1);
            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);

            shadowPaint.setColor(ui.dark ? 0x34000000 : 0x142a4466);
            bevelPaint.setStyle(Paint.Style.STROKE);
            bevelPaint.setStrokeWidth(Math.max(1f, ui.density * 1.05f));
            specRimPaint.setStyle(Paint.Style.STROKE);
            specRimPaint.setStrokeWidth(Math.max(1f, ui.density * 1.0f));
            rimPaint.setStyle(Paint.Style.STROKE);
            numPaint.setTextAlign(Paint.Align.CENTER);
            numPaint.setTextSize(ui.density * 14f);
            dotPaint.setStyle(Paint.Style.FILL);
            dotPaint.setColor(ui.dark ? 0xff62b8ff : 0xff167af0);

            selGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0x2860bcff, 0x09267ae8, 0x1848a8ff}
                            : new int[]{0x2c62bcff, 0x0c2686f5, 0x1e48a4ff},
                    new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
            todayGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0x14d8ecff, 0x0378b2ff, 0x0c9cc8ff}
                            : new int[]{0x2ef8fcff, 0x0ae4f0ff, 0x18d8ebff},
                    new float[]{0f, .55f, 1f}, Shader.TileMode.CLAMP);

            rimBlueGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0xecefffff, 0x7654b0ff, 0x5c2c80e0, 0xc892d4ff}
                            : new int[]{0xffffffff, 0x7c469eff, 0x661e78e0, 0xecbce2ff},
                    new float[]{0f, .34f, .64f, 1f}, Shader.TileMode.CLAMP);
            rimClearGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0xecefffff, 0x6eb8d8f8, 0x5c6e8eb4, 0xc2d8eeff}
                            : new int[]{0xffffffff, 0x7298b8dc, 0x606c88ac, 0xf2ffffff},
                    new float[]{0f, .34f, .64f, 1f}, Shader.TileMode.CLAMP);

            causticBotBlue = radial(ui.dark ? 0x265cb8ff : 0x28389aff);
            causticBotClear = radial(ui.dark ? 0x18b8dcff : 0x228cc2ff);
            specSpotGrad = radial(ui.dark ? 0xb8ffffff : 0xe8ffffff);

            for (int day = 1; day <= length; day++) {
                LocalDate d = ym.atDay(day);
                boolean enabled = !before(d, minDate) && !after(d, maxDate);
                enabledDays[day] = enabled;

                View hit = new View(ui.c);
                hit.setContentDescription(d.getYear() + "年" + d.getMonthValue() + "月" + day + "日"
                        + (day == todayDay ? "，今天" : "")
                        + (enabled ? "" : "，不可选"));
                if (enabled) {
                    hit.setFocusable(true);
                    ui.press(hit, () -> onTap.accept(d));
                } else {
                    hit.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
                }
                hits[day] = hit;
                addView(hit);
            }
        }

        private RadialGradient radial(int color) {
            return new RadialGradient(0, 0, 1,
                    new int[]{color, Ui.alpha(color, 0)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
        }

        void select(LocalDate d) {
            selectedDay = YearMonth.from(d).equals(ym) ? d.getDayOfMonth() : -1;
            if (!ui.glass || !ValueAnimator.areAnimatorsEnabled()) {
                selectPop.snap(1);
                ripplePhase = 1f;
                invalidate();
                return;
            }
            selectPop.x = 0.88;
            selectPop.v = 3.8;
            ripplePhase = 0f;
            schedule();
        }

        private void schedule() {
            if (!scheduled && isAttachedToWindow()) {
                scheduled = true;
                Choreographer.getInstance().postFrameCallback(advance);
            }
        }

        private void step(long now) {
            scheduled = false;
            if (!ui.glass || !ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow()) {
                selectPop.snap(1);
                ripplePhase = 1f;
                last = 0;
                invalidate();
                return;
            }
            double dt = last == 0 ? 1.0 / 60 : Math.min(1.0 / 30, Math.max(0, (now - last) * 1e-9));
            last = now;
            boolean popping = selectPop.step(1, 17, .42, dt);
            if (ripplePhase < 1f) ripplePhase = Math.min(1f, ripplePhase + (float) dt / .52f);
            invalidate();
            if (popping || ripplePhase < 1f) schedule();
            else last = 0;
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            cellW = Math.max(1f, (w - getPaddingLeft() - getPaddingRight() - 6f * gapX) / 7f);
            int totalH = Math.round(rows * cellH + (rows - 1) * gapY);
            int cw = MeasureSpec.makeMeasureSpec(Math.max(1, Math.round(cellW)), MeasureSpec.EXACTLY);
            int ch = MeasureSpec.makeMeasureSpec(Math.round(cellH), MeasureSpec.EXACTLY);
            for (int day = 1; day <= length; day++) hits[day].measure(cw, ch);
            setMeasuredDimension(w, totalH + getPaddingTop() + getPaddingBottom());
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int day = 1; day <= length; day++) {
                int idx = firstOffset + day - 1;
                int row = idx / 7, col = idx % 7;
                int left = getPaddingLeft() + Math.round(col * (cellW + gapX));
                int top = getPaddingTop() + Math.round(row * (cellH + gapY));
                hits[day].layout(left, top, left + Math.round(cellW), top + Math.round(cellH));
            }
        }

        private void drawCaustic(Canvas c, RectF rect, RadialGradient grad, float cx, float cy, float rx, float ry, int alpha) {
            mat.setScale(rx, ry);
            mat.postTranslate(cx, cy);
            grad.setLocalMatrix(mat);
            causticPaint.setShader(grad);
            causticPaint.setAlpha(alpha);
            c.drawRoundRect(rect, radius, radius, causticPaint);
        }

        @Override protected void onDraw(Canvas c) {
            if (cellW <= 1f) return;
            int origin = c.save();
            c.translate(getPaddingLeft(), getPaddingTop());
            float rEnergy = ripplePhase < 1f
                    ? WindowWave.ramp(ripplePhase, 0f, .14f) * (1f - WindowWave.ramp(ripplePhase, .22f, 1f))
                    : 0f;

            if (ui.glass) {
                for (int day = 1; day <= length; day++)
                    daylight.source(day, day == selectedDay ? DateLight.BLUE : day == todayDay ? DateLight.ICE : 0);
                daylight.diffuse(c, cellW, cellH, gapX, gapY, selectedDay, rEnergy);
            }

            for (int day = 1; day <= length; day++) {
                int idx = firstOffset + day - 1;
                int row = idx / 7, col = idx % 7;
                float x = col * (cellW + gapX);
                float y = row * (cellH + gapY);
                boolean isSel = day == selectedDay;
                boolean isToday = day == todayDay;
                boolean enabled = enabledDays[day];
                boolean glassPill = isSel || isToday;
                float scale = isSel ? (float) Math.max(.86, Math.min(1.16, selectPop.x)) : 1f;

                c.save();
                if (scale != 1f) c.scale(scale, scale, x + cellW * .5f, y + cellH * .5f);
                cellRect.set(x, y, x + cellW, y + cellH);

                if (glassPill && ui.glass) {
                    float dy = ui.density * (isSel ? 1.4f : 1.0f);
                    c.drawRoundRect(x, y + dy, x + cellW, y + cellH + dy, radius, radius, shadowPaint);

                    LinearGradient body = isSel ? selGrad : todayGrad;
                    mat.setScale(cellW, cellH);
                    mat.postTranslate(x, y);
                    body.setLocalMatrix(mat);
                    fillPaint.setShader(body);
                    fillPaint.setAlpha(255);
                    c.drawRoundRect(cellRect, radius, radius, fillPaint);

                    drawCaustic(c, cellRect, isSel ? causticBotBlue : causticBotClear,
                            x + cellW * .76f, y + cellH * .88f,
                            cellW * .34f, cellH * .32f, isSel ? 165 : 120);

                    // Smooth radial specular sheen along the full closed capsule rim
                    float sd = specRimPaint.getStrokeWidth() * .5f;
                    mat.setScale(cellW * .44f, cellH * .56f);
                    mat.postTranslate(x + cellW * .26f, y);
                    specSpotGrad.setLocalMatrix(mat);
                    specRimPaint.setShader(specSpotGrad);
                    specRimPaint.setAlpha(isSel ? 235 : 180);
                    c.drawRoundRect(x + sd, y + sd, x + cellW - sd, y + cellH - sd,
                            Math.max(0f, radius - sd), Math.max(0f, radius - sd), specRimPaint);

                    LinearGradient rimShader = isSel ? rimBlueGrad : rimClearGrad;
                    mat.setScale(cellW, cellH);
                    mat.postTranslate(x, y);
                    rimShader.setLocalMatrix(mat);
                    bevelPaint.setShader(rimShader);
                    bevelPaint.setAlpha(isSel ? 56 : 34);
                    float bd = bevelPaint.getStrokeWidth() * .5f + ui.density * .4f;
                    c.drawRoundRect(x + bd, y + bd, x + cellW - bd, y + cellH - bd,
                            Math.max(0f, radius - bd), Math.max(0f, radius - bd), bevelPaint);
                } else if (isSel && !ui.glass) {
                    fillPaint.setShader(null);
                    fillPaint.setColor(ui.blue);
                    fillPaint.setAlpha(255);
                    c.drawRoundRect(cellRect, radius, radius, fillPaint);
                }

                if (glassPill && ui.glass) {
                    LinearGradient rimShader = isSel ? rimBlueGrad : rimClearGrad;
                    mat.setScale(cellW, cellH);
                    mat.postTranslate(x, y);
                    rimShader.setLocalMatrix(mat);
                    rimPaint.setShader(rimShader);
                    rimPaint.setStrokeWidth(Math.max(1f, ui.density * (isSel ? 1.15f : .95f)));
                    rimPaint.setAlpha(Math.round(isSel ? 190 + 25 * rEnergy : 135));
                    float d = rimPaint.getStrokeWidth() * .5f;
                    c.drawRoundRect(x + d, y + d, x + cellW - d, y + cellH - d,
                            Math.max(0f, radius - d), Math.max(0f, radius - d), rimPaint);
                } else if (isToday && !ui.glass) {
                    rimPaint.setShader(null);
                    rimPaint.setColor(ui.blue);
                    rimPaint.setStrokeWidth(Math.max(1f, ui.density * 1.4f));
                    rimPaint.setAlpha(220);
                    float d = rimPaint.getStrokeWidth() * .5f;
                    c.drawRoundRect(x + d, y + d, x + cellW - d, y + cellH - d,
                            Math.max(0f, radius - d), Math.max(0f, radius - d), rimPaint);
                }

                if (glassPill && ui.glass) daylight.reflect(c, cellRect, day, selectedDay, rEnergy);

                boolean showDot = isToday && !isSel;
                boolean bold = isSel || isToday;
                numPaint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                int numColor;
                if (!ui.glass && isSel) numColor = ui.dark ? ui.bg : Color.WHITE;
                else if (isSel) numColor = ui.dark ? 0xffb8dcff : 0xff0952b0;
                else if (!enabled) numColor = Ui.alpha(ui.muted, ui.dark ? 78 : 90);
                else if (isToday) numColor = ui.blue;
                else numColor = ui.ink;
                numPaint.setColor(numColor);
                float textY = y + cellH * (showDot ? .43f : .52f)
                        - (numPaint.descent() + numPaint.ascent()) * .5f;
                c.drawText(String.valueOf(day), cellRect.centerX(), textY, numPaint);

                if (showDot) {
                    c.drawCircle(cellRect.centerX(), y + cellH * .77f, ui.density * 1.9f, dotPaint);
                }
                c.restore();
            }
            c.restoreToCount(origin);
        }

        @Override protected void onDetachedFromWindow() {
            if (scheduled) Choreographer.getInstance().removeFrameCallback(advance);
            scheduled = false;
            last = 0;
            super.onDetachedFromWindow();
        }
    }
}
