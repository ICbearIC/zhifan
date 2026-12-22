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
        hit.setBackground(u.well(19));
        hit.addView(u.icon(next ? "right" : "left",enabled ? u.blue : u.muted,18),
                new FrameLayout.LayoutParams(u.dp(18),u.dp(18),Gravity.CENTER));
        if (!enabled) hit.setAlpha(.36f);
        else u.press(hit,()->{
            month=month.plusMonths(next?1:-1);
            drawMonth(area,previewBox,log,false);
            if (ValueAnimator.areAnimatorsEnabled()) {
                area.setTranslationX(u.dp(next?14:-14));
                area.animate().translationX(0).setDuration(175).setInterpolator(u.smooth).start();
            }
        });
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
        u.pad(monthPill,14,7,11,7);
        monthPill.setMinimumHeight(u.dp(36));
        monthPill.setContentDescription("手动选择日期");
        monthPill.setBackground(u.well(19));
        monthPill.addView(u.text(month.getYear()+" 年 "+month.getMonthValue()+" 月",16,u.ink,true));
        monthPill.addView(u.space(4));
        monthPill.addView(u.icon("chevronDown",u.blue,14));
        u.press(monthPill,()->openDatePicker(area,previewBox,log));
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
        return a.scroll(p);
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
            chip.setBackground(u.well(18));
            u.press(chip,()->{
                if (!selected.add(group)) selected.remove(group);
                boolean on=selected.contains(group);
                chip.setSelected(on);
                chip.setBackground(on?u.well(18,u.blue):u.well(18));
                chip.setTextColor(on?(u.dark?0xffdceeff:u.blue):u.muted);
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
        return a.scroll(p);
    }

    // Only materialize visible batches. Searching and paging never change the day's replay set.
    private void list(LinearLayout parent,List<Entry> rows,boolean search) {
        LinearLayout results=u.col();
        if (search) {
            EditText field=new EditText(a);
            field.setSingleLine(); field.setTextSize(15); field.setTextColor(u.ink); field.setHintTextColor(u.muted);
            field.setBackground(u.round(u.surface,18)); u.pad(field,16,12,16,12);
            field.setHint("搜索题目、答案或考点");
            parent.setFocusableInTouchMode(true); parent.requestFocus();
            field.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
                public void onTextChanged(CharSequence s,int start,int before,int count) {}
                public void afterTextChanged(Editable s) {
                    String query=s.toString().trim().toLowerCase(Locale.ROOT);
                    List<Entry> filtered=new ArrayList<>();
                    for (Entry entry:rows) {
                        JSONObject q=entry.q;
                        String value=entry.detail+" "+q.optString("stem")+" "+q.optString("q")+" "+q.optString("a")
                                +" "+q.optString("concept")+" "+q.optString("options")+" "+q.optString("why");
                        if (value.toLowerCase(Locale.ROOT).contains(query)) filtered.add(entry);
                    }
                    results.removeAllViews(); batch(results,filtered,0);
                }
            });
            parent.addView(field); parent.addView(u.gap(12));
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
            return a.scroll(p);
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
            LinearLayout col=u.col(); col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.addView(centered(""+count,13,u.ink,true)); col.addView(u.gap(6));
            View bar=new View(a); bar.setBackground(u.round(count>0?u.blue:u.line,5));
            col.addView(bar,u.dp(14),u.dp(4+70*count/max));
            col.addView(u.gap(7));
            col.addView(centered(i==0?"今天":date.getMonthValue()+"/"+date.getDayOfMonth(),11,u.muted,false));
            u.press(col,()->a.open(()->day(date.toString())));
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
            LinearLayout item=u.col();
            item.addView(centered(""+groups.get(i).size(),22,i==1?u.red:i==3?u.green:u.blue,true));
            item.addView(u.gap(4)); item.addView(centered(levels[i],12,u.muted,false));
            if(!groups.get(i).isEmpty()) u.press(item,()->inspect(groups.get(level),levels[level]));
            u.weight(row,item);
        }
        memory.addView(row);
        if (totalPracticed>0) {
            int pct=(int)Math.round(totalR/totalPracticed*100.0);
            int accent=pct>=85?u.green:pct>=70?u.amber:u.red;
            LinearLayout banner=u.row();
            banner.setBackground(u.well(14,accent));
            u.pad(banner,14,10,14,10);
            u.weight(banner,u.text(retentionLabel+"  "+pct+"%",14,accent,true));
            banner.addView(u.text(allRisk.isEmpty()?"状态良好":allRisk.size()+" 题有遗忘风险",13,u.muted,false));
            if (!allRisk.isEmpty()) {
                banner.addView(u.space(5));
                banner.addView(u.icon("right",u.muted,14));
                String riskTitle=examMode?"考前高风险巩固":"高风险巩固";
                u.press(banner,()->a.start(selected(allRisk,null),riskTitle));
            }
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
            LinearLayout line=u.row(); u.pad(line,0,13,0,13);
            u.weight(line,u.text(title,15,u.ink,false));
            if (practiced[i]>0) {
                int chPct=(int)Math.round(sumR[i]/practiced[i]*100.0);
                int chColor=chPct>=85?u.green:chPct>=70?u.amber:u.red;
                TextView pill=u.text(chPct+"%",12,chColor,true);
                pill.setBackground(u.well(12,chColor));
                u.pad(pill,8,3,8,3);
                line.addView(pill);
                line.addView(u.space(8));
            }
            line.addView(u.text(practiced[i]+" / "+entries.size(),14,u.muted,false));
            if (!entries.isEmpty()) {
                line.addView(u.space(6)); line.addView(u.icon("right",u.muted,15));
                u.press(line,()->inspect(entries,title,riskRows));
            }
            if (i>0) u.rule(chapters,0);
            chapters.addView(line);
        }
        return a.scroll(p);
    }

    View forecast() {
        LinearLayout p=page("明日预告");
        LocalDate date=LocalDate.now().plusDays(1);
        long now=date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        JSONObject plan=Planner.build(a.bank,a.state,now,null);
        JSONObject phase=Planner.stage(a.bank,a.state.optJSONObject("profile"),date.toString());
        JSONArray items=plan.optJSONArray("items");
        LinearLayout intro=card(p,phase.optString("title"));
        intro.addView(u.text(dateLabel(date.toString())+"  ·  "+plan.optInt("minutes")+" 分钟  ·  "+items.length()+" 题",15,u.ink,false));
        intro.addView(u.gap(9));
        intro.addView(u.text("按当前记录预计，继续练习后题目会随之调整。",13,u.muted,false));
        List<Entry> rows=new ArrayList<>();
        for(int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i), q=a.lookup.get(item.optString("id"));
            if (q!=null) rows.add(new Entry(q,Planner.label(Planner.kind(q))+"  ·  "+item.optString("why"),0));
        }
        if (rows.isEmpty()) p.addView(centered("明天暂时没有待练题目",15,u.muted,false));
        else list(p,rows,false);
        return a.scroll(p);
    }
}
