package cn.zhifan.nativeapp;

import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

import java.io.StringReader;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Course interchange shared by the import preview and the local course store.
 * Matches the stable identifiers in courses.js, including independent questions
 * that were originally imported before common stems were added.
 */
final class BankIO {
    private static final int MAX_TEXT = 2 * 1024 * 1024, MAX_FILE = 48 * 1024 * 1024;
    private static final String[] GROUPS = {"cards", "quiz"};
    private static final String[] FILES = {"figureFiles", "referenceFiles"};
    private static final String[] REFS = {"figureIds", "imageIds"};
    private static final Set<String> RESERVED = new HashSet<>(Arrays.asList(
        "prototype", "constructor", "hasOwnProperty", "__proto__", "isPrototypeOf", "toString",
        "toLocaleString", "valueOf", "propertyIsEnumerable", "__defineGetter__", "__defineSetter__",
        "__lookupGetter__", "__lookupSetter__"));
    private static final Pattern ID = Pattern.compile("[a-zA-Z][a-zA-Z0-9_-]{0,127}");
    private static final Pattern PHOTO = Pattern.compile("[a-zA-Z0-9_-]{1,64}");
    private static final Pattern BLANK = Pattern.compile("\\{\\{([^{}]+)\\}\\}");
    private static final Pattern FILE = Pattern.compile("(?i)[^\\\\/:*?\"<>|\\x00-\\x1f]+\\.(jpe?g|png|gif|webp)");
    private static final Pattern FENCE = Pattern.compile("(?im)^[ \\t]*\u0060{3}[A-Za-z0-9_-]*[ \\t]*\\r?\\n([\\s\\S]*?)^[ \\t]*\u0060{3}[ \\t]*\\r?$");
    private static final Pattern START = Pattern.compile("\\{\\s*\"(?:课程|题目|进度|id|title|origin|defaults|images|topics|cards|quiz)\"\\s*:");
    private static final Pattern HAS_AI = Pattern.compile("\"(?:课程|题目)\"\\s*:");
    private static final Pattern PROMPT_MARKER = Pattern.compile("你是课程题库整理助手|格式示例（仅演示格式");
    private static final Pattern THINK = Pattern.compile("(?is)<think>.*?</think>");

    private BankIO() {}

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    private static String field(Object s) {
        return s instanceof String ? ((String)s).trim() : "";
    }

    private static String str(JSONObject obj, String key) {
        return field(obj.opt(key));
    }

    private static boolean number(Object x, int min, int max) {
        if (!(x instanceof Number)) return false;
        double v = ((Number)x).doubleValue();
        return v >= min && v <= max && v == (int)v;
    }

    private static boolean date(String s) {
        try { return s.length() == 10 && LocalDate.parse(s).toString().equals(s); }
        catch (RuntimeException e) { return false; }
    }

    private static JSONArray array(JSONObject obj, String key) throws JSONException {
        if (!obj.has(key)) obj.put(key, new JSONArray());
        check(obj.optJSONArray(key) != null, key + " 应为数组。");
        return obj.getJSONArray(key);
    }

    private static String unwrap(String raw) {
        check(raw != null && raw.length() > 0, "请选择非空题库。");
        check(raw.length() <= MAX_FILE, "题库不能超过 48 MiB。");
        if (raw.charAt(0) == '\ufeff') raw = raw.substring(1);
        raw = THINK.matcher(raw).replaceAll("");
        String text = raw.trim();
        if ((text.startsWith("{") && text.endsWith("}")) || text.startsWith("[")) return raw;
        Matcher m = FENCE.matcher(text);
        List<String> fences = new ArrayList<>();
        while (m.find()) fences.add(m.group(1).trim());
        if (fences.size() == 1) return fences.get(0);
        if (fences.size() > 1) {
            List<String> bankBlocks = new ArrayList<>();
            for (String block : fences) {
                if (START.matcher(block).find()) bankBlocks.add(block);
            }
            if (bankBlocks.size() == 1) return bankBlocks.get(0);
            throw new IllegalArgumentException("一次只能导入一批，请分别复制每段 JSON。");
        }
        Matcher start = START.matcher(text);
        int end = text.lastIndexOf('}');
        if (start.find() && end > start.start() && !text.substring(0, start.start()).contains("\t"))
            return text.substring(start.start(), end + 1);
        return raw;
    }

    // Android's JSONObject(String) accepts invalid JSON and ignores trailing
    // input. Read tokens strictly before accepting a full replacement bank.
    private static Object read(JsonReader r, int depth) throws Exception {
        check(depth <= 32, "题库的嵌套层数过多。");
        switch (r.peek()) {
            case BEGIN_OBJECT:
                JSONObject o = new JSONObject();
                r.beginObject();
                while (r.hasNext()) {
                    String key = r.nextName();
                    check(!RESERVED.contains(key), "题库含有不允许的字段名。");
                    check(!o.has(key), "题库含有重复字段 " + key + "，请核对。");
                    o.put(key, read(r, depth + 1));
                }
                r.endObject();
                return o;
            case BEGIN_ARRAY:
                JSONArray a = new JSONArray();
                r.beginArray();
                while (r.hasNext()) a.put(read(r, depth + 1));
                r.endArray();
                return a;
            case STRING: return r.nextString();
            case BOOLEAN: return r.nextBoolean();
            case NUMBER:
                String n = r.nextString();
                try { return Long.parseLong(n); }
                catch (NumberFormatException e) { return Double.parseDouble(n); }
            case NULL: r.nextNull(); return JSONObject.NULL;
            default: throw new IllegalArgumentException("JSON 格式有误。");
        }
    }

