package cn.zhifan.nativeapp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;

/** Pure Java 8 formula & combining-mark typography helper.
 * Renders crystallographic overbars (1̄, 2̄, 3̄), vector arrows (a⃗, G⃗),
 * and common top combining diacritics with crisp vector strokes anchored to
 * actual glyph ink bounds, bypassing broken system fallback mark positioning.
 * Also converts clean math subscripts/superscripts (_ and ^) into compact
 * ScriptSpans with strict guards against blanks, URLs, filenames, and snake_case. */
final class FormulaText {
    private static final int SPAN_FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
    private static final float SCRIPT_SCALE = 0.72f;
    private static final float SUP_SHIFT = 0.30f;
    private static final float SUB_SHIFT = 0.20f;
    private static final int MAX_SCRIPT_LEN = 16;
    private static final int MAX_DEPTH = 1;

    private static final String[] FILE_EXTS = {
            ".png", ".jpg", ".jpeg", ".webp", ".json", ".pdf",
            ".apk", ".txt", ".tsv", ".zip", ".java", ".xml", ".cjs", ".ps1"
    };

    private static final TextPaint GHOST_LAYOUT_PAINT = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private FormulaText() {}

    /** Fast-path formatter: returns the exact original String instance when no
     * supported combining mark or script delimiter is present. */
    static CharSequence format(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (!needsFormatting(raw)) return raw;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean changed = appendInternal(sb, raw, 0, raw.length(), 0);
        return changed ? sb : raw;
    }

    /** Appends src[start..end) into out, applying over-mark and script spans. */
    static void append(SpannableStringBuilder out, CharSequence src, int start, int end) {
        if (src == null || start >= end) return;
        appendInternal(out, src, start, end, 0);
    }

