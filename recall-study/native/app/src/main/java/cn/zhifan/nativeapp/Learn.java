package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Chapter-first learning module: browse with answers visible -> optional mark-known -> shuffled mini-quiz -> FSRS entry. */
final class Learn {
    static final int PHASE_BROWSE = 0, PHASE_QUIZ = 1, PHASE_SUMMARY = 2;
    private static final String[] RATINGS = {"没记住", "有点模糊", "记住了"};
    private static final Pattern GAP_TOKEN = Pattern.compile("\\{\\{([^{}]+)\\}\\}");
    private static final PathInterpolator EASE = new PathInterpolator(.2f, .75f, .25f, 1f);
    private static final PathInterpolator GLIDE = new PathInterpolator(.22f, .86f, .24f, 1f);

    private static final String[] MODES = {
            Planner.LEARN_CONCEPT, Planner.LEARN_KEY, Planner.LEARN_FULL
    };

    private Learn() {}

    static String draftMode(JSONObject draft) {
        if (draft == null) return Planner.LEARN_FULL;
        String m = draft.optString("mode");
        if (!m.isEmpty()) return Planner.normalizeLearnMode(m);
        return draft.optBoolean("keyOnly") ? Planner.LEARN_KEY : Planner.LEARN_FULL;
    }

    static void showModeSheet(MainActivity a, Runnable onChanged) {
        String current = a.learnMode();
        int selected = 2;
        String[] labels = new String[MODES.length];
        for (int i = 0; i < MODES.length; i++) {
            String m = MODES[i];
            if (m.equals(current)) selected = i;
            boolean effVar = a.effectiveLearnVariants(m);
            JSONObject prog = Planner.learnProgress(a.bank, a.records(), m, effVar);
            int total = prog.optInt("total");
            String tag = Planner.LEARN_CONCEPT.equals(m) ? "每考点 1 题"
                    : Planner.LEARN_KEY.equals(m) ? "标星重点"
                    : effVar ? "主干含变式" : "全部主干";
            labels[i] = Planner.learnModeLabel(m) + " · " + total + " 题（" + tag + "）";
        }
        new GlassSheet(a)
                .setTitle("新学范围")
                .setSingleChoiceItems(labels, selected, (d, which) -> {
                    if (which < 0 || which >= MODES.length) return;
                    String chosen = MODES[which];
                    if (chosen.equals(a.learnMode())) return;
                    a.setLearnMode(chosen);
                    if (onChanged != null) onChanged.run();
                })
                .show();
    }

    static boolean isDraftValid(MainActivity a, JSONObject draft) {
        if (draft == null || draft.optBoolean("complete")) return false;
        if (!a.courseId().equals(draft.optString("course"))) return false;
        int phase = draft.optInt("phase", PHASE_BROWSE);
        if (phase == PHASE_BROWSE) {
            JSONArray ids = draft.optJSONArray("batchIds");
            return ids != null && ids.length() > 0;
        }
        if (phase == PHASE_QUIZ) {
            JSONArray queue = draft.optJSONArray("quizQueue");
            return queue != null && queue.length() > 0;
        }
        return false;
    }

    static String draftPhaseLabel(JSONObject draft) {
        return draft != null && draft.optInt("phase", PHASE_BROWSE) == PHASE_QUIZ ? "小测中" : "浏览中";
    }

