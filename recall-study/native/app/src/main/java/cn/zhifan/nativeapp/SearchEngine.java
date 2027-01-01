package cn.zhifan.nativeapp;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Pure Java 8 offline smart search engine: normalization, STEM synonyms,
 *  subsequence / bigram / typo fuzzy matching, weighted ranking, snippets and highlights. */
final class SearchEngine {
    static final int W_PRIMARY = 100;   // q, concept, alias
    static final int W_CONTEXT = 60;    // stem, chapterTitle, chapterTag, kindLabel
    static final int W_BODY = 38;       // a, optionsText, why
    static final int W_META = 22;       // hint, tip, note, personalNote, ref, sourceType

    private static final String[][] SYNONYM_GROUPS = {
        {"α", "alpha", "阿尔法"},
        {"β", "beta", "贝塔"},
        {"γ", "gamma", "伽马"},
        {"δ", "delta", "德尔塔"},
        {"θ", "theta", "西塔"},
        {"λ", "lambda", "拉姆达"},
        {"μ", "mu", "缪"},
        {"σ", "sigma", "西格玛"},
        {"ω", "omega", "欧米伽"},
        {"x射线", "xrd", "xray", "衍射"},
        {"透射电镜", "透射电子显微镜", "tem"},
        {"扫描电镜", "扫描电子显微镜", "sem"},
        {"电子探针", "epma"},
        {"能谱", "eds", "edx"},
        {"波谱", "wds"},
        {"差热", "dta"},
        {"差示扫描量热", "dsc"},
        {"热重", "tg", "tga"},
        {"背散射", "ebsd", "bse"},
        {"二次电子", "se"},
        {"光电子能谱", "xps"},
        {"俄歇", "aes"},
        {"原子力", "afm"},
        {"扫描隧道", "stm"},
        {"原子探针", "apt"},
        {"红外", "ftir", "ir"},
        {"拉曼", "raman"},
        {"布拉格", "bragg"}
    };

    private static final Map<String, List<String>> SYNONYMS = buildSynonyms();

    private SearchEngine() {}

    private static Map<String, List<String>> buildSynonyms() {
        Map<String, List<String>> map = new HashMap<>();
        for (String[] group : SYNONYM_GROUPS) {
            List<String> normGroup = new ArrayList<>(group.length);
            for (String item : group) {
                String n = normalize(item);
                if (!n.isEmpty() && !normGroup.contains(n)) normGroup.add(n);
            }
            for (String key : normGroup) {
                Set<String> related = new LinkedHashSet<>(normGroup);
                related.remove(key);
                List<String> existing = map.get(key);
                if (existing != null) related.addAll(existing);
                map.put(key, new ArrayList<>(related));
            }
        }
        return map;
    }

