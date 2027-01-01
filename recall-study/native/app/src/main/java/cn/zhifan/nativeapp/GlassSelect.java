package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Liquid Glass select control whose floating frosted list swells out of its trigger as one
 * continuous body of glass, stretches a concave liquid neck that snaps with dual recoil jolts,
 * staggers option arrival, and plays the exact motion backwards on close (mid-flight reversible).
 *
 * Preserves Zhifan's optical language (GlassFinish asymmetric diagonal rim, GlassLight optics,
 * Ui light/dark palette) and degrades cleanly for !ui.glass and disabled system animations. */
final class GlassSelect extends LinearLayout {
    static final float SNAP_P = 0.54f;
    private static final float CLOSE_START_P = 0.70f;
    private static final float OPEN_DURATION_SEC = 0.30f;
    private static final float CLOSE_DURATION_SEC = 0.23f;
    private static final int OVERLAY_TAG = 0x7f09fc12;

    static final class Option {
        final String value;
        final String label;
        final String subtitle;
        final String meta;
        final String group;
        final boolean disabled;
        final boolean clearAll;

        Option(String value, String label) {
            this(value, label, null, null, null, false, false);
        }

        Option(String value, String label, String meta, String group, boolean disabled, boolean clearAll) {
            this(value, label, null, meta, group, disabled, clearAll);
        }

        Option(String value, String label, String subtitle, String meta, String group, boolean disabled, boolean clearAll) {
            this.value = value;
            this.label = label;
            this.subtitle = subtitle;
            this.meta = meta;
            this.group = group;
            this.disabled = disabled;
            this.clearAll = clearAll;
        }
    }

    private final MainActivity a;
    private final Ui u;
    private final boolean multiSelect;
    private final List<Option> options = new ArrayList<>();
    private final LinkedHashSet<String> selectedValues = new LinkedHashSet<>();

    private TextView fieldLabel;
    private final FrameLayout trigger;
    private final LinearLayout triggerContent;
    private final TextView valueText;
    private final View chevron;

    private String placeholder = "请选择";
    private String emptySummary = "全部";
    private String allValue;
    private String allLabel;
    private String searchHint;
    private String emptyText = "没有找到匹配项";
    private float minPopupWidthDp = 196f;
    private boolean matchTriggerWidth;
    private boolean neutralTrigger;
    private boolean activeHighlight;
    private Consumer<String> onSingleChange;
    private Consumer<Set<String>> onMultiChange;
    private java.util.function.Function<Set<String>, String> summaryFormatter;

    private SelectOverlay overlay;

    GlassSelect(MainActivity a, String label, boolean multiSelect) {
        super(a);
        this.a = a;
        this.u = a.u;
        this.multiSelect = multiSelect;
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);

        if (label != null && !label.isEmpty()) {
            fieldLabel = u.text(label, 12.5f, u.muted, true);
            addView(fieldLabel, WRAP_CONTENT, WRAP_CONTENT);
            addView(u.gap(6));
        }

        trigger = new FrameLayout(a);
        trigger.setClipChildren(false);
        trigger.setClipToPadding(false);
        trigger.setMinimumHeight(u.dp(46));

        triggerContent = u.row();
        triggerContent.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(triggerContent, 14, 10, 12, 10);

        valueText = u.text(placeholder, 14.5f, u.ink, false);
        valueText.setSingleLine(true);
        valueText.setEllipsize(TextUtils.TruncateAt.END);
        u.weight(triggerContent, valueText);
        triggerContent.addView(u.space(8));

        chevron = u.icon("chevronDown", u.muted, 14);
        triggerContent.addView(chevron, u.dp(14), u.dp(14));