    static View chaptersPage(MainActivity a) {
        Ui u = a.u;
        boolean hasVariants = Planner.hasVariants(a.bank);
        LinearLayout l = a.page("按章学习");

        LinearLayout overview = u.card();
        overview.setClipChildren(false);
        overview.setClipToPadding(false);
        u.pad(overview, 20, 16, 20, 14);
        LinearLayout topHost = u.col();
        overview.addView(topHost, MATCH_PARENT, WRAP_CONTENT);
        overview.addView(u.gap(12));
        u.rule(overview, 0);
        overview.addView(u.gap(12));

        boolean[] syncing = {false};
        Runnable[] sync = new Runnable[1];

        LinearLayout segBar = u.row();
        segBar.setClipChildren(false);
        segBar.setClipToPadding(false);
        segBar.setBackground(u.well(18));
        u.pad(segBar, 4, 4, 4, 4);
        TextView[] segs = new TextView[MODES.length];
        for (int i = 0; i < MODES.length; i++) {
            final String targetMode = MODES[i];
            TextView seg = u.text(Planner.learnModeLabel(targetMode), 14, u.muted, false);
            seg.setGravity(Gravity.CENTER);
            seg.setMinHeight(u.dp(38));
            seg.setSingleLine(true);
            seg.setEllipsize(TextUtils.TruncateAt.END);
            seg.setContentDescription("学习模式：" + Planner.learnModeLabel(targetMode));
            u.pad(seg, 6, 8, 6, 8);
            Liquid.installGhost(u, seg, 14, 0, 0, () -> {
                if (targetMode.equals(a.learnMode())) return;
                a.setLearnMode(targetMode);
                sync[0].run();
                if (u.glass && ValueAnimator.areAnimatorsEnabled()) FrameLight.illuminate(overview, u, true, EdgeBeam.BLUE);
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
            if (i > 0) slp.leftMargin = u.dp(4);
            segBar.addView(seg, slp);
            segs[i] = seg;
        }
        overview.addView(segBar, MATCH_PARENT, WRAP_CONTENT);
        TextView modeCap = u.text("", 12, u.muted, false);
        u.pad(modeCap, 2, 8, 2, 2);
        overview.addView(modeCap, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout varWrap = null;
        Switch varSw = null;
        TextView varCap = null;
        if (hasVariants) {
            varWrap = u.col();
            varWrap.addView(u.gap(8));
            u.rule(varWrap, 0);
            varWrap.addView(u.gap(4));
            varSw = GlassSheet.preference(u, "浏览包含派生变式", a.learnIncludeVariants());
            varSw.setContentDescription("浏览包含派生变式");
            varWrap.addView(varSw, MATCH_PARENT, WRAP_CONTENT);
            varCap = u.text("", 12, u.muted, false);
            u.pad(varCap, 0, 0, 0, 2);
            varWrap.addView(varCap, MATCH_PARENT, WRAP_CONTENT);
            overview.addView(varWrap, MATCH_PARENT, WRAP_CONTENT);
        }
        l.addView(overview);

        LinearLayout draftHost = u.col();
        l.addView(draftHost, MATCH_PARENT, WRAP_CONTENT);

        l.addView(u.gap(16));
        LinearLayout list = u.card();
        u.pad(list, 0, 4, 0, 4);
        l.addView(list);
        l.addView(u.gap(12));
        LinearLayout chTip = u.row();
        chTip.setGravity(Gravity.CENTER_VERTICAL);
        chTip.addView(u.icon("bulb", u.muted, 14));
        chTip.addView(u.space(6));
        chTip.addView(u.text("每批约 5 题 · 先看后测入复习", 12.5f, u.muted, false));
        l.addView(chTip);

        final LinearLayout fVarWrap = varWrap;
        final Switch fVarSw = varSw;
        final TextView fVarCap = varCap;
        sync[0] = () -> {
            String mode = a.learnMode();
            boolean fullMode = Planner.LEARN_FULL.equals(mode);
            boolean rawVariants = a.learnIncludeVariants();
            boolean effVariants = fullMode && rawVariants;
            JSONObject progress = Planner.learnProgress(a.bank, a.records(), mode, effVariants);
            int total = progress.optInt("total");
            int learned = progress.optInt("learned");
            int unlearned = progress.optInt("unlearned");
            JSONArray chapters = MainActivity.arr(progress, "chapters");

            topHost.removeAllViews();
            LinearLayout top = u.row();
            LinearLayout copy = u.col();
            copy.addView(u.text(total == 0 ? "暂无符合条件的题目" : unlearned == 0 ? "全课已学完" : "课程学习进度", 20, u.ink, true));
            copy.addView(u.gap(6));
            String ovCap = total == 0
                    ? (Planner.LEARN_KEY.equals(mode) ? "当前课程未标记重点题，请切换至「极速考点」或「完整主干」" : "请先导入题库内容")
                    : "已学 " + learned + " / " + total + " 题" + (unlearned > 0 ? " · 还剩 " + unlearned + " 题" : " · 点击章节可考前速览");
            copy.addView(u.text(ovCap, 14, u.muted, false));
            u.weight(top, copy);
            if (total > 0) top.addView(new Motion.Ring(u, learned, total, true), u.dp(62), u.dp(62));
            topHost.addView(top, MATCH_PARENT, WRAP_CONTENT);

            for (int i = 0; i < MODES.length; i++) {
                boolean on = MODES[i].equals(mode);
                segs[i].setSelected(on);
                segs[i].setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                segs[i].setTextColor(on ? u.blue : u.muted);
                if (on) Liquid.setAccent(u, segs[i], u.blue, 14);
                else Liquid.setGhost(u, segs[i], 14, 0, 0);
                u.pad(segs[i], 6, 8, 6, 8);
            }
            modeCap.setText(Planner.learnModeDesc(mode, effVariants));
            if (fVarWrap != null) {
                fVarWrap.setVisibility(fullMode ? View.VISIBLE : View.GONE);
            }
            if (fVarCap != null) {
                fVarCap.setText(rawVariants ? "主干卡与派生变式卡全部逐张浏览" : "仅浏览主干卡，小测与复习自动穿插同考点变式");
            }
            syncing[0] = true;
            if (fVarSw != null) fVarSw.setChecked(rawVariants);
            syncing[0] = false;

            draftHost.removeAllViews();
            JSONObject draft = a.state.optJSONObject("learnDraft");
            if (isDraftValid(a, draft)) {
                int dCh = draft.optInt("chapter", 1);
                String dMode = draftMode(draft);
                boolean dVar = Planner.LEARN_FULL.equals(dMode) && draft.optBoolean("includeVariants", effVariants);
                JSONArray dIds = MainActivity.arr(draft, "batchIds");
                draftHost.addView(u.gap(14));
                LinearLayout cont = u.card();
                u.pad(cont, 0, 2, 0, 2);
                LinearLayout row = u.row();
                u.pad(row, 18, 13, 16, 13);
                row.setMinimumHeight(u.dp(62));
                row.addView(u.icon("history", u.blue, 20));
                row.addView(u.space(13));
                LinearLayout mid = u.col();
                mid.addView(u.text("继续上次学习", 16, u.ink, true));
                mid.addView(u.gap(3));
                mid.addView(u.text(Planner.chapterTag(a.bank, dCh) + " · " + draftPhaseLabel(draft) + " · 本批 " + dIds.length() + " 题 · " + Planner.learnModeLabel(dMode), 13, u.muted, false));
                u.weight(row, mid);
                row.addView(u.space(8));
                row.addView(u.icon("right", u.muted, 14));
                Liquid.installGhost(u, row, 18, 4, 4, () ->
                        a.startLearnBatch(dCh, dMode, dVar, MainActivity.strings(dIds), draft));
                cont.addView(row);
                draftHost.addView(cont);
            }

            list.removeAllViews();
            for (int i = 0; i < chapters.length(); i++) {
                JSONObject item = chapters.optJSONObject(i);
                if (item == null) continue;
                if (i > 0) u.rule(list, 54);
                int ch = item.optInt("ch");
                String title = item.optString("title", "章节 " + ch);
                int chTotal = item.optInt("total");
                int chLearned = item.optInt("learned");
                int chLeft = item.optInt("unlearned");
                int batchesLeft = item.optInt("batchesLeft");
                boolean empty = chTotal == 0;
                boolean done = chTotal > 0 && chLeft == 0;

                LinearLayout row = u.row();
                u.pad(row, 18, 13, 16, 13);
                row.setMinimumHeight(u.dp(68));
                row.addView(new Motion.Ring(u, chLearned, Math.max(1, chTotal), false), u.dp(23), u.dp(23));
                row.addView(u.space(13));
                LinearLayout mid = u.col();
                TextView tv = u.text(Planner.chapterLabel(ch, title, "  "), 16, empty ? u.muted : u.ink, true);
                tv.setMaxLines(1);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                mid.addView(tv);
                mid.addView(u.gap(4));
                String sub = empty ? (Planner.LEARN_KEY.equals(mode) ? "本章暂无重点题" : "本章暂无题目")
                        : done ? "已学完 · 点击考前速览"
                        : "还剩 " + chLeft + " 题 · 约 " + batchesLeft + " 批";
                mid.addView(u.text(sub, 13, done ? u.green : u.muted, false));
                u.weight(row, mid);
                row.addView(u.space(8));
                row.addView(u.text(empty ? "0" : chLearned + " / " + chTotal, 14, done ? u.green : u.muted, false));
                if (!empty) {
                    row.addView(u.space(6));
                    row.addView(u.icon("right", u.muted, 14));
                    Liquid.installGhost(u, row, 18, 4, 4, () -> {
                        if (done) {
                            a.startLearnPreview(ch, mode);
                            return;
                        }
                        JSONObject existing = a.state.optJSONObject("learnDraft");
                        if (isDraftValid(a, existing) && existing.optInt("chapter") == ch
                                && draftMode(existing).equals(mode)
                                && (!fullMode || existing.optBoolean("includeVariants", effVariants) == effVariants)) {
                            a.startLearnBatch(ch, mode, effVariants, MainActivity.strings(MainActivity.arr(existing, "batchIds")), existing);
                            return;
                        }
                        List<String> batch = Planner.nextLearnBatch(a.bank, a.records(), ch, mode, effVariants);
                        if (batch.isEmpty()) a.startLearnPreview(ch, mode);
                        else a.startLearnBatch(ch, mode, effVariants, batch, null);
                    });
                } else {
                    row.setAlpha(.62f);
                }
                list.addView(row);
            }
        };

        if (varSw != null) {
            varSw.setOnCheckedChangeListener((v, checked) -> {
                if (syncing[0]) return;
                a.setLearnIncludeVariants(checked);
                sync[0].run();
                if (u.glass && ValueAnimator.areAnimatorsEnabled()) FrameLight.illuminate(overview, u, true, EdgeBeam.BLUE);
            });
        }
        sync[0].run();
        return a.pageScroll(l);
    }

    private static final class QuizTurn {
        final String id;
        final int repeats;
        final boolean rollback;
        final boolean variantProbe;
        int grade = -1, pick = -1;
        boolean open, hint, usedHint, hesitant, hadMiss;
        int[] order;
        final Set<Integer> shown = new HashSet<>();

        QuizTurn(String id, int repeats, boolean hadMiss) {
            this(id, repeats, hadMiss, false, false);
        }

        QuizTurn(String id, int repeats, boolean hadMiss, boolean rollback) {
            this(id, repeats, hadMiss, rollback, false);
        }

        QuizTurn(String id, int repeats, boolean hadMiss, boolean rollback, boolean variantProbe) {
            this.id = id;
            this.repeats = Math.max(0, repeats);
            this.hadMiss = hadMiss;
            this.rollback = rollback;
            this.variantProbe = variantProbe;
        }

        QuizTurn(JSONObject x) {
            this(x.optString("id"), x.optInt("repeats", 0), x.optBoolean("hadMiss"), x.optBoolean("rollback"), x.optBoolean("variantProbe"));
            grade = x.optInt("grade", -1);
            pick = x.optInt("pick", -1);
            open = x.optBoolean("open");
            hint = x.optBoolean("hint");
            usedHint = x.optBoolean("usedHint");
            hesitant = x.optBoolean("hesitant");
            JSONArray ord = x.optJSONArray("order");
            if (ord != null && ord.length() > 0) {
                order = new int[ord.length()];
                for (int i = 0; i < ord.length(); i++) order[i] = ord.optInt(i);
            }
            JSONArray found = x.optJSONArray("shown");
            if (found != null) for (int i = 0; i < found.length(); i++) shown.add(found.optInt(i));
        }

        JSONObject json() throws JSONException {
            JSONObject x = new JSONObject().put("id", id);
            if (repeats > 0) x.put("repeats", repeats);
            if (grade >= 0) x.put("grade", grade);
            if (pick >= 0) x.put("pick", pick);
            if (open) x.put("open", true);
            if (hint) x.put("hint", true);
            if (usedHint) x.put("usedHint", true);
            if (hesitant) x.put("hesitant", true);
            if (hadMiss) x.put("hadMiss", true);
            if (rollback) x.put("rollback", true);
            if (variantProbe) x.put("variantProbe", true);
            if (order != null && order.length > 0) {
                JSONArray ord = new JSONArray();
                for (int v : order) ord.put(v);
                x.put("order", ord);
            }
            if (!shown.isEmpty()) x.put("shown", new JSONArray(shown));
            return x;
        }
    }

    static final class Session {
        private final MainActivity a;
        private final Ui u;
        private final Practice.Page root;
        private final QuestionPager area;
        private Face face;

        private int chapter;
        private String mode;
        private boolean includeVariants;
        private final boolean previewMode;
        private int phase = PHASE_BROWSE;

        private List<String> batchIds = new ArrayList<>();
        private int browseIndex;
        private final Set<String> knownIds = new LinkedHashSet<>();
        private int committedKnownCount;
        private int rollbackCount;
        private int variantQuizCount;
        private boolean browseAnswerHidden;
        private final Set<Integer> browseHiddenSlots = new HashSet<>();

        private List<QuizTurn> quizQueue = new ArrayList<>();
        private List<QuizTurn> quizTrail = new ArrayList<>();
        private int quizPast = -1;
        private int quizStreak;
        private boolean quizReviewOpen;
        private final Set<Integer> quizReviewGaps = new HashSet<>();

        private long guardedUntil, turningUntil;

        Session(MainActivity activity, int chapter, String mode, boolean includeVariants, boolean previewMode,
                List<String> initialIds, JSONObject resumeDraft) {
            this.a = activity;
            this.u = a.u;
            this.chapter = chapter;
            this.mode = Planner.normalizeLearnMode(mode);
            this.includeVariants = Planner.LEARN_FULL.equals(this.mode) && includeVariants;
            this.previewMode = previewMode;

            if (!previewMode && resumeDraft != null && restore(resumeDraft)) {
                // Restored existing session.
            } else {
                startBatch(initialIds);
            }

            area = new QuestionPager(u) {
                @Override boolean allowed(int direction) { return canMove(direction); }
                @Override boolean useWave(int direction) {
                    if (direction < 0) return true;
                    if (phase != PHASE_QUIZ) return true;
                    return quizPast < 0 ? quizQueue.size() > 1 : quizPast + 1 < quizTrail.size() || !quizQueue.isEmpty();
                }
                @Override void advance(int direction) { move(direction, true); }
                @Override void onSettled() {}
                @Override boolean canPullFavorite() { return activeCardId() != null; }
                @Override boolean isCurrentFavorited() { String id = activeCardId(); return id != null && a.saved(id); }
                @Override void onPullFavorite(float srcX, float srcY) { toggleFavorite(true, srcX, srcY); }
            };
            root = new Practice.Page(u, area);
            styleFavorite();
            show(0, !previewMode, false);
        }

        View view() { return root; }

        boolean isPreview() { return previewMode; }

        boolean isComplete() { return phase == PHASE_SUMMARY; }

        private void startBatch(List<String> initialIds) {
            phase = PHASE_BROWSE;
            batchIds.clear();
            knownIds.clear();
            quizQueue.clear();
            quizTrail.clear();
            committedKnownCount = 0;
            rollbackCount = 0;
            variantQuizCount = 0;
            browseIndex = 0;
            browseAnswerHidden = false;
            browseHiddenSlots.clear();
            quizPast = -1;
            quizReviewOpen = false;
            quizReviewGaps.clear();
            if (initialIds != null) {
                for (String id : new LinkedHashSet<>(initialIds)) {
                    if (a.lookup.containsKey(id)) batchIds.add(id);
                }
            }
        }

        private boolean restore(JSONObject d) {
            if (!a.courseId().equals(d.optString("course"))) return false;
            chapter = d.optInt("chapter", chapter);
            mode = draftMode(d);
            includeVariants = Planner.LEARN_FULL.equals(mode) && d.optBoolean("includeVariants", includeVariants);
            phase = d.optInt("phase", PHASE_BROWSE);
            batchIds.clear();
            JSONArray ids = d.optJSONArray("batchIds");
            if (ids != null) {
                for (int i = 0; i < ids.length(); i++) {
                    String id = ids.optString(i);
                    if (a.lookup.containsKey(id)) batchIds.add(id);
                }
            }
            if (batchIds.isEmpty()) return false;
            browseIndex = Math.max(0, Math.min(batchIds.size() - 1, d.optInt("browseIndex", 0)));
            knownIds.clear();
            JSONArray known = d.optJSONArray("knownIds");
            if (known != null) {
                for (int i = 0; i < known.length(); i++) {
                    String id = known.optString(i);
                    if (batchIds.contains(id)) knownIds.add(id);
                }
            }
            committedKnownCount = d.optInt("committedKnownCount", knownIds.size());
            rollbackCount = d.optInt("rollbackCount", 0);
            variantQuizCount = d.optInt("variantQuizCount", 0);
            quizQueue.clear();
            quizTrail.clear();
            JSONArray q = d.optJSONArray("quizQueue");
            if (q != null) {
                for (int i = 0; i < q.length(); i++) {
                    JSONObject x = q.optJSONObject(i);
                    if (x != null && a.lookup.containsKey(x.optString("id"))) quizQueue.add(new QuizTurn(x));
                }
            }
            JSONArray tr = d.optJSONArray("quizTrail");
            if (tr != null) {
                for (int i = 0; i < tr.length(); i++) {
                    JSONObject x = tr.optJSONObject(i);
                    if (x != null && a.lookup.containsKey(x.optString("id"))) quizTrail.add(new QuizTurn(x));
                }
            }
            if (phase == PHASE_QUIZ && quizQueue.isEmpty()) phase = PHASE_BROWSE;
            return true;
        }

        JSONObject draft() {
            if (previewMode || phase == PHASE_SUMMARY || batchIds.isEmpty()) return null;
            try {
                JSONArray q = new JSONArray(), tr = new JSONArray();
                for (QuizTurn t : quizQueue) q.put(t.json());
                for (QuizTurn t : quizTrail) tr.put(t.json());
                return new JSONObject()
                        .put("course", a.courseId())
                        .put("chapter", chapter)
                        .put("mode", mode)
                        .put("keyOnly", Planner.LEARN_KEY.equals(mode))
                        .put("includeVariants", includeVariants)
                        .put("phase", phase)
                        .put("batchIds", new JSONArray(batchIds))
                        .put("browseIndex", browseIndex)
                        .put("knownIds", new JSONArray(knownIds))
                        .put("committedKnownCount", committedKnownCount)
                        .put("rollbackCount", rollbackCount)
                        .put("variantQuizCount", variantQuizCount)
                        .put("quizQueue", q)
                        .put("quizTrail", tr)
                        .put("complete", false);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        private String activeCardId() {
            if (phase == PHASE_BROWSE) {
                return batchIds.isEmpty() ? null : batchIds.get(browseIndex);
            }
            if (phase == PHASE_QUIZ) {
                QuizTurn t = currentQuizTurn();
                return t == null ? null : t.id;
            }
            return null;
        }

        private QuizTurn currentQuizTurn() {
            if (quizPast >= 0 && quizPast < quizTrail.size()) return quizTrail.get(quizPast);
            return quizQueue.isEmpty() ? null : quizQueue.get(0);
        }

        private boolean canMove(int direction) {
            if (phase == PHASE_BROWSE) {
                return direction < 0 ? browseIndex > 0 : browseIndex + 1 < batchIds.size();
            }
            if (phase == PHASE_QUIZ) {
                if (direction < 0) return quizPast >= 0 ? quizPast > 0 : !quizTrail.isEmpty();
                return quizPast >= 0 || quizQueue.size() > 1 || (!quizQueue.isEmpty() && quizQueue.get(0).grade >= 0);
            }
            return false;
        }

        boolean back() {
            if (phase == PHASE_QUIZ && quizPast >= 0) {
                quizPast = -1;
                show(1, true, false);
                return true;
            }
            return false;
        }

        private void move(int direction) { move(direction, false); }

        private void move(int direction, boolean fromSwipe) {
            if (phase == PHASE_BROWSE) {
                int target = browseIndex + direction;
                if (target < 0 || target >= batchIds.size()) return;
                browseIndex = target;
                browseAnswerHidden = false;
                browseHiddenSlots.clear();
                show(direction, !previewMode, fromSwipe);
                return;
            }
            if (phase == PHASE_QUIZ) {
                if (direction < 0) {
                    if (quizPast >= 0) {
                        if (quizPast == 0) return;
                        quizPast--;
                    } else {
                        if (quizTrail.isEmpty()) return;
                        quizPast = quizTrail.size() - 1;
                    }
                    quizReviewOpen = false;
                    quizReviewGaps.clear();
                    show(-1, true, fromSwipe);
                } else {
                    if (quizPast >= 0) {
                        if (quizPast + 1 < quizTrail.size()) {
                            quizPast++;
                            quizReviewOpen = false;
                            quizReviewGaps.clear();
                        } else {
                            quizPast = -1;
                        }
                        show(1, true, fromSwipe);
                        return;
                    }
                    if (quizQueue.isEmpty()) return;
                    QuizTurn done = quizQueue.remove(0);
                    if (done.grade >= 0) {
                        quizTrail.add(done);
                    } else {
                        quizQueue.add(done);
                        if (!fromSwipe) a.toast("已跳过，稍后再练");
                    }
                    if (quizQueue.isEmpty()) {
                        completeBatch();
                    } else {
                        show(1, true, fromSwipe);
                    }
                }
            }
        }

        private void finishBrowse() {
            if (previewMode) {
                a.endLearning(false);
                return;
            }
            List<String> toQuiz = new ArrayList<>();
            for (String id : batchIds) {
                if (knownIds.contains(id)) {
                    a.commitKnownCard(id);
                } else {
                    toQuiz.add(id);
                }
            }
            committedKnownCount = knownIds.size();
            if (toQuiz.isEmpty()) {
                completeBatch();
                return;
            }
            // Lightly shuffle quiz order so learners recall by cue instead of slide position.
            if (toQuiz.size() >= 2) {
                List<String> original = new ArrayList<>(toQuiz);
                Random rnd = new Random();
                for (int i = toQuiz.size() - 1; i > 0; i--) {
                    int j = rnd.nextInt(i + 1);
                    String tmp = toQuiz.get(i);
                    toQuiz.set(i, toQuiz.get(j));
                    toQuiz.set(j, tmp);
                }
                if (toQuiz.equals(original)) {
                    String first = toQuiz.remove(0);
                    toQuiz.add(first);
                }
            }
            quizQueue.clear();
            quizTrail.clear();
            quizPast = -1;
            for (String id : toQuiz) quizQueue.add(new QuizTurn(id, 0, false, false, false));
            List<String> excludedForExtras = new ArrayList<>(batchIds);
            variantQuizCount = 0;
            if (!includeVariants) {
                String activeGoal = Planner.stage(a.bank, a.profile(), a.today()).optString("goal");
                int probeLimit = Planner.modeLearnVariantProbeLimit(activeGoal);
                List<String> variants = Planner.batchConceptVariants(a.bank, a.records(), chapter, batchIds, probeLimit);
                variantQuizCount = variants.size();
                for (int vi = 0; vi < variants.size(); vi++) {
                    String vid = variants.get(vi);
                    int vPos = vi == 0 ? Math.min(quizQueue.size(), 1)
                            : Math.max(1, Math.min(quizQueue.size() - 1, quizQueue.size() - vi));
                    quizQueue.add(vPos, new QuizTurn(vid, 0, false, false, true));
                    excludedForExtras.add(vid);
                }
            }
            List<String> rollbacks = Planner.chapterRollbackCards(a.bank, a.state, chapter, excludedForExtras, 2, System.currentTimeMillis());
            rollbackCount = rollbacks.size();
            if (!rollbacks.isEmpty()) {
                int insertPos = Math.min(quizQueue.size(), 1);
                quizQueue.add(insertPos, new QuizTurn(rollbacks.get(0), 0, false, true, false));
                if (rollbacks.size() > 1) {
                    int pos2 = Math.max(insertPos + 1, quizQueue.size() - 1);
                    quizQueue.add(pos2, new QuizTurn(rollbacks.get(1), 0, false, true, false));
                }
            }
            phase = PHASE_QUIZ;
            a.save();
            show(1, true, false);
        }

        private void completeBatch() {
            phase = PHASE_SUMMARY;
            a.onLearnBatchComplete(chapter, batchIds.size());
            show(1, false, false);
        }

        private void gradeQuiz(QuizTurn t, int rating, int choice) {
            gradeQuiz(t, rating, choice, Float.NaN, Float.NaN);
        }

        private void gradeQuiz(QuizTurn t, int rating, int choice, float tapSrcX, float tapSrcY) {
            if (quizPast >= 0 || t != currentQuizTurn() || t.grade >= 0 || SystemClock.uptimeMillis() < guardedUntil) return;
            t.grade = rating;
            t.pick = choice;
            if (rating == 0) {
                // Do not write records until the learner passes this card in the mini-quiz.
                t.hadMiss = true;
                a.recordLearnQuizMiss(t.id);
                quizQueue.add(new QuizTurn(t.id, t.repeats + 1, true, t.rollback, t.variantProbe));
            } else if (t.rollback) {
                a.commitRollbackCard(t.id, rating, t.usedHint, t.hadMiss);
            } else {
                a.commitLearnedCard(t.id, rating, t.usedHint, t.hadMiss);
            }
            if (choice >= 0) {
                int oldCardHeight = face.card != null ? face.card.getHeight() : 0;
                t.open = true;
                show(0, true, false);
                Practice.morphCardHeight(face.card, oldCardHeight);
                Practice.cascadeIn(u, face.detailSection, 10, 260, 32, 20);
                Practice.arrive(u, face.footer, 0, 8, 240);
                if (rating == 2) {
                    if (a.feedback.activeStyle() != AnswerFeedback.Style.OFF) {
                        FrameLight.illuminate(face.scroll.getChildAt(0), u, true, EdgeBeam.GREEN);
                        Practice.animateCorrectOption(u, face.correctRow, face.correctMark);
                    }
                    Practice.arrive(u, face.verdictLabel, 0, 5, 180);
                } else {
                    FrameLight.illuminate(face.scroll.getChildAt(0), u, true, EdgeBeam.RED);
                    Practice.arrive(u, face.verdictLabel, 0, 5, 180);
                    Practice.animateWrongOption(u, face.pickedRow);
                }
            } else {
                move(1);
            }
            // Play celebration strictly after show()/move() so show()'s feedback.stop() never cancels it.
            if (rating == 2) {
                quizStreak++;
                root.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30
                        ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
                if (face != null && face.card != null) Practice.pulseCardConfirm(face.card);
                if (choice < 0 && !Float.isNaN(tapSrcX) && !Float.isNaN(tapSrcY)) {
                    a.feedback.playAt(tapSrcX, tapSrcY, quizStreak);
                    a.pulseGlassLightAt(EdgeBeam.GREEN, tapSrcX, tapSrcY, quizStreak);
                } else {
                    View anchor = choice >= 0 && face != null && face.correctMark != null
                            ? face.correctMark : (face != null ? face.card : null);
                    a.feedback.play(choice >= 0 && face != null ? face.correctMark : null, quizStreak);
                    a.pulseGlassLight(EdgeBeam.GREEN, anchor, quizStreak);
                }
                if (a.feedback.activeStyle() == AnswerFeedback.Style.GLOW) a.pulseDockEmerald();
            } else {
                quizStreak = 0;
                if (rating == 1) {
                    root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    if (!Float.isNaN(tapSrcX) && !Float.isNaN(tapSrcY)) {
                        a.pulseGlassLightAt(EdgeBeam.GOLD, tapSrcX, tapSrcY, 1);
                    } else if (face != null && face.card != null) {
                        a.pulseGlassLight(EdgeBeam.GOLD, face.card, 1);
                    }
                } else if (rating == 0) {
                    root.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30
                            ? HapticFeedbackConstants.REJECT : HapticFeedbackConstants.VIRTUAL_KEY);
                    if (!Float.isNaN(tapSrcX) && !Float.isNaN(tapSrcY)) {
                        a.pulseGlassLightAt(EdgeBeam.RED, tapSrcX, tapSrcY, 1);
                    } else {
                        View anchor = choice >= 0 && face != null && face.pickedRow != null
                                ? face.pickedRow : (face != null ? face.card : null);
                        a.pulseGlassLight(EdgeBeam.RED, anchor, 1);
                    }
                    if (a.feedback.activeStyle() == AnswerFeedback.Style.GLOW) a.pulseDockCrimson();
                }
            }
        }

        private void openQuizReviewRegradeSheet(QuizTurn t) {
            if (quizPast < 0 || currentQuizTurn() != t) return;
            new GlassSheet(a)
                    .setTitle("重新评估掌握度")
                    .setSingleChoiceItems(RATINGS, t.grade >= 0 ? t.grade : -1, (d, which) -> regradeQuizInReview(t, which))
                    .setNegativeButton("取消", null)
                    .show();
        }

        private void regradeQuizInReview(QuizTurn t, int newRating) {
            if (quizPast < 0 || currentQuizTurn() != t || newRating < 0 || newRating > 2 || newRating == t.grade) return;
            t.grade = newRating;
            String toastMsg;
            if (newRating == 0) {
                t.hesitant = false;
                t.hadMiss = true;
                a.recordLearnQuizMiss(t.id);
                boolean queued = false;
                for (QuizTurn qItem : quizQueue) {
                    if (t.id.equals(qItem.id) && qItem.grade < 0) { queued = true; break; }
                }
                if (!queued) {
                    quizQueue.add(new QuizTurn(t.id, t.repeats + 1, true, t.rollback, t.variantProbe));
                    toastMsg = "已重评为「没记住」，已加入本批重测";
                } else {
                    toastMsg = "已重评为「没记住」";
                }
            } else if (newRating == 1) {
                t.hesitant = true;
                if (t.rollback) a.commitRollbackCard(t.id, 1, t.usedHint, t.hadMiss);
                else a.regradeLearnedCard(t.id, 1, t.usedHint, t.hadMiss);
                boolean queued = false;
                for (QuizTurn qItem : quizQueue) {
                    if (t.id.equals(qItem.id) && qItem.grade < 0) { queued = true; break; }
                }
                if (!queued) {
                    quizQueue.add(new QuizTurn(t.id, t.repeats + 1, t.hadMiss, t.rollback, t.variantProbe));
                    toastMsg = "已重评为「有点模糊」，已加入本批重测";
                } else {
                    toastMsg = "已重评为「有点模糊」";
                }
            } else {
                t.hesitant = false;
                for (int i = quizQueue.size() - 1; i >= 0; i--) {
                    QuizTurn pending = quizQueue.get(i);
                    if (t.id.equals(pending.id) && pending.grade < 0) quizQueue.remove(i);
                }
                if (t.rollback) a.commitRollbackCard(t.id, 2, t.usedHint, false);
                else a.regradeLearnedCard(t.id, 2, t.usedHint, false);
                toastMsg = "已重评为「记住了」";
            }
            if (!previewMode) a.saveLearnDraft(draft());
            show(0, true, false);
            if (face != null && face.card != null) {
                int beam = newRating == 2 ? EdgeBeam.GREEN : newRating == 0 ? EdgeBeam.RED : EdgeBeam.BLUE;
                FrameLight.illuminate(face.card, u, true, beam);
            }
            a.toast(toastMsg);
        }

        private void flipQuiz(QuizTurn t, boolean reveal, boolean autoComplete) {
            if (t != currentQuizTurn() || (reveal && SystemClock.uptimeMillis() < turningUntil)) return;
            TextView previous = face.promptView;
            boolean wasCloze = previous instanceof ClozeText;
            boolean wasTerm = face.termTitle != null;
            int oldCardHeight = face.card != null ? face.card.getHeight() : 0;
            Practice.GhostOverlay ghost = !reveal ? Practice.GhostOverlay.capture(face.card, face.detailSection, u.density) : null;
            int[] before = null;
            float oldSize = 0;
            if (face.termTitle != null && ValueAnimator.areAnimatorsEnabled()) {
                before = new int[2];
                face.promptView.getLocationOnScreen(before);
                before[1] += face.promptView.getHeight() / 2;
                oldSize = face.promptView.getTextSize() * face.promptView.getScaleY();
            }
            if (quizPast >= 0) {
                quizReviewOpen = reveal;
                quizReviewGaps.clear();
            } else {
                if (reveal) {
                    JSONObject q = a.lookup.get(t.id);
                    if (!autoComplete && q != null && "cloze".equals(Planner.kind(q))) {
                        int total = ClozeText.count(q.optString("q"));
                        if (total >= 3 && !t.shown.isEmpty() && t.shown.size() < total) {
                            t.usedHint = true;
                        }
                    }
                } else if (t.open) {
                    t.usedHint = true;
                }
                t.open = reveal;
                t.shown.clear();
                t.hint = false;
            }
            // A second tap on "查看答案" must not grade a just-revealed card.
            guardedUntil = SystemClock.uptimeMillis() + 260;
            show(0, quizPast < 0, false);
            if (reveal || !wasCloze) FrameLight.illuminate(face.scroll.getChildAt(0), u, reveal);
            if (before != null && face.termTitle != null) {
                Practice.moveTerm(u, face.scroll, face.promptView, face.termTitle, before[1], oldSize);
            }
            if (!wasTerm) Practice.morphCardHeight(face.card, oldCardHeight);
            if (reveal) {
                if (ghost != null) ghost.discard();
                Practice.cascadeIn(u, face.detailSection, 12, 290, 36, wasTerm ? 55 : 20);
                if (face.actions.transferring && face.ratingGroup instanceof RatingBar && ValueAnimator.areAnimatorsEnabled()) {
                    for (int i = 0; i < face.footer.getChildCount(); i++) {
                        View child = face.footer.getChildAt(i);
                        if (child == face.ratingGroup) ((RatingBar) child).revealLabels();
                        else Practice.arrive(u, child, 0, 5, 200);
                    }
                } else {
                    Practice.arrive(u, face.footer, 0, 8, 260);
                }
            } else {
                if (ghost != null) ghost.playOn(face.card, wasTerm ? 8f : -6f);
                Practice.cascadeIn(u, face.detailSection, wasTerm ? -4 : 6, 240, 28, 100);
                Practice.arrive(u, face.footer, 0, 8, 260);
                if (wasCloze && face.clozeHint != null && ValueAnimator.areAnimatorsEnabled()) {
                    face.clozeHint.setAlpha(0f);
                    face.clozeHint.animate().alpha(1f).setStartDelay(110).setDuration(240).setInterpolator(GLIDE).start();
                }
            }
        }

        private void flipBrowse(boolean reveal, boolean clozeCard) {
            int oldCardHeight = face.card != null ? face.card.getHeight() : 0;
            Practice.GhostOverlay ghost = (!clozeCard && !reveal)
                    ? Practice.GhostOverlay.capture(face.card, face.detailSection, u.density) : null;
            if (clozeCard) {
                browseAnswerHidden = !reveal;
                browseHiddenSlots.clear();
            } else {
                browseAnswerHidden = !reveal;
            }
            show(0, false, false);
            Practice.morphCardHeight(face.card, oldCardHeight);
            if (reveal || !clozeCard) FrameLight.illuminate(face.scroll.getChildAt(0), u, reveal);
            if (!clozeCard) {
                if (reveal) {
                    if (ghost != null) ghost.discard();
                    Practice.cascadeIn(u, face.detailSection, 10, 260, 32, 16);
                } else {
                    if (ghost != null) ghost.playOn(face.card, -6f);
                    Practice.cascadeIn(u, face.detailSection, 6, 220, 24, 90);
                }
            }
        }

        private void styleFavorite() {
            root.star.style(u, () -> toggleFavorite(false, Float.NaN, Float.NaN));
        }

        private void toggleFavorite(boolean fromPull, float srcX, float srcY) {
            String id = activeCardId();
            if (id == null || !root.isShown()) return;
            a.toggleSaved(id);
            boolean on = a.saved(id);
            root.star.saved(on, true);
            a.syncFavoriteGlow(on, !fromPull && on, root.star);
            root.star.performHapticFeedback(on && android.os.Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.CLOCK_TICK);
            if (on) {
                if (face != null && face.card != null) Practice.pulseCardConfirm(face.card);
                if (fromPull && !Float.isNaN(srcX) && !Float.isNaN(srcY)) {
                    a.feedback.playGoldAt(srcX, srcY);
                    a.pulseGlassLightAt(EdgeBeam.GOLD, srcX, srcY);
                } else {
                    a.feedback.playGold(root.star);
                    a.pulseGlassLight(EdgeBeam.GOLD, root.star);
                }
            }
        }

        private void syncStarLight(boolean on, boolean burst) {
            if (root.star.getWidth() > 0 && root.star.isAttachedToWindow()) {
                a.syncFavoriteGlow(on, burst, root.star);
            } else {
                a.syncFavoriteGlow(on, burst, null);
                root.star.post(() -> {
                    String id = activeCardId();
                    if (id != null && a.saved(id) == on && root.isAttachedToWindow()) {
                        a.syncFavoriteGlow(on, false, root.star);
                    }
                });
            }
        }

        private void bindFavorite() {
            String id = activeCardId();
            root.slot.setVisibility(id == null ? View.GONE : View.VISIBLE);
            boolean on = id != null && a.saved(id);
            if (id != null) root.star.saved(on, false);
            syncStarLight(on, false);
        }

        void syncFavoriteGlow() {
            String id = activeCardId();
            syncStarLight(id != null && a.saved(id), false);
        }

        void refreshAppearance() {
            styleFavorite();
            show(0, false, false);
        }

        private void show(int direction, boolean persist, boolean fromSwipe) {
            a.feedback.stop();
            Face old = face;
            int y = direction == 0 && old != null ? old.scroll.getScrollY() : 0;
            GlassPress.Actions actions = old == null ? new GlassPress.Actions(root, u) : old.actions;
            actions.clear();
            face = new Face(actions, old == null || fromSwipe ? 0 : old.progress);
            if (direction != 0) turningUntil = guardedUntil = SystemClock.uptimeMillis() + 142;
            if (y > 0) {
                face.scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                         int oldL, int oldT, int oldR, int oldB) {
                        v.removeOnLayoutChangeListener(this);
                        v.scrollTo(0, y);
                    }
                });
            }
            area.display(face);
            if (direction == 0 && old != null && old.facePhase == face.facePhase
                    && old.promptView instanceof ClozeText && face.promptView instanceof ClozeText
                    && old.cardId != null && old.cardId.equals(face.cardId)) {
                ((ClozeText) face.promptView).transitionFrom((ClozeText) old.promptView);
            }
            bindFavorite();
            if (old == null && phase != PHASE_SUMMARY) FrameLight.illuminate(face.card, u, true);
            if (direction != 0) {
                if (phase == PHASE_SUMMARY) {
                    Practice.arrive(u, face.card, 0, 10, 200);
                    if (direction > 0) {
                        FrameLight.illuminate(face.card, u, true, EdgeBeam.GREEN);
                        if (face.summaryMark != null) face.summaryMark.play(a.feedback.activeStyle() == AnswerFeedback.Style.GLOW);
                    }
                } else if (!fromSwipe) {
                    int dx = actions.transferring ? 14 : 22 * direction;
                    Practice.arrive(u, face.promptView, dx, 0, 185);
                    if (!actions.transferring) {
                        Practice.arrive(u, face.optionGroup, dx, 0, 185);
                        Practice.arrive(u, face.answerView, dx, 0, 185);
                    }
                }
            }
            if (persist && !previewMode) a.saveLearnDraft(draft());
        }

        private final class Face extends QuestionPager.Panel {
            final GlassPress.Actions actions;
            final Practice.PracticeCard card;
            final int facePhase;
            String cardId;
            TextView promptView, answerView, clozeHint;
            LinearLayout optionGroup, termTitle, detailSection;
            View ratingGroup, pickedRow, correctRow, correctMark, verdictLabel;
            CompletionMark summaryMark;
            float progress;

            Face(GlassPress.Actions actions, float prevProgress) {
                super(Session.this.u);
                this.actions = actions;
                this.facePhase = phase;
                this.progress = prevProgress;
                card = new Practice.PracticeCard(u);
                scroll.addView(card, MATCH_PARENT, WRAP_CONTENT);
                QuizTurn termTurn = phase == PHASE_QUIZ && quizPast < 0 ? currentQuizTurn() : null;
                JSONObject termQ = termTurn == null ? null : a.lookup.get(termTurn.id);
                if (termQ != null && "terms".equals(Planner.kind(termQ))) {
                    scroll.setFillViewport(true);
                    u.pad(scroll, 18, 12, 18, 30);
                    u.pad(footer, 18, 0, 18, 14);
                    u.pad(card, 19, 8, 19, 34);
                    buildQuizTerm(card, termTurn, termQ);
                } else {
                    buildHeader();
                    if (phase == PHASE_BROWSE) buildBrowse(card);
                    else if (phase == PHASE_QUIZ) buildQuiz(card);
                    else buildSummary(card);
                }
                if (footer.getChildCount() > 0) {
                    footer.setPadding(footer.getPaddingLeft(), u.dp(7), footer.getPaddingRight(), footer.getPaddingBottom());
                }
            }

            private void buildHeader() {
                LinearLayout top = u.row();
                top.setGravity(Gravity.CENTER_VERTICAL);
                FrameLayout exit = Practice.backCircle(u, phase == PHASE_QUIZ && quizPast >= 0 ? "回到当前" : "返回", () -> {
                    if (!back()) a.endLearning(phase == PHASE_SUMMARY);
                });
                top.addView(exit, u.dp(36), u.dp(36));

                String chTag = Planner.chapterTag(a.bank, chapter);
                String heading = previewMode ? chTag + " · 考前速览"
                        : phase == PHASE_BROWSE ? chTag + " · 学习新知"
                        : phase == PHASE_QUIZ ? (quizPast >= 0 ? "小测回看" : chTag + " · 本批小测")
                        : chTag + " · 学习完成";
                TextView name = u.text(heading, 17, u.ink, true);
                name.setGravity(Gravity.CENTER);
                name.setSingleLine();
                name.setEllipsize(TextUtils.TruncateAt.END);
                top.addView(name, weight());
                top.addView(u.space(36));
                header.addView(top, MATCH_PARENT, WRAP_CONTENT);

                if (phase == PHASE_SUMMARY) return;
                addProgressRow(header);
            }

            private void addProgressRow(LinearLayout container) {
                int n, total;
                if (phase == PHASE_BROWSE) {
                    n = browseIndex + 1;
                    total = Math.max(1, batchIds.size());
                } else {
                    n = quizPast >= 0 ? quizPast + 1 : quizFinishedCount() + 1;
                    total = quizPast >= 0 ? Math.max(1, quizTrail.size()) : Math.max(1, n - 1 + quizQueue.size());
                }
                LinearLayout line = u.row();
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.addView(Practice.navIcon(u, "left", "上张", canMove(-1) ? () -> move(-1) : null));
                float prior = progress;
                progress = (float) n / total;
                Motion.ProgressTrack track = new Motion.ProgressTrack(u, prior, progress, phase == PHASE_BROWSE && !previewMode);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, u.dp(6), 1f);
                p.setMargins(u.dp(10), 0, u.dp(12), 0);
                line.addView(track, p);
                TextView num = u.text(n + " / " + total, 13.5f, u.muted, true);
                num.setFontFeatureSettings("tnum");
                u.pad(num, 0, 0, 10, 0);
                line.addView(num);
                QuizTurn cur = phase == PHASE_QUIZ ? currentQuizTurn() : null;
                boolean hideSkip = phase == PHASE_QUIZ && quizPast < 0 && cur != null && cur.grade >= 0;
                if (!hideSkip) {
                    line.addView(Practice.navIcon(u, "right", phase == PHASE_QUIZ && quizPast < 0 ? "跳过" : "下张",
                            canMove(1) ? () -> move(1) : null));
                }
                container.addView(line, MATCH_PARENT, WRAP_CONTENT);
            }

            private int quizFinishedCount() {
                int c = 0;
                for (QuizTurn t : quizTrail) if (t.grade >= 0) c++;
                return c;
            }

            private void buildBrowse(LinearLayout card) {
                if (batchIds.isEmpty()) {
                    paragraph(card, "本章暂无可浏览题目", 16, u.muted, false, 12);
                    return;
                }
                String id = batchIds.get(browseIndex);
                cardId = id;
                JSONObject q = a.lookup.get(id);
                if (q == null) return;
                String type = Planner.kind(q);
                boolean cloze = "cloze".equals(type), math = "math".equals(type), term = "terms".equals(type);
                boolean quiz = q.optJSONArray("options") != null;
                boolean isKnown = knownIds.contains(id);

                String metaTag = join(Planner.label(type), previewMode ? "速览" : "先看建立印象", q.optBoolean("key") ? "重点" : "");
                if (!previewMode && browseIndex == 0 && batchIds.size() > 1) {
                    addBatchConceptMap(card);
                }
                paragraph(card, metaTag, 14, previewMode ? u.blue : u.green, true, 0);
                JSONArray topics = a.bank.optJSONArray("topics");
                String topic = topics != null ? topics.optString(Math.max(0, q.optInt("ch", 1) - 1)) : "";
                String origin = join(topic, q.optString("concept"), q.optString("sourceType"), q.optString("ref"));
                if (!origin.isEmpty()) paragraph(card, origin, 13, u.muted, false, 5);

                String stem = q.optString("stem");
                if (!stem.isEmpty()) {
                    TextView stemTv = paragraph(card, stem, 16, u.ink, false, 16);
                    TermSheet.annotateText(a, stemTv, q, !browseAnswerHidden, null);
                    card.addView(u.gap(12));
                    u.rule(card, 0);
                }
                addPhotos(card, q, true);

                String prompt = q.optString("q");
                if (cloze) {
                    card.addView(u.gap(10));
                    int slotCount = ClozeText.count(prompt);
                    Set<Integer> visibleSlots = new HashSet<>();
                    if (!browseAnswerHidden) {
                        for (int i = 1; i <= slotCount; i++) {
                            if (!browseHiddenSlots.contains(i)) visibleSlots.add(i);
                        }
                    }
                    ClozeText ct = new ClozeText(u, prompt, false, visibleSlots, slot -> {
                        if (face != this || SystemClock.uptimeMillis() < turningUntil) return;
                        int oldCardHeight = card.getHeight();
                        if (browseAnswerHidden) {
                            browseAnswerHidden = false;
                            for (int i = 1; i <= slotCount; i++) if (i != slot) browseHiddenSlots.add(i);
                            browseHiddenSlots.remove(slot);
                        } else if (!browseHiddenSlots.remove(slot)) {
                            browseHiddenSlots.add(slot);
                        }
                        show(0, false, false);
                        Practice.morphCardHeight(face.card, oldCardHeight);
                    });
                    promptView = ct;
                    card.addView(ct, MATCH_PARENT, WRAP_CONTENT);
                    TextView toggle = link(browseAnswerHidden || !browseHiddenSlots.isEmpty() ? "展开全部答案" : "遮住全部自测", () ->
                            flipBrowse(browseAnswerHidden || !browseHiddenSlots.isEmpty(), true));
                    toggle.setTextSize(13);
                    card.addView(toggle, WRAP_CONTENT, WRAP_CONTENT);
                    clozeHint = paragraph(card, "轻点蓝色词可临时遮住自测一眼", 12, u.muted, false, 2);
                } else {
                    promptView = paragraph(card, prompt, term && prompt.length() < 22 ? 25 : prompt.length() < 75 ? 20 : 18, u.ink, true, 16);
                    if (!term || !browseAnswerHidden) TermSheet.annotateText(a, promptView, q, !browseAnswerHidden, null);
                }

                if (quiz) {
                    addChoices(card, q, null, true, true, null);
                }

                detailSection = u.col();
                card.addView(detailSection, MATCH_PARENT, WRAP_CONTENT);
                if (!cloze && !quiz) {
                    String answer = q.optString("a").trim();
                    if (!answer.isEmpty()) {
                        LinearLayout row = u.row();
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        detailSection.addView(u.gap(18));
                        TextView label = u.text(math ? "解题步骤" : "参考答案", 14, u.blue, true);
                        u.weight(row, label);
                        TextView toggle = link(browseAnswerHidden ? "显示答案" : "遮住试背", () ->
                                flipBrowse(browseAnswerHidden, false));
                        toggle.setTextSize(13);
                        row.addView(toggle, WRAP_CONTENT, WRAP_CONTENT);
                        detailSection.addView(row, MATCH_PARENT, WRAP_CONTENT);
                        if (!browseAnswerHidden) {
                            answerView = paragraph(detailSection, answer, math ? 17 : 18, u.ink, false, 6);
                            TermSheet.annotateText(a, answerView, q, true, null);
                        } else {
                            paragraph(detailSection, "已遮住答案，试着复述后点击「显示答案」核对", 14, u.muted, false, 6);
                        }
                    }
                } else if (quiz) {
                    String why = q.optString("why").trim();
                    if (!why.isEmpty()) {
                        paragraph(detailSection, "解析", 14, u.blue, true, 18);
                        answerView = paragraph(detailSection, why, 16, u.ink, false, 6);
                        TermSheet.annotateText(a, answerView, q, true, null);
                    }
                }

                String tip = q.optString("tip").trim();
                if (!tip.isEmpty() && !stem.replaceAll("\\s+", "").contains(tip.replaceAll("\\s+", ""))) {
                    TextView tipTv = paragraph(detailSection, tip, 15, u.muted, false, 14);
                    TermSheet.annotateText(a, tipTv, q, true, null);
                }
                if (!q.optString("note").isEmpty()) {
                    paragraph(detailSection, q.optString("noteTitle", "核对说明"), 15, u.amber, true, 16);
                    paragraph(detailSection, q.optString("note"), 14, u.muted, false, 5);
                }
                addAnswerToolsAndNote(detailSection, q, false, false, false);
                addSiblingCompare(detailSection, q, false, false);

                boolean isLast = browseIndex == batchIds.size() - 1;
                if (previewMode) {
                    TextView btn = u.clearButton(isLast ? "完成速览" : "下一张", () -> {
                        if (isLast) a.endLearning(false);
                        else move(1);
                    });
                    btn.setMinHeight(u.dp(50));
                    actions.add(btn, btn, true);
                    footer.addView(btn, MATCH_PARENT, WRAP_CONTENT);
                    return;
                }

                if (isKnown) {
                    TextView notice = u.text("已标为「本来就会」· 将跳过本批小测（可撤销）", 12, u.green, true);
                    notice.setGravity(Gravity.CENTER);
                    u.pad(notice, 0, 0, 0, 6);
                    footer.addView(notice, MATCH_PARENT, WRAP_CONTENT);
                }
                LinearLayout bar = u.row();
                bar.setClipChildren(false);
                TextView knownBtn = u.button(isKnown ? "撤销已会" : "本来就会", false, () -> {
                    root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    if (isKnown) {
                        knownIds.remove(id);
                        show(0, true, false);
                    } else {
                        knownIds.add(id);
                        if (isLast) show(0, true, false);
                        else move(1);
                    }
                });
                knownBtn.setMinHeight(u.dp(50));
                if (isKnown) knownBtn.setTextColor(u.green);
                LinearLayout.LayoutParams lpLeft = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
                lpLeft.rightMargin = u.dp(10);
                bar.addView(knownBtn, lpLeft);

                int quizCount = batchIds.size() - knownIds.size();
                String rightLabel = !isLast ? "下一张"
                        : quizCount > 0 ? "开始本批小测 · " + quizCount + " 题"
                        : "完成本批（跳过小测）";
                TextView nextBtn = u.clearButton(rightLabel, () -> {
                    if (isLast) finishBrowse();
                    else move(1);
                });
                nextBtn.setMinHeight(u.dp(50));
                nextBtn.setTextSize(isLast ? 15 : 16);
                actions.add(knownBtn, nextBtn, true);
                actions.add(nextBtn, nextBtn, true);
                bar.addView(nextBtn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, isLast ? 1.45f : 1.1f));
                footer.addView(bar, MATCH_PARENT, WRAP_CONTENT);
            }

            private void buildQuizTerm(LinearLayout card, QuizTurn t, JSONObject q) {
                cardId = t.id;
                LinearLayout bar = u.row();
                bar.setGravity(Gravity.CENTER_VERTICAL);
                FrameLayout exit = Practice.backCircle(u, "返回学习", () -> { if (!back()) a.endLearning(false); });
                bar.addView(exit, u.dp(36), u.dp(36));
                String stageTag = t.rollback
                        ? (t.repeats > 0 ? "上批回马枪 · 重测" : "上批回马枪")
                        : t.variantProbe
                        ? (t.repeats > 0 ? "派生变式 · 重测" : "派生变式")
                        : (t.repeats > 0 ? "重测巩固" : Planner.chapterTag(a.bank, chapter) + "小测");
                TextView topLabel = u.text("名词解释 · " + stageTag, 14, (t.repeats > 0 || t.rollback) ? u.amber : u.ink, true);
                topLabel.setSingleLine();
                topLabel.setEllipsize(TextUtils.TruncateAt.END);
                topLabel.setGravity(Gravity.END);
                u.pad(topLabel, 8, 0, 0, 0);
                bar.addView(topLabel, weight());
                header.addView(bar, MATCH_PARENT, u.dp(46));

                addProgressRow(card);
                card.addView(u.gap(6));
                u.rule(card, 0);
                JSONArray topics = a.bank.optJSONArray("topics");
                int ch = q.optInt("ch", 1);
                String chapterText = Planner.chapterLabel(ch, topics == null ? "" : topics.optString(Math.max(0, ch - 1)), "  ·  ");
                if (q.optBoolean("key")) chapterText += "  ★ 重点";
                TextView chapterLabel = u.text(chapterText, 13, u.muted, false);
                chapterLabel.setMaxLines(2);
                chapterLabel.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout tags = u.row();
                tags.addView(chapterLabel, weight());
                tags.setMinimumHeight(u.dp(42));
                card.addView(tags, MATCH_PARENT, WRAP_CONTENT);

                boolean reencode = t.grade == 0 || t.hadMiss || t.repeats > 0;
                LinearLayout body = u.col();
                body.setGravity(Gravity.CENTER);
                body.setClipChildren(false);
                u.pad(body, 0, 18, 0, 18);
                card.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
                card.addView(body, MATCH_PARENT, WRAP_CONTENT);
                card.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));

