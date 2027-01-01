package cn.zhifan.nativeapp;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Search results only show the question side (plus matched-field snippet). A round takes a snapshot of its IDs. */
final class Library {
    private static final int PAGE = 20;
    private final MainActivity a;
    private final Ui u;
    private final boolean onlySaved;
    private final List<String> topics = new ArrayList<>(), kinds = new ArrayList<>(), labels = new ArrayList<>();
    private final List<Entry> all = new ArrayList<>();
    private final Map<String, Entry> byId = new HashMap<>();
    private final List<SearchEngine.Result> results = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable search = this::filter;
    private Set<String> saved;
    private String query = "";
    private int page, chapter, type;
    private boolean hasPartial;
    private LinearLayout list;
    private ScrollView screen;
    private TextView chapterLabel, typeLabel;
    private EditText input;

    Library(MainActivity activity, boolean savedOnly) {
        a = activity;
        u = a.u;
        onlySaved = savedOnly;
        topics.add("全部章节");
        topics.addAll(MainActivity.strings(MainActivity.arr(a.bank, "topics")));
        kinds.add("");
        labels.add("全部题型");
        int order = 0;
        for (JSONObject question : a.lookup.values()) {
            Entry e = new Entry(question, order++);
            all.add(e);
            byId.put(e.id, e);
            if (!kinds.contains(e.kind)) {
                kinds.add(e.kind);
                labels.add(Planner.label(e.kind));
            }
        }
    }

    private final class Entry {
        final String id, kind;
        final int ch, order;
        final JSONObject q;
        final SearchEngine.Doc doc;

        Entry(JSONObject question, int order) {
            q = question;
            id = q.optString("id");
            kind = Planner.kind(q);
            ch = q.optInt("ch");
            this.order = order;
            String rawTopic = ch > 0 && ch < topics.size() ? topics.get(ch) : "";
            String tag = ch > 0 ? Planner.chapterTag(ch, rawTopic) : "";
            StringBuilder optsText = new StringBuilder();
            JSONArray opts = q.optJSONArray("options");
            if (opts != null) {
                for (int i = 0; i < opts.length(); i++) {
                    if (i > 0) optsText.append(' ');
                    optsText.append(opts.optString(i));
                }
            }
            doc = new SearchEngine.Doc(
                    id, q.optBoolean("key"), ch, order,
                    q.optString("q"), q.optString("concept"), q.optString("alias"),
                    q.optString("stem"), rawTopic, tag, Planner.label(kind),
                    q.optString("a"), optsText.toString(), q.optString("why"),
                    q.optString("hint"), q.optString("tip"), q.optString("note"),
                    a.note(id), q.optString("ref"), q.optString("sourceType")
            );
        }
    }

    static SearchEngine.Doc buildDoc(MainActivity a, List<String> topics, JSONObject q, int order) {
        String id = q.optString("id");
        String kind = Planner.kind(q);
        int ch = q.optInt("ch");
        String rawTopic = ch > 0 && ch < topics.size() ? topics.get(ch) : "";
        String tag = ch > 0 ? Planner.chapterTag(ch, rawTopic) : "";
        StringBuilder optsText = new StringBuilder();
        JSONArray opts = q.optJSONArray("options");
        if (opts != null) {
            for (int i = 0; i < opts.length(); i++) {
                if (i > 0) optsText.append(' ');
                optsText.append(opts.optString(i));
            }
        }
        return new SearchEngine.Doc(
                id, q.optBoolean("key"), ch, order,
                q.optString("q"), q.optString("concept"), q.optString("alias"),
                q.optString("stem"), rawTopic, tag, Planner.label(kind),
                q.optString("a"), optsText.toString(), q.optString("why"),
                q.optString("hint"), q.optString("tip"), q.optString("note"),
                a.note(id), q.optString("ref"), q.optString("sourceType")
        );
    }

    View view() {
        handler.removeCallbacks(search);
        saved = new HashSet<>(MainActivity.strings(MainActivity.arr(a.state, "saved")));
        LinearLayout content = a.page(onlySaved ? "我的收藏" : "考点卡库");
        content.setFocusableInTouchMode(true);
        content.addView(searchField());
        content.addView(u.gap(10));
        LinearLayout filters = u.row();
        chapterLabel = selector(filters, true);
        filters.addView(u.space(10));
        typeLabel = selector(filters, false);
        content.addView(filters);
        list = u.col();
        content.addView(list);
        View host = a.pageScroll(content);
        screen = MainActivity.scrollerOf(host);
        content.requestFocus();
        filter();
        return host;
    }

