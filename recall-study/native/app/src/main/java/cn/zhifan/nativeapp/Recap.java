package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Read-only history. A historical answer is never graded just because it was viewed. */
final class Recap {
    private static final int STATE_FUTURE = 0, STATE_IDLE = 1, STATE_PARTIAL = 2, STATE_DONE = 3;
    private final MainActivity a;
    private Ui u;
    private YearMonth month = YearMonth.now();
    private LocalDate selectedDate = LocalDate.now();
    private final String[] filters = {"答错","没记住","有点模糊"};
    private final String[] levels = {"未练习","待巩固","待复测","跨日答对"};

    Recap(MainActivity activity) { a = activity; }

    private JSONObject state(String name) {
        JSONObject data = a.state.optJSONObject(name);
        return data == null ? new JSONObject() : data;
    }
    private LinearLayout page(String title) {
        u = a.u;
        return a.page(title);
    }
    private LinearLayout card(LinearLayout parent,String title) {
        LinearLayout c = u.card();
        if (!title.isEmpty()) {
            c.addView(u.text(title,18,u.ink,true));
            c.addView(u.gap(12));
        }
        parent.addView(c);
        parent.addView(u.gap(14));
        return c;
    }
    private TextView centered(String text,int sp,int color,boolean strong) {
        TextView t = u.text(text,sp,color,strong);
        t.setGravity(Gravity.CENTER);
        return t;
    }
    private String dateLabel(String iso) {
        LocalDate d = LocalDate.parse(iso);
        return d.getYear()+"年"+d.getMonthValue()+"月"+d.getDayOfMonth()+"日";
    }
    private static final class Entry {
        final JSONObject q;
        final String detail;
        final int group;
        Entry(JSONObject q,String detail,int group) { this.q=q; this.detail=detail; this.group=group; }
        String id() { return q.optString("id"); }
    }
    private void add(Map<String,List<Entry>> log,String date,String id,int rating) {
        JSONObject q = a.lookup.get(id);
        if (q==null || rating<0 || rating>2) return;
        boolean choice = q.optJSONArray("options")!=null;
        int group = rating==2 ? -1 : rating==1 ? 2 : choice ? 0 : 1;
        String label = group<0 ? (choice ? "答对" : "记住了") : filters[group];
        log.computeIfAbsent(date, k->new ArrayList<>()).add(
                new Entry(q,label+"  ·  "+Planner.label(Planner.kind(q)),group));
    }
    private Map<String,List<Entry>> history() {
        Map<String,List<Entry>> log = new TreeMap<>(Collections.reverseOrder());
        JSONObject days=state("days"), records=state("records");
        Set<String> seen=new HashSet<>();
        for (String date : (Iterable<String>) days::keys) {
            JSONObject ratings=days.optJSONObject(date);
            if (ratings==null || !Planner.validDate(date)) continue;
            for (String id : (Iterable<String>) ratings::keys) {
                add(log,date,id,ratings.optInt(id,-1));
                seen.add(id);
            }
        }
        // Earlier backups sometimes have a latest score without a per-day log.
        for (String id : (Iterable<String>) records::keys) {
            JSONObject r=records.optJSONObject(id);
            if (seen.contains(id) || r==null || r.optLong("time")<=0) continue;
            add(log,Planner.day(r.optLong("time")),id,r.optInt("rating",-1));
        }
        for (List<Entry> rows:log.values()) Collections.reverse(rows);
        return log;
    }
    private boolean complete(String date,int count) {
        JSONObject mark=state("completedDays").optJSONObject(date);
        int target=mark==null ? 0 : mark.optInt("total");
        return target>0 && count>=target;
    }
    private View navCircle(boolean next,LinearLayout area,LinearLayout previewBox,Map<String,List<Entry>> log) {
        FrameLayout hit=new FrameLayout(a);
        boolean enabled=next ? month.isBefore(YearMonth.now()) : month.getYear()>1000;
        hit.setContentDescription(next ? "下个月" : "上个月");
        hit.addView(u.icon(next ? "right" : "left",enabled ? u.blue : u.muted,18),
                new FrameLayout.LayoutParams(u.dp(18),u.dp(18),Gravity.CENTER));
        if (!enabled) {
            hit.setBackground(u.well(18));
            hit.setAlpha(.36f);
        } else {
            Liquid.install(u,hit,u.surface,Liquid.CLEAR_NEUTRAL,()->{
                month=month.plusMonths(next?1:-1);
                drawMonth(area,previewBox,log,false);
                if (ValueAnimator.areAnimatorsEnabled()) {
                    area.setTranslationX(u.dp(next?14:-14));
                    area.animate().translationX(0).setDuration(175).setInterpolator(u.smooth).start();
                }
            });
        }
        return hit;
    }
    private void summaryCapsule(LinearLayout row,String iconName,int accent,int count,String title) {
        LinearLayout box=u.col();
        box.setGravity(Gravity.CENTER);
        u.pad(box,6,10,6,10);
        box.setBackground(u.well(16));
        LinearLayout top=u.row();
        top.setGravity(Gravity.CENTER);
        top.addView(u.icon(iconName,accent,14));
        top.addView(u.space(4));
        top.addView(u.text(""+count,20,u.ink,true));
        box.addView(top);
        box.addView(u.gap(3));
        box.addView(centered(title,11,u.muted,false));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        int m=u.dp(4); lp.setMargins(m,0,m,0);
        row.addView(box,lp);
    }
    private void legendItem(LinearLayout row,String iconName,int color,String label) {
        LinearLayout item=u.row();
        item.setGravity(Gravity.CENTER);
        item.addView(u.icon(iconName,color,12));
        item.addView(u.space(4));
        item.addView(u.text(label,11,u.muted,false));
        u.weight(row,item);
    }
    private void openDatePicker(LinearLayout area,LinearLayout previewBox,Map<String,List<Entry>> log) {
        LocalDate today=LocalDate.now();
        LocalDate initial=selectedDate.isAfter(today)?today:selectedDate;
        DateSheet.show(a,u,"选择日期",initial,LocalDate.of(1970,1,1),today,picked->{
            selectedDate=picked;
            month=YearMonth.from(picked);
            drawMonth(area,previewBox,log,true);
            renderDayPreview(previewBox,log);
        });
    }

    /** Airy 36 dp full-capsule Liquid Glass calendar grid. Idle and future days float
     * borderless; active/selected/today days render as multi-layer translucent glass pills
     * exchanging soft blue and green reflections with neighbouring days. */
    private final class CalendarGrid extends FrameLayout {
        private final Ui ui;
        private final YearMonth ym;
        private final LocalDate today;
        private final int firstOffset, length, rows;
        private final int[] states;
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
        private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path checkPath = new Path();
        private final RectF cellRect = new RectF();
        private final Matrix mat = new Matrix();

        private final LinearGradient doneGrad, partialGrad, clearLensGrad, todayGrad;
        private final LinearGradient rimEmeraldGrad, rimBlueGrad, rimClearGrad;
        private final RadialGradient causticBotEmerald, causticBotBlue, causticBotClear;
        private final RadialGradient specSpotGrad;

