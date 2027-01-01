package cn.zhifan.nativeapp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pure Java checks for SearchEngine, WrongBook Planner logic, and Backup compatibility. */
final class SearchAndWrongChecks {
    private SearchAndWrongChecks() {}

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError("SearchAndWrongChecks: " + msg);
    }

    static void checkCore() throws Exception {
        // 1) Normalization: full-width brackets, combining macron, spaces
        ok(SearchEngine.normalize("｛110｝").equals("{110}"), "fullwidth braces");
        ok(SearchEngine.normalize("1\u030410").equals("110"), "combining macron stripped");
        ok(SearchEngine.compact(SearchEngine.normalize("X 射线 衍射")).equals("x射线衍射"), "compact strips spaces");

        // Build synthetic STEM docs
        SearchEngine.Doc d1 = new SearchEngine.Doc(
                "d1", true, 1, 0,
                "扫描电子显微镜二次电子成像原理", "扫描电镜成像", "SEM成像",
                "表面形貌分析", "第8章 扫描电子显微镜", "第8章", "简答题",
                "入射电子束轰击样品激发二次电子", "", "",
                "", "", "", "记住SE看形貌", "P42", "原题"
        );
        SearchEngine.Doc d2 = new SearchEngine.Doc(
                "d2", false, 3, 1,
                "什么是倒易点阵？写出晶面族｛110｝等价面。", "倒易点阵与晶面族", "",
                "", "第1章 晶体学基础", "第1章", "简答题",
                "布拉格衍射定律 2d sinθ = λ，α相变分析", "", "",
                "", "", "", "", "P12", "原题"
        );
        SearchEngine.Doc d3 = new SearchEngine.Doc(
                "d3", false, 2, 2,
                "X射线衍射中Bragg公式的物理意义是什么？", "布拉格方程", "",
                "", "第3章 X射线的衍射原理", "第3章", "简答题",
                "在满足干涉加强条件时发生衍射", "", "XRD基础理论",
                "", "", "", "", "P25", "原题"
        );
        SearchEngine.Doc d4 = new SearchEngine.Doc(
                "d4", false, 4, 3,
                "某个无关的题目提到电子束", "其他考点", "",
                "", "第4章 其他", "第4章", "选择练习",
                "答案里顺便提到扫描电子显微镜这个词", "", "",
                "", "", "", "", "P80", "原题"
        );
        List<SearchEngine.Doc> docs = Arrays.asList(d1, d2, d3, d4);

        // 2) Synonym expansion & field-weight ranking (SEM -> 扫描电子显微镜, d1 primary > d4 answer)
        List<SearchEngine.Result> semRes = SearchEngine.search(docs, "SEM");
        ok(!semRes.isEmpty(), "SEM synonym hit");
        ok("d1".equals(semRes.get(0).id), "primary field ranks before answer field for SEM");
        List<int[]> semHi = SearchEngine.findHighlightRanges("扫描电子显微镜二次电子成像原理", semRes.get(0).matchedTokens);
        ok(!semHi.isEmpty(), "SEM synonym highlight resolves to matched Chinese phrase");

        // 3) Abbreviation subsequence (扫描电镜 -> 扫描电子显微镜)
        List<SearchEngine.Result> abbrRes = SearchEngine.search(docs, "扫描电镜");
        ok(!abbrRes.isEmpty() && "d1".equals(abbrRes.get(0).id), "abbreviation subsequence hit");

        // 4) Full-width & Greek synonym
        List<SearchEngine.Result> braceRes = SearchEngine.search(docs, "{110}");
        ok(!braceRes.isEmpty() && "d2".equals(braceRes.get(0).id), "halfwidth matches fullwidth braces");
        List<SearchEngine.Result> greekRes = SearchEngine.search(docs, "alpha");
        ok(!greekRes.isEmpty() && "d2".equals(greekRes.get(0).id), "alpha matches α");
        ok("答案".equals(greekRes.get(0).snippetLabel) && !greekRes.get(0).snippetText.isEmpty(), "answer snippet extracted");

        // 5) Typo edit-distance <= 1 for ASCII (brag -> bragg)
        List<SearchEngine.Result> typoRes = SearchEngine.search(docs, "brag");
        ok(!typoRes.isEmpty() && "d3".equals(typoRes.get(0).id), "ascii typo edit distance 1");

        // 6) Multi-token AND + graceful partial fallback
        List<SearchEngine.Result> andRes = SearchEngine.search(docs, "倒易点阵 110");
        ok(andRes.size() == 1 && "d2".equals(andRes.get(0).id) && !andRes.get(0).partial, "multi-token strict AND");
        List<SearchEngine.Result> partialRes = SearchEngine.search(docs, "倒易点阵 不存在的关键词");
        ok(!partialRes.isEmpty() && partialRes.get(0).partial && "d2".equals(partialRes.get(0).id), "partial fallback");

        // 7) Highlight ranges
        List<int[]> hi = SearchEngine.findHighlightRanges("写出｛110｝与Bragg公式", Arrays.asList("{110}", "bragg"));
        ok(hi.size() == 2 && hi.get(0)[0] == 2 && hi.get(0)[1] == 7, "highlight fullwidth braces");

        // 8) WrongBook logic in Planner
        long t0 = 1_700_000_000_000L;
        Set<String> valid = new HashSet<>(Arrays.asList("q1", "q2", "q3", "q4"));
        JSONObject state = new JSONObject();
        JSONObject records = new JSONObject();
        records.put("q1", new JSONObject().put("rating", 0).put("misses", 2).put("time", t0 - 1000).put("due", t0).put("stage", 0));
        records.put("q2", new JSONObject().put("rating", 1).put("misses", 0).put("time", t0 - 500).put("due", t0).put("stage", 1));
        records.put("q3", new JSONObject().put("rating", 2).put("misses", 0).put("time", t0 - 200).put("due", t0 + 86400000L).put("stage", 2));
        state.put("records", records);

        // One-time seed from legacy records
        ok(Planner.seedWrongBook(state, valid, t0), "initial seed returns true");
        ok(!Planner.seedWrongBook(state, valid, t0), "second seed is no-op");
        List<String> active = Planner.wrongIds(state, valid, false, false);
        ok(active.size() == 1 && "q1".equals(active.get(0)), "seed adds rating==0 only");

        // Fuzzy filter includes q2
        List<String> withFuzzy = Planner.wrongIds(state, valid, false, true);
        ok(withFuzzy.size() == 2 && withFuzzy.contains("q1") && withFuzzy.contains("q2"), "fuzzy filter merges rating==1");

        // Fuzzy answer does NOT auto-add q3, resets streak on q1
        Planner.updateWrongBook(state, "q3", 1, false, true, t0 + 10);
        ok(!Planner.wrongBook(state).has("q3"), "fuzzy does not auto-add");

        // Assisted clean hit does NOT advance streak
        Planner.updateWrongBook(state, "q1", 2, true, true, t0 + 20);
        ok(Planner.wrongBook(state).getJSONObject("q1").optInt("streak") == 0, "assisted hit does not advance streak");

        // Clean hit 1 -> streak 1
        Planner.updateWrongBook(state, "q1", 2, false, true, t0 + 30);
        ok(Planner.wrongBook(state).getJSONObject("q1").optInt("streak") == 1, "first clean hit sets streak=1");

        // Fuzzy resets streak back to 0
        Planner.updateWrongBook(state, "q1", 1, false, true, t0 + 40);
        ok(Planner.wrongBook(state).getJSONObject("q1").optInt("streak") == 0, "fuzzy resets streak");

        // Two clean hits with autoRemove=true removes q1
        Planner.updateWrongBook(state, "q1", 2, false, true, t0 + 50);
        Planner.updateWrongBook(state, "q1", 2, false, true, t0 + 60);
        ok(!Planner.wrongBook(state).has("q1"), "autoRemove=true removes after 2 clean hits");

        // Two clean hits with autoRemove=false marks mastered
        Planner.updateWrongBook(state, "q4", 0, false, false, t0 + 70);
        Planner.updateWrongBook(state, "q4", 2, false, false, t0 + 80);
        Planner.updateWrongBook(state, "q4", 2, false, false, t0 + 90);
        ok(Planner.wrongIds(state, valid, true, false).equals(Collections.singletonList("q4")), "autoRemove=false marks mastered");
        ok(Planner.pruneMasteredWrong(state) == 1 && !Planner.wrongBook(state).has("q4"), "pruneMasteredWrong removes mastered");

        // 9) Backup export/parse round-trip with wrongBook + legacy compatibility
        JSONObject bank = new JSONObject().put("id", "wb-test")
                .put("topics", new JSONArray().put("第一章"))
                .put("cards", new JSONArray().put(new JSONObject().put("id", "q1").put("ch", 1).put("q", "Q").put("a", "A")))
                .put("quiz", new JSONArray());
        JSONObject exportState = new JSONObject()
                .put("course", "wb-test")
                .put("profile", new JSONObject().put("goal", "memory").put("minutes", 15))
                .put("records", new JSONObject())
                .put("days", new JSONObject())
                .put("completedDays", new JSONObject())
                .put("saved", new JSONArray())
                .put("wrongBook", new JSONObject().put("q1", new JSONObject()
                        .put("streak", 1).put("mastered", false).put("misses", 3).put("lastWrong", t0)));
        JSONObject exported = Backup.export(exportState);
        ok(exported.has("wrongBook"), "Backup.export includes wrongBook");
        JSONObject parsed = Backup.parse(exported.toString(), bank, Collections.singleton("q1"));
        ok(parsed.optBoolean("wrongSeeded") && parsed.getJSONObject("wrongBook").getJSONObject("q1").optInt("misses") == 3,
                "Backup.parse restores wrongBook");

        // Legacy backup without wrongBook
        exported.remove("wrongBook");
        JSONObject legacyParsed = Backup.parse(exported.toString(), bank, Collections.singleton("q1"));
        ok(!legacyParsed.optBoolean("wrongSeeded") && legacyParsed.getJSONObject("wrongBook").length() == 0,
                "legacy backup leaves wrongSeeded unset for migration");

        System.out.println("SearchAndWrongChecks: passed");
    }
}