        trigger.addView(triggerContent, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        installTriggerChrome(false);
        addView(trigger, MATCH_PARENT, WRAP_CONTENT);

        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) {
                if (overlay != null) overlay.dismissNow();
            }
        });
    }

    private void installTriggerChrome(boolean accented) {
        activeHighlight = accented;
        if (u.glass) {
            int accent = accented ? u.blue : 0;
            Liquid.installAccent(u, trigger, accent, 22f, this::toggle);
        } else {
            GradientDrawable flat = new GradientDrawable();
            flat.setColor(accented ? u.mix(u.surface, u.blue, u.dark ? 0.20f : 0.10f) : u.bg);
            flat.setCornerRadius(u.dp(22));
            flat.setStroke(Math.max(1, u.dp(1)), accented ? u.blue : u.line);
            trigger.setBackground(flat);
            u.press(trigger, this::toggle);
        }
    }

    private void updateTriggerAccent(boolean accented) {
        if (activeHighlight == accented) return;
        activeHighlight = accented;
        if (u.glass) {
            if (trigger.getBackground() instanceof Liquid) {
                if (accented) Liquid.setAccent(u, trigger, u.blue, 22f);
                else ((Liquid) trigger.getBackground()).updateAccent(u, 0, 22f, 0f, 0f);
                if (!accented) GlassLight.updateSheen(u, trigger, 0, 22f);
            } else {
                installTriggerChrome(accented);
            }
        } else {
            GradientDrawable flat = new GradientDrawable();
            flat.setColor(accented ? u.mix(u.surface, u.blue, u.dark ? 0.20f : 0.10f) : u.bg);
            flat.setCornerRadius(u.dp(22));
            flat.setStroke(Math.max(1, u.dp(1)), accented ? u.blue : u.line);
            trigger.setBackground(flat);
        }
    }

    GlassSelect setPlaceholder(String s) {
        placeholder = s == null ? "" : s;
        syncTriggerText();
        return this;
    }

    GlassSelect setEmptySummary(String s) {
        emptySummary = s == null ? "" : s;
        syncTriggerText();
        return this;
    }

    /** Places a standalone "All / 全部" quick button at the top-right corner of the popup header. */
    GlassSelect setAllOption(String value, String label) {
        allValue = value;
        allLabel = (label == null || label.isEmpty()) ? "全部" : label;
        syncTriggerText();
        return this;
    }

    GlassSelect setSearchHint(String hint) {
        searchHint = hint;
        return this;
    }

    GlassSelect setEmptyText(String text) {
        emptyText = text == null ? "无匹配结果" : text;
        return this;
    }

    GlassSelect setMinPopupWidthDp(float dp) {
        minPopupWidthDp = dp;
        return this;
    }

    GlassSelect setMatchTriggerWidth(boolean match) {
        matchTriggerWidth = match;
        return this;
    }

    GlassSelect setNeutralTrigger(boolean neutral) {
        neutralTrigger = neutral;
        syncTriggerText();
        return this;
    }

    GlassSelect setSummaryFormatter(java.util.function.Function<Set<String>, String> formatter) {
        summaryFormatter = formatter;
        syncTriggerText();
        return this;
    }

    GlassSelect setOptions(List<Option> list) {
        options.clear();
        if (list != null) options.addAll(list);
        syncTriggerText();
        if (overlay != null) overlay.rebuildOptions();
        return this;
    }

    GlassSelect setValue(String value) {
        selectedValues.clear();
        if (value != null) selectedValues.add(value);
        syncTriggerText();
        if (overlay != null) overlay.refreshSelection();
        return this;
    }

    GlassSelect setValues(Set<String> values) {
        selectedValues.clear();
        if (values != null) selectedValues.addAll(values);
        syncTriggerText();
        if (overlay != null) overlay.refreshSelection();
        return this;
    }

    GlassSelect setOnSingleChange(Consumer<String> listener) {
        onSingleChange = listener;
        return this;
    }

    GlassSelect setOnMultiChange(Consumer<Set<String>> listener) {
        onMultiChange = listener;
        return this;
    }

    String selectedValue() {
        return selectedValues.isEmpty() ? null : selectedValues.iterator().next();
    }

    Set<String> selectedValues() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(selectedValues));
    }

    boolean isOpen() {
        return overlay != null && overlay.opening;
    }

    void toggle() {
        if (overlay != null) {
            overlay.setOpening(!overlay.opening);
            return;
        }
        open();
    }

    void open() {
        if (overlay != null) {
            overlay.setOpening(true);
            return;
        }
        dismissActive(a, true);
        ViewGroup host = findHost(a);
        if (host == null || !trigger.isAttachedToWindow() || trigger.getWidth() <= 0) return;
        overlay = new SelectOverlay(host);
        host.setTag(OVERLAY_TAG, overlay);
        host.addView(overlay, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        overlay.startOpen();
    }

    void close(boolean immediate) {
        if (overlay == null) return;
        if (immediate) overlay.dismissNow();
        else overlay.setOpening(false);
    }

    /** Dismisses whichever GlassSelect popup is currently hosted on this activity. */
    static boolean dismissActive(MainActivity a, boolean immediate) {
        ViewGroup host = findHost(a);
        if (host == null) return false;
        Object tag = host.getTag(OVERLAY_TAG);
        if (tag instanceof SelectOverlay) {
            SelectOverlay active = (SelectOverlay) tag;
            if (immediate) active.dismissNow();
            else active.setOpening(false);
            return true;
        }
        return false;
    }

    private static ViewGroup findHost(MainActivity a) {
        if (a == null) return null;
        View v = a.findViewById(android.R.id.content);
        return v instanceof ViewGroup ? (ViewGroup) v : null;
    }

    private Option findOption(String value) {
        if (value == null) return null;
        for (Option o : options) if (value.equals(o.value)) return o;
        return null;
    }

    private boolean isAllSelected() {
        if (multiSelect) return selectedValues.isEmpty();
        if (allLabel == null) return false;
        String cur = selectedValue();
        return cur == null ? allValue == null : cur.equals(allValue);
    }

    private boolean isDefaultSelection() {
        if (multiSelect) return selectedValues.isEmpty();
        if (isAllSelected()) return true;
        if (selectedValues.isEmpty()) return true;
        if (!options.isEmpty()) {
            Option first = options.get(0);
            if (first.clearAll || first.value.equals(selectedValue())) return first.clearAll;
        }
        return false;
    }

    private void syncTriggerText() {
        String text;
        boolean accented;
        if (multiSelect) {
            accented = !selectedValues.isEmpty();
            if (summaryFormatter != null) {
                text = summaryFormatter.apply(selectedValues());
            } else if (selectedValues.isEmpty()) {
                text = emptySummary;
            } else if (selectedValues.size() == 1) {
                Option o = findOption(selectedValues.iterator().next());
                text = o != null ? o.label : emptySummary;
            } else {
                Option first = findOption(selectedValues.iterator().next());
                text = (first != null ? first.label : "") + " 等 " + selectedValues.size() + " 项";
            }
        } else {
            String cur = selectedValue();
            Option o = findOption(cur);
            if (o != null) {
                text = o.meta != null && !o.meta.isEmpty() && !o.clearAll ? o.label + " · " + o.meta : o.label;
                accented = !neutralTrigger && !o.clearAll && !isDefaultSelection();
            } else if (allLabel != null && isAllSelected()) {
                text = allLabel;
                accented = false;
            } else {
                text = placeholder;
                accented = false;
            }
        }
        valueText.setText(FormulaText.format(text));
        valueText.setTextColor(accented ? u.blue : u.ink);
        valueText.setTypeface(Typeface.create("sans-serif", accented ? Typeface.BOLD : Typeface.NORMAL));
        updateTriggerAccent(accented);
        String prefix = fieldLabel != null ? fieldLabel.getText() + "：" : "";
        trigger.setContentDescription(prefix + text);
        if (overlay != null) overlay.invalidate();
    }

    int filterCount(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        int n = 0;
        for (Option o : options) {
            if (matchesQuery(o, q)) n++;
        }
        return n;
    }

    private static boolean matchesQuery(Option o, String q) {
        if (q.isEmpty()) return true;
        if (o.label != null && o.label.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (o.subtitle != null && o.subtitle.toLowerCase(Locale.ROOT).contains(q)) return true;
        return o.group != null && o.group.toLowerCase(Locale.ROOT).contains(q);
    }

    /** Single C2-continuous emergence-to-snap curve with strictly positive velocity through
     * emergence and neck stretch (zero mid-flight smoothstep velocity zero-drop). */
    static float preSnapTravel(float p) {
        float u = clamp(p / SNAP_P, 0f, 1f);
        if (u <= 0f) return 0f;
        if (u >= 1f) return 1f;
        float fastOut = 1f - (float) Math.pow(1f - u, 1.85);
        float sCurve = u * u * (3f - 2f * u);
        return 0.72f * fastOut + 0.28f * sCurve;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float smoothstep(float t) {
        t = clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** Builds one C1-continuous closed liquid metaball contour uniting box A and box B across
     * both the emergence/overlap phase and the concave stretching-neck phase.
     * Exposed package-private for deterministic geometric unit checks. */
    static void buildConnectedPath(Path out, RectF a, float ra, RectF b, float rb,
                                   float stretch, boolean below, RectF scratchArc) {
        out.rewind();
        RectF top = below ? a : b;
        RectF bot = below ? b : a;
        float rT = Math.min(below ? ra : rb, Math.min(top.width(), top.height()) * 0.5f);
        float rB = Math.min(below ? rb : ra, Math.min(bot.width(), bot.height()) * 0.5f);

        float y0 = top.bottom;
        float y1 = bot.top;
        float gap = y1 - y0;

        // Overlap / emergence phase: list swells directly out of the button as one organic blob.
        if (gap <= 0.5f) {
            float uL = Math.min(top.left, bot.left);
            float uR = Math.max(top.right, bot.right);
            float uT = Math.min(top.top, bot.top);
            float uB = Math.max(top.bottom, bot.bottom);
            if (Math.abs(top.left - bot.left) < 1.5f && Math.abs(top.right - bot.right) < 1.5f) {
                float rTop = Math.min(rT, (uB - uT) * 0.5f);
                float rBot = Math.min(rB, (uB - uT) * 0.5f);
                out.moveTo(uL + rTop, uT);
                out.lineTo(uR - rTop, uT);
                arc(out, scratchArc, uR - 2f * rTop, uT, uR, uT + 2f * rTop, -90f, 90f);
                out.lineTo(uR, uB - rBot);
                arc(out, scratchArc, uR - 2f * rBot, uB - 2f * rBot, uR, uB, 0f, 90f);
                out.lineTo(uL + rBot, uB);
                arc(out, scratchArc, uL, uB - 2f * rBot, uL + 2f * rBot, uB, 90f, 90f);
                out.lineTo(uL, uT + rTop);
                arc(out, scratchArc, uL, uT, uL + 2f * rTop, uT + 2f * rTop, 180f, 90f);
                out.close();
                return;
            }
            // Different widths during overlap: smooth vertical S-curve shoulders connecting sides.
            float yTopWallEnd = Math.min(top.bottom - rT, bot.top + rB * 0.35f);
            float yBotWallStart = Math.max(bot.top + rB, top.bottom - rT * 0.35f);
            if (yBotWallStart <= yTopWallEnd + 2f) {
                float mid = (yTopWallEnd + yBotWallStart) * 0.5f;
                yTopWallEnd = Math.max(top.top + rT, mid - 4f);
                yBotWallStart = Math.min(bot.bottom - rB, mid + 4f);
            }
            float midY = (yTopWallEnd + yBotWallStart) * 0.5f;
            out.moveTo(top.left + rT, top.top);
            out.lineTo(top.right - rT, top.top);
            arc(out, scratchArc, top.right - 2f * rT, top.top, top.right, top.top + 2f * rT, -90f, 90f);
            out.lineTo(top.right, yTopWallEnd);
            out.cubicTo(top.right, midY, bot.right, midY, bot.right, yBotWallStart);
            out.lineTo(bot.right, bot.bottom - rB);
            arc(out, scratchArc, bot.right - 2f * rB, bot.bottom - 2f * rB, bot.right, bot.bottom, 0f, 90f);
            out.lineTo(bot.left + rB, bot.bottom);
            arc(out, scratchArc, bot.left, bot.bottom - 2f * rB, bot.left + 2f * rB, bot.bottom, 90f, 90f);
            out.lineTo(bot.left, yBotWallStart);
            out.cubicTo(bot.left, midY, top.left, midY, top.left, yTopWallEnd);
            out.lineTo(top.left, top.top + rT);
            arc(out, scratchArc, top.left, top.top, top.left + 2f * rT, top.top + 2f * rT, 180f, 90f);
            out.close();
            return;
        }

        // Concave liquid neck phase (gap > 0.5f): C1 parametric corner-slide metaball bridge.
        float overlapL = Math.max(top.left, bot.left);
        float overlapR = Math.min(top.right, bot.right);
        float flatL = Math.max(top.left + rT, bot.left + rB);
        float flatR = Math.min(top.right - rT, bot.right - rB);
        if (flatR - flatL < 6f) {
            out.addRoundRect(top, rT, rT, Path.Direction.CW);
            out.addRoundRect(bot, rB, rB, Path.Direction.CW);
            return;
        }

        float s = clamp(stretch, 0f, 1f);
        float cx = (flatL + flatR) * 0.5f;
        float flatHalf = (flatR - flatL) * 0.5f;
        float outerHalf = Math.max(flatHalf, (overlapR - overlapL) * 0.5f);

        // Pronounced wide-to-thin viscous neck taper: starts wide & fleshy (0.94x) right after
        // emergence, pours smoothly inward across the mid-stretch hourglass, and pulls to a razor-fine
        // 1.6px glass thread right before SNAP_P.
        float pinch = smoothstep(s);
        float sweepDeg = Math.min(90f, (float) Math.pow(s, 0.72) * 145f);
        float slideT = clamp((s - 0.16f) / 0.84f, 0f, 1f);
        float rootHalf = flatHalf * (0.90f - 0.62f * smoothstep(slideT));

        float taper = (float) Math.pow(Math.max(0f, 1f - s), 1.38);
        float waistHalf = Math.max(1.6f, outerHalf * (0.04f + 0.90f * taper));
        if (s > 0.78f) {
            float fin = clamp((s - 0.78f) / 0.22f, 0f, 1f);
            waistHalf = lerp(waistHalf, 1.6f, smoothstep(fin));
        }
        waistHalf = Math.min(waistHalf, Math.max(1.6f, (top.right - cx) - 0.5f));

        float yMid = (y0 + y1) * 0.5f;
        float rad = (float) Math.toRadians(sweepDeg);
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);

        // Right-top attachment point on topBox bottom-right corner/edge
        float trCx = top.right - rT;
        float trCy = y0 - rT;
        float rtX = sweepDeg < 90f ? trCx + rT * cos : cx + rootHalf;
        float rtY = sweepDeg < 90f ? trCy + rT * sin : y0;
        float rtTx = sweepDeg < 90f ? -sin : -1f;
        float rtTy = sweepDeg < 90f ? cos : 0f;

        // Right-bottom attachment point on botBox top-right corner/edge (moving downwards into botBox)
        float brCx = bot.right - rB;
        float brCy = y1 + rB;
        float rbX = sweepDeg < 90f ? brCx + rB * cos : cx + rootHalf;
        float rbY = sweepDeg < 90f ? brCy - rB * sin : y1;
        // Outgoing tangent from botBox moving UPWARD toward waist is (-sin, -cos) or (-1, 0),
        // so incoming tangent arriving from waist into botBox is (+sin, +cos) or (+1, 0).
        float rbTx = sweepDeg < 90f ? sin : 1f;
        float rbTy = sweepDeg < 90f ? cos : 0f;

        // Left-bottom attachment point on botBox top-left corner/edge (leaving botBox UPWARD)
        float blCx = bot.left + rB;
        float blCy = y1 + rB;
        float lbX = sweepDeg < 90f ? blCx - rB * cos : cx - rootHalf;
        float lbY = sweepDeg < 90f ? blCy - rB * sin : y1;
        float lbTx = sweepDeg < 90f ? sin : 1f;
        float lbTy = sweepDeg < 90f ? -cos : 0f;

        // Left-top attachment point on topBox bottom-left corner/edge (arriving from waist UPWARD)
        float tlCx = top.left + rT;
        float tlCy = y0 - rT;
        float ltX = sweepDeg < 90f ? tlCx - rT * cos : cx - rootHalf;
        float ltY = sweepDeg < 90f ? tlCy + rT * sin : y0;
        float ltTx = sweepDeg < 90f ? -sin : -1f;
        float ltTy = sweepDeg < 90f ? -cos : 0f;

        float wRight = cx + waistHalf;
        float wLeft = cx - waistHalf;

        // Control handle lengths bounded strictly inside each half-neck so curves NEVER cross yMid
        // or self-intersect at any stretch/gap combination.
        float rtMaxY = rtTy > 0.01f ? Math.max(0f, (yMid - rtY) / rtTy) * 0.85f : Float.MAX_VALUE;
        float rtMaxX = rtTx < -0.01f ? Math.max(0f, (rtX - wRight) / (-rtTx)) * 0.85f : Float.MAX_VALUE;
        float rtHandle = Math.min((float) Math.hypot(rtX - wRight, yMid - rtY) * 0.45f, Math.min(rtMaxY, rtMaxX));

        float rbMaxY = rbTy > 0.01f ? Math.max(0f, (rbY - yMid) / rbTy) * 0.85f : Float.MAX_VALUE;
        float rbMaxX = rbTx > 0.01f ? Math.max(0f, (rbX - wRight) / rbTx) * 0.85f : Float.MAX_VALUE;
        float rbHandle = Math.min((float) Math.hypot(rbX - wRight, rbY - yMid) * 0.45f, Math.min(rbMaxY, rbMaxX));

        float lbMaxY = lbTy < -0.01f ? Math.max(0f, (lbY - yMid) / (-lbTy)) * 0.85f : Float.MAX_VALUE;
        float lbMaxX = lbTx > 0.01f ? Math.max(0f, (wLeft - lbX) / lbTx) * 0.85f : Float.MAX_VALUE;
        float lbHandle = Math.min((float) Math.hypot(wLeft - lbX, lbY - yMid) * 0.45f, Math.min(lbMaxY, lbMaxX));

        float ltMaxY = ltTy < -0.01f ? Math.max(0f, (yMid - ltY) / (-ltTy)) * 0.85f : Float.MAX_VALUE;
        float ltMaxX = ltTx < -0.01f ? Math.max(0f, (wLeft - ltX) / (-ltTx)) * 0.85f : Float.MAX_VALUE;
        float ltHandle = Math.min((float) Math.hypot(wLeft - ltX, yMid - ltY) * 0.45f, Math.min(ltMaxY, ltMaxX));

        float waistPullTop = Math.max(0.5f, Math.min(yMid - rtY, (yMid - y0) * (0.50f + 0.16f * s)));
        float waistPullBot = Math.max(0.5f, Math.min(rbY - yMid, (y1 - yMid) * (0.50f + 0.16f * s)));

        // Trace ONE single clockwise contour:
        // 1) Top box top-left -> top-right -> down right wall -> partial/full bottom-right arc
        out.moveTo(top.left + rT, top.top);
        out.lineTo(top.right - rT, top.top);
        arc(out, scratchArc, top.right - 2f * rT, top.top, top.right, top.top + 2f * rT, -90f, 90f);
        out.lineTo(top.right, y0 - rT);
        if (sweepDeg > 0.2f) {
            arc(out, scratchArc, top.right - 2f * rT, y0 - 2f * rT, top.right, y0, 0f, sweepDeg);
        }
        if (sweepDeg >= 90f) {
            out.lineTo(rtX, y0);
        }

        // 2) Right concave liquid neck: top attachment -> waist -> bottom attachment
        out.cubicTo(
                rtX + rtTx * rtHandle, rtY + rtTy * rtHandle,
                wRight, yMid - waistPullTop,
                wRight, yMid);
        out.cubicTo(
                wRight, yMid + waistPullBot,
                rbX - rbTx * rbHandle, rbY - rbTy * rbHandle,
                rbX, rbY);

        // 3) Bottom box remaining top-right arc -> right wall -> bottom -> left wall -> top-left arc
        if (sweepDeg >= 90f) {
            out.lineTo(bot.right - rB, y1);
        }
        if (sweepDeg > 0.2f) {
            arc(out, scratchArc, bot.right - 2f * rB, y1, bot.right, y1 + 2f * rB, -sweepDeg, sweepDeg);
        }
        out.lineTo(bot.right, bot.bottom - rB);
        arc(out, scratchArc, bot.right - 2f * rB, bot.bottom - 2f * rB, bot.right, bot.bottom, 0f, 90f);
        out.lineTo(bot.left + rB, bot.bottom);
        arc(out, scratchArc, bot.left, bot.bottom - 2f * rB, bot.left + 2f * rB, bot.bottom, 90f, 90f);
        out.lineTo(bot.left, y1 + rB);
        if (sweepDeg > 0.2f) {
            arc(out, scratchArc, bot.left, y1, bot.left + 2f * rB, y1 + 2f * rB, 180f, sweepDeg);
        }
        if (sweepDeg >= 90f) {
            out.lineTo(lbX, y1);
        }

        // 4) Left concave liquid neck: bottom attachment -> waist -> top attachment
        out.cubicTo(
                lbX + lbTx * lbHandle, lbY + lbTy * lbHandle,
                wLeft, yMid + waistPullBot,
                wLeft, yMid);
        out.cubicTo(
                wLeft, yMid - waistPullTop,
                ltX - ltTx * ltHandle, ltY - ltTy * ltHandle,
                ltX, ltY);

        // 5) Top box remaining bottom-left arc -> left wall -> top-left arc -> close
        if (sweepDeg >= 90f) {
            out.lineTo(top.left + rT, y0);
        }
        if (sweepDeg > 0.2f) {
            arc(out, scratchArc, top.left, y0 - 2f * rT, top.left + 2f * rT, y0, 180f - sweepDeg, sweepDeg);
        }
        out.lineTo(top.left, top.top + rT);
        arc(out, scratchArc, top.left, top.top, top.left + 2f * rT, top.top + 2f * rT, 180f, 90f);
        out.close();
    }

    /** Builds a rounded rect with a subtle receding surface-tension dimple on its top or bottom
     * edge right after the liquid neck snaps. */
    private static void buildDimpledRoundRect(Path out, RectF box, float radius,
                                              float dimpleCx, float dimpleDepth, float dimpleHalfW,
                                              boolean onBottom, RectF scratchArc) {
        out.rewind();
        float r = Math.min(radius, Math.min(box.width(), box.height()) * 0.5f);
        if (dimpleDepth <= 0.35f || dimpleHalfW <= 2f) {
            out.addRoundRect(box, r, r, Path.Direction.CW);
            return;
        }
        float leftLimit = box.left + r + 2f;
        float rightLimit = box.right - r - 2f;
        float cx = clamp(dimpleCx, leftLimit + 4f, rightLimit - 4f);
        float hw = Math.min(dimpleHalfW, Math.min(cx - leftLimit, rightLimit - cx));
        if (hw <= 3f) {
            out.addRoundRect(box, r, r, Path.Direction.CW);
            return;
        }

        out.moveTo(box.left + r, box.top);
        if (!onBottom) {
            out.lineTo(cx - hw, box.top);
            out.cubicTo(cx - hw * 0.48f, box.top, cx - hw * 0.32f, box.top - dimpleDepth, cx, box.top - dimpleDepth);
            out.cubicTo(cx + hw * 0.32f, box.top - dimpleDepth, cx + hw * 0.48f, box.top, cx + hw, box.top);
        }
        out.lineTo(box.right - r, box.top);
        arc(out, scratchArc, box.right - 2f * r, box.top, box.right, box.top + 2f * r, -90f, 90f);
        out.lineTo(box.right, box.bottom - r);
        arc(out, scratchArc, box.right - 2f * r, box.bottom - 2f * r, box.right, box.bottom, 0f, 90f);
        if (onBottom) {
            out.lineTo(cx + hw, box.bottom);
            out.cubicTo(cx + hw * 0.48f, box.bottom, cx + hw * 0.32f, box.bottom + dimpleDepth, cx, box.bottom + dimpleDepth);
            out.cubicTo(cx - hw * 0.32f, box.bottom + dimpleDepth, cx - hw * 0.48f, box.bottom, cx - hw, box.bottom);
        }
        out.lineTo(box.left + r, box.bottom);
        arc(out, scratchArc, box.left, box.bottom - 2f * r, box.left + 2f * r, box.bottom, 90f, 90f);
        out.lineTo(box.left, box.top + r);
        arc(out, scratchArc, box.left, box.top, box.left + 2f * r, box.top + 2f * r, 180f, 90f);
        out.close();
    }

    private static void arc(Path p, RectF r, float l, float t, float ri, float b, float start, float sweep) {
        r.set(l, t, ri, b);
        p.arcTo(r, start, sweep, false);
    }

    /** Fast 2-pass separable box blur on a 1/4-scale ARGB_8888 bitmap (zero RenderScript / API-33 deps). */
    private static void blurBitmapInPlace(Bitmap bmp, int radius) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w <= 2 || h <= 2 || radius <= 0) return;
        int[] src = new int[w * h];
        int[] tmp = new int[w * h];
        bmp.getPixels(src, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 2; pass++) {
            boxBlurH(src, tmp, w, h, radius);
            boxBlurV(tmp, src, w, h, radius);
        }
        bmp.setPixels(src, 0, w, 0, 0, w, h);
    }

    private static void boxBlurH(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int rSum = 0, gSum = 0, bSum = 0;
            for (int i = -r; i <= r; i++) {
                int c = src[row + Math.max(0, Math.min(w - 1, i))];
                rSum += (c >> 16) & 0xff;
                gSum += (c >> 8) & 0xff;
                bSum += c & 0xff;
            }
            for (int x = 0; x < w; x++) {
                dst[row + x] = 0xff000000 | ((rSum / div) << 16) | ((gSum / div) << 8) | (bSum / div);
                int outC = src[row + Math.max(0, x - r)];
                int inC = src[row + Math.min(w - 1, x + r + 1)];
                rSum += ((inC >> 16) & 0xff) - ((outC >> 16) & 0xff);
                gSum += ((inC >> 8) & 0xff) - ((outC >> 8) & 0xff);
                bSum += (inC & 0xff) - (outC & 0xff);
            }
        }
    }

    private static void boxBlurV(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            int rSum = 0, gSum = 0, bSum = 0;
            for (int i = -r; i <= r; i++) {
                int c = src[Math.max(0, Math.min(h - 1, i)) * w + x];
                rSum += (c >> 16) & 0xff;
                gSum += (c >> 8) & 0xff;
                bSum += c & 0xff;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xff000000 | ((rSum / div) << 16) | ((gSum / div) << 8) | (bSum / div);
                int outC = src[Math.max(0, y - r) * w + x];
                int inC = src[Math.min(h - 1, y + r + 1) * w + x];
                rSum += ((inC >> 16) & 0xff) - ((outC >> 16) & 0xff);
                gSum += ((inC >> 8) & 0xff) - ((outC >> 8) & 0xff);
                bSum += (inC & 0xff) - (outC & 0xff);
            }
        }
    }

    /** Full-window optical overlay rendering the connected liquid glass silhouette, refracted frost,
     * specular rim, snap recoil springs, and staggered interactive option list. */
    private final class SelectOverlay extends FrameLayout {
        private final ViewGroup host;
        private final FrameLayout panelContainer;
        private final LinearLayout panelColumn;
        private final ScrollView optionScroll;
        private final LinearLayout optionList;
        private final List<OptionRow> visibleRows = new ArrayList<>();
        private final List<View> animItems = new ArrayList<>();
        private View topHeaderView;
        private View multiFooterView;
        private TextView allPillBtn;
        private EditText searchInput;
        private View searchClear;
        private TextView multiStatus;
        private String currentQuery = "";

        private final RectF anchorRect = new RectF();
        private final RectF targetListRect = new RectF();
        private final RectF drawTriggerRect = new RectF();
        private final RectF drawListRect = new RectF();
        private final RectF unionBounds = new RectF();
        private final RectF innerLensRect = new RectF();
        private final RectF scratchArc = new RectF();
        private final Matrix shaderMat = new Matrix();
        private final Rect visibleFrame = new Rect();
        private final int[] locA = new int[2];
        private final int[] locH = new int[2];

        private final Path unifiedPath = new Path();
        private final Path triggerPath = new Path();
        private final Path listPath = new Path();
        private final Path innerLensPath = new Path();

        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backdropPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint glassFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint keyPoolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bouncePoolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outerLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerBevel = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint specRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint neckHighlight = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint neckPrism = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flatFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flatBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
        private LinearGradient glassFillGrad;
        private RadialGradient keyPoolGrad;
        private RadialGradient bouncePoolGrad;
        private LinearGradient specRimGrad;
        private LinearGradient innerBevelGrad;
        private final Matrix poolMat = new Matrix();

        private Bitmap blurBackdrop;
        private float backdropScale = 0.25f;
        private boolean openBelow = true;
        private float anchorRadius;
        private float listRadius;
        private float neckGapPx;
        private float peakGapPx;
        private float activeStretchGap;
        private float imeShiftY;

        boolean opening = true;
        private boolean animating;
        private boolean dismissed;
        private boolean wasSnapped;
        private float progress;
        private long lastFrameNs;

        // Independent recoil + volume-conserving surface-tension squash springs at neck snap / re-fusion.
        private final Spring triggerJolt = new Spring();
        private final Spring listJolt = new Spring();
        private final Spring triggerSquash = new Spring();
        private final Spring listSquash = new Spring();
        private final Choreographer.FrameCallback frameCb = this::onFrame;

        private final ViewTreeObserver.OnGlobalLayoutListener imeListener = this::reclampForIme;

        SelectOverlay(ViewGroup host) {
            super(a);
            this.host = host;
            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);
            setClickable(true);
            setFocusable(true);
            setFocusableInTouchMode(true);

            anchorRadius = u.dp(22);
            listRadius = u.dp(24);
            neckGapPx = u.dp(12);
            peakGapPx = u.dp(19);
            activeStretchGap = peakGapPx;

            setupPaints();

            panelContainer = new FrameLayout(a);
            panelContainer.setClipChildren(true);
            panelContainer.setClipToPadding(true);
            panelContainer.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), listRadius);
                }
            });
            panelContainer.setClipToOutline(true);

            panelColumn = u.col();
            panelColumn.setClipChildren(true);
            panelColumn.setClipToPadding(true);
            u.pad(panelColumn, 8, 8, 8, 8);

            if ((searchHint != null && !searchHint.isEmpty()) || allLabel != null) {
                topHeaderView = buildTopHeader();
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
                slp.bottomMargin = u.dp(6);
                panelColumn.addView(topHeaderView, slp);
            }

            optionScroll = new ScrollView(a);
            optionScroll.setVerticalScrollBarEnabled(false);
            optionScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            optionScroll.setClipToPadding(true);
            optionScroll.setClipChildren(true);

            optionList = u.col();
            u.pad(optionList, 0, 0, 0, 3);
            optionScroll.addView(optionList, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            panelColumn.addView(optionScroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));

            if (multiSelect) {
                multiFooterView = buildMultiFooter();
                panelColumn.addView(multiFooterView, MATCH_PARENT, WRAP_CONTENT);
            }

            panelContainer.addView(panelColumn, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            addView(panelContainer, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

            rebuildOptions();
            computeLayoutAndCapture();
        }

        private void setupPaints() {
            outerLine.setStyle(Paint.Style.STROKE);
            outerLine.setStrokeWidth(Math.max(1f, u.density * (u.dark ? 0.78f : 0.55f)));
            outerLine.setColor(u.dark ? 0x52000000 : 0x0e1e5490);

            innerBevel.setStyle(Paint.Style.STROKE);
            innerBevel.setStrokeWidth(Math.max(1f, u.density * 2.1f));

            specRim.setStyle(Paint.Style.STROKE);
            specRim.setStrokeWidth(Math.max(1f, u.density * 1.15f));

            neckHighlight.setStyle(Paint.Style.STROKE);
            neckHighlight.setStrokeWidth(Math.max(1f, u.density * 1.60f));
            neckHighlight.setColor(u.dark ? 0x90e8f6ff : 0xf4ffffff);

            neckPrism.setStyle(Paint.Style.STROKE);
            neckPrism.setStrokeWidth(Math.max(1f, u.density * 2.8f));
            neckPrism.setColor(u.dark ? 0x4468c4ff : 0x4c58b6ff);

            shadowPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(u.dark ? 0x01000000 : 0x011a4478);
            if (Build.VERSION.SDK_INT >= 28) {
                shadowPaint.setShadowLayer(
                        u.dp(u.dark ? 19 : 20),
                        0f,
                        u.dp(u.dark ? 8 : 8),
                        u.dark ? 0x6c000000 : 0x20184274);
            }

            flatFill.setStyle(Paint.Style.FILL);
            flatFill.setColor(u.surface);
            flatBorder.setStyle(Paint.Style.STROKE);
            flatBorder.setStrokeWidth(Math.max(1f, u.density * 1.0f));
            flatBorder.setColor(u.line);

            // Crystal-clear frosted glass washes so the two-zone refracted backdrop genuinely shines through.
            if (u.dark) {
                glassFillGrad = new LinearGradient(0f, 0f, 0.14f, 1f,
                        new int[]{0xbe242c3c, 0xa8181e29, 0xa2141923, 0xb8202736},
                        new float[]{0f, 0.28f, 0.68f, 1f}, Shader.TileMode.CLAMP);
                keyPoolGrad = new RadialGradient(0f, 0f, 1f, 0x26dff2ff, 0x00dff2ff, Shader.TileMode.CLAMP);
                bouncePoolGrad = new RadialGradient(0f, 0f, 1f, 0x2856adff, 0x0056adff, Shader.TileMode.CLAMP);
                specRimGrad = new LinearGradient(0f, 0f, 0.86f, 1f,
                        new int[]{0xd0f2f8ff, 0xa4dcebfa, 0x5c90a8c8, 0x3c7084a0, 0x548ea8c8, 0xa4dcebfa, 0xcaf0f8ff},
                        new float[]{0f, 0.15f, 0.30f, 0.50f, 0.70f, 0.87f, 1f}, Shader.TileMode.CLAMP);
                innerBevelGrad = new LinearGradient(0f, 0f, 0.86f, 1f,
                        new int[]{0x38eef6ff, 0x1296b2d4, 0x0a7692b4, 0x2ecce0f8},
                        new float[]{0f, 0.28f, 0.68f, 1f}, Shader.TileMode.CLAMP);
            } else {
                glassFillGrad = new LinearGradient(0f, 0f, 0.10f, 1f,
                        new int[]{0xb4f9fdff, 0x86edf8ff, 0x7ce5f5ff, 0xa6f4fcff},
                        new float[]{0f, 0.22f, 0.66f, 1f}, Shader.TileMode.CLAMP);
                keyPoolGrad = new RadialGradient(0f, 0f, 1f, 0x76ffffff, 0x00ffffff, Shader.TileMode.CLAMP);
                bouncePoolGrad = new RadialGradient(0f, 0f, 1f, 0x425cc4ff, 0x005cc4ff, Shader.TileMode.CLAMP);
                specRimGrad = new LinearGradient(0f, 0f, 0.86f, 1f,
                        new int[]{0xffffffff, 0xfaffffff, 0x9c6ec2fa, 0x683e96e8, 0x9c6ec2fa, 0xfaffffff, 0xffffffff},
                        new float[]{0f, 0.14f, 0.30f, 0.50f, 0.70f, 0.87f, 1f}, Shader.TileMode.CLAMP);
                innerBevelGrad = new LinearGradient(0f, 0f, 0.86f, 1f,
                        new int[]{0xb8ffffff, 0x22ffffff, 0x3058b2f8, 0x98ffffff},
                        new float[]{0f, 0.26f, 0.66f, 1f}, Shader.TileMode.CLAMP);
            }
            glassFill.setShader(glassFillGrad);
            keyPoolPaint.setShader(keyPoolGrad);
            bouncePoolPaint.setShader(bouncePoolGrad);
            specRim.setShader(specRimGrad);
            innerBevel.setShader(innerBevelGrad);
        }

        private View buildTopHeader() {
            LinearLayout row = u.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            boolean hasSearch = searchHint != null && !searchHint.isEmpty();
            if (hasSearch) {
                View searchField = buildSearchHeader();
                u.weight(row, searchField);
            } else {
                String hdr = fieldLabel != null ? fieldLabel.getText().toString() : "";
                TextView title = u.text(hdr, 12.5f, u.muted, true);
                u.pad(title, 8, 2, 4, 2);
                u.weight(row, title);
            }
            if (allLabel != null) {
                if (hasSearch) row.addView(u.space(6));
                allPillBtn = u.text(allLabel, 13f, u.blue, true);
                allPillBtn.setGravity(Gravity.CENTER);
                allPillBtn.setSingleLine(true);
                allPillBtn.setMinimumHeight(u.dp(34));
                u.pad(allPillBtn, 12, 6, 12, 6);
                if (u.glass) {
                    Liquid.installGhost(u, allPillBtn, 15f, 0f, 0f, this::onChooseAll);
                } else {
                    u.press(allPillBtn, this::onChooseAll);
                }
                syncAllPill();
                row.addView(allPillBtn, WRAP_CONTENT, WRAP_CONTENT);
            }
            return row;
        }

        private void onChooseAll() {
            if (dismissed) return;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (multiSelect) {
                selectedValues.clear();
                syncTriggerText();
                refreshSelection();
                if (onMultiChange != null) onMultiChange.accept(selectedValues());
            } else {
                selectedValues.clear();
                if (allValue != null) selectedValues.add(allValue);
                syncTriggerText();
                refreshSelection();
                if (onSingleChange != null) onSingleChange.accept(allValue);
            }
            postDelayed(() -> setOpening(false), 45L);
        }

        private void syncAllPill() {
            if (allPillBtn == null) return;
            boolean on = isAllSelected();
            allPillBtn.setSelected(on);
            allPillBtn.setText(on ? allLabel + " ✓" : allLabel);
            allPillBtn.setTextColor(on ? u.blue : u.muted);
            allPillBtn.setTypeface(Typeface.create("sans-serif", on ? Typeface.BOLD : Typeface.NORMAL));
            if (u.glass) {
                if (allPillBtn.getBackground() instanceof Liquid) {
                    if (on) Liquid.setAccent(u, allPillBtn, u.blue, 15f);
                    else Liquid.setGhost(u, allPillBtn, 15f, 0f, 0f);
                }
            } else {
                allPillBtn.setBackground(on ? u.well(15f, u.blue) : null);
            }
            u.pad(allPillBtn, 12, 6, 12, 6);
        }

        private View buildSearchHeader() {
            LinearLayout field = u.row();
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(u.dark ? 0x3a0b0e14 : 0x56dcf0fd);
            bg.setCornerRadius(u.dp(15));
            bg.setStroke(Math.max(1, u.dp(0.7f)), u.dark ? 0x24b8d4ff : 0x2456a4e8);
            field.setBackground(bg);
            u.pad(field, 10, 0, 4, 0);

            field.addView(u.icon("search", u.muted, 15), u.dp(15), u.dp(15));
            searchInput = new EditText(a);
            searchInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
            searchInput.setSingleLine(true);
            searchInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
            searchInput.setTextSize(13.5f);
            searchInput.setTextColor(u.ink);
            searchInput.setHintTextColor(u.muted);
            searchInput.setHint(searchHint);
            searchInput.setMinHeight(u.dp(36));
            searchInput.setBackground(null);
            u.pad(searchInput, 8, 5, 4, 5);
            u.weight(field, searchInput);

            FrameLayout clr = new FrameLayout(a);
            clr.setContentDescription("清空搜索");
            clr.addView(u.icon("close", u.muted, 14), new FrameLayout.LayoutParams(u.dp(14), u.dp(14), Gravity.CENTER));
            clr.setVisibility(INVISIBLE);
            Liquid.installGhost(u, clr, 14, 1, 1, () -> searchInput.setText(""));
            searchClear = clr;
            field.addView(clr, u.dp(30), u.dp(30));

            searchInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int n) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
                @Override public void afterTextChanged(Editable e) {
                    currentQuery = e == null ? "" : e.toString();
                    searchClear.setVisibility(currentQuery.isEmpty() ? INVISIBLE : VISIBLE);
                    rebuildOptions();
                    recomputeTargetHeight();
                }
            });
            searchInput.setOnEditorActionListener((v, actionId, ev) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    a.hideKeyboard();
                    return true;
                }
                return false;
            });
            return field;
        }

        private View buildMultiFooter() {
            LinearLayout wrap = u.col();
            wrap.addView(u.gap(4));
            View sep = new View(a);
            sep.setBackgroundColor(u.dark ? 0x28c8dcff : 0x18284060);
            wrap.addView(sep, new LinearLayout.LayoutParams(MATCH_PARENT, Math.max(1, u.dp(0.6f))));
            wrap.addView(u.gap(5));

            LinearLayout bar = u.row();
            u.pad(bar, 8, 2, 4, 2);
            multiStatus = u.text("", 12.5f, u.muted, false);
            u.weight(bar, multiStatus);

            TextView done = u.text("完成", 13.5f, u.blue, true);
            done.setGravity(Gravity.CENTER);
            u.pad(done, 14, 6, 14, 6);
            Liquid.installGhost(u, done, 13, 0, 0, () -> setOpening(false));
            bar.addView(done, WRAP_CONTENT, WRAP_CONTENT);
            wrap.addView(bar, MATCH_PARENT, WRAP_CONTENT);
            updateMultiStatus();
            return wrap;
        }

        private void updateMultiStatus() {
            if (multiStatus == null) return;
            multiStatus.setText(selectedValues.isEmpty() ? "未限范围" : "已选 " + selectedValues.size() + " 项");
            multiStatus.setTextColor(selectedValues.isEmpty() ? u.muted : u.blue);
        }

        void rebuildOptions() {
            optionList.removeAllViews();
            visibleRows.clear();
            animItems.clear();
            String q = currentQuery.trim().toLowerCase(Locale.ROOT);
            String lastGroup = null;
            int shown = 0;

            for (Option opt : options) {
                if (!matchesQuery(opt, q)) continue;
                if (opt.group != null && !opt.group.isEmpty() && !opt.group.equals(lastGroup)) {
                    lastGroup = opt.group;
                    TextView gh = u.text(opt.group, 11.5f, u.muted, true);
                    u.pad(gh, 12, shown == 0 ? 4 : 9, 12, 3);
                    optionList.addView(gh, MATCH_PARENT, WRAP_CONTENT);
                    animItems.add(gh);
                }
                OptionRow row = new OptionRow(opt, q);
                optionList.addView(row, MATCH_PARENT, WRAP_CONTENT);
                visibleRows.add(row);
                animItems.add(row);
                shown++;
            }

            if (shown == 0) {
                TextView empty = u.text(emptyText, 13.5f, u.muted, false);
                empty.setGravity(Gravity.CENTER);
                u.pad(empty, 12, 20, 12, 20);
                optionList.addView(empty, MATCH_PARENT, WRAP_CONTENT);
                animItems.add(empty);
            }
            refreshSelection();
            applyItemStagger();
        }

        void refreshSelection() {
            for (OptionRow r : visibleRows) r.syncSelected();
            syncAllPill();
            updateMultiStatus();
        }

        /** Explicitly sums header + options + footer heights so weight=1 ScrollView never collapses
         * under MeasureSpec.AT_MOST and never overflows into the footer. */
        private int measureNaturalHeight(int desiredW) {
            int innerW = Math.max(1, desiredW - panelColumn.getPaddingLeft() - panelColumn.getPaddingRight());
            int wSpec = MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY);
            int uSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            int total = panelColumn.getPaddingTop() + panelColumn.getPaddingBottom();
            if (topHeaderView != null) {
                topHeaderView.measure(wSpec, uSpec);
                total += topHeaderView.getMeasuredHeight() + u.dp(6);
            }
            optionList.measure(wSpec, uSpec);
            total += optionList.getMeasuredHeight();
            if (multiFooterView != null) {
                multiFooterView.measure(wSpec, uSpec);
                total += multiFooterView.getMeasuredHeight();
            }
            return total;
        }

        private void computeLayoutAndCapture() {
            host.getLocationInWindow(locH);
            trigger.getLocationInWindow(locA);
            float left = locA[0] - locH[0];
            float top = locA[1] - locH[1];
            anchorRect.set(left, top, left + trigger.getWidth(), top + trigger.getHeight());

            int hostW = host.getWidth();
            int hostH = host.getHeight();
            int marginX = u.dp(14);
            int marginTop = u.dp(46);
            int marginBot = u.dp(24);

            int desiredW = matchTriggerWidth
                    ? Math.round(anchorRect.width())
                    : Math.max(Math.round(anchorRect.width()), u.dp(minPopupWidthDp));
            desiredW = Math.min(desiredW, hostW - marginX * 2);

            float popLeft;
            if (anchorRect.centerX() > hostW * 0.56f && desiredW > anchorRect.width()) {
                popLeft = anchorRect.right - desiredW;
            } else {
                popLeft = anchorRect.left;
            }
            popLeft = clamp(popLeft, marginX, hostW - marginX - desiredW);

            int naturalH = measureNaturalHeight(desiredW);
            int maxPopupH = Math.min(Math.round(hostH * 0.54f), u.dp(420));

            float spaceBelow = hostH - marginBot - (anchorRect.bottom + neckGapPx);
            float spaceAbove = (anchorRect.top - neckGapPx) - marginTop;
            openBelow = spaceBelow >= Math.min(naturalH, u.dp(180)) || spaceBelow >= spaceAbove;

            int availH = Math.max(u.dp(116), Math.round(Math.min(maxPopupH, openBelow ? spaceBelow : spaceAbove)));
            int finalH = Math.min(naturalH, availH);

            float popTop = openBelow
                    ? anchorRect.bottom + neckGapPx
                    : anchorRect.top - neckGapPx - finalH;
            targetListRect.set(popLeft, popTop, popLeft + desiredW, popTop + finalH);

            LayoutParams lp = (LayoutParams) panelContainer.getLayoutParams();
            lp.width = desiredW;
            lp.height = finalH;
            panelContainer.setLayoutParams(lp);
            panelContainer.setX(targetListRect.left);
            panelContainer.setY(targetListRect.top);

            if (u.glass) {
                captureBlurredBackdrop(hostW, hostH);
            }
        }

        private void recomputeTargetHeight() {
            int hostH = host.getHeight();
            if (hostH <= 0) return;
            int w = Math.round(targetListRect.width());
            int naturalH = measureNaturalHeight(w);
            int maxPopupH = Math.min(Math.round(hostH * 0.54f), u.dp(420));
            int marginTop = u.dp(46);
            int marginBot = u.dp(24);
            float spaceBelow = hostH - marginBot - (anchorRect.bottom + neckGapPx);
            float spaceAbove = (anchorRect.top - neckGapPx) - marginTop;
            int availH = Math.max(u.dp(116), Math.round(Math.min(maxPopupH, openBelow ? spaceBelow : spaceAbove)));
            int finalH = Math.min(naturalH, availH);
            if (openBelow) targetListRect.bottom = targetListRect.top + finalH;
            else targetListRect.top = targetListRect.bottom - finalH;

            optionScroll.scrollTo(0, 0);
            LayoutParams lp = (LayoutParams) panelContainer.getLayoutParams();
            lp.height = finalH;
            panelContainer.setLayoutParams(lp);
            updateImeShift(false);
            syncVisuals();
        }

        private void reclampForIme() {
            updateImeShift(true);
        }

        /** Shifts BOTH the glass frame (drawListRect) and interactive panel together only when a
         * real soft keyboard obscures the popup — never calls setTranslationY which overwrites setY. */
        private void updateImeShift(boolean syncIfChanged) {
            if (dismissed || !isAttachedToWindow()) return;
            int hostH = host.getHeight();
            if (hostH <= 0) return;
            host.getWindowVisibleDisplayFrame(visibleFrame);
            int visibleBot = visibleFrame.bottom - locH[1] - u.dp(10);
            boolean imeVisible = visibleBot > 0 && (hostH - visibleBot) > u.dp(130);
            float nextShift = 0f;
            if (imeVisible && targetListRect.bottom > visibleBot) {
                float needed = targetListRect.bottom - visibleBot;
                float maxUp = Math.max(0f, targetListRect.top - u.dp(52));
                nextShift = -Math.min(maxUp, needed);
            }
            if (Math.abs(nextShift - imeShiftY) > 0.5f) {
                imeShiftY = nextShift;
                if (syncIfChanged) syncVisuals();
            }
        }

        private void captureBlurredBackdrop(int hostW, int hostH) {
            if (hostW <= 0 || hostH <= 0) return;
            backdropScale = 0.25f;
            int bw = Math.max(4, Math.round(hostW * backdropScale));
            int bh = Math.max(4, Math.round(hostH * backdropScale));
            float prevAlpha = trigger.getAlpha();
            try {
                // Hide the trigger while snapshotting so no ghost text peeks behind the frosted glass.
                trigger.setAlpha(0f);
                Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                c.scale(backdropScale, backdropScale);
                for (int i = 0; i < host.getChildCount(); i++) {
                    View child = host.getChildAt(i);
                    if (child == this || child.getVisibility() != VISIBLE) continue;
                    c.save();
                    c.translate(child.getX(), child.getY());
                    child.draw(c);
                    c.restore();
                }
                blurBitmapInPlace(bmp, Math.max(4, Math.round(5.5f * u.density)));
                blurBackdrop = bmp;
            } catch (Throwable ignored) {
                blurBackdrop = null;
            } finally {
                trigger.setAlpha(prevAlpha);
            }
        }

        private void updateGlassShaders(RectF bounds) {
            float l = bounds.left, t = bounds.top;
            float w = Math.max(1f, bounds.width()), h = Math.max(1f, bounds.height());
            shaderMat.setScale(w, h);
            shaderMat.postTranslate(l, t);
            glassFillGrad.setLocalMatrix(shaderMat);
            specRimGrad.setLocalMatrix(shaderMat);
            innerBevelGrad.setLocalMatrix(shaderMat);
        }

        void startOpen() {
            opening = true;
            wasSnapped = false;
            activeStretchGap = peakGapPx;
            imeShiftY = 0f;
            triggerJolt.snap(0);
            listJolt.snap(0);
            triggerSquash.snap(0);
            listSquash.snap(0);
            trigger.setAlpha(0f);
            getViewTreeObserver().addOnGlobalLayoutListener(imeListener);

            if (!ValueAnimator.areAnimatorsEnabled()) {
                progress = 1f;
                wasSnapped = true;
                syncVisuals();
                return;
            }
            progress = 0.001f;
            syncVisuals();
            scheduleFrame();
        }

        void setOpening(boolean open) {
            if (dismissed) return;
            if (!open) {
                a.hideKeyboard();
                imeShiftY = 0f;
            }
            if (!ValueAnimator.areAnimatorsEnabled()) {
                if (open) {
                    opening = true;
                    progress = 1f;
                    wasSnapped = true;
                    syncVisuals();
                } else {
                    dismissNow();
                }
                return;
            }
            if (!open && progress > CLOSE_START_P) {
                // Skip idle post-snap tail so closing starts immediately with magnetic reach -> smooth re-fusion!
                progress = CLOSE_START_P;
            }
            if (progress >= SNAP_P) {
                activeStretchGap = open ? peakGapPx : neckGapPx;
            } else if (open) {
                activeStretchGap = peakGapPx;
            }
            opening = open;
            scheduleFrame();
        }

        private void scheduleFrame() {
            if (animating || dismissed) return;
            animating = true;
            lastFrameNs = System.nanoTime();
            Choreographer.getInstance().postFrameCallback(frameCb);
        }

        private void onFrame(long frameTimeNs) {
            animating = false;
            if (dismissed || !isAttachedToWindow()) return;

            float dt = (frameTimeNs - lastFrameNs) * 1e-9f;
            lastFrameNs = frameTimeNs;
            dt = clamp(dt, 0.001f, 0.045f);

            float prevP = progress;
            if (opening) {
                progress = Math.min(1f, progress + dt / OPEN_DURATION_SEC);
            } else {
                progress = Math.max(0f, progress - dt * (CLOSE_START_P / CLOSE_DURATION_SEC));
            }

            // Tactile liquid-neck snap (opening) & smooth magnetic re-fusion (closing).
            if (u.glass) {
                if (opening && prevP < SNAP_P && progress >= SNAP_P) {
                    wasSnapped = true;
                    float dir = openBelow ? 1f : -1f;
                    listJolt.x = dir * (activeStretchGap - neckGapPx);
                    listJolt.v = dir * 32f * u.density;
                    triggerJolt.v = -dir * 64f * u.density;
                    listSquash.v = 3.1;
                    triggerSquash.v = 2.6;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } else if (!opening && prevP >= SNAP_P && progress < SNAP_P) {
                    wasSnapped = false;
                    float dir = openBelow ? 1f : -1f;
                    float curGap = openBelow
                            ? Math.max(0f, drawListRect.top - drawTriggerRect.bottom)
                            : Math.max(0f, drawTriggerRect.top - drawListRect.bottom);
                    activeStretchGap = Math.max(u.dp(4), curGap);
                    listJolt.x = 0;
                    listJolt.v = -dir * 18f * u.density;
                    triggerJolt.v = dir * 28f * u.density;
                    triggerSquash.v = -2.2;
                }
            }

            boolean tSpring = triggerJolt.step(0, 30.0, 0.62, dt);
            boolean lSpring = listJolt.step(0, 28.0, 0.62, dt);
            boolean tsSpring = triggerSquash.step(0, 26.0, 0.58, dt);
            boolean lsSpring = listSquash.step(0, 26.0, 0.60, dt);

            syncVisuals();

            if (!opening && progress <= 0.001f) {
                dismissNow();
                return;
            }
            boolean doneLinear = opening ? progress >= 0.999f : progress <= 0.001f;
            if (!doneLinear || tSpring || lSpring || tsSpring || lsSpring) {
                scheduleFrame();
            }
        }

        private void syncVisuals() {
            float p = progress;
            chevron.setRotation(180f * smoothstep(clamp(p / 0.72f, 0f, 1f)));

            if (!u.glass) {
                float geomT = smoothstep(p);
                float scale = 0.94f + 0.06f * geomT;
                float cx = targetListRect.centerX();
                float cy = (openBelow ? targetListRect.top : targetListRect.bottom) + imeShiftY;
                float hw = targetListRect.width() * 0.5f * scale;
                float h = targetListRect.height() * scale;
                drawListRect.set(cx - hw, openBelow ? cy : cy - h, cx + hw, openBelow ? cy + h : cy);
                drawTriggerRect.set(anchorRect);
                panelContainer.setX(targetListRect.left);
                panelContainer.setY(targetListRect.top + imeShiftY);
                panelContainer.setAlpha(geomT);
                panelContainer.setPivotX(panelContainer.getWidth() * 0.5f);
                panelContainer.setPivotY(openBelow ? 0f : panelContainer.getHeight());
                panelContainer.setScaleX(scale);
                panelContainer.setScaleY(scale);
                applyItemStagger();
                invalidate();
                return;
            }

            // Single C2-continuous fluid expansion -> taut neck stretch -> snap with elastic recoil + volume squash.
            float wU = clamp(p / 0.64f, 0f, 1f);
            float hU = clamp(p / 0.74f, 0f, 1f);
            float widthT = 1f - (float) Math.pow(1f - wU, 2.35);
            float heightT = 1f - (float) Math.pow(1f - hU, 2.25);

            float curL = lerp(anchorRect.left, targetListRect.left, widthT);
            float curR = lerp(anchorRect.right, targetListRect.right, widthT);
            float curH = lerp(anchorRect.height(), targetListRect.height(), heightT);

            float curT;
            if (openBelow) {
                if (p < SNAP_P) {
                    float travel = preSnapTravel(p);
                    curT = lerp(anchorRect.top, anchorRect.bottom + activeStretchGap, travel);
                } else {
                    float magPull = !opening ? (1f - smoothstep(clamp((p - SNAP_P) / (CLOSE_START_P - SNAP_P), 0f, 1f))) * u.dp(2.6f) : 0f;
                    curT = targetListRect.top - magPull;
                }
            } else {
                float curB;
                if (p < SNAP_P) {
                    float travel = preSnapTravel(p);
                    curB = lerp(anchorRect.bottom, anchorRect.top - activeStretchGap, travel);
                } else {
                    float magPull = !opening ? (1f - smoothstep(clamp((p - SNAP_P) / (CLOSE_START_P - SNAP_P), 0f, 1f))) * u.dp(2.6f) : 0f;
                    curB = targetListRect.bottom + magPull;
                }
                curT = curB - curH;
            }

            float tJolt = (float) triggerJolt.x;
            float lJolt = (float) listJolt.x;
            float shift = p >= SNAP_P ? imeShiftY : 0f;

            // Volume-conserving subtle squash/stretch around centers (never distorts content text).
            float tSq = clamp((float) triggerSquash.x * 0.014f, -0.028f, 0.028f);
            float lSq = clamp((float) listSquash.x * 0.012f, -0.024f, 0.024f);

            drawTriggerRect.set(anchorRect);
            drawTriggerRect.offset(0f, tJolt);
            if (Math.abs(tSq) > 0.0005f) {
                float dx = drawTriggerRect.width() * tSq;
                float dy = drawTriggerRect.height() * tSq * 1.35f;
                drawTriggerRect.inset(-dx, dy);
            }

            drawListRect.set(curL, curT + lJolt + shift, curR, curT + curH + lJolt + shift);
            if (Math.abs(lSq) > 0.0005f) {
                float dx = drawListRect.width() * lSq;
                float dy = drawListRect.height() * lSq * 0.72f;
                drawListRect.inset(-dx, dy);
            }

            // Keep typography 1:1 un-squashed! Anchor panelContainer cleanly inside live drawListRect
            // and clip cleanly to the morphing glass path in dispatchDraw.
            float panelX = drawListRect.centerX() - targetListRect.width() * 0.5f;
            float panelY = openBelow
                    ? drawListRect.top
                    : (drawListRect.bottom - targetListRect.height());
            panelContainer.setX(panelX);
            panelContainer.setY(panelY);
            float gentleScale = 0.965f + 0.035f * smoothstep(clamp((p - 0.28f) / 0.52f, 0f, 1f));
            panelContainer.setPivotX(targetListRect.width() * 0.5f);
            panelContainer.setPivotY(openBelow ? 0f : targetListRect.height());
            panelContainer.setScaleX(gentleScale);
            panelContainer.setScaleY(gentleScale);

            float contentAlpha = opening
                    ? smoothstep(clamp((p - 0.34f) / 0.28f, 0f, 1f))
                    : smoothstep(clamp((p - 0.36f) / 0.26f, 0f, 1f));
            panelContainer.setAlpha(contentAlpha);
            applyItemStagger();
            invalidate();
        }

        private void applyItemStagger() {
            if (!ValueAnimator.areAnimatorsEnabled()) {
                for (View v : animItems) {
                    v.setAlpha(1f);
                    v.setTranslationY(0f);
                }
                return;
            }
            float p = progress;
            float shiftMax = (openBelow ? -1f : 1f) * u.dp(10);
            int cap = Math.min(animItems.size(), 9);
            for (int i = 0; i < animItems.size(); i++) {
                View v = animItems.get(i);
                int slot = Math.min(i, cap);
                float start = opening ? (0.38f + slot * 0.032f) : (0.34f + (cap - slot) * 0.018f);
                float span = opening ? 0.30f : 0.22f;
                float uT = clamp((p - start) / span, 0f, 1f);
                float ease = 1f - (1f - uT) * (1f - uT) * (1f - uT);
                v.setAlpha(smoothstep(uT));
                v.setTranslationY(shiftMax * (1f - ease));
            }
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (dismissed) return;
            if (!u.glass) {
                drawFlatSurface(canvas);
                super.dispatchDraw(canvas);
                return;
            }

            float p = progress;
            float gap = openBelow
                    ? (drawListRect.top - drawTriggerRect.bottom)
                    : (drawTriggerRect.top - drawListRect.bottom);
            boolean connected = p < SNAP_P;

            if (connected) {
                // Stretch ratio driven directly by physical separation gap -> zero velocity kink!
                float stretch = gap <= 0.5f ? 0f : clamp(gap / Math.max(1f, activeStretchGap), 0f, 1f);
                buildConnectedPath(unifiedPath, drawTriggerRect, anchorRadius, drawListRect, listRadius,
                        stretch, openBelow, scratchArc);

                unionBounds.set(
                        Math.min(drawTriggerRect.left, drawListRect.left),
                        Math.min(drawTriggerRect.top, drawListRect.top),
                        Math.max(drawTriggerRect.right, drawListRect.right),
                        Math.max(drawTriggerRect.bottom, drawListRect.bottom));
                drawGlassPath(canvas, unifiedPath, unionBounds, 1f);

                // Prismatic cyan-white tension gleam along the stretching hourglass neck.
                if (gap > 1.2f && stretch > 0.04f) {
                    float gleam = (float) Math.pow(Math.sin(Math.PI * stretch), 0.85);
                    int prismAlpha = (int) Math.round(255.0 * gleam * (u.dark ? 0.42 : 0.58));
                    int neckAlpha = (int) Math.round(255.0 * gleam * (u.dark ? 0.68 : 0.88));
                    if (neckAlpha > 4) {
                        canvas.save();
                        float yMin = openBelow ? drawTriggerRect.bottom - u.dp(10) : drawListRect.bottom - u.dp(10);
                        float yMax = openBelow ? drawListRect.top + u.dp(10) : drawTriggerRect.top + u.dp(10);
                        canvas.clipRect(unionBounds.left, yMin, unionBounds.right, yMax);
                        neckPrism.setAlpha(prismAlpha);
                        canvas.drawPath(unifiedPath, neckPrism);
                        neckHighlight.setAlpha(neckAlpha);
                        canvas.drawPath(unifiedPath, neckHighlight);
                        canvas.restore();
                    }
                }
            } else {
                // Post-snap receding dimples on open, or magnetic reaching dimples right before re-fusion on close!
                float dimpleSpan = opening ? 0.16f : (CLOSE_START_P - SNAP_P);
                float dimpleT = 1f - smoothstep(clamp((p - SNAP_P) / Math.max(0.06f, dimpleSpan), 0f, 1f));
                float dimpleDepth = dimpleT * u.dp(opening ? 4.8f : 5.6f);
                float dimpleHalfW = u.dp(17f) * (0.52f + 0.48f * dimpleT);
                float overlapL = Math.max(drawTriggerRect.left, drawListRect.left);
                float overlapR = Math.min(drawTriggerRect.right, drawListRect.right);
                float dimpleCx = (overlapL + overlapR) * 0.5f;

                buildDimpledRoundRect(triggerPath, drawTriggerRect, anchorRadius, dimpleCx,
                        dimpleDepth * 0.74f, dimpleHalfW * 0.85f, openBelow, scratchArc);
                buildDimpledRoundRect(listPath, drawListRect, listRadius, dimpleCx,
                        dimpleDepth, dimpleHalfW, !openBelow, scratchArc);

                drawGlassPath(canvas, triggerPath, drawTriggerRect, 1f);
                drawGlassPath(canvas, listPath, drawListRect, 1f);
            }

            // Paint the live trigger label + rotating chevron inside the trigger lobe cleanly.
            canvas.save();
            canvas.translate(drawTriggerRect.left + triggerContent.getLeft(), drawTriggerRect.top + triggerContent.getTop());
            triggerContent.draw(canvas);
            canvas.restore();

            // Clip interactive un-squashed list content strictly inside the live morphing glass contour!
            canvas.save();
            canvas.clipPath(connected ? unifiedPath : listPath);
            super.dispatchDraw(canvas);
            canvas.restore();
        }

        private void drawFlatSurface(Canvas canvas) {
            float alpha = smoothstep(progress);
            // Keep trigger visually present in flat mode.
            triggerPath.rewind();
            triggerPath.addRoundRect(drawTriggerRect, anchorRadius, anchorRadius, Path.Direction.CW);
            flatFill.setColor(activeHighlight ? u.mix(u.surface, u.blue, u.dark ? 0.20f : 0.10f) : u.bg);
            flatFill.setAlpha(255);
            canvas.drawPath(triggerPath, flatFill);
            flatBorder.setColor(activeHighlight ? u.blue : u.line);
            flatBorder.setAlpha(255);
            canvas.drawPath(triggerPath, flatBorder);

            canvas.save();
            canvas.translate(drawTriggerRect.left + triggerContent.getLeft(), drawTriggerRect.top + triggerContent.getTop());
            triggerContent.draw(canvas);
            canvas.restore();

            listPath.rewind();
            listPath.addRoundRect(drawListRect, listRadius, listRadius, Path.Direction.CW);
            if (Build.VERSION.SDK_INT >= 28) {
                shadowPaint.setAlpha(Math.round(255f * alpha));
                canvas.drawPath(listPath, shadowPaint);
            }
            flatFill.setColor(u.surface);
            flatFill.setAlpha(Math.round(255f * alpha));
            canvas.drawPath(listPath, flatFill);
            flatBorder.setColor(u.line);
            flatBorder.setAlpha(Math.round(255f * alpha));
            canvas.drawPath(listPath, flatBorder);
        }

        private void drawGlassPath(Canvas canvas, Path path, RectF bounds, float alpha) {
            int a255 = Math.round(255f * clamp(alpha, 0f, 1f));
            if (a255 <= 0) return;

            // 1) Soft floating drop shadow hugging the exact organic glass contour.
            if (Build.VERSION.SDK_INT >= 28) {
                shadowPaint.setAlpha(a255);
                canvas.drawPath(path, shadowPaint);
            } else {
                // Soft fallback shadow for API 26-27.
                canvas.save();
                canvas.translate(0f, u.dp(4));
                flatFill.setColor(u.dark ? 0x38000000 : 0x16243a56);
                flatFill.setAlpha(Math.round((u.dark ? 56 : 22) * alpha));
                canvas.drawPath(path, flatFill);
                canvas.restore();
            }

            updateGlassShaders(bounds);

            // 2) Two-zone refracted blurred backdrop clipped to the organic glass path:
            //    stronger 1.085x lens magnification around the curved acrylic bevel, crisp 1.022x across center.
            canvas.save();
            canvas.clipPath(path);
            if (blurBackdrop != null && !blurBackdrop.isRecycled()) {
                backdropPaint.setAlpha(a255);
                float inv = 1f / backdropScale;
                float cx = bounds.centerX(), cy = bounds.centerY();
                canvas.save();
                canvas.scale(1.085f, 1.085f, cx, cy);
                canvas.scale(inv, inv);
                canvas.drawBitmap(blurBackdrop, 0f, 0f, backdropPaint);
                canvas.restore();

                float inset = u.dp(4.5f);
                if (bounds.width() > inset * 4f && bounds.height() > inset * 4f) {
                    innerLensRect.set(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset);
                    innerLensPath.rewind();
                    float ir = Math.max(4f, listRadius - inset);
                    innerLensPath.addRoundRect(innerLensRect, ir, ir, Path.Direction.CW);
                    canvas.save();
                    canvas.clipPath(innerLensPath);
                    canvas.scale(1.022f, 1.022f, cx, cy);
                    canvas.scale(inv, inv);
                    canvas.drawBitmap(blurBackdrop, 0f, 0f, backdropPaint);
                    canvas.restore();
                }
            }

            // 3) Sheer translucent crystal wash + oblique specular pools.
            glassFill.setAlpha(a255);
            canvas.drawPath(path, glassFill);

            float bw = Math.max(1f, bounds.width()), bh = Math.max(1f, bounds.height());
            poolMat.setScale(bw * 0.42f, bh * 0.34f);
            poolMat.postRotate(-8f);
            poolMat.postTranslate(bounds.left + bw * 0.16f, bounds.top + bh * 0.04f);
            keyPoolGrad.setLocalMatrix(poolMat);
            keyPoolPaint.setAlpha(a255);
            canvas.drawPath(path, keyPoolPaint);

            poolMat.setScale(bw * 0.44f, bh * 0.36f);
            poolMat.postRotate(-6f);
            poolMat.postTranslate(bounds.right - bw * 0.18f, bounds.bottom - bh * 0.04f);
            bouncePoolGrad.setLocalMatrix(poolMat);
            bouncePoolPaint.setAlpha(a255);
            canvas.drawPath(path, bouncePoolPaint);

            // 4) Soft inner bevel highlight.
            innerBevel.setAlpha(a255);
            canvas.drawPath(path, innerBevel);
            canvas.restore();

            // 5) Thin dark hairline outside the glass edge (lifts clear glass cleanly off light cards).
            outerLine.setAlpha(a255);
            canvas.drawPath(path, outerLine);

            // 6) Zhifan asymmetric 0.59 / 0.41 diagonal mirror specular rim.
            specRim.setAlpha(a255);
            canvas.drawPath(path, specRim);

            // 7) Live cross-frame GlassLight interaction (e.g. nearby StreakFlame or pulses).
            if (u.light != null) {
                u.light.drawReactiveGlass(canvas, this, bounds.left, bounds.top, bw, bh,
                        Math.min(listRadius, Math.min(bw, bh) * 0.5f), a255, false, 1.12f, true);
            }
        }

        @Override public boolean dispatchTouchEvent(MotionEvent ev) {
            if (dismissed) return false;
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                float x = ev.getX(), y = ev.getY();
                // Tapping trigger toggles mid-flight smoothly!
                if (drawTriggerRect.contains(x, y)) {
                    setOpening(!opening);
                    return true;
                }
                // Tapping outside both trigger & list smoothly closes in reverse.
                if (!drawListRect.contains(x, y)) {
                    setOpening(false);
                    return true;
                }
            }
            return super.dispatchTouchEvent(ev);
        }

        void dismissNow() {
            if (dismissed) return;
            dismissed = true;
            opening = false;
            if (animating) {
                Choreographer.getInstance().removeFrameCallback(frameCb);
                animating = false;
            }
            if (isAttachedToWindow()) {
                getViewTreeObserver().removeOnGlobalLayoutListener(imeListener);
            }
            a.hideKeyboard();
            chevron.setRotation(0f);
            trigger.setAlpha(1f);
            if (blurBackdrop != null && !blurBackdrop.isRecycled()) {
                blurBackdrop.recycle();
                blurBackdrop = null;
            }
            if (host.getTag(OVERLAY_TAG) == this) {
                host.setTag(OVERLAY_TAG, null);
            }
            if (overlay == this) {
                overlay = null;
            }
            if (getParent() instanceof ViewGroup) {
                ((ViewGroup) getParent()).removeView(this);
            }
        }

        private final class OptionRow extends LinearLayout {
            final Option opt;
            final TextView labelView;
            final TextView subtitleView;
            final TextView metaView;
            final View checkIcon;

            OptionRow(Option opt, String query) {
                super(a);
                this.opt = opt;
                boolean hasSub = opt.subtitle != null && !opt.subtitle.isEmpty();
                setOrientation(HORIZONTAL);
                setGravity(Gravity.CENTER_VERTICAL);
                setMinimumHeight(u.dp(hasSub ? 50 : 42));
                setClipChildren(false);
                setClipToPadding(false);
                u.pad(this, 12, hasSub ? 9 : 8, 10, hasSub ? 9 : 8);

                labelView = u.text("", 14.5f, opt.disabled ? u.muted : u.ink, false);
                labelView.setSingleLine(true);
                labelView.setEllipsize(TextUtils.TruncateAt.END);
                applyHighlightLabel(opt.label, query);

                if (hasSub) {
                    LinearLayout copy = u.col();
                    copy.addView(labelView, MATCH_PARENT, WRAP_CONTENT);
                    copy.addView(u.gap(2));
                    subtitleView = u.text(opt.subtitle, 12f, u.muted, false);
                    subtitleView.setSingleLine(true);
                    subtitleView.setEllipsize(TextUtils.TruncateAt.END);
                    copy.addView(subtitleView, MATCH_PARENT, WRAP_CONTENT);
                    u.weight(this, copy);
                } else {
                    subtitleView = null;
                    u.weight(this, labelView);
                }

                if (opt.meta != null && !opt.meta.isEmpty()) {
                    addView(u.space(8));
                    metaView = u.text(opt.meta, 12f, u.muted, false);
                    metaView.setFontFeatureSettings("tnum");
                    addView(metaView, WRAP_CONTENT, WRAP_CONTENT);
                } else {
                    metaView = null;
                }

                addView(u.space(8));
                checkIcon = u.icon("check", u.blue, 16);
                addView(checkIcon, u.dp(16), u.dp(16));

                if (opt.disabled) {
                    setAlpha(0.42f);
                    setEnabled(false);
                } else if (u.glass) {
                    Liquid.installGhost(u, this, 14f, 0f, 0f, this::onChoose);
                } else {
                    u.press(this, this::onChoose);
                }
                syncSelected();
            }

            private void applyHighlightLabel(String text, String q) {
                CharSequence formatted = FormulaText.format(text == null ? "" : text);
                if (q == null || q.isEmpty()) {
                    labelView.setText(formatted);
                    return;
                }
                String lower = formatted.toString().toLowerCase(Locale.ROOT);
                int idx = lower.indexOf(q);
                if (idx < 0) {
                    labelView.setText(formatted);
                    return;
                }
                SpannableString ss = new SpannableString(formatted);
                ss.setSpan(new ForegroundColorSpan(u.blue), idx, idx + q.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ss.setSpan(new StyleSpan(Typeface.BOLD), idx, idx + q.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                labelView.setText(ss);
            }

            private boolean isRowSelected() {
                if (opt.clearAll) {
                    return selectedValues.isEmpty() || (!multiSelect && selectedValues.contains(opt.value));
                }
                return selectedValues.contains(opt.value);
            }

            void syncSelected() {
                boolean on = isRowSelected();
                setSelected(on);
                if (!opt.disabled) {
                    labelView.setTextColor(on ? u.blue : u.ink);
                    labelView.setTypeface(Typeface.create("sans-serif", on ? Typeface.BOLD : Typeface.NORMAL));
                    if (metaView != null) metaView.setTextColor(on ? u.blue : u.muted);
                }
                checkIcon.setVisibility(on ? VISIBLE : INVISIBLE);
                if (!opt.disabled) {
                    if (u.glass) {
                        if (on) Liquid.setAccent(u, this, u.blue, 14f);
                        else Liquid.setGhost(u, this, 14f, 0f, 0f);
                    } else {
                        setBackground(on ? u.well(14f, u.blue) : null);
                    }
                    boolean hasSub = opt.subtitle != null && !opt.subtitle.isEmpty();
                    u.pad(this, 12, hasSub ? 9 : 8, 10, hasSub ? 9 : 8);
                }
            }

            private void onChoose() {
                if (opt.disabled || dismissed) return;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (multiSelect) {
                    if (opt.clearAll) {
                        selectedValues.clear();
                        syncTriggerText();
                        refreshSelection();
                        if (onMultiChange != null) onMultiChange.accept(selectedValues());
                        postDelayed(() -> setOpening(false), 55L);
                    } else {
                        if (!selectedValues.remove(opt.value)) selectedValues.add(opt.value);
                        syncTriggerText();
                        refreshSelection();
                        if (onMultiChange != null) onMultiChange.accept(selectedValues());
                    }
                } else {
                    selectedValues.clear();
                    if (!opt.clearAll || opt.value != null) selectedValues.add(opt.value);
                    syncTriggerText();
                    refreshSelection();
                    if (onSingleChange != null) onSingleChange.accept(opt.value);
                    postDelayed(() -> setOpening(false), 55L);
                }
            }
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
