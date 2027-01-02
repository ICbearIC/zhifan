package cn.zhifan.nativeapp;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.Collections;

/** Device tests use bundled examples and isolated in-memory previews. */
public final class BankIOChecks {
    private static int count;

    private static void check(boolean ok, String test) {
        if (!ok) throw new AssertionError(test);
        count++;
    }

    private static String batch(String... rows) {
        return "{\"课程\":\"英语\",\"题目\":[" + String.join(",", rows) + "]}";
    }

    private static void reject(String raw, JSONObject old, String name) throws Exception {
        try { BankIO.parse(raw, old); }
        catch (IllegalArgumentException e) { check(!e.getMessage().isEmpty(), name); return; }
        throw new AssertionError(name);
    }

    private static String asset(Context c, String file) throws Exception {
        try (InputStream stream = c.getAssets().open(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int len;
            while ((len = stream.read(buf)) != -1) out.write(buf, 0, len);
            return out.toString("UTF-8");
        }
    }

    public static void checkCore(String templateJson, String courseJson, String promptTxt) throws Exception {
        count = 0;
        JSONObject sample = BankIO.parse(templateJson, null);
        check(sample.has("cards") && sample.has("quiz"), "题库模板");
        JSONObject course = BankIO.parse(courseJson, null);
        check(course.getJSONArray("cards").length() + course.getJSONArray("quiz").length() > 0, "内置题库");
        check("example-deck".equals(course.optString("id")), "内置默认为示例课程（储能已移出内置）");
        String prompt = promptTxt;
        String demoText = prompt.substring(prompt.indexOf("{\n  \"课程\"") >= 0 ?
            prompt.indexOf("{\n  \"课程\"") : prompt.indexOf("{\r\n  \"课程\""));
        JSONObject demo = BankIO.parse(demoText.substring(0, demoText.indexOf("\n}")+2), null);
        check(demo.optString("id").equals("ai-18tns4d-11sma4h"), "示例题库兼容网页版");
        check(demo.getJSONArray("quiz").getJSONObject(0).optString("id").equals("q-1huq5nv-1u9b5v3"), "公共题干题号兼容");
        check(demo.getJSONArray("cards").getJSONObject(0).optInt("page") == 1, "示例题库自动提取页码");
        check(BankIO.extractPage("PPT P18、P21") == 18, "提取 PPT P18 页码");
        check(BankIO.extractPage("重点简答题 第3题（教材P24-25）") == 24, "提取教材 P24 页码");
        check(BankIO.extractPage("示例讲义第 3 页") == 3, "提取中文页码");
        check(BankIO.extractPage("示例习题 第2题") == 0, "不误提题号");
        check(BankIO.extractPage("型号 6-QA-105 / TP12") == 0, "不误提型号字母P");
        String basic = "{\"题型\":\"闪卡\",\"章节\":\"食物\",\"问题\":\"apple\",\"答案\":\"苹果\"}";
        String math = "{\"题型\":\"计算\",\"章节\":\"公式\",\"问题\":\"v = s/t\",\"答案\":\"m/s\"}";
        String judge = "{\"题型\":\"判断题\",\"问题\":\"2+2=5\",\"答案\":\"错\",\"解析\":\"2+2=4\"}";
        String multi = "{\"题型\":\"单选\",\"问题\":\"水果是？\",\"选项\":[\"A. 面包\",\"B、苹果\",\"（C）牛奶\",\"D：鸡蛋\"],\"答案\":\"b. 苹果\",\"解析\":\"苹果是水果。\"}";
        String cloze = "{\"题型\":\"挖空\",\"问题\":\"1 小时 = {{60}} 分钟\"}";
        String term = "{\"题型\":\"名词解释\",\"公共题干\":\"已知甲。\",\"问题\":\"已知甲。（1）苹果\",\"答案\":\"apple\",\"题图\":[\"01.png\",\"01.png\"]}";
        String raw = "\ufeff<think>先核对一下题意</think>\r\n如下。\r\n\u0060\u0060\u0060JSON\r\n" + batch(basic,math,judge,multi,cloze,term) + "\r\n\u0060\u0060\u0060\r\n结束";
        check("英语".equals(BankIO.aiTitle(raw)), "AI 课程名");
        String hintItem = "{\"题型\":\"名词解释\",\"章节\":\"时间\",\"问题\":\"周期\",\"答案\":\"完成一次循环的时间\",\"提示\":\"完成一次循环\",\"来源\":\"变式\",\"重要度\":3}";
        JSONObject hintBank = BankIO.parse("{\"课程\":\"物理\",\"题目\":[" + hintItem + ",]}", null);
        check("完成一次循环".equals(hintBank.getJSONArray("cards").getJSONObject(0).optString("hint")), "提示字段映射与尾逗号容错");
        check(hintBank.getJSONArray("cards").getJSONObject(0).optBoolean("variant"), "来源含变式自动标记 variant");
        check(hintBank.getJSONArray("cards").getJSONObject(0).optInt("priority") == 3, "重要度字段映射到 priority");
        check(demo.getJSONArray("cards").getJSONObject(2).optInt("priority") == 3, "示例题库解析重要度字段");
        check("https://ark.cn-beijing.volces.com/api/v3/chat/completions"
                .equals(AiMaker.normalizeEndpoint("https://ark.cn-beijing.volces.com/api/v3/")), "豆包方舟接口地址规范化");
        check("https://api.deepseek.com/v1/chat/completions"
                .equals(AiMaker.normalizeEndpoint("https://api.deepseek.com")), "默认补全 v1/chat/completions");
        check(AiMaker.naturalCompare("slide_2.jpg", "slide_10.jpg") < 0, "文件名自然排序");
        int[] rAll = AiMaker.parsePageRange("", 12);
        int[] rSub = AiMaker.parsePageRange("3-8", 12);
        int[] rOne = AiMaker.parsePageRange("5", 12);
        check(rAll[0] == 0 && rAll[1] == 11 && rSub[0] == 2 && rSub[1] == 7 && rOne[0] == 4 && rOne[1] == 4, "PDF 页码范围解析");
        boolean badRange = false;
        try { AiMaker.parsePageRange("15-20", 12); } catch (IllegalArgumentException e) { badRange = true; }
        check(badRange, "拒绝越界 PDF 页码");
        JSONObject bank = BankIO.parse(raw, null);
        JSONArray cards = bank.getJSONArray("cards"), quiz = bank.getJSONArray("quiz");
        check(cards.length() == 4 && quiz.length() == 2, "六种题型");
        check("ai-1ahhu77-2vh2x".equals(bank.getString("id")), "与旧版课程 ID 一致");
        check("q-17xslwg-ffrlkq".equals(cards.getJSONObject(0).getString("id")), "与旧版题号一致");
        check("q-3br9gd-g8tpmb".equals(cards.getJSONObject(1).getString("id")), "带斜杠题号");
        check("（1）苹果".equals(cards.getJSONObject(3).getString("q")), "公共题干去重");
        check(quiz.getJSONObject(0).getInt("answer") == 1 && quiz.getJSONObject(1).getInt("answer") == 1, "判断与选择");
        check("苹果".equals(quiz.getJSONObject(1).getJSONArray("options").getString(1)), "选项去序号");
        check(BankIO.missingImages(bank).equals(Arrays.asList("01.png")), "识别缺图");
        String image = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
        check(BankIO.bindImages(bank, Collections.singletonMap("01.PNG",image)) == 1, "文件名匹配");
        check(BankIO.missingImages(bank).isEmpty(), "已配图");
        JSONObject old = BankIO.parse(bank.toString(), null);
        String next = term.replace("已知甲。", "已知乙。");
        JSONObject merged = BankIO.parse(batch(basic,term,next,next), old);
        check(merged.getJSONArray("cards").length() == 5 && old.getJSONArray("cards").length() == 4, "跨批追加去重");
        check(merged.getJSONArray("cards").getJSONObject(4).getJSONArray("figureIds").getString(0)
            .equals(cards.getJSONObject(3).getJSONArray("figureIds").getString(0)), "跨批复用题图");
        check(BankIO.parse("[0,1]\t闭区间", null).getString("id").equals("txt-1huv47y-15fj84s"), "数学 TSV");
        reject(batch(basic.replace("苹果","香蕉")), bank, "同题不同答案冲突");
        reject(batch(multi.replace("b. 苹果","a. 苹果")), null, "答案字母错位");
        reject(batch(term.replace("01.png","../01.png")), null, "拒绝路径");
        reject(batch(term.replace("已知甲。","同上。")), null, "拒绝省略题干");
        reject(batch(cloze.replace("60","  ")), null, "空答案");
        reject(batch(basic)+batch(basic), null, "多个对象");
        reject(raw+"\n"+raw, null, "多个代码块");
        reject(bank.toString().replace("\"answer\":1","\"answer\":5"), null, "答案超出范围");
        old.remove("images");
        reject(old.toString(), null, "题图 ID 缺失");
        check(BankIO.isValidImageId("img-abc_12"), "合法图片 ID");
        check(!BankIO.isValidImageId("../bad"), "拒绝非法图片 ID");
        check(BankIO.imageCount(bank) == 1 && BankIO.imageCount(new JSONObject().put("imageIndex", new JSONObject().put("i1", "image/png"))) == 1, "imageCount 兼容 images/imageIndex");
        JSONObject fakeIndex = new JSONObject(bank.toString()).remove("images") == null ? null : new JSONObject(bank.toString());
        fakeIndex.remove("images");
        fakeIndex.put("imageIndex", new JSONObject().put(cards.getJSONObject(3).getJSONArray("figureIds").getString(0), "image/png"));
        reject(fakeIndex.toString(), null, "外部 JSON 禁止用伪造 imageIndex 绕过缺图校验");
        JSONObject splitExisting = new JSONObject(bank.toString());
        String firstImgId = cards.getJSONObject(3).getJSONArray("figureIds").getString(0);
        splitExisting.remove("images");
        splitExisting.put("imageIndex", new JSONObject().put(firstImgId, "image/png"));
        JSONObject splitMerged = BankIO.parse(batch(next), splitExisting);
        check(splitMerged.has("imageIndex") && splitMerged.getJSONObject("imageIndex").has(firstImgId), "AI 合并保留已有 imageIndex");
        JSONObject renamedExisting = new JSONObject(bank.toString());
        renamedExisting.put("title", "大学英语");
        String renamedBatch = "{\"课程\":\"大学英语\",\"题目\":[" + next + "]}";
        JSONObject mergeByOldName = BankIO.parse(batch(next), renamedExisting);
        check(bank.getString("id").equals(mergeByOldName.getString("id"))
                && "大学英语".equals(mergeByOldName.getString("title"))
                && mergeByOldName.getJSONArray("cards").length() == 5, "重命名 AI 课程后按旧课程名追加成功");
        JSONObject mergeByNewName = BankIO.parse(renamedBatch, renamedExisting);
        check(bank.getString("id").equals(mergeByNewName.getString("id"))
                && "大学英语".equals(mergeByNewName.getString("title"))
                && mergeByNewName.getJSONArray("cards").length() == 5, "重命名 AI 课程后按新课程名追加成功");
        reject("{\"课程\":\"化学\",\"题目\":[" + next + "]}", renamedExisting, "重命名 AI 课程仍拒绝无关课程名");
        boolean sizeRejected = false;
        try { BankIO.checkSize(bank, 48L * 1024 * 1024); }
        catch (IllegalArgumentException e) { sizeRejected = true; }
        check(sizeRejected, "拆存图片体积计入 48 MiB 上限");
        JSONObject unmutated = BankIO.parse(batch(term), null);
        boolean badImgRejected = false;
        try { BankIO.bindImages(unmutated, Collections.singletonMap("01.png", "javascript:bad")); }
        catch (IllegalArgumentException e) { badImgRejected = true; }
        check(badImgRejected && !unmutated.has("images") && !unmutated.has("attachmentFiles"),
                "bindImages 校验失败时不半改原对象");

        // Clipboard bank detection, smart multi-fence unwrap, truncation hint & guide prompt composer
        check(!BankIO.looksLikeBank(prompt), "制题提示词本身不误判为 AI 题库");
        check(BankIO.looksLikeBank(raw) && "英语".equals(BankIO.clipboardPreviewTitle(raw)), "识别剪贴板 AI 题库并提取课程名");
        JSONObject mixedFences = BankIO.parse("\u0060\u0060\u0060text\n说明文字\n\u0060\u0060\u0060\n" + raw, null);
        check(mixedFences.getJSONArray("cards").length() + mixedFences.getJSONArray("quiz").length() > 0, "忽略非题库代码块并提取唯一题库 JSON");
        boolean truncatedHint = false;
        try { BankIO.parse("{\"课程\":\"物理\",\"题目\":[{\"题型\":\"闪卡\",\"章节\":\"1\"", null); }
        catch (IllegalArgumentException e) { truncatedHint = e.getMessage() != null && e.getMessage().contains("截断"); }
        check(truncatedHint, "截断 JSON 返回可读截断提示");
        String composed = AiMaker.composeGuidePrompt(prompt, "材料测试", "考前抓重点", "");
        check(composed.contains("材料测试") && composed.contains("考前抓重点") && composed.contains("上传"), "免费 AI 向导提示词正确拼接");
        check(AiMaker.normalizeEndpoint("https://dashscope.aliyuncs.com/compatible-mode/v1").endsWith("/chat/completions"), "通义千问预设地址补全");

        System.out.println("BankIOChecks (core): " + count + " passed");
    }

    public static void check(Context c) throws Exception {
        checkCore(asset(c, "template.json"), asset(c, "course.json"), asset(c, "prompt.txt"));
        java.io.File pdfFile = new java.io.File(c.getCacheDir(), "zhifan-test-roundtrip.pdf");
        try {
            android.graphics.Bitmap b1 = android.graphics.Bitmap.createBitmap(640, 480, android.graphics.Bitmap.Config.ARGB_8888);
            b1.eraseColor(0xFFFFFFFF);
            android.graphics.Bitmap b2 = android.graphics.Bitmap.createBitmap(640, 480, android.graphics.Bitmap.Config.ARGB_8888);
            b2.eraseColor(0xFFF3F4F7);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(pdfFile)) {
                AiMaker.writeBitmapsToPdf(Arrays.asList(b1, b2), fos);
            }
            try (android.os.ParcelFileDescriptor pfd = android.os.ParcelFileDescriptor.open(pdfFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
                 android.graphics.pdf.PdfRenderer renderer = new android.graphics.pdf.PdfRenderer(pfd)) {
                check(renderer.getPageCount() == 2, "PdfDocument 生成 2 页 PDF");
                android.graphics.Bitmap rendered = AiMaker.renderPdfPage(renderer, 0, 1280);
                check(rendered != null && rendered.getWidth() > 0 && rendered.getHeight() > 0, "PdfRenderer 渲染页面");
                String dataUrl = AiMaker.bitmapToDataUrl(rendered);
                check(dataUrl.startsWith("data:image/jpeg;base64,") && dataUrl.length() > 100, "渲染图转 JPEG Base64");
            }
        } finally {
            if (pdfFile.exists()) pdfFile.delete();
        }

        // Local bank deletion & fallback checks (isolated temporary IDs)
        String tmpA = "del-test-es", tmpB = "del-test-other";
        android.content.SharedPreferences appPrefs = c.getSharedPreferences("app", android.content.Context.MODE_PRIVATE);
        boolean origBuiltinHidden = FilesHub.isBuiltinHidden(appPrefs);
        try {
            appPrefs.edit().putBoolean(FilesHub.PREF_BUILTIN_HIDDEN, false).commit();
            if (!FilesHub.hasOtherLocalCourse(appPrefs, "example-deck")) {
                check(!FilesHub.deleteLocalBank(c, "example-deck", "example-deck", true), "仅剩内置示例时不可删除");
            }
            check(!FilesHub.deleteLocalBank(c, "../bad", "example-deck", true), "拒绝非法课程 ID 删除");
            appPrefs.edit().putString("course." + tmpA, "测试A").putString("course." + tmpB, "测试B").commit();
            check(FilesHub.deleteLocalBank(c, "example-deck", "example-deck", false), "存在其他题库时允许删除内置示例");
            check(FilesHub.isBuiltinHidden(appPrefs), "删除内置示例后持久化隐藏标记");
            appPrefs.edit().putBoolean(FilesHub.PREF_BUILTIN_HIDDEN, false).commit();
            try (java.io.FileOutputStream outA = FilesHub.bankFile(c, tmpA).startWrite()) {
                outA.write("{}".getBytes("UTF-8"));
                FilesHub.bankFile(c, tmpA).finishWrite(outA);
            }
            try (java.io.FileOutputStream outB = FilesHub.bankFile(c, tmpB).startWrite()) {
                outB.write("{}".getBytes("UTF-8"));
                FilesHub.bankFile(c, tmpB).finishWrite(outB);
            }
            c.getSharedPreferences("course-" + tmpA, android.content.Context.MODE_PRIVATE).edit().putString("state", "{\"k\":1}").commit();
            c.getSharedPreferences("course-" + tmpB, android.content.Context.MODE_PRIVATE).edit().putString("state", "{\"k\":2}").commit();

            check(tmpB.equals(FilesHub.pickFallbackCourse(appPrefs, "example-deck", tmpA)), "删除时优先回退至其他本机题库");
            check(!FilesHub.renameLocalBank(c, "example-deck", "example-deck", "改名"), "内置示例不可重命名");
            check(!FilesHub.renameLocalBank(c, tmpA, "example-deck", "   "), "拒绝空名称重命名");
            check(FilesHub.renameLocalBank(c, tmpA, "example-deck", "测试A-重命名"), "本机题库重命名成功");
            check("测试A-重命名".equals(appPrefs.getString("course." + tmpA, "")), "题库索引名称已更新");
            check("测试A-重命名".equals(new JSONObject(new String(FilesHub.read(FilesHub.bankFile(c, tmpA).openRead(), 4), "UTF-8")).optString("title")), "题库文件 title 已更新");
            check(FilesHub.deleteLocalBank(c, tmpA, "example-deck", false), "删除题库并保留学习记录");
            check(!FilesHub.bankFile(c, tmpA).getBaseFile().exists(), "题库文件已删除（保留记录）");
            check(!appPrefs.contains("course." + tmpA), "题库索引已移除（保留记录）");
            check("{\"k\":1}".equals(c.getSharedPreferences("course-" + tmpA, android.content.Context.MODE_PRIVATE).getString("state", "")), "保留学习记录有效");

            check(FilesHub.deleteLocalBank(c, tmpB, "example-deck", true), "删除题库并清除学习记录");
            check(!FilesHub.bankFile(c, tmpB).getBaseFile().exists(), "题库文件已删除（清除记录）");
            check(!appPrefs.contains("course." + tmpB), "题库索引已移除（清除记录）");
            check(c.getSharedPreferences("course-" + tmpB, android.content.Context.MODE_PRIVATE).getAll().isEmpty(), "学习记录已清空");
            check("example-deck".equals(FilesHub.pickFallbackCourse(appPrefs, "example-deck", tmpB)), "无本机题库时回退至内置示例");
        } finally {
            FilesHub.bankFile(c, tmpA).delete();
            FilesHub.bankFile(c, tmpB).delete();
            appPrefs.edit().remove("course." + tmpA).remove("course." + tmpB).putBoolean(FilesHub.PREF_BUILTIN_HIDDEN, origBuiltinHidden).commit();
            c.deleteSharedPreferences("course-" + tmpA);
            c.deleteSharedPreferences("course-" + tmpB);
        }

        // External inbox one-shot auto-import check
        String inboxId = "inbox-test-deck";
        java.io.File inboxDir = c.getExternalFilesDir("inbox");
        java.io.File inboxFile = inboxDir == null ? null : new java.io.File(inboxDir, "01-test.json");
        try {
            if (inboxDir != null) {
                inboxDir.mkdirs();
                String sampleBank = "{\"id\":\"" + inboxId + "\",\"title\":\"收件箱测试\",\"topics\":[\"第1章\"],\"cards\":[{\"id\":\"ic1\",\"ch\":1,\"q\":\"问\",\"a\":\"答\"}],\"quiz\":[]}";
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(inboxFile)) {
                    fos.write(sampleBank.getBytes("UTF-8"));
                }
                java.util.List<String> imported = FilesHub.importExternalInbox(c, "example-deck");
                check(imported.size() == 1 && inboxId.equals(imported.get(0)), "收件箱自动导入题库");
                check(!inboxFile.exists(), "收件箱导入后删除源文件");
                check(FilesHub.bankFile(c, inboxId).getBaseFile().exists(), "收件箱题库已写入沙盒");
                check(appPrefs.contains("course." + inboxId), "收件箱题库已注册索引");
            }
        } finally {
            if (inboxFile != null && inboxFile.exists()) inboxFile.delete();
            if (inboxDir != null && inboxDir.isDirectory() && (inboxDir.listFiles() == null || inboxDir.listFiles().length == 0)) inboxDir.delete();
            FilesHub.deleteLocalBank(c, inboxId, "example-deck", true);
        }

        // Split bank metadata & binary image storage, legacy migration, streaming export & cleanup checks
        String splitId = "split-test-deck";
        String png1 = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
        String png2 = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC";
        try {
            appPrefs.edit().putString("course." + splitId, "图文分离测试").commit();
            JSONObject fullBank = new JSONObject()
                    .put("id", splitId).put("title", "图文分离测试")
                    .put("topics", new JSONArray().put("第一章"))
                    .put("cards", new JSONArray().put(new JSONObject()
                            .put("id", "sc1").put("ch", 1).put("kind", "terms")
                            .put("q", "看图回答").put("a", "答案")
                            .put("figureIds", new JSONArray().put("f1"))
                            .put("imageIds", new JSONArray().put("b1"))))
                    .put("quiz", new JSONArray())
                    .put("images", new JSONObject().put("f1", png1).put("b1", png2));
            JSONObject lean = FilesHub.saveLocalBank(c, fullBank);
            check(!lean.has("images") && BankIO.imageCount(lean) == 2, "saveLocalBank 剥离 Base64 并写入 imageIndex");
            check(FilesHub.imageFile(c, splitId, "f1").isFile() && FilesHub.imageFile(c, splitId, "b1").isFile(), "图片二进制已独立落盘");
            String onDisk = new String(FilesHub.read(FilesHub.bankFile(c, splitId).openRead(), 4), "UTF-8");
            check(!onDisk.contains("\"images\""), "磁盘元数据 JSON 不再包含 Base64 images");

            // Streaming export & round-trip validation
            java.io.ByteArrayOutputStream exportOut = new java.io.ByteArrayOutputStream();
            Photos.writeExportBank(c, lean, Collections.emptyMap(), exportOut);
            JSONObject reimported = BankIO.parse(exportOut.toString("UTF-8"), null);
            check(reimported.getJSONObject("images").getString("f1").equals(png1)
                    && reimported.getJSONObject("images").getString("b1").equals(png2), "流式导出无损拼回 Base64 图片");

            // Legacy monolithic JSON auto-migration on read
            try (java.io.FileOutputStream legacyOut = FilesHub.bankFile(c, splitId).startWrite()) {
                legacyOut.write(fullBank.toString().getBytes("UTF-8"));
                FilesHub.bankFile(c, splitId).finishWrite(legacyOut);
            }
            FilesHub.deleteDir(FilesHub.imageDir(c, splitId));
            JSONObject migrated = FilesHub.readLocalBank(c, splitId, true);
            check(!migrated.has("images") && BankIO.imageCount(migrated) == 2
                    && FilesHub.imageFile(c, splitId, "f1").isFile(), "读取旧版单体含图库自动无损迁移");

            // Rename preserves image directory
            check(FilesHub.renameLocalBank(c, splitId, "example-deck", "图文分离-已改名"), "分离式题库重命名成功");
            check(FilesHub.imageFile(c, splitId, "f1").isFile() && FilesHub.imageFile(c, splitId, "b1").isFile(), "重命名保留磁盘图片");

            // Delete cleans up both metadata JSON and image directory
            check(FilesHub.deleteLocalBank(c, splitId, "example-deck", true), "删除分离式题库成功");
            check(!FilesHub.bankFile(c, splitId).getBaseFile().exists() && !FilesHub.imageDir(c, splitId).exists(), "删除题库同步清除图片目录");
        } finally {
            FilesHub.deleteLocalBank(c, splitId, "example-deck", true);
        }

        // True pixel closest-edge / corner direction checks (1080x2400 portrait screen)
        check(WindowWave.direction(0.94f, 0.72f, 1080f, 2400f) == WindowWave.DIR_RIGHT, "右边缘偏下按真实像素判为正右");
        check(WindowWave.direction(0.06f, 0.28f, 1080f, 2400f) == WindowWave.DIR_LEFT, "左边缘偏上按真实像素判为正左");
        check(WindowWave.direction(0.08f, 0.06f, 1080f, 2400f) == WindowWave.DIR_TOP_LEFT, "左上角热区判为左上");
        check(WindowWave.direction(0.92f, 0.06f, 1080f, 2400f) == WindowWave.DIR_TOP_RIGHT, "右上角热区判为右上");
        check(WindowWave.direction(0.92f, 0.94f, 1080f, 2400f) == WindowWave.DIR_BOTTOM_RIGHT, "右下角热区判为右下");
        check(WindowWave.direction(0.08f, 0.94f, 1080f, 2400f) == WindowWave.DIR_BOTTOM_LEFT, "左下角热区判为左下");
        check(WindowWave.direction(0.50f, 0.08f, 1080f, 2400f) == WindowWave.DIR_TOP, "顶边居中判为正上");
        check(WindowWave.direction(0.50f, 0.92f, 1080f, 2400f) == WindowWave.DIR_BOTTOM, "底边居中判为正下");
        check(WindowWave.direction(0.48f, 0.51f, 1080f, 2400f) == WindowWave.DIR_LEFT, "中心微偏左不乱跳为正左");
        check(WindowWave.direction(0.52f, 0.49f, 1080f, 2400f) == WindowWave.DIR_RIGHT, "中心微偏右不乱跳为正右");

        System.out.println("BankIOChecks: " + count + " passed");
    }
}