    static boolean needsFormatting(CharSequence s) {
        if (s == null) return false;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char ch = s.charAt(i);
            if (ch == '_' || ch == '^' || isTopMark(ch)) return true;
        }
        return false;
    }

    static boolean isTopMark(char ch) {
        return ch == '\u0304' || ch == '\u0305' || ch == '\u20D7'
                || ch == '\u0302' || ch == '\u0303' || ch == '\u0307' || ch == '\u0308';
    }

    /** Draws formatted text horizontally centered on cx at the given baseline.
     * Used by ClozeText.drawCoverGhosts so combining marks stay aligned when fading out. */
    static void drawCentered(Canvas c, CharSequence formatted, float cx, float baseline,
                             TextPaint paint, float maxWidth, float scale) {
        if (formatted == null || formatted.length() == 0) return;
        if (formatted instanceof String) {
            String s = (String) formatted;
            float tw = paint.measureText(s);
            float fit = tw > maxWidth ? (maxWidth / tw) : 1f;
            float totalScale = fit * scale;
            Paint.Align oldAlign = paint.getTextAlign();
            paint.setTextAlign(Paint.Align.CENTER);
            c.save();
            c.translate(cx, baseline);
            c.scale(totalScale, totalScale);
            c.drawText(s, 0f, 0f, paint);
            c.restore();
            paint.setTextAlign(oldAlign);
            return;
        }
        GHOST_LAYOUT_PAINT.set(paint);
        GHOST_LAYOUT_PAINT.setTextAlign(Paint.Align.LEFT);
        int width = Math.max(1, (int) Math.ceil(Layout.getDesiredWidth(formatted, GHOST_LAYOUT_PAINT)) + 4);
        StaticLayout layout = StaticLayout.Builder.obtain(formatted, 0, formatted.length(), GHOST_LAYOUT_PAINT, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setMaxLines(1)
                .build();
        float lineLeft = layout.getLineLeft(0);
        float lineRight = layout.getLineRight(0);
        float lineWidth = Math.max(1f, lineRight - lineLeft);
        float lineCenter = (lineLeft + lineRight) * 0.5f;
        float lineBaseline = layout.getLineBaseline(0);
        float fit = lineWidth > maxWidth ? (maxWidth / lineWidth) : 1f;
        float totalScale = fit * scale;
        c.save();
        c.translate(cx, baseline);
        c.scale(totalScale, totalScale);
        c.translate(-lineCenter, -lineBaseline);
        layout.draw(c);
        c.restore();
    }

    static final class CenteredLayout {
        private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final StaticLayout layout;
        private final float lineWidth, lineCenter, lineBaseline;

        CenteredLayout(CharSequence formatted, TextPaint sourcePaint) {
            paint.set(sourcePaint);
            paint.setTextAlign(Paint.Align.LEFT);
            int width = Math.max(1, (int) Math.ceil(Layout.getDesiredWidth(formatted, paint)) + 4);
            layout = StaticLayout.Builder.obtain(formatted, 0, formatted.length(), paint, width)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false)
                    .setMaxLines(1)
                    .build();
            float left = layout.getLineLeft(0);
            float right = layout.getLineRight(0);
            lineWidth = Math.max(1f, right - left);
            lineCenter = (left + right) * 0.5f;
            lineBaseline = layout.getLineBaseline(0);
        }

        void draw(Canvas c, float cx, float baseline, int color, float maxWidth, float scale) {
            paint.setColor(color);
            float fit = lineWidth > maxWidth ? (maxWidth / lineWidth) : 1f;
            float totalScale = fit * scale;
            c.save();
            c.translate(cx, baseline);
            c.scale(totalScale, totalScale);
            c.translate(-lineCenter, -lineBaseline);
            layout.draw(c);
            c.restore();
        }
    }

    static CenteredLayout prepareCentered(CharSequence formatted, TextPaint paint) {
        return new CenteredLayout(formatted, paint);
    }

    private static boolean appendInternal(SpannableStringBuilder out, CharSequence src,
                                          int start, int end, int depth) {
        boolean changed = false;
        int i = start;
        boolean lastWasScriptEnd = false;
        boolean lastWasOverMark = false;
        while (i < end) {
            char ch = src.charAt(i);
            // Layer 2: subscripts / superscripts (only outside deepest recursion).
            if (depth <= MAX_DEPTH && (ch == '_' || ch == '^')) {
                ScriptMatch match = matchScript(src, start, end, i, ch == '^', lastWasScriptEnd);
                if (match != null) {
                    if (lastWasOverMark) out.append('\u2060');
                    int spanStart = out.length();
                    appendInternal(out, src, match.bodyStart, match.bodyEnd, depth + 1);
                    int spanEnd = out.length();
                    if (spanEnd > spanStart) {
                        out.setSpan(new ScriptSpan(ch == '^'), spanStart, spanEnd, SPAN_FLAGS);
                    }
                    changed = true;
                    i = match.nextIndex;
                    lastWasScriptEnd = true;
                    lastWasOverMark = false;
                    continue;
                }
            }
            // Layer 1: <baseCodePoint> + <topCombiningMark> (preserve UTF-16 surrogate pairs).
            if (Character.isHighSurrogate(ch) && i + 1 < end && Character.isLowSurrogate(src.charAt(i + 1))) {
                char low = src.charAt(i + 1);
                if (i + 2 < end && isTopMark(src.charAt(i + 2))) {
                    char mark = src.charAt(i + 2);
                    int spanStart = out.length();
                    out.append(ch).append(low).append(mark);
                    out.setSpan(new OverMarkSpan(new String(new char[]{ch, low}), mark), spanStart, out.length(), SPAN_FLAGS);
                    changed = true;
                    i += 3;
                    lastWasScriptEnd = false;
                    lastWasOverMark = true;
                    continue;
                }
                out.append(ch).append(low);
                i += 2;
                lastWasScriptEnd = false;
                lastWasOverMark = false;
                continue;
            }
            if (i + 1 < end && isTopMark(src.charAt(i + 1)) && !isCombiningMark(ch)
                    && !Character.isWhitespace(ch) && !Character.isISOControl(ch)) {
                char mark = src.charAt(i + 1);
                int spanStart = out.length();
                out.append(ch).append(mark);
                out.setSpan(new OverMarkSpan(String.valueOf(ch), mark), spanStart, out.length(), SPAN_FLAGS);
                changed = true;
                i += 2;
                lastWasScriptEnd = false;
                lastWasOverMark = true;
                continue;
            }
            out.append(ch);
            i++;
            lastWasScriptEnd = false;
            lastWasOverMark = false;
        }
        return changed;
    }

    private static final class ScriptMatch {
        final int bodyStart, bodyEnd, nextIndex;
        ScriptMatch(int bodyStart, int bodyEnd, int nextIndex) {
            this.bodyStart = bodyStart;
            this.bodyEnd = bodyEnd;
            this.nextIndex = nextIndex;
        }
    }

    private static ScriptMatch matchScript(CharSequence src, int limitStart, int limitEnd,
                                           int opIdx, boolean isSup, boolean afterScript) {
        if (opIdx <= limitStart || opIdx + 1 >= limitEnd) return null;
        if (isInsideUrlOrFile(src, limitStart, limitEnd, opIdx)) return null;

        char next = src.charAt(opIdx + 1);
        if (!isSup) {
            // Never disturb blanks like ____ or ______
            if (src.charAt(opIdx - 1) == '_' || next == '_') return null;
            if (!afterScript && !isValidSubBase(src, limitStart, opIdx)) return null;
        } else {
            if (src.charAt(opIdx - 1) == '^' || next == '^') return null;
            if (!afterScript && !isValidSupBase(src, limitStart, opIdx)) return null;
        }

        // 1. Braced: _{...} or ^{...}
        if (next == '{') {
            int close = findClosing(src, opIdx + 2, limitEnd, '}');
            if (close > opIdx + 2 && close - (opIdx + 2) <= MAX_SCRIPT_LEN) {
                return new ScriptMatch(opIdx + 2, close, close + 1);
            }
            return null;
        }
        // 2. Parenthesized: _(...) or ^(...) (only when paren immediately follows _ or ^)
        if (next == '(') {
            int close = findClosingParen(src, opIdx + 2, limitEnd);
            if (close > opIdx + 2 && close - (opIdx + 2) <= MAX_SCRIPT_LEN) {
                return new ScriptMatch(opIdx + 2, close, close + 1);
            }
            return null;
        }

        if (!isSup) {
            // 3. Unbraced subscript run: stop numeric subscripts before letters (H_2O, Fe_2O_3)
            // and stop lowercase-led subscripts before a new uppercase element (Li_xCoO_2).
            int j = opIdx + 1;
            if (isDigit(next)) {
                while (j < limitEnd && j - (opIdx + 1) < 8 && isDigit(src.charAt(j))) {
                    j++;
                }
            } else if (isScriptWordChar(next)) {
                boolean startedLower = isAsciiLower(next);
                boolean seenDigit = false;
                while (j < limitEnd && j - (opIdx + 1) < 8 && isScriptWordChar(src.charAt(j))) {
                    char cj = src.charAt(j);
                    if (j > opIdx + 1) {
                        if (startedLower && isAsciiUpper(cj)) break;
                        if (seenDigit && !isDigit(cj)) break;
                    }
                    if (isDigit(cj)) seenDigit = true;
                    j++;
                }
            }
            if (j > opIdx + 1) {
                return new ScriptMatch(opIdx + 1, j, j);
            }
            // 4. Short CJK subscript (1-2 chars) only after a single Latin/Greek symbol (e.g. Z_靶, Z_试样)
            if (isCjk(next) && isSingleSymbolBeforeOp(src, limitStart, opIdx)) {
                int cEnd = opIdx + 1;
                while (cEnd < limitEnd && cEnd - (opIdx + 1) < 2 && isCjk(src.charAt(cEnd))) {
                    cEnd++;
                }
                if (cEnd == limitEnd || !isCjk(src.charAt(cEnd))) {
                    return new ScriptMatch(opIdx + 1, cEnd, cEnd);
                }
            }
            return null;
        } else {
            // 3. Unbraced short exponent: optional +/-/minus + [A-Za-z0-9\u0370-\u03FF\u221E*′]{1,6}
            int j = opIdx + 1;
            if (next == '+' || next == '-' || next == '\u2212') j++;
            int numStart = j;
            while (j < limitEnd && j - numStart < 6 && isSupWordChar(src.charAt(j))) {
                j++;
            }
            if (j > numStart) {
                return new ScriptMatch(opIdx + 1, j, j);
            }
            return null;
        }
    }

    private static int findClosing(CharSequence src, int from, int limitEnd, char close) {
        int max = Math.min(limitEnd, from + MAX_SCRIPT_LEN + 1);
        for (int i = from; i < max; i++) {
            char c = src.charAt(i);
            if (c == '\n' || c == '{') return -1;
            if (c == close) return i;
        }
        return -1;
    }

    private static int findClosingParen(CharSequence src, int from, int limitEnd) {
        int max = Math.min(limitEnd, from + MAX_SCRIPT_LEN + 1);
        for (int i = from; i < max; i++) {
            char c = src.charAt(i);
            if (c == '\n' || c == '(') return -1;
            if (c == ')') return i;
        }
        return -1;
    }

    private static boolean isValidSubBase(CharSequence src, int limitStart, int opIdx) {
        char prev = src.charAt(opIdx - 1);
        int baseIdx = opIdx - 1;
        if (isCombiningMark(prev)) {
            if (baseIdx <= limitStart) return false;
            baseIdx--;
            prev = src.charAt(baseIdx);
        }
        if (prev == ')' || prev == ']') return true;
        if (prev == '*' || prev == '\u2032' || isSuperSubDigit(prev)) {
            return baseIdx > limitStart && isLetterOrGreek(src.charAt(baseIdx - 1));
        }
        if (!isLetterOrGreek(prev)) return false;
        // Reject snake_case identifiers with >= 3 contiguous ASCII letters before '_',
        // while still allowing mixed-case chemical formulas followed by a digit (e.g. CoO_2, KMnO_4, CaCl_2).
        int asciiRun = 0;
        boolean hasUpper = false, hasLower = false;
        for (int k = baseIdx; k >= limitStart; k--) {
            char ck = src.charAt(k);
            if (isAsciiLetter(ck)) {
                asciiRun++;
                if (isAsciiUpper(ck)) hasUpper = true;
                else hasLower = true;
            } else {
                break;
            }
        }
        if (asciiRun >= 3) {
            return hasUpper && hasLower && opIdx + 1 < src.length() && isDigit(src.charAt(opIdx + 1));
        }
        return true;
    }

    private static boolean isValidSupBase(CharSequence src, int limitStart, int opIdx) {
        char prev = src.charAt(opIdx - 1);
        if (isCombiningMark(prev)) {
            if (opIdx - 2 < limitStart) return false;
            prev = src.charAt(opIdx - 2);
        }
        return isLetterOrGreek(prev) || (prev >= '0' && prev <= '9')
                || prev == ')' || prev == ']' || prev == '\u222B' || isSuperSubDigit(prev);
    }

    private static boolean isSingleSymbolBeforeOp(CharSequence src, int limitStart, int opIdx) {
        if (opIdx <= limitStart) return false;
        char prev = src.charAt(opIdx - 1);
        if (!isLetterOrGreek(prev)) return false;
        return opIdx - 2 < limitStart || !isLetterOrGreek(src.charAt(opIdx - 2));
    }

    private static boolean isInsideUrlOrFile(CharSequence src, int limitStart, int limitEnd, int opIdx) {
        int tokStart = opIdx;
        while (tokStart > limitStart && !isTokenBoundary(src.charAt(tokStart - 1))) tokStart--;
        int tokEnd = opIdx;
        while (tokEnd < limitEnd && !isTokenBoundary(src.charAt(tokEnd))) tokEnd++;
        String token = src.subSequence(tokStart, tokEnd).toString().toLowerCase(java.util.Locale.ROOT);
        if (token.contains("://") || token.startsWith("www.")) return true;
        for (String ext : FILE_EXTS) {
            if (token.endsWith(ext)) return true;
        }
        return false;
    }

    private static boolean isTokenBoundary(char c) {
        return Character.isWhitespace(c) || c == '，' || c == '。' || c == '；' || c == '：'
                || c == ',' || c == ';' || c == '(' || c == ')'
                || c == '（' || c == '）' || c == '[' || c == ']' || c == '【' || c == '】'
                || c == '\u2212' || c == '\u00D7' || c == '\u00F7'
                || c == '\u00B7' || c == '<' || c == '>' || c == '\u2264' || c == '\u2265'
                || c == '\u2248' || c == '\u2260' || c == '"' || c == '\'';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isAsciiLower(char c) {
        return c >= 'a' && c <= 'z';
    }

    private static boolean isAsciiUpper(char c) {
        return c >= 'A' && c <= 'Z';
    }

    private static boolean isAsciiLetter(char c) {
        return isAsciiLower(c) || isAsciiUpper(c);
    }

    private static boolean isGreek(char c) {
        return c >= '\u0370' && c <= '\u03FF';
    }

    private static boolean isLetterOrGreek(char c) {
        return isAsciiLetter(c) || isGreek(c);
    }

    private static boolean isScriptWordChar(char c) {
        return isLetterOrGreek(c) || (c >= '0' && c <= '9');
    }

    private static boolean isSupWordChar(char c) {
        return isScriptWordChar(c) || c == '\u221E' || c == '*' || c == '\u2032';
    }

    private static boolean isSuperSubDigit(char c) {
        return c == '\u00B2' || c == '\u00B3' || c == '\u00B9'
                || (c >= '\u2070' && c <= '\u209F');
    }

    private static boolean isCjk(char c) {
        return c >= '\u4E00' && c <= '\u9FFF';
    }

    private static boolean isCombiningMark(char c) {
        return (c >= '\u0300' && c <= '\u036F') || (c >= '\u20D0' && c <= '\u20FF');
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** Compact subscript / superscript span that scales text and shifts baseline. */
    static final class ScriptSpan extends MetricAffectingSpan {
        final boolean superscript;

        ScriptSpan(boolean superscript) {
            this.superscript = superscript;
        }

        private void apply(TextPaint tp) {
            float orig = tp.getTextSize();
            tp.setTextSize(orig * SCRIPT_SCALE);
            if (superscript) tp.baselineShift -= Math.round(orig * SUP_SHIFT);
            else tp.baselineShift += Math.round(orig * SUB_SHIFT);
        }

        @Override public void updateDrawState(TextPaint tp) { apply(tp); }
        @Override public void updateMeasureState(TextPaint tp) { apply(tp); }
    }

    /** Vector-rendered top combining mark (overbar, right arrow, hat, tilde, dot, diaeresis).
     * Draws only the base character with the host font and paints the mark directly above
     * its real ink bounds so adjacent barred indices like (1̄1̄0) stay centered and separated. */
    static final class OverMarkSpan extends ReplacementSpan {
        final String base;
        final char mark;
        private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect bounds = new Rect();
        private final Path path = new Path();
        private float cachedBaseW;
        private float cachedSpanW;
        private float cachedMarkW;

        OverMarkSpan(String base, char mark) {
            this.base = base;
            this.mark = mark;
        }

        private void measure(Paint paint) {
            float textSize = paint.getTextSize();
            cachedBaseW = paint.measureText(base);
            paint.getTextBounds(base, 0, base.length(), bounds);
            float inkW = Math.max(bounds.width(), textSize * 0.24f);
            if (mark == '\u0304' || mark == '\u0305') {
                // Keep a guaranteed horizontal gap (>=16%) so adjacent (1̄1̄0) never merges.
                cachedMarkW = clamp(Math.max(inkW * 1.08f, cachedBaseW * 0.70f),
                        cachedBaseW * 0.56f, cachedBaseW * 0.84f);
                cachedSpanW = (float) Math.ceil(cachedBaseW);
            } else if (mark == '\u20D7') {
                cachedMarkW = Math.max(inkW * 1.12f, textSize * 0.48f);
                cachedSpanW = (float) Math.ceil(Math.max(cachedBaseW, cachedMarkW + textSize * 0.08f));
            } else if (mark == '\u0307') {
                cachedMarkW = textSize * 0.14f;
                cachedSpanW = (float) Math.ceil(cachedBaseW);
            } else if (mark == '\u0308') {
                cachedMarkW = textSize * 0.34f;
                cachedSpanW = (float) Math.ceil(Math.max(cachedBaseW, cachedMarkW + textSize * 0.06f));
            } else {
                // \u0302 circumflex or \u0303 tilde
                cachedMarkW = Math.max(inkW * 0.92f, textSize * 0.38f);
                cachedSpanW = (float) Math.ceil(Math.max(cachedBaseW, cachedMarkW + textSize * 0.06f));
            }
        }

        private float strokeWidth(Paint p) {
            Typeface tf = p.getTypeface();
            boolean bold = (tf != null && tf.isBold()) || p.isFakeBoldText();
            return Math.max(1.2f, p.getTextSize() * (bold ? 0.072f : 0.058f));
        }

        private float topMostInk(Paint p) {
            float ts = p.getTextSize();
            float sw = strokeWidth(p);
            float baseTop = bounds.top;
            if (mark == '\u0304' || mark == '\u0305') {
                return baseTop - ts * 0.11f - sw;
            } else if (mark == '\u20D7') {
                float headHalfH = ts * 0.085f;
                return baseTop - ts * 0.12f - headHalfH * 2f - sw * 0.5f;
            } else if (mark == '\u0302' || mark == '\u0303') {
                return baseTop - ts * 0.10f - ts * 0.14f - sw * 0.5f;
            } else {
                return baseTop - ts * 0.10f - ts * 0.11f;
            }
        }

        @Override public int getSize(Paint paint, CharSequence text, int start, int end,
                                     Paint.FontMetricsInt fm) {
            measure(paint);
            if (fm != null) {
                paint.getFontMetricsInt(fm);
                float ts = paint.getTextSize();
                int shift = (paint instanceof TextPaint) ? ((TextPaint) paint).baselineShift : 0;
                int reqAscent = (int) Math.floor(topMostInk(paint) - ts * 0.05f) + Math.min(0, shift);
                if (reqAscent < fm.ascent) fm.ascent = reqAscent;
                if (reqAscent < fm.top) fm.top = reqAscent;
            }
            return Math.round(cachedSpanW);
        }

        @Override public void draw(Canvas c, CharSequence text, int start, int end,
                                   float x, int top, int y, int bottom, Paint p) {
            measure(p);
            float ts = p.getTextSize();
            float sw = strokeWidth(p);
            float baseOffsetX = (cachedSpanW - cachedBaseW) * 0.5f;
            c.drawText(base, x + baseOffsetX, y, p);

            float pad = sw * 0.5f;
            float rawCx = x + baseOffsetX + (bounds.left + bounds.right) * 0.5f;
            float minCx = x + cachedMarkW * 0.5f + pad;
            float maxCx = x + cachedSpanW - cachedMarkW * 0.5f - pad;
            float cx = minCx <= maxCx ? clamp(rawCx, minCx, maxCx) : (x + cachedSpanW * 0.5f);
            float halfW = cachedMarkW * 0.5f;
            float baseTopY = y + bounds.top;

            markPaint.setColor(p.getColor());
            markPaint.setStrokeCap(Paint.Cap.ROUND);
            markPaint.setStrokeJoin(Paint.Join.ROUND);

            if (mark == '\u0304' || mark == '\u0305') {
                markPaint.setStyle(Paint.Style.STROKE);
                markPaint.setStrokeWidth(sw);
                float my = baseTopY - ts * 0.11f - sw * 0.5f;
                c.drawLine(cx - halfW, my, cx + halfW, my, markPaint);
            } else if (mark == '\u20D7') {
                markPaint.setStyle(Paint.Style.STROKE);
                markPaint.setStrokeWidth(Math.max(1.1f, sw * 0.88f));
                float headHalfH = ts * 0.085f;
                float headLen = Math.min(cachedMarkW * 0.34f, ts * 0.16f);
                float my = baseTopY - ts * 0.12f - headHalfH;
                float left = cx - halfW;
                float right = cx + halfW;
                c.drawLine(left, my, right - sw * 0.25f, my, markPaint);
                path.reset();
                path.moveTo(right - headLen, my - headHalfH);
                path.lineTo(right, my);
                path.lineTo(right - headLen, my + headHalfH);
                c.drawPath(path, markPaint);
            } else if (mark == '\u0302') {
                markPaint.setStyle(Paint.Style.STROKE);
                markPaint.setStrokeWidth(Math.max(1.1f, sw * 0.90f));
                float h = ts * 0.12f;
                float bottomY = baseTopY - ts * 0.10f;
                path.reset();
                path.moveTo(cx - halfW, bottomY);
                path.lineTo(cx, bottomY - h);
                path.lineTo(cx + halfW, bottomY);
                c.drawPath(path, markPaint);
            } else if (mark == '\u0303') {
                markPaint.setStyle(Paint.Style.STROKE);
                markPaint.setStrokeWidth(Math.max(1.1f, sw * 0.88f));
                float amp = ts * 0.07f;
                float my = baseTopY - ts * 0.13f;
                path.reset();
                path.moveTo(cx - halfW, my + amp * 0.45f);
                path.cubicTo(cx - halfW * 0.35f, my - amp * 1.4f,
                        cx + halfW * 0.35f, my + amp * 1.4f,
                        cx + halfW, my - amp * 0.45f);
                c.drawPath(path, markPaint);
            } else if (mark == '\u0307') {
                markPaint.setStyle(Paint.Style.FILL);
                float r = Math.max(1.1f, sw * 0.78f);
                float my = baseTopY - ts * 0.11f - r;
                c.drawCircle(cx, my, r, markPaint);
            } else if (mark == '\u0308') {
                markPaint.setStyle(Paint.Style.FILL);
                float r = Math.max(1.0f, sw * 0.70f);
                float my = baseTopY - ts * 0.11f - r;
                float dx = cachedMarkW * 0.30f;
                c.drawCircle(cx - dx, my, r, markPaint);
                c.drawCircle(cx + dx, my, r, markPaint);
            }
        }
    }
}