                termTitle = u.col();
                termTitle.setClipChildren(false);
                termTitle.setGravity(Gravity.CENTER_HORIZONTAL);
                body.addView(termTitle, MATCH_PARENT, WRAP_CONTENT);
                String origin = join(q.optString("sourceType"), q.optString("ref"));
                if (!origin.isEmpty()) paragraph(termTitle, origin, 13, u.muted, false, 0).setGravity(Gravity.CENTER);
                if (!t.open && t.repeats > 0) {
                    TextView tipBar = u.text("上次没记住 · 先回想关键区分点再作答", 12, u.amber, true);
                    tipBar.setBackground(u.well(12, u.amber));
                    u.pad(tipBar, 11, 6, 11, 6);
                    LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
                    tp.topMargin = u.dp(8);
                    tp.gravity = Gravity.CENTER_HORIZONTAL;
                    termTitle.addView(tipBar, tp);
                }
                String stem = q.optString("stem");
                if (!stem.isEmpty()) paragraph(termTitle, stem, 15, u.muted, false, 8).setGravity(Gravity.CENTER);
                addPhotos(termTitle, q, true);
                promptView = paragraph(termTitle, q.optString("q"), t.open ? 21 : 26, u.ink, true, 16);
                promptView.setGravity(Gravity.CENTER);

