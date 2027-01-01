package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Dedicated Wrong Book page with 2-streak mastery tracking, auto-remove toggle,
 *  fuzzy filter, smart search, and per-item long-press management. */
final class WrongBook {
    private static final int PAGE = 20;
    private static final int TAB_ACTIVE = 0, TAB_MASTERED = 1, TAB_FUZZY = 2;

    private final MainActivity a;
    private final Ui u;
    private final List<String> topics = new ArrayList<>();
    private final Map<String, SearchEngine.Doc> docCache = new HashMap<>();
    private final List<SearchEngine.Result> results = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable search = this::filter;

    private int tab = TAB_ACTIVE;
    private int chapter;
    private int page;
    private String query = "";
    private boolean hasPartial;

    private LinearLayout list;
    private ScrollView screen;
    private EditText input;
    private TextView chapterLabel;
    private TextView[] tabChips = new TextView[3];

    WrongBook(MainActivity activity) {
        a = activity;
        u = a.u;
        topics.add("全部章节");
        topics.addAll(MainActivity.strings(MainActivity.arr(a.bank, "topics")));
    }

    private SearchEngine.Doc docFor(String id, int order) {
        SearchEngine.Doc cached = docCache.get(id);
        if (cached != null) return cached;
        JSONObject q = a.lookup.get(id);
        if (q == null) return null;
        SearchEngine.Doc doc = Library.buildDoc(a, topics, q, order);
        docCache.put(id, doc);
        return doc;
    }