        CalendarGrid(Ui ui, YearMonth ym, Map<String,List<Entry>> log,
                     LocalDate selected, Consumer<LocalDate> onTap) {
            super(ui.c);
            this.ui = ui;
            this.ym = ym;
            this.today = LocalDate.now();
            this.firstOffset = ym.atDay(1).getDayOfWeek().getValue() - 1;
            this.length = ym.lengthOfMonth();
            this.rows = (firstOffset + length + 6) / 7;
            this.gapX = ui.dp(5f);
            this.gapY = ui.dp(6f);
            this.cellH = ui.dp(36f);
            this.radius = this.cellH * .5f;
            this.states = new int[length + 1];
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
            glyphPaint.setStrokeCap(Paint.Cap.ROUND);
            glyphPaint.setStrokeJoin(Paint.Join.ROUND);

            doneGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0x2230f096, 0x0816c06c, 0x1424e488}
                            : new int[]{0x283ee894, 0x0c1ec872, 0x1a30dc86},
                    new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
            partialGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0x2060bcff, 0x07267ae8, 0x1348a8ff}
                            : new int[]{0x2662bcff, 0x0a2686f5, 0x1848a4ff},
                    new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
            clearLensGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0x14ffffff, 0x03cfe4ff, 0x0cb8dcff}
                            : new int[]{0x34ffffff, 0x0aeef6ff, 0x1cd8eaff},
                    new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
            todayGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0x10d8ecff, 0x0278b2ff, 0x089cc8ff}
                            : new int[]{0x28f8fcff, 0x08e4f0ff, 0x14d8ebff},
                    new float[]{0f, .55f, 1f}, Shader.TileMode.CLAMP);

            rimEmeraldGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0xecefffff, 0x7634e08a, 0x5c1eb86a, 0xc880f8c2}
                            : new int[]{0xffffffff, 0x7c2ed07e, 0x6616a45c, 0xecaef8d2},
                    new float[]{0f, .34f, .64f, 1f}, Shader.TileMode.CLAMP);
            rimBlueGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0xecefffff, 0x7654b0ff, 0x5c2c80e0, 0xc892d4ff}
                            : new int[]{0xffffffff, 0x7c469eff, 0x661e78e0, 0xecbce2ff},
                    new float[]{0f, .34f, .64f, 1f}, Shader.TileMode.CLAMP);
            rimClearGrad = new LinearGradient(0, 0, 1, 1,
                    ui.dark ? new int[]{0xecefffff, 0x6eb8d8f8, 0x5c6e8eb4, 0xc2d8eeff}
                            : new int[]{0xffffffff, 0x7298b8dc, 0x606c88ac, 0xf2ffffff},
                    new float[]{0f, .34f, .64f, 1f}, Shader.TileMode.CLAMP);

            causticBotEmerald = radial(ui.dark ? 0x2246f09e : 0x2626d680);
            causticBotBlue = radial(ui.dark ? 0x225cb8ff : 0x26389aff);
            causticBotClear = radial(ui.dark ? 0x18b8dcff : 0x228cc2ff);

            specSpotGrad = radial(ui.dark ? 0xb8ffffff : 0xe8ffffff);

            for (int day = 1; day <= length; day++) {
                LocalDate d = ym.atDay(day);
                String iso = d.toString();
                int count = log.getOrDefault(iso, Collections.emptyList()).size();
                boolean future = d.isAfter(today);
                boolean done = complete(iso, count);
                states[day] = future ? STATE_FUTURE : done ? STATE_DONE : count > 0 ? STATE_PARTIAL : STATE_IDLE;

                View hit = new View(ui.c);
                hit.setContentDescription(dateLabel(iso)
                        + (day == todayDay ? "，今天" : "")
                        + (done ? "，计划完成" : future ? "，未到日期" : "")
                        + "，练习 " + count + " 题");
                if (!future) {
                    hit.setFocusable(true);
                    u.press(hit, () -> onTap.accept(d));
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

        private boolean hasGlass(int day) {
            int st = states[day];
            return st == STATE_DONE || st == STATE_PARTIAL || day == selectedDay || day == todayDay;
        }

        void select(LocalDate d) {
            selectedDay = YearMonth.from(d).equals(ym) ? d.getDayOfMonth() : -1;
            triggerPulse();
        }

        void triggerPulse() {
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

        private float leftOf(int col) { return col * (cellW + gapX); }
        private float topOf(int row) { return row * (cellH + gapY); }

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
                for (int day = 1; day <= length; day++) {
                    int hue = states[day] == STATE_DONE ? DateLight.GREEN
                            : states[day] == STATE_PARTIAL || day == selectedDay ? DateLight.BLUE
                            : day == todayDay ? DateLight.ICE : 0;
                    daylight.source(day, hue);
                }
                daylight.diffuse(c, cellW, cellH, gapX, gapY, selectedDay, rEnergy);
            }

            // Pass 2: multi-layer glass capsules (borderless floating numerals for idle/future)
            for (int day = 1; day <= length; day++) {
                int idx = firstOffset + day - 1;
                int row = idx / 7, col = idx % 7;
                float x = leftOf(col), y = topOf(row);
                int st = states[day];
                boolean isToday = day == todayDay;
                boolean isSel = day == selectedDay;
                boolean glassPill = hasGlass(day);
                float scale = isSel ? (float) Math.max(.86, Math.min(1.16, selectPop.x)) : 1f;

                c.save();
                if (scale != 1f) c.scale(scale, scale, x + cellW * .5f, y + cellH * .5f);
                cellRect.set(x, y, x + cellW, y + cellH);

                if (glassPill && ui.glass) {
                    // Soft floating contact shadow
                    float dy = ui.density * (isSel ? 1.4f : 1.0f);
                    c.drawRoundRect(x, y + dy, x + cellW, y + cellH + dy, radius, radius, shadowPaint);

                    // Ultra-clear translucent refractive glass body
                    LinearGradient body = st == STATE_DONE ? doneGrad
                            : st == STATE_PARTIAL ? partialGrad
                            : isSel ? clearLensGrad : todayGrad;
                    mat.setScale(cellW, cellH);
                    mat.postTranslate(x, y);
                    body.setLocalMatrix(mat);
                    fillPaint.setShader(body);
                    fillPaint.setAlpha(255);
                    c.drawRoundRect(cellRect, radius, radius, fillPaint);

                    // Tight lower-right chromatic return caustic (keeps center crystal clear)
                    RadialGradient bot = st == STATE_DONE ? causticBotEmerald
                            : st == STATE_PARTIAL ? causticBotBlue : causticBotClear;
                    drawCaustic(c, cellRect, bot, x + cellW * .76f, y + cellH * .88f,
                            cellW * .34f, cellH * .32f, isSel ? 160 : 125);

                    // Smooth radial specular sheen along the full closed capsule rim (no hard cutoff)
                    float sd = specRimPaint.getStrokeWidth() * .5f;
                    mat.setScale(cellW * .44f, cellH * .56f);
                    mat.postTranslate(x + cellW * .26f, y);
                    specSpotGrad.setLocalMatrix(mat);
                    specRimPaint.setShader(specSpotGrad);
                    specRimPaint.setAlpha(isSel ? 235 : 185);
                    c.drawRoundRect(x + sd, y + sd, x + cellW - sd, y + cellH - sd,
                            Math.max(0f, radius - sd), Math.max(0f, radius - sd), specRimPaint);

                    // Thin curved inner glass bevel
                    LinearGradient rimShader = st == STATE_DONE ? rimEmeraldGrad
                            : st == STATE_PARTIAL ? rimBlueGrad : rimClearGrad;
                    mat.setScale(cellW, cellH);
                    mat.postTranslate(x, y);
                    rimShader.setLocalMatrix(mat);
                    bevelPaint.setShader(rimShader);
                    bevelPaint.setAlpha(isSel ? 54 : 34);
                    float bd = bevelPaint.getStrokeWidth() * .5f + ui.density * .4f;
                    c.drawRoundRect(x + bd, y + bd, x + cellW - bd, y + cellH - bd,
                            Math.max(0f, radius - bd), Math.max(0f, radius - bd), bevelPaint);
                } else if (glassPill && !ui.glass) {
                    fillPaint.setShader(null);
                    fillPaint.setColor(st == STATE_DONE ? ui.green : st == STATE_PARTIAL ? ui.soft : ui.bg);
                    fillPaint.setAlpha(255);
                    c.drawRoundRect(cellRect, radius, radius, fillPaint);
                }

                // Keep the original subtle capsule edge below the reflected light.
                if (glassPill && ui.glass) {
                    LinearGradient rimShader = st == STATE_DONE ? rimEmeraldGrad
                            : st == STATE_PARTIAL ? rimBlueGrad : rimClearGrad;
                    mat.setScale(cellW, cellH);
                    mat.postTranslate(x, y);
                    rimShader.setLocalMatrix(mat);
                    rimPaint.setShader(rimShader);
                    rimPaint.setStrokeWidth(Math.max(1f, ui.density * (isSel ? 1.15f : isToday ? 1.0f : .85f)));
                    rimPaint.setAlpha(Math.round(isSel ? 190 + 25 * rEnergy : isToday ? 135 : 108));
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

                // Day number
                boolean hasInd = st == STATE_DONE || st == STATE_PARTIAL;
                boolean bold = isToday || isSel || hasInd;
                numPaint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                int numColor;
                if (!ui.glass && st == STATE_DONE) numColor = ui.dark ? ui.bg : Color.WHITE;
                else if (st == STATE_DONE) numColor = ui.dark ? 0xffe4fff0 : 0xff0b5e36;
                else if (st == STATE_PARTIAL) numColor = ui.dark ? 0xffb8dcff : 0xff0952b0;
                else if (st == STATE_FUTURE) numColor = Ui.alpha(ui.muted, ui.dark ? 84 : 96);
                else numColor = isToday || isSel ? ui.blue : ui.ink;
                numPaint.setColor(numColor);
                float textY = y + cellH * (hasInd ? .43f : .52f)
                        - (numPaint.descent() + numPaint.ascent()) * .5f;
                c.drawText(String.valueOf(day), cellRect.centerX(), textY, numPaint);

                // Tiny crisp semantic vector indicator beneath the number
                float indY = y + cellH * .77f;
                if (st == STATE_DONE) {
                    glyphPaint.setStyle(Paint.Style.STROKE);
                    glyphPaint.setStrokeWidth(Math.max(1f, ui.density * 1.35f));
                    glyphPaint.setColor(!ui.glass ? (ui.dark ? ui.bg : Color.WHITE)
                            : ui.dark ? 0xff5ef5aa : 0xff109c56);
                    float s = ui.density * 2.4f;
                    float gx = cellRect.centerX();
                    checkPath.rewind();
                    checkPath.moveTo(gx - s * 1.15f, indY - s * .05f);
                    checkPath.lineTo(gx - s * .25f, indY + s * .82f);
                    checkPath.lineTo(gx + s * 1.25f, indY - s * .85f);
                    c.drawPath(checkPath, glyphPaint);
                } else if (st == STATE_PARTIAL) {
                    glyphPaint.setStyle(Paint.Style.FILL);
                    glyphPaint.setColor(ui.dark ? 0xff62b8ff : 0xff167af0);
                    c.drawCircle(cellRect.centerX(), indY, ui.density * 1.9f, glyphPaint);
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

    private void drawMonth(LinearLayout area,LinearLayout previewBox,Map<String,List<Entry>> log,boolean pulse) {
        area.removeAllViews();
        area.setClipChildren(false);
        LocalDate today=LocalDate.now();
        LinearLayout bar=u.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(navCircle(false,area,previewBox,log),u.dp(36),u.dp(36));

        LinearLayout centerWrap=u.row();
        centerWrap.setGravity(Gravity.CENTER);
        LinearLayout monthPill=u.row();
        monthPill.setGravity(Gravity.CENTER);
        monthPill.setMinimumHeight(u.dp(36));
        monthPill.setContentDescription("手动选择日期");
        monthPill.addView(u.text(month.getYear()+" 年 "+month.getMonthValue()+" 月",16,u.ink,true));
        monthPill.addView(u.space(4));
        monthPill.addView(u.icon("chevronDown",u.blue,14));
        Liquid.install(u,monthPill,u.surface,Liquid.CLEAR_NEUTRAL,()->openDatePicker(area,previewBox,log));
        u.pad(monthPill,14,7,11,7);
        centerWrap.addView(monthPill);
        u.weight(bar,centerWrap);

        bar.addView(navCircle(true,area,previewBox,log),u.dp(36),u.dp(36));
        area.addView(bar);
        area.addView(u.gap(13));

        LinearLayout week=u.row();
        for (char c:"一二三四五六日".toCharArray()) u.weight(week,centered(""+c,12,u.muted,false));
        area.addView(week);
        area.addView(u.gap(8));

        CalendarGrid[] gridRef=new CalendarGrid[1];
        CalendarGrid grid=new CalendarGrid(u,month,log,selectedDate,picked->{
            String iso=picked.toString();
            if (picked.equals(selectedDate) && !log.getOrDefault(iso,Collections.emptyList()).isEmpty()) {
                a.open(()->day(iso));
                return;
            }
            selectedDate=picked;
            if (gridRef[0]!=null) gridRef[0].select(picked);
            renderDayPreview(previewBox,log);
        });
        gridRef[0]=grid;
        grid.daylight.attach(area,grid);
        if (pulse) grid.triggerPulse();

        int active=0, finished=0, total=0;
        for (int n=1;n<=month.lengthOfMonth();n++) {
            String iso=month.atDay(n).toString();
            int count=log.getOrDefault(iso,Collections.emptyList()).size();
            if (count>0) active++;
            if (complete(iso,count)) finished++;
            total+=count;
        }

        area.addView(u.gap(13));
        LinearLayout legend=u.row();
        legendItem(legend,"check",u.green,"计划完成");
        legendItem(legend,"dot",u.blue,"有练习");
        legendItem(legend,"ring",u.blue,"今天");
        legendItem(legend,"dot",Ui.alpha(u.muted,u.dark?95:110),"未到");
        area.addView(legend);

        if (!month.equals(YearMonth.now()) || !selectedDate.equals(today)) {
            area.addView(u.gap(10));
            LinearLayout jumpRow=u.row();
            jumpRow.setGravity(Gravity.CENTER);
            TextView jump=u.pill("回到今天",()->{
                selectedDate=today;
                month=YearMonth.now();
                drawMonth(area,previewBox,log,true);
                renderDayPreview(previewBox,log);
            });
            jump.setMinHeight(u.dp(34));
            jump.setTextSize(12);
            u.pad(jump,13,5,13,5);
            jumpRow.addView(jump);
            area.addView(jumpRow);
        }

        area.addView(u.gap(14));
        LinearLayout totals=u.row();
        summaryCapsule(totals,"check",u.green,finished,"完成天数");
        summaryCapsule(totals,"calendar",u.blue,active,"练习天数");
        summaryCapsule(totals,"stats",u.amber,total,"练习题次");
        area.addView(totals);
    }

    private void renderDayPreview(LinearLayout box,Map<String,List<Entry>> log) {
        box.removeAllViews();
        String iso=selectedDate.toString();
        boolean isToday=selectedDate.equals(LocalDate.now());
        List<Entry> rows=log.getOrDefault(iso,Collections.emptyList());
        boolean done=complete(iso,rows.size());

        LinearLayout header=u.row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        String heading=selectedDate.getMonthValue()+"月"+selectedDate.getDayOfMonth()+"日"+(isToday?"  ·  今天":"");
        u.weight(header,u.text(heading,17,u.ink,true));
        String badgeText=done?"计划已完成":rows.isEmpty()?"未练习":"已练 "+rows.size()+" 题";
        int badgeColor=done?u.green:rows.isEmpty()?u.muted:u.blue;
        TextView badge=u.text(badgeText,12,badgeColor,true);
        u.pad(badge,10,4,10,4);
        badge.setBackground(u.well(14,rows.isEmpty()?0:badgeColor));
        header.addView(badge);
        box.addView(header);

        if (rows.isEmpty()) {
            box.addView(u.gap(10));
            box.addView(u.text("这一天没有练习记录，点上方年月可快速跳转。",14,u.muted,false));
            return;
        }

        int weakCount=0;
        List<String> allIds=new ArrayList<>(), weakIds=new ArrayList<>();
        for (Entry e:rows) {
            allIds.add(e.id());
            if (e.group>=0) { weakCount++; weakIds.add(e.id()); }
        }
        int goodCount=rows.size()-weakCount;
        box.addView(u.gap(6));
        box.addView(u.text("答对/记住 "+goodCount+" 题  ·  待巩固 "+weakCount+" 题",13,u.muted,false));

        int show=Math.min(3,rows.size());
        box.addView(u.gap(10));
        for (int i=0;i<show;i++) {
            Entry e=rows.get(i);
            if (i>0) u.rule(box,0);
            LinearLayout line=u.row();
            u.pad(line,0,9,0,9);
            TextView qText=u.text(e.q.optString("q").replace('\n',' ').replaceAll("\\{\\{|\\}\\}",""),14,u.ink,false);
            qText.setMaxLines(1);
            qText.setEllipsize(TextUtils.TruncateAt.END);
            u.weight(line,qText);
            line.addView(u.space(8));
            boolean ok=e.group<0;
            line.addView(u.text(ok?"掌握":filters[e.group],12,ok?u.green:u.amber,true));
            box.addView(line);
        }
        box.addView(u.gap(12));
        box.addView(u.clearButton("查看当天详情 · "+rows.size()+" 题",()->a.open(()->day(iso))));
        box.addView(u.gap(8));
        if (!weakIds.isEmpty()) {
            box.addView(u.button("只练当天弱项 · "+weakIds.size()+" 题",false,()->a.start(weakIds,"弱项重练")));
        } else {
            box.addView(u.button("重练当天 · "+rows.size()+" 题",false,()->a.start(allIds,"当天重练")));
        }
    }

    View calendar() {
        Map<String,List<Entry>> log=history();
        if (selectedDate.isAfter(LocalDate.now())) selectedDate=LocalDate.now();
        LinearLayout p=page("练习回顾");
        LinearLayout area=card(p,"");
        area.setClipChildren(false);
        u.pad(area,12,13,12,15);
        LinearLayout previewBox=card(p,"");
        drawMonth(area,previewBox,log,false);
        renderDayPreview(previewBox,log);
        p.addView(u.button("全部练习记录",false,()->a.open(()->day("all"))));
        p.addView(u.gap(12));
        p.addView(centered("轻点选中日期，再点打开详情；点顶部年月可手动跳选。",12,u.muted,false));
        return a.pageScroll(p);
    }

    private List<String> selected(List<Entry> rows,Set<Integer> groups) {
        List<String> ids=new ArrayList<>();
        for (Entry e:rows) if (groups==null || (e.group>=0 && (groups.isEmpty()||groups.contains(e.group)))) ids.add(e.id());
        return ids;
    }
    private void replay(LinearLayout box,List<Entry> rows) {
        box.addView(u.gap(15));
        box.addView(u.clearButton("重练全部 · "+rows.size()+" 题",()->a.start(selected(rows,null),"当天重练")));
        Set<Integer> selected=new HashSet<>();
        int[] counts=new int[filters.length];
        for (Entry e:rows) if (e.group>=0) counts[e.group]++;
        if (selected(rows,selected).isEmpty()) return;
        box.addView(u.gap(9));
        TextView weak=u.button("",false,()->a.start(selected(rows,selected),selected.isEmpty()?"弱项重练":"所选重练"));
        Runnable refresh=()->weak.setText((selected.isEmpty()?"只练弱项":"重练所选")+" · "+selected(rows,selected).size()+" 题");
        refresh.run();
        box.addView(weak);
        box.addView(u.gap(9));
        LinearLayout chips=u.row();
        for(int i=0;i<counts.length;i++) {
            if (counts[i]==0) continue;
            final int group=i;
            if (chips.getChildCount()>0) chips.addView(u.space(5));
            TextView chip=centered(filters[i]+" "+counts[i],13,u.muted,true);
            chip.setMinHeight(u.dp(39));
            Liquid.installAccent(u,chip,0,18,()->{
                if (!selected.add(group)) selected.remove(group);
                boolean on=selected.contains(group);
                chip.setSelected(on);
                Liquid.setAccent(u,chip,on?u.blue:0,18);
                chip.setTextColor(on?(u.dark?0xffdceeff:u.blue):u.muted);
                if (on && u.glass && ValueAnimator.areAnimatorsEnabled())
                    FrameLight.illuminate(chip,u,true,EdgeBeam.BLUE);
                refresh.run();
            });
            u.weight(chips,chip);
        }
        box.addView(chips);
    }
    View day(String iso) {
        boolean all="all".equals(iso);
        LinearLayout p=page(all?"全部练习":dateLabel(iso));
        Map<String,List<Entry>> log=history();
        List<Entry> rows=new ArrayList<>();
        if (all) {
            for (Map.Entry<String,List<Entry>> d:log.entrySet()) for (Entry e:d.getValue())
                rows.add(new Entry(e.q,d.getKey()+"  ·  "+e.detail,e.group));
        } else rows.addAll(log.getOrDefault(iso,Collections.emptyList()));
        if (rows.isEmpty()) {
            card(p,"").addView(centered(all?"还没有练习记录":"这一天没有练习记录",15,u.muted,false));
        } else {
            LinearLayout intro=card(p,"");
            boolean done=!all && complete(iso,rows.size());
            intro.addView(u.text(all?"共 "+rows.size()+" 条记录":"已练 "+rows.size()+" 题"+(done?"    计划已完成":""),
                    16,done?u.green:u.ink,true));
            if (!all) replay(intro,rows);
            list(p,rows,true);
        }
        return a.pageScroll(p);
    }

    // Only materialize visible batches. Searching and paging never change the day's replay set.
    private void list(LinearLayout parent,List<Entry> rows,boolean search) {
        LinearLayout results=u.col();
        if (search) {
            Ui.SearchBox box=u.searchBox(a,"","搜索题目、答案或考点",value->{
                String query=value.trim().toLowerCase(Locale.ROOT);
                List<Entry> filtered=new ArrayList<>();
                for (Entry entry:rows) {
                    JSONObject q=entry.q;
                    String text=entry.detail+" "+q.optString("stem")+" "+q.optString("q")+" "+q.optString("a")
                            +" "+q.optString("concept")+" "+q.optString("options")+" "+q.optString("why");
                    if (text.toLowerCase(Locale.ROOT).contains(query)) filtered.add(entry);
                }
                results.removeAllViews(); batch(results,filtered,0);
            },null);
            parent.setFocusableInTouchMode(true); parent.requestFocus();
            box.input.setOnEditorActionListener((v,id,ev)->{
                if (id!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
                a.hideKeyboard();
                box.input.clearFocus();
                return true;
            });
            parent.addView(box.root); parent.addView(u.gap(12));
        }
        parent.addView(results);
        batch(results,rows,0);
    }
    private void batch(LinearLayout parent,List<Entry> rows,int offset) {
        if (rows.isEmpty()) { parent.addView(centered("没有符合条件的题目",14,u.muted,false)); return; }
        int end=Math.min(rows.size(),offset+24);
        LinearLayout group=card(parent,"");
        u.pad(group,16,3,16,3);
        for (int i=offset;i<end;i++) {
            Entry item=rows.get(i);
            if (i>offset) u.rule(group,0);
            group.addView(a.questionRow(item.q,item.detail));
        }
        if (end<rows.size()) parent.addView(u.button("加载更多 · 还有 "+(rows.size()-end)+" 条",false,()->{
            parent.removeViewAt(parent.getChildCount()-1);
            batch(parent,rows,end);
        }));
    }
    private void inspect(List<Entry> rows,String title) {
        inspect(rows,title,Collections.emptyList());
    }
    private void inspect(List<Entry> rows,String title,List<Entry> riskRows) {
        if (rows.isEmpty()) return;
        a.open(()->{
            LinearLayout p=page(title);
            p.addView(u.clearButton("开始练习 · "+rows.size()+" 题",()->a.start(selected(rows,null),title)));
            if (riskRows!=null && !riskRows.isEmpty()) {
                p.addView(u.gap(10));
                p.addView(u.button("只练高风险 · "+riskRows.size()+" 题",false,()->a.start(selected(riskRows,null),title+" · 高风险")));
            }
            p.addView(u.gap(14)); list(p,rows,true);
            return a.pageScroll(p);
        });
    }

    View stats() {
        LinearLayout p=page("学习记录"), recent=card(p,"近七天");
        Map<String,List<Entry>> log=history();
        LinearLayout chart=u.row();
        chart.setGravity(Gravity.BOTTOM);
        LocalDate today=LocalDate.now();
        int max=1;
        for(int i=0;i<7;i++) max=Math.max(max,log.getOrDefault(today.minusDays(i).toString(),Collections.emptyList()).size());
        for(int i=6;i>=0;i--) {
            LocalDate date=today.minusDays(i);
            int count=log.getOrDefault(date.toString(),Collections.emptyList()).size();
            boolean isToday=i==0;
            LinearLayout col=u.col(); col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.addView(centered(""+count,13,count>0||isToday?u.ink:u.muted,count>0||isToday));
            col.addView(u.gap(7));
            float ratio=count>0?(float)count/max:0f;
            col.addView(new GlassTube(u,ratio,isToday,(6-i)*28L),u.dp(18),u.dp(78));
            col.addView(u.gap(7));
            col.addView(centered(isToday?"今天":date.getMonthValue()+"/"+date.getDayOfMonth(),11,isToday?u.blue:u.muted,isToday));
            u.pad(col,2,6,2,6);
            Liquid.installGhost(u,col,14,()->a.open(()->day(date.toString())));
            u.weight(chart,col);
        }
        recent.addView(chart);
        List<List<Entry>> groups=new ArrayList<>(), byChapter=new ArrayList<>(), chapterRisk=new ArrayList<>();
        JSONArray topics=a.bank.optJSONArray("topics");
        for (String ignored:levels) groups.add(new ArrayList<>());
        int[] practiced=new int[topics.length()];
        double[] sumR=new double[topics.length()];
        for (int i=0;i<topics.length();i++) { byChapter.add(new ArrayList<>()); chapterRisk.add(new ArrayList<>()); }
        JSONObject records=state("records");
        List<String> due=new ArrayList<>();
        List<Entry> allRisk=new ArrayList<>();
        java.util.Map<String,Double> retentionById=new java.util.HashMap<>();
        double totalR=0; int totalPracticed=0;
        long now=System.currentTimeMillis();
        JSONObject stageInfo=Planner.stage(a.bank,a.profile(),a.today());
        String examDate=a.profile().optString("date");
        boolean examMode="exam".equals(stageInfo.optString("goal")) && Planner.validDate(examDate);
        long targetMs=examMode
                ? Math.max(now,LocalDate.parse(examDate).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
                : now;
        String retentionLabel=examMode ? "考前预计留存" : "当前平均留存";
        for (JSONObject q:a.lookup.values()) {
            if (q.optBoolean("extra")) continue;
            String id=q.optString("id");
            JSONObject r=records.optJSONObject(id);
            int level=r==null ? 0 : r.optInt("rating")<2 ? 1 : r.optInt("clean",r.optInt("stage"))>=2 ? 3 : 2;
            Entry entry=new Entry(q,levels[level]+"  ·  "+Planner.label(Planner.kind(q)),level);
            groups.get(level).add(entry);
            int ch=q.optInt("ch")-1;
            if (ch>=0 && ch<topics.length()) {
                byChapter.get(ch).add(entry);
                if (r!=null) practiced[ch]++;
            }
            if (r!=null) {
                double ret=Planner.expectedRetention(r,targetMs);
                retentionById.put(id,ret);
                totalR+=ret; totalPracticed++;
                if (ch>=0 && ch<topics.length()) sumR[ch]+=ret;
                if (ret<0.85) {
                    allRisk.add(entry);
                    if (ch>=0 && ch<topics.length()) chapterRisk.get(ch).add(entry);
                }
                if (r.optLong("due")<=now) due.add(id);
            }
        }
        java.util.Comparator<Entry> byRisk=java.util.Comparator.comparingDouble(e->retentionById.getOrDefault(e.id(),0.0));
        allRisk.sort(byRisk);
        for (List<Entry> list:chapterRisk) list.sort(byRisk);
        LinearLayout memory=card(p,"记忆情况"), row=u.row();
        for(int i=0;i<levels.length;i++) {
            int level=i;
            int metricColor=i==1?u.red:i==3?u.green:u.blue;
            LinearLayout item=u.col();
            item.setGravity(Gravity.CENTER);
            item.addView(centered(""+groups.get(i).size(),21,metricColor,true));
            item.addView(u.gap(4)); item.addView(centered(levels[i],11,u.muted,false));
            boolean empty=groups.get(i).isEmpty();
            Liquid.installAccent(u,item,0,16,empty?()->{}:()->inspect(groups.get(level),levels[level]));
            if(empty)item.setAlpha(.78f);
            u.pad(item,4,12,4,12);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
            int m=u.dp(3); lp.setMargins(m,0,m,0);
            row.addView(item,lp);
        }
        memory.addView(row);
        if (totalPracticed>0) {
            int pct=(int)Math.round(totalR/totalPracticed*100.0);
            int accent=pct>=85?u.green:pct>=70?u.amber:u.red;
            LinearLayout banner=u.row();
            banner.setMinimumHeight(u.dp(46));
            u.weight(banner,u.text(retentionLabel+"  "+pct+"%",14,accent,true));
            banner.addView(u.text(allRisk.isEmpty()?"状态良好":allRisk.size()+" 题有遗忘风险",13,u.muted,false));
            Runnable openRisk=()->{};
            if (!allRisk.isEmpty()) {
                banner.addView(u.space(5));
                banner.addView(u.icon("right",u.muted,14));
                String riskTitle=examMode?"考前高风险巩固":"高风险巩固";
                openRisk=()->a.start(selected(allRisk,null),riskTitle);
            }
            Liquid.installAccent(u,banner,accent,22,openRisk);
            u.pad(banner,16,12,14,12);
            memory.addView(u.gap(14));
            memory.addView(banner);
        }
        memory.addView(u.gap(14));
        memory.addView(u.text("当天纠正的题明天再测。至少两天分别答对才计入跨日答对。",13,u.muted,false));
        if (!due.isEmpty()) {
            memory.addView(u.gap(14));
            memory.addView(u.clearButton("到期复习 · "+due.size()+" 题",()->a.start(due,"到期复习")));
        }
        LinearLayout chapters=card(p,"各章练习进度");
        for(int i=0;i<topics.length();i++) {
            String title=topics.optString(i);
            List<Entry> entries=byChapter.get(i);
            List<Entry> riskRows=chapterRisk.get(i);
            int chColor=u.blue;
            LinearLayout chBlock=u.col();
            u.pad(chBlock,10,12,10,12);
            LinearLayout line=u.row();
            u.weight(line,u.text(title,15,u.ink,false));
            if (practiced[i]>0) {
                int chPct=(int)Math.round(sumR[i]/practiced[i]*100.0);
                chColor=chPct>=85?u.green:chPct>=70?u.amber:u.red;
                TextView pill=u.text(chPct+"%",12,chColor,true);
                pill.setGravity(Gravity.CENTER);
                pill.setMinWidth(u.dp(48));
                pill.setFontFeatureSettings("tnum");
                android.graphics.drawable.GradientDrawable pillBg=u.well(14,chColor);
                pill.setBackground(pillBg);
                if(pillBg instanceof Surface)((Surface)pillBg).bind(pill);
                u.floatView(pill,u.dark?1.5f:2.2f);
                u.pad(pill,10,4,10,4);
                line.addView(pill);
                line.addView(u.space(8));
            }
            TextView progress=u.text(practiced[i]+" / "+entries.size(),14,u.muted,false);
            progress.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            progress.setMinWidth(u.dp(54));
            progress.setFontFeatureSettings("tnum");
            line.addView(progress);
            if (!entries.isEmpty()) {
                line.addView(u.space(6)); line.addView(u.icon("right",u.muted,15));
                Liquid.installGhost(u,chBlock,16,0,2,()->inspect(entries,title,riskRows));
            }
            chBlock.addView(line);
            if (!entries.isEmpty()) {
                chBlock.addView(u.gap(8));
                float chRatio=practiced[i]>0?(float)practiced[i]/entries.size():0f;
                chBlock.addView(new GlassBar(u,chRatio,chColor,Math.min(i,7)*30L),
                        new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,u.dp(6.5f)));
            }
            if (i>0) u.rule(chapters,0);
            LinearLayout.LayoutParams chLp=new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT);
            chLp.leftMargin=-u.dp(10); chLp.rightMargin=-u.dp(10);
            chapters.addView(chBlock,chLp);
        }
        return a.pageScroll(p);
    }

    /** 3D cylindrical Liquid Glass tube for the 7-day activity chart. Renders a hollow
     * refractive crystal vessel (Fresnel edge thickening, longitudinal specular ribbons,
     * dome catchlights) wrapping an inset glowing sapphire liquid column with top meniscus
     * and dynamic GlassLight rim tracking. Zero per-frame allocations. */
    private static final class GlassTube extends View {
        private final Ui ui;
        private final float targetRatio;
        private final boolean isToday;
        private final long delayMs;
        private final Path clipPath=new Path();
        private final RectF tubeRect=new RectF();
        private final RectF liqRect=new RectF();
        private final RectF streakRect=new RectF();
        private final RectF arcRect=new RectF();
        private final Matrix mat=new Matrix();
        private final float[] lightSample=new float[4];
        private final Runnable lightTick=this::invalidate;

        private final Paint wallHorizPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wallVertPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint leftRibPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rightRibPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint frontRibPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint domeTopPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint domeBotPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liqVertPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liqHorizPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liqRibPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liqMeniscusGlowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liqMeniscusArcPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liqCausticPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liqRimPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outerRimPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint liveRimPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flatPaint=new Paint(Paint.ANTI_ALIAS_FLAG);

        private LinearGradient liqVertGrad, liqRibGrad;
        private RadialGradient domeTopGrad, domeBotGrad, meniscusGrad, causticGrad, liveRimGrad;
        private ValueAnimator fillAnim;
        private float fillProgress;
        private boolean animatedIn;

        GlassTube(Ui ui,float ratio,boolean isToday,long delayMs) {
            super(ui.c);
            this.ui=ui;
            this.targetRatio=Liquid.clamp(ratio);
            this.isToday=isToday;
            this.delayMs=delayMs;
            this.fillProgress=this.targetRatio>0f?0f:1f;

            liqMeniscusArcPaint.setStyle(Paint.Style.STROKE);
            liqMeniscusArcPaint.setStrokeCap(Paint.Cap.ROUND);
            liqMeniscusArcPaint.setStrokeWidth(Math.max(1f,ui.density*1.05f));
            liqMeniscusArcPaint.setColor(ui.dark?0xe2eefaff:0xf2ffffff);

            liqRimPaint.setStyle(Paint.Style.STROKE);
            liqRimPaint.setStrokeWidth(Math.max(1f,ui.density*.95f));

            outerRimPaint.setStyle(Paint.Style.STROKE);
            outerRimPaint.setStrokeWidth(Math.max(1f,ui.density*1.05f));

            liveRimPaint.setStyle(Paint.Style.STROKE);
            liveRimPaint.setStrokeWidth(Math.max(1f,ui.density*1.3f));

            domeTopGrad=new RadialGradient(0f,0f,1f,
                    ui.dark?0x6ceef7ff:0xecffffff,0x00ffffff,Shader.TileMode.CLAMP);
            domeTopPaint.setShader(domeTopGrad);

            domeBotGrad=new RadialGradient(0f,0f,1f,
                    ui.dark?0x427ec4ff:0x5ca4d6ff,0x0080c4ff,Shader.TileMode.CLAMP);
            domeBotPaint.setShader(domeBotGrad);

            meniscusGrad=new RadialGradient(0f,0f,1f,
                    new int[]{0xb8ecfcff,0x5872caff,0x0058b0ff},
                    new float[]{0f,.46f,1f},Shader.TileMode.CLAMP);
            liqMeniscusGlowPaint.setShader(meniscusGrad);

            causticGrad=new RadialGradient(0f,0f,1f,
                    new int[]{ui.dark?0x848ce4ff:0x6e80dcff,ui.dark?0x2e3494ff:0x222682f0,0x002682f0},
                    new float[]{0f,.52f,1f},Shader.TileMode.CLAMP);
            liqCausticPaint.setShader(causticGrad);

            int liveHi=this.targetRatio>0f||isToday
                    ?(ui.dark?0xdcf0faff:0xf8ffffff)
                    :(ui.dark?0xb4e2f2ff:0xecffffff);
            liveRimGrad=new RadialGradient(0f,0f,1f,
                    new int[]{liveHi,Ui.alpha(liveHi,ui.dark?72:88),liveHi&0x00ffffff},
                    new float[]{0f,.48f,1f},Shader.TileMode.CLAMP);
            liveRimPaint.setShader(liveRimGrad);
        }

        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
            super.onSizeChanged(w,h,oldw,oldh);
            if (w<=0 || h<=0) return;
            float r=Math.min(w,h)*.5f;
            tubeRect.set(0f,0f,w,h);
            clipPath.rewind();
            clipPath.addRoundRect(tubeRect,r,r,Path.Direction.CW);
            boolean dark=ui.dark;

            // Cylindrical Fresnel wall thickness (brighter/denser tangential edges, clear recessed center)
            wallHorizPaint.setShader(new LinearGradient(0f,0f,w,0f,
                    dark?new int[]{0x48bce0ff,0x206888b0,0x0e060a12,0x0a050810,0x1e5c7eaa,0x3ca2c8f4}
                        :new int[]{0x6cb4cee8,0x2cdceaf8,0x12eef5fc,0x16d2e2f2,0x30c2d6ec,0x609ebad8},
                    new float[]{0f,.16f,.38f,.66f,.86f,1f},Shader.TileMode.CLAMP));

            // Vertical cavity depth + dome lens luminance
            wallVertPaint.setShader(new LinearGradient(0f,0f,0f,h,
                    dark?new int[]{0x38d8eeff,0x0a101826,0x060b121e,0x2a6eb2ff}
                        :new int[]{0x9cffffff,0x147490b0,0x08ffffff,0x58ffffff},
                    new float[]{0f,.15f,.80f,1f},Shader.TileMode.CLAMP));

            // Longitudinal left-wall specular ribbon & right-wall cool return filament
            leftRibPaint.setShader(new LinearGradient(0f,r*.45f,0f,h-r*.45f,
                    dark?new int[]{0x00ffffff,0x58eaf6ff,0x30cae4ff,0x20a4ccff,0x00ffffff}
                        :new int[]{0x00ffffff,0xe4ffffff,0xb0ffffff,0x86ffffff,0x00ffffff},
                    new float[]{0f,.16f,.52f,.84f,1f},Shader.TileMode.CLAMP));

            rightRibPaint.setShader(new LinearGradient(0f,r*.6f,0f,h-r*.6f,
                    dark?new int[]{0x00ffffff,0x2886c4ff,0x1a86c4ff,0x00ffffff}
                        :new int[]{0x00ffffff,0x78ffffff,0x4cdceeff,0x00ffffff},
                    new float[]{0f,.22f,.78f,1f},Shader.TileMode.CLAMP));

            // Subtle continuous front-glass glaze drawn over liquid so fluid reads as enclosed inside glass
            frontRibPaint.setShader(new LinearGradient(0f,r*.35f,0f,h-r*.35f,
                    dark?new int[]{0x00ffffff,0x40ffffff,0x22e4f4ff,0x2ce4f4ff,0x00ffffff}
                        :new int[]{0x00ffffff,0x7cffffff,0x44ffffff,0x54ffffff,0x00ffffff},
                    new float[]{0f,.14f,.50f,.86f,1f},Shader.TileMode.CLAMP));

            // Translucent layered sapphire liquid vertical gradient (unit height, scaled in onDraw)
            liqVertGrad=new LinearGradient(0f,0f,0f,1f,
                    isToday?(dark?new int[]{0xde9ee4ff,0xcc48aaff,0xc01876f5,0xd83c9cff}
                                 :new int[]{0xd87ad0ff,0xcc2a92ff,0xc40066e6,0xd8288cff})
                           :(dark?new int[]{0xd27ccaff,0xc23492fa,0xb81464dc,0xce2e86f4}
                                 :new int[]{0xce70c0ff,0xc22886f5,0xba0e62da,0xce2882f2}),
                    new float[]{0f,.32f,.72f,1f},Shader.TileMode.CLAMP);
            liqVertPaint.setShader(liqVertGrad);

            // Cylindrical horizontal shading across the liquid column
            liqHorizPaint.setShader(new LinearGradient(0f,0f,w,0f,
                    new int[]{0x4204245e,0x2a94e6ff,0x10ffffff,0x14083478,0x40042054},
                    new float[]{0f,.24f,.48f,.78f,1f},Shader.TileMode.CLAMP));

            // Internal glossy highlight strip on the liquid column (unit height, scaled in onDraw)
            liqRibGrad=new LinearGradient(0f,0f,0f,1f,
                    new int[]{0xaeffffff,0x6aeaf8ff,0x44cceeff,0x6eeaf8ff},
                    new float[]{0f,.24f,.68f,1f},Shader.TileMode.CLAMP);
            liqRibPaint.setShader(liqRibGrad);

            liqRimPaint.setShader(new LinearGradient(0f,0f,0f,h,
                    new int[]{0xc8f0fcff,0x4a7ecaff,0x82a0e4ff},
                    new float[]{0f,.52f,1f},Shader.TileMode.CLAMP));

            outerRimPaint.setShader(new LinearGradient(0f,0f,w,h,
                    dark?new int[]{0xc4edf6ff,0x3c6882a8,0x2a4a6282,0x8c9ec8f2}
                        :new int[]{0xf8ffffff,0x689cb6d4,0x4c82a0c0,0xdcffffff},
                    new float[]{0f,.34f,.68f,1f},Shader.TileMode.CLAMP));
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (ui.glass) ui.light.register(this,lightTick);
            if (targetRatio>0f && !animatedIn) {
                animatedIn=true;
                if (ValueAnimator.areAnimatorsEnabled()) {
                    fillAnim=ValueAnimator.ofFloat(0f,1f);
                    fillAnim.setStartDelay(delayMs);
                    fillAnim.setDuration(380L);
                    fillAnim.setInterpolator(ui.smooth);
                    fillAnim.addUpdateListener(a->{
                        fillProgress=(float)a.getAnimatedValue();
                        invalidate();
                    });
                    fillAnim.start();
                } else {
                    fillProgress=1f;
                    invalidate();
                }
            }
        }

        @Override protected void onDetachedFromWindow() {
            ui.light.unregister(this);
            if (fillAnim!=null) {
                fillAnim.cancel();
                fillAnim=null;
                fillProgress=1f;
            }
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            float w=getWidth(), h=getHeight();
            if (w<=0f || h<=0f) return;
            float r=Math.min(w,h)*.5f;

            if (!ui.glass) {
                flatPaint.setColor(ui.bg);
                c.drawRoundRect(0f,0f,w,h,r,r,flatPaint);
                if (targetRatio>0f) {
                    float minH=Math.max(w*.75f,ui.dp(10));
                    float fullH=minH+(h-minH)*targetRatio;
                    float drawH=minH*.4f+(fullH-minH*.4f)*fillProgress;
                    float lr=Math.min(r,drawH*.5f);
                    flatPaint.setColor(isToday?ui.blue:ui.mix(ui.blue,ui.surface,.14f));
                    c.drawRoundRect(0f,h-drawH,w,h,lr,lr,flatPaint);
                }
                return;
            }

            int sc=c.save();
            c.clipPath(clipPath);

            // Layer 1: Hollow crystal cylinder interior (Fresnel walls + cavity depth)
            c.drawRect(0f,0f,w,h,wallHorizPaint);
            c.drawRect(0f,0f,w,h,wallVertPaint);

            // Hollow tube specular ribbons & dome catchlights
            streakRect.set(w*.18f,r*.45f,w*.33f,h-r*.45f);
            float ribR=(streakRect.right-streakRect.left)*.5f;
            c.drawRoundRect(streakRect,ribR,ribR,leftRibPaint);

            streakRect.set(w*.76f,r*.60f,w*.86f,h-r*.60f);
            float rightRibR=(streakRect.right-streakRect.left)*.5f;
            c.drawRoundRect(streakRect,rightRibR,rightRibR,rightRibPaint);

            mat.setScale(w*.50f,r*.60f);
            mat.postTranslate(w*.34f,r*.42f);
            domeTopGrad.setLocalMatrix(mat);
            c.drawRoundRect(0f,0f,w,r*1.5f,r,r,domeTopPaint);

            mat.setScale(w*.54f,r*.62f);
            mat.postTranslate(w*.60f,h-r*.38f);
            domeBotGrad.setLocalMatrix(mat);
            c.drawRoundRect(0f,h-r*1.5f,w,h,r,r,domeBotPaint);

            // Layer 2: Inset glowing translucent liquid column
            if (targetRatio>0f && fillProgress>.005f) {
                float wall=Math.max(1.2f,ui.density*1.4f);
                float innerW=Math.max(2f,w-2f*wall);
                float innerH=Math.max(innerW,h-2f*wall);
                float minH=innerW;
                float fullH=minH+(innerH-minH)*targetRatio;
                float drawH=minH*.55f+(fullH-minH*.55f)*fillProgress;
                float liqTop=h-wall-drawH;
                float liqBot=h-wall;
                float lr=Math.min(innerW*.5f,drawH*.5f);
                liqRect.set(wall,liqTop,w-wall,liqBot);

                // Translucent sapphire body
                mat.setScale(1f,Math.max(1f,drawH));
                mat.postTranslate(0f,liqTop);
                liqVertGrad.setLocalMatrix(mat);
                c.drawRoundRect(liqRect,lr,lr,liqVertPaint);

                // 3D horizontal cylindrical shading over liquid
                c.drawRoundRect(liqRect,lr,lr,liqHorizPaint);

                // Luminous bottom internal caustic pool
                mat.setScale(innerW*.72f,Math.min(drawH*.56f,innerW*1.25f));
                mat.postTranslate(w*.50f,liqBot-lr*.42f);
                causticGrad.setLocalMatrix(mat);
                c.drawRoundRect(liqRect,lr,lr,liqCausticPaint);

                // Wet internal left-third vertical specular ribbon
                if (drawH>lr*1.1f) {
                    float ribTop=liqTop+lr*.48f;
                    float ribBot=liqBot-lr*.48f;
                    streakRect.set(wall+innerW*.16f,ribTop,wall+innerW*.35f,ribBot);
                    float lrr=(streakRect.right-streakRect.left)*.5f;
                    mat.setScale(1f,Math.max(1f,ribBot-ribTop));
                    mat.postTranslate(0f,ribTop);
                    liqRibGrad.setLocalMatrix(mat);
                    c.drawRoundRect(streakRect,lrr,lrr,liqRibPaint);
                }

                // Luminous top liquid meniscus glow + crisp crescent arc
                mat.setScale(innerW*.58f,Math.max(lr*.78f,ui.density*4f));
                mat.postTranslate(w*.50f,liqTop+lr*.38f);
                meniscusGrad.setLocalMatrix(mat);
                c.drawRoundRect(liqRect,lr,lr,liqMeniscusGlowPaint);

                float insetArc=liqMeniscusArcPaint.getStrokeWidth()*.65f;
                arcRect.set(wall+insetArc,liqTop+insetArc,w-wall-insetArc,liqTop+2f*lr-insetArc);
                c.drawArc(arcRect,202f,136f,false,liqMeniscusArcPaint);

                // Crisp liquid inner rim
                float ld=liqRimPaint.getStrokeWidth()*.5f;
                c.drawRoundRect(wall+ld,liqTop+ld,w-wall-ld,liqBot-ld,
                        Math.max(0f,lr-ld),Math.max(0f,lr-ld),liqRimPaint);

                // Continuous front glass glaze over the liquid column so it sits inside the vessel
                streakRect.set(w*.20f,r*.38f,w*.31f,h-r*.38f);
                float fgR=(streakRect.right-streakRect.left)*.5f;
                c.drawRoundRect(streakRect,fgR,fgR,frontRibPaint);
            }
            c.restoreToCount(sc);

            // Layer 3: Outer crystal bevel rim + live GlassLight specular reflection
            float od=outerRimPaint.getStrokeWidth()*.5f;
            c.drawRoundRect(od,od,w-od,h-od,Math.max(0f,r-od),Math.max(0f,r-od),outerRimPaint);

            if (ValueAnimator.areAnimatorsEnabled()) {
                ui.light.sample(this,lightSample);
                float dx=lightSample[0], dy=lightSample[1], energy=lightSample[2];
                float lrd=liveRimPaint.getStrokeWidth()*.5f;
                mat.setScale(Math.max(w*1.15f,20f*ui.density),Math.max(h*.44f,28f*ui.density));
                mat.postTranslate(w*.5f+dx*w*.72f,h*.5f+dy*h*.50f);
                liveRimGrad.setLocalMatrix(mat);
                float baseVis=targetRatio>0f||isToday?(ui.dark?.88f:.96f):(ui.dark?.68f:.82f);
                liveRimPaint.setAlpha(Math.min(255,Math.round(255f*(.42f+.58f*energy)*baseVis)));
                c.drawRoundRect(lrd,lrd,w-lrd,h-lrd,Math.max(0f,r-lrd),Math.max(0f,r-lrd),liveRimPaint);
            }
        }
    }

    /** Recessed horizontal Liquid Glass progress tube for per-chapter mastery bars. */
    private static final class GlassBar extends View {
        private final Ui ui;
        private final float targetRatio;
        private final int accent;
        private final long delayMs;
        private final Path clipPath=new Path();
        private final RectF barRect=new RectF();
        private final RectF fillRect=new RectF();
        private final Matrix mat=new Matrix();

        private final Paint trackPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackRimPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillBasePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillCylPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gleamPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tipPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flatPaint=new Paint(Paint.ANTI_ALIAS_FLAG);

        private LinearGradient fillBaseGrad;
        private RadialGradient tipGrad;
        private ValueAnimator fillAnim;
        private float fillProgress;
        private boolean animatedIn;

        GlassBar(Ui ui,float ratio,int accent,long delayMs) {
            super(ui.c);
            this.ui=ui;
            this.targetRatio=Liquid.clamp(ratio);
            this.accent=accent;
            this.delayMs=delayMs;
            this.fillProgress=this.targetRatio>0f?0f:1f;

            trackRimPaint.setStyle(Paint.Style.STROKE);
            trackRimPaint.setStrokeWidth(Math.max(1f,ui.density*.75f));

            tipGrad=new RadialGradient(0f,0f,1f,
                    new int[]{0xd8ffffff,Ui.alpha(ui.mix(accent,Color.WHITE,.55f),110),0x00ffffff},
                    new float[]{0f,.45f,1f},Shader.TileMode.CLAMP);
            tipPaint.setShader(tipGrad);
        }

        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
            super.onSizeChanged(w,h,oldw,oldh);
            if (w<=0 || h<=0) return;
            float r=h*.5f;
            barRect.set(0f,0f,w,h);
            clipPath.rewind();
            clipPath.addRoundRect(barRect,r,r,Path.Direction.CW);
            boolean dark=ui.dark;

            trackPaint.setShader(new LinearGradient(0f,0f,0f,h,
                    dark?new int[]{0x38a6c8ec,0x140a101a,0x10080d16,0x2e82a8d4}
                        :new int[]{0x58a8c0dc,0x1edeeaf6,0x16edf4fc,0x489eb8d6},
                    new float[]{0f,.32f,.70f,1f},Shader.TileMode.CLAMP));

            trackRimPaint.setShader(new LinearGradient(0f,0f,0f,h,
                    dark?new int[]{0x76d4e8ff,0x24566c88,0x5898bce0}
                        :new int[]{0xd8ffffff,0x4488a4c2,0xa8e0eefc},
                    new float[]{0f,.50f,1f},Shader.TileMode.CLAMP));

            int hi=ui.mix(accent,Color.WHITE,dark?.34f:.38f);
            int deep=ui.mix(accent,dark?0xff061020:0xff0c1c36,dark?.22f:.12f);
            fillBaseGrad=new LinearGradient(0f,0f,1f,0f,
                    new int[]{Ui.alpha(deep,dark?210:204),Ui.alpha(accent,dark?224:218),Ui.alpha(hi,dark?238:232)},
                    new float[]{0f,.58f,1f},Shader.TileMode.CLAMP);
            fillBasePaint.setShader(fillBaseGrad);

            fillCylPaint.setShader(new LinearGradient(0f,0f,0f,h,
                    new int[]{0x72ffffff,0x18ffffff,0x00000000,0x36000000},
                    new float[]{0f,.34f,.66f,1f},Shader.TileMode.CLAMP));

            gleamPaint.setColor(dark?0x94f0f8ff:0xb8ffffff);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (targetRatio>0f && !animatedIn) {
                animatedIn=true;
                if (ValueAnimator.areAnimatorsEnabled()) {
                    fillAnim=ValueAnimator.ofFloat(0f,1f);
                    fillAnim.setStartDelay(delayMs);
                    fillAnim.setDuration(380L);
                    fillAnim.setInterpolator(ui.smooth);
                    fillAnim.addUpdateListener(a->{
                        fillProgress=(float)a.getAnimatedValue();
                        invalidate();
                    });
                    fillAnim.start();
                } else {
                    fillProgress=1f;
                    invalidate();
                }
            }
        }

        @Override protected void onDetachedFromWindow() {
            if (fillAnim!=null) {
                fillAnim.cancel();
                fillAnim=null;
                fillProgress=1f;
            }
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            float w=getWidth(), h=getHeight();
            if (w<=0f || h<=0f) return;
            float r=h*.5f;

            if (!ui.glass) {
                flatPaint.setColor(ui.bg);
                c.drawRoundRect(0f,0f,w,h,r,r,flatPaint);
                if (targetRatio>0f && fillProgress>.005f) {
                    float fw=Math.max(h,w*targetRatio*fillProgress);
                    flatPaint.setColor(accent);
                    c.drawRoundRect(0f,0f,Math.min(w,fw),h,r,r,flatPaint);
                }
                return;
            }

            int sc=c.save();
            c.clipPath(clipPath);
            c.drawRect(0f,0f,w,h,trackPaint);

            if (targetRatio>0f && fillProgress>.005f) {
                float wall=Math.max(.75f,ui.density*.75f);
                float innerH=Math.max(2f,h-2f*wall);
                float innerW=Math.max(innerH,w-2f*wall);
                float fullW=Math.max(innerH,innerW*targetRatio);
                float drawW=Math.max(innerH,fullW*fillProgress);
                float fr=innerH*.5f;
                fillRect.set(wall,wall,wall+drawW,h-wall);

                mat.setScale(Math.max(1f,drawW),1f);
                mat.postTranslate(wall,0f);
                fillBaseGrad.setLocalMatrix(mat);
                c.drawRoundRect(fillRect,fr,fr,fillBasePaint);
                c.drawRoundRect(fillRect,fr,fr,fillCylPaint);

                // Crisp top glass reflection streak along liquid fill
                float streakH=Math.max(1f,innerH*.26f);
                if (drawW>innerH*1.1f) {
                    c.drawRoundRect(wall+fr*.55f,wall+innerH*.13f,wall+drawW-fr*.55f,
                            wall+innerH*.13f+streakH,streakH*.5f,streakH*.5f,gleamPaint);
                }

                // Luminous leading-tip meniscus gleam
                mat.setScale(innerH*1.1f,innerH*.85f);
                mat.postTranslate(wall+drawW-fr*.42f,h*.5f);
                tipGrad.setLocalMatrix(mat);
                c.drawRoundRect(fillRect,fr,fr,tipPaint);
            }
            c.restoreToCount(sc);

            float rd=trackRimPaint.getStrokeWidth()*.5f;
            c.drawRoundRect(rd,rd,w-rd,h-rd,Math.max(0f,r-rd),Math.max(0f,r-rd),trackRimPaint);
        }
    }

    View forecast() {
        LinearLayout p=page("明日预告");
        LocalDate date=LocalDate.now().plusDays(1);
        long now=date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        JSONObject plan=Planner.build(a.bank,a.state,now,null);
        JSONObject phase=Planner.stage(a.bank,a.state.optJSONObject("profile"),date.toString());
        JSONArray items=plan.optJSONArray("items");
        LinearLayout intro=card(p,phase.optString("title"));
        LinearLayout meta=u.row();
        int sec=0;
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i);
            if (item==null) continue;
            JSONObject q=a.lookup.get(item.optString("id"));
            sec+=item.optInt("sec",q==null?0:Planner.cost(q));
        }
        String minsLabel=items.length()==0?"0 分钟":"约 "+Math.max(1,Math.round(sec/60f))+" 分钟";
        String[] badges={dateLabel(date.toString()),minsLabel,items.length()+" 题"};
        for (int i=0;i<badges.length;i++) {
            if (i>0) meta.addView(u.space(7));
            boolean highlight=i==2;
            TextView tag=u.text(badges[i],12,highlight?u.blue:u.muted,highlight);
            tag.setBackground(u.well(12,highlight?u.blue:0));
            u.pad(tag,10,5,10,5);
            meta.addView(tag);
        }
        intro.addView(meta);
        intro.addView(u.gap(10));
        intro.addView(u.text("按当前记录预计，继续练习后题目会随之调整。",13,u.muted,false));
        List<Entry> rows=new ArrayList<>();
        for(int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i), q=a.lookup.get(item.optString("id"));
            if (q!=null) rows.add(new Entry(q,Planner.label(Planner.kind(q))+"  ·  "+item.optString("why"),0));
        }
        if (rows.isEmpty()) p.addView(centered("明天暂时没有到期复习题，按章学完新题后会自动排入",15,u.muted,false));
        else list(p,rows,false);
        return a.pageScroll(p);
    }
}
