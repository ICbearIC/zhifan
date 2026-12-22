package cn.zhifan.nativeapp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Search results only show the question side. A round takes a snapshot of its IDs. */
final class Library {
    private static final int PAGE = 20;
    private static final String[] FIELDS = {"stem", "q", "concept", "context", "alias", "ref", "a", "tip", "why", "sourceType", "note"};
    private final MainActivity a;
    private final Ui u;
    private final boolean onlySaved;
    private final List<String> topics = new ArrayList<>(), kinds = new ArrayList<>(), labels = new ArrayList<>();
    private final List<Entry> all = new ArrayList<>(), results = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable search = this::filter;
    private Set<String> saved;
    private String query = "";
    private int page, chapter, type;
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
        for (JSONObject question : a.lookup.values()) {
            Entry e = new Entry(question);
            all.add(e);
            if (!kinds.contains(e.kind)) {
                kinds.add(e.kind);
                labels.add(Planner.label(e.kind));
            }
        }
    }

    private final class Entry {
        final String id, kind;
        final int ch;
        final JSONObject q;
        private String index;
        Entry(JSONObject question) {
            q = question;
            id = q.optString("id");
            kind = Planner.kind(q);
            ch = q.optInt("ch");
        }
        boolean matches(String text) {
            if (text.isEmpty()) return true;
            if (index == null) {
                StringBuilder b = new StringBuilder(Planner.label(kind));
                if (ch > 0 && ch < topics.size()) b.append(' ').append(topics.get(ch));
                for (String key : FIELDS) if (q.has(key)) b.append(' ').append(q.optString(key));
                JSONArray opts = q.optJSONArray("options");
                if (opts != null) for (int i = 0; i < opts.length(); i++) b.append(' ').append(opts.optString(i));
                index = b.toString().replace("{{", "").replace("}}", "").toLowerCase(Locale.ROOT);
            }
            return index.contains(text);
        }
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
        screen = a.scroll(content);
        content.requestFocus();
        filter();
        return screen;
    }

    private LinearLayout searchField() {
        LinearLayout field = u.row();
        field.setBackground(u.round(u.surface, 17));
        u.pad(field, 15, 0, 5, 0);
        View magnifier = new View(a) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                c.scale(getWidth() / 20f, getHeight() / 20f);
                p.setStyle(Paint.Style.STROKE);
                p.setColor(u.muted);
                p.setStrokeWidth(1.7f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawCircle(8, 8, 6.2f, p);
                c.drawLine(12.6f, 12.6f, 18.5f, 18.5f, p);
            }
        };
        field.addView(magnifier, u.dp(19), u.dp(19));
        input = new EditText(a);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setTextSize(16);
        input.setTextColor(u.ink);
        input.setHintTextColor(u.muted);
        input.setText(query);
        input.setSelection(query.length());
        input.setHint("搜索题干、考点或答案");
        input.setMinHeight(u.dp(48));
        input.setBackground(null);
        u.pad(input, 11, 7, 4, 7);
        u.weight(field, input);
        FrameLayout clear = new FrameLayout(a);
        clear.setContentDescription("清空搜索");
        clear.addView(u.icon("close", u.muted, 18), new FrameLayout.LayoutParams(u.dp(18), u.dp(18), Gravity.CENTER));
        clear.setVisibility(query.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        u.press(clear, () -> input.setText(""));
        field.addView(clear, u.dp(42), u.dp(44));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int s, int c, int n) {}
            @Override public void onTextChanged(CharSequence x, int s, int c, int n) {}
            @Override public void afterTextChanged(Editable e) {
                query = e.toString();
                page = 0;
                clear.setVisibility(query.isEmpty() ? View.INVISIBLE : View.VISIBLE);
                handler.removeCallbacks(search);
                handler.postDelayed(search, query.isEmpty() ? 0 : 165);
            }
        });
        input.setOnEditorActionListener((v, id, key) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            dismissInput();
            filter();
            return true;
        });
        input.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { handler.removeCallbacks(search); }
        });
        return field;
    }

    private void dismissInput() {
        a.hideKeyboard();
        input.clearFocus();
    }

    private TextView selector(LinearLayout row, boolean byChapter) {
        LinearLayout pill = u.row();
        u.pad(pill, 14, 0, 12, 0);
        pill.setMinimumHeight(u.dp(42));
        pill.setBackground(u.round(u.surface, 17));
        TextView value = u.text("", 14, u.ink, false);
        value.setSingleLine();
        value.setEllipsize(TextUtils.TruncateAt.END);
        u.weight(pill, value);
        View arrow = u.icon("chevronDown", u.muted, 14);
        pill.addView(arrow);
        u.press(pill, () -> {
            dismissInput();
            List<String> choices = byChapter ? topics : labels;
            new GlassSheet(a).setTitle(byChapter ? "章节" : "题型")
                    .setSingleChoiceItems(choices.toArray(new String[0]), byChapter ? chapter : type, (dialog, i) -> {
                        if (byChapter) chapter = i;
                        else type = i;
                        page = 0;
                        dialog.dismiss();
                        filter();
                    }).setNegativeButton("取消", null).show();
        });
        u.weight(row, pill);
        return value;
    }

    private void filter() {
        handler.removeCallbacks(search);
        chapterLabel.setText(topics.get(chapter));
        chapterLabel.setTextColor(chapter == 0 ? u.ink : u.blue);
        typeLabel.setText(labels.get(type));
        typeLabel.setTextColor(type == 0 ? u.ink : u.blue);
        String text = query.trim().toLowerCase(Locale.ROOT);
        results.clear();
        for (Entry e : all) {
            if (onlySaved && !saved.contains(e.id)) continue;
            if (chapter != 0 && e.ch != chapter) continue;
            if (type != 0 && !e.kind.equals(kinds.get(type))) continue;
            if (e.matches(text)) results.add(e);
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
            empty.addView(u.text(noneSaved ? "练习时点右下角的星标，就能在这里找到这道题。" : "换个关键词，或试试其他章节和题型。", 15, u.muted, false));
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
        LinearLayout heading = u.row();
        u.pad(heading, 3, 0, 0, 0);
        u.weight(heading, u.text("共 " + total + " 题", 14, u.muted, false));
        heading.addView(u.pill("开始练习", () -> {
            dismissInput();
            List<String> ids = new ArrayList<>();
            for (Entry entry : results) ids.add(entry.id);
            String title = onlySaved ? "收藏练习" : "卡库练习";
            if (total <= PAGE) a.start(ids, title);
            else new GlassSheet(a).setTitle("练习范围").setItems(
                    new String[]{"本页 " + (to - from) + " 题", "全部 " + total + " 题"},
                    (d,i) -> a.start(i == 0 ? new ArrayList<>(ids.subList(from, to)) : ids, title))
                    .setNegativeButton("取消", null).show();
        }));
        list.addView(heading);
        list.addView(u.gap(10));
        LinearLayout rows = u.card();
        u.pad(rows, 16, 3, 16, 3);
        for (int i = from; i < to; i++) {
            Entry entry = results.get(i);
            if (i != from) u.rule(rows, 0);
            String meta = "第 " + entry.ch + " 章  ·  " + Planner.label(entry.kind);
            if (entry.q.optBoolean("key")) meta += "  ·  重点";
            JSONObject record = a.records().optJSONObject(entry.id);
            if (record != null && record.optInt("rating") < 2) meta += "  ·  待巩固";
            if (!onlySaved && saved.contains(entry.id)) meta += "  ·  已收藏";
            rows.addView(a.questionRow(entry.q, meta));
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
        screen.scrollTo(0, 0);
    }
}

