package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A hidden slot occupies one unbreakable run; revealed answers use native
 * wrapping, punctuation and link accessibility, even across multiple lines. */
final class ClozeText extends TextView {
    private static final Pattern GAP = Pattern.compile("\\{\\{([^{}]+)\\}\\}");
    private static final int SPAN = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
    private static final int UNLOCK_MS = 660;
    private static final int COVER_MS = 460;
    private static final int COVER_STAGGER_MS = 54;
    private static final int COVER_MAX_SPAN_MS = 180;
    private final ArrayList<Gap> gaps = new ArrayList<>();
    private final IntConsumer tap;
    private final Ui ui;
    private final float d;
    private final int width;
    private final Paint metal = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pin = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ClozeFlame flame;
    private final Paint number = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint ghostPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Rect visibleRect = new Rect();
    private final boolean hasHiddenGaps;
    private long flashStart, coverStart;
    private boolean flashing, covering;
    private final Runnable lightTick = () -> {
        if (!flashing && !covering && isShown() && getWindowVisibility() == VISIBLE && getLocalVisibleRect(visibleRect)) {
            invalidate();
        }
    };
    private int coverCount;
    private float coverElapsedMs;
    private int answerAlpha = 255;

    static int count(String source) {
        Matcher m = GAP.matcher(source);
        int n = 0;
        while (m.find()) ++n;
        return n;
    }

    ClozeText(Ui ui, String source, boolean open, Set<Integer> shown, IntConsumer tap) {
        super(ui.c);
        this.tap = tap;
        this.ui = ui;
        d = ui.density;
        setTextSize(19);
        setTextColor(ui.ink);
        setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        setIncludeFontPadding(false);
        setPadding(0, ui.dp(15), 0, ui.dp(15));
        setLineSpacing(ui.dp(13), 1f);
        setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
        setHighlightColor(Color.TRANSPARENT);
        width = Math.round(Math.max(ui.dp(54), Math.min(ui.dp(74), getTextSize() * 2.9f)));
        number.setTextSize(Math.min(getTextSize() * .72f, width * .3f));
        number.setTypeface(getTypeface());
        number.setTextAlign(Paint.Align.CENTER);
        number.setColor(ui.dark ? 0xffdbf5ff : 0xff1d4e79);
        ghostPaint.setTextSize(getTextSize());
        ghostPaint.setTypeface(getTypeface());
        ghostPaint.setTextAlign(Paint.Align.CENTER);
        int edge = ui.dark ? 0xff438de8 : 0xff305675;
        int gleam = ui.dark ? 0xffbcf8ff : 0xff99dfff;
        metal.setShader(new LinearGradient(-1, 0, 1, 0,
                new int[]{Ui.alpha(edge, 0), edge, gleam, Color.WHITE, gleam, edge, Ui.alpha(edge, 0)},
                new float[]{0,.09f,.34f,.48f,.61f,.88f,1}, Shader.TileMode.CLAMP));
        int blue = ui.dark ? 0xff369fff : 0xff0072cf;
        halo.setShader(new RadialGradient(0, 0, 1, new int[]{blue, Ui.alpha(blue, 105), Ui.alpha(blue, 0)},
                new float[]{0, .47f, 1}, Shader.TileMode.CLAMP));
        white.setShader(new RadialGradient(0, 0, 1, Color.WHITE, 0x00ffffff, Shader.TileMode.CLAMP));

        SpannableStringBuilder text = new SpannableStringBuilder();
        Matcher m = GAP.matcher(source);
        int after = 0;
        while (m.find()) {
            FormulaText.append(text, source, after, m.start());
            int slot = gaps.size() + 1, start = text.length();
            boolean visible = open || shown.contains(slot);
            String answerText = m.group(1);
            if (visible) FormulaText.append(text, answerText, 0, answerText.length());
            else text.append("  ").append(Integer.toString(slot)).append("  ");
            Gap gap = new Gap(slot, start, text.length(), visible, answerText);
            gaps.add(gap);
            if (!visible) text.setSpan(new Space(slot), start, text.length(), SPAN);
            text.setSpan(gap, start, text.length(), SPAN);
            after = m.end();
        }
        FormulaText.append(text, source, after, source.length());
        boolean hidden = false;
        for (int i = 0; i < gaps.size(); i++) {
            if (!gaps.get(i).visible) { hidden = true; break; }
        }
        hasHiddenGaps = hidden;
        setText(text, BufferType.SPANNABLE);
        setMovementMethod(LinkMovementMethod.getInstance());
        setLongClickable(false);
    }

