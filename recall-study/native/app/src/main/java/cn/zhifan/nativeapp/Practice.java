package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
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

/** One practice round. Only the first pending turn can ever affect the schedule. */
final class Practice {
    private static final int MATCH = -1, WRAP = -2;
    private static final String[] RATINGS = {"没记住", "有点模糊", "记住了"};
    private static final Pattern FIXED_ORDER = Pattern.compile("以上|上述|皆|均正确|均错误|全部正确|全部错误|都是|都不是");
    private static final Pattern GAP_TOKEN = Pattern.compile("\\{\\{([^{}]+)\\}\\}");
    private static final PathInterpolator EASE = new PathInterpolator(.2f, .75f, .25f, 1f);
    private static final PathInterpolator GLIDE = new PathInterpolator(.22f, .86f, .24f, 1f);
    private final MainActivity a;
    private final Ui u;
    private final Page root;
    private final QuestionPager area;
    private Face face;
    private final List<String> ids = new ArrayList<>();
    private List<Turn> queue = new ArrayList<>();
    private List<Turn> trail = new ArrayList<>();
    private final String title;
    private int past = -1;
    private int correctStreak;
    private boolean reviewOpen;
    // Looking back must never change the pending turn, even for a skipped card.
    private final Set<Integer> reviewGaps = new HashSet<>();
    private long guardedUntil, turningUntil;
    private boolean active;
    private Turn timedTurn;
    private long startedAt;

    private static final class Turn {
        final String id;
        final int repeats;
        final boolean repeat;
        int grade = -1, pick = -1, elapsedSec = -1;
        boolean open, hint, usedHint, hesitant;
        long thinkingMs;
        boolean timingFinished;
        int[] order;
        String priorRecord, priorWrong;
        final Set<Integer> shown = new HashSet<>();

        Turn(String id, boolean repeat) {
            this(id, repeat ? 1 : 0);
        }

        Turn(String id, int repeats) {
            this.id = id;
            this.repeats = Math.max(0, repeats);
            this.repeat = this.repeats > 0;
        }

        Turn(JSONObject x) {
            this(x.optString("id"), x.optInt("repeats", x.optBoolean("repeat") ? 1 : 0));
            grade = x.optInt("grade", -1);
            pick = x.optInt("pick", -1);
            open = x.optBoolean("open");
            timingFinished = open || grade >= 0;
            hint = x.optBoolean("hint");
            usedHint = x.optBoolean("usedHint");
            hesitant = x.optBoolean("hesitant");
            elapsedSec = x.optInt("elapsedSec", -1);
            if (x.has("priorRecord")) priorRecord = x.optString("priorRecord", null);
            if (x.has("priorWrong")) priorWrong = x.optString("priorWrong", null);
            JSONArray ord = x.optJSONArray("order");
            if (ord != null && ord.length() > 0) {
                order = new int[ord.length()];
                for (int i = 0; i < ord.length(); i++) order[i] = ord.optInt(i);
            }
            JSONArray found = x.optJSONArray("shown");
            if (found != null) for (int i = 0; i < found.length(); ++i) shown.add(found.optInt(i));
        }

        JSONObject json() throws JSONException {
            JSONObject x = new JSONObject().put("id", id);
            if (grade >= 0) x.put("grade", grade);
            if (pick >= 0) x.put("pick", pick);
            if (repeat) x.put("repeat", true);
            if (repeats > 0) x.put("repeats", repeats);
            if (open) x.put("open", true);
            if (hint) x.put("hint", true);
            if (usedHint) x.put("usedHint", true);
            if (hesitant) x.put("hesitant", true);
            if (elapsedSec > 0) x.put("elapsedSec", elapsedSec);
            if (priorRecord != null) x.put("priorRecord", priorRecord);
            if (priorWrong != null) x.put("priorWrong", priorWrong);
            if (order != null && order.length > 0) {
                JSONArray ord = new JSONArray();
                for (int v : order) ord.put(v);
                x.put("order", ord);
            }
            if (!shown.isEmpty()) x.put("shown", new JSONArray(shown));
            return x;
        }
    }

    Practice(MainActivity activity, List<String> initial, String label, JSONObject resume) {
        a = activity;
        u = a.u;
        title = resume == null ? label : resume.optString("title", label);
        if (resume == null || !restore(resume)) start(initial);

        area = new QuestionPager(u) {
            @Override boolean allowed(int direction) {
                return direction > 0 ? canAdvance() : canGoBack();
            }
            @Override boolean useWave(int direction) {
                // The last forward step (including return from history) shows the live summary.
                if (direction < 0) return true;
                return past < 0 ? queue.size() > 1 : past + 1 < trail.size() || !queue.isEmpty();
            }
            @Override void advance(int direction) {
                move(direction, false);
            }
            @Override void onSettled() { updateTimer(); }
            @Override boolean canPullFavorite() { return current() != null; }
            @Override boolean isCurrentFavorited() { Turn t = current(); return t != null && a.saved(t.id); }
            @Override void onPullFavorite(float srcX, float srcY) { toggleFavorite(true, srcX, srcY); }
        };
        root = new Page(u, area);
        styleFavorite();
        show(0);
    }

    View view() { return root; }

    private void start(List<String> pool) {
        ids.clear();
        queue.clear();
        trail.clear();
        past = -1;
        if (pool == null) return;
        for (String id : new LinkedHashSet<>(pool)) {
            if (!a.lookup.containsKey(id)) continue;
            ids.add(id);
            queue.add(new Turn(id, false));
        }
    }

    private boolean restore(JSONObject draft) {
        JSONArray all = draft.optJSONArray("ids"), pending = draft.optJSONArray("queue");
        JSONArray visited = draft.optJSONArray("trail");
        if (pending == null || visited == null || all == null || !draft.optString("course", a.bank.optString("id")).equals(a.bank.optString("id"))) return false;
        Set<String> valid = new HashSet<>();
        for (int i = 0; i < all.length(); i++) {
            String id = all.optString(i);
            if (a.lookup.containsKey(id) && valid.add(id)) ids.add(id);
        }
        for (int i = 0; i < pending.length(); i++) {
            JSONObject x = pending.optJSONObject(i);
            if (x == null || !valid.contains(x.optString("id"))) continue;
            Turn t = new Turn(x);
            // Older drafts could show every blank and still require a separate check.
            if (!t.shown.isEmpty()) {
                int count = ClozeText.count(a.lookup.get(t.id).optString("q"));
                t.shown.removeIf(slot -> slot < 1 || slot > count);
                if (count > 0 && t.shown.size() == count) {
                    t.shown.clear();
                    t.open = true;
                    t.hint = false;
                }
            }
            queue.add(t);
        }
        for (int i = 0; i < visited.length(); i++) {
            JSONObject x = visited.optJSONObject(i);
            if (x == null || !valid.contains(x.optString("id"))) continue;
            Turn t = new Turn(x);
            if (t.grade >= 0 && t.grade <= 2) trail.add(t);
            else for (Turn next : queue) if (next.id.equals(t.id)) { trail.add(next); break; }
        }
        return !queue.isEmpty() || !trail.isEmpty();
    }

    private static int finished(List<Turn> list) {
        int n = 0;
        for (Turn t : list) if (t.grade >= 0) n++;
        return n;
    }