                detailSection = u.col();
                detailSection.setGravity(Gravity.CENTER_HORIZONTAL);
                body.addView(detailSection, MATCH_PARENT, WRAP_CONTENT);

                if (!t.open) {
                    String manualHint = q.optString("hint").trim();
                    String answerText = q.optString("a").trim();
                    String cue = !manualHint.isEmpty() ? manualHint
                            : (answerText.length() >= 28 ? Practice.autoScaffold(answerText) : "");
                    if (!cue.isEmpty()) {
                        detailSection.addView(Practice.hintPill(u, t.hint, () -> {
                            t.hint = !t.hint;
                            if (t.hint) t.usedHint = true;
                            show(0, true, false);
                            Practice.cascadeIn(u, face.detailSection, 6, 220, 24, 0);
                        }));
                        if (t.hint) {
                            TextView cueView = u.text(cue, 15, u.muted, false);
                            cueView.setLineSpacing(u.dp(4), 1f);
                            cueView.setGravity(Gravity.CENTER_HORIZONTAL);
                            cueView.setBackground(u.well(14));
                            u.pad(cueView, 14, 10, 14, 10);
                            detailSection.addView(u.gap(8));
                            detailSection.addView(cueView, MATCH_PARENT, WRAP_CONTENT);
                        }
                    }
                    TextView reveal = u.clearButton("查看答案", () -> flipQuiz(t, true, false));
                    reveal.setMinHeight(u.dp(52));
                    reveal.setTextSize(17);
                    actions.add(reveal, reveal, false);
                    footer.addView(reveal, MATCH_PARENT, WRAP_CONTENT);
                    return;
                }

