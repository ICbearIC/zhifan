package cn.zhifan.nativeapp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pure Java checks for TermIndex extraction/matching and review regrade wrong-book rollback. */
final class TermAndReviewChecks {
    private TermAndReviewChecks() {}

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError("TermAndReviewChecks: " + msg);
    }

    static void checkCore() throws Exception {
        JSONObject bank = new JSONObject()
                .put("id", "term-test")
                .put("topics", new JSONArray().put("第一章"))
                .put("cards", new JSONArray()
                        .put(new JSONObject().put("id", "t1").put("ch", 1).put("kind", "terms")
                                .put("q", "初基晶胞（原胞）").put("a", "只包含一个阵点的晶胞。"))
                        .put(new JSONObject().put("id", "t2").put("ch", 1).put("kind", "terms")
                                .put("q", "晶面/密勒指数").put("a", "表示晶面方位的三个互质整数。"))
                        .put(new JSONObject().put("id", "t3").put("ch", 1).put("kind", "terms")
                                .put("q", "晶面间距").put("a", "相邻平行晶面之间的垂直距离。"))
                        .put(new JSONObject().put("id", "t4").put("ch", 1).put("kind", "terms")
                                .put("q", "二次电子").put("alias", "SE").put("a", "受入射电子激发逸出表面的电子。"))
                        .put(new JSONObject().put("id", "t5").put("ch", 1).put("kind", "terms")
                                .put("q", "荷电状态").put("alias", "SOC").put("a", "电池剩余容量占额定容量的百分比。"))
                        .put(new JSONObject().put("id", "c1").put("ch", 1).put("kind", "cards")
                                .put("q", "1.4 什么是倒易点阵？").put("a", "由正点阵导出的虚拟点阵。"))
                        .put(new JSONObject().put("id", "c2").put("ch", 1).put("kind", "cards")
                                .put("q", "用什么物理量表示相邻平行晶面之间的垂直距离？").put("a", "晶面间距")))
                .put("quiz", new JSONArray());

        TermIndex idx = TermIndex.build(bank);
        ok(!idx.isEmpty(), "index built");

        // 1) Parenthetical alias + slash alias + alias field + fallback def card
        List<TermIndex.Match> m1 = idx.findMatches("原胞与密勒指数以及SOC和倒易点阵", "", Collections.emptySet());
        ok(m1.size() == 4, "matched all 4 alias/fallback terms, got " + m1.size());
        ok("t1".equals(m1.get(0).id), "paren alias maps to t1");
        ok("t2".equals(m1.get(1).id), "slash alias maps to t2");
        ok("t5".equals(m1.get(2).id), "alias field SOC maps to t5");
        ok("c1".equals(m1.get(3).id), "fallback def card maps to c1");

        // 2) Longest-match-first: 晶面间距 > 晶面
        List<TermIndex.Match> m2 = idx.findMatches("计算晶面间距时需已知晶面。", "", Collections.emptySet());
        ok(m2.size() == 2 && "t3".equals(m2.get(0).id) && "t2".equals(m2.get(1).id), "longest match first");

        // 3) ASCII word boundary guard: SE must NOT match inside SEM
        List<TermIndex.Match> m3 = idx.findMatches("在SEM像中观察SE信号", "", Collections.emptySet());
        ok(m3.size() == 1 && "t4".equals(m3.get(0).id) && m3.get(0).start == 8, "ASCII boundary prevents SE inside SEM");

        // 4) selfId exclusion + deduplication per paragraph
        List<TermIndex.Match> m4 = idx.findMatches("原胞就是初基晶胞，原胞体积最小。", "t3", Collections.emptySet());
        ok(m4.size() == 1 && "t1".equals(m4.get(0).id), "deduplicated per target term id");
        List<TermIndex.Match> mSelf = idx.findMatches("晶面间距的定义", "t3", Collections.emptySet());
        ok(mSelf.isEmpty(), "selfId excluded");

        // 5) Spoiler guard for short unrevealed answer
        JSONObject shortAnsCard = bank.getJSONArray("cards").getJSONObject(6);
        Set<String> blockedClosed = TermIndex.spoilerKeys(shortAnsCard, false);
        ok(blockedClosed.contains("晶面间距"), "short unrevealed answer blocked");
        ok(TermIndex.spoilerKeys(shortAnsCard, true).isEmpty(), "revealed answer unblocked");
        List<TermIndex.Match> mSpoil = idx.findMatches("本题考察晶面间距计算", shortAnsCard.getString("id"), blockedClosed);
        ok(mSpoil.isEmpty(), "spoiler prevented in closed card");

        // 6) Review regrade wrong-book rollback check (simulated misclick 0 -> regrade 2)
        long t0 = 1_700_000_000_000L;
        JSONObject state = new JSONObject().put("records", new JSONObject()).put("wrongBook", new JSONObject());
        Planner.updateWrongBook(state, "q1", 0, false, true, t0);
        ok(Planner.wrongBook(state).has("q1"), "miss adds q1");
        // Rollback to prior (null) then apply rating 2
        Planner.wrongBook(state).remove("q1");
        Planner.updateWrongBook(state, "q1", 2, false, true, t0 + 100);
        ok(!Planner.wrongBook(state).has("q1"), "rollback + regrade 2 leaves no ghost wrong entry");

        // Correct 2 -> regrade 0 adds q2
        Planner.updateWrongBook(state, "q2", 2, false, true, t0);
        ok(!Planner.wrongBook(state).has("q2"), "hit does not add q2");
        Planner.updateWrongBook(state, "q2", 0, false, true, t0 + 100);
        ok(Planner.wrongBook(state).has("q2"), "regrade 0 adds q2 to wrong book");

        // Ensure valid ids filtering works cleanly with wrongIds
        Set<String> valid = new HashSet<>(Arrays.asList("q1", "q2"));
        ok(Planner.wrongIds(state, valid, false, false).equals(Collections.singletonList("q2")), "only q2 in wrong book");

        // 7) Expanded extraction rules matching real materials-testing course terms
        JSONObject realLike = new JSONObject()
                .put("id", "term-real")
                .put("topics", new JSONArray().put("第一章"))
                .put("cards", new JSONArray()
                        .put(new JSONObject().put("id", "r1").put("ch", 1).put("kind", "terms")
                                .put("q", "晶体的结构基元").put("a", "构成晶体的最小周期重复单元。"))
                        .put(new JSONObject().put("id", "r2").put("ch", 1).put("kind", "terms")
                                .put("q", "物质的线吸收系数（μₗ）").put("a", "表征物质对X射线吸收能力的参数。"))
                        .put(new JSONObject().put("id", "r3").put("ch", 1).put("kind", "terms")
                                .put("q", "弹性散射（电子）").put("a", "动能不变方向改变的散射。"))
                        .put(new JSONObject().put("id", "r4").put("ch", 1).put("kind", "terms")
                                .put("q", "连续 X 射线").put("a", "高速电子受阻尼产生的连续谱。"))
                        .put(new JSONObject().put("id", "r5").put("ch", 1).put("kind", "terms")
                                .put("q", "X射线谱").put("a", "X射线强度随波长分布的曲线。"))
                        .put(new JSONObject().put("id", "r6").put("ch", 1).put("kind", "terms")
                                .put("q", "荧光效应或光致发光效应").put("a", "激发后发出荧光的现象。"))
                        .put(new JSONObject().put("id", "r7").put("ch", 1).put("kind", "terms")
                                .put("q", "点阵").put("a", "如果将结构基元抽象成一个几何点，该点阵又称空间点阵。"))
                        .put(new JSONObject().put("id", "r8").put("ch", 1).put("kind", "terms")
                                .put("q", "布拉菲阵胞").put("a", "又称晶胞，或惯用胞，或结晶学原胞。"))
                        .put(new JSONObject().put("id", "r9").put("ch", 1).put("kind", "terms")
                                .put("q", "光阑").put("a", "挡掉发散电子的小片：（1）聚光镜光阑；（2）物镜光阑；（3）中间镜光阑（又称选区光阑）。"))
                        .put(new JSONObject().put("id", "r10").put("ch", 1).put("kind", "cards")
                                .put("q", "1.4 什么是倒易点阵？构建倒易点阵的目的是什么？").put("a", "虚拟几何点阵。")))
                .put("quiz", new JSONArray());
        TermIndex ri = TermIndex.build(realLike);

        // 晶体的结构基元 -> 结构基元
        List<TermIndex.Match> mDe = ri.findMatches("如果将结构基元抽象成一个几何点", "r7", Collections.emptySet());
        ok(mDe.size() == 1 && "r1".equals(mDe.get(0).id) && mDe.get(0).start == 3 && mDe.get(0).end == 7,
                "A的B tail extracts 结构基元");

        // 物质的线吸收系数（μₗ） -> 线吸收系数
        List<TermIndex.Match> mMu = ri.findMatches("测出线吸收系数即可", "", Collections.emptySet());
        ok(mMu.size() == 1 && "r2".equals(mMu.get(0).id), "paren outer feeds A的B extractor");

        // 弹性散射（电子） matches 弹性散射 and does NOT match standalone 电子
        List<TermIndex.Match> mQual = ri.findMatches("高速电子发生弹性散射后", "", Collections.emptySet());
        ok(mQual.size() == 1 && "r3".equals(mQual.get(0).id) && mQual.get(0).start == 6 && mQual.get(0).end == 10,
                "qualifier tag 电子 ignored while 弹性散射 matches");

        // Space-flexible matching
        List<TermIndex.Match> mSp1 = ri.findMatches("测量连续X射线与X 射线谱分布", "", Collections.emptySet());
        ok(mSp1.size() == 2 && "r4".equals(mSp1.get(0).id) && mSp1.get(0).start == 2 && mSp1.get(0).end == 7
                && "r5".equals(mSp1.get(1).id) && mSp1.get(1).start == 8 && mSp1.get(1).end == 13,
                "space-flexible match spans exact offsets");

        // 或 split
        List<TermIndex.Match> mOr = ri.findMatches("荧光效应和光致发光效应均存在", "", Collections.emptySet());
        ok(mOr.size() == 1 && "r6".equals(mOr.get(0).id), "或 split matches 荧光效应");
        List<TermIndex.Match> mOr2 = ri.findMatches("考察光致发光效应机理", "", Collections.emptySet());
        ok(mOr2.size() == 1 && "r6".equals(mOr2.get(0).id), "或 split matches 光致发光效应");

        // AKA opening-sentence extraction + selfId suppression
        ok(ri.findMatches("又称空间点阵", "r7", Collections.emptySet()).isEmpty(), "self AKA suppressed on 点阵");
        List<TermIndex.Match> mAka = ri.findMatches("称为空间点阵。", "r1", Collections.emptySet());
        ok(mAka.size() == 1 && "r7".equals(mAka.get(0).id), "AKA 空间点阵 links to 点阵");
        List<TermIndex.Match> mChain = ri.findMatches("晶胞与惯用胞的区别", "", Collections.emptySet());
        ok(mChain.size() == 1 && "r8".equals(mChain.get(0).id), "chained AKA 晶胞 links to 布拉菲阵胞");

        // Enumerated sub-item AKA must NOT pollute parent term 光阑 (only 光阑 at 4..6 may match, NOT 选区光阑 at 2..6)
        List<TermIndex.Match> mSub = ri.findMatches("插入选区光阑观察", "", Collections.emptySet());
        ok(mSub.isEmpty() || !(mSub.get(0).start == 2 && mSub.get(0).end == 6), "sub-item AKA 选区光阑 excluded from 光阑");

        // Multi-question DEF_PREFIX
        List<TermIndex.Match> mMultiQ = ri.findMatches("构建倒易点阵便于分析", "", Collections.emptySet());
        ok(mMultiQ.size() == 1 && "r10".equals(mMultiQ.get(0).id), "multi-question DEF_PREFIX extracts 倒易点阵");

        System.out.println("TermAndReviewChecks: passed");
    }
}