    int slotCount() { return gaps.size(); }

    private final class Gap extends ClickableSpan {
        final int slot, start, end;
        final boolean visible;
        final String answer;
        final CharSequence formattedAnswer;
        FormulaText.CenteredLayout ghostLayout;
        boolean flash, cover;
        int coverOrder;
        float x, baseline, half;
        Gap(int slot, int start, int end, boolean visible, String answer) {
            this.slot = slot;
            this.start = start;
            this.end = end;
            this.visible = visible;
            this.answer = answer;
            this.formattedAnswer = FormulaText.format(answer);
        }
        @Override public void updateDrawState(TextPaint p) {
            p.setUnderlineText(false);
            p.setColor(flash ? Ui.alpha(ui.blue, answerAlpha) : ui.blue);
        }
        @Override public void onClick(View v) { tap.accept(slot); }
    }

    private final class Space extends ReplacementSpan {
        final int slot;
        final String label;
        Space(int slot) { this.slot = slot; label = Integer.toString(slot); }
        @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (fm != null) paint.getFontMetricsInt(fm);
            return width;
        }
        @Override public void draw(Canvas c, CharSequence text, int start, int end,
                                   float x, int top, int y, int bottom, Paint p) {
            Gap g = slot >= 1 && slot <= gaps.size() ? gaps.get(slot - 1) : null;
            if (g != null && covering && g.cover) {
                float t = coverProgress(g);
                float settle = Liquid.smooth(Liquid.clamp((t - .22f) / .56f));
                number.setAlpha(Math.round(255 * WindowWave.ramp(t, .26f, .74f)));
                c.drawText(label, x + width * .5f, y - 2.8f * d - (1f - settle) * 3.8f * d, number);
                number.setAlpha(255);
            } else {
                c.drawText(label, x + width * .5f, y - 2.8f * d, number);
            }
        }
    }

    // Compare with the last rendered page, not the mutable turn. The final
    // tap only lights the last gap, even though it also checks the whole card.
    void flashNew(ClozeText previous) {
        transitionFrom(previous);
    }

    void transitionFrom(ClozeText previous) {
        if (!ui.glass || !ValueAnimator.areAnimatorsEnabled()) return;
        coverCount = 0;
        flashStart = coverStart = 0;
        coverElapsedMs = 0f;
        flashing = covering = false;
        for (int i = 0; i < Math.min(gaps.size(), previous.gaps.size()); ++i) {
            Gap here = gaps.get(i);
            Gap prev = previous.gaps.get(i);
            here.flash = here.visible && !prev.visible;
            here.cover = !here.visible && prev.visible;
            if (here.cover) here.coverOrder = coverCount++;
            flashing |= here.flash;
            covering |= here.cover;
        }
        if (flashing) flame = new ClozeFlame(ui);
        if (flashing || covering) invalidate();
    }

    private float coverProgress(Gap g) {
        if (!covering || !g.cover) return 1f;
        float step = coverCount <= 1 ? 0f
                : Math.min(COVER_STAGGER_MS, COVER_MAX_SPAN_MS / (float) (coverCount - 1));
        return Liquid.clamp((coverElapsedMs - g.coverOrder * step) / (float) COVER_MS);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        Layout layout = getLayout();
        if (layout == null) return;
        for (Gap g : gaps) {
            int line = layout.getLineForOffset(g.start);
            float start = layout.getPrimaryHorizontal(g.start);
            float end = start + width * (layout.isRtlCharAt(g.start) ? -1 : 1);
            if (g.visible) {
                end = g.end >= layout.getLineEnd(line)
                        ? layout.getLineRight(line) : layout.getPrimaryHorizontal(g.end);
            }
            g.x = (start + end) * .5f;
            g.half = Math.max(10 * d, Math.abs(end - start) * .5f);
            g.baseline = layout.getLineBaseline(line);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (ui.glass && hasHiddenGaps && ui.light != null) ui.light.register(this, lightTick);
    }

    @Override protected void onDetachedFromWindow() {
        if (ui.light != null) ui.light.unregister(this, lightTick);
        flashing = false;
        covering = false;
        flame = null;
        super.onDetachedFromWindow();
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        boolean motion = ui.glass && ValueAnimator.areAnimatorsEnabled();
        long now = SystemClock.uptimeMillis();
        if (flashing && flashStart == 0) flashStart = now;
        if (covering && coverStart == 0) coverStart = now;
        float age = (now - flashStart) / (float) UNLOCK_MS;
        if (!motion || age >= 1) {
            flashing = false;
            flame = null;
        }
        float totalCoverMs = COVER_MS + (coverCount <= 1 ? 0f
                : Math.min(COVER_STAGGER_MS * (coverCount - 1), COVER_MAX_SPAN_MS));
        coverElapsedMs = covering ? (now - coverStart) : 0f;
        if (!motion || coverElapsedMs >= totalCoverMs) {
            covering = false;
        }
        float seconds = !motion ? 0f : ((!flashing && !covering && ui.light != null) ? ui.light.phaseSec() : (now % 60000L) * .001f);
        c.save();
        c.translate(getTotalPaddingLeft(), getTotalPaddingTop());
        for (int i = 0; i < gaps.size(); ++i) {
            Gap g = gaps.get(i);
            if (!g.visible) {
                if (covering && g.cover) drawCoverGap(c, g, seconds, coverProgress(g));
                else drawGap(c, g, seconds);
            } else if (flashing && g.flash) {
                unlock(c, g, age);
            }
        }
        c.restore();
        // Let the light pass first. Fade the newly revealed span as a
        // whole so a line break never exposes the end of an answer early.
        answerAlpha = flashing ? Math.round(255*WindowWave.ramp(age,.08f,.30f)) : 255;
        super.onDraw(c);
        if (covering && motion) drawCoverGhosts(c);
        if (motion && isShown() && getWindowVisibility() == VISIBLE && (flashing || covering)) {
            postInvalidateOnAnimation();
        }
    }

    private static void light(Canvas c, Paint p, float x, float y, float rx, float ry, float strength) {
        if (strength < .005f) return;
        p.setAlpha(Math.round(255 * Math.min(1, strength)));
        c.save();
        c.translate(x, y);
        c.scale(rx, ry);
        c.drawCircle(0, 0, 1, p);
        c.restore();
    }

    private void line(Canvas c, float half, float strength) {
        pin.setColor(ui.dark ? 0xff58bdff : 0xff23537b);
        pin.setAlpha(Math.round(215 * strength));
        c.drawRoundRect(-half, -.85f*d, half, .85f*d, d, d, pin);
        metal.setAlpha(Math.round(255 * strength));
        c.save();
        c.scale(half, d);
        c.drawRect(-1, -.72f, 1, .19f, metal);
        c.restore();
    }

    private void drawGap(Canvas c, Gap g, float seconds) {
        float half = g.half - 3*d;
        c.save();
        c.translate(g.x, g.baseline + d);
        if (ui.glass) drawGapBody(c, g, half, seconds, 1f);
        line(c, half, 1);
        c.restore();
    }

    private void drawGapBody(Canvas c, Gap g, float half, float seconds, float idleGain) {
        if (idleGain <= .005f) return;
        float phase = seconds * 2.094395f + g.slot * 2.4f;
        float focus = .66f * half * (float) Math.sin(phase);
        light(c, halo, 0, 0, half * 1.09f, 10*d, (ui.dark ? .50f : .34f) * idleGain);
        light(c, halo, 0, 0, half, 3.6f*d, .78f * idleGain);
        // Overlapping soft plumes flow along the metal. The two waves
        // travel at different speeds so neighbouring tips rise in turns.
        for (int i = 0; i < 9; ++i) {
            float u = (i - 4) * .205f;
            float wave = .5f + .31f*(float)Math.sin(1.45f*phase + .98f*i)
                    + .19f*(float)Math.sin(2.75f*phase - 1.57f*i);
            float drift = (float)Math.sin(phase + i*1.22f);
            float x = half*u + d*drift;
            float heat = (1 - u*u*.78f)*(.35f + .65f*wave);
            float height = (4.5f + 11*heat)*d;
            light(c, halo, x, -.24f*height, half*.30f, height,
                    (ui.dark ? .42f : .29f)*heat*idleGain);
            light(c, halo, x + 1.4f*d*drift, -.66f*height, half*.14f, height*.69f,
                    (ui.dark ? .26f : .16f)*heat*idleGain);
            light(c, white, x, -.8f*d, .50f*d, height*.76f, .32f*heat*idleGain);
        }
        for (int i = 0; i < 5; ++i) {
            float f = (seconds * .5f + .38197f*i + g.slot * .23f) % 1;
            float x = half * (.81f*(float)Math.sin(2.4*i + g.slot) + .08f*(float)Math.sin(phase + i));
            float y = (2 + 12*f) * d * (i%3 == 0 ? .6f : -1);
            pin.setColor(ui.dark ? 0xffc3f3ff : 0xff3286c8);
            pin.setAlpha(Math.round(550*f*(1-f)*idleGain));
            c.drawCircle(x, y, d*(.39f+.11f*(i%3)), pin);
        }
        light(c, white, focus, 0, 7*d, 2.5f*d, .88f * idleGain);
    }

    private void drawCoverGap(Canvas c, Gap g, float seconds, float t) {
        float half = g.half - 3*d;
        float ease = 1f - (1f - t) * (1f - t) * (1f - t);
        c.save();
        c.translate(g.x, g.baseline + d);
        if (ui.glass) {
            // Contracting luminous veil mist sealing inward over the blank
            float veil = WindowWave.ramp(t, 0f, .16f) * (1f - WindowWave.ramp(t, .32f, .86f));
            float vx = half * (1.48f - .44f * ease);
            float vy = d * (17f - 10f * ease);
            light(c, halo, 0, -5f * d * (1f - ease), vx, vy, veil * (ui.dark ? .76f : .48f));
            light(c, white, 0, -3.5f * d * (1f - ease), vx * .56f, vy * .48f, veil * (ui.dark ? .34f : .20f));

            // 7 inward-converging light motes gathering back into the metal bar
            for (int i = 0; i < 7; ++i) {
                int seed = i * 29 + g.slot * 41;
                float delay = (seed % 7) * .022f;
                float p = Liquid.clamp((t - delay) / .74f);
                if (p <= 0f || p >= 1f) continue;
                float inv = 1f - p;
                float pull = inv * inv;
                float ox = half * ((((i - 3) * .31f) + .12f * (float) Math.sin(seed)) * (.55f + .65f * pull));
                float oy = ((i % 2 == 0 ? -1f : 1f) * (5f + (seed % 9) * 1.4f) * d) * pull;
                float amp = WindowWave.ramp(p, 0f, .16f) * (1f - WindowWave.ramp(p, .58f, 1f));
                float r = d * (.52f + .16f * (i % 3));
                light(c, halo, ox, oy, r * 3.8f, r * 2.4f, amp * (ui.dark ? .56f : .38f));
                pin.setColor(ui.dark ? 0xffd2f6ff : 0xff2889d6);
                pin.setAlpha(Math.round(235 * amp));
                c.drawCircle(ox, oy, r, pin);
            }

            // Smooth crossfade into the resting idle glow
            float idleGain = WindowWave.ramp(t, .36f, .96f);
            drawGapBody(c, g, half, seconds, idleGain);

            // Brief bright center condensation sheen as the bar locks in
            float sheen = WindowWave.ramp(t, .06f, .28f) * (1f - WindowWave.ramp(t, .38f, .82f));
            light(c, white, 0, 0, Math.max(8f * d, half * (.42f + .38f * ease)), 3.2f * d, sheen * (ui.dark ? .92f : .62f));
        }
        float barRaw = Liquid.clamp((t - .04f) / .48f);
        float barGrow = 1f - (1f - barRaw) * (1f - barRaw) * (1f - barRaw);
        float barAlpha = WindowWave.ramp(t, .02f, .24f);
        if (barAlpha > .01f) line(c, Math.max(2f * d, half * barGrow), barAlpha);
        c.restore();
    }

    private void drawCoverGhosts(Canvas c) {
        c.save();
        c.translate(getTotalPaddingLeft(), getTotalPaddingTop());
        for (int i = 0; i < gaps.size(); ++i) {
            Gap g = gaps.get(i);
            if (g.visible || !g.cover || g.answer == null || g.answer.isEmpty()) continue;
            float t = coverProgress(g);
            if (t >= .44f) continue;
            float dissolve = WindowWave.ramp(t, .0f, .40f);
            float alpha = 1f - dissolve;
            if (alpha <= .01f) continue;
            float slotSpan = Math.max(24f * d, g.half * 2f - 4f * d);
            float cx = g.x;
            float cy = g.baseline - (2.4f + 2.8f * dissolve) * d;
            int meltColor = ui.mix(ui.blue, ui.dark ? 0xffc6f6ff : 0xff54c4ff, dissolve);
            float shrink = 1f - .24f * dissolve;

            if (g.formattedAnswer instanceof String) {
                float tw = ghostPaint.measureText(g.answer);
                float fit = tw > slotSpan ? (slotSpan / tw) : 1f;
                float s = fit * shrink;

                c.save();
                c.translate(cx, cy - .6f * d);
                c.scale(s * 1.04f, s * 1.04f);
                ghostPaint.setColor(Ui.alpha(ui.dark ? 0xff8ceaff : 0xff3cb4ff, Math.round(255f * alpha * .38f)));
                c.drawText(g.answer, 0f, 0f, ghostPaint);
                c.restore();

                c.save();
                c.translate(cx, cy);
                c.scale(s, s);
                ghostPaint.setColor(Ui.alpha(meltColor, Math.round(255f * alpha)));
                c.drawText(g.answer, 0f, 0f, ghostPaint);
                c.restore();
            } else {
                if (g.ghostLayout == null) {
                    g.ghostLayout = FormulaText.prepareCentered(g.formattedAnswer, ghostPaint);
                }
                g.ghostLayout.draw(c, cx, cy - .6f * d,
                        Ui.alpha(ui.dark ? 0xff8ceaff : 0xff3cb4ff, Math.round(255f * alpha * .38f)),
                        slotSpan, shrink * 1.04f);
                g.ghostLayout.draw(c, cx, cy,
                        Ui.alpha(meltColor, Math.round(255f * alpha)),
                        slotSpan, shrink);
            }
        }
        c.restore();
    }

    private void unlock(Canvas c, Gap g, float age) {
        float reach = Math.min(36*d, getTextSize()*1.77f);
        float half = Math.min(70*d, Math.max(20*d, g.half + 4*d));
        int save = c.save();
        c.translate(g.x, g.baseline + d);
        float blaze = 1 - Liquid.smooth((age-.12f)/.66f);
        light(c, halo, 0, -.13f*reach, half*1.17f, reach*.80f, blaze*(ui.dark ? .64f : .36f));
        flame.draw(c, half, reach, g.slot, age);
        c.restoreToCount(save);
    }
}