    View view() {
        handler.removeCallbacks(search);
        LinearLayout content = a.page("错题本");
        content.setFocusableInTouchMode(true);

        content.addView(searchField());
        content.addView(u.gap(12));

        LinearLayout panel = u.card();
        u.pad(panel, 16, 12, 16, 12);

        Switch autoSw = GlassSheet.preference(u, "连续答对 2 次自动移出", a.wrongAutoRemove());
        autoSw.setOnCheckedChangeListener((btn, checked) -> {
            int pruned = a.setWrongAutoRemove(checked);
            if (checked && pruned > 0) {
                a.toast("已开启自动移出，已清理 " + pruned + " 道已掌握错题");
            }
            if (u.glass && ValueAnimator.areAnimatorsEnabled()) {
                FrameLight.illuminate(autoSw, u, true, EdgeBeam.BLUE);
            }
            page = 0;
            filter();
        });
        panel.addView(autoSw, MATCH_PARENT, WRAP_CONTENT);
        panel.addView(u.gap(6));
        u.rule(panel, 0);
        panel.addView(u.gap(10));

        LinearLayout chipRow = u.row();
        chipRow.setClipChildren(false);
        chipRow.setClipToPadding(false);
        String[] names = {"待消灭", "已掌握", "含模糊"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            if (i > 0) chipRow.addView(u.space(8));
            TextView chip = u.chip(names[i], i == tab ? u.blue : 0, () -> {
                if (tab == idx) return;
                tab = idx;
                page = 0;
                filter();
                if (u.glass && ValueAnimator.areAnimatorsEnabled()) {
                    FrameLight.illuminate(tabChips[idx], u, true, EdgeBeam.BLUE);
                }
            });
            chip.setSingleLine(true);
            tabChips[i] = chip;
            chipRow.addView(chip, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        }
        panel.addView(chipRow, MATCH_PARENT, WRAP_CONTENT);
        panel.addView(u.gap(10));

        LinearLayout chapterPill = u.row();
        chapterPill.setMinimumHeight(u.dp(40));
        chapterLabel = u.text(topics.get(chapter), 14, u.ink, false);
        chapterLabel.setSingleLine(true);
        chapterLabel.setEllipsize(TextUtils.TruncateAt.END);
        u.weight(chapterPill, chapterLabel);
        chapterPill.addView(u.icon("chevronDown", u.muted, 14));
        Liquid.installAccent(u, chapterPill, 0, 16, () -> {
            dismissInput();
            new GlassSheet(a).setTitle("章节筛选")
                    .setSingleChoiceItems(topics.toArray(new String[0]), chapter, (dlg, i) -> {
                        chapter = i;
                        page = 0;
                        dlg.dismiss();
                        filter();
                        if (i != 0 && u.glass && ValueAnimator.areAnimatorsEnabled()) {
                            FrameLight.illuminate(chapterPill, u, true, EdgeBeam.BLUE);
                        }
                    }).setNegativeButton("取消", null).show();
        });
        u.pad(chapterPill, 14, 0, 12, 0);
        panel.addView(chapterPill, MATCH_PARENT, WRAP_CONTENT);

        content.addView(panel);

        list = u.col();
        content.addView(list);

        View host = a.pageScroll(content);
        screen = MainActivity.scrollerOf(host);
        content.requestFocus();
        filter();
        return host;
    }

    private LinearLayout searchField() {
        Ui.SearchBox box = u.searchBox(a, query, "搜索错题题干、考点或解析", value -> {
            query = value;
            page = 0;
            handler.removeCallbacks(search);
            handler.postDelayed(search, query.isEmpty() ? 0 : 120);
        }, () -> {
            dismissInput();
            filter();
        });
        input = box.input;
        input.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { handler.removeCallbacks(search); }
        });
        return box.root;
    }

    private void dismissInput() {
        a.hideKeyboard();
        if (input != null) input.clearFocus();
    }

    private void styleChip(TextView chip, String text, boolean active) {
        chip.setText(text);
        chip.setTextColor(active ? u.blue : u.muted);
        chip.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        if (u.glass) {
            Liquid.setAccent(u, chip, active ? u.blue : 0, 15);
            u.pad(chip, 8, 6, 8, 6);
        } else {
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(u.dp(15));
            bg.setColor(active ? u.soft : u.bg);
            if (active) bg.setStroke(Math.max(1, u.dp(1)), u.blue);
            chip.setBackground(bg);
            u.pad(chip, 8, 6, 8, 6);
        }
    }

    private void styleChapter(boolean active) {
        chapterLabel.setText(topics.get(chapter));
        chapterLabel.setTextColor(active ? u.blue : u.ink);
        chapterLabel.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        View parent = (View) chapterLabel.getParent();
        Liquid.setAccent(u, parent, active ? u.blue : 0, 16);
        u.pad(parent, 14, 0, 12, 0);
    }

    private void filter() {
        handler.removeCallbacks(search);
        List<String> activeIds = Planner.wrongIds(a.state, a.lookup.keySet(), false, false);
        List<String> masteredIds = Planner.wrongIds(a.state, a.lookup.keySet(), true, false);
        List<String> fuzzyIds = Planner.wrongIds(a.state, a.lookup.keySet(), false, true);

        styleChip(tabChips[TAB_ACTIVE], "待消灭 " + activeIds.size(), tab == TAB_ACTIVE);
        styleChip(tabChips[TAB_MASTERED], "已掌握 " + masteredIds.size(), tab == TAB_MASTERED);
        styleChip(tabChips[TAB_FUZZY], "含模糊 " + fuzzyIds.size(), tab == TAB_FUZZY);
        styleChapter(chapter != 0);

        List<String> source = tab == TAB_MASTERED ? masteredIds : tab == TAB_FUZZY ? fuzzyIds : activeIds;
        List<SearchEngine.Doc> pool = new ArrayList<>();
        int order = 0;
        for (String id : source) {
            JSONObject q = a.lookup.get(id);
            if (q == null) continue;
            if (chapter != 0 && q.optInt("ch") != chapter) continue;
            SearchEngine.Doc doc = docFor(id, order++);
            if (doc != null) pool.add(doc);
        }

        results.clear();
        results.addAll(SearchEngine.search(pool, query));
        hasPartial = false;
        for (SearchEngine.Result r : results) {
            if (r.partial) { hasPartial = true; break; }
        }
        render(masteredIds.size());
    }

    private void render(int totalMastered) {
        list.removeAllViews();
        list.addView(u.gap(12));
        int total = results.size();
        boolean searching = !query.trim().isEmpty();

        if (total == 0) {
            LinearLayout empty = u.card();
            String title;
            String body;
            if (searching || chapter != 0) {
                title = "没有匹配的错题";
                body = "换个关键词，或清除章节筛选后再看看。";
            } else if (tab == TAB_MASTERED) {
                title = "暂无已掌握错题";
                body = a.wrongAutoRemove()
                        ? "当前已开启「连续答对 2 次自动移出」，答对达标后会直接移出。"
                        : "同一错题连续答对 2 次后，会出现在这里方便复核。";
            } else if (tab == TAB_FUZZY) {
                title = "暂无错题或模糊题";
                body = "刷题答错或标为模糊的题目会汇总在这里。";
            } else {
                title = "错题已清空";
                body = "目前没有待消灭的错题，继续保持节奏。";
            }
            empty.addView(u.text(title, 17, u.ink, true));
            empty.addView(u.gap(8));
            empty.addView(u.text(body, 15, u.muted, false));
            if (searching || chapter != 0) {
                empty.addView(u.gap(16));
                empty.addView(u.button("清除筛选", false, () -> {
                    chapter = page = 0;
                    if (input != null) input.setText("");
                    dismissInput();
                    filter();
                }));
            }
            list.addView(empty);
            return;
        }

        page = Math.min(page, (total - 1) / PAGE);
        int from = page * PAGE, to = Math.min(from + PAGE, total);

        LinearLayout heading = u.row();
        u.pad(heading, 3, 0, 0, 0);
        String countLabel = "共 " + total + " 题" + (searching ? (hasPartial ? " · 含部分匹配" : " · 按相关度") : "");
        u.weight(heading, u.text(countLabel, 14, u.muted, false));
        if (tab == TAB_MASTERED && totalMastered > 0) {
            heading.addView(u.pill("清理已掌握", () -> new GlassSheet(a)
                    .setTitle("清理已掌握错题")
                    .setMessage("将从错题本移出全部 " + totalMastered + " 道已掌握题目，不会删除学习记录。")
                    .setPositiveButton("清理", (d, w) -> {
                        int n = a.clearMasteredWrong();
                        a.toast("已清理 " + n + " 道已掌握错题");
                        page = 0;
                        filter();
                    })
                    .setNegativeButton("取消", null).show()));
            heading.addView(u.space(8));
        }
        heading.addView(u.pill(tab == TAB_MASTERED ? "复练" : "开始刷错题", () -> {
            dismissInput();
            List<String> ids = new ArrayList<>();
            for (SearchEngine.Result r : results) ids.add(r.id);
            String title = tab == TAB_MASTERED ? "已掌握复练" : tab == TAB_FUZZY ? "错题与模糊练习" : "错题本练习";
            if (total <= PAGE) a.start(ids, title);
            else new GlassSheet(a).setTitle("练习范围").setItems(
                    new String[]{"本页 " + (to - from) + " 题", "全部 " + total + " 题"},
                    (d, i) -> a.start(i == 0 ? new ArrayList<>(ids.subList(from, to)) : ids, title))
                    .setNegativeButton("取消", null).show();
        }));
        list.addView(heading);
        list.addView(u.gap(10));

        JSONObject wb = a.wrongBook();
        LinearLayout rows = u.card();
        u.pad(rows, 16, 3, 16, 3);
        for (int i = from; i < to; i++) {
            SearchEngine.Result res = results.get(i);
            JSONObject q = a.lookup.get(res.id);
            if (q == null) continue;
            if (i != from) u.rule(rows, 0);
            int ch = q.optInt("ch");
            String rawTopic = ch > 0 && ch < topics.size() ? topics.get(ch) : "";
            String meta = Planner.chapterTag(ch, rawTopic) + "  ·  " + Planner.label(Planner.kind(q));
            JSONObject entry = wb.optJSONObject(res.id);
            if (entry != null) {
                boolean mastered = entry.optBoolean("mastered");
                int misses = entry.optInt("misses", 1);
                int streak = entry.optInt("streak", 0);
                if (mastered) {
                    meta += "  ·  已掌握";
                } else {
                    meta += "  ·  错 " + misses + " 次" + (streak > 0 ? " · 连对 " + streak + "/" + Planner.WRONG_GRADUATE_STREAK : "");
                }
            } else {
                JSONObject r = a.records().optJSONObject(res.id);
                if (r != null && r.optInt("rating", 2) == 1) meta += "  ·  模糊";
            }
            final String qid = res.id;
            final JSONObject wbEntry = entry;
            rows.addView(a.questionRow(q, meta, searching ? res.matchedTokens : null,
                    res.snippetLabel, res.snippetText, () -> openItemMenu(qid, wbEntry)));
        }
        list.addView(rows);

        if (total > PAGE) {
            list.addView(u.gap(14));
            LinearLayout nav = u.row();
            TextView prev = u.pill("上一页", () -> turn(-1));
            TextView next = u.pill("下一页", () -> turn(1));
            prev.setEnabled(from > 0);
            next.setEnabled(to < total);
            if (!prev.isEnabled()) prev.setAlpha(.4f);
            if (!next.isEnabled()) next.setAlpha(.4f);
            nav.addView(prev);
            TextView count = u.text((page + 1) + " / " + ((total + PAGE - 1) / PAGE), 14, u.muted, false);
            count.setGravity(Gravity.CENTER);
            u.weight(nav, count);
            nav.addView(next);
            list.addView(nav);
        }
    }

    private void openItemMenu(String id, JSONObject entry) {
        JSONObject q = a.lookup.get(id);
        if (q == null) return;
        String label = q.optString("q").replaceAll("\\{\\{[^}]+\\}\\}", "____");
        if (label.length() > 28) label = label.substring(0, 28) + "…";
        List<String> actions = new ArrayList<>();
        actions.add("单题练习");
        if (entry != null) {
            if (entry.optBoolean("mastered")) actions.add("重回待消灭");
            actions.add("移出错题本");
        }
        new GlassSheet(a).setTitle(label)
                .setItems(actions.toArray(new String[0]), (d, which) -> {
                    String act = actions.get(which);
                    if ("单题练习".equals(act)) {
                        a.start(Collections.singletonList(id), "错题练习");
                    } else if ("重回待消灭".equals(act)) {
                        a.resetWrong(id);
                        a.toast("已移回待消灭");
                        filter();
                    } else if ("移出错题本".equals(act)) {
                        a.removeWrong(id);
                        a.toast("已移出错题本");
                        filter();
                    }
                })
                .setNegativeButton("取消", null).show();
    }

    private void turn(int step) {
        dismissInput();
        page = Math.max(0, page + step);
        filter();
        if (screen != null) screen.scrollTo(0, 0);
    }
}
