package cn.zhifan.nativeapp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure Java 8 offline course glossary index built from `terms` and definition cards. */
final class TermIndex {
    private static final Pattern LEADING_NUM = Pattern.compile("^\\d+(?:\\.\\d+)*\\s*");
    private static final Pattern PAREN_ALIAS = Pattern.compile("^([^（(]+?)[（(]([^）)]+)[）)]$");
    private static final Pattern DEF_PREFIX = Pattern.compile(
            "^(?:[\\d.]+\\s*)?(?:什么是|何谓)([\\u4e00-\\u9fa5A-Za-z0-9\\-]{2,12})[？?]");
    private static final Pattern DEF_PROMPT = Pattern.compile(
            "^(?:[\\d.]+\\s*)?(?:什么是|何谓|简述|试述)?([\\u4e00-\\u9fa5A-Za-z0-9\\-]{2,12})(?:的定义|的概念|是指什么|是什么)[？?]?$");
    private static final Pattern ENUM_SPLIT = Pattern.compile("(?:[（(]\\s*1\\s*[）)]|\\n\\s*1[.、]|^\\s*1[.、])");
    private static final Pattern AKA_PATTERN = Pattern.compile(
            "(?:又称|也称|简称|俗称|亦称)(?:为)?[「“]?([\\u4e00-\\u9fa5A-Za-z0-9\\-—]{2,12})[」”]?(?=[，。；、）)或\\s]|$)");
    private static final Pattern AKA_CHAIN = Pattern.compile(
            "^[，,]?\\s*或\\s*([\\u4e00-\\u9fa5A-Za-z0-9\\-]{2,8})(?=[，。；、）)或\\s]|$)");

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "定义", "概念", "原理", "方法", "结构", "特征", "应用", "作用", "意义",
            "公式", "过程", "条件", "影响", "区别", "联系", "原因", "特点", "分类",
            "步骤", "性质", "单位", "时间", "大小", "方向", "变化", "关系", "技术"
    ));

    private static final Set<String> QUALIFIER_TAGS = new HashSet<>(Arrays.asList(
            "电子", "电子显微分析", "x射线", "透射电镜", "扫描电镜",
            "光学", "力学", "热学", "材料", "晶体", "微观", "宏观"
    ));

    private static final Set<String> GENERIC_TAILS = new HashSet<>(Arrays.asList(
            "强度", "吸收", "投影", "分析", "计算", "原理", "结构", "性质", "应用",
            "测定", "测量", "定性分析", "定量分析", "化学态分析", "基本原理",
            "特征", "特点", "分类", "方法", "定义", "概念", "公式", "作用", "意义"
    ));

    private final Map<Character, List<KeyEntry>> buckets;
    private final int totalKeys;

    static final class Match {
        final int start;
        final int end;
        final String id;
        final String key;

        Match(int start, int end, String id, String key) {
            this.start = start;
            this.end = end;
            this.id = id;
            this.key = key;
        }
    }

    private static final class KeyEntry {
        final String rawKey;
        final String compactLowerKey;
        final String id;
        final int priority;
        final boolean asciiOnly;

        KeyEntry(String rawKey, String compactLowerKey, String id, int priority) {
            this.rawKey = rawKey;
            this.compactLowerKey = compactLowerKey;
            this.id = id;
            this.priority = priority;
            this.asciiOnly = isAsciiKey(compactLowerKey);
        }
    }

    private TermIndex(Map<Character, List<KeyEntry>> buckets, int totalKeys) {
        this.buckets = buckets;
        this.totalKeys = totalKeys;
    }

    boolean isEmpty() {
        return totalKeys == 0;
    }

    int size() {
        return totalKeys;
    }

    static TermIndex build(JSONObject bank) {
        if (bank == null) return new TermIndex(Collections.emptyMap(), 0);
        Map<String, KeyEntry> chosen = new HashMap<>();

        for (String group : new String[]{"cards", "quiz"}) {
            JSONArray list = bank.optJSONArray(group);
            if (list == null) continue;
            for (int i = 0; i < list.length(); i++) {
                JSONObject q = list.optJSONObject(i);
                if (q == null) continue;
                String id = q.optString("id").trim();
                String answer = q.optString("a").trim();
                if (id.isEmpty() || answer.isEmpty()) continue;

                String kind = Planner.kind(q);
                String rawQ = LEADING_NUM.matcher(q.optString("q").trim()).replaceFirst("").trim();

                if ("terms".equals(kind)) {
                    registerKey(chosen, rawQ, id, 3);
                    Matcher pm = PAREN_ALIAS.matcher(rawQ);
                    if (pm.matches()) {
                        String outer = pm.group(1).trim();
                        String inner = pm.group(2).trim();
                        if (isPureDigits(inner)) {
                            registerKey(chosen, outer, id, 3);
                        } else {
                            registerKey(chosen, outer, id, 2);
                            if (!QUALIFIER_TAGS.contains(inner.toLowerCase(Locale.ROOT))) {
                                registerKey(chosen, inner, id, 2);
                            }
                        }
                        extractDeAliases(chosen, outer, id);
                    } else {
                        extractDeAliases(chosen, rawQ, id);
                    }
                    if (rawQ.length() <= 14 && (rawQ.indexOf('/') >= 0 || rawQ.indexOf('、') >= 0)) {
                        for (String part : rawQ.split("[/、]")) {
                            registerKey(chosen, part.trim(), id, 2);
                        }
                    }
                    if (rawQ.length() <= 16 && rawQ.indexOf('或') >= 0) {
                        for (String part : rawQ.split("或")) {
                            String trimmed = part.trim();
                            if (trimmed.length() >= 2) registerKey(chosen, trimmed, id, 2);
                        }
                    }
                    String alias = q.optString("alias").trim();
                    if (!alias.isEmpty()) {
                        for (String part : alias.split("[\\s/、,，;；（）()]+")) {
                            registerKey(chosen, part.trim(), id, 2);
                        }
                    }
                    extractAkaAliases(chosen, answer, id);
                } else if ("cards".equals(kind)) {
                    Matcher dm = DEF_PROMPT.matcher(rawQ);
                    if (dm.matches()) {
                        registerKey(chosen, dm.group(1).trim(), id, 1);
                    } else {
                        Matcher pm2 = DEF_PREFIX.matcher(rawQ);
                        if (pm2.find()) {
                            registerKey(chosen, pm2.group(1).trim(), id, 1);
                        }
                    }
                }
            }
        }

        Map<Character, List<KeyEntry>> buckets = new HashMap<>();
        for (KeyEntry entry : chosen.values()) {
            char first = Character.toLowerCase(entry.compactLowerKey.charAt(0));
            List<KeyEntry> list = buckets.get(first);
            if (list == null) {
                list = new ArrayList<>();
                buckets.put(first, list);
            }
            list.add(entry);
        }
        Comparator<KeyEntry> order = new Comparator<KeyEntry>() {
            @Override public int compare(KeyEntry a, KeyEntry b) {
                int c = Integer.compare(b.compactLowerKey.length(), a.compactLowerKey.length());
                if (c != 0) return c;
                c = Integer.compare(b.priority, a.priority);
                return c != 0 ? c : a.id.compareTo(b.id);
            }
        };
        for (List<KeyEntry> list : buckets.values()) {
            list.sort(order);
        }
        return new TermIndex(buckets, chosen.size());
    }

    private static void extractDeAliases(Map<String, KeyEntry> chosen, String title, String id) {
        if (title == null) return;
        int firstDe = title.indexOf('的');
        if (firstDe <= 0 || firstDe >= title.length() - 1) return;
        String compact = title.replace("的", "");
        registerKey(chosen, compact, id, 2);

        int lastDe = title.lastIndexOf('的');
        String tail = title.substring(lastDe + 1).trim();
        if (tail.length() >= 2 && tail.length() <= 10 && !GENERIC_TAILS.contains(tail)) {
            registerKey(chosen, tail, id, 1);
        }
    }

    private static void extractAkaAliases(Map<String, KeyEntry> chosen, String answer, String id) {
        if (answer == null || answer.isEmpty()) return;
        String head = answer;
        Matcher split = ENUM_SPLIT.matcher(answer);
        if (split.find()) {
            head = answer.substring(0, split.start());
        }
        head = head.trim();
        if (head.isEmpty()) return;
        Matcher m = AKA_PATTERN.matcher(head);
        while (m.find()) {
            String aka = m.group(1).trim();
            if (isValidAka(aka)) {
                registerKey(chosen, aka, id, 2);
            }
            int cursor = m.end();
            while (cursor < head.length()) {
                Matcher cm = AKA_CHAIN.matcher(head.substring(cursor));
                if (!cm.find()) break;
                String extra = cm.group(1).trim();
                if (isValidAka(extra)) {
                    registerKey(chosen, extra, id, 2);
                }
                cursor += cm.end();
            }
        }
    }

    private static boolean isValidAka(String aka) {
        if (aka == null || aka.length() < 2) return false;
        if (aka.indexOf('—') >= 0 && aka.length() > 10) return false;
        if (STOP_WORDS.contains(aka) || GENERIC_TAILS.contains(aka)) return false;
        return true;
    }

    private static String stripSpacesLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t' || c == '\u00A0' || c == '\u3000') continue;
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    private static void registerKey(Map<String, KeyEntry> chosen, String raw, String id, int priority) {
        if (raw == null) return;
        String key = raw.trim();
        String compact = stripSpacesLower(key);
        if (compact.length() < 2 || compact.length() > 16) return;
        if (isPureDigits(compact)) return;
        if (STOP_WORDS.contains(compact)) return;
        KeyEntry existing = chosen.get(compact);
        if (existing == null || priority > existing.priority) {
            chosen.put(compact, new KeyEntry(key, compact, id, priority));
        }
    }

    static Set<String> spoilerKeys(JSONObject q, boolean open) {
        if (open || q == null) return Collections.emptySet();
        String ans = q.optString("a").trim();
        if (ans.length() < 2 || ans.length() > 14) return Collections.emptySet();
        Set<String> blocked = new HashSet<>();
        addBlocked(blocked, ans);
        Matcher pm = PAREN_ALIAS.matcher(ans);
        if (pm.matches()) {
            addBlocked(blocked, pm.group(1));
            addBlocked(blocked, pm.group(2));
        }
        return blocked;
    }

    private static void addBlocked(Set<String> blocked, String raw) {
        if (raw == null) return;
        String clean = raw.trim();
        if (clean.endsWith("。") || clean.endsWith(".")) {
            clean = clean.substring(0, clean.length() - 1).trim();
        }
        String compact = stripSpacesLower(clean);
        if (compact.length() >= 2 && compact.length() <= 16) {
            blocked.add(compact);
        }
    }

    List<Match> findMatches(String text, String selfId, Set<String> blockedKeys) {
        if (text == null || text.isEmpty() || buckets.isEmpty()) return Collections.emptyList();
        int len = text.length();
        List<Match> matches = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        int i = 0;
        while (i < len) {
            char c = Character.toLowerCase(text.charAt(i));
            List<KeyEntry> list = buckets.get(c);
            if (list == null) {
                i++;
                continue;
            }
            KeyEntry matched = null;
            int matchedEnd = -1;
            int suppressEnd = -1;
            for (int k = 0; k < list.size(); k++) {
                KeyEntry entry = list.get(k);
                if (i + entry.compactLowerKey.length() > len) continue;
                int end = matchSpan(text, i, entry.compactLowerKey);
                if (end < 0) continue;
                if (entry.asciiOnly) {
                    boolean leftOk = i == 0 || !isAsciiAlphaNum(text.charAt(i - 1));
                    boolean rightOk = (end == len) || !isAsciiAlphaNum(text.charAt(end));
                    if (!leftOk || !rightOk) continue;
                }
                if (entry.id.equals(selfId) || (blockedKeys != null && blockedKeys.contains(entry.compactLowerKey))) {
                    suppressEnd = end;
                    break;
                }
                if (seenIds.contains(entry.id)) continue;
                matched = entry;
                matchedEnd = end;
                break;
            }
            if (suppressEnd > i) {
                i = suppressEnd;
            } else if (matched != null) {
                matches.add(new Match(i, matchedEnd, matched.id, matched.rawKey));
                seenIds.add(matched.id);
                i = matchedEnd;
            } else {
                i++;
            }
        }
        return matches;
    }

    /** Space-flexible case-insensitive match starting at `start`. Skips horizontal spaces
     *  only between matched chars; returns exact end offset in `text`, or -1 on mismatch. */
    private static int matchSpan(String text, int start, String compactLowerKey) {
        int textLen = text.length();
        int keyLen = compactLowerKey.length();
        int ti = start;
        int ki = 0;
        while (ki < keyLen) {
            if (ti >= textLen) return -1;
            char tc = text.charAt(ti);
            if (ki > 0 && (tc == ' ' || tc == '\u00A0')) {
                ti++;
                continue;
            }
            if (Character.toLowerCase(tc) != compactLowerKey.charAt(ki)) {
                return -1;
            }
            ti++;
            ki++;
        }
        return ti;
    }

    private static boolean isPureDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return false;
        }
        return true;
    }

    private static boolean isAsciiKey(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-')) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAsciiAlphaNum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}