    private static String stripTrailingCommas(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean inStr = false, escape = false;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (inStr) {
                out.append(c);
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') {
                inStr = true;
                out.append(c);
                continue;
            }
            if (c == ',') {
                int j = i + 1;
                while (j < len && Character.isWhitespace(s.charAt(j))) j++;
                if (j < len && (s.charAt(j) == '}' || s.charAt(j) == ']')) continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    static JSONObject object(String text) throws Exception {
        try {
            return parseStrict(text);
        } catch (IllegalArgumentException e) {
            if (!e.getMessage().startsWith("JSON 格式有误")) throw e;
            String cleaned = stripTrailingCommas(text);
            if (cleaned.equals(text)) throw e;
            return parseStrict(cleaned);
        }
    }

    private static boolean looksTruncatedJson(String s) {
        if (s == null) return false;
        String trimmed = s.trim();
        if (trimmed.isEmpty()) return false;
        boolean inStr = false, escape = false;
        int depth = 0;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (inStr) {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') inStr = true;
            else if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') depth--;
        }
        return inStr || depth > 0 || (trimmed.startsWith("{") && !trimmed.endsWith("}"));
    }

    static boolean looksLikeBank(String raw) {
        if (raw == null || raw.length() < 24 || raw.length() > MAX_TEXT) return false;
        if (PROMPT_MARKER.matcher(raw).find()) return false;
        String text = THINK.matcher(raw).replaceAll("").trim();
        if (text.isEmpty()) return false;
        boolean hasMarker = HAS_AI.matcher(text).find()
                || (text.contains("\"cards\"") || text.contains("\"quiz\""));
        if (!hasMarker) return false;
        Matcher m = FENCE.matcher(text);
        while (m.find()) {
            String body = m.group(1).trim();
            if (START.matcher(body).find()) return true;
        }
        return START.matcher(text).find();
    }

    static String clipboardPreviewTitle(String raw) {
        if (!looksLikeBank(raw)) return "";
        String t = aiTitle(raw);
        if (t != null && !t.isEmpty()) return t;
        try {
            JSONObject obj = object(unwrap(raw));
            String title = str(obj, "title");
            return title == null ? "" : title;
        } catch (Exception e) {
            return "";
        }
    }

    private static JSONObject parseStrict(String text) throws Exception {
        try (JsonReader r = new JsonReader(new StringReader(text))) {
            Object d = read(r, 0);
            check(d instanceof JSONObject && r.peek() == JsonToken.END_DOCUMENT, "请只提供一份完整的题库 JSON 对象。");
            return (JSONObject)d;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            if (looksTruncatedJson(text)) {
                throw new IllegalArgumentException("AI 回复可能太长被截断了（结尾括号未闭合）。请点下方「复制纠错话术发给 AI」，让它把每批减到 10 题后重新输出。");
            }
            throw new IllegalArgumentException("JSON 格式有误，请检查双引号、换行转义、括号和逗号，或点下方「复制纠错话术发给 AI」让它修正。");
        }
    }

    static String aiTitle(String raw) {
        try {
            if (raw == null || raw.length() > MAX_FILE || !HAS_AI.matcher(raw).find()) return null;
            String text = unwrap(raw);
            if (text.length() > MAX_TEXT) return null;
            JSONObject obj = object(text);
            String title = str(obj, "课程");
            return title.isEmpty() ? null : title;
        } catch (Exception e) { return null; }
    }

    static JSONObject parse(String raw, JSONObject existing) throws Exception {
        String text = unwrap(raw);
        String body = text.trim();
        JSONObject data;
        if (body.startsWith("{") || body.startsWith("[")) {
            try {
                data = object(text);
            } catch (IllegalArgumentException e) {
                // TSV math questions can start with a bracket.
                int end = body.indexOf('\n');
                if (body.indexOf('\t') < 0 || (end >= 0 && body.indexOf('\t') >= end)) throw e;
                return validate(tsv(text), false);
            }
            boolean fromMerge = false;
            if (data.has("课程") || data.has("题目")) {
                check(text.length() <= MAX_TEXT, "AI 题库文字过长，请分批导入。");
                data = merge(data, existing);
                fromMerge = true;
            }
            return validate(data, fromMerge);
        } else {
            data = tsv(text);
        }
        return validate(data, false);
    }

    private static String label(String s) {
        int n = 0x811c9dc5, m = 5381;
        for (int i = 0; i < s.length(); i++) {
            n = (n ^ s.charAt(i)) * 16777619;
            m = (m * 33) ^ s.charAt(i);
        }
        return Long.toString(n & 0xffffffffL, 36) + "-" + Long.toString(m & 0xffffffffL, 36);
    }

    static String aiId(String title) { return "ai-" + label(title.trim()); }

    private static int chapter(JSONArray topics, String title) {
        if (title.isEmpty()) title = "未分章";
        for (int i = 0; i < topics.length(); i++)
            if (title.equals(field(topics.opt(i)))) return i + 1;
        topics.put(title);
        return topics.length();
    }

    private static JSONObject tsv(String text) throws Exception {
        check(text.length() <= MAX_TEXT, "题库文字过长，请拆成多份。");
        String title = "";
        JSONArray topics = new JSONArray(), cards = new JSONArray();
        Set<String> ids = new TreeSet<>();
        int row = 0;
        for (String line : text.split("\\r\\n?|\\n")) {
            row++;
            if (line.trim().isEmpty()) continue;
            if (title.isEmpty() && cards.length() == 0 && !line.contains("\t") && line.trim().startsWith("#")) {
                title = line.trim().substring(1).trim();
                check(!title.isEmpty(), "请在 # 后填写课程名称。");
                continue;
            }
            String[] fields = line.split("\\t", -1);
            check((fields.length == 2 || fields.length == 3) && !fields[0].trim().isEmpty() && !fields[1].trim().isEmpty(),
                "第 " + row + " 行应为问题、答案和可选章节，列之间用制表符分隔。也可直接导入 JSON。");
            String q = fields[0].trim();
            int ch = chapter(topics, fields.length == 3 ? fields[2].trim() : "");
            String id = "q-" + label(topics.getString(ch - 1) + "\t" + q);
            check(ids.add(id), "第 " + row + " 行在同一章重复了相同题干。");
            check(ids.size() <= 5000, "每套题库最多 5,000 题。");
            cards.put(new JSONObject().put("id", id).put("ch", ch).put("q", q).put("a", fields[1].trim()));
        }
        check(!ids.isEmpty(), "请至少提供一道题。");
        String id = "txt-" + label(title.isEmpty() ? "items:" + String.join(",", ids) : "title:" + title);
        if (title.isEmpty()) {
            String q = cards.getJSONObject(0).getString("q");
            title = "练习 · " + q.substring(0, Math.min(20, q.length()));
        }
        return new JSONObject().put("id", id).put("title", title).put("topics", topics).put("cards", cards);
    }

    private static String type(String name, String prefix) {
        switch (name.replaceFirst("题$", "")) {
            case "闪卡": case "记忆闪卡": return "cards";
            case "名词解释": return "terms";
            case "计算": return "math";
            case "挖空": case "填空": return "cloze";
            case "单选": case "选择": return "quiz";
            case "判断": return "judge";
            default: throw new IllegalArgumentException(prefix + "的题型须为闪卡、名词解释、挖空、计算、单选或判断。");
        }
    }

    private static boolean flag(Object value, boolean judge, String prefix) {
        if (!judge && (value == null || value == JSONObject.NULL || "".equals(value))) return false;
        String s = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        if (s.matches("true|对|正确|是|√|✓|✔") || (!judge && s.matches("重点|1"))) return true;
        if (s.matches("false|错|错误|否|×|✗|✘") || (!judge && s.matches("非重点|0"))) return false;
        throw new IllegalArgumentException(prefix + (judge ? "的判断答案请写“正确”或“错误”。" : "的重点请用 true 或 false。"));
    }

    private static final Pattern MARK = Pattern.compile("^(?:[（(]([a-dA-DＡ-Ｄａ-ｄ])[)）]|([a-dA-DＡ-Ｄａ-ｄ])[.．、:：)）\\s])\\s*");
    private static final Pattern ANSWER = Pattern.compile("^[（(]?([a-dA-DＡ-Ｄａ-ｄ])(?:[)）.．、:：]\\s*|\\s+|$)(.*)$");
    private static final Pattern REF_PAGE_P = Pattern.compile("(?i)(?:^|[^A-Za-z0-9])P\\.?\\s*(\\d{1,4})(?!\\d)");
    private static final Pattern REF_PAGE_ZH = Pattern.compile("第\\s*(\\d{1,4})\\s*页");

    static int extractPage(String ref) {
        if (ref == null || ref.isEmpty()) return 0;
        for (Pattern pattern : new Pattern[]{REF_PAGE_P, REF_PAGE_ZH}) {
            Matcher m = pattern.matcher(ref);
            if (m.find()) {
                try {
                    int p = Integer.parseInt(m.group(1));
                    if (p >= 1 && p <= 9999) return p;
                } catch (NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    private static int letter(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toUpperCase(Locale.ROOT).charAt(0) - 'A';
    }

    private static void choice(JSONObject x, JSONObject row, String prefix) throws JSONException {
        JSONArray raw = row.optJSONArray("选项");
        check(raw != null && raw.length() == 4, prefix + "单选需要四个不同的选项。");
        List<String> options = new ArrayList<>();
        Matcher[] marks = new Matcher[4];
        boolean labelled = true;
        for (int i = 0; i < 4; i++) {
            String s = field(raw.opt(i));
            options.add(s);
            marks[i] = MARK.matcher(s);
            if (!marks[i].find()) labelled = false;
        }
        if (labelled) for (int i = 0; i < 4; i++) {
            Matcher m = marks[i];
            check(letter(m.group(1) == null ? m.group(2) : m.group(1)) == i, prefix + "的选项序号请按 A、B、C、D 排列。");
            options.set(i, options.get(i).substring(m.end()));
        }
        check(!options.contains("") && new HashSet<>(options).size() == 4, prefix + "单选需要四个不同且非空的选项。");
        String a = str(row, "答案");
        Matcher m = ANSWER.matcher(a);
        boolean marker = m.matches();
        int answer = marker ? letter(m.group(1)) : options.indexOf(a);
        check(answer >= 0 && (!marker || m.group(2).isEmpty() || m.group(2).equals(options.get(answer))),
            prefix + "的答案应为与选项一致的 A、B、C 或 D。");
        x.put("options", new JSONArray(options)).put("answer", answer);
    }

    private static void stem(JSONObject x, String prefix) throws JSONException {
        if (!x.has("stem")) return;
        check(x.opt("stem") instanceof String, prefix + "的公共题干应为文本。");
        String stem = str(x, "stem"), q = str(x, "q");
        if (stem.isEmpty() || stem.equals(q)) { x.remove("stem"); return; }
        check(!"cloze".equals(x.optString("kind")) || !BLANK.matcher(stem).find(), prefix + "的公共题干提前可见，请把 {{答案}} 移到小题问题中。");
        x.put("stem", stem);
        if (q.startsWith(stem)) {
            String rest = q.substring(stem.length());
            if ("。！？：:；;".indexOf(stem.charAt(stem.length() - 1)) >= 0 ||
                Character.isWhitespace(rest.charAt(0)) || "（(【".indexOf(rest.charAt(0)) >= 0)
                x.put("q", rest.trim());
        }
    }

    private static void cloze(String q, String prefix) {
        Matcher m = BLANK.matcher(q);
        boolean ok = m.find();
        if (ok) do { if (m.group(1).trim().isEmpty()) ok = false; } while (m.find());
        String rest = m.replaceAll("");
        check(ok && !rest.contains("{") && !rest.contains("}"), prefix + "的挖空须用 {{答案}} 标出每个空，不能有其他花括号。");
    }

    private static JSONObject translate(JSONObject row, int i) throws Exception {
        String prefix = "第 " + i + " 题";
        check(row != null, prefix + "必须是完整的题目对象。");
        String kind = type(str(row, "题型"), prefix);
        String q = str(row, "问题");
        check(!q.isEmpty(), prefix + "缺少“问题”。");
        JSONObject x = new JSONObject().put("q", q).put("key", flag(row.opt("重点"), false, prefix)).put("ref", str(row, "出处"));
        if (!kind.equals("quiz") && !kind.equals("judge")) x.put("kind", kind);
        for (String s : new String[]{"公共题干", "大题题干", "stem"}) if (row.has(s)) {
            check(!x.has("stem") || row.get(s).equals(x.opt("stem")), prefix + "有多个不同的公共题干，请核对后只保留一个。");
            x.put("stem", row.get(s));
        }
        stem(x, prefix);
        check(!str(x, "stem").matches("(同上|同上题|见上题|见前题|同前题|略)[。.]?"), prefix + "的公共题干请写全原文，不能引用上题。");
        if (kind.equals("judge") || kind.equals("quiz")) {
            if (kind.equals("judge")) {
                x.put("options", new JSONArray().put("正确").put("错误"));
                x.put("answer", flag(row.opt("答案"), true, prefix) ? 0 : 1);
            } else choice(x, row, prefix);
            check(!str(row, "解析").isEmpty(), prefix + "缺少“解析”，请写明正确答案的依据。");
            x.put("why", str(row, "解析"));
        } else if (kind.equals("cloze")) {
            cloze(str(x, "q"), prefix);
        } else {
            Object a = row.opt("答案");
            String answer = a instanceof Number ? JSONObject.numberToString((Number)a) : field(a);
            check(!answer.isEmpty(), prefix + "缺少“答案”。");
            x.put("a", answer);
        }
        for (String[] f : new String[][]{{"考点","concept"},{"来源","sourceType"},{"说明","note"},{"提示","hint"}})
            if (!str(row, f[0]).isEmpty()) x.put(f[1], str(row, f[0]));
        int prio = parsePriority(row);
        if (prio > 0) x.put("priority", prio);
        if (str(x, "sourceType").contains("变式")
                || (row.has("变式") && flag(row.opt("变式"), false, prefix))) {
            x.put("variant", true);
        }
        if (!x.has("page")) {
            int p = extractPage(str(x, "ref"));
            if (p > 0) x.put("page", p);
        }
        for (int j = 0; j < FILES.length; j++) {
            String key = j == 0 ? "题图" : "参考图";
            Object val = row.opt(key);
            if (row.isNull(key) || "".equals(val)) continue;
            JSONArray list = val instanceof JSONArray ? (JSONArray)val : new JSONArray().put(val);
            Set<String> names = new LinkedHashSet<>();
            for (int k = 0; k < list.length(); k++) {
                String s = field(list.opt(k));
                check(FILE.matcher(s).matches(), prefix + "的" + key + "请用不带路径的图片文件名，例如 图1.jpg。");
                names.add(s);
            }
            if (!names.isEmpty()) x.put(FILES[j], new JSONArray(names));
        }
        return x;
    }

    // Match JS JSON.stringify for signatures. Android's JSONArray.toString
    // escapes slashes (e.g. m/s), which would change IDs across platforms.
    private static int parsePriority(JSONObject row) {
        for (String key : new String[]{"重要度", "优先级", "priority"}) {
            if (!row.has(key) || row.isNull(key)) continue;
            Object v = row.opt(key);
            if (v instanceof Number) {
                int n = ((Number) v).intValue();
                if (n >= 1 && n <= 3) return n;
            }
            String s = field(v);
            if ("3".equals(s) || "高".equals(s) || "必考".equals(s) || "核心".equals(s)) return 3;
            if ("2".equals(s) || "中".equals(s) || "高频".equals(s)) return 2;
            if ("1".equals(s) || "低".equals(s) || "拓展".equals(s) || "一般".equals(s)) return 1;
        }
        return 0;
    }

    private static String signature(JSONObject x, JSONArray topics) throws JSONException {
        JSONArray opts = x.optJSONArray("options");
        String kind = opts == null ? x.optString("kind", "cards") : opts.length() == 2 ? "judge" : "quiz";
        List<String> parts = new ArrayList<>(Arrays.asList(kind, topics.getString(x.getInt("ch") - 1).trim(), str(x, "q")));
        if (x.has("stem")) parts.add(str(x, "stem"));
        StringBuilder sb = new StringBuilder("[");
        for (String s : parts) {
            if (sb.length() > 1) sb.append(',');
            sb.append(JSONObject.quote(s).replace("\\/", "/"));
        }
        return sb.append(']').toString();
    }

    private static String answer(JSONObject x) throws JSONException {
        return x.has("options") ? x.getJSONArray("options").getString(x.getInt("answer")).trim() : str(x, "a");
    }

    static boolean matchesAiExisting(String title, JSONObject existing) {
        if (title == null || title.trim().isEmpty() || existing == null) return false;
        String t = title.trim();
        String existingId = existing.optString("id");
        return aiId(t).equals(existingId)
                || (existingId.startsWith("ai-") && t.equals(existing.optString("title")));
    }

    private static JSONObject merge(JSONObject raw, JSONObject existing) throws Exception {
        String title = str(raw, "课程");
        check(!title.isEmpty(), "缺少“课程”，请填写这套题库的课程名称。");
        JSONArray rows = raw.optJSONArray("题目");
        check(rows != null && rows.length() > 0, "“题目”应是包含至少一道题的数组。");
        check(rows.length() <= 5000, "每套题库最多 5,000 题，请按课程拆分。");
        JSONObject data;
        if (existing == null) {
            data = new JSONObject().put("id", aiId(title)).put("title", title)
                .put("defaults", new JSONObject().put("goal","memory").put("date","").put("minutes",15));
        } else {
            check(matchesAiExisting(title, existing),
                "课程没有匹配，请核对两批的“课程”名称。");
            // Detached preview, with the large immutable image strings shared.
            data = new JSONObject();
            for (Iterator<String> it = existing.keys(); it.hasNext();) {
                String key = it.next();
                if (!key.equals("images") && !key.equals("imageIndex")) data.put(key, existing.get(key));
            }
            data = new JSONObject(data.toString());
            JSONObject photos = existing.optJSONObject("images");
            if (photos != null) {
                JSONObject copy = new JSONObject();
                for (Iterator<String> it = photos.keys(); it.hasNext();) {
                    String key = it.next();
                    copy.put(key, photos.get(key));
                }
                data.put("images", copy);
            }
            JSONObject index = existing.optJSONObject("imageIndex");
            if (index != null) {
                JSONObject copyIdx = new JSONObject();
                for (Iterator<String> it = index.keys(); it.hasNext();) {
                    String key = it.next();
                    copyIdx.put(key, index.get(key));
                }
                data.put("imageIndex", copyIdx);
            }
        }
        JSONArray topics = array(data, "topics");
        Map<String,String> seen = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (String group : GROUPS) {
            JSONArray list = array(data, group);
            for (int i = 0; i < list.length(); i++) {
                JSONObject x = list.getJSONObject(i);
                seen.put(signature(x, topics), answer(x));
                ids.add(x.getString("id"));
            }
        }
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            JSONObject x = translate(row, i + 1);
            x.put("ch", chapter(topics, str(row, "章节")));
            String sig = signature(x, topics), a = answer(x);
            if (seen.containsKey(sig)) {
                check(a.equals(seen.get(sig)), "第 " + (i+1) + " 题与同章已有题目答案冲突，请核对后再导入。原题未更改。");
                continue;
            }
            seen.put(sig, a);
            String base = "q-" + label(sig), id = base;
            for (int j = 2; !ids.add(id); j++) id = base + "-" + j;
            data.getJSONArray(x.has("options") ? "quiz" : "cards").put(x.put("id", id));
        }
        data.put("aiProgress", str(raw, "进度"));
        bindImages(data, Collections.emptyMap());
        return data;
    }

    private static void refs(JSONArray list, Set<String> ids, String key) {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < list.length(); i++) {
            String id = field(list.opt(i));
            check(ids.contains(id) && seen.add(id), key + " 存在重复或不存在的题号。");
        }
    }

    private static void plan(JSONObject d, Set<String> ids, Set<String> choices, int count) throws Exception {
        JSONObject exam = d.optJSONObject("exam");
        if (d.has("exam")) {
            check(exam != null && date(str(exam, "date")), "请核对考试日期，格式为 YYYY-MM-DD。");
            refs(array(exam, "classroom"), choices, "课堂选择题 classroom");
            JSONArray stars = array(exam, "stars"), phases = array(exam, "plan");
            for (int i = 0; i < stars.length(); i++) check(number(stars.opt(i), 1, Integer.MAX_VALUE), "stars 应为页码数组。");
            String previous = "";
            for (int i = 0; i < phases.length(); i++) {
                JSONArray phase = phases.optJSONArray(i);
                check(phase != null && (phase.length() == 3 || phase.length() == 4), "计划请按截止日期、名称、任务、可选设置排列。");
                String end = field(phase.opt(0));
                check(date(end) && previous.compareTo(end) < 0 && end.compareTo(str(exam,"date")) <= 0 &&
                    !field(phase.opt(1)).isEmpty() && !field(phase.opt(2)).isEmpty(), "请按截止日期排列学习计划并填写任务。");
                previous = end;
                if (phase.length() == 3) continue;
                JSONObject spec = phase.optJSONObject(3);
                check(spec != null, "计划的第 4 项应为设置对象。");
                if (spec.has("title")) check(!str(spec, "title").isEmpty(), "阶段名称不能为空。");
                if (spec.has("focus")) refs(array(spec, "focus"), ids, "阶段重点 focus");
                if (spec.has("chapters")) {
                    JSONArray ch = array(spec, "chapters");
                    for (int j = 0; j < ch.length(); j++) check(number(ch.opt(j),1,count), "计划中的章节号无效。");
                }
            }
        }
        if (d.has("defaults")) {
            JSONObject def = d.optJSONObject("defaults");
            check(def != null, "defaults 应为计划对象。");
            if (def.has("minutes")) check(number(def.opt("minutes"),5,120), "每日时间应为 5 至 120 分钟的整数。");
            if (def.has("goal")) check(str(def,"goal").matches("memory|exam|apply"), "请检查学习目标 goal。");
            if (!str(def, "date").isEmpty()) check(date(str(def,"date")), "请检查默认日期。");
            else if (str(def, "goal").equals("exam")) check(exam != null, "考试目标需要考试日期 YYYY-MM-DD。");
        }
    }

    static boolean isValidImageId(String id) {
        return id != null && PHOTO.matcher(id).matches() && !RESERVED.contains(id);
    }

    static boolean hasImage(JSONObject data, String id) {
        if (data == null || id == null || id.isEmpty()) return false;
        JSONObject images = data.optJSONObject("images");
        if (images != null && images.has(id)) return true;
        JSONObject index = data.optJSONObject("imageIndex");
        return index != null && index.has(id);
    }

    static int imageCount(JSONObject data) {
        if (data == null) return 0;
        Set<String> seen = new HashSet<>();
        JSONObject images = data.optJSONObject("images");
        if (images != null) {
            for (Iterator<String> it = images.keys(); it.hasNext();) seen.add(it.next());
        }
        JSONObject index = data.optJSONObject("imageIndex");
        if (index != null) {
            for (Iterator<String> it = index.keys(); it.hasNext();) seen.add(it.next());
        }
        return seen.size();
    }

    static String imageMime(String url) {
        photo(url);
        int semi = url.indexOf(';');
        return url.substring(5, semi);
    }

    private static JSONObject validate(JSONObject d, boolean allowImageIndex) throws Exception {
        if (!allowImageIndex) d.remove("imageIndex");
        check(d.opt("id") instanceof String && ID.matcher(d.optString("id")).matches() && !RESERVED.contains(d.optString("id")),
            "课程 id 请用字母开头，只含字母、数字、下划线、短横线，最多 128 个字符。");
        check(!str(d,"title").isEmpty(), "请填写课程名称 title。");
        if (!d.has("origin")) d.put("origin","");
        check(d.opt("origin") instanceof String, "课程来源 origin 应为文本。");
        JSONArray topics = array(d, "topics");
        check(topics.length() > 0, "请填写章节列表 topics。");
        for (int i = 0; i < topics.length(); i++) check(!field(topics.opt(i)).isEmpty(), "章节名称不能为空。");
        int count = array(d, "cards").length() + array(d,"quiz").length();
        check(count > 0 && count <= 5000, "每套题库应包含 1 至 5,000 道题。");
        JSONObject photos = d.optJSONObject("images");
        check(photos != null || !d.has("images"), "images 应为图片编号与数据的映射。");
        if (photos != null) for (Iterator<String> it = photos.keys(); it.hasNext();) {
            String id = it.next();
            check(isValidImageId(id), "图片编号不合法。");
            photo(photos.optString(id, ""));
        }
        Set<String> ids = new HashSet<>(), choices = new HashSet<>();
        for (String group : GROUPS) {
            JSONArray list = d.getJSONArray(group);
            for (int i = 0; i < list.length(); i++) {
                String prefix = group + " 第 " + (i+1) + " 项";
                JSONObject x = list.optJSONObject(i);
                check(x != null, prefix + "应为题目对象。");
                String id = x.optString("id");
                check(x.opt("id") instanceof String && ID.matcher(id).matches() && !RESERVED.contains(id) && ids.add(id), prefix + "缺少合法的唯一 id。");
                check(number(x.opt("ch"),1,topics.length()), prefix + "章节号无效。");
                check(!str(x,"q").isEmpty(), prefix + "缺少题干 q。");
                stem(x, prefix);
                if (!x.has("key")) x.put("key", false);
                check(x.opt("key") instanceof Boolean, prefix + "的 key 应为布尔值。");
                for (String name : new String[]{"tip","ref","hint"}) {
                    if (!x.has(name)) x.put(name,"");
                    check(x.opt(name) instanceof String, prefix + "的 " + name + " 应为文本。");
                }
                if (x.has("seconds")) check(number(x.opt("seconds"),1,Integer.MAX_VALUE), prefix + "的 seconds 应为正整数。");
                if (x.has("priority")) check(number(x.opt("priority"),1,3), prefix + "的 priority 应为 1 到 3 的整数。");
                if (x.has("concept")) check(!str(x,"concept").isEmpty() && !RESERVED.contains(str(x,"concept")), prefix + "请核对考点名称。");
                for (String key : REFS) if (x.has(key)) {
                    JSONArray refs = array(x, key);
                    for (int k = 0; k < refs.length(); k++) {
                        Object ref = refs.opt(k);
                        check((ref instanceof String || ref instanceof Number) && hasImage(d, String.valueOf(ref)),
                            prefix + "缺少对应的图片，请导入含图题库。");
                    }
                }
                for (String key : FILES) if (x.has(key)) {
                    JSONArray names = array(x, key);
                    for (int k = 0; k < names.length(); k++)
                        check(FILE.matcher(field(names.opt(k))).matches(), prefix + "请用不带路径的图片文件名。");
                }
                if (group.equals("cards")) {
                    String kind = x.optString("kind", "cards");
                    check(!x.has("options") && kind.matches("cards|cloze|terms|math"), prefix + "的卡片类型无效。");
                    if (kind.equals("cloze")) cloze(str(x, "q"), prefix);
                    else check(!str(x,"a").isEmpty(), prefix + "缺少答案 a。");
                } else {
                    JSONArray opts = array(x,"options");
                    check(opts.length() == 2 || opts.length() == 4, prefix + "应有两个或四个选项。");
                    Set<String> seen = new HashSet<>();
                    for (int k = 0; k < opts.length(); k++) {
                        String option = field(opts.opt(k));
                        check(!option.isEmpty() && seen.add(option), prefix + "的选项不能为空或重复。");
                    }
                    check(number(x.opt("answer"),0,opts.length()-1), prefix + "的答案编号超出范围，从 0 开始计数。");
                    check(!str(x,"why").isEmpty(), prefix + "缺少解析 why。");
                    if (opts.length() == 4) choices.add(id);
                }
            }
        }
        refs(array(d, "first"), ids, "首练列表 first");
        plan(d, ids, choices, topics.length());
        size(d);
        return d;
    }

    static void checkSize(JSONObject data, long extraImageBytes) throws JSONException {
        JSONObject lean = new JSONObject();
        for (Iterator<String> it = data.keys(); it.hasNext();) {
            String k = it.next();
            if (!k.equals("images") && !k.equals("imageIndex")) lean.put(k, data.get(k));
        }
        String text = lean.toString();
        check(text.length() <= MAX_TEXT, "题库文字过长，请拆成多份。");
        long bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 12;
        JSONObject images = data.optJSONObject("images");
        if (images != null) for (Iterator<String> it = images.keys(); it.hasNext();) {
            String k = it.next();
            bytes += k.length() + images.getString(k).length() + 6;
        }
        if (extraImageBytes > 0) bytes += extraImageBytes;
        check(bytes <= MAX_FILE, "带图题库超过 48 MiB，请压缩图片或拆分题库。");
    }

    private static void size(JSONObject data) throws JSONException {
        checkSize(data, 0L);
    }

    private static void photo(String url) {
        int start = url.indexOf(',') + 1;
        check(start > 0 && start < 30 && url.substring(0,start).matches("data:image/(jpeg|png|gif|webp);base64,"),
            "图片请使用 JPG、PNG、WebP 或 GIF 的 Base64 数据。");
        int length = url.length() - start, pad = url.endsWith("==") ? 2 : url.endsWith("=") ? 1 : 0;
        check(length >= 4 && length % 4 == 0, "图片 Base64 数据无效。");
        check(length / 4 * 3 - pad <= 8 * 1024 * 1024, "单张图片不能超过 8 MiB。");
        for (int i = start; i < url.length() - pad; i++) {
            char c = url.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '+' || c == '/'))
                throw new IllegalArgumentException("图片 Base64 数据无效。");
        }
        String header = new String(Base64.getDecoder().decode(url.substring(start, Math.min(start+16, url.length()))),
            java.nio.charset.StandardCharsets.ISO_8859_1);
        String type = header.startsWith("\u00ff\u00d8\u00ff") ? "jpeg" : header.startsWith("\u0089PNG\r\n\u001a\n") ? "png" :
            header.startsWith("RIFF") && header.startsWith("WEBP",8) ? "webp" :
            header.startsWith("GIF89a") || header.startsWith("GIF87a") ? "gif" : "";
        check(url.startsWith("data:image/" + type + ";"), "图片格式与文件头不一致。");
    }

    private static String norm(String name) {
        return Normalizer.normalize(name.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static Map<String,String> savedFiles(JSONObject data) {
        Map<String,String> saved = new HashMap<>();
        JSONArray pairs = data.optJSONArray("attachmentFiles");
        if (pairs != null) for (int i = 0; i < pairs.length(); i++) {
            JSONArray pair = pairs.optJSONArray(i);
            if (pair != null && hasImage(data, pair.optString(1))) saved.put(norm(pair.optString(0)), pair.optString(1));
        }
        return saved;
    }

    static List<String> missingImages(JSONObject data) {
        Map<String,String> saved = savedFiles(data), wanted = new LinkedHashMap<>();
        for (String group : GROUPS) {
            JSONArray items = data.optJSONArray(group);
            if (items == null) continue;
            for (int i = 0; i < items.length(); i++) for (String key : FILES) {
                JSONArray files = items.optJSONObject(i).optJSONArray(key);
                if (files == null) continue;
                for (int k = 0; k < files.length(); k++) {
                    String name = files.optString(k);
                    if (!saved.containsKey(norm(name))) wanted.put(norm(name), name);
                }
            }
        }
        return new ArrayList<>(wanted.values());
    }

    static int bindImages(JSONObject data, Map<String,String> urlsByName) throws Exception {
        Map<String,String> saved = savedFiles(data), urls = new HashMap<>();
        for (Map.Entry<String,String> e : urlsByName.entrySet())
            check(urls.put(norm(e.getKey()), e.getValue()) == null, "选中了同名图片，请只保留一张。");
        // Validate every matched image and projected size before mutating data.
        List<String[]> matched = new ArrayList<>();
        long addedBytes = 0;
        for (String name : missingImages(data)) {
            String key = norm(name);
            if (!urls.containsKey(key)) continue;
            String url = urls.get(key);
            photo(url);
            matched.add(new String[]{name, url});
            addedBytes += url.length() + name.length() + 128L;
        }
        if (addedBytes > 0) checkSize(data, addedBytes);
        JSONObject images = data.optJSONObject("images");
        if (images == null) images = new JSONObject();
        JSONArray pairs = data.optJSONArray("attachmentFiles");
        if (pairs == null) pairs = new JSONArray();
        int count = 0;
        for (String[] entry : matched) {
            String name = entry[0], url = entry[1];
            String id = "img-" + UUID.randomUUID();
            images.put(id, url);
            pairs.put(new JSONArray().put(name).put(id));
            saved.put(norm(name), id);
            count++;
        }
        if (count > 0) data.put("images", images).put("attachmentFiles", pairs);
        if (saved.isEmpty()) return count;
        for (String group : GROUPS) {
            JSONArray items = data.getJSONArray(group);
            for (int i = 0; i < items.length(); i++) for (int side = 0; side < 2; side++) {
                JSONObject x = items.getJSONObject(i);
                JSONArray names = x.optJSONArray(FILES[side]);
                if (names == null) continue;
                for (int k = 0; k < names.length(); k++) {
                    String id = saved.get(norm(names.optString(k)));
                    if (id == null) continue;
                    JSONArray refs = array(x, REFS[side]);
                    boolean present = false;
                    for (int z = 0; z < refs.length(); z++) if (id.equals(refs.optString(z))) present = true;
                    if (!present) refs.put(id);
                }
            }
        }
        size(data);
        return count;
    }
}