    JSONObject draft() {
        try {
            JSONArray pending = new JSONArray(), visited = new JSONArray();
            for (Turn t : queue) pending.put(t.json());
            for (Turn t : trail) visited.put(t.json());
            int done = finished(trail);
            return new JSONObject().put("course", a.bank.optString("id")).put("title", title)
                    .put("ids", new JSONArray(ids)).put("queue", pending).put("trail", visited)
                    .put("index", done).put("total", done + queue.size()).put("complete", queue.isEmpty());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean back() {
        if (past < 0) return false;
        past = -1;
        show(1);
        return true;
    }

    private Turn current() {
        return past >= 0 ? trail.get(past) : queue.isEmpty() ? null : queue.get(0);
    }

    private boolean canAdvance() {
        return past >= 0 || queue.size() > 1 || (!queue.isEmpty() && queue.get(0).grade >= 0);
    }

    private boolean canGoBack() {
        return past >= 0 ? past > 0 : !trail.isEmpty();
    }

    // Buttons and released swipes use the same queue and history transaction.
    private final class Navigation {
        final List<Turn> waiting, history;
        int index = past;
        boolean reviewing = reviewOpen;
        boolean skipped;
        Navigation(int direction) {
            waiting = direction == 0 ? queue : new ArrayList<>(queue);
            history = direction == 0 ? trail : new ArrayList<>(trail);
            if (direction == 0) return;
            if (index >= 0) {
                index += direction;
                if (index == history.size()) index = -1;
            } else if (direction < 0) {
                Turn prior = history.get(history.size() - 1);
                if (prior.grade < 0 && !waiting.isEmpty() && waiting.get(0).grade < 0 && waiting.remove(prior)) {
                    history.remove(history.size() - 1);
                    waiting.add(0, prior);
                } else index = history.size() - 1;
            } else {
                Turn t = waiting.remove(0);
                history.add(t);
                if (t.grade < 0) {
                    waiting.add(t);
                    skipped = true;
                }
                if (!waiting.isEmpty()) history.remove(waiting.get(0));
            }
            reviewing = index >= 0 && turn().pick >= 0;
        }
        Turn turn() { return index >= 0 ? history.get(index) : waiting.isEmpty() ? null : waiting.get(0); }
        void apply() {
            queue = waiting; trail = history;
            reviewGaps.clear();
            past = index; reviewOpen = reviewing;
        }
    }

    private void move(int direction) { move(direction, true); }

    private void move(int direction, boolean notifySkip) {
        if (direction > 0 ? !canAdvance() : !canGoBack()) return;
        Navigation next = new Navigation(direction);
        next.apply();
        if (notifySkip && next.skipped) a.toast("已跳过，稍后再练");
        show(direction, true, !notifySkip);
    }

    private static JSONObject parsePrior(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try { return new JSONObject(raw); } catch (JSONException e) { return null; }
    }

    private void openReviewRegradeSheet(Turn t) {
        if (past < 0 || current() != t) return;
        new GlassSheet(a)
                .setTitle("重新评估掌握度")
                .setSingleChoiceItems(RATINGS, t.grade >= 0 ? t.grade : -1, (d, which) -> regradeInReview(t, which))
                .setNegativeButton("取消", null)
                .show();
    }

    private void regradeInReview(Turn t, int newRating) {
        if (past < 0 || current() != t || newRating < 0 || newRating > 2 || newRating == t.grade) return;
        if (t.priorRecord == null) {
            JSONObject snap = a.recordSnapshot(t.id);
            t.priorRecord = snap == null ? "" : snap.toString();
        }
        if (t.priorWrong == null) {
            JSONObject wSnap = a.wrongEntrySnapshot(t.id);
            t.priorWrong = wSnap == null ? "" : wSnap.toString();
        }
        int oldGrade = t.grade;
        t.grade = newRating;
        t.hesitant = (newRating == 1);
        a.regrade(t.id, parsePrior(t.priorRecord), parsePrior(t.priorWrong), newRating);

        String toastMsg;
        if (newRating == 0 || newRating == 1) {
            boolean alreadyQueued = false;
            for (Turn pending : queue) {
                if (t.id.equals(pending.id) && pending.grade < 0) {
                    alreadyQueued = true;
                    break;
                }
            }
            if (!alreadyQueued) {
                int pos = newRating == 0 ? Math.min(2, queue.size()) : Math.min(4, queue.size());
                queue.add(pos, new Turn(t.id, Math.max(1, t.repeats + 1)));
                toastMsg = "已重评为「" + RATINGS[newRating] + "」，已加入本轮重练";
            } else {
                toastMsg = "已重评为「" + RATINGS[newRating] + "」";
            }
        } else {
            for (int i = queue.size() - 1; i >= 0; i--) {
                Turn pending = queue.get(i);
                if (t.id.equals(pending.id) && pending.grade < 0 && (pending.repeat || oldGrade < 0)) {
                    queue.remove(i);
                }
            }
            toastMsg = "已重评为「记住了」";
        }
        a.saveDraft(draft());
        show(0);
        if (face != null && face.card != null) {
            int beam = newRating == 2 ? EdgeBeam.GREEN : newRating == 0 ? EdgeBeam.RED : EdgeBeam.BLUE;
            FrameLight.illuminate(face.card, u, true, beam);
        }
        a.toast(toastMsg);
    }

    static int[] buildChoiceOrder(JSONObject q, boolean shuffle) {
        JSONArray options = q.optJSONArray("options");
        int n = options == null ? 0 : options.length();
        int[] identity = new int[n];
        for (int i = 0; i < n; i++) identity[i] = i;
        if (!shuffle || n != 4 || q.optBoolean("fixedOrder")) return identity;
        for (int i = 0; i < n; i++) {
            if (FIXED_ORDER.matcher(options.optString(i)).find()) return identity;
        }
        int[] shuffled = identity.clone();
        Random rnd = new Random();
        for (int i = n - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            int tmp = shuffled[i]; shuffled[i] = shuffled[j]; shuffled[j] = tmp;
        }
        return shuffled;
    }

    private int[] optionOrder(JSONObject q, Turn t, boolean review) {
        JSONArray options = q.optJSONArray("options");
        int n = options == null ? 0 : options.length();
        if (n == 0) return new int[0];
        if (t.order != null && t.order.length == n) {
            boolean valid = true;
            boolean[] seen = new boolean[n];
            for (int v : t.order) {
                if (v < 0 || v >= n || seen[v]) { valid = false; break; }
                seen[v] = true;
            }
            if (valid) return t.order;
        }
        String g = activeGoal();
        boolean canShuffle = !review && t.grade < 0 && (t.repeat || a.records().optJSONObject(t.id) != null || "exam".equals(g) || "apply".equals(g));
        int[] order = buildChoiceOrder(q, canShuffle);
        if (canShuffle) t.order = order;
        return order;
    }

    private String activeGoal() {
        return Planner.stage(a.bank, a.profile(), a.today()).optString("goal", "memory");
    }

    private long activeExamStartMs() {
        JSONObject active = Planner.stage(a.bank, a.profile(), a.today());
        if (!"exam".equals(active.optString("goal")) || active.isNull("left")) return 0L;
        long left = Math.max(0L, active.optLong("left", 0L));
        return java.time.LocalDate.parse(a.today()).plusDays(left)
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    void setActive(boolean visible) {
        active = visible;
        updateTimer();
    }

    private void pauseTimer() {
        if (timedTurn == null) return;
        timedTurn.thinkingMs += SystemClock.elapsedRealtime() - startedAt;
        timedTurn = null;
    }

    private void updateTimer() {
        Turn next = active && past < 0 && !area.inTransition() ? current() : null;
        if (next != null && (next.timingFinished || next.open || next.grade >= 0)) next = null;
        if (timedTurn == next) return;
        pauseTimer();
        if (next != null) {
            timedTurn = next;
            startedAt = SystemClock.elapsedRealtime();
        }
    }

    // Stop at the first reveal, even for a sub-second answer. Reading the
    // explanation or hiding it again must not change the measured recall time.
    private int captureElapsed(Turn t) {
        pauseTimer();
        t.timingFinished = true;
        long seconds = t.thinkingMs / 1000L;
        return seconds > 0 && seconds <= 180 ? (int) seconds : -1;
    }

    private void grade(Turn t, int rating, int choice) {
        grade(t, rating, choice, null, Float.NaN, Float.NaN);
    }

    private void grade(Turn t, int rating, int choice, View sourceRow) {
        grade(t, rating, choice, sourceRow, Float.NaN, Float.NaN);
    }

    private void grade(Turn t, int rating, int choice, float srcX, float srcY) {
        grade(t, rating, choice, null, srcX, srcY);
    }

    private void grade(Turn t, int rating, int choice, View sourceRow, float explicitX, float explicitY) {
        if (past >= 0 || t != current() || t.grade >= 0 || SystemClock.uptimeMillis() < guardedUntil) return;
        float tapSrcX = explicitX, tapSrcY = explicitY;
        if ((Float.isNaN(tapSrcX) || Float.isNaN(tapSrcY)) && sourceRow != null
                && sourceRow.isAttachedToWindow() && sourceRow.getWidth() > 0 && sourceRow.getHeight() > 0) {
            int[] loc = new int[2];
            sourceRow.getLocationOnScreen(loc);
            // Anchor right at the checkmark/icon side of the tapped option BEFORE show(0) replaces it.
            tapSrcX = loc[0] + sourceRow.getWidth() - u.dp(24);
            tapSrcY = loc[1] + sourceRow.getHeight() * .5f;
        }
        int elapsed = captureElapsed(t);
        t.elapsedSec = elapsed;
        if (t.priorRecord == null) {
            JSONObject snap = a.recordSnapshot(t.id);
            t.priorRecord = snap == null ? "" : snap.toString();
        }
        if (t.priorWrong == null) {
            JSONObject wSnap = a.wrongEntrySnapshot(t.id);
            t.priorWrong = wSnap == null ? "" : wSnap.toString();
        }
        t.grade = rating;
        t.pick = choice;
        if (rating == 0) {
            if (t.repeats == 0) queue.add(Math.min(4, queue.size()), new Turn(t.id, 1));
            else if (t.repeats == 1) queue.add(queue.size(), new Turn(t.id, 2));
        } else if (rating == 1 && t.repeats == 0) {
            queue.add(Math.min(7, queue.size()), new Turn(t.id, 1));
        }
        a.rate(t.id, rating, t.usedHint, elapsed);
        if (choice >= 0) {
            int oldCardHeight = face.card != null ? face.card.getHeight() : 0;
            t.open = true;
            show(0);
            morphCardHeight(face.card, oldCardHeight);
            cascadeIn(u, face.detailSection, 10, 260, 32, 20);
            arrive(u, face.footer, 0, 8, 240);
            if (rating == 2) {
                if (a.feedback.activeStyle() != AnswerFeedback.Style.OFF) {
                    FrameLight.illuminate(face.scroll.getChildAt(0), u, true, EdgeBeam.GREEN);
                    animateCorrectOption(u, face.correctRow, face.correctMark);
                }
                arrive(u, face.verdictLabel, 0, 5, 180);
            } else {
                FrameLight.illuminate(face.scroll.getChildAt(0), u, true, EdgeBeam.RED);
                arrive(u, face.verdictLabel, 0, 5, 180);
                animateWrongOption(u, face.pickedRow);
            }
        } else {
            move(1);
        }
        // Only a newly graded answer may celebrate. A self-rating may already
        // have opened the summary, so never play a second effect from there.
        if (rating == 2) {
            correctStreak++;
            root.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
            if (face != null && face.card != null) pulseCardConfirm(face.card);
            if (choice < 0 && !Float.isNaN(tapSrcX) && !Float.isNaN(tapSrcY)) {
                a.feedback.playAt(tapSrcX, tapSrcY, correctStreak);
            } else {
                a.feedback.play(choice >= 0 && face != null ? face.correctMark : null, correctStreak);
            }
            if (!Float.isNaN(tapSrcX) && !Float.isNaN(tapSrcY)) {
                a.pulseGlassLightAt(EdgeBeam.GREEN, tapSrcX, tapSrcY, correctStreak);
            } else {
                View anchor = choice >= 0 && face != null && face.correctMark != null
                        ? face.correctMark : (face != null ? face.card : null);
                a.pulseGlassLight(EdgeBeam.GREEN, anchor, correctStreak);
            }
            if (a.feedback.activeStyle() == AnswerFeedback.Style.GLOW) a.pulseDockEmerald();
        } else {
            correctStreak = 0;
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

    static void animateCorrectOption(Ui u, View row, View mark) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        if (row != null) {
            OptionRipple.launch(row, u);
            ValueAnimator swell = ValueAnimator.ofFloat(0f, 1f);
            swell.setDuration(310);
            swell.setInterpolator(new LinearInterpolator());
            swell.addUpdateListener(an -> {
                float p = an.getAnimatedFraction();
                // Crisp micro-dip -> elastic snap-out -> clean settle for tactile "hit" feel.
                float s = p <= .16f ? 1f - .016f * (p / .16f)
                        : p <= .48f ? .984f + .046f * EASE.getInterpolation((p - .16f) / .32f)
                        : p <= .78f ? 1.030f - .034f * Liquid.smooth((p - .48f) / .30f)
                        : .996f + .004f * ((p - .78f) / .22f);
                row.setScaleX(s);
                row.setScaleY(s);
            });
            swell.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator an) { row.setScaleX(1f); row.setScaleY(1f); }
                @Override public void onAnimationCancel(Animator an) { row.setScaleX(1f); row.setScaleY(1f); }
            });
            swell.start();
        }
        if (mark != null) {
            mark.setScaleX(.32f);
            mark.setScaleY(.32f);
            ValueAnimator pop = ValueAnimator.ofFloat(0f, 1f);
            pop.setDuration(320);
            pop.setInterpolator(new LinearInterpolator());
            pop.addUpdateListener(an -> {
                float p = an.getAnimatedFraction();
                float s = p <= .42f ? .32f + .96f * EASE.getInterpolation(p / .42f)
                        : p <= .74f ? 1.28f - .32f * Liquid.smooth((p - .42f) / .32f)
                        : .96f + .04f * ((p - .74f) / .26f);
                mark.setScaleX(s);
                mark.setScaleY(s);
            });
            pop.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator an) { mark.setScaleX(1f); mark.setScaleY(1f); }
                @Override public void onAnimationCancel(Animator an) { mark.setScaleX(1f); mark.setScaleY(1f); }
            });
            pop.start();
        }
    }

    static void animateWrongOption(Ui u, View row) {
        if (row == null || !ValueAnimator.areAnimatorsEnabled()) return;
        float amp = u.dp(3.5f);
        ValueAnimator shake = ValueAnimator.ofFloat(0f, 1f);
        shake.setDuration(260);
        shake.setInterpolator(new LinearInterpolator());
        shake.addUpdateListener(an -> {
            float p = an.getAnimatedFraction();
            row.setTranslationX((float) Math.sin(p * Math.PI * 4.0) * (1f - p) * amp);
        });
        shake.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) { row.setTranslationX(0f); }
            @Override public void onAnimationCancel(Animator an) { row.setTranslationX(0f); }
        });
        shake.start();
    }

    static String autoScaffold(String answer) {
        if (answer == null || answer.isEmpty()) return "";
        StringBuilder out = new StringBuilder(answer.length());
        int hanInSeg = 0;
        for (int i = 0; i < answer.length(); ) {
            int cp = answer.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) {
                hanInSeg++;
                out.appendCodePoint(hanInSeg <= 2 ? cp : '＿');
            } else {
                boolean isBreak = cp == '\n' || cp == '\r' || cp == '，' || cp == '。' || cp == '；'
                        || cp == '：' || cp == '、' || cp == '！' || cp == '？' || cp == ',' || cp == ';'
                        || cp == ':' || cp == '!' || cp == '?';
                if (isBreak) hanInSeg = 0;
                out.appendCodePoint(cp);
            }
        }
        return out.toString();
    }

    static String mathFirstStep(String answer) {
        if (answer == null || answer.isEmpty()) return "";
        List<String> lines = new ArrayList<>();
        for (String line : answer.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) lines.add(trimmed);
        }
        if (lines.size() < 2) return "";
        if (lines.get(0).length() < 10 && lines.size() >= 3) return lines.get(0) + "\n" + lines.get(1);
        return lines.get(0);
    }

    private void flip(Turn t, boolean reveal) {
        flip(t, reveal, false);
    }

    private void flip(Turn t, boolean reveal, boolean autoComplete) {
        if (t != current() || (reveal && SystemClock.uptimeMillis() < turningUntil)) return;
        TextView previous = face.promptView;
        boolean wasCloze = previous instanceof ClozeText;
        boolean wasTerm = face.termTitle != null;
        int oldCardHeight = face.card != null ? face.card.getHeight() : 0;
        GhostOverlay ghost = !reveal ? GhostOverlay.capture(face.card, face.detailSection, u.density) : null;
        int[] before = null;
        float oldSize = 0;
        if (face.termTitle != null && ValueAnimator.areAnimatorsEnabled()) {
            before = new int[2];
            face.promptView.getLocationOnScreen(before);
            before[1] += face.promptView.getHeight()/2;
            oldSize = face.promptView.getTextSize()*face.promptView.getScaleY();
        }
        if (past >= 0) {
            reviewOpen = reveal;
            reviewGaps.clear();
        }
        else {
            if (reveal) {
                captureElapsed(t);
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
        show(0);
        if (previous instanceof ClozeText && face.promptView instanceof ClozeText)
            ((ClozeText) face.promptView).transitionFrom((ClozeText) previous);
        if (reveal || !wasCloze) FrameLight.illuminate(face.scroll.getChildAt(0), u, reveal);
        if (before != null && face.termTitle != null) moveTerm(before[1], oldSize, reveal);
        if (!wasTerm) morphCardHeight(face.card, oldCardHeight);
        if (reveal) {
            if (ghost != null) ghost.discard();
            cascadeIn(u, face.detailSection, 12, 290, 36, wasTerm ? 55 : 20);
            if (face.actions.transferring && face.ratingGroup instanceof RatingBar && ValueAnimator.areAnimatorsEnabled()) {
                // The surface stays at the same height while only its labels change.
                for (int i = 0; i < face.footer.getChildCount(); i++) {
                    View child = face.footer.getChildAt(i);
                    if (child == face.ratingGroup) ((RatingBar)child).revealLabels();
                    else arrive(u, child, 0, 5, 200);
                }
            } else arrive(u, face.footer, 0, 8, 260);
        } else {
            if (ghost != null) ghost.playOn(face.card, wasTerm ? 8f : -6f);
            cascadeIn(u, face.detailSection, wasTerm ? -4 : 6, 240, 28, 100);
            arrive(u, face.footer, 0, 8, 260);
            if (wasCloze && face.clozeHint != null && ValueAnimator.areAnimatorsEnabled()) {
                face.clozeHint.setAlpha(0f);
                face.clozeHint.animate().alpha(1f).setStartDelay(110).setDuration(240).setInterpolator(GLIDE).start();
            }
        }
    }

    static void cascadeIn(Ui u, LinearLayout container, int riseDp, int durationMs, int staggerMs, int delayMs) {
        if (container == null || !ValueAnimator.areAnimatorsEnabled()) return;
        int count = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            if (container.getChildAt(i).getVisibility() == View.VISIBLE) count++;
        }
        if (count == 0) return;
        int step = count <= 1 ? 0 : Math.min(staggerMs, 140 / (count - 1));
        int idx = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            child.setAlpha(0f);
            child.setTranslationY(u.dp(riseDp));
            child.animate().alpha(1f).translationY(0f)
                    .setStartDelay(delayMs + (long) idx * step)
                    .setDuration(durationMs)
                    .setInterpolator(GLIDE)
                    .start();
            idx++;
        }
    }

    static final class GhostOverlay extends Drawable implements View.OnAttachStateChangeListener {
        private Bitmap bmp;
        private View host;
        private ValueAnimator anim;
        private final float relX, relY, w, h, density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private float driftDp, progress;
        private boolean finished;

        private GhostOverlay(Bitmap bmp, float relX, float relY, float w, float h, float density) {
            this.bmp = bmp;
            this.relX = relX;
            this.relY = relY;
            this.w = w;
            this.h = h;
            this.density = density;
            setBounds(Math.round(relX), Math.round(relY), Math.round(relX + w), Math.round(relY + h));
        }

        static GhostOverlay capture(View card, View section, float density) {
            if (card == null || section == null || !ValueAnimator.areAnimatorsEnabled()) return null;
            int sw = section.getWidth(), sh = section.getHeight();
            if (sw < 2 || sh < 2) return null;
            float rx = 0f, ry = 0f;
            View cur = section;
            while (cur != null && cur != card) {
                rx += cur.getLeft() + cur.getTranslationX();
                ry += cur.getTop() + cur.getTranslationY();
                if (!(cur.getParent() instanceof View)) { cur = null; break; }
                cur = (View) cur.getParent();
            }
            if (cur != card) return null;
            int capH = Math.min(sh, Math.max(card.getHeight(), 1440));
            if (capH < 2) return null;
            float scale = Math.min(1f, 1200f / Math.max(sw, capH));
            int bw = Math.max(2, Math.round(sw * scale));
            int bh = Math.max(2, Math.round(capH * scale));
            try {
                Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.TRANSPARENT);
                Canvas sc = new Canvas(b);
                sc.scale(bw / (float) sw, bh / (float) capH);
                section.draw(sc);
                return new GhostOverlay(b, rx, ry, sw, capH, density);
            } catch (IllegalArgumentException | OutOfMemoryError ex) {
                return null;
            }
        }

        void playOn(View host, float driftDp) {
            if (host == null || bmp == null || bmp.isRecycled()) { discard(); return; }
            this.host = host;
            this.driftDp = driftDp;
            host.addOnAttachStateChangeListener(this);
            host.getOverlay().add(this);
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(210);
            anim.setInterpolator(GLIDE);
            anim.addUpdateListener(a -> {
                progress = a.getAnimatedFraction();
                invalidateSelf();
            });
            anim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) { finish(); }
                @Override public void onAnimationCancel(Animator a) { finish(); }
            });
            anim.start();
        }

        private void finish() {
            if (finished) return;
            finished = true;
            if (host != null) {
                host.removeOnAttachStateChangeListener(this);
                host.getOverlay().remove(this);
                host = null;
            }
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
            bmp = null;
        }

        void discard() {
            if (anim != null) anim.cancel();
            finish();
        }

        @Override public void draw(Canvas c) {
            if (bmp == null || bmp.isRecycled()) return;
            float fade = WindowWave.ramp(progress, 0f, 1f);
            float alpha = 1f - fade;
            if (alpha <= .005f) return;
            float dy = driftDp * density * fade;
            float sc = 1f - .022f * fade;
            paint.setAlpha(Math.round(255f * alpha));
            c.save();
            c.translate(relX + w * .5f, relY + dy);
            c.scale(sc, sc);
            c.translate(-w * .5f, 0f);
            android.graphics.Rect dst = new android.graphics.Rect(0, 0, Math.round(w), Math.round(h));
            c.drawBitmap(bmp, null, dst, paint);
            c.restore();
        }

        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { discard(); }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter ignored) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static void morphCardHeight(PracticeCard card, int fromHeight) {
        if (card == null || fromHeight <= 0 || !ValueAnimator.areAnimatorsEnabled()) return;
        card.fromHeight = fromHeight;
        card.requestLayout();
    }

    /** ScrollView measures its child with an unspecified height. Measure the
     * text at its natural size, then animate the rounded paper and scroll range. */
    static final class PracticeCard extends LinearLayout {
        private final int tolerance;
        private int fromHeight;
        private ValueAnimator morph;

        PracticeCard(Ui ui) {
            super(ui.c);
            setOrientation(VERTICAL);
            setClipChildren(false);
            setClipToPadding(false);
            ui.decorateCard(this);
            tolerance = ui.dp(4);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            if (fromHeight <= 0) return;
            int delta = getMeasuredHeight() - fromHeight;
            // Respect fillViewport's exact second pass on short term cards.
            if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED
                    || Math.abs(delta) <= tolerance || !ValueAnimator.areAnimatorsEnabled()) {
                fromHeight = 0;
                return;
            }
            float progress = morph == null ? 0f : morph.getAnimatedFraction();
            setMeasuredDimension(getMeasuredWidthAndState(), fromHeight + Math.round(delta * progress));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (fromHeight <= 0 || morph != null || !isAttachedToWindow()) return;
            morph = ValueAnimator.ofFloat(0f, 1f);
            morph.setDuration(320);
            morph.setInterpolator(GLIDE);
            morph.addUpdateListener(a -> {
                if (a.getAnimatedFraction() > 0f) requestLayout();
            });
            morph.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    fromHeight = 0;
                    morph = null;
                }
            });
            morph.start();
        }

        @Override protected void onDetachedFromWindow() {
            fromHeight = 0;
            if (morph != null) morph.cancel();
            super.onDetachedFromWindow();
        }
    }

    static void moveTerm(Ui u, View scroll, TextView prompt, LinearLayout block, int oldCenter, float oldSize) {
        if (scroll == null || prompt == null || block == null) return;
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                v.removeOnLayoutChangeListener(this);
                int[] pos = new int[2];
                prompt.getLocationOnScreen(pos);
                float delta = oldCenter - pos[1] - prompt.getHeight()/2f;
                block.setTranslationY(Math.max(-u.dp(110), Math.min(u.dp(110), delta)));
                block.animate().translationY(0).setDuration(340).setInterpolator(GLIDE).start();
                float ratio = oldSize / prompt.getTextSize();
                prompt.setPivotX(prompt.getWidth() * .5f);
                prompt.setPivotY(prompt.getHeight() * .5f);
                prompt.setScaleX(ratio);
                prompt.setScaleY(ratio);
                prompt.animate().scaleX(1).scaleY(1).setDuration(340).setInterpolator(GLIDE).start();
            }
        });
    }

    private void moveTerm(int oldCenter, float oldSize, boolean reveal) {
        moveTerm(u, face.scroll, face.promptView, face.termTitle, oldCenter, oldSize);
    }

    void refreshAppearance() { styleFavorite(); show(0, false); }

    private void show(int direction) { show(direction, true, false); }

    private void show(int direction, boolean persist) { show(direction, persist, false); }

    private void show(int direction, boolean persist, boolean fromSwipe) {
        a.feedback.stop();
        Face old = face;
        int y = direction == 0 && old != null ? old.scroll.getScrollY() : 0;
        GlassPress.Actions actions = old == null ? new GlassPress.Actions(root, u) : old.actions;
        actions.clear();
        // A swipe freezes the target in a snapshot, so render its final progress.
        face = new Face(new Navigation(0), actions, old == null || fromSwipe ? 0 : old.progress);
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
        Turn t = current();
        if (fromSwipe) pauseTimer(); // QuestionPager resumes after the new face is visible.
        else updateTimer();
        bindFavorite(t);
        if (old == null && t != null) FrameLight.illuminate(face.card, u, true);
        if (direction != 0) {
            if (t == null) {
                arrive(u, face.card, 0, 10, 200);
                if (direction > 0) {
                    FrameLight.illuminate(face.card, u, true, EdgeBeam.GREEN);
                    face.summaryMark.play(a.feedback.activeStyle() == AnswerFeedback.Style.GLOW);
                }
            } else if (!fromSwipe) {
                int dx = actions.transferring ? 14 : 22 * direction;
                arrive(u, face.promptView, dx, 0, 185);
                if (!actions.transferring) {
                    arrive(u, face.optionGroup, dx, 0, 185);
                    arrive(u, face.answerView, dx, 0, 185);
                }
            }
        }
        if (persist && past < 0) a.saveDraft(draft());
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, WRAP, 1f);
    }

    static void arrive(Ui u, View v, int x, int y, int duration) {
        if (v == null || !ValueAnimator.areAnimatorsEnabled()) return;
        v.setTranslationX(u.dp(x));
        v.setTranslationY(u.dp(y));
        v.setAlpha(0f);
        v.animate().translationX(0).translationY(0).alpha(1).setDuration(duration).setInterpolator(GLIDE).start();
    }

    private TextView link(String text, Runnable action) {
        TextView v = u.text(text, 15, action == null ? u.muted : u.blue, false);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(u.dp(42));
        v.setMinWidth(u.dp(48));
        u.pad(v, 10, 4, 10, 4);
        if (action == null) v.setAlpha(.45f);
        else Liquid.installGhost(u, v, 16, 2, 2, action);
        return v;
    }

    static View navIcon(Ui u, String iconName, String desc, Runnable action) {
        FrameLayout box = new FrameLayout(u.c);
        box.setContentDescription(desc);
        box.addView(u.icon(iconName, u.blue, 19), new FrameLayout.LayoutParams(u.dp(19), u.dp(19), Gravity.CENTER));
        box.setLayoutParams(new LinearLayout.LayoutParams(u.dp(36), u.dp(36)));
        if (action == null) box.setAlpha(.32f);
        else Liquid.installGhost(u, box, 18, 2, 2, action);
        return box;
    }

    /** Compact 36x36dp true-circle liquid-glass back button shared across Practice and Learn. */
    static FrameLayout backCircle(Ui u, String desc, Runnable action) {
        FrameLayout box = new FrameLayout(u.c);
        box.addView(u.icon("back", u.ink, 17), new FrameLayout.LayoutParams(u.dp(17), u.dp(17), Gravity.CENTER));
        box.setContentDescription(desc);
        if (u.glass) {
            Liquid.install(u, box, u.surface, Liquid.CLEAR_NEUTRAL, action);
        } else {
            box.setBackground(u.round(u.surface, 18));
            u.press(box, action);
        }
        return box;
    }

    static View hintPill(Ui u, boolean open, Runnable action) {
        String desc = open ? "收起提示" : "提示";
        if (u.iconButtons) {
            FrameLayout box = new FrameLayout(u.c);
            box.setContentDescription(desc);
            box.addView(u.icon("bulb", u.blue, 17), new FrameLayout.LayoutParams(u.dp(17), u.dp(17), Gravity.CENTER));
            Liquid.installAccent(u, box, open ? u.blue : 0, 18, action);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(36), u.dp(36));
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            lp.topMargin = u.dp(14);
            box.setLayoutParams(lp);
            return box;
        }
        LinearLayout pill = u.row();
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumHeight(u.dp(36));
        pill.setContentDescription(desc);
        pill.addView(u.icon("bulb", u.blue, 15));
        pill.addView(u.space(5));
        TextView label = u.text(desc, 13.5f, u.blue, true);
        label.setSingleLine(true);
        pill.addView(label);
        Liquid.installAccent(u, pill, open ? u.blue : 0, 18, action);
        u.pad(pill, 12, 5, 13, 5);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = u.dp(14);
        pill.setLayoutParams(lp);
        return pill;
    }

    static View coverButton(Ui u, String desc, Runnable action) {
        if (u.iconButtons) {
            FrameLayout box = new FrameLayout(u.c);
            box.setContentDescription(desc);
            box.addView(u.icon("eyeOff", u.blue, 18), new FrameLayout.LayoutParams(u.dp(18), u.dp(18), Gravity.CENTER));
            if (u.glass) {
                Liquid.install(u, box, u.surface, Liquid.CLEAR, action);
            } else {
                box.setBackground(u.round(u.soft, 19));
                u.press(box, action);
            }
            return box;
        }
        LinearLayout pill = u.row();
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumHeight(u.dp(38));
        pill.setContentDescription(desc);
        pill.addView(u.icon("eyeOff", u.blue, 15));
        pill.addView(u.space(5));
        TextView label = u.text(desc, 13.5f, u.blue, true);
        label.setSingleLine(true);
        pill.addView(label);
        if (u.glass) {
            Liquid.install(u, pill, u.surface, Liquid.CLEAR, action);
        } else {
            pill.setBackground(u.round(u.soft, 19));
            u.press(pill, action);
        }
        u.pad(pill, 13, 6, 14, 6);
        return pill;
    }

    static LinearLayout.LayoutParams coverParams(Ui u, int bottomMarginDp) {
        LinearLayout.LayoutParams lp = u.iconButtons
                ? new LinearLayout.LayoutParams(u.dp(38), u.dp(38))
                : new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.gravity = Gravity.END;
        lp.rightMargin = u.dp(2);
        if (bottomMarginDp > 0) lp.bottomMargin = u.dp(bottomMarginDp);
        return lp;
    }

    private static int secondaryToolTint(Ui u) {
        return u.mix(u.muted, u.blue, u.dark ? .52f : .44f);
    }

    static View photoPill(Ui u, String badge, String desc, Runnable action) {
        int tint = secondaryToolTint(u);
        boolean hasBadge = badge != null && !badge.isEmpty();
        if (u.iconButtons && !hasBadge) {
            FrameLayout box = new FrameLayout(u.c);
            box.setContentDescription(desc);
            box.addView(u.icon("photo", tint, 15), new FrameLayout.LayoutParams(u.dp(15), u.dp(15), Gravity.CENTER));
            Liquid.installAccent(u, box, 0, 17, action);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(34), u.dp(34));
            lp.gravity = Gravity.END;
            box.setLayoutParams(lp);
            return box;
        }
        String labelText = u.iconButtons ? badge : (hasBadge ? ("原图 " + badge) : desc);
        LinearLayout pill = u.row();
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumHeight(u.dp(34));
        pill.setContentDescription(desc);
        pill.addView(u.icon("photo", tint, 14));
        pill.addView(u.space(5));
        TextView label = u.text(labelText, 13f, tint, true);
        label.setSingleLine(true);
        pill.addView(label);
        Liquid.installAccent(u, pill, 0, 17, action);
        u.pad(pill, 10, 5, 11, 5);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.gravity = Gravity.END;
        pill.setLayoutParams(lp);
        return pill;
    }

    static View noteIconButton(Ui u, int accent, boolean ghost, String desc, Runnable action) {
        int tint = accent != 0 ? accent : secondaryToolTint(u);
        if (u.iconButtons) {
            int size = ghost ? 30 : 34;
            int glyph = ghost ? 14 : 15;
            FrameLayout box = new FrameLayout(u.c);
            box.setContentDescription(desc);
            box.addView(u.icon("pen", tint, glyph), new FrameLayout.LayoutParams(u.dp(glyph), u.dp(glyph), Gravity.CENTER));
            if (ghost) {
                Liquid.installGhost(u, box, size * 0.5f, 0, 0, action);
            } else {
                Liquid.installAccent(u, box, accent, size * 0.5f, action);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(size), u.dp(size));
            if (!ghost) lp.gravity = Gravity.END;
            box.setLayoutParams(lp);
            return box;
        }
        LinearLayout pill = u.row();
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumHeight(u.dp(ghost ? 30 : 34));
        pill.setContentDescription(desc);
        pill.addView(u.icon("pen", tint, ghost ? 13 : 14));
        pill.addView(u.space(ghost ? 4 : 5));
        TextView label = u.text(ghost ? "编辑" : desc, 13f, tint, true);
        label.setSingleLine(true);
        pill.addView(label);
        if (ghost) {
            Liquid.installGhost(u, pill, 15f, 0, 0, action);
            u.pad(pill, 9, 4, 10, 4);
        } else {
            Liquid.installAccent(u, pill, accent, 17f, action);
            u.pad(pill, 11, 5, 12, 5);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        if (!ghost) lp.gravity = Gravity.END;
        pill.setLayoutParams(lp);
        return pill;
    }

    /** Packs secondary right-aligned answer helpers (photos + add-note) cleanly without vertical stacking. */
    static void addRightTools(Ui u, LinearLayout parent, List<View> photos, View noteBtn) {
        boolean hasPhotos = photos != null && !photos.isEmpty();
        if (!hasPhotos && noteBtn == null) return;
        int total = (hasPhotos ? photos.size() : 0) + (noteBtn != null ? 1 : 0);
        if (u.iconButtons || total <= 2) {
            LinearLayout row = u.row();
            row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            if (hasPhotos) {
                for (View v : photos) {
                    if (row.getChildCount() > 0) row.addView(u.space(8));
                    row.addView(v);
                }
            }
            if (noteBtn != null) {
                if (row.getChildCount() > 0) row.addView(u.space(10));
                row.addView(noteBtn);
            }
            parent.addView(u.gap(14));
            parent.addView(row, MATCH, WRAP);
            return;
        }
        LinearLayout photoRow = u.row();
        photoRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        for (View v : photos) {
            if (photoRow.getChildCount() > 0) photoRow.addView(u.space(8));
            photoRow.addView(v);
        }
        parent.addView(u.gap(14));
        parent.addView(photoRow, MATCH, WRAP);
        if (noteBtn != null) {
            parent.addView(u.gap(8));
            parent.addView(noteBtn);
        }
    }

    static View nextArrowButton(Ui u, boolean finish, String desc, Runnable action) {
        if (!u.iconButtons) {
            TextView btn = u.clearButton(desc, action);
            btn.setMinHeight(u.dp(50));
            btn.setContentDescription(desc);
            return btn;
        }
        FrameLayout box = new FrameLayout(u.c);
        box.setMinimumHeight(u.dp(50));
        box.setContentDescription(desc);
        int glyphSize = finish ? 26 : 28;
        box.addView(u.icon(finish ? "check" : "arrowRight", u.blue, glyphSize),
                new FrameLayout.LayoutParams(u.dp(glyphSize), u.dp(glyphSize), Gravity.CENTER));
        if (u.glass) {
            Liquid.install(u, box, u.surface, Liquid.CLEAR, action);
        } else {
            box.setBackground(u.round(u.soft, 25));
            u.press(box, action);
        }
        return box;
    }

    static float nextArrowWeight(Ui u) {
        return u.iconButtons ? 0.72f : 1.0f;
    }

    static LinearLayout reviewFooterBar(Ui u, GlassPress.Actions actions, boolean open,
                                        Runnable onToggle, Runnable onBackCurrent) {
        LinearLayout bar = u.row();
        bar.setClipChildren(false);
        if (!u.iconButtons) {
            TextView toggleBtn = u.clearButton(open ? "遮住答案" : "查看答案", onToggle);
            toggleBtn.setMinHeight(u.dp(50));
            TextView backNow = u.button("回到当前", false, onBackCurrent);
            backNow.setMinHeight(u.dp(50));
            actions.add(toggleBtn, toggleBtn, false);
            actions.add(backNow, backNow, true);
            bar.addView(toggleBtn, new LinearLayout.LayoutParams(0, u.dp(50), 1.35f));
            bar.addView(u.space(10));
            bar.addView(backNow, new LinearLayout.LayoutParams(0, u.dp(50), 1f));
            return bar;
        }
        FrameLayout toggleBtn = new FrameLayout(u.c);
        toggleBtn.setMinimumHeight(u.dp(50));
        toggleBtn.setContentDescription(open ? "遮住答案" : "查看答案");
        toggleBtn.addView(u.wideIcon(open ? "veilHide" : "veilShow", u.blue, 56, 28),
                new FrameLayout.LayoutParams(u.dp(56), u.dp(28), Gravity.CENTER));
        if (u.glass) {
            Liquid.install(u, toggleBtn, u.surface, Liquid.CLEAR, onToggle);
        } else {
            toggleBtn.setBackground(u.round(u.soft, 25));
            u.press(toggleBtn, onToggle);
        }
        FrameLayout backNow = new FrameLayout(u.c);
        backNow.setContentDescription("回到当前");
        backNow.addView(u.icon("jumpCurrent", u.dark ? 0xffeef2f8 : u.ink, 24),
                new FrameLayout.LayoutParams(u.dp(24), u.dp(24), Gravity.CENTER));
        if (u.glass) {
            Liquid.install(u, backNow, u.surface, Liquid.CLEAR_NEUTRAL, onBackCurrent);
        } else {
            backNow.setBackground(u.round(u.surface, 25));
            u.press(backNow, onBackCurrent);
        }
        actions.add(toggleBtn, toggleBtn, false);
        actions.add(backNow, backNow, true);
        bar.addView(toggleBtn, new LinearLayout.LayoutParams(0, u.dp(50), 1f));
        bar.addView(u.space(10));
        bar.addView(backNow, u.dp(50), u.dp(50));
        return bar;
    }

    /** A reserved strip at the foot of the page keeps a single stationary
     * control clear of the scroll view, the verdict and the rating buttons. */
    static final class Page extends FrameLayout {
        static final int SIZE = 54, BOTTOM = 19, RIGHT = 16;
        final Ui ui;
        final FrameLayout slot;
        final Motion.Favorite star;
        final LayoutParams paper = new LayoutParams(MATCH, MATCH);
        static int sideSpace(Ui u) { return u.dp(SIZE) + u.dp(RIGHT) + u.dp(12); }
        static int dockWidth(Ui u, int w, boolean round) {
            int width = Math.min(u.dp(218), Math.round(w * .61f));
            if (!round) return width;
            int limit = w - sideSpace(u);
            int centered = Math.max(u.dp(168), 2 * limit - w);
            return Math.max(1, Math.min(width, Math.min(centered, limit - u.dp(10))));
        }
        static boolean wide(Ui u, int w, int h) { return h < u.dp(530) && w >= u.dp(400); }

        Page(Ui u, QuestionPager area) {
            super(u.c);
            ui = u;
            setClipChildren(false); // let the shadow fall outside the fixed hit box
            addView(area, paper);
            slot = new FrameLayout(u.c) {
                @Override public boolean dispatchTouchEvent(MotionEvent event) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN && area.settleWave()) return true;
                    return super.dispatchTouchEvent(event);
                }
            };
            slot.setClipChildren(false);
            star = new Motion.Favorite(u);
            slot.addView(star, MATCH, MATCH);
            LayoutParams place = new LayoutParams(u.dp(SIZE), u.dp(SIZE), Gravity.RIGHT | Gravity.BOTTOM);
            place.rightMargin = u.dp(RIGHT);
            place.bottomMargin = u.dp(BOTTOM);
            addView(slot, place);
        }

        @Override protected void onMeasure(int w, int h) {
            // Short landscape windows use the right gutter instead of a bottom rail.
            boolean side = wide(ui, MeasureSpec.getSize(w), MeasureSpec.getSize(h));
            int width = MeasureSpec.getSize(w);
            // Keep one finger-width gap on larger phones too. The dock itself
            // stays centred so switching tabs never moves the touch targets.
            int spare = (width - dockWidth(ui, width, true)) / 2;
            LayoutParams place = (LayoutParams) slot.getLayoutParams();
            place.rightMargin = side ? ui.dp(RIGHT) :
                    Math.max(ui.dp(RIGHT), spare - ui.dp(SIZE) - ui.dp(12));
            paper.bottomMargin = side ? 0 : ui.dp(BOTTOM + SIZE + 4);
            paper.rightMargin = side && slot.getVisibility() == VISIBLE ? ui.dp(SIZE + RIGHT) : 0;
            super.onMeasure(w, h);
        }

        void pinFavorite(float distance) {
            // Fade in place with the active tab. Never sweep through the dock.
            slot.setTranslationX(-getTranslationX());
            float visible = 1 - Liquid.smooth(distance * 2.5f);
            slot.setAlpha(visible);
            slot.setScaleX(.86f + .14f * visible);
            slot.setScaleY(.86f + .14f * visible);
        }
    }

    private void styleFavorite() {
        root.star.style(u, () -> toggleFavorite(false, Float.NaN, Float.NaN));
    }

    static void pulseCardConfirm(View card) {
        if (card == null || !ValueAnimator.areAnimatorsEnabled()) return;
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(240);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(an -> {
            float p = an.getAnimatedFraction();
            float s = p <= .34f ? 1f + .013f * (p / .34f)
                    : 1.013f - .013f * Liquid.smooth((p - .34f) / .66f);
            card.setScaleX(s);
            card.setScaleY(s);
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) { card.setScaleX(1f); card.setScaleY(1f); }
            @Override public void onAnimationCancel(Animator an) { card.setScaleX(1f); card.setScaleY(1f); }
        });
        anim.start();
    }

    private void toggleFavorite(boolean fromPull, float srcX, float srcY) {
        Turn turn = current();
        if (turn == null || !root.isShown()) return;
        a.toggleSaved(turn.id);
        boolean on = a.saved(turn.id);
        root.star.saved(on, true);
        a.syncFavoriteGlow(on, !fromPull && on, root.star);
        root.star.performHapticFeedback(on && android.os.Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.CLOCK_TICK);
        if (on) {
            if (face != null && face.card != null) pulseCardConfirm(face.card);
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
                Turn t = current();
                if (t != null && a.saved(t.id) == on && root.isAttachedToWindow()) {
                    a.syncFavoriteGlow(on, false, root.star);
                }
            });
        }
    }

    private void bindFavorite(Turn turn) {
        root.slot.setVisibility(turn == null ? View.GONE : View.VISIBLE);
        boolean on = turn != null && a.saved(turn.id);
        if (turn != null) root.star.saved(on, false);
        syncStarLight(on, false);
    }

    void syncFavoriteGlow() {
        Turn turn = current();
        syncStarLight(turn != null && a.saved(turn.id), false);
    }

    private final class Face extends QuestionPager.Panel {
        final GlassPress.Actions actions;
        final List<Turn> queue, trail;
        final int past;
        final boolean reviewOpen;
        final PracticeCard card;
        TextView promptView, answerView, clozeHint;
        LinearLayout optionGroup, termTitle, termDetail, detailSection;
        View ratingGroup, pickedRow, correctRow, correctMark, verdictLabel;
        CompletionMark summaryMark;
        float progress;

        Face(Navigation state, GlassPress.Actions actions, float progress) {
            super(Practice.this.u);
            this.actions = actions;
            this.progress = progress;
            queue = state.waiting;
            trail = state.history;
            past = state.index;
            reviewOpen = state.reviewing;
            Turn t = state.turn();
            card = new PracticeCard(u);
            scroll.addView(card, MATCH, WRAP);
            JSONObject q = t == null ? null : a.lookup.get(t.id);
            if (q != null && past < 0 && "terms".equals(Planner.kind(q))) {
                scroll.setFillViewport(true);
                u.pad(scroll, 18, 12, 18, 30);
                u.pad(footer, 18, 0, 18, 14);
                u.pad(card, 19, 8, 19, 34);
                term(card, t, q);
            } else {
                buildHeader(t);
                if (t == null) summary(card);
                else question(card, t, q);
            }
            // The panel crops the footer at its measured top. Keep the full
            // press overshoot and soft shadow inside, even with a long prompt.
            if (footer.getChildCount() > 0)
                footer.setPadding(footer.getPaddingLeft(), u.dp(7), footer.getPaddingRight(), footer.getPaddingBottom());
        }

        private void buildHeader(Turn t) {
            LinearLayout top = u.row();
            top.setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout exit = backCircle(u, past < 0 ? "返回" : "回到当前", () -> {
                if (!back()) a.endPractice(queue.isEmpty());
            });
            top.addView(exit, u.dp(36), u.dp(36));
            TextView name = u.text(past < 0 ? title : "本轮回看", 17, u.ink, true);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(name, weight());
            top.addView(u.space(36));
            header.addView(top, MATCH, WRAP);
            if (t == null) return;
            progressRow(header, t);
        }

        private void progressRow(LinearLayout container, Turn t) {
            LinearLayout line = u.row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(navIcon(u, "left", "上题", (past >= 0 ? past > 0 : !trail.isEmpty()) ? () -> move(-1) : null));
            int n = past >= 0 ? past + 1 : finished(trail) + 1;
            int count = past >= 0 ? trail.size() : n - 1 + queue.size();
            float prior = progress;
            progress = (float) n / count;
            Motion.ProgressTrack track = new Motion.ProgressTrack(u, prior, progress, false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, u.dp(6), 1f);
            p.setMargins(u.dp(10), 0, u.dp(12), 0);
            line.addView(track, p);
            TextView num = u.text(n + " / " + count, 13.5f, u.muted, true);
            num.setFontFeatureSettings("tnum");
            u.pad(num, 0, 0, 10, 0);
            line.addView(num);
            if ("apply".equals(activeGoal()) && past < 0 && t.grade < 0 && !t.open) {
                TextView timer = u.text("00:00", 12.5f, u.blue, true);
                timer.setFontFeatureSettings("tnum");
                Liquid.installBadge(u, timer, u.blue, 11);
                u.pad(timer, 8, 3, 8, 3);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(WRAP, WRAP);
                tlp.rightMargin = u.dp(8);
                line.addView(timer, tlp);
                final Runnable[] tickHolder = new Runnable[1];
                tickHolder[0] = new Runnable() {
                    @Override public void run() {
                        if (!timer.isAttachedToWindow() || past >= 0 || current() != t || t.grade >= 0 || t.open) return;
                        long extra = (timedTurn == t && active) ? Math.max(0L, SystemClock.elapsedRealtime() - startedAt) : 0L;
                        long sec = Math.max(0L, (t.thinkingMs + extra) / 1000L);
                        timer.setText(String.format(java.util.Locale.US, "%02d:%02d", sec / 60L, sec % 60L));
                        timer.postDelayed(this, 1000L);
                    }
                };
                timer.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {
                        v.removeCallbacks(tickHolder[0]);
                        v.post(tickHolder[0]);
                    }
                    @Override public void onViewDetachedFromWindow(View v) {
                        v.removeCallbacks(tickHolder[0]);
                    }
                });
                if (timer.isAttachedToWindow()) timer.post(tickHolder[0]);
            }
            if (past >= 0 || t.grade < 0)
                line.addView(navIcon(u, "right", past >= 0 ? "下题" : "跳过", (past >= 0 || queue.size() > 1 || t.grade >= 0) ? () -> move(1) : null));
            container.addView(line, MATCH, WRAP);
        }

        private TextView paragraph(LinearLayout parent, String text, int sp, int color, boolean bold, int before) {
            if (before > 0) parent.addView(u.gap(before));
            TextView v = u.text(text, sp, color, bold);
            v.setLineSpacing(u.dp(sp >= 17 ? 5 : 3), 1f);
            v.setTextIsSelectable(false);
            v.setLongClickable(false);
            parent.addView(v, MATCH, WRAP);
            return v;
        }

        private String join(String... parts) {
            List<String> result = new ArrayList<>();
            for (String s : parts) if (!s.isEmpty()) result.add(s);
            return TextUtils.join("  ·  ", result);
        }

        private TextView centered(LinearLayout parent, String s, int sp, int color, boolean bold, int gap) {
            TextView text = paragraph(parent, s, sp, color, bold, gap);
            text.setGravity(Gravity.CENTER);
            return text;
        }

        // Term prompts and teacher text share one fixed-height paper on short answers.
        // Long definitions or large system fonts grow the paper and scroll naturally.
        private void term(LinearLayout card, Turn t, JSONObject q) {
            LinearLayout bar = u.row();
            bar.setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout exit = backCircle(u, "返回练习", () -> a.endPractice(false));
            bar.addView(exit, u.dp(36), u.dp(36));
            String purpose = t.repeat ? "再练一次" : title;
            if (("今日复习".equals(purpose) || "今日练习".equals(purpose)) && a.plan() != null) {
                JSONArray tasks = a.plan().optJSONArray("items");
                if (tasks != null) for (int i = 0; i < tasks.length(); i++) {
                    JSONObject item = tasks.optJSONObject(i);
                    if (item != null && t.id.equals(item.optString("id"))) {
                        purpose = item.optString("why", title);
                        break;
                    }
                }
            }
            TextView label = u.text("名词解释".equals(purpose) ? purpose : "名词解释 · " + purpose, 14, u.ink, true);
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.END);
            u.pad(label, 8, 0, 0, 0);
            bar.addView(label, weight());
            header.addView(bar, MATCH, u.dp(46));

            progressRow(card, t);
            card.addView(u.gap(6));
            u.rule(card, 0);
            LinearLayout tags = u.row();
            int ch = q.optInt("ch", 1);
            JSONArray topics = a.bank.optJSONArray("topics");
            String chapter = Planner.chapterLabel(ch, topics == null ? "" : topics.optString(ch-1), "  ·  ");
            if (q.optBoolean("key")) {
                JSONObject exam = a.bank.optJSONObject("exam");
                chapter += exam != null && exam.has("stars") ? "  ★ 红星" : "  ★ 重点";
            }
            TextView chapterLabel = u.text(chapter, 13, u.muted, false);
            if (q.optBoolean("key")) {
                SpannableStringBuilder highlighted = new SpannableStringBuilder(chapter);
                highlighted.setSpan(new android.text.style.ForegroundColorSpan(u.amber),
                        chapter.lastIndexOf('★'), chapter.length(), 33);
                chapterLabel.setText(highlighted);
            }
            chapterLabel.setMaxLines(2);
            chapterLabel.setEllipsize(TextUtils.TruncateAt.END);
            tags.addView(chapterLabel, weight());
            tags.setMinimumHeight(u.dp(42));
            card.addView(tags, MATCH, WRAP);

            LinearLayout body = u.col();
            body.setGravity(Gravity.CENTER);
            body.setClipChildren(false);
            u.pad(body, 0, 18, 0, 18);
            // The spacers divide only the surplus from fillViewport. The text itself
            // is always measured at its intrinsic height, even in a long definition.
            card.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
            card.addView(body, MATCH, WRAP);
            card.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
            termTitle = u.col();
            termTitle.setClipChildren(false);
            termTitle.setGravity(Gravity.CENTER_HORIZONTAL);
            body.addView(termTitle, MATCH, WRAP);
            String source = q.optString("sourceType");
            String origin = join(source, q.optString("context"), q.optString("ref"));
            if (!origin.isEmpty()) centered(termTitle, origin, 13, u.muted, false, 0);
            addLeechBadge(termTitle, q, true);
            String stem = q.optString("stem");
            if (!stem.isEmpty()) {
                TextView stemTv = centered(termTitle, stem, 15, u.muted, false, 8);
                TermSheet.annotateText(a, stemTv, q, t.open, null);
            }
            photos(termTitle, q, true);
            promptView = centered(termTitle, q.optString("q"), t.open ? 21 : 26, u.ink, true, 16);
            termDetail = u.col();
            detailSection = termDetail;
            termDetail.setGravity(Gravity.CENTER_HORIZONTAL);
            body.addView(termDetail, MATCH, WRAP);
            body = termDetail;

            if (!t.open) {
                boolean applyMode = "apply".equals(activeGoal());
                String manualHint = q.optString("hint").trim();
                String answerText = q.optString("a").trim();
                String cue = !manualHint.isEmpty() ? manualHint
                        : (!applyMode && answerText.length() >= 28 ? autoScaffold(answerText) : "");
                if (!cue.isEmpty()) {
                    body.addView(hintPill(u, t.hint, () -> {
                        t.hint = !t.hint;
                        if (t.hint) t.usedHint = true;
                        show(0);
                        cascadeIn(u, face.detailSection, 6, 220, 24, 0);
                    }));
                    if (t.hint) {
                        TextView cueView = u.text(cue, 15, u.muted, false);
                        cueView.setLineSpacing(u.dp(4), 1f);
                        cueView.setGravity(Gravity.CENTER_HORIZONTAL);
                        cueView.setBackground(u.well(14));
                        u.pad(cueView, 14, 10, 14, 10);
                        body.addView(u.gap(8));
                        body.addView(cueView, MATCH, WRAP);
                    }
                }
                TextView reveal = u.clearButton("查看答案", () -> flip(t, true));
                reveal.setMinHeight(u.dp(52));
                reveal.setTextSize(17);
                actions.add(reveal, reveal, false);
                footer.addView(reveal, MATCH, WRAP);
                return;
            }

            answerView = paragraph(body, q.optString("a"), 17, u.ink, false, 20);
            answerView.setLineSpacing(0, 1.64f);
            TermSheet.annotateText(a, answerView, q, true, null);
            String tip = q.optString("tip");
            if (!tip.isEmpty() && !stem.replaceAll("\\s+", "").contains(tip.replaceAll("\\s+", ""))) {
                TextView tipTv = paragraph(body, tip, 15, u.muted, false, 12);
                TermSheet.annotateText(a, tipTv, q, true, null);
            }
            if (!q.optString("note").isEmpty()) {
                paragraph(body, q.optString("noteTitle", "核对说明"), 15, u.amber, true, 18);
                paragraph(body, q.optString("note"), 15, u.muted, false, 5);
            }
            List<View> answerPhotos = new ArrayList<>();
            List<String> photos = a.files.photoIds(q, false);
            if (!photos.isEmpty() && photos.size() <= 2 && "photos".equals(a.bank.optString("photoSet"))) {
                for (String id : photos) {
                    answerPhotos.add(photoPill(u, photos.size() > 1 ? "P" + id : null, "原图 P" + id, () -> {
                        JSONObject gallery = new JSONObject();
                        JSONArray order = new JSONArray().put(id);
                        for (String other : photos) if (!id.equals(other)) order.put(other);
                        MainActivity.set(gallery, "pages", order);
                        a.photos(gallery, false);
                    }));
                }
            } else if (a.hasPhotos(q, false)) {
                answerPhotos.add(photoPill(u, null, "查看参考原图", () -> a.photos(q, false)));
            }
            addAnswerToolsAndNote(body, t, q, false, answerPhotos);
            addSiblingCompare(body, t, q);
            View cover = coverButton(u, "遮住答案", () -> flip(t, false));
            footer.addView(cover, coverParams(u, 8));
            ratings(t);
        }

        private View emotion(int rating, int color) {
            return new View(a) {
                final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
                final android.graphics.Path mouth = new android.graphics.Path();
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
                    c.scale(getWidth()/24f, getHeight()/24f);
                    c.drawCircle(12, 12, 9, pen);
                    c.drawLine(8, 10, 8.5f, 10, pen);
                    c.drawLine(15, 10, 15.5f, 10, pen);
                    c.drawPath(mouth, pen);
                }
            };
        }

        private void question(LinearLayout card, Turn t, JSONObject q) {
            String type = Planner.kind(q);
            boolean cloze = "cloze".equals(type), term = "terms".equals(type), math = "math".equals(type);
            boolean quiz = q.optJSONArray("options") != null, review = past >= 0;
            boolean open = review ? reviewOpen : t.open;
            int ch = q.optInt("ch", 1);
            JSONArray topics = a.bank.optJSONArray("topics");
            String topic = topics != null ? topics.optString(ch - 1) : "";
            String label = join(Planner.label(type), t.repeat ? "再练一次" : "", q.optBoolean("key") ? "重点" : "");
            paragraph(card, label, 14, u.blue, true, 0);
            String origin = join(topic, q.optString("context"), q.optString("sourceType"), term ? q.optString("ref") : "");
            if (!origin.isEmpty()) paragraph(card, origin, 13, u.muted, false, 5);
            addLeechBadge(card, q, false);
            Runnable reviewLongPress = review ? () -> openReviewRegradeSheet(t) : null;
            if (review) {
                card.setLongClickable(true);
                card.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    openReviewRegradeSheet(t);
                    return true;
                });
            }
            String stem = q.optString("stem");
            if (!stem.isEmpty()) {
                TextView stemTv = paragraph(card, stem, 16, u.ink, false, 18);
                TermSheet.annotateText(a, stemTv, q, open, reviewLongPress);
                card.addView(u.gap(13));u.rule(card,0);
            }
            photos(card, q, true);
            String prompt = q.optString("q");
            if (cloze) cloze(card, prompt, t, open, review);
            else {
                promptView = paragraph(card, prompt, term && prompt.length() < 22 ? 26 : prompt.length() < 75 ? 20 : 18, u.ink, true, 16);
                if (!term || open) TermSheet.annotateText(a, promptView, q, open, reviewLongPress);
            }
            if (quiz) choices(card, q, t, open, review);
            detailSection = u.col();
            card.addView(detailSection, MATCH, WRAP);
            if (open) {
                String answer = quiz ? q.optString("why") : cloze ? "" : q.optString("a");
                if (!answer.isEmpty()) {
                    paragraph(detailSection, math ? "解题步骤" : quiz ? "解析" : "参考答案", 14, u.blue, true, 22);
                    answerView = paragraph(detailSection, answer, math || quiz ? 17 : 19, u.ink, false, 6);
                    TermSheet.annotateText(a, answerView, q, true, reviewLongPress);
                }
                String tip = q.optString("tip");
                if (!tip.isEmpty() && !stem.replaceAll("\\s+", "").contains(tip.replaceAll("\\s+", ""))) {
                    TextView tipTv = paragraph(detailSection, tip, 15, u.muted, false, 16);
                    TermSheet.annotateText(a, tipTv, q, true, reviewLongPress);
                }
                if (!term && !q.optString("ref").isEmpty()) paragraph(detailSection, q.optString("ref"), 13, u.muted, false, 14);
                if (!q.optString("note").isEmpty()) {
                    paragraph(detailSection, q.optString("noteTitle", "核对说明"), 15, u.amber, true, 18);
                    paragraph(detailSection, q.optString("note"), 15, u.muted, false, 5);
                }
                List<View> answerPhotos = new ArrayList<>();
                if (a.hasPhotos(q, false)) {
                    answerPhotos.add(photoPill(u, null, "查看参考原图", () -> a.photos(q, false)));
                }
                addAnswerToolsAndNote(detailSection, t, q, review, answerPhotos);
                addSiblingCompare(detailSection, t, q);
            } else if (!review) {
                boolean applyMode = "apply".equals(activeGoal());
                String manualHint = q.optString("hint").trim();
                String answerText = q.optString("a").trim();
                String cue = "";
                if (!manualHint.isEmpty()) {
                    cue = manualHint;
                } else if (math) {
                    cue = mathFirstStep(answerText);
                } else if (!applyMode && ("cards".equals(type) || "terms".equals(type)) && answerText.length() >= 28) {
                    cue = autoScaffold(answerText);
                }
                if (!cue.isEmpty()) {
                    View hintBtn = hintPill(u, t.hint, () -> {
                        int oldH = card.getHeight();
                        t.hint = !t.hint;
                        if (t.hint) t.usedHint = true;
                        show(0);
                        morphCardHeight(face.card, oldH);
                        cascadeIn(u, face.detailSection, 6, 220, 24, 0);
                    });
                    ((LinearLayout.LayoutParams) hintBtn.getLayoutParams()).gravity = Gravity.START;
                    detailSection.addView(hintBtn);
                    if (t.hint) {
                        TextView cueView = u.text(cue, 15, u.muted, false);
                        cueView.setLineSpacing(u.dp(4), 1f);
                        cueView.setBackground(u.well(14));
                        u.pad(cueView, 14, 10, 14, 10);
                        detailSection.addView(u.gap(8));
                        detailSection.addView(cueView, MATCH, WRAP);
                    }
                }
            }
            if (review) {
                String grade = t.grade < 0 ? "已跳过" : quiz ? (t.grade == 2 ? "答对了" : t.grade == 1 ? "有点模糊" : "答错了") : RATINGS[t.grade];
                int gColor = t.grade == 2 ? u.green : t.grade == 0 ? u.red : t.grade == 1 ? u.amber : u.muted;
                LinearLayout badgeRow = u.row();
                badgeRow.setGravity(Gravity.CENTER_VERTICAL);
                TextView gChip = u.text(grade, 12.5f, gColor, true);
                Liquid.installBadge(u, gChip, gColor == u.muted ? 0 : gColor, 12);
                u.pad(gChip, 10, 4, 10, 4);
                badgeRow.addView(gChip);
                badgeRow.addView(u.space(8));
                badgeRow.addView(u.text("长按重评", 12.5f, u.muted, false));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP, WRAP);
                blp.topMargin = u.dp(16);
                card.addView(badgeRow, blp);
                footer.addView(reviewFooterBar(u, actions, open, () -> flip(t, !open), Practice.this::back), MATCH, WRAP);
            } else if (quiz) {
                if (t.grade >= 0) verdict(q, t);
            } else if (open) {
                View coverBtn = coverButton(u, cloze ? "全部遮住" : "遮住答案", () -> flip(t, false));
                footer.addView(coverBtn, coverParams(u, 8));
                ratings(t);
            } else {
                if (cloze && !t.shown.isEmpty()) {
                    View coverBtn = coverButton(u, "全部遮住", () -> flip(t, false));
                    footer.addView(coverBtn, coverParams(u, 8));
                }
                TextView reveal = u.clearButton(cloze ? "核对全部" : math ? "核对步骤" : "查看答案", () -> flip(t, true));
                reveal.setMinHeight(u.dp(52));
                actions.add(reveal, reveal, false);
                footer.addView(reveal, MATCH, WRAP);
            }
        }

        private void photos(LinearLayout card, JSONObject q, boolean question) {
            if (!a.hasPhotos(q, question)) return;
            View photo = photoPill(u, null, question ? "查看题图" : "查看参考原图", () -> a.photos(q, question));
            card.addView(u.gap(10));
            card.addView(photo);
        }

        private void cloze(LinearLayout card, String source, Turn t, boolean open, boolean review) {
            Set<Integer> shown = review ? reviewGaps : t.shown;
            card.addView(u.gap(10));
            promptView = new ClozeText(u, source, open, shown, slot -> {
                if (face != this || current() != t || SystemClock.uptimeMillis() < turningUntil) return;
                ClozeText previous = (ClozeText) promptView;
                int count = previous.slotCount();
                if (open) {
                    // Convert the all-open state back to per-slot visibility.
                    if (review) Practice.this.reviewOpen = false;
                    else t.open = false;
                    for (int i = 1; i <= count; ++i) shown.add(i);
                }
                if (shown.remove(slot)) {
                    if (!review) t.usedHint = true;
                } else {
                    if (shown.size() == count - 1) {
                        // Same check, answer notes and double-tap guard as the footer.
                        // Only the user's subsequent rating may affect the schedule.
                        flip(t, true, true);
                        return;
                    }
                    shown.add(slot);
                }
                int oldCardHeight = card.getHeight();
                GhostOverlay ghost = open ? GhostOverlay.capture(card, detailSection, u.density) : null;
                show(0);
                ((ClozeText) face.promptView).transitionFrom(previous);
                if (ghost != null) ghost.playOn(face.card, -6f);
                morphCardHeight(face.card, oldCardHeight);
            });
            card.addView(promptView, MATCH, WRAP);
            if (!open && !review) clozeHint = paragraph(card, "点数字揭晓，再点答案遮住", 13, u.muted, false, 7);
        }

        private void choices(LinearLayout card, JSONObject q, Turn t, boolean open, boolean review) {
            optionGroup = u.col();
            card.addView(optionGroup, MATCH, WRAP);
            JSONArray options = q.optJSONArray("options");
            int answer = q.optInt("answer");
            int[] order = optionOrder(q, t, review);
            for (int i = 0; i < order.length; i++) {
                final int orig = order[i];
                boolean correct = open && orig == answer, wrong = open && orig == t.pick && !correct;
                int ink = correct ? u.green : wrong ? u.red : u.ink;
                int glassTint = correct ? (u.dark ? 0xff3be296 : 0xff14b866)
                        : wrong ? (u.dark ? 0xffff6c76 : 0xffe83e48) : 0;
                LinearLayout row = u.row();
                row.setMinimumHeight(u.dp(52));
                if (!review && t.grade < 0) {
                    Liquid.installAccent(u, row, 0, 22, () -> grade(t, orig == answer ? 2 : 0, orig, row));
                } else if (correct || wrong) {
                    Liquid.installAccent(u, row, glassTint, 22, null);
                } else {
                    Liquid.installAccent(u, row, 0, 22, null);
                    if (open) row.setAlpha(.58f);
                }
                u.pad(row, 13, 10, 13, 10);
                String letter = String.valueOf((char)('A' + i));
                int badgeText = (correct || wrong) && u.dark ? u.mix(ink, Color.WHITE, .36f)
                        : (correct || wrong ? ink : (u.dark ? u.muted : 0xff235284));
                TextView badge = u.text(letter, 14, badgeText, true);
                badge.setGravity(Gravity.CENTER);
                if (u.glass) {
                    android.graphics.drawable.GradientDrawable chipBg = new android.graphics.drawable.GradientDrawable();
                    chipBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                    if (correct || wrong) {
                        chipBg.setColor(Ui.alpha(glassTint, u.dark ? 38 : 30));
                        chipBg.setStroke(Math.max(1, u.dp(1f)),
                                Ui.alpha(u.mix(glassTint, Color.WHITE, u.dark ? .46f : .26f), u.dark ? 185 : 156));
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
                if (orig == t.pick) pickedRow = row;
                if (correct || wrong) {
                    View mark = u.icon(correct ? "check" : "close", ink, 19);
                    mark.setContentDescription(correct ? "正确答案" : "你的错选");
                    row.addView(mark);
                    if (correct) { correctRow = row; correctMark = mark; }
                }
                optionGroup.addView(u.gap(i == 0 ? 20 : 10));
                optionGroup.addView(row, MATCH, WRAP);
            }
        }

        private void verdict(JSONObject q, Turn t) {
            if (t.grade == 2 && !t.hesitant) {
                TextView unsure = link("有点犹豫 / 蒙对的？标为模糊", () -> {
                    if (past >= 0 || current() != t || t.grade != 2 || t.hesitant) return;
                    t.hesitant = true;
                    t.grade = 1;
                    if (t.repeats == 0) queue.add(Math.min(7, queue.size()), new Turn(t.id, 1));
                    a.regrade(t.id, parsePrior(t.priorRecord), parsePrior(t.priorWrong), 1);
                    show(0);
                });
                unsure.setTextSize(13);
                unsure.setMinHeight(u.dp(34));
                footer.addView(unsure, MATCH, WRAP);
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
            String letter = String.valueOf((char)('A' + displayIdx));
            String label = t.hesitant ? "已标为模糊 · 稍后复测" : right ? "答对了" : "正确答案  " + letter;
            if ("apply".equals(activeGoal()) && t.elapsedSec > 0) {
                int exp = Planner.cost(q, a.state.optJSONObject("timing"), a.records().has(t.id));
                String pace = t.elapsedSec <= Math.max(4, Math.round(exp * 0.55)) ? " · 流畅"
                        : t.elapsedSec >= Math.max(18, Math.round(exp * 1.45)) ? " · 偏慢" : "";
                label += "  ·  " + t.elapsedSec + "秒" + pace;
            }
            int color = t.hesitant ? u.amber : right ? u.green : u.red;
            TextView result = u.text(label, t.hesitant ? 15 : 17, color, true);
            verdictLabel = result;
            result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            u.pad(result, 8, 0, 4, 0);
            bar.addView(result, weight());
            boolean lastCard = queue.size() == 1;
            View next = nextArrowButton(u, lastCard, lastCard ? "查看小结" : "下一题", () -> {
                if (past < 0 && current() == t) move(1);
            });
            bar.setClipChildren(false);
            actions.add(next, next, true);
            bar.addView(next, new LinearLayout.LayoutParams(0, u.dp(50), nextArrowWeight(u)));
            footer.addView(bar, MATCH, WRAP);
        }

        private void addLeechBadge(LinearLayout parent, JSONObject q, boolean center) {
            JSONObject r = a.records().optJSONObject(q.optString("id"));
            if (r == null) return;
            String badgeText = null;
            if (Planner.leech(r)) {
                badgeText = "易忘 · 已错 " + r.optInt("misses") + " 次";
            } else if ("exam".equals(activeGoal())) {
                long examMs = activeExamStartMs();
                if (examMs > 0L && Planner.expectedRetention(r, examMs) < 0.85) {
                    badgeText = "考前易忘";
                }
            }
            if (badgeText == null) return;
            TextView pill = u.text(badgeText, 12, u.amber, true);
            Liquid.installBadge(u, pill, u.amber, 14);
            u.pad(pill, 11, 4, 11, 4);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.topMargin = u.dp(8);
            if (center) lp.gravity = Gravity.CENTER_HORIZONTAL;
            parent.addView(pill, lp);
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
                        show(0);
                    })
                    .setNegativeButton("取消", null);
            if (!existing.isEmpty()) {
                sheet.setNeutralButton("清除", (d, w) -> {
                    a.setNote(id, "");
                    show(0);
                });
            }
            sheet.show();
        }

        private void addAnswerToolsAndNote(LinearLayout parent, Turn t, JSONObject q, boolean review, List<View> answerPhotos) {
            String saved = a.note(q.optString("id"));
            boolean leech = Planner.leech(a.records().optJSONObject(q.optString("id")));
            boolean highlight = leech || t.grade == 0 || t.grade == 1;
            if (!saved.isEmpty()) {
                addRightTools(u, parent, answerPhotos, null);
                LinearLayout box = u.col();
                box.setBackground(u.well(16, u.blue));
                u.pad(box, 14, 11, 10, 12);
                LinearLayout head = u.row();
                TextView titleView = u.text("我的助记", 13, u.blue, true);
                u.weight(head, titleView);
                View edit = noteIconButton(u, u.blue, true, "编辑助记", () -> openNoteEditor(q));
                head.addView(edit);
                box.addView(head, MATCH, WRAP);
                paragraph(box, saved, 15, u.ink, false, 4);
                parent.addView(u.gap(14));
                parent.addView(box, MATCH, WRAP);
            } else {
                View noteBtn = review ? null : noteIconButton(u, highlight ? u.amber : 0, false,
                        highlight ? "易忘题 · 写助记" : "写助记", () -> openNoteEditor(q));
                addRightTools(u, parent, answerPhotos, noteBtn);
            }
        }

        private void addSiblingCompare(LinearLayout parent, Turn t, JSONObject q) {
            List<JSONObject> sibs = a.siblings(q);
            if (sibs.isEmpty()) return;
            boolean highlight = t.grade == 0 || t.grade == 1 || Planner.leech(a.records().optJSONObject(q.optString("id")));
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
                    String meta = join(Planner.label(kind), sq.optString("ref"));
                    list.addView(u.text(meta, 12, u.blue, true));
                    String prompt = sq.optString("q");
                    if ("cloze".equals(kind)) {
                        prompt = GAP_TOKEN.matcher(prompt).replaceAll("「$1」");
                    }
                    TextView qv = u.text(prompt, 14, u.ink, true);
                    qv.setLineSpacing(u.dp(2), 1f);
                    list.addView(u.gap(4));
                    list.addView(qv, MATCH, WRAP);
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
                        list.addView(av, MATCH, WRAP);
                    }
                    if (i < sibs.size() - 1) list.addView(u.gap(10));
                }
                fold.addView(list, MATCH, WRAP);
            };
            Liquid.installGhost(u, head, 15, 2, 2, () -> {
                populate.run();
                fold.toggle();
                if (u.glass && ValueAnimator.areAnimatorsEnabled())
                    arrow.animate().rotation(fold.open ? 90 : 0)
                            .setInterpolator(new PathInterpolator(.2f, .69f, .23f, 1))
                            .setDuration(202).start();
                else arrow.setRotation(fold.open ? 90 : 0);
            });
            box.addView(head, MATCH, WRAP);
            box.addView(fold, MATCH, WRAP);
            parent.addView(u.gap(12));
            parent.addView(box, MATCH, WRAP);
        }

        private void ratings(Turn t) {
            if (t.usedHint && past < 0) {
                TextView notice = u.text("已参考提示或半揭晓 · 记住了也会提前复测", 12, u.muted, false);
                notice.setGravity(Gravity.CENTER);
                u.pad(notice, 0, 0, 0, 6);
                footer.addView(notice, MATCH, WRAP);
            }
            int accent = u.mix(u.muted, u.ink, u.dark ? .36f : .26f);
            View[] faces = new View[RATINGS.length];
            for (int i = 0; i < faces.length; i++) faces[i] = emotion(i, accent);
            final RatingBar[] barRef = new RatingBar[1];
            barRef[0] = new RatingBar(u, actions, RATINGS, faces, rating -> {
                if (t.open) grade(t, rating, -1,
                        barRef[0] == null ? Float.NaN : barRef[0].lastTapX(),
                        barRef[0] == null ? Float.NaN : barRef[0].lastTapY());
            });
            ratingGroup = barRef[0];
            footer.addView(ratingGroup, MATCH, WRAP);
        }

        private void summary(LinearLayout card) {
            Map<String, Integer> last = new LinkedHashMap<>();
            for (Turn t : trail) if (t.grade >= 0) last.put(t.id, t.grade);
            List<String> weak = new ArrayList<>();
            for (String id : last.keySet()) if (last.get(id) < 2) weak.add(id);
            int known = last.size() - weak.size();
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            summaryMark = new CompletionMark(u);
            card.addView(summaryMark, MATCH, u.dp(132));
            paragraph(card, "本轮完成", 25, u.ink, true, 0).setGravity(Gravity.CENTER);
            String summary = "共 " + last.size() + " 题，答对或记住了 " + known + " 题";
            paragraph(card, summary, 16, u.muted, false, 8).setGravity(Gravity.CENTER);
            String g = activeGoal();
            String modeNote;
            if ("exam".equals(g)) {
                JSONObject st = Planner.stage(a.bank, a.profile(), a.today());
                long left = st.isNull("left") ? 0L : Math.max(0L, st.optLong("left", 0L));
                int pct = (int) Math.round(Planner.targetRetention("exam", left) * 100.0);
                modeNote = "考前冲刺 · 距考试 " + left + " 天（重点留存目标 " + pct + "%）";
            } else if ("apply".equals(g)) {
                int acc = last.isEmpty() ? 0 : (int) Math.round(known * 100.0 / last.size());
                int timeSum = 0, timeCnt = 0;
                for (Turn tr : trail) {
                    if (tr.grade >= 0 && tr.elapsedSec > 0) { timeSum += tr.elapsedSec; timeCnt++; }
                }
                modeNote = timeCnt > 0
                        ? "解题训练 · 正确率 " + acc + "% · 平均用时 " + Math.round((float) timeSum / timeCnt) + " 秒/题"
                        : "解题训练 · 正确率 " + acc + "%";
            } else {
                modeNote = "长期记忆 · 已同步更新 FSRS 记忆间隔";
            }
            paragraph(card, modeNote, 13, u.blue, false, 6).setGravity(Gravity.CENTER);
            card.addView(u.gap(24));
            if (!trail.isEmpty()) card.addView(link("回看本轮", () -> move(-1)));
            List<String> retry = weak.isEmpty() ? new ArrayList<>(ids) : weak;
            if (!retry.isEmpty()) {
                String label = weak.isEmpty() ? "再练一遍" : "重练薄弱的 " + weak.size() + " 题";
                footer.addView(u.button(label, false, () -> { start(retry); show(1); }), MATCH, WRAP);
                footer.addView(u.gap(10));
            }
            footer.addView(u.clearButton("完成", () -> a.endPractice(true)), MATCH, WRAP);
        }
    }

    /** Luminous emerald glass wave sweeping across a correctly chosen option pill. */
    private static final class OptionRipple extends Drawable implements View.OnAttachStateChangeListener {
        private final View host;
        private final float radius, dp;
        private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix mat = new Matrix();
        private final LinearGradient grad;
        private final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        private float progress;

        static void launch(View row, Ui ui) {
            if (!ui.glass || !ValueAnimator.areAnimatorsEnabled()) return;
            row.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                     int ol, int ot, int or, int ob) {
                    v.removeOnLayoutChangeListener(this);
                    if (r > l && b > t && v.isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled())
                        new OptionRipple(v, ui);
                }
            });
        }

        private OptionRipple(View row, Ui ui) {
            host = row;
            dp = ui.density;
            radius = ui.dp(15);
            int hot = ui.dark ? 0x9cb8ffe0 : 0x862ce08a;
            int core = ui.dark ? 0x764ce89f : 0x6c1cd078;
            int edge = ui.dark ? 0x004ce89f : 0x001cd078;
            grad = new LinearGradient(0, 0, 1, 0, new int[]{edge, core, hot, core, edge},
                    new float[]{0f, .28f, .52f, .76f, 1f}, Shader.TileMode.CLAMP);
            sweepPaint.setShader(grad);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setColor(ui.dark ? 0xff9affd0 : 0xff14cc74);
            rimPaint.setStrokeWidth(Math.max(1f, dp * 1.75f));
            setBounds(0, 0, row.getWidth(), row.getHeight());
            row.addOnAttachStateChangeListener(this);
            row.getOverlay().add(this);
            anim.setDuration(460);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(a -> { progress = a.getAnimatedFraction(); invalidateSelf(); });
            anim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) { remove(); }
                @Override public void onAnimationCancel(Animator a) { remove(); }
            });
            anim.start();
        }

        @Override public void draw(Canvas c) {
            int w = getBounds().width(), h = getBounds().height();
            if (w <= 0 || h <= 0) return;
            float t = progress;
            float fade = WindowWave.ramp(t, 0f, .09f) * (1f - WindowWave.ramp(t, .42f, 1f));
            float span = w * .78f;
            float sx = -span + (w + span * 1.85f) * EASE.getInterpolation(t);
            mat.setScale(span, 1f);
            mat.postTranslate(sx, 0f);
            grad.setLocalMatrix(mat);
            sweepPaint.setAlpha(Math.round(255 * fade));
            c.drawRoundRect(0f, 0f, w, h, radius, radius, sweepPaint);
            float rimFade = WindowWave.ramp(t, 0f, .07f) * (1f - WindowWave.ramp(t, .32f, .94f));
            if (rimFade > .004f) {
                rimPaint.setAlpha(Math.round(235 * rimFade));
                float d = rimPaint.getStrokeWidth() * .5f;
                c.drawRoundRect(d, d, w - d, h - d, Math.max(0f, radius - d), Math.max(0f, radius - d), rimPaint);
            }
        }

        private void remove() {
            host.removeOnAttachStateChangeListener(this);
            host.getOverlay().remove(this);
        }

        @Override public void onViewDetachedFromWindow(View v) { anim.cancel(); }
        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