                answerView = paragraph(detailSection, q.optString("a"), 17, u.ink, false, 20);
                answerView.setLineSpacing(0, 1.64f);
                TermSheet.annotateText(a, answerView, q, true, null);
                String tip = q.optString("tip");
                if (!tip.isEmpty() && !stem.replaceAll("\\s+", "").contains(tip.replaceAll("\\s+", ""))) {
                    TextView tipTv = paragraph(detailSection, tip, 15, u.muted, false, 12);
                    TermSheet.annotateText(a, tipTv, q, true, null);
                }
                if (!q.optString("note").isEmpty()) {
                    paragraph(detailSection, q.optString("noteTitle", "核对说明"), 15, u.amber, true, 18);
                    paragraph(detailSection, q.optString("note"), 15, u.muted, false, 5);
                }
                boolean highlightRec = t.grade == 0 || t.grade == 1 || reencode;
                addAnswerToolsAndNote(detailSection, q, false, highlightRec, reencode);
                addSiblingCompare(detailSection, q, highlightRec, reencode);
                View cover = Practice.coverButton(u, "遮住答案", () -> flipQuiz(t, false, false));
                footer.addView(cover, Practice.coverParams(u, 8));
                if (t.usedHint) {
                    TextView notice = u.text("已参考提示 · 记住了也会提前复测", 12, u.muted, false);
                    notice.setGravity(Gravity.CENTER);
                    u.pad(notice, 0, 0, 0, 6);
                    footer.addView(notice, MATCH_PARENT, WRAP_CONTENT);
                }
                int accent = u.mix(u.muted, u.ink, u.dark ? .36f : .26f);
                View[] faces = new View[RATINGS.length];
                for (int i = 0; i < faces.length; i++) faces[i] = emotion(i, accent);
                final RatingBar[] rRef = new RatingBar[1];
                rRef[0] = new RatingBar(u, actions, RATINGS, faces, rating -> {
                    if (t.open) gradeQuiz(t, rating, -1,
                            rRef[0] == null ? Float.NaN : rRef[0].lastTapX(),
                            rRef[0] == null ? Float.NaN : rRef[0].lastTapY());
                });
                ratingGroup = rRef[0];
                footer.addView(rRef[0], MATCH_PARENT, WRAP_CONTENT);
            }

            private void buildQuiz(LinearLayout card) {
                QuizTurn t = currentQuizTurn();
                if (t == null) {
                    completeBatch();
                    return;
                }
                cardId = t.id;
                JSONObject q = a.lookup.get(t.id);
                if (q == null) return;
                String type = Planner.kind(q);
                boolean cloze = "cloze".equals(type), term = "terms".equals(type), math = "math".equals(type);
                boolean quiz = q.optJSONArray("options") != null, review = quizPast >= 0;
                boolean open = review ? quizReviewOpen : t.open;

                boolean reencode = !review && (t.grade == 0 || t.hadMiss || t.repeats > 0);
                String stageTag = t.rollback
                        ? (t.repeats > 0 ? "上批回马枪 · 重测" : "上批回马枪 · 跨批巩固")
                        : t.variantProbe
                        ? (t.repeats > 0 ? "派生变式 · 重测" : "同考点派生变式 · 换壳小测")
                        : (t.repeats > 0 ? "重测巩固" : "本批小测");
                String label = join(Planner.label(type), stageTag, q.optBoolean("key") ? "重点" : "");
                paragraph(card, label, 14, (t.repeats > 0 || t.rollback) ? u.amber : u.blue, true, 0);
                JSONArray topics = a.bank.optJSONArray("topics");
                String topic = topics != null ? topics.optString(Math.max(0, q.optInt("ch", 1) - 1)) : "";
                String origin = join(topic, q.optString("sourceType"), term ? q.optString("ref") : "");
                if (!origin.isEmpty()) paragraph(card, origin, 13, u.muted, false, 5);
                if (!open && !review && t.repeats > 0) {
                    TextView tipBar = u.text("上次没记住 · 先回想关键区分点再作答", 12, u.amber, true);
                    tipBar.setBackground(u.well(12, u.amber));
                    u.pad(tipBar, 11, 6, 11, 6);
                    card.addView(u.gap(10));
                    card.addView(tipBar, MATCH_PARENT, WRAP_CONTENT);
                }

                Runnable reviewLongPress = review ? () -> openQuizReviewRegradeSheet(t) : null;
                if (review) {
                    card.setLongClickable(true);
                    card.setOnLongClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        openQuizReviewRegradeSheet(t);
                        return true;
                    });
                }
                String stem = q.optString("stem");
                if (!stem.isEmpty()) {
                    TextView stemTv = paragraph(card, stem, 16, u.ink, false, 16);
                    TermSheet.annotateText(a, stemTv, q, open, reviewLongPress);
                    card.addView(u.gap(12));
                    u.rule(card, 0);
                }
                addPhotos(card, q, true);

                String prompt = q.optString("q");
                if (cloze) {
                    Set<Integer> shown = review ? quizReviewGaps : t.shown;
                    card.addView(u.gap(10));
                    ClozeText ct = new ClozeText(u, prompt, open, shown, slot -> {
                        if (face != this || currentQuizTurn() != t || SystemClock.uptimeMillis() < turningUntil) return;
                        int count = ClozeText.count(prompt);
                        if (open) {
                            if (review) quizReviewOpen = false;
                            else t.open = false;
                            for (int i = 1; i <= count; i++) shown.add(i);
                        }
                        if (shown.remove(slot)) {
                            if (!review) t.usedHint = true;
                        } else {
                            if (shown.size() == count - 1) {
                                flipQuiz(t, true, true);
                                return;
                            }
                            shown.add(slot);
                        }
                        int oldCardHeight = card.getHeight();
                        Practice.GhostOverlay ghost = open ? Practice.GhostOverlay.capture(card, detailSection, u.density) : null;
                        show(0, !review, false);
                        if (ghost != null) ghost.playOn(face.card, -6f);
                        Practice.morphCardHeight(face.card, oldCardHeight);
                    });
                    promptView = ct;
                    card.addView(ct, MATCH_PARENT, WRAP_CONTENT);
                    if (!open && !review) clozeHint = paragraph(card, "点数字揭晓，再点答案遮住", 13, u.muted, false, 7);
                } else {
                    promptView = paragraph(card, prompt, term && prompt.length() < 22 ? 25 : prompt.length() < 75 ? 20 : 18, u.ink, true, 16);
                    if (!term || open) TermSheet.annotateText(a, promptView, q, open, reviewLongPress);
                }

                if (quiz) {
                    addChoices(card, q, t, open, review, orig -> gradeQuiz(t, orig == q.optInt("answer") ? 2 : 0, orig));
                }

                detailSection = u.col();
                card.addView(detailSection, MATCH_PARENT, WRAP_CONTENT);
                if (open) {
                    String answer = quiz ? q.optString("why") : cloze ? "" : q.optString("a");
                    if (!answer.isEmpty()) {
                        paragraph(detailSection, math ? "解题步骤" : quiz ? "解析" : "参考答案", 14, u.blue, true, 20);
                        answerView = paragraph(detailSection, answer, math || quiz ? 17 : 18, u.ink, false, 6);
                        TermSheet.annotateText(a, answerView, q, true, reviewLongPress);
                    }
                    String tip = q.optString("tip");
                    if (!tip.isEmpty() && !stem.replaceAll("\\s+", "").contains(tip.replaceAll("\\s+", ""))) {
                        TextView tipTv = paragraph(detailSection, tip, 15, u.muted, false, 14);
                        TermSheet.annotateText(a, tipTv, q, true, reviewLongPress);
                    }
                    if (!term && !q.optString("ref").isEmpty()) paragraph(detailSection, q.optString("ref"), 13, u.muted, false, 12);
                    if (!q.optString("note").isEmpty()) {
                        paragraph(detailSection, q.optString("noteTitle", "核对说明"), 15, u.amber, true, 16);
                        paragraph(detailSection, q.optString("note"), 14, u.muted, false, 5);
                    }
                    boolean highlightRec = t.grade == 0 || t.grade == 1 || reencode;
                    addAnswerToolsAndNote(detailSection, q, review, highlightRec, reencode);
                    addSiblingCompare(detailSection, q, highlightRec, reencode);
                } else if (!review) {
                    String manualHint = q.optString("hint").trim();
                    String answerText = q.optString("a").trim();
                    String cue = "";
                    if (!manualHint.isEmpty()) cue = manualHint;
                    else if (math) cue = Practice.mathFirstStep(answerText);
                    else if (("cards".equals(type) || "terms".equals(type)) && answerText.length() >= 28) {
                        cue = Practice.autoScaffold(answerText);
                    }
                    if (!cue.isEmpty()) {
                        View pill = Practice.hintPill(u, t.hint, () -> {
                            int oldH = card.getHeight();
                            t.hint = !t.hint;
                            if (t.hint) t.usedHint = true;
                            show(0, true, false);
                            Practice.morphCardHeight(face.card, oldH);
                            Practice.cascadeIn(u, face.detailSection, 6, 220, 24, 0);
                        });
                        ((LinearLayout.LayoutParams) pill.getLayoutParams()).gravity = Gravity.START;
                        detailSection.addView(pill);
                        if (t.hint) {
                            TextView cueView = u.text(cue, 15, u.muted, false);
                            cueView.setLineSpacing(u.dp(4), 1f);
                            cueView.setBackground(u.well(14));
                            u.pad(cueView, 14, 10, 14, 10);
                            detailSection.addView(u.gap(8));
                            detailSection.addView(cueView, MATCH_PARENT, WRAP_CONTENT);
                        }
                    }
                }

                if (review) {
                    String g = t.grade < 0 ? "已跳过" : quiz ? (t.grade == 2 ? "答对了" : t.grade == 1 ? "有点模糊" : "答错了") : RATINGS[t.grade];
                    int gColor = t.grade == 2 ? u.green : t.grade == 0 ? u.red : t.grade == 1 ? u.amber : u.muted;
                    LinearLayout badgeRow = u.row();
                    badgeRow.setGravity(Gravity.CENTER_VERTICAL);
                    TextView gChip = u.text(g, 12.5f, gColor, true);
                    Liquid.installBadge(u, gChip, gColor == u.muted ? 0 : gColor, 12);
                    u.pad(gChip, 10, 4, 10, 4);
                    badgeRow.addView(gChip);
                    badgeRow.addView(u.space(8));
                    badgeRow.addView(u.text("长按重评", 12.5f, u.muted, false));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
                    blp.topMargin = u.dp(16);
                    card.addView(badgeRow, blp);
                    footer.addView(Practice.reviewFooterBar(u, actions, open, () -> flipQuiz(t, !open, false), Session.this::back),
                            MATCH_PARENT, WRAP_CONTENT);
                } else if (quiz) {
                    if (t.grade >= 0) buildVerdict(q, t);
                } else if (open) {
                    View coverBtn = Practice.coverButton(u, cloze ? "全部遮住" : "遮住答案", () -> flipQuiz(t, false, false));
                    footer.addView(coverBtn, Practice.coverParams(u, 8));
                    if (t.usedHint) {
                        TextView notice = u.text("已参考提示 · 记住了也会提前复测", 12, u.muted, false);
                        notice.setGravity(Gravity.CENTER);
                        u.pad(notice, 0, 0, 0, 6);
                        footer.addView(notice, MATCH_PARENT, WRAP_CONTENT);
                    }
                    int accent = u.mix(u.muted, u.ink, u.dark ? .36f : .26f);
                    View[] faces = new View[RATINGS.length];
                    for (int i = 0; i < faces.length; i++) faces[i] = emotion(i, accent);
                    final RatingBar[] bRef = new RatingBar[1];
                    bRef[0] = new RatingBar(u, actions, RATINGS, faces, rating -> {
                        if (t.open) gradeQuiz(t, rating, -1,
                                bRef[0] == null ? Float.NaN : bRef[0].lastTapX(),
                                bRef[0] == null ? Float.NaN : bRef[0].lastTapY());
                    });
                    ratingGroup = bRef[0];
                    footer.addView(bRef[0], MATCH_PARENT, WRAP_CONTENT);
                } else {
                    if (cloze && !t.shown.isEmpty()) {
                        View coverBtn = Practice.coverButton(u, "全部遮住", () -> flipQuiz(t, false, false));
                        footer.addView(coverBtn, Practice.coverParams(u, 8));
                    }
                    TextView reveal = u.clearButton(cloze ? "核对全部" : math ? "核对步骤" : "查看答案", () -> flipQuiz(t, true, false));
                    reveal.setMinHeight(u.dp(52));
                    actions.add(reveal, reveal, false);
                    footer.addView(reveal, MATCH_PARENT, WRAP_CONTENT);
                }
            }

            private void buildVerdict(JSONObject q, QuizTurn t) {
                if (t.grade == 2 && !t.hesitant) {
                    TextView unsure = link("有点犹豫 / 蒙对的？标为模糊", () -> {
                        if (quizPast >= 0 || currentQuizTurn() != t || t.grade != 2 || t.hesitant) return;
                        t.hesitant = true;
                        t.grade = 1;
                        if (t.rollback) a.commitRollbackCard(t.id, 1, t.usedHint, t.hadMiss);
                        else a.regradeLearnedCard(t.id, 1, t.usedHint, t.hadMiss);
                        show(0, true, false);
                        Practice.arrive(u, face.verdictLabel, 0, 5, 180);
                    });
                    unsure.setTextSize(13);
                    unsure.setMinHeight(u.dp(34));
                    footer.addView(unsure, MATCH_PARENT, WRAP_CONTENT);
                }
                LinearLayout bar = u.row();
                boolean right = t.grade == 2;
                int answerIdx = q.optInt("answer");
                int displayIdx = answerIdx;
                if (t.order != null) {
                    for (int i = 0; i < t.order.length; i++) {
                        if (t.order[i] == answerIdx) { displayIdx = i; break; }
                    }
                }
                String letter = String.valueOf((char) ('A' + displayIdx));
                String label = t.hesitant ? "已标为模糊 · 1 小时后复测" : right ? "已过关" : "错题稍后重测 · 正解 " + letter;
                int color = t.hesitant ? u.amber : right ? u.green : u.red;
                TextView result = u.text(label, 15, color, true);
                verdictLabel = result;
                result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                u.pad(result, 8, 0, 4, 0);
                bar.addView(result, weight());
                boolean lastCard = quizQueue.size() == 1;
                View next = Practice.nextArrowButton(u, lastCard, lastCard ? "完成本批" : "下一题", () -> {
                    if (quizPast < 0 && currentQuizTurn() == t) move(1);
                });
                bar.setClipChildren(false);
                actions.add(next, next, true);
                bar.addView(next, new LinearLayout.LayoutParams(0, u.dp(50), Practice.nextArrowWeight(u)));
                footer.addView(bar, MATCH_PARENT, WRAP_CONTENT);
            }

            private void buildSummary(LinearLayout card) {
                JSONObject progress = Planner.learnProgress(a.bank, a.records(), mode, includeVariants);
                JSONArray chapters = MainActivity.arr(progress, "chapters");
                JSONObject chInfo = null;
                for (int i = 0; i < chapters.length(); i++) {
                    JSONObject item = chapters.optJSONObject(i);
                    if (item != null && item.optInt("ch") == chapter) { chInfo = item; break; }
                }
                int chTotal = chInfo == null ? 0 : chInfo.optInt("total");
                int chLearned = chInfo == null ? 0 : chInfo.optInt("learned");
                int chLeft = chInfo == null ? 0 : chInfo.optInt("unlearned");
                int nextChapter = progress.optInt("nextChapter", 0);
                boolean chapterDone = chLeft == 0;

                card.setGravity(Gravity.CENTER_HORIZONTAL);
                summaryMark = new CompletionMark(u);
                card.addView(summaryMark, MATCH_PARENT, u.dp(132));
                paragraph(card, chapterDone ? Planner.chapterTag(a.bank, chapter) + "已学完" : "本批学习完成", 24, u.ink, true, 0).setGravity(Gravity.CENTER);
                String line1 = "本批入池 " + batchIds.size() + " 题"
                        + (committedKnownCount > 0 ? "（含「本来就会」" + committedKnownCount + " 题）" : "")
                        + (variantQuizCount > 0 ? " · 含派生变式 " + variantQuizCount + " 题" : "")
                        + (rollbackCount > 0 ? " · 含跨批回马枪 " + rollbackCount + " 题" : "");
                paragraph(card, line1, 16, u.muted, false, 8).setGravity(Gravity.CENTER);
                String line2 = "本章进度 " + chLearned + " / " + chTotal + " 题 · 新学卡片已安排明天首次复习";
                paragraph(card, line2, 14, u.muted, false, 6).setGravity(Gravity.CENTER);
                card.addView(u.gap(16));

                List<String> nextBatch = chapterDone ? new ArrayList<>() : Planner.nextLearnBatch(a.bank, a.records(), chapter, mode, includeVariants);
                if (!nextBatch.isEmpty()) {
                    TextView contBtn = u.clearButton("继续下一批 · " + nextBatch.size() + " 题", () -> {
                        startBatch(nextBatch);
                        show(1, true, false);
                    });
                    actions.add(contBtn, contBtn, true);
                    footer.addView(contBtn, MATCH_PARENT, WRAP_CONTENT);
                    footer.addView(u.gap(10));
                } else if (nextChapter > 0 && nextChapter != chapter) {
                    List<String> otherBatch = Planner.nextLearnBatch(a.bank, a.records(), nextChapter, mode, includeVariants);
                    if (!otherBatch.isEmpty()) {
                        TextView contBtn = u.clearButton("学下一章 · " + Planner.chapterTag(a.bank, nextChapter), () -> {
                            chapter = nextChapter;
                            startBatch(otherBatch);
                            show(1, true, false);
                        });
                        actions.add(contBtn, contBtn, true);
                        footer.addView(contBtn, MATCH_PARENT, WRAP_CONTENT);
                        footer.addView(u.gap(10));
                    }
                }
                LinearLayout nav = u.row();
                TextView toChapters = u.button("回章节列表", false, () -> a.endLearningToChapters());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
                lp.rightMargin = u.dp(10);
                nav.addView(toChapters, lp);
                nav.addView(u.button("回首页", false, () -> a.endLearningToHome()), weight());
                footer.addView(nav, MATCH_PARENT, WRAP_CONTENT);
            }

            private void addChoices(LinearLayout card, JSONObject q, QuizTurn t, boolean open, boolean browse,
                                    java.util.function.IntConsumer onPick) {
                JSONArray options = q.optJSONArray("options");
                if (options == null || options.length() == 0) return;
                int answer = q.optInt("answer");
                int[] order;
                if (browse || t == null) {
                    order = Practice.buildChoiceOrder(q, false);
                } else if (t.order != null && t.order.length == options.length()) {
                    order = t.order;
                } else {
                    order = Practice.buildChoiceOrder(q, !open && t.grade < 0);
                    t.order = order;
                }
                LinearLayout group = u.col();
                optionGroup = group;
                card.addView(group, MATCH_PARENT, WRAP_CONTENT);
                for (int i = 0; i < order.length; i++) {
                    final int orig = order[i];
                    boolean correct = open && orig == answer;
                    boolean wrong = !browse && open && t != null && orig == t.pick && !correct;
                    int ink = correct ? u.green : wrong ? u.red : u.ink;
                    int glassTint = correct ? (u.dark ? 0xff3be296 : 0xff14b866)
                            : wrong ? (u.dark ? 0xffff6c76 : 0xffe83e48) : 0;
                    LinearLayout row = u.row();
                    row.setMinimumHeight(u.dp(52));
                    if (!browse && t != null && t.grade < 0 && onPick != null) {
                        Liquid.installAccent(u, row, 0, 22, () -> onPick.accept(orig));
                    } else if (correct || wrong) {
                        Liquid.installAccent(u, row, glassTint, 22, null);
                    } else {
                        Liquid.installAccent(u, row, 0, 22, null);
                        if (open) row.setAlpha(.58f);
                    }
                    u.pad(row, 13, 10, 13, 10);
                    String letter = String.valueOf((char) ('A' + i));
                    int badgeText = (correct || wrong) && u.dark ? u.mix(ink, Color.WHITE, .36f)
                            : (correct || wrong ? ink : (u.dark ? u.muted : 0xff235284));
                    TextView badge = u.text(letter, 14, badgeText, true);
                    badge.setGravity(Gravity.CENTER);
                    if (u.glass) {
                        GradientDrawable chipBg = new GradientDrawable();
                        chipBg.setShape(GradientDrawable.OVAL);
                        if (correct || wrong) {
                            chipBg.setColor(Ui.alpha(glassTint, u.dark ? 38 : 30));
                            chipBg.setStroke(Math.max(1, u.dp(1f)), Ui.alpha(u.mix(glassTint, Color.WHITE, u.dark ? .46f : .26f), u.dark ? 185 : 156));
                        } else {
                            chipBg.setColor(u.dark ? 0x1ee6f0ff : 0xc0f4fcff);
                            chipBg.setStroke(Math.max(1, u.dp(.80f)), u.dark ? 0x44d8e8ff : 0x444aa4ea);
                        }
                        badge.setBackground(chipBg);
                    } else {
                        badge.setBackground(u.round(u.surface, 14));
                    }
                    row.addView(badge, u.dp(27), u.dp(27));
                    TextView option = u.text(options.optString(orig), 17, ink, false);
                    u.pad(option, 10, 0, 6, 0);
                    row.addView(option, weight());
                    if (!browse && t != null && orig == t.pick) pickedRow = row;
                    if (correct || wrong) {
                        View mark = u.icon(correct ? "check" : "close", ink, 19);
                        mark.setContentDescription(correct ? "正确答案" : "你的错选");
                        row.addView(mark);
                        if (correct) { correctRow = row; correctMark = mark; }
                    }
                    group.addView(u.gap(i == 0 ? 18 : 10));
                    group.addView(row, MATCH_PARENT, WRAP_CONTENT);
                }
            }

            private void addPhotos(LinearLayout parent, JSONObject q, boolean question) {
                if (!a.hasPhotos(q, question)) return;
                View photo = Practice.photoPill(u, null, question ? "查看题图" : "查看参考原图", () -> a.photos(q, question));
                parent.addView(u.gap(10));
                parent.addView(photo);
            }

            private void addBatchConceptMap(LinearLayout card) {
                Map<String, Integer> counts = new LinkedHashMap<>();
                for (String id : batchIds) {
                    JSONObject item = a.lookup.get(id);
                    if (item == null) continue;
                    String c = item.optString("concept").trim();
                    if (c.isEmpty()) c = Planner.label(Planner.kind(item));
                    Integer old = counts.get(c);
                    counts.put(c, old == null ? 1 : old + 1);
                }
                if (counts.isEmpty()) return;
                LinearLayout box = u.col();
                box.setBackground(u.well(14, u.blue));
                u.pad(box, 12, 9, 12, 9);
                if (counts.size() == 1) {
                    String only = counts.keySet().iterator().next();
                    box.addView(u.text("本批共 " + batchIds.size() + " 题 · 聚焦考点：" + only, 12, u.blue, true));
                } else {
                    box.addView(u.text("本批 " + batchIds.size() + " 题考点地图", 12, u.blue, true));
                    List<String> parts = new ArrayList<>();
                    for (Map.Entry<String, Integer> e : counts.entrySet()) {
                        parts.add(e.getKey() + "(" + e.getValue() + ")");
                    }
                    TextView path = u.text(TextUtils.join(" → ", parts), 12, u.muted, false);
                    path.setLineSpacing(u.dp(2), 1f);
                    box.addView(u.gap(3));
                    box.addView(path, MATCH_PARENT, WRAP_CONTENT);
                }
                card.addView(box, MATCH_PARENT, WRAP_CONTENT);
                card.addView(u.gap(12));
            }

            private void addAnswerToolsAndNote(LinearLayout parent, JSONObject q, boolean review, boolean highlight, boolean reencode) {
                List<View> answerPhotos = new ArrayList<>();
                if (a.hasPhotos(q, false)) {
                    answerPhotos.add(Practice.photoPill(u, null, "查看参考原图", () -> a.photos(q, false)));
                }
                String id = q.optString("id");
                String saved = a.note(id);
                if (!saved.isEmpty()) {
                    Practice.addRightTools(u, parent, answerPhotos, null);
                    int accent = reencode ? u.amber : u.blue;
                    LinearLayout box = u.col();
                    box.setBackground(u.well(16, accent));
                    u.pad(box, 14, 11, 10, 12);
                    LinearLayout head = u.row();
                    u.weight(head, u.text(reencode ? "重测核对 · 我的助记" : "我的助记", 13, accent, true));
                    View edit = Practice.noteIconButton(u, accent, true, "编辑助记", () -> openNoteEditor(q));
                    head.addView(edit);
                    box.addView(head, MATCH_PARENT, WRAP_CONTENT);
                    paragraph(box, saved, 15, u.ink, false, 4);
                    parent.addView(u.gap(14));
                    parent.addView(box, MATCH_PARENT, WRAP_CONTENT);
                } else {
                    View noteBtn = (review || previewMode) ? null : Practice.noteIconButton(u, highlight ? u.amber : 0, false,
                            reencode ? "刚答错 · 写助记" : highlight ? "易错题 · 写助记" : "写助记",
                            () -> openNoteEditor(q));
                    Practice.addRightTools(u, parent, answerPhotos, noteBtn);
                }
            }

            private void openNoteEditor(JSONObject q) {
                String id = q.optString("id");
                String existing = a.note(id);
                EditText input = new EditText(a);
                input.setText(existing);
                input.setSelection(existing.length());
                input.setTextSize(15);
                input.setTextColor(u.ink);
                input.setHintTextColor(u.muted);
                input.setHint("用自己的话记下区分点、口诀或易错原因");
                input.setBackground(u.well(18));
                input.setGravity(Gravity.TOP | Gravity.START);
                input.setMinLines(3);
                input.setMaxLines(6);
                input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
                u.pad(input, 14, 12, 14, 12);
                GlassSheet sheet = new GlassSheet(a)
                        .setTitle("我的助记")
                        .setView(input)
                        .setPositiveButton("保存", (d, w) -> {
                            a.setNote(id, input.getText().toString());
                            show(0, false, false);
                        })
                        .setNegativeButton("取消", null);
                if (!existing.isEmpty()) {
                    sheet.setNeutralButton("清除", (d, w) -> {
                        a.setNote(id, "");
                        show(0, false, false);
                    });
                }
                sheet.show();
            }

            private void addSiblingCompare(LinearLayout parent, JSONObject q, boolean highlight, boolean autoExpand) {
                List<JSONObject> sibs = a.siblings(q);
                if (sibs.isEmpty()) return;
                LinearLayout box = u.col();
                box.setBackground(u.well(16, highlight ? u.amber : 0));
                LinearLayout head = u.row();
                u.pad(head, 14, 11, 14, 11);
                head.setMinimumHeight(u.dp(46));
                LinearLayout labels = u.col();
                labels.addView(u.text("对照同考点其他 " + sibs.size() + " 题", 14, highlight ? u.amber : u.blue, true));
                String concept = q.optString("concept").trim();
                if (!concept.isEmpty()) {
                    labels.addView(u.gap(2));
                    TextView sub = u.text(concept, 12, u.muted, false);
                    sub.setMaxLines(1);
                    sub.setEllipsize(TextUtils.TruncateAt.END);
                    labels.addView(sub);
                }
                u.weight(head, labels);
                View arrow = u.icon("right", u.muted, 14);
                head.addView(u.space(8));
                head.addView(arrow);
                Motion.Fold fold = new Motion.Fold(u);
                Runnable populate = () -> {
                    if (fold.getChildCount() != 0) return;
                    LinearLayout list = u.col();
                    u.pad(list, 14, 0, 14, 12);
                    for (int i = 0; i < sibs.size(); i++) {
                        JSONObject sq = sibs.get(i);
                        u.rule(list, 0);
                        list.addView(u.gap(10));
                        String kind = Planner.kind(sq);
                        list.addView(u.text(join(Planner.label(kind), sq.optString("ref")), 12, u.blue, true));
                        String prompt = sq.optString("q");
                        if ("cloze".equals(kind)) prompt = GAP_TOKEN.matcher(prompt).replaceAll("「$1」");
                        TextView qv = u.text(prompt, 14, u.ink, true);
                        qv.setLineSpacing(u.dp(2), 1f);
                        list.addView(u.gap(4));
                        list.addView(qv, MATCH_PARENT, WRAP_CONTENT);
                        String ans = "";
                        JSONArray opts = sq.optJSONArray("options");
                        if (opts != null) {
                            String correctOpt = opts.optString(sq.optInt("answer"));
                            String why = sq.optString("why").trim();
                            ans = why.isEmpty() ? "答案：" + correctOpt : "答案：" + correctOpt + "\n" + why;
                        } else if (!"cloze".equals(kind)) {
                            ans = sq.optString("a").trim();
                        }
                        if (!ans.isEmpty()) {
                            TextView av = u.text(ans, 13, u.muted, false);
                            av.setLineSpacing(u.dp(2), 1f);
                            list.addView(u.gap(4));
                            list.addView(av, MATCH_PARENT, WRAP_CONTENT);
                        }
                        if (i < sibs.size() - 1) list.addView(u.gap(10));
                    }
                    fold.addView(list, MATCH_PARENT, WRAP_CONTENT);
                };
                if (autoExpand) {
                    populate.run();
                    fold.open = true;
                    fold.fraction = 1;
                    fold.setVisibility(View.VISIBLE);
                    arrow.setRotation(90);
                }
                Liquid.installGhost(u, head, 15, 2, 2, () -> {
                    populate.run();
                    fold.toggle();
                    if (u.glass && ValueAnimator.areAnimatorsEnabled())
                        arrow.animate().rotation(fold.open ? 90 : 0)
                                .setInterpolator(new PathInterpolator(.2f, .69f, .23f, 1))
                                .setDuration(202).start();
                    else arrow.setRotation(fold.open ? 90 : 0);
                });
                box.addView(head, MATCH_PARENT, WRAP_CONTENT);
                box.addView(fold, MATCH_PARENT, WRAP_CONTENT);
                parent.addView(u.gap(12));
                parent.addView(box, MATCH_PARENT, WRAP_CONTENT);
            }

            private View emotion(int rating, int color) {
                return new View(a) {
                    final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
                    final Path mouth = new Path();
                    {
                        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                        pen.setColor(color);
                        pen.setStrokeCap(Paint.Cap.ROUND);
                        pen.setStrokeWidth(1.75f);
                        pen.setStyle(Paint.Style.STROKE);
                        if (rating == 1) {
                            mouth.moveTo(9, 15);
                            mouth.lineTo(15, 15);
                        } else {
                            mouth.moveTo(8.5f, rating == 2 ? 14 : 16);
                            mouth.rQuadTo(3.5f, rating == 2 ? 4.4f : -4.4f, 7, 0);
                        }
                    }
                    @Override protected void onDraw(Canvas c) {
                        c.scale(getWidth() / 24f, getHeight() / 24f);
                        c.drawCircle(12, 12, 9, pen);
                        c.drawLine(8, 10, 8.5f, 10, pen);
                        c.drawLine(15, 10, 15.5f, 10, pen);
                        c.drawPath(mouth, pen);
                    }
                };
            }

            private TextView paragraph(LinearLayout parent, String text, int sp, int color, boolean bold, int before) {
                if (before > 0) parent.addView(u.gap(before));
                TextView v = u.text(text, sp, color, bold);
                v.setLineSpacing(u.dp(sp >= 17 ? 5 : 3), 1f);
                v.setTextIsSelectable(false);
                v.setLongClickable(false);
                parent.addView(v, MATCH_PARENT, WRAP_CONTENT);
                return v;
            }

            private TextView link(String text, Runnable action) {
                TextView v = u.text(text, 15, action == null ? u.muted : u.blue, false);
                v.setGravity(Gravity.CENTER);
                v.setMinHeight(u.dp(40));
                v.setMinWidth(u.dp(48));
                u.pad(v, 10, 4, 10, 4);
                if (action == null) v.setAlpha(.45f);
                else Liquid.installGhost(u, v, 16, 2, 2, action);
                return v;
            }

            private String join(String... parts) {
                List<String> result = new ArrayList<>();
                for (String s : parts) if (s != null && !s.isEmpty()) result.add(s);
                return TextUtils.join("  ·  ", result);
            }

            private LinearLayout.LayoutParams weight() {
                return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
            }
        }
    }
}