    private LinearLayout searchField() {
        Ui.SearchBox box = u.searchBox(a, query, "搜索题干、考点、简称或答案", value -> {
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
        input.clearFocus();
    }

    private TextView selector(LinearLayout row, boolean byChapter) {
        LinearLayout pill = u.row();
        pill.setMinimumHeight(u.dp(42));
        TextView value = u.text("", 14, u.ink, false);
        value.setSingleLine();
        value.setEllipsize(TextUtils.TruncateAt.END);
        u.weight(pill, value);
        View arrow = u.icon("chevronDown", u.muted, 14);
        pill.addView(arrow);
        Liquid.installAccent(u, pill, 0, 18, () -> {
            dismissInput();
            List<String> choices = byChapter ? topics : labels;
            new GlassSheet(a).setTitle(byChapter ? "章节" : "题型")
                    .setSingleChoiceItems(choices.toArray(new String[0]), byChapter ? chapter : type, (dialog, i) -> {
                        if (byChapter) chapter = i;
                        else type = i;
                        page = 0;
                        dialog.dismiss();
                        filter();
                        if (i != 0 && u.glass && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                            FrameLight.illuminate(pill, u, true, EdgeBeam.BLUE);
                        }
                    }).setNegativeButton("取消", null).show();
        });
        u.pad(pill, 14, 0, 12, 0);
        u.weight(row, pill);
        return value;
    }

    private void styleSelector(TextView label, boolean active) {
        label.setTextColor(active ? u.blue : u.ink);
        label.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        View parent = (View) label.getParent();
        Liquid.setAccent(u, parent, active ? u.blue : 0, 18);
        u.pad(parent, 14, 0, 12, 0);
    }

    private void filter() {
        handler.removeCallbacks(search);
        chapterLabel.setText(topics.get(chapter));
        styleSelector(chapterLabel, chapter != 0);
        typeLabel.setText(labels.get(type));
        styleSelector(typeLabel, type != 0);
        List<SearchEngine.Doc> pool = new ArrayList<>();
        for (Entry e : all) {
            if (onlySaved && !saved.contains(e.id)) continue;
            if (chapter != 0 && e.ch != chapter) continue;
            if (type != 0 && !e.kind.equals(kinds.get(type))) continue;
            pool.add(e.doc);
        }
        results.clear();
        results.addAll(SearchEngine.search(pool, query));
        hasPartial = false;
        for (SearchEngine.Result r : results) {
            if (r.partial) { hasPartial = true; break; }
        }
        render();
    }

    private void render() {
        list.removeAllViews();
        list.addView(u.gap(12));
        int total = results.size();
        if (total == 0) {
            LinearLayout empty = u.card();
            boolean noneSaved = onlySaved && saved.isEmpty();
            empty.addView(u.text(noneSaved ? "还没有收藏" : "没有匹配的题目", 17, u.ink, true));
            empty.addView(u.gap(8));
            empty.addView(u.text(noneSaved ? "练习时点右下角的星标，就能在这里找到这道题。" : "试试空格分词、简称（如 SEM/XRD），或调整章节和题型。", 15, u.muted, false));
            if (!noneSaved) {
                empty.addView(u.gap(16));
                empty.addView(u.button("清除筛选", false, () -> {
                    chapter = type = page = 0;
                    input.setText("");
                    dismissInput();
                    filter();
                }));
            }
            list.addView(empty);
            return;
        }
        page = Math.min(page, (total - 1) / PAGE);
        int from = page * PAGE, to = Math.min(from + PAGE, total);
        boolean searching = !query.trim().isEmpty();
        LinearLayout heading = u.row();
        u.pad(heading, 3, 0, 0, 0);
        String countLabel = "共 " + total + " 题" + (searching ? (hasPartial ? " · 含部分匹配" : " · 按相关度") : "");
        u.weight(heading, u.text(countLabel, 14, u.muted, false));
        heading.addView(u.pill("开始练习", () -> {
            dismissInput();
            List<String> ids = new ArrayList<>();
            for (SearchEngine.Result r : results) ids.add(r.id);
            String title = onlySaved ? "收藏练习" : "卡库练习";
            if (total <= PAGE) a.start(ids, title);
            else new GlassSheet(a).setTitle("练习范围").setItems(
                    new String[]{"本页 " + (to - from) + " 题", "全部 " + total + " 题"},
                    (d, i) -> a.start(i == 0 ? new ArrayList<>(ids.subList(from, to)) : ids, title))
                    .setNegativeButton("取消", null).show();
        }));
        list.addView(heading);
        list.addView(u.gap(10));
        LinearLayout rows = u.card();
        u.pad(rows, 16, 3, 16, 3);
        for (int i = from; i < to; i++) {
            SearchEngine.Result res = results.get(i);
            Entry entry = byId.get(res.id);
            if (entry == null) continue;
            if (i != from) u.rule(rows, 0);
            String rawTopic = entry.ch > 0 && entry.ch < topics.size() ? topics.get(entry.ch) : "";
            String meta = Planner.chapterTag(entry.ch, rawTopic) + "  ·  " + Planner.label(entry.kind);
            if (entry.q.optBoolean("key")) meta += "  ·  重点";
            JSONObject record = a.records().optJSONObject(entry.id);
            if (record != null && record.optInt("rating") < 2) meta += "  ·  待巩固";
            if (!onlySaved && saved.contains(entry.id)) meta += "  ·  已收藏";
            rows.addView(a.questionRow(entry.q, meta, searching ? res.matchedTokens : null,
                    res.snippetLabel, res.snippetText, null));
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

    private void turn(int step) {
        dismissInput();
        page = Math.max(0, page + step);
        render();
        if (screen != null) screen.scrollTo(0, 0);
    }
}
