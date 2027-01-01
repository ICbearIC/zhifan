package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ClickableSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Liquid Glass term lookup sheet with pull-down-to-dismiss and nested term navigation,
 *  plus a non-greedy span touch listener that preserves card long-press & swipes. */
final class TermSheet {
    private static final int SPAN_FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

    private TermSheet() {}

    static void annotateText(MainActivity a, TextView tv, JSONObject currentQ, boolean open, Runnable cardLongPress) {
        annotateWithCallback(a, tv, currentQ, open, cardLongPress, target -> show(a, target));
    }

    private static void annotateWithCallback(MainActivity a, TextView tv, JSONObject currentQ, boolean open,
                                             Runnable cardLongPress, Consumer<JSONObject> onTermClick) {
        if (a == null || tv == null) return;
        TermIndex index = a.termIndex();
        if (index == null || index.isEmpty()) return;
        CharSequence raw = tv.getText();
        if (raw == null || raw.length() < 2) return;
        String selfId = currentQ == null ? "" : currentQ.optString("id");
        Set<String> blocked = TermIndex.spoilerKeys(currentQ, open);
        List<TermIndex.Match> matches = index.findMatches(raw.toString(), selfId, blocked);
        if (matches.isEmpty()) return;

        SpannableStringBuilder ssb = new SpannableStringBuilder(raw);
        for (int i = 0; i < matches.size(); i++) {
            TermIndex.Match m = matches.get(i);
            JSONObject target = a.lookup.get(m.id);
            if (target == null) continue;
            ssb.setSpan(new TermSpan(a.u, target, onTermClick), m.start, m.end, SPAN_FLAGS);
        }
        tv.setText(ssb, TextView.BufferType.SPANNABLE);
        tv.setHighlightColor(Color.TRANSPARENT);
        tv.setOnTouchListener(new TermTouchListener(tv, cardLongPress));
    }

    private static final class TermSpan extends ClickableSpan {
        private final Ui ui;
        private final JSONObject target;
        private final Consumer<JSONObject> onClick;

        TermSpan(Ui ui, JSONObject target, Consumer<JSONObject> onClick) {
            this.ui = ui;
            this.target = target;
            this.onClick = onClick;
        }

        @Override public void updateDrawState(TextPaint p) {
            p.setColor(ui.blue);
            p.setUnderlineText(true);
        }

        @Override public void onClick(View v) {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (onClick != null) onClick.accept(target);
        }
    }

    /** Only claims touch events whose ACTION_DOWN actually lands on a TermSpan glyph.
     *  Non-span touches return false immediately so ScrollView, QuestionPager, and
     *  review card long-press work without interference. */
    private static final class TermTouchListener implements View.OnTouchListener {
        private final TextView tv;
        private final Runnable cardLongPress;
        private final int slop;
        private final int longPressMs;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private TermSpan pending;
        private float downX, downY;
        private boolean longFired;
        private final Runnable fireLong = new Runnable() {
            @Override public void run() {
                if (pending == null || cardLongPress == null) return;
                longFired = true;
                pending = null;
                tv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                cardLongPress.run();
            }
        };

        TermTouchListener(TextView tv, Runnable cardLongPress) {
            this.tv = tv;
            this.cardLongPress = cardLongPress;
            ViewConfiguration vc = ViewConfiguration.get(tv.getContext());
            this.slop = vc.getScaledTouchSlop();
            this.longPressMs = ViewConfiguration.getLongPressTimeout();
        }