    static String normalize(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.replace("{{", "").replace("}}", "");
        s = Normalizer.normalize(s, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(s.length());
        boolean prevSpace = false;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int type = Character.getType(cp);
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK) {
                continue;
            }
            if (cp == '\u3000' || Character.isWhitespace(cp)) {
                if (!prevSpace && out.length() > 0) {
                    out.append(' ');
                    prevSpace = true;
                }
                continue;
            }
            if (cp >= 0xFF01 && cp <= 0xFF5E) {
                cp -= 0xFEE0;
            }
            switch (cp) {
                case '｛': cp = '{'; break;
                case '｝': cp = '}'; break;
                case '（': cp = '('; break;
                case '）': cp = ')'; break;
                case '【': case '［': cp = '['; break;
                case '】': case '］': cp = ']'; break;
                case '－': case '—': case '–': case '−': cp = '-'; break;
                case '×': cp = 'x'; break;
                default: break;
            }
            String piece = new String(Character.toChars(cp)).toLowerCase(Locale.ROOT);
            out.append(piece);
            prevSpace = false;
        }
        int end = out.length();
        while (end > 0 && out.charAt(end - 1) == ' ') end--;
        return end == out.length() ? out.toString() : out.substring(0, end);
    }

    static String compact(String normalized) {
        if (normalized == null || normalized.isEmpty()) return "";
        StringBuilder out = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); ) {
            int cp = normalized.codePointAt(i);
            i += Character.charCount(cp);
            if (isWordChar(cp)) out.appendCodePoint(cp);
        }
        return out.toString();
    }

    private static boolean isWordChar(int cp) {
        return Character.isLetterOrDigit(cp);
    }

    private static boolean isAsciiAlphaNum(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))) return false;
        }
        return true;
    }

    private static boolean isAsciiWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    private static List<String> tokenize(String rawQuery) {
        String norm = normalize(rawQuery);
        if (norm.isEmpty()) return Collections.emptyList();
        String[] parts = norm.split("[\\s+＋]+");
        List<String> tokens = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String p : parts) {
            String t = p.trim();
            if (!t.isEmpty() && seen.add(t)) tokens.add(t);
        }
        return tokens;
    }

    private static List<String> synonymExpansions(String token) {
        String tComp = compact(token);
        Set<String> expanded = new LinkedHashSet<>();
        List<String> direct = SYNONYMS.get(token);
        if (direct != null) expanded.addAll(direct);
        if (!tComp.isEmpty()) {
            List<String> compDirect = SYNONYMS.get(tComp);
            if (compDirect != null) expanded.addAll(compDirect);
        }
        expanded.remove(token);
        return new ArrayList<>(expanded);
    }

    private static List<String> extractAsciiWords(String norm) {
        List<String> words = new ArrayList<>();
        int n = norm.length();
        int i = 0;
        while (i < n) {
            while (i < n && !isAsciiWordChar(norm.charAt(i))) i++;
            int start = i;
            while (i < n && isAsciiWordChar(norm.charAt(i))) i++;
            if (i - start >= 3) words.add(norm.substring(start, i));
        }
        return words;
    }

    /** Normalized char-to-raw-index map for highlighting and snippet extraction. */
    private static final class Field {
        final String label;
        final String raw;
        final String norm;
        final String comp;
        final int weight;
        final boolean isQuestion;
        final boolean isPrimaryExact;
        List<String> asciiWords;

        Field(String label, String raw, int weight, boolean isQuestion, boolean isPrimaryExact) {
            this.label = label;
            this.raw = raw == null ? "" : raw;
            this.norm = normalize(this.raw);
            this.comp = compact(this.norm);
            this.weight = weight;
            this.isQuestion = isQuestion;
            this.isPrimaryExact = isPrimaryExact;
        }

        List<String> asciiWords() {
            if (asciiWords == null) asciiWords = extractAsciiWords(norm);
            return asciiWords;
        }
    }

    static final class Doc {
        final String id;
        final boolean key;
        final int chapter;
        final int order;
        final String rawQuestion;
        final String normQuestion;
        final String compQuestion;
        final List<Field> fields = new ArrayList<>();
        final String tier1Norm, tier1Comp;
        final String tier2Norm, tier2Comp;

        Doc(String id, boolean key, int chapter, int order,
            String q, String concept, String alias,
            String stem, String chapterTitle, String chapterTag, String kindLabel,
            String a, String optionsText, String why,
            String hint, String tip, String note, String personalNote,
            String ref, String sourceType) {
            this.id = id;
            this.key = key;
            this.chapter = chapter;
            this.order = order;
            this.rawQuestion = q == null ? "" : q;
            Field qf = addField("题干", q, W_PRIMARY, true, true);
            this.normQuestion = qf != null ? qf.norm : "";
            this.compQuestion = qf != null ? qf.comp : "";
            Field cf = addField("考点", concept, W_PRIMARY, false, true);
            Field af = addField("别名", alias, W_PRIMARY, false, true);

            Field sf = addField("背景", stem, W_CONTEXT, false, false);
            Field chf = addField("章节", chapterTitle, W_CONTEXT, false, false);
            Field ctf = addField("章节", chapterTag, W_CONTEXT, false, false);
            Field kf = addField("题型", kindLabel, W_CONTEXT, false, false);

            addField("答案", a, W_BODY, false, false);
            addField("选项", optionsText, W_BODY, false, false);
            addField("解析", why, W_BODY, false, false);

            addField("助记", personalNote, W_META, false, false);
            addField("提示", hint, W_META, false, false);
            addField("要点", tip, W_META, false, false);
            addField("说明", note, W_META, false, false);
            addField("出处", ref, W_META, false, false);
            addField("来源", sourceType, W_META, false, false);

            this.tier1Norm = joinNonEmpty(qf, cf, af);
            this.tier1Comp = compact(tier1Norm);
            this.tier2Norm = joinNonEmpty(sf, chf, ctf, kf);
            this.tier2Comp = compact(tier2Norm);
        }

        private Field addField(String label, String raw, int weight, boolean isQuestion, boolean isPrimaryExact) {
            if (raw == null || raw.isEmpty()) return null;
            Field f = new Field(label, raw, weight, isQuestion, isPrimaryExact);
            if (f.norm.isEmpty()) return null;
            fields.add(f);
            return f;
        }

        private static String joinNonEmpty(Field... fs) {
            StringBuilder sb = new StringBuilder();
            for (Field f : fs) {
                if (f != null && !f.norm.isEmpty()) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(f.norm);
                }
            }
            return sb.toString();
        }
    }

    static final class Result {
        final String id;
        final int score;
        final boolean partial;
        final String snippetLabel;
        final String snippetText;
        final List<String> matchedTokens;

        Result(String id, int score, boolean partial, String snippetLabel, String snippetText, List<String> matchedTokens) {
            this.id = id;
            this.score = score;
            this.partial = partial;
            this.snippetLabel = snippetLabel == null ? "" : snippetLabel;
            this.snippetText = snippetText == null ? "" : snippetText;
            this.matchedTokens = matchedTokens == null ? Collections.emptyList() : matchedTokens;
        }
    }

    static List<Result> search(List<Doc> docs, String rawQuery) {
        if (docs == null || docs.isEmpty()) return Collections.emptyList();
        List<String> tokens = tokenize(rawQuery);
        if (tokens.isEmpty()) {
            List<Result> all = new ArrayList<>(docs.size());
            for (Doc d : docs) all.add(new Result(d.id, 0, false, "", "", Collections.emptyList()));
            return all;
        }
        String wholeNorm = normalize(rawQuery);
        String wholeComp = compact(wholeNorm);
        List<String> tokenComp = new ArrayList<>(tokens.size());
        List<List<String>> tokenSyns = new ArrayList<>(tokens.size());
        for (String t : tokens) {
            tokenComp.add(compact(t));
            tokenSyns.add(synonymExpansions(t));
        }

        List<DocScore> strict = new ArrayList<>();
        List<DocScore> partial = new ArrayList<>();
        int minPartial = (int) Math.ceil(tokens.size() * 0.5);

        for (Doc d : docs) {
            int totalScore = 0;
            int matchedCount = 0;
            List<String> matchedTerms = new ArrayList<>();
            boolean anyInQuestion = false;
            Field bestSnippetField = null;
            String bestSnippetTerm = "";
            int bestSnippetScore = -1;

            for (int ti = 0; ti < tokens.size(); ti++) {
                String tok = tokens.get(ti);
                String tComp = tokenComp.get(ti);
                List<String> syns = tokenSyns.get(ti);
                int bestTokScore = 0;
                Field bestTokField = null;
                String bestTokHit = tok;
                boolean tokInQuestion = false;

                for (Field f : d.fields) {
                    int s = scoreField(f, tok, tComp);
                    String hit = tok;
                    if (s == 0 && !syns.isEmpty()) {
                        for (String syn : syns) {
                            int ss = scoreSynonym(f, syn);
                            if (ss > s) {
                                s = ss;
                                hit = syn;
                            }
                        }
                    }
                    if (s > 0 && f.isQuestion) tokInQuestion = true;
                    if (s > bestTokScore) {
                        bestTokScore = s;
                        bestTokField = f;
                        bestTokHit = hit;
                    }
                }
                if (bestTokScore > 0) {
                    matchedCount++;
                    totalScore += bestTokScore;
                    matchedTerms.add(bestTokHit);
                    if (tokInQuestion) anyInQuestion = true;
                    if (bestTokField != null && !bestTokField.isQuestion && bestTokScore > bestSnippetScore) {
                        bestSnippetScore = bestTokScore;
                        bestSnippetField = bestTokField;
                        bestSnippetTerm = bestTokHit;
                    }
                }
            }
            if (matchedCount == 0) continue;

            if (tokens.size() > 1) {
                if (!wholeNorm.isEmpty() && (d.tier1Norm.contains(wholeNorm) || (!wholeComp.isEmpty() && d.tier1Comp.contains(wholeComp)))) {
                    totalScore += 60;
                } else if (!wholeNorm.isEmpty() && (d.tier2Norm.contains(wholeNorm) || (!wholeComp.isEmpty() && d.tier2Comp.contains(wholeComp)))) {
                    totalScore += 45;
                }
            }
            if (d.key) totalScore += 4;

            String snipLabel = "";
            String snipText = "";
            if (!anyInQuestion && bestSnippetField != null) {
                snipLabel = bestSnippetField.label;
                snipText = extractSnippet(bestSnippetField.raw, bestSnippetTerm, 36);
            } else if (bestSnippetField != null && !tokens.isEmpty()) {
                // If query matches question only partially in multi-token query, still show extra field snippet
                for (int ti = 0; ti < matchedTerms.size(); ti++) {
                    String m = matchedTerms.get(ti);
                    String mc = compact(m);
                    if (!d.normQuestion.contains(m) && (mc.isEmpty() || !d.compQuestion.contains(mc))) {
                        snipLabel = bestSnippetField.label;
                        snipText = extractSnippet(bestSnippetField.raw, bestSnippetTerm, 36);
                        break;
                    }
                }
            }

            DocScore ds = new DocScore(d, totalScore, matchedCount, matchedCount < tokens.size(), snipLabel, snipText, matchedTerms);
            if (matchedCount == tokens.size()) strict.add(ds);
            else if (tokens.size() >= 2 && matchedCount >= minPartial) partial.add(ds);
        }

        List<DocScore> chosen = !strict.isEmpty() ? strict : partial;
        chosen.sort(new Comparator<DocScore>() {
            @Override public int compare(DocScore a, DocScore b) {
                int c = Integer.compare(b.matchedCount, a.matchedCount);
                if (c != 0) return c;
                c = Integer.compare(b.score, a.score);
                if (c != 0) return c;
                c = Integer.compare(a.doc.chapter, b.doc.chapter);
                if (c != 0) return c;
                return Integer.compare(a.doc.order, b.doc.order);
            }
        });
        List<Result> out = new ArrayList<>(chosen.size());
        for (DocScore ds : chosen) {
            out.add(new Result(ds.doc.id, ds.score, ds.partial, ds.snipLabel, ds.snipText, ds.matchedTerms));
        }
        return out;
    }

    private static final class DocScore {
        final Doc doc;
        final int score;
        final int matchedCount;
        final boolean partial;
        final String snipLabel;
        final String snipText;
        final List<String> matchedTerms;
        DocScore(Doc doc, int score, int matchedCount, boolean partial, String snipLabel, String snipText, List<String> matchedTerms) {
            this.doc = doc;
            this.score = score;
            this.matchedCount = matchedCount;
            this.partial = partial;
            this.snipLabel = snipLabel;
            this.snipText = snipText;
            this.matchedTerms = matchedTerms;
        }
    }

    private static int scoreSynonym(Field f, String syn) {
        String sComp = compact(syn);
        if (f.norm.contains(syn) || (!sComp.isEmpty() && f.comp.contains(sComp))) {
            return (int) (f.weight * 0.85);
        }
        return 0;
    }

    private static int scoreField(Field f, String tok, String tComp) {
        if (f.isPrimaryExact && (f.norm.equals(tok) || (!tComp.isEmpty() && f.comp.equals(tComp)))) {
            return 140;
        }
        if (f.norm.contains(tok) || (!tComp.isEmpty() && f.comp.contains(tComp))) {
            return f.weight;
        }
        // Ordered subsequence match on compact text (token len >= 2, compactness >= 0.40)
        if (tComp.length() >= 2 && f.comp.length() >= tComp.length()) {
            float compactness = subsequenceCompactness(tComp, f.comp);
            if (compactness >= 0.40f) {
                return (int) (f.weight * (0.48f + 0.30f * compactness));
            }
        }
        // ASCII edit distance <= 1 for Tier 1 & Tier 2 (token len >= 4)
        if (f.weight >= W_CONTEXT && tComp.length() >= 4 && isAsciiAlphaNum(tComp)) {
            for (String w : f.asciiWords()) {
                if (Math.abs(w.length() - tComp.length()) <= 1 && editDistanceAtMostOne(tComp, w)) {
                    return (int) (f.weight * 0.45f);
                }
            }
        }
        // CJK bigram + char coverage fuzzy match (token len >= 3, coverage >= 0.60, >= 1 bigram hit)
        if (tComp.length() >= 3 && f.comp.length() >= 3) {
            float coverage = bigramFuzzyCoverage(tComp, f.comp);
            if (coverage >= 0.60f) {
                return (int) (f.weight * 0.42f * coverage);
            }
        }
        return 0;
    }

    /** Returns tokenLen / spanLen for the tightest ordered subsequence match, or -1 if none. */
    private static float subsequenceCompactness(String needle, String hay) {
        int nLen = needle.length(), hLen = hay.length();
        char first = needle.charAt(0);
        int bestSpan = Integer.MAX_VALUE;
        int start = hay.indexOf(first);
        while (start >= 0 && start + nLen <= hLen) {
            int j = 1;
            int pos = start + 1;
            while (j < nLen && pos < hLen) {
                if (hay.charAt(pos) == needle.charAt(j)) j++;
                pos++;
            }
            if (j == nLen) {
                int span = pos - start;
                if (span < bestSpan) bestSpan = span;
                if (bestSpan == nLen) break;
            } else {
                break;
            }
            start = hay.indexOf(first, start + 1);
        }
        if (bestSpan == Integer.MAX_VALUE) return -1f;
        return (float) nLen / bestSpan;
    }

    private static float bigramFuzzyCoverage(String needle, String hay) {
        boolean hasBigram = false;
        for (int i = 0; i < needle.length() - 1; i++) {
            String bg = needle.substring(i, i + 2);
            if (hay.indexOf(bg) >= 0) {
                hasBigram = true;
                break;
            }
        }
        if (!hasBigram) return 0f;
        int matched = 0;
        for (int i = 0; i < needle.length(); i++) {
            if (hay.indexOf(needle.charAt(i)) >= 0) matched++;
        }
        return (float) matched / needle.length();
    }

    private static boolean editDistanceAtMostOne(String a, String b) {
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > 1) return false;
        if (la == lb) {
            int diffs = 0;
            for (int i = 0; i < la; i++) {
                if (a.charAt(i) != b.charAt(i) && ++diffs > 1) return false;
            }
            return true;
        }
        String shorter = la < lb ? a : b;
        String longer = la < lb ? b : a;
        int i = 0, j = 0, skips = 0;
        while (i < shorter.length() && j < longer.length()) {
            if (shorter.charAt(i) == longer.charAt(j)) {
                i++;
                j++;
            } else {
                if (++skips > 1) return false;
                j++;
            }
        }
        return true;
    }

    /** Maps each normalized character back to its [rawStart, rawEnd) interval in rawText. */
    private static final class NormMap {
        final String norm;
        final int[] rawStarts;
        final int[] rawEnds;
        NormMap(String norm, int[] rawStarts, int[] rawEnds) {
            this.norm = norm;
            this.rawStarts = rawStarts;
            this.rawEnds = rawEnds;
        }
    }

    private static NormMap buildNormMap(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        int[] starts = new int[raw.length() + 4];
        int[] ends = new int[raw.length() + 4];
        int len = 0;
        int i = 0;
        while (i < raw.length()) {
            if (i + 1 < raw.length()) {
                char c0 = raw.charAt(i), c1 = raw.charAt(i + 1);
                if ((c0 == '{' && c1 == '{') || (c0 == '}' && c1 == '}')) {
                    i += 2;
                    continue;
                }
            }
            int cp = raw.codePointAt(i);
            int charCount = Character.charCount(cp);
            int rawStart = i;
            int rawEnd = i + charCount;
            i = rawEnd;

            int type = Character.getType(cp);
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK) {
                if (len > 0 && rawStart == ends[len - 1]) ends[len - 1] = rawEnd;
                continue;
            }
            // Decompose composed Latin characters with diacritics if any
            String decomp = Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFD);
            for (int k = 0; k < decomp.length(); ) {
                int dcp = decomp.codePointAt(k);
                k += Character.charCount(dcp);
                int dt = Character.getType(dcp);
                if (dt == Character.NON_SPACING_MARK || dt == Character.COMBINING_SPACING_MARK) {
                    continue;
                }
                if (dcp == '\u3000' || Character.isWhitespace(dcp)) dcp = ' ';
                else if (dcp >= 0xFF01 && dcp <= 0xFF5E) dcp -= 0xFEE0;
                switch (dcp) {
                    case '｛': dcp = '{'; break;
                    case '｝': dcp = '}'; break;
                    case '（': dcp = '('; break;
                    case '）': dcp = ')'; break;
                    case '【': case '［': dcp = '['; break;
                    case '】': case '］': dcp = ']'; break;
                    case '－': case '—': case '–': case '−': dcp = '-'; break;
                    case '×': dcp = 'x'; break;
                    default: break;
                }
                String piece = new String(Character.toChars(dcp)).toLowerCase(Locale.ROOT);
                for (int p = 0; p < piece.length(); p++) {
                    if (len >= starts.length) {
                        starts = Arrays.copyOf(starts, starts.length * 2);
                        ends = Arrays.copyOf(ends, ends.length * 2);
                    }
                    sb.append(piece.charAt(p));
                    starts[len] = rawStart;
                    ends[len] = rawEnd;
                    len++;
                }
            }
        }
        return new NormMap(sb.toString(), starts, ends);
    }

    static String extractSnippet(String raw, String term, int windowLen) {
        if (raw == null || raw.isEmpty()) return "";
        String cleaned = raw.replace('\n', ' ').replace('\r', ' ').replace("{{", "").replace("}}", "").trim();
        if (cleaned.length() <= windowLen) return cleaned;
        String normTerm = normalize(term);
        String compTerm = compact(normTerm);
        NormMap nm = buildNormMap(cleaned);
        int hitStart = -1, hitEnd = -1;
        if (!normTerm.isEmpty()) {
            int idx = nm.norm.indexOf(normTerm);
            if (idx >= 0) {
                hitStart = nm.rawStarts[idx];
                hitEnd = nm.rawEnds[Math.min(nm.norm.length() - 1, idx + normTerm.length() - 1)];
            }
        }
        if (hitStart < 0 && !compTerm.isEmpty()) {
            int[] idxMap = new int[nm.norm.length()];
            StringBuilder cb = new StringBuilder();
            for (int i = 0; i < nm.norm.length(); i++) {
                char c = nm.norm.charAt(i);
                if (isWordChar(c)) {
                    idxMap[cb.length()] = i;
                    cb.append(c);
                }
            }
            int cIdx = cb.toString().indexOf(compTerm);
            if (cIdx >= 0) {
                hitStart = nm.rawStarts[idxMap[cIdx]];
                hitEnd = nm.rawEnds[idxMap[Math.min(cb.length() - 1, cIdx + compTerm.length() - 1)]];
            }
        }
        if (hitStart < 0) return cleaned.substring(0, Math.min(cleaned.length(), windowLen)) + "…";
        int center = (hitStart + hitEnd) / 2;
        int start = Math.max(0, center - windowLen / 2);
        int end = Math.min(cleaned.length(), start + windowLen);
        if (end - start < windowLen && start > 0) start = Math.max(0, end - windowLen);
        StringBuilder out = new StringBuilder();
        if (start > 0) out.append('…');
        out.append(cleaned, start, end);
        if (end < cleaned.length()) out.append('…');
        return out.toString();
    }

    static List<int[]> findHighlightRanges(String rawText, List<String> tokens) {
        if (rawText == null || rawText.isEmpty() || tokens == null || tokens.isEmpty()) {
            return Collections.emptyList();
        }
        NormMap nm = buildNormMap(rawText);
        if (nm.norm.isEmpty()) return Collections.emptyList();
        List<int[]> rawRanges = new ArrayList<>();
        // Build compact map once for cross-space matching
        StringBuilder cb = new StringBuilder(nm.norm.length());
        int[] compToNorm = new int[nm.norm.length()];
        for (int i = 0; i < nm.norm.length(); i++) {
            char c = nm.norm.charAt(i);
            if (isWordChar(c)) {
                compToNorm[cb.length()] = i;
                cb.append(c);
            }
        }
        String compStr = cb.toString();

        for (String tok : tokens) {
            String nt = normalize(tok);
            if (nt.isEmpty()) continue;
            boolean found = false;
            int idx = nm.norm.indexOf(nt);
            while (idx >= 0) {
                int s = nm.rawStarts[idx];
                int e = nm.rawEnds[Math.min(nm.norm.length() - 1, idx + nt.length() - 1)];
                if (e > s) rawRanges.add(new int[]{s, e});
                found = true;
                idx = nm.norm.indexOf(nt, idx + Math.max(1, nt.length()));
            }
            if (!found) {
                String ct = compact(nt);
                if (!ct.isEmpty()) {
                    int cIdx = compStr.indexOf(ct);
                    while (cIdx >= 0) {
                        int nStart = compToNorm[cIdx];
                        int nEnd = compToNorm[Math.min(compStr.length() - 1, cIdx + ct.length() - 1)];
                        int s = nm.rawStarts[nStart];
                        int e = nm.rawEnds[nEnd];
                        if (e > s) rawRanges.add(new int[]{s, e});
                        found = true;
                        cIdx = compStr.indexOf(ct, cIdx + Math.max(1, ct.length()));
                    }
                }
            }
            if (!found) {
                for (String syn : synonymExpansions(nt)) {
                    int sIdx = nm.norm.indexOf(syn);
                    while (sIdx >= 0) {
                        int s = nm.rawStarts[sIdx];
                        int e = nm.rawEnds[Math.min(nm.norm.length() - 1, sIdx + syn.length() - 1)];
                        if (e > s) rawRanges.add(new int[]{s, e});
                        found = true;
                        sIdx = nm.norm.indexOf(syn, sIdx + Math.max(1, syn.length()));
                    }
                    if (!found) {
                        String cs = compact(syn);
                        if (!cs.isEmpty()) {
                            int cIdx = compStr.indexOf(cs);
                            while (cIdx >= 0) {
                                int nStart = compToNorm[cIdx];
                                int nEnd = compToNorm[Math.min(compStr.length() - 1, cIdx + cs.length() - 1)];
                                int s = nm.rawStarts[nStart];
                                int e = nm.rawEnds[nEnd];
                                if (e > s) rawRanges.add(new int[]{s, e});
                                found = true;
                                cIdx = compStr.indexOf(cs, cIdx + Math.max(1, cs.length()));
                            }
                        }
                    }
                }
            }
        }
        if (rawRanges.isEmpty()) return Collections.emptyList();
        rawRanges.sort(new Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) {
                int c = Integer.compare(a[0], b[0]);
                return c != 0 ? c : Integer.compare(b[1], a[1]);
            }
        });
        List<int[]> merged = new ArrayList<>();
        int[] cur = rawRanges.get(0);
        for (int i = 1; i < rawRanges.size(); i++) {
            int[] next = rawRanges.get(i);
            if (next[0] <= cur[1]) {
                cur[1] = Math.max(cur[1], next[1]);
            } else {
                merged.add(cur);
                cur = next;
            }
        }
        merged.add(cur);
        return merged;
    }
}