        private TermSpan hitSpan(MotionEvent e) {
            CharSequence cs = tv.getText();
            Layout layout = tv.getLayout();
            if (!(cs instanceof Spanned) || layout == null) return null;
            float lx = e.getX() - tv.getTotalPaddingLeft() + tv.getScrollX();
            float ly = e.getY() - tv.getTotalPaddingTop() + tv.getScrollY();
            if (ly < 0 || ly >= layout.getHeight()) return null;
            int line = layout.getLineForVertical((int) ly);
            int lineStart = layout.getLineStart(line);
            int lineEnd = layout.getLineEnd(line);
            Spanned sp = (Spanned) cs;
            TermSpan[] spans = sp.getSpans(lineStart, lineEnd, TermSpan.class);
            if (spans == null || spans.length == 0) return null;
            float pad = 5f * tv.getResources().getDisplayMetrics().density;
            for (TermSpan span : spans) {
                int s = Math.max(lineStart, sp.getSpanStart(span));
                int end = Math.min(lineEnd, sp.getSpanEnd(span));
                if (end <= s) continue;
                float x1 = layout.getPrimaryHorizontal(s);
                float x2 = end >= lineEnd ? layout.getLineRight(line) : layout.getPrimaryHorizontal(end);
                float left = Math.min(x1, x2) - pad;
                float right = Math.max(x1, x2) + pad;
                if (lx >= left && lx <= right) return span;
            }
            return null;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                handler.removeCallbacks(fireLong);
                longFired = false;
                pending = hitSpan(e);
                if (pending == null) return false;
                downX = e.getX();
                downY = e.getY();
                if (cardLongPress != null) handler.postDelayed(fireLong, longPressMs);
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (pending != null) {
                    if (Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop) {
                        handler.removeCallbacks(fireLong);
                        pending = null;
                    }
                }
                return pending != null;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(fireLong);
                pending = null;
                return false;
            }
            if (action == MotionEvent.ACTION_UP) {
                handler.removeCallbacks(fireLong);
                TermSpan clicked = pending;
                pending = null;
                if (!longFired && clicked != null
                        && Math.abs(e.getX() - downX) <= slop
                        && Math.abs(e.getY() - downY) <= slop) {
                    clicked.onClick(tv);
                    return true;
                }
                return longFired;
            }
            return false;
        }
    }

    static void show(MainActivity a, JSONObject initialTerm) {
        if (a == null || initialTerm == null || a.isFinishing()) return;
        new SheetController(a, initialTerm).open();
    }

    private static final class SheetController {
        private final MainActivity a;
        private final Ui u;
        private final Dialog dialog;
        private final ArrayDeque<JSONObject> stack = new ArrayDeque<>();
        private final LinearLayout card;
        private final int slop;
        private ScrollView bodyScroll;
        private View dragHeader;
        private boolean dismissing;

        SheetController(MainActivity a, JSONObject initialTerm) {
            this.a = a;
            this.u = a.u;
            this.slop = ViewConfiguration.get(a).getScaledTouchSlop();
            this.stack.push(initialTerm);
            this.dialog = new Dialog(a) {
                @Override public void onBackPressed() {
                    if (stack.size() > 1) {
                        stack.pop();
                        render();
                    } else {
                        dismissAnimated();
                    }
                }
            };
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            card = u.col();
            card.setClickable(true);
            card.setClipChildren(false);
            card.setClipToPadding(false);
            GradientDrawable backing = new GradientDrawable();
            backing.setCornerRadius(u.dp(26));
            backing.setColor(u.wash);
            Drawable cardBg = u.round(u.surface, 26);
            card.setBackground(new LayerDrawable(new Drawable[]{backing, cardBg}));
            if (cardBg instanceof Surface) ((Surface) cardBg).bind(card);
            u.floatView(card, 10);
        }

        void open() {
            render();
            DragHost host = new DragHost();
            host.addView(card, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            dialog.setContentView(host);
            dialog.setCancelable(true);
            dialog.setCanceledOnTouchOutside(true);
            Window win = dialog.getWindow();
            if (win != null) {
                win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                win.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
                win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                win.setDimAmount(u.dark ? .58f : .28f);
            }
            if (ValueAnimator.areAnimatorsEnabled()) {
                card.setAlpha(0f);
                card.setTranslationY(u.dp(56));
            }
            dialog.show();
            if (ValueAnimator.areAnimatorsEnabled()) {
                card.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(u.smooth).start();
                if (u.glass) FrameLight.illuminate(card, u, true, EdgeBeam.BLUE);
            }
        }

        private void dismissAnimated() {
            if (dismissing || !dialog.isShowing()) return;
            dismissing = true;
            if (!ValueAnimator.areAnimatorsEnabled()) {
                dialog.dismiss();
                return;
            }
            float targetY = Math.max(u.dp(220), card.getHeight() + u.dp(40));
            card.animate().translationY(targetY).alpha(0f).setDuration(190).setInterpolator(u.smooth)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator animation) {
                            if (dialog.isShowing()) dialog.dismiss();
                        }
                    }).start();
        }

        private void render() {
            JSONObject term = stack.peek();
            if (term == null) return;
            final String id = term.optString("id");
            card.removeAllViews();
            u.pad(card, 18, 10, 18, 18);

            // Handle + header drag zone
            LinearLayout topZone = u.col();
            topZone.setClipChildren(false);
            topZone.setClipToPadding(false);

            FrameLayout handleWrap = new FrameLayout(a);
            View handle = new View(a);
            handle.setBackground(u.round(Ui.alpha(u.muted, u.dark ? 115 : 88), 3));
            handleWrap.addView(handle, new FrameLayout.LayoutParams(u.dp(40), u.dp(4.5f), Gravity.CENTER));
            topZone.addView(handleWrap, MATCH_PARENT, u.dp(18));

            LinearLayout header = u.row();
            header.setGravity(Gravity.CENTER_VERTICAL);
            if (stack.size() > 1) {
                TextView backPill = u.text("‹ 返回", 13.5f, u.blue, true);
                backPill.setGravity(Gravity.CENTER);
                backPill.setMinHeight(u.dp(32));
                u.pad(backPill, 10, 4, 10, 4);
                Liquid.installAccent(u, backPill, u.blue, 14, () -> {
                    if (stack.size() > 1) {
                        stack.pop();
                        render();
                    }
                });
                header.addView(backPill, WRAP_CONTENT, WRAP_CONTENT);
                header.addView(u.space(10));
            }
            LinearLayout titleCol = u.col();
            TextView title = u.text(term.optString("q"), 20, u.ink, true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            titleCol.addView(title);

            JSONArray topics = a.bank.optJSONArray("topics");
            int ch = term.optInt("ch", 1);
            String chTag = Planner.chapterTag(ch, topics == null ? "" : topics.optString(ch - 1));
            StringBuilder meta = new StringBuilder(chTag).append(" · ").append(Planner.label(Planner.kind(term)));
            String alias = term.optString("alias").trim();
            if (!alias.isEmpty()) meta.append(" · ").append(alias);
            TextView sub = u.text(meta.toString(), 12.5f, u.muted, false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            titleCol.addView(u.gap(3));
            titleCol.addView(sub);
            u.weight(header, titleCol);

            header.addView(u.space(8));
            FrameLayout starBtn = new FrameLayout(a);
            starBtn.setContentDescription(a.saved(id) ? "取消收藏" : "收藏");
            Runnable syncStar = () -> {
                boolean on = a.saved(id);
                starBtn.removeAllViews();
                starBtn.addView(u.icon(on ? "starFill" : "star", on ? (u.dark ? 0xffffd633 : 0xffffbe0b) : u.muted, 20),
                        new FrameLayout.LayoutParams(u.dp(20), u.dp(20), Gravity.CENTER));
                starBtn.setContentDescription(on ? "取消收藏" : "收藏");
            };
            syncStar.run();
            Liquid.installGhost(u, starBtn, 20, 0, 0, () -> {
                a.toggleSaved(id);
                syncStar.run();
                starBtn.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                a.syncActiveFavoriteGlow();
            });
            header.addView(starBtn, u.dp(40), u.dp(40));

            topZone.addView(header, MATCH_PARENT, WRAP_CONTENT);
            topZone.addView(u.gap(10));
            u.rule(topZone, 0);
            dragHeader = topZone;
            card.addView(topZone, MATCH_PARENT, WRAP_CONTENT);

            // Scrollable definition body capped at ~54% of window height
            int maxBodyH = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.54f);
            ScrollView scroller = new ScrollView(a) {
                @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    int maxSpec = MeasureSpec.makeMeasureSpec(maxBodyH, MeasureSpec.AT_MOST);
                    super.onMeasure(widthMeasureSpec, maxSpec);
                }
            };
            scroller.setVerticalScrollBarEnabled(false);
            scroller.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            LinearLayout body = u.col();
            u.pad(body, 2, 12, 2, 10);

            Consumer<JSONObject> pushTerm = target -> {
                if (target == null || id.equals(target.optString("id"))) return;
                stack.push(target);
                render();
            };

            String ans = term.optString("a").trim();
            if (!ans.isEmpty()) {
                TextView ansView = u.text(ans, 16.5f, u.ink, false);
                ansView.setLineSpacing(u.dp(5), 1.08f);
                annotateWithCallback(a, ansView, term, true, null, pushTerm);
                body.addView(ansView, MATCH_PARENT, WRAP_CONTENT);
            }

            String tip = term.optString("tip").trim();
            if (!tip.isEmpty()) {
                body.addView(u.gap(10));
                TextView tipView = u.text(tip, 14.5f, u.muted, false);
                tipView.setLineSpacing(u.dp(4), 1f);
                annotateWithCallback(a, tipView, term, true, null, pushTerm);
                body.addView(tipView, MATCH_PARENT, WRAP_CONTENT);
            }

            String note = term.optString("note").trim();
            if (!note.isEmpty()) {
                body.addView(u.gap(12));
                body.addView(u.text(term.optString("noteTitle", "核对说明"), 13.5f, u.amber, true));
                body.addView(u.gap(4));
                TextView noteView = u.text(note, 14, u.muted, false);
                noteView.setLineSpacing(u.dp(3), 1f);
                body.addView(noteView, MATCH_PARENT, WRAP_CONTENT);
            }

            String ref = term.optString("ref").trim();
            if (!ref.isEmpty()) {
                body.addView(u.gap(10));
                body.addView(u.text(ref, 12.5f, u.muted, false));
            }

            if (a.hasPhotos(term, false)) {
                body.addView(u.gap(12));
                TextView photoBtn = u.text("查看参考原图", 14, u.blue, true);
                photoBtn.setGravity(Gravity.CENTER);
                photoBtn.setMinHeight(u.dp(38));
                Liquid.installAccent(u, photoBtn, 0, 18, () -> a.photos(term, false));
                u.pad(photoBtn, 14, 6, 14, 6);
                body.addView(photoBtn, WRAP_CONTENT, WRAP_CONTENT);
            }

            List<JSONObject> sibs = a.siblings(term);
            if (!sibs.isEmpty()) {
                body.addView(u.gap(14));
                u.rule(body, 0);
                body.addView(u.gap(10));
                body.addView(u.text("相关考点", 12.5f, u.muted, true));
                body.addView(u.gap(8));
                int shown = 0;
                for (JSONObject sq : sibs) {
                    if (shown >= 4) break;
                    String label = sq.optString("q").replaceAll("\\{\\{[^}]+\\}\\}", "____").trim();
                    if (label.isEmpty()) continue;
                    if (shown > 0) body.addView(u.gap(6));
                    LinearLayout row = u.row();
                    row.setMinimumHeight(u.dp(38));
                    TextView name = u.text(label, 14, u.ink, false);
                    name.setMaxLines(1);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    u.weight(row, name);
                    row.addView(u.space(6));
                    row.addView(u.icon("right", u.muted, 13));
                    final JSONObject target = sq;
                    Liquid.installGhost(u, row, 14, 0, 0, () -> {
                        if (!target.optString("a").trim().isEmpty()) {
                            pushTerm.accept(target);
                        } else {
                            a.saveActiveSessionDraft();
                            dialog.dismiss();
                            a.start(Collections.singletonList(target.optString("id")), Planner.label(Planner.kind(target)));
                        }
                    });
                    u.pad(row, 8, 5, 8, 5);
                    body.addView(row, MATCH_PARENT, WRAP_CONTENT);
                    shown++;
                }
            }

            scroller.addView(body, MATCH_PARENT, WRAP_CONTENT);
            bodyScroll = scroller;
            card.addView(scroller, MATCH_PARENT, WRAP_CONTENT);

            // Footer actions
            card.addView(u.gap(12));
            LinearLayout footer = u.row();
            footer.setClipChildren(false);
            footer.setClipToPadding(false);
            TextView practiceBtn = u.button("练此词条", false, () -> {
                a.saveActiveSessionDraft();
                dialog.dismiss();
                a.start(Collections.singletonList(id), "词条速练");
            });
            practiceBtn.setMinHeight(u.dp(46));
            TextView closeBtn = u.clearButton("关闭", this::dismissAnimated);
            closeBtn.setMinHeight(u.dp(46));
            footer.addView(practiceBtn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
            footer.addView(u.space(10));
            footer.addView(closeBtn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
            card.addView(footer, MATCH_PARENT, WRAP_CONTENT);
        }

        private final class DragHost extends FrameLayout {
            private float downX, downY;
            private boolean eligible, dragging;
            private VelocityTracker velocity;

            DragHost() {
                super(a);
                setClipChildren(false);
                setClipToPadding(false);
                u.pad(this, 14, 24, 14, 16);
                setOnClickListener(v -> dismissAnimated());
            }

            @Override protected void onMeasure(int ws, int hs) {
                int available = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight();
                card.getLayoutParams().width = Math.max(1, Math.min(available, u.dp(440)));
                super.onMeasure(ws, hs);
            }

            @Override public boolean dispatchTouchEvent(MotionEvent ev) {
                if (u.light != null) u.light.onTouch(ev.getRawX(), ev.getRawY(), ev.getActionMasked());
                return super.dispatchTouchEvent(ev);
            }

            private boolean insideCardHeader(float x, float y) {
                if (dragHeader == null) return false;
                float cy = y - card.getTop();
                float cx = x - card.getLeft();
                return cx >= 0 && cx <= card.getWidth() && cy >= 0 && cy <= dragHeader.getBottom() + u.dp(12);
            }

            private boolean insideCard(float x, float y) {
                return x >= card.getLeft() && x <= card.getRight() && y >= card.getTop() && y <= card.getBottom();
            }

            @Override public boolean onInterceptTouchEvent(MotionEvent e) {
                if (dismissing) return true;
                int act = e.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    downX = e.getX();
                    downY = e.getY();
                    dragging = false;
                    boolean onHeader = insideCardHeader(downX, downY);
                    boolean onBodyAtTop = insideCard(downX, downY) && (bodyScroll == null || bodyScroll.getScrollY() <= 0);
                    eligible = onHeader || onBodyAtTop;
                    if (velocity != null) { velocity.recycle(); velocity = null; }
                    if (eligible) {
                        velocity = VelocityTracker.obtain();
                        velocity.addMovement(e);
                    }
                    return false;
                }
                if (act == MotionEvent.ACTION_MOVE && eligible && !dragging) {
                    if (velocity != null) velocity.addMovement(e);
                    float dx = Math.abs(e.getX() - downX);
                    float dy = e.getY() - downY;
                    if (dy > slop && dy > dx * 1.15f) {
                        boolean onHeader = insideCardHeader(downX, downY);
                        if (onHeader || bodyScroll == null || bodyScroll.getScrollY() <= 0) {
                            dragging = true;
                            return true;
                        }
                    } else if (dy < -slop) {
                        eligible = false;
                    }
                }
                return dragging;
            }

            @Override public boolean onTouchEvent(MotionEvent e) {
                if (!dragging) return super.onTouchEvent(e);
                if (velocity != null) velocity.addMovement(e);
                int act = e.getActionMasked();
                float dy = Math.max(0f, e.getY() - downY);
                if (act == MotionEvent.ACTION_MOVE) {
                    card.setTranslationY(dy);
                    float frac = Math.min(1f, dy / Math.max(1f, card.getHeight()));
                    card.setScaleX(1f - 0.025f * frac);
                    card.setScaleY(1f - 0.025f * frac);
                    card.setAlpha(1f - 0.35f * frac);
                    return true;
                }
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    float vy = 0f;
                    if (velocity != null) {
                        velocity.computeCurrentVelocity(1000, u.dp(5000));
                        vy = velocity.getYVelocity();
                        velocity.recycle();
                        velocity = null;
                    }
                    dragging = false;
                    eligible = false;
                    float threshold = Math.min(card.getHeight() * 0.28f, u.dp(110));
                    if (act == MotionEvent.ACTION_UP && (vy > u.dp(900) || dy > threshold)) {
                        dismissAnimated();
                    } else if (ValueAnimator.areAnimatorsEnabled()) {
                        card.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                                .setDuration(210).setInterpolator(u.smooth).start();
                    } else {
                        card.setTranslationY(0f);
                        card.setScaleX(1f);
                        card.setScaleY(1f);
                        card.setAlpha(1f);
                    }
                    return true;
                }
                return true;
            }
        }
    }
}
