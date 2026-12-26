package cn.zhifan.nativeapp;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.ColorDrawable;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Generic OpenAI-compatible Chat Completions client supporting unlimited photos,
 *  native PdfDocument export, native PdfRenderer import, and 5-page concurrent batching.
 *  Credentials stay strictly in private SharedPreferences and are never exported or logged. */
final class AiMaker {
    private static final int WRAP = WRAP_CONTENT;
    private static final String PREFS = "ai_api";
    private static final String KEY_BASE = "baseUrl";
    private static final String KEY_TOKEN = "apiKey";
    private static final String KEY_MODEL = "model";
    private static final int BATCH_SIZE = 5;
    private static final int WARN_PAGES = 30;
    private static final int MAX_IMAGE_DIM = 1280;
    private static final int JPEG_QUALITY = 80;
    private static final int CONCURRENCY = 2;
    private static final int MAX_INPUT_CHARS = 60_000;

    private final MainActivity a;
    private final SharedPreferences prefs;
    private final List<Uri> selectedImages = new ArrayList<>();
    private final List<String> selectedImageNames = new ArrayList<>();
    private Uri selectedPdf;
    private String selectedPdfName = "";
    private int selectedPdfPages;
    private String draftPageRange = "";
    private String draftCourse = "";
    private String draftExtra = "";
    private String draftMaterial = "";
    private String lastProgress = "";

    private LinearLayout attachPanel;
    private EditText materialField;
    private EditText courseField;
    private EditText extraField;
    private EditText pageRangeField;
    private LinearLayout guideClipBanner;
    private int dismissedClipHash;

    AiMaker(MainActivity activity) {
        a = activity;
        prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String normalizeEndpoint(String raw) {
        if (raw == null) throw new IllegalArgumentException("请填写 API 接口地址。");
        String s = raw.trim();
        if (!s.startsWith("https://")) throw new IllegalArgumentException("接口地址请使用 https:// 开头。");
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.endsWith("/chat/completions")) return s;
        if (s.endsWith("/v1") || s.endsWith("/v3") || s.endsWith("/v4")) return s + "/chat/completions";
        return s + "/v1/chat/completions";
    }

    static int naturalCompare(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        int i = 0, j = 0, la = a.length(), lb = b.length();
        while (i < la && j < lb) {
            char ca = a.charAt(i), cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int sa = i, sb = j;
                while (i < la && Character.isDigit(a.charAt(i))) i++;
                while (j < lb && Character.isDigit(b.charAt(j))) j++;
                String na = a.substring(sa, i).replaceFirst("^0+(?!$)", "");
                String nb = b.substring(sb, j).replaceFirst("^0+(?!$)", "");
                if (na.length() != nb.length()) return Integer.compare(na.length(), nb.length());
                int cmp = na.compareTo(nb);
                if (cmp != 0) return cmp;
            } else {
                char laC = Character.toLowerCase(ca), lbC = Character.toLowerCase(cb);
                if (laC != lbC) return Character.compare(laC, lbC);
                i++;
                j++;
            }
        }
        return Integer.compare(la - i, lb - j);
    }

    /** Returns 0-based inclusive [startIndex, endIndex]. */
    static int[] parsePageRange(String spec, int totalPages) {
        if (totalPages <= 0) throw new IllegalArgumentException("PDF 没有可用页面。");
        String s = spec == null ? "" : spec.trim();
        if (s.isEmpty() || "全部".equals(s)) return new int[]{0, totalPages - 1};
        String normalized = s.replace('–', '-').replace('—', '-').replace('~', '-').replace('～', '-').replaceAll("\\s+", "");
        if (normalized.matches("\\d+")) {
            int p = Integer.parseInt(normalized);
            if (p < 1 || p > totalPages) throw new IllegalArgumentException("页码超出范围（共 " + totalPages + " 页）。");
            return new int[]{p - 1, p - 1};
        }
        String[] parts = normalized.split("-", -1);
        if (parts.length == 2 && parts[0].matches("\\d+") && parts[1].matches("\\d+")) {
            int start = Integer.parseInt(parts[0]);
            int end = Integer.parseInt(parts[1]);
            if (start < 1 || end < start || end > totalPages) {
                throw new IllegalArgumentException("页码范围无效（请输入 1-" + totalPages + " 之间的区间）。");
            }
            return new int[]{start - 1, end - 1};
        }
        throw new IllegalArgumentException("页码范围格式应为如 1-20 或单页 5。");
    }

    static Bitmap renderPdfPage(PdfRenderer renderer, int pageIndex, int maxDim) {
        PdfRenderer.Page page = renderer.openPage(pageIndex);
        try {
            int pw = Math.max(1, page.getWidth());
            int ph = Math.max(1, page.getHeight());
            float scale = (float) maxDim / Math.max(pw, ph);
            int w = Math.max(1, Math.round(pw * scale));
            int h = Math.max(1, Math.round(ph * scale));
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bmp;
        } finally {
            page.close();
        }
    }

    static String bitmapToDataUrl(Bitmap bmp) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
        } finally {
            bmp.recycle();
        }
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    static void writeBitmapsToPdf(List<Bitmap> bitmaps, OutputStream out) throws Exception {
        PdfDocument doc = new PdfDocument();
        try {
            int num = 1;
            for (Bitmap raw : bitmaps) {
                if (raw == null) continue;
                try {
                    int rw = Math.max(1, raw.getWidth());
                    int rh = Math.max(1, raw.getHeight());
                    PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(rw, rh, num++).create();
                    PdfDocument.Page page = doc.startPage(info);
                    Canvas canvas = page.getCanvas();
                    canvas.drawColor(Color.WHITE);
                    canvas.drawBitmap(raw, 0f, 0f, null);
                    doc.finishPage(page);
                } finally {
                    raw.recycle();
                }
            }
            doc.writeTo(out);
        } finally {
            doc.close();
        }
    }

    private Bitmap decodeScaledImage(Uri uri) throws Exception {
        byte[] raw = a.files.input(uri, 16);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IllegalArgumentException("无法识别所选图片，请重新选择。");
        }
        int sample = 1;
        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxDim / sample > MAX_IMAGE_DIM * 2) sample *= 2;
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inSampleSize = sample;
        Bitmap decoded = BitmapFactory.decodeByteArray(raw, 0, raw.length, opt);
        if (decoded == null) throw new IllegalArgumentException("图片解码失败，请换用更小的图片。");
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        if (raw.length >= 2 && (raw[0] & 255) == 0xFF && (raw[1] & 255) == 0xD8) {
            try {
                orientation = new ExifInterface(new ByteArrayInputStream(raw))
                        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            } catch (IOException ignored) {}
        }
        boolean mirror = orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL
                || orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL
                || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE;
        int rotation = (orientation == ExifInterface.ORIENTATION_ROTATE_180
                || orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL) ? 180
                : (orientation == ExifInterface.ORIENTATION_ROTATE_90
                || orientation == ExifInterface.ORIENTATION_TRANSPOSE) ? 90
                : (orientation == ExifInterface.ORIENTATION_ROTATE_270
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE) ? 270 : 0;
        int w = decoded.getWidth(), h = decoded.getHeight();
        int largest = Math.max(w, h);
        if (rotation == 0 && !mirror && largest <= MAX_IMAGE_DIM) return decoded;
        Matrix m = new Matrix();
        if (rotation != 0) m.postRotate(rotation);
        if (mirror) m.postScale(-1f, 1f);
        if (largest > MAX_IMAGE_DIM) {
            float scale = (float) MAX_IMAGE_DIM / largest;
            m.postScale(scale, scale);
        }
        Bitmap transformed = Bitmap.createBitmap(decoded, 0, 0, w, h, m, true);
        if (transformed != decoded) decoded.recycle();
        return transformed;
    }

    private void writeImagesToPdf(List<Uri> uris, OutputStream out) throws Exception {
        PdfDocument doc = new PdfDocument();
        try {
            int num = 1;
            for (Uri uri : uris) {
                Bitmap bmp = decodeScaledImage(uri);
                try {
                    PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                            Math.max(1, bmp.getWidth()), Math.max(1, bmp.getHeight()), num++).create();
                    PdfDocument.Page page = doc.startPage(info);
                    Canvas canvas = page.getCanvas();
                    canvas.drawColor(Color.WHITE);
                    canvas.drawBitmap(bmp, 0f, 0f, null);
                    doc.finishPage(page);
                } finally {
                    bmp.recycle();
                }
            }
            doc.writeTo(out);
        } finally {
            doc.close();
        }
    }

    private String baseUrl() { return prefs.getString(KEY_BASE, "").trim(); }
    private String apiKey() { return prefs.getString(KEY_TOKEN, "").trim(); }
    private String model() { return prefs.getString(KEY_MODEL, "").trim(); }
    private boolean configured() { return !baseUrl().isEmpty() && !apiKey().isEmpty() && !model().isEmpty(); }
    boolean isConfigured() { return configured(); }
    String configuredHost() { return hostOf(baseUrl()); }

    static String composeGuidePrompt(String basePrompt, String course, String extra, String material) {
        String base = basePrompt == null ? "" : basePrompt.trim();
        String c = course == null ? "" : course.trim();
        String e = extra == null ? "" : extra.trim();
        String m = material == null ? "" : material.trim();
        if (m.length() > MAX_INPUT_CHARS) m = m.substring(0, MAX_INPUT_CHARS);
        StringBuilder sb = new StringBuilder(base.length() + c.length() + e.length() + m.length() + 160);
        sb.append(base);
        sb.append("\n\n---\n以下是本次制题要求：");
        if (!c.isEmpty()) sb.append("\n- 课程名称：").append(c);
        if (!e.isEmpty()) sb.append("\n- 出题偏好：").append(e);
        if (!m.isEmpty()) {
            sb.append("\n\n以下是我的学习资料：\n").append(m);
        } else {
            sb.append("\n\n请直接结合我随本条消息一起上传的 PPT、PDF 或课堂照片出题。");
        }
        return sb.toString();
    }

    void onWindowFocus() {
        if (guideClipBanner != null && guideClipBanner.isAttachedToWindow()) {
            refreshClipBanner(guideClipBanner);
        }
    }

    void refreshClipBanner(LinearLayout host) {
        if (host == null) return;
        host.removeAllViews();
        String clipText = "";
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = cm == null ? null : cm.getPrimaryClip();
            CharSequence val = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
            if (val != null) clipText = val.toString();
        } catch (Exception ignored) {}
        if (clipText.isEmpty() || !BankIO.looksLikeBank(clipText) || clipText.hashCode() == dismissedClipHash) {
            host.setVisibility(View.GONE);
            return;
        }
        final String readyText = clipText;
        final int readyHash = readyText.hashCode();
        String title = BankIO.clipboardPreviewTitle(readyText);
        Ui u = a.u;
        host.setVisibility(View.VISIBLE);
        host.addView(u.gap(12));
        LinearLayout box = u.col();
        box.setBackground(u.well(22, u.green));
        box.setClipToOutline(true);
        u.floatView(box, u.dark ? 2.5f : 4f);
        u.pad(box, 16, 13, 16, 13);
        if (box.getBackground() instanceof Surface) ((Surface) box.getBackground()).bind(box);
        LinearLayout row = u.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = u.col();
        col.addView(u.text("检测到剪贴板里有 AI 题库", 14, u.green, true));
        col.addView(u.gap(3));
        col.addView(u.text(title.isEmpty() ? "点右侧直接检查并导入" : "《" + title + "》 · 点右侧直接检查并导入", 12, u.muted, false));
        u.weight(row, col);
        row.addView(u.space(8));
        row.addView(u.pill("一键导入", () -> {
            dismissedClipHash = readyHash;
            refreshClipBanner(host);
            a.files.parse(() -> readyText);
        }));
        box.addView(row);
        box.addView(u.gap(8));
        LinearLayout tail = u.row();
        u.weight(tail, new View(a));
        tail.addView(u.chip("忽略", u.muted, () -> {
            dismissedClipHash = readyHash;
            refreshClipBanner(host);
        }));
        box.addView(tail);
        host.addView(box, MATCH_PARENT, WRAP);
    }

    private void addStyleChips(LinearLayout parent, EditText target) {
        Ui u = a.u;
        String[][] styles = {
            {"考前抓重点", "优先老师划重点与高频考点，题量精炼"},
            {"偏重挖空背诵", "偏重核心概念挖空与名词解释"},
            {"多出选择判断", "多出易混点单选与判断辨析"},
            {"含计算步骤", "计算题写出完整公式、代入与单位"}
        };
        LinearLayout r1 = u.row(), r2 = u.row();
        for (int i = 0; i < styles.length; i++) {
            final String label = styles[i][0];
            final String phrase = styles[i][1];
            LinearLayout row = i < 2 ? r1 : r2;
            if (row.getChildCount() > 0) row.addView(u.space(8));
            TextView chip = u.chip(label, u.blue, () -> {
                String cur = target.getText().toString().trim();
                String next;
                if (cur.contains(phrase)) {
                    next = cur.replace("；" + phrase, "").replace(phrase + "；", "").replace(phrase, "").trim();
                    while (next.startsWith("；")) next = next.substring(1).trim();
                    while (next.endsWith("；")) next = next.substring(0, next.length() - 1).trim();
                } else {
                    next = cur.isEmpty() ? phrase : cur + "；" + phrase;
                }
                target.setText(next);
                target.setSelection(next.length());
                draftExtra = next;
            });
            chip.setGravity(Gravity.CENTER);
            u.weight(row, chip);
        }
        parent.addView(r1);
        parent.addView(u.gap(8));
        parent.addView(r2);
    }

    private void openExternalUrl(String url, String name) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            a.startActivity(i);
        } catch (Exception e) {
            a.toast("未找到浏览器打开 " + name);
        }
    }

    View guidePage() {
        Ui u = a.u;
        LinearLayout l = a.page("用免费 AI 制题");

        guideClipBanner = u.col();
        guideClipBanner.setClipChildren(false);
        guideClipBanner.setClipToPadding(false);
        l.addView(guideClipBanner);
        refreshClipBanner(guideClipBanner);
        l.addView(u.gap(14));

        // Step 1: Prepare prompt
        LinearLayout step1 = u.card();
        step1.addView(u.text("第 1 步 · 准备给 AI 的指令", 17, u.ink, true));
        step1.addView(u.gap(5));
        step1.addView(u.text("不用配 API，也不用懂格式。下面两项可选，不填也能直接复制。", 13, u.muted, false));
        step1.addView(u.gap(14));

        LinearLayout cHead = u.row();
        u.weight(cHead, u.text("课程名称（可选）", 14, u.ink, true));
        if (a.bank != null) {
            String curTitle = a.bank.optString("title").trim();
            if (!curTitle.isEmpty()) {
                cHead.addView(u.chip("填入当前课程", u.blue, () -> {
                    draftCourse = curTitle;
                    if (courseField != null) courseField.setText(curTitle);
                }));
            }
        }
        step1.addView(cHead);
        step1.addView(u.gap(6));
        courseField = input(draftCourse, "例如：储能原理与技术", false, 1);
        step1.addView(courseField, MATCH_PARENT, WRAP);

        step1.addView(u.gap(14));
        step1.addView(u.text("出题偏好（点选快速填入，可选）", 14, u.ink, true));
        step1.addView(u.gap(8));
        extraField = input(draftExtra, "如：偏重挖空和名词解释，重点覆盖第 3 章", false, 1);
        addStyleChips(step1, extraField);
        step1.addView(u.gap(8));
        step1.addView(extraField, MATCH_PARENT, WRAP);

        // Collapsible optional text / photo-to-PDF tools
        step1.addView(u.gap(12));
        u.rule(step1, 0);
        LinearLayout optRow = u.row();
        optRow.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(optRow, 6, 10, 6, 10);
        u.weight(optRow, u.text("可选：贴文字笔记 / 把多张照片合成 1 个 PDF", 13, u.blue, true));
        View optArrow = u.icon("right", u.blue, 14);
        optRow.addView(optArrow);
        Motion.Fold optFold = new Motion.Fold(u).contour(0, 0, 0, 0, 16, true);
        LinearLayout optBody = u.col();
        u.pad(optBody, 2, 6, 2, 8);
        materialField = input(draftMaterial, "如果有零散文字笔记可贴这里；如果只有照片或 PDF，留空直接下一步即可", true, 4);
        optBody.addView(materialField, MATCH_PARENT, WRAP);
        optBody.addView(u.gap(10));
        LinearLayout optBtns = u.row();
        u.weight(optBtns, u.button("导入文本", false, () -> {
            syncDraft();
            pick(FilesHub.AI_TEXT, "text/*", false);
        }));
        optBtns.addView(u.space(10));
        u.weight(optBtns, u.button("选照片合成 PDF", false, () -> {
            syncDraft();
            pick(FilesHub.AI_IMAGES, "image/*", true);
        }));
        optBody.addView(optBtns);
        attachPanel = u.col();
        optBody.addView(attachPanel, MATCH_PARENT, WRAP);
        refreshAttachPanel();
        optFold.addView(optBody);
        step1.addView(optRow);
        step1.addView(optFold);
        if (!draftMaterial.trim().isEmpty() || !selectedImages.isEmpty()) {
            optFold.open = true;
            optFold.fraction = 1f;
            optFold.setVisibility(View.VISIBLE);
            optArrow.setRotation(90f);
        }
        Liquid.installGhost(u, optRow, 14, 4, 2, () -> {
            optFold.toggle();
            if (u.glass && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                optArrow.animate().rotation(optFold.open ? 90f : 0f)
                        .setInterpolator(new android.view.animation.PathInterpolator(.2f, .69f, .23f, 1f))
                        .setDuration(200).start();
            } else {
                optArrow.setRotation(optFold.open ? 90f : 0f);
            }
        });

        step1.addView(u.gap(14));
        step1.addView(u.clearButton("第 1 步：复制完整制题指令", () -> {
            syncDraft();
            final String c = draftCourse, e = draftExtra, m = draftMaterial;
            a.files.work(() -> composeGuidePrompt(a.files.asset("prompt.txt"), c, e, m), composed -> {
                dismissedClipHash = composed.hashCode();
                ((ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE))
                        .setPrimaryClip(ClipData.newPlainText("知返制题指令", composed));
                a.toast("已复制！去豆包 / DeepSeek / Kimi 粘贴发给它");
            });
        }));
        step1.addView(u.gap(9));
        step1.addView(u.button("直接转发给手机里的 AI 应用…", false, () -> {
            syncDraft();
            final String c = draftCourse, e = draftExtra, m = draftMaterial;
            a.files.work(() -> composeGuidePrompt(a.files.asset("prompt.txt"), c, e, m), composed -> {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, composed);
                try {
                    a.startActivity(Intent.createChooser(send, "转发制题指令给 AI"));
                } catch (Exception ex) {
                    a.toast("未找到可分享的应用，已改为复制到剪贴板");
                    dismissedClipHash = composed.hashCode();
                    a.files.copy(composed);
                }
            });
        }));
        l.addView(step1);
        l.addView(u.gap(14));

        // Step 2: Send to free AI
        LinearLayout step2 = u.card();
        step2.addView(u.text("第 2 步 · 发给常用免费 AI", 17, u.ink, true));
        step2.addView(u.gap(8));
        step2.addView(u.text("1. 打开豆包、DeepSeek、Kimi 或通义千问（任意免费 AI 都行）；\n2. 粘贴刚才复制的话，把你的 PPT / PDF / 讲义照片一起发给它；\n3. 等它发完带 { ... } 的整段回复后，点下方「复制」，切回知返。", 14, u.muted, false));
        step2.addView(u.gap(12));
        String[][] ais = {
            {"豆包", "https://www.doubao.com/chat/"},
            {"DeepSeek", "https://chat.deepseek.com/"},
            {"Kimi", "https://kimi.moonshot.cn/"},
            {"通义千问", "https://tongyi.aliyun.com/qianwen/"}
        };
        LinearLayout aiRow1 = u.row(), aiRow2 = u.row();
        for (int i = 0; i < ais.length; i++) {
            final String aiName = ais[i][0], aiUrl = ais[i][1];
            LinearLayout r = i < 2 ? aiRow1 : aiRow2;
            if (r.getChildCount() > 0) r.addView(u.space(8));
            TextView pill = u.pill(aiName, () -> openExternalUrl(aiUrl, aiName));
            u.weight(r, pill);
        }
        step2.addView(aiRow1);
        step2.addView(u.gap(8));
        step2.addView(aiRow2);
        step2.addView(u.gap(12));
        step2.addView(u.button("资料太长只出了一批？复制“继续下一批”指令", false, () -> {
            String cont = "继续。请接上一批进度继续出下一批新题，保持课程名和格式完全一致，不要重复前面出过的题，只输出完整 JSON。";
            dismissedClipHash = cont.hashCode();
            ((ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("知返续批指令", cont));
            a.toast("已复制续批指令，直接发给 AI 即可");
        }));
        l.addView(step2);
        l.addView(u.gap(14));

        // Step 3: Import back
        LinearLayout step3 = u.card();
        step3.addView(u.text("第 3 步 · 切回知返导入", 17, u.ink, true));
        step3.addView(u.gap(6));
        step3.addView(u.text("复制 AI 回复后切回这里，顶部会自动提示导入；也可以直接点下方按钮。", 14, u.muted, false));
        step3.addView(u.gap(14));
        step3.addView(u.clearButton("粘贴 AI 结果并导入", () -> a.files.pasteOrPromptImport()));
        step3.addView(u.gap(9));
        step3.addView(u.button("手动打开粘贴框", false, () -> a.files.showPasteSheet()));
        l.addView(step3);
        l.addView(u.gap(14));

        // Advanced API entry
        LinearLayout adv = u.card();
        u.pad(adv, 14, 10, 14, 10);
        LinearLayout advRow = u.row();
        advRow.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(advRow, 6, 8, 6, 8);
        u.weight(advRow, u.text("有 API Key？切到「AI 直接制题」自动分批出题", 14, u.ink, true));
        advRow.addView(u.space(6));
        advRow.addView(u.text(configured() ? "已连 " + hostOf(baseUrl()) : "进阶", 12, configured() ? u.green : u.muted, false));
        advRow.addView(u.space(4));
        advRow.addView(u.icon("right", u.muted, 15));
        Liquid.installGhost(u, advRow, 14, 4, 2, () -> {
            syncDraft();
            a.open(this::makerPage);
        });
        adv.addView(advRow);
        l.addView(adv);

        return a.pageScroll(l);
    }

    private String hostOf(String url) {
        try { return new URL(url).getHost(); } catch (Exception e) { return url; }
    }

    private EditText input(String value, String hint, boolean multiline, int lines) {
        Ui u = a.u;
        EditText e = new EditText(a);
        e.setText(value == null ? "" : value);
        e.setHint(hint);
        e.setTextSize(15);
        e.setTextColor(u.ink);
        e.setHintTextColor(u.muted);
        e.setBackground(u.well(16));
        u.pad(e, 14, 11, 14, 11);
        if (multiline) {
            e.setGravity(Gravity.TOP | Gravity.START);
            e.setMinLines(lines);
            e.setMaxLines(12);
        } else {
            e.setSingleLine();
            e.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        }
        return e;
    }

    View makerPage() {
        Ui u = a.u;
        LinearLayout l = a.page("AI 直接制题");

        LinearLayout status = u.col();
        status.setBackground(u.well(24, configured() ? u.green : u.amber));
        status.setClipToOutline(true);
        u.floatView(status, u.dark ? 3f : 4.5f);
        u.pad(status, 18, 16, 18, 16);
        if (status.getBackground() instanceof Surface) ((Surface) status.getBackground()).bind(status);
        LinearLayout sRow = u.row();
        LinearLayout sCol = u.col();
        if (configured()) {
            sCol.addView(u.text("已连接 · " + hostOf(baseUrl()), 15, u.green, true));
            sCol.addView(u.gap(3));
            TextView mod = u.text(model(), 13, u.muted, false);
            mod.setSingleLine();
            mod.setEllipsize(TextUtils.TruncateAt.END);
            sCol.addView(mod);
        } else {
            sCol.addView(u.text("尚未配置 API 接口", 15, u.amber, true));
            sCol.addView(u.gap(3));
            sCol.addView(u.text("支持豆包方舟、DeepSeek、硅基流动、OpenAI 等通用接口", 13, u.muted, false));
        }
        u.weight(sRow, sCol);
        sRow.addView(u.space(8));
        sRow.addView(u.pill(configured() ? "设置" : "去配置", () -> {
            syncDraft();
            a.open(this::configPage);
        }));
        status.addView(sRow);
        if (!configured()) {
            status.addView(u.gap(10));
            LinearLayout guideRow = u.row();
            guideRow.addView(u.chip("不想配 API？用免费 AI 制题", u.blue, () -> {
                syncDraft();
                a.open(this::guidePage);
            }));
            status.addView(guideRow);
        }
        l.addView(status);
        l.addView(u.gap(14));

        LinearLayout card = u.card();
        LinearLayout cHead = u.row();
        u.weight(cHead, u.text("课程名称（可选）", 14, u.ink, true));
        if (a.bank != null) {
            String curTitle = a.bank.optString("title").trim();
            if (!curTitle.isEmpty()) {
                TextView fill = u.chip("填入当前课程", u.blue, () -> {
                    draftCourse = curTitle;
                    if (courseField != null) courseField.setText(curTitle);
                });
                cHead.addView(fill);
            }
        }
        card.addView(cHead);
        card.addView(u.gap(6));
        courseField = input(draftCourse, "例如：储能原理与技术", false, 1);
        card.addView(courseField, MATCH_PARENT, WRAP);

        card.addView(u.gap(14));
        card.addView(u.text("出题偏好（可选）", 14, u.ink, true));
        card.addView(u.gap(8));
        extraField = input(draftExtra, "如：偏重挖空和名词解释，重点覆盖第 3 章", false, 1);
        addStyleChips(card, extraField);
        card.addView(u.gap(8));
        card.addView(extraField, MATCH_PARENT, WRAP);

        card.addView(u.gap(14));
        card.addView(u.text("学习资料", 14, u.ink, true));
        card.addView(u.gap(6));
        materialField = input(draftMaterial, "粘贴 PPT 文字、课堂笔记或题干；也可在下方导入文本、图片或 PDF", true, 5);
        card.addView(materialField, MATCH_PARENT, WRAP);

        card.addView(u.gap(12));
        LinearLayout attach1 = u.row();
        u.weight(attach1, u.button("导入文本", false, () -> {
            syncDraft();
            pick(FilesHub.AI_TEXT, "text/*", false);
        }));
        attach1.addView(u.space(10));
        u.weight(attach1, u.button("选图（不限张数）", false, () -> {
            syncDraft();
            pick(FilesHub.AI_IMAGES, "image/*", true);
        }));
        card.addView(attach1);
        card.addView(u.gap(8));
        card.addView(u.button("导入 PDF", false, () -> {
            syncDraft();
            pick(FilesHub.AI_PDF, "application/pdf", false);
        }), MATCH_PARENT, WRAP);

        attachPanel = u.col();
        card.addView(attachPanel, MATCH_PARENT, WRAP);
        refreshAttachPanel();

        l.addView(card);
        l.addView(u.gap(16));
        l.addView(u.clearButton("开始生成题库", () -> startGenerate(false)));

        if (!lastProgress.isEmpty() && !"已完成".equals(lastProgress)) {
            l.addView(u.gap(14));
            LinearLayout cont = u.card();
            cont.addView(u.text("上次生成进度", 15, u.ink, true));
            cont.addView(u.gap(6));
            cont.addView(u.text(lastProgress, 13, u.muted, false));
            cont.addView(u.gap(12));
            cont.addView(u.button("继续生成下一批", false, () -> startGenerate(true)));
            l.addView(cont);
        }

        l.addView(u.gap(12));
        l.addView(u.text("图片和 PDF 会自动按每 5 页分批处理、第 1 批锁定课程与章节后 2 路并发合并去重；结果需经“检查题库”预览核对后才会导入。API Key 仅保存在本机。", 13, u.muted, false));
        return a.pageScroll(l);
    }

    private void refreshAttachPanel() {
        if (attachPanel == null) return;
        attachPanel.removeAllViews();
        pageRangeField = null;
        Ui u = a.u;
        if (selectedImages.isEmpty() && selectedPdf == null) {
            attachPanel.setVisibility(View.GONE);
            return;
        }
        attachPanel.setVisibility(View.VISIBLE);
        attachPanel.addView(u.gap(12));
        LinearLayout box = u.col();
        box.setBackground(u.well(16));
        u.pad(box, 14, 11, 14, 12);

        if (!selectedImages.isEmpty()) {
            int count = selectedImages.size();
            int batches = (count + BATCH_SIZE - 1) / BATCH_SIZE;
            LinearLayout head = u.row();
            u.weight(head, u.text("已选 " + count + " 张图 · 自动分 " + batches + " 批", 14, u.ink, true));
            TextView clear = u.chip("清空", u.red, () -> {
                selectedImages.clear();
                selectedImageNames.clear();
                refreshAttachPanel();
            });
            head.addView(clear);
            box.addView(head);
            box.addView(u.gap(8));
            LinearLayout actions = u.row();
            u.weight(actions, u.text("按文件名排序，每 5 张一批", 12, u.muted, false));
            actions.addView(u.space(8));
            actions.addView(u.pill("合并导出 PDF", () -> {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.setType("application/pdf");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.putExtra(Intent.EXTRA_TITLE, "知返-讲义-" + a.today() + ".pdf");
                try {
                    a.startActivityForResult(i, FilesHub.AI_EXPORT_PDF);
                } catch (Exception e) {
                    a.toast("未找到系统文件选择器");
                }
            }));
            box.addView(actions);
        } else if (selectedPdf != null) {
            LinearLayout head = u.row();
            TextView nameView = u.text(selectedPdfName + " · 共 " + selectedPdfPages + " 页", 14, u.ink, true);
            nameView.setSingleLine();
            nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            u.weight(head, nameView);
            TextView clear = u.chip("清空", u.red, () -> {
                selectedPdf = null;
                selectedPdfName = "";
                selectedPdfPages = 0;
                draftPageRange = "";
                refreshAttachPanel();
            });
            head.addView(clear);
            box.addView(head);
            box.addView(u.gap(8));
            pageRangeField = input(draftPageRange, "页码范围（留空全部，例如 1-20）", false, 1);
            box.addView(pageRangeField, MATCH_PARENT, WRAP);
        }
        attachPanel.addView(box, MATCH_PARENT, WRAP);
    }

    private void syncDraft() {
        if (courseField != null) draftCourse = courseField.getText().toString().trim();
        if (extraField != null) draftExtra = extraField.getText().toString().trim();
        if (materialField != null) draftMaterial = materialField.getText().toString();
        if (pageRangeField != null) draftPageRange = pageRangeField.getText().toString().trim();
    }

    private void pick(int code, String mime, boolean multi) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType(mime);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        if (multi) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            a.startActivityForResult(i, code);
        } catch (Exception e) {
            a.toast("未找到系统文件选择器");
        }
    }

    private void sortImagesByName() {
        int n = selectedImages.size();
        if (n <= 1) return;
        List<Integer> idx = new ArrayList<>(n);
        for (int i = 0; i < n; i++) idx.add(i);
        Collections.sort(idx, Comparator.comparing(i -> selectedImageNames.get(i), AiMaker::naturalCompare));
        List<Uri> sortedUris = new ArrayList<>(n);
        List<String> sortedNames = new ArrayList<>(n);
        for (int i : idx) {
            sortedUris.add(selectedImages.get(i));
            sortedNames.add(selectedImageNames.get(i));
        }
        selectedImages.clear();
        selectedImages.addAll(sortedUris);
        selectedImageNames.clear();
        selectedImageNames.addAll(sortedNames);
    }

    void onActivityResult(int code, int result, Intent data) {
        if (result != Activity.RESULT_OK || data == null) return;
        if (code == FilesHub.AI_TEXT) {
            Uri uri = data.getData();
            if (uri == null) return;
            a.files.work(() -> {
                byte[] raw = a.files.input(uri, 2);
                String text = new String(raw, UTF_8);
                if (text.length() > MAX_INPUT_CHARS) text = text.substring(0, MAX_INPUT_CHARS);
                return text;
            }, text -> {
                draftMaterial = text;
                if (materialField != null) materialField.setText(text);
                a.toast("已导入文本 " + text.length() + " 字");
            });
        } else if (code == FilesHub.AI_IMAGES) {
            ClipData clip = data.getClipData();
            List<Uri> incoming = new ArrayList<>();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) incoming.add(clip.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                incoming.add(data.getData());
            }
            if (incoming.isEmpty()) return;
            selectedPdf = null;
            selectedPdfName = "";
            selectedPdfPages = 0;
            draftPageRange = "";
            final Set<Uri> existingUris = new HashSet<>(selectedImages);
            a.files.work(() -> {
                List<Uri> addedUris = new ArrayList<>();
                List<String> addedNames = new ArrayList<>();
                Set<Uri> seen = new HashSet<>(existingUris);
                for (Uri uri : incoming) {
                    if (!seen.add(uri)) continue;
                    String label;
                    try { label = a.files.name(uri); } catch (Exception e) { label = uri.getLastPathSegment(); }
                    addedUris.add(uri);
                    addedNames.add(label == null ? "" : label);
                }
                return new Object[]{addedUris, addedNames};
            }, resultObj -> {
                @SuppressWarnings("unchecked")
                List<Uri> addedUris = (List<Uri>) resultObj[0];
                @SuppressWarnings("unchecked")
                List<String> addedNames = (List<String>) resultObj[1];
                for (int i = 0; i < addedUris.size(); i++) {
                    Uri u = addedUris.get(i);
                    if (selectedImages.contains(u)) continue;
                    selectedImages.add(u);
                    selectedImageNames.add(addedNames.get(i));
                }
                sortImagesByName();
                refreshAttachPanel();
                a.toast("已选 " + selectedImages.size() + " 张图片");
            });
        } else if (code == FilesHub.AI_PDF) {
            Uri uri = data.getData();
            if (uri == null) return;
            a.files.work(() -> {
                String label;
                try { label = a.files.name(uri); } catch (Exception e) { label = "文档.pdf"; }
                int pages;
                try (ParcelFileDescriptor pfd = a.getContentResolver().openFileDescriptor(uri, "r")) {
                    if (pfd == null) throw new IllegalArgumentException("无法打开所选 PDF 文件。");
                    try (PdfRenderer renderer = new PdfRenderer(pfd)) {
                        pages = renderer.getPageCount();
                    }
                }
                if (pages <= 0) throw new IllegalArgumentException("这份 PDF 没有可读取的页面。");
                return new Object[]{label, pages};
            }, info -> {
                selectedImages.clear();
                selectedImageNames.clear();
                selectedPdf = uri;
                selectedPdfName = (String) info[0];
                selectedPdfPages = (Integer) info[1];
                draftPageRange = "";
                refreshAttachPanel();
                a.toast("已载入 PDF，共 " + selectedPdfPages + " 页");
            });
        } else if (code == FilesHub.AI_EXPORT_PDF) {
            Uri dest = data.getData();
            if (dest == null || selectedImages.isEmpty()) return;
            List<Uri> uris = new ArrayList<>(selectedImages);
            a.files.work(() -> {
                if (!"content".equals(dest.getScheme())) {
                    throw new IllegalArgumentException("请使用系统文件选择器保存 PDF。");
                }
                try (OutputStream out = a.getContentResolver().openOutputStream(dest, "wt")) {
                    if (out == null) throw new IllegalArgumentException("无法写入目标 PDF 文件。");
                    writeImagesToPdf(uris, out);
                }
                return "已导出 " + uris.size() + " 页 PDF";
            }, a::toast);
        }
    }

    View configPage() {
        Ui u = a.u;
        LinearLayout l = a.page("API 接口设置");

        LinearLayout presets = u.card();
        presets.addView(u.text("常用预设（点选自动填地址）", 14, u.ink, true));
        presets.addView(u.gap(10));
        EditText urlInput = input(baseUrl(), "https://api.deepseek.com/v1", false, 1);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText keyInput = input(apiKey(), "sk-...", false, 1);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText modelInput = input(model(), "模型名或豆包接入点 ep-...", false, 1);

        LinearLayout pRow1 = u.row(), pRow2 = u.row(), pRow3 = u.row();
        String[][] items = {
            {"硅基流动 · 识图", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-VL-72B-Instruct"},
            {"通义千问 · 识图", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-vl-max"},
            {"DeepSeek · 文字", "https://api.deepseek.com/v1", "deepseek-chat"},
            {"Kimi · 文字", "https://api.moonshot.cn/v1", "moonshot-v1-auto"},
            {"豆包方舟 · 接入点", "https://ark.cn-beijing.volces.com/api/v3", ""},
            {"OpenAI · 识图", "https://api.openai.com/v1", "gpt-4o-mini"}
        };
        for (int i = 0; i < items.length; i++) {
            final String[] p = items[i];
            LinearLayout target = i < 2 ? pRow1 : (i < 4 ? pRow2 : pRow3);
            if (target.getChildCount() > 0) target.addView(u.space(8));
            TextView pill = u.pill(p[0], () -> {
                urlInput.setText(p[1]);
                if (!p[2].isEmpty()) modelInput.setText(p[2]);
            });
            u.weight(target, pill);
        }
        presets.addView(pRow1);
        presets.addView(u.gap(8));
        presets.addView(pRow2);
        presets.addView(u.gap(8));
        presets.addView(pRow3);
        l.addView(presets);
        l.addView(u.gap(14));

        // Collapsible beginner guide for obtaining API keys
        LinearLayout helpCard = u.card();
        u.pad(helpCard, 14, 10, 14, 10);
        LinearLayout helpRow = u.row();
        helpRow.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(helpRow, 6, 8, 6, 8);
        u.weight(helpRow, u.text("30 秒看懂怎么领 API Key（小白指引）", 14, u.blue, true));
        View helpArrow = u.icon("right", u.blue, 14);
        helpRow.addView(helpArrow);
        Motion.Fold helpFold = new Motion.Fold(u).contour(0, 0, 0, 0, 16, true);
        LinearLayout helpBody = u.col();
        u.pad(helpBody, 6, 4, 6, 10);
        helpBody.addView(u.text("1. 优先选硅基流动 / 通义千问（支持直接看 PPT 图片和 PDF），纯文字选 DeepSeek；\n2. 去对应开放平台注册并新建一个 sk-... 密钥，粘贴到下方「API Key」；\n3. 点上面对应的预设再点「测试连接」，连上后点保存即可。", 13, u.muted, false));
        helpBody.addView(u.gap(10));
        helpBody.addView(u.button("不想折腾？改用免费 AI 制题（免配 API）", false, () -> a.open(this::guidePage)));
        helpFold.addView(helpBody);
        helpCard.addView(helpRow);
        helpCard.addView(helpFold);
        Liquid.installGhost(u, helpRow, 14, 4, 2, () -> {
            helpFold.toggle();
            if (u.glass && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                helpArrow.animate().rotation(helpFold.open ? 90f : 0f)
                        .setInterpolator(new android.view.animation.PathInterpolator(.2f, .69f, .23f, 1f))
                        .setDuration(200).start();
            } else {
                helpArrow.setRotation(helpFold.open ? 90f : 0f);
            }
        });
        l.addView(helpCard);
        l.addView(u.gap(14));

        LinearLayout form = u.card();
        form.addView(u.text("接口地址（Base URL）", 14, u.ink, true));
        form.addView(u.gap(6));
        form.addView(urlInput, MATCH_PARENT, WRAP);

        form.addView(u.gap(14));
        LinearLayout kHead = u.row();
        u.weight(kHead, u.text("API Key", 14, u.ink, true));
        boolean[] shown = {false};
        TextView[] toggleRef = new TextView[1];
        TextView toggle = u.chip("显示", u.blue, () -> {
            shown[0] = !shown[0];
            keyInput.setInputType(InputType.TYPE_CLASS_TEXT | (shown[0]
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            keyInput.setSelection(keyInput.getText().length());
            toggleRef[0].setText(shown[0] ? "隐藏" : "显示");
        });
        toggleRef[0] = toggle;
        kHead.addView(toggle);
        form.addView(kHead);
        form.addView(u.gap(6));
        form.addView(keyInput, MATCH_PARENT, WRAP);

        form.addView(u.gap(14));
        form.addView(u.text("模型名称 / 接入点 ID", 14, u.ink, true));
        form.addView(u.gap(6));
        form.addView(modelInput, MATCH_PARENT, WRAP);
        l.addView(form);

        l.addView(u.gap(12));
        l.addView(u.text("API Key 仅保存在本机应用私有存储中，不会随学习记录或题库导出。处理图片/PDF 请使用支持视觉的模型（如豆包 Vision、Qwen2.5-VL、GPT-4o、Gemini）。", 13, u.muted, false));
        l.addView(u.gap(16));

        Runnable saveAction = () -> {
            String uStr = urlInput.getText().toString().trim();
            String kStr = keyInput.getText().toString().trim();
            String mStr = modelInput.getText().toString().trim();
            try {
                normalizeEndpoint(uStr);
            } catch (IllegalArgumentException e) {
                a.toast(e.getMessage());
                return;
            }
            if (kStr.isEmpty() || mStr.isEmpty()) {
                a.toast("请填写完整的 API Key 和模型名称");
                return;
            }
            prefs.edit().putString(KEY_BASE, uStr).putString(KEY_TOKEN, kStr).putString(KEY_MODEL, mStr).apply();
            a.toast("已保存接口配置");
            a.onBackPressed();
        };

        l.addView(u.clearButton("保存配置", saveAction));
        l.addView(u.gap(10));
        l.addView(u.button("测试连接", false, () -> {
            String uStr = urlInput.getText().toString().trim();
            String kStr = keyInput.getText().toString().trim();
            String mStr = modelInput.getText().toString().trim();
            if (uStr.isEmpty() || kStr.isEmpty() || mStr.isEmpty()) {
                a.toast("请先填写接口地址、API Key 和模型名称");
                return;
            }
            a.files.work(() -> {
                String reply = callApi(uStr, kStr, mStr,
                        "你是连通性测试助手。", "请只回复 OK", new ArrayList<String>(), 32);
                return reply == null ? "" : reply.trim();
            }, reply -> new GlassSheet(a)
                    .setTitle("连接成功")
                    .setMessage("模型返回：" + (reply.length() > 80 ? reply.substring(0, 80) : reply))
                    .setNegativeButton("暂不保存", null)
                    .setPositiveButton("保存并使用", (d, w) -> saveAction.run())
                    .show());
        }));
        return a.pageScroll(l);
    }

    private void startGenerate(boolean continuation) {
        syncDraft();
        if (!configured()) {
            a.toast("请先配置 API 接口");
            a.open(this::configPage);
            return;
        }
        boolean hasVisual = !selectedImages.isEmpty() || selectedPdf != null;
        if (draftMaterial.trim().isEmpty() && !hasVisual) {
            a.toast("请粘贴学习资料、导入文本、选图或导入 PDF");
            return;
        }
        if (!hasVisual) {
            runTextOnly(continuation);
            return;
        }
        int startIdx = 0, endIdx;
        if (selectedPdf != null) {
            int[] range;
            try {
                range = parsePageRange(draftPageRange, selectedPdfPages);
            } catch (IllegalArgumentException e) {
                a.toast(e.getMessage());
                return;
            }
            startIdx = range[0];
            endIdx = range[1];
        } else {
            endIdx = selectedImages.size() - 1;
        }
        int totalPages = endIdx - startIdx + 1;
        int batches = (totalPages + BATCH_SIZE - 1) / BATCH_SIZE;
        final int sIdx = startIdx, eIdx = endIdx;
        if (totalPages > WARN_PAGES) {
            int minMins = Math.max(1, Math.round(batches * 0.4f));
            int maxMins = Math.max(2, Math.round(batches * 0.8f));
            new GlassSheet(a)
                    .setTitle("共 " + totalPages + " 页，确认分批生成？")
                    .setMessage("将按每 " + BATCH_SIZE + " 页一批、共 " + batches + " 批调用视觉模型（2 路并发约需 " + minMins + "–" + maxMins + " 分钟）。途中可随时停止并保留已生成题目。")
                    .setNegativeButton("先调整范围", null)
                    .setPositiveButton("开始生成", (d, w) -> runVisualBatches(sIdx, eIdx))
                    .show();
        } else {
            runVisualBatches(sIdx, eIdx);
        }
    }

    private LinearLayout generationPanel(GenerationMark mark, String title) {
        Ui u = a.u;
        LinearLayout panel = u.card();
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.addView(mark, u.dp(46), u.dp(46));
        panel.addView(u.gap(8));
        TextView heading = u.text(title, 17, u.ink, true);
        heading.setGravity(Gravity.CENTER);
        panel.addView(heading, MATCH_PARENT, WRAP);
        return panel;
    }

    private Dialog generationDialog(LinearLayout panel) {
        Ui u = a.u;
        Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setContentView(panel);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setDimAmount(u.dark ? .52f : .30f);
            win.setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels - u.dp(40), u.dp(360)), WRAP);
        }
        return dialog;
    }

    private void runTextOnly(boolean continuation) {
        final Context appCtx = a.getApplicationContext();
        final String base = baseUrl(), key = apiKey(), mod = model();
        final String course = draftCourse, extra = draftExtra, material = draftMaterial;
        final String prevProg = lastProgress;
        final BatchControl control = new BatchControl();
        Ui u = a.u;
        LinearLayout panel = generationPanel(new GenerationMark(u, false), "正在生成题库");
        panel.addView(u.gap(14));
        TextView[] stopHolder = new TextView[1];
        TextView stopBtn = u.button("停止生成", false, () -> {
            control.cancel();
            stopHolder[0].setEnabled(false);
            stopHolder[0].setText("正在停止…");
        });
        stopHolder[0] = stopBtn;
        panel.addView(stopBtn, MATCH_PARENT, WRAP);
        Dialog dialog = generationDialog(panel);
        if (!a.isFinishing() && !a.isDestroyed()) dialog.show();

        a.worker.execute(() -> {
            JSONObject parsed = null;
            boolean appending = false;
            int added = 0;
            String progress = "";
            Throwable issue = null;
            boolean userCancelled = false;
            try {
                control.check();
                String sysPrompt = a.files.asset("prompt.txt");
                StringBuilder user = new StringBuilder();
                if (!course.isEmpty()) user.append("课程名称：").append(course).append("\n");
                if (!extra.isEmpty()) user.append("出题要求：").append(extra).append("\n");
                if (continuation && !prevProg.isEmpty()) {
                    user.append("继续。上一批进度为：").append(prevProg).append("。请只输出下一批新题，不要重复已出的题。\n");
                }
                String body = material.trim();
                if (body.length() > MAX_INPUT_CHARS) body = body.substring(0, MAX_INPUT_CHARS);
                user.append("\n以下是学习资料：\n").append(body);
                String reply = callApi(base, key, mod, sysPrompt, user.toString(), new ArrayList<String>(), 4096, control);
                control.check();
                if (reply == null || reply.trim().isEmpty()) {
                    throw new IllegalArgumentException("AI 返回内容为空，请重试或换用其他模型。");
                }
                String maybeTitle = BankIO.aiTitle(reply);
                JSONObject existing = maybeTitle == null ? null : a.files.existingByAiTitle(maybeTitle);
                parsed = BankIO.parse(reply, existing);
                parsed.remove("photoSet");
                String bundled = a.files.bundledId;
                if (bundled != null && parsed.optString("id").equals(bundled)) {
                    parsed.put("id", ("copy-" + bundled).substring(0, Math.min(128, 5 + bundled.length())));
                    parsed.put("title", parsed.optString("title") + " · 导入版");
                }
                appending = existing != null;
                added = a.files.count(parsed) - a.files.count(existing);
                progress = parsed.optString("aiProgress", "").trim();
                if (!a.inForeground() && !control.stopped) {
                    String displayTitle = parsed.optString("title", maybeTitle == null ? "" : maybeTitle);
                    String noticeTitle = displayTitle.isEmpty() ? "AI 制题完成" : "AI 制题完成 · " + displayTitle;
                    String noticeBody = added > 0
                            ? "已生成 " + added + " 道新题，点此回到知返预览并导入。"
                            : "本次未检测到新增题目，点此回到知返查看。";
                    Notifier.postAiResult(appCtx, noticeTitle, noticeBody);
                }
            } catch (Exception | OutOfMemoryError ex) {
                issue = ex;
                if (!control.stopped && !a.inForeground()) {
                    String detail = ex instanceof OutOfMemoryError ? "图片过多，请压缩后重试。" : ex.getMessage();
                    if (detail == null || detail.isEmpty()) detail = "生成失败，请回到知返查看详情。";
                    if (detail.length() > 100) detail = detail.substring(0, 100);
                    Notifier.postAiResult(appCtx, "AI 制题未完成", detail);
                }
            } finally {
                userCancelled = control.stopped;
                control.cancel();
            }

            final JSONObject finalParsed = parsed;
            final boolean finalAppending = appending;
            final int finalAdded = added;
            final String finalProg = progress;
            final Throwable finalIssue = issue;
            final boolean wasCancelled = userCancelled;

            a.runOnUiThread(() -> {
                if (dialog.isShowing()) dialog.dismiss();
                if (a.isFinishing() || a.isDestroyed()) return;
                if (wasCancelled) {
                    a.toast("已停止生成");
                    return;
                }
                if (finalIssue != null) {
                    String detail = finalIssue instanceof OutOfMemoryError
                            ? "图片过多，请压缩图片后分批导入。"
                            : finalIssue.getMessage();
                    final String message = detail == null ? "无法处理返回内容，请重试。"
                            : detail.substring(0, Math.min(detail.length(), 400));
                    GlassSheet d = new GlassSheet(a)
                            .setTitle("操作未完成")
                            .setMessage(message)
                            .setPositiveButton("知道了", null);
                    if (finalIssue instanceof IllegalArgumentException) {
                        d.setNeutralButton("复制修正指令", (v, w) -> a.files.copy(
                                "请修正刚才的题库，错误信息为「" + message + "」。请保持课程名、题干和所有原题不变，只输出修正后的完整 JSON。"));
                    }
                    d.show();
                    return;
                }
                if (!finalProg.isEmpty()) lastProgress = finalProg;
                boolean complete = finalProg.isEmpty() || "已完成".equals(finalProg);
                a.files.showMerged(finalParsed, finalAppending, finalAdded, "",
                        complete ? new GenerationMark(a.u, true) : null);
            });
        });
    }

    // One instance per generation. Cancellation never touches another run or
    // waits for a network operation on the UI thread.
    static final class BatchControl {
        private volatile boolean stopped;
        private final List<Future<String>> jobs = new ArrayList<>();
        private final List<HttpURLConnection> active = new ArrayList<>();

        void check() {
            if (stopped) throw new CancellationException("生成已停止");
        }

        synchronized Future<String> submit(ExecutorService pool, Callable<String> work) {
            FutureTask<String> job = new FutureTask<>(work);
            if (stopped) job.cancel(false);
            else {
                jobs.add(job);
                pool.execute(job);
            }
            return job;
        }

        synchronized void attach(HttpURLConnection conn) {
            active.add(conn);
            check();
        }

        synchronized boolean detach(HttpURLConnection conn) {
            return active.remove(conn);
        }

        synchronized void cancel() {
            if (stopped) return;
            stopped = true;
            List<HttpURLConnection> abort = new ArrayList<>(active);
            active.clear();
            // No further jobs can be added. FutureTask leaves completed replies
            // readable and releases the collector even if disconnect is slow.
            new Thread(() -> {
                for (Future<String> job : jobs) job.cancel(false);
                for (HttpURLConnection conn : abort) disconnect(conn);
            }, "Zhifan-AI-stop").start();
        }
    }

    private static void disconnect(HttpURLConnection conn) {
        try { conn.disconnect(); } catch (RuntimeException ignored) {}
    }

    private void runVisualBatches(int startIdx, int endIdx) {
        final Context appCtx = a.getApplicationContext();
        final String base = baseUrl(), key = apiKey(), mod = model();
        final String course = draftCourse, extra = draftExtra, material = draftMaterial.trim();
        final Uri pdfUri = selectedPdf;
        final List<Uri> imageList = new ArrayList<>(selectedImages);
        final boolean isPdf = pdfUri != null;

        final List<int[]> chunks = new ArrayList<>();
        for (int p = startIdx; p <= endIdx; p += BATCH_SIZE) {
            chunks.add(new int[]{p, Math.min(endIdx, p + BATCH_SIZE - 1)});
        }
        final int totalBatches = chunks.size();
        final int totalPages = endIdx - startIdx + 1;
        final BatchControl control = new BatchControl();
        final AtomicInteger finishedCount = new AtomicInteger(0);

        Ui u = a.u;
        GenerationMark mark = new GenerationMark(u, false);
        LinearLayout panel = generationPanel(mark, "正在分批生成题库");
        panel.addView(u.gap(8));
        TextView progressText = u.text("准备第 1 / " + totalBatches + " 批（共 " + totalPages + " 页）…", 14, u.muted, false);
        progressText.setGravity(Gravity.CENTER);
        progressText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(progressText, MATCH_PARENT, WRAP);
        panel.addView(u.gap(14));
        TextView[] stopHolder = new TextView[1];
        TextView stopBtn = u.button("停止并保留已生成题目", false, () -> {
            control.cancel();
            stopHolder[0].setEnabled(false);
            stopHolder[0].setText("正在收尾…");
        });
        stopHolder[0] = stopBtn;
        panel.addView(stopBtn, MATCH_PARENT, WRAP);
        Dialog dialog = generationDialog(panel);
        if (!a.isFinishing() && !a.isDestroyed()) dialog.show();

        final Runnable updateUi = new Runnable() {
            @Override public void run() {
                if (control.stopped) return;
                int done = finishedCount.get();
                mark.processed(done, totalBatches);
                progressText.setText("已处理 " + done + " / " + totalBatches + " 批（共 " + totalPages + " 页）"
                        + (done < totalBatches ? "\n正在处理下一批…" : ""));
            }
        };

        a.worker.execute(() -> {
            JSONObject merged = null;
            JSONObject existingBase = null;
            int succeeded = 0;
            String firstError = null;
            List<String> failedRanges = new ArrayList<>();
            ParcelFileDescriptor pdfPfd = null;
            PdfRenderer pdfRenderer = null;
            final Object pdfLock = new Object();
            ExecutorService pool = null;
            boolean userCancelled = false;

            try {
                control.check();
                String sysPrompt = a.files.asset("prompt.txt");
                if (isPdf) {
                    pdfPfd = a.getContentResolver().openFileDescriptor(pdfUri, "r");
                    if (pdfPfd == null) throw new IllegalArgumentException("无法打开所选 PDF 文件。");
                    pdfRenderer = new PdfRenderer(pdfPfd);
                }
                final PdfRenderer activeRenderer = pdfRenderer;

                String baseTitle = course;
                if (!baseTitle.isEmpty()) {
                    try { existingBase = a.files.existingByAiTitle(baseTitle); } catch (Exception ignored) {}
                }

                // Batch 0 runs first to establish consistent course title and chapter names.
                pool = Executors.newFixedThreadPool(Math.min(CONCURRENCY, totalBatches));
                int[] firstChunk = chunks.get(0);
                try {
                    String reply0 = control.submit(pool, () -> {
                        List<String> urls0 = encodeChunk(activeRenderer, pdfLock, imageList, isPdf, firstChunk[0], firstChunk[1], control);
                        String user0 = buildBatchPrompt(course, "", extra, material, firstChunk[0] + 1, firstChunk[1] + 1, totalPages, 0);
                        return callApi(base, key, mod, sysPrompt, user0, urls0, 4096, control);
                    }).get();
                    if (reply0 == null || reply0.trim().isEmpty()) throw new IllegalArgumentException("AI 返回内容为空。");
                    String detected = BankIO.aiTitle(reply0);
                    if (detected != null && !BankIO.matchesAiExisting(detected, existingBase)) {
                        existingBase = null;
                        try { existingBase = a.files.existingByAiTitle(detected); } catch (Exception ignored) {}
                    }
                    merged = BankIO.parse(reply0, existingBase);
                    succeeded++;
                } catch (Exception | OutOfMemoryError ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    firstError = cause instanceof OutOfMemoryError
                            ? "图片或题库过大导致内存不足，请缩小页码范围后重试。"
                            : cause.getMessage();
                    failedRanges.add((firstChunk[0] + 1) + "–" + (firstChunk[1] + 1));
                }
                finishedCount.incrementAndGet();
                a.runOnUiThread(updateUi);

                // Remaining batches run with 2-way concurrency (PdfRenderer reads locked).
                if (!control.stopped && totalBatches > 1) {
                    final String lockedTitle = merged != null ? merged.optString("title", course) : course;
                    final String lockedTopics = merged != null ? joinTopics(merged) : "";
                    List<Future<String>> futures = new ArrayList<>();
                    for (int bi = 1; bi < totalBatches && !control.stopped; bi++) {
                        final int batchIdx = bi;
                        final int[] ch = chunks.get(bi);
                        futures.add(control.submit(pool, () -> {
                            List<String> urls = encodeChunk(activeRenderer, pdfLock, imageList, isPdf, ch[0], ch[1], control);
                            String user = buildBatchPrompt(lockedTitle, lockedTopics, extra, material,
                                    ch[0] + 1, ch[1] + 1, totalPages, batchIdx);
                            String reply = callApi(base, key, mod, sysPrompt, user, urls, 4096, control);
                            if (reply == null || reply.trim().isEmpty()) throw new IllegalArgumentException("返回内容为空");
                            return reply;
                        }));
                    }
                    for (int bi = 1; bi <= futures.size(); bi++) {
                        if (futures.get(bi - 1).isCancelled()) continue;
                        int[] ch = chunks.get(bi);
                        try {
                            String reply = futures.get(bi - 1).get();
                            if (reply == null) continue;
                            if (merged == null) {
                                String detected = BankIO.aiTitle(reply);
                                if (detected != null && !BankIO.matchesAiExisting(detected, existingBase)) {
                                    existingBase = null;
                                    try { existingBase = a.files.existingByAiTitle(detected); } catch (Exception ignored) {}
                                }
                            }
                            JSONObject baseForMerge = merged != null ? merged : existingBase;
                            merged = BankIO.parse(reply, baseForMerge);
                            succeeded++;
                        } catch (Exception | OutOfMemoryError ex) {
                            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                            if (firstError == null) {
                                firstError = cause instanceof OutOfMemoryError
                                        ? "图片或题库过大导致内存不足，请缩小页码范围后重试。"
                                        : cause.getMessage();
                            }
                            failedRanges.add((ch[0] + 1) + "–" + (ch[1] + 1));
                        } finally {
                            finishedCount.incrementAndGet();
                            if (!control.stopped) a.runOnUiThread(updateUi);
                        }
                    }
                }
            } catch (Exception | OutOfMemoryError fatal) {
                firstError = fatal instanceof OutOfMemoryError
                        ? "图片或题库过大导致内存不足，请缩小页码范围后重试。"
                        : fatal.getMessage();
            } finally {
                userCancelled = control.stopped;
                control.cancel();
                if (pool != null) pool.shutdownNow();
                // A cancelled Future may still be finishing a native page render.
                synchronized (pdfLock) {
                    if (pdfRenderer != null) try { pdfRenderer.close(); } catch (Exception ignored) {}
                    if (pdfPfd != null) try { pdfPfd.close(); } catch (Exception ignored) {}
                }
            }

            final JSONObject finalMerged = merged;
            final JSONObject finalExisting = existingBase;
            final int okCount = succeeded;
            final String errSummary = firstError == null ? "未知错误" : firstError;
            final List<String> missed = new ArrayList<>(failedRanges);
            final boolean wasCancelled = userCancelled;

            a.runOnUiThread(() -> {
                if (dialog.isShowing()) dialog.dismiss();
                if (!wasCancelled && !a.inForeground()) {
                    if (okCount == 0 || finalMerged == null) {
                        String brief = errSummary.length() > 100 ? errSummary.substring(0, 100) : errSummary;
                        Notifier.postAiResult(appCtx, "AI 制题未完成", brief);
                    } else {
                        int addedCount = a.files.count(finalMerged) - a.files.count(finalExisting);
                        String displayTitle = finalMerged.optString("title", course);
                        String noticeTitle = missed.isEmpty() ? "AI 制题完成" : "AI 制题部分完成";
                        if (!displayTitle.isEmpty()) noticeTitle += " · " + displayTitle;
                        String noticeBody = missed.isEmpty()
                                ? (addedCount > 0 ? "已完成 " + okCount + " / " + totalBatches + " 批，共新增 " + addedCount + " 题，点此预览并导入。"
                                    : "已完成 " + okCount + " / " + totalBatches + " 批，未检测到新增题目。")
                                : "已完成 " + okCount + " / " + totalBatches + " 批，已保留 " + Math.max(0, addedCount) + " 道新题，点此查看。";
                        Notifier.postAiResult(appCtx, noticeTitle, noticeBody);
                    }
                }
                if (a.isFinishing() || a.isDestroyed()) return;
                if (okCount == 0 || finalMerged == null) {
                    if (wasCancelled) {
                        a.toast("已停止生成，暂无已完成的批次");
                        return;
                    }
                    String hint = "";
                    String low = errSummary.toLowerCase();
                    if (low.contains("image") || low.contains("vision") || low.contains("multimodal")
                            || low.contains("400") || low.contains("422")) {
                        hint = "\n\n提示：当前模型可能不支持图片/PDF，请换用视觉模型或改用“导入文本”。";
                    }
                    new GlassSheet(a)
                            .setTitle("生成未完成")
                            .setMessage(errSummary + hint)
                            .setPositiveButton("知道了", null)
                            .show();
                    return;
                }
                try {
                    finalMerged.remove("photoSet");
                    if (finalMerged.optString("id").equals(a.files.bundledId)) {
                        String bid = a.files.bundledId;
                        finalMerged.put("id", ("copy-" + bid).substring(0, Math.min(128, 5 + bid.length())));
                        finalMerged.put("title", finalMerged.optString("title") + " · 导入版");
                    }
                } catch (Exception ignored) {}

                StringBuilder notice = new StringBuilder();
                if (wasCancelled) {
                    notice.append("已提前停止：已完成 ").append(okCount).append(" / ").append(totalBatches).append(" 批，已保留生成题目。");
                } else if (!missed.isEmpty()) {
                    notice.append("已完成 ").append(okCount).append(" / ").append(totalBatches)
                            .append(" 批（第 ").append(TextUtils.join("、", missed)).append(" 页失败：")
                            .append(errSummary.length() > 80 ? errSummary.substring(0, 80) : errSummary)
                            .append("），已保留其余题目。");
                }
                int added = a.files.count(finalMerged) - a.files.count(finalExisting);
                // The progress dialog closes immediately. Draw the check in the incoming
                // preview, never on cancellation, failed batches or an empty addition.
                boolean complete = !wasCancelled && missed.isEmpty() && okCount == totalBatches;
                a.files.showMerged(finalMerged, finalExisting != null, added, notice.toString(),
                        complete ? new GenerationMark(u, true) : null);
            });
        });
    }

    private List<String> encodeChunk(PdfRenderer renderer, Object pdfLock, List<Uri> imageList,
            boolean isPdf, int from, int to, BatchControl control) throws Exception {
        List<String> urls = new ArrayList<>(to - from + 1);
        for (int p = from; p <= to; p++) {
            control.check();
            Bitmap bmp;
            if (isPdf) {
                synchronized (pdfLock) {
                    control.check();
                    bmp = renderPdfPage(renderer, p, MAX_IMAGE_DIM);
                }
            } else {
                bmp = decodeScaledImage(imageList.get(p));
            }
            urls.add(bitmapToDataUrl(bmp));
        }
        control.check();
        return urls;
    }

    private static String joinTopics(JSONObject bank) {
        JSONArray topics = bank.optJSONArray("topics");
        if (topics == null || topics.length() == 0) return "";
        List<String> names = new ArrayList<>();
        for (int i = 0; i < topics.length(); i++) {
            String t = topics.optString(i).trim();
            if (!t.isEmpty()) names.add(t);
        }
        return TextUtils.join("、", names);
    }

    private static String buildBatchPrompt(String course, String existingTopics, String extra,
            String material, int fromPage, int toPage, int totalPages, int batchIdx) {
        StringBuilder sb = new StringBuilder();
        if (!course.isEmpty()) sb.append("课程名称：").append(course).append("\n");
        if (!existingTopics.isEmpty()) sb.append("已有章节（同章请沿用一致名称）：").append(existingTopics).append("\n");
        if (!extra.isEmpty()) sb.append("出题要求：").append(extra).append("\n");
        sb.append("当前为第 ").append(fromPage).append("–").append(toPage)
                .append(" 页（本次共 ").append(totalPages).append(" 页），请针对本批图片内容整理题库");
        if (batchIdx > 0) sb.append("，不要重复上一批已出的题，且保持课程名称与前一批完全一致");
        sb.append("。\n");
        if (!material.isEmpty()) {
            String body = material.length() > 12_000 ? material.substring(0, 12_000) : material;
            sb.append("\n补充文字资料：\n").append(body);
        }
        return sb.toString();
    }

    static String callApi(String baseUrl, String apiKey, String model, String systemPrompt,
            String userText, List<String> imageDataUrls, int maxTokens) throws Exception {
        return callApi(baseUrl, apiKey, model, systemPrompt, userText, imageDataUrls, maxTokens, null);
    }

    private static String callApi(String baseUrl, String apiKey, String model, String systemPrompt,
            String userText, List<String> imageDataUrls, int maxTokens, BatchControl control) throws Exception {
        if (control != null) control.check();
        String endpoint = normalizeEndpoint(baseUrl);
        JSONObject payload = new JSONObject();
        payload.put("model", model);
        payload.put("temperature", 0.3);
        if (maxTokens > 0) payload.put("max_tokens", maxTokens);

        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
        JSONObject userMsg = new JSONObject().put("role", "user");
        if (imageDataUrls == null || imageDataUrls.isEmpty()) {
            userMsg.put("content", userText);
        } else {
            JSONArray parts = new JSONArray();
            parts.put(new JSONObject().put("type", "text").put("text", userText));
            for (String url : imageDataUrls) {
                parts.put(new JSONObject()
                        .put("type", "image_url")
                        .put("image_url", new JSONObject().put("url", url)));
            }
            userMsg.put("content", parts);
        }
        messages.put(userMsg);
        payload.put("messages", messages);

        byte[] body = payload.toString().getBytes(UTF_8);
        if (control != null) control.check();
        return send((HttpURLConnection) new URL(endpoint).openConnection(), apiKey, body, control);
    }

    static String send(HttpURLConnection conn, String apiKey, byte[] body, BatchControl control) throws Exception {
        int code;
        String respText;
        try {
            if (control != null) control.attach(conn);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(120_000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);

            if (control != null) control.check();
            try (OutputStream os = conn.getOutputStream()) {
                if (control != null) control.check();
                os.write(body);
            }
            if (control != null) control.check();
            code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            respText = stream == null ? "" : new String(FilesHub.read(stream, 8), UTF_8);
        } finally {
            if (control == null || control.detach(conn)) disconnect(conn);
        }

        if (code < 200 || code >= 300) {
            String detail = "";
            try {
                JSONObject errObj = new JSONObject(respText);
                JSONObject err = errObj.optJSONObject("error");
                if (err != null) detail = err.optString("message", "");
            } catch (Exception ignored) {}
            if (code == 401 || code == 403) throw new IllegalStateException("API Key 无效或无权限（" + code + "）" + (detail.isEmpty() ? "" : "：" + detail));
            if (code == 404) throw new IllegalStateException("接口地址或模型名不存在（404）" + (detail.isEmpty() ? "" : "：" + detail));
            if (code == 429) throw new IllegalStateException("请求过于频繁或额度不足（429）" + (detail.isEmpty() ? "" : "：" + detail));
            throw new IllegalStateException("接口请求失败（" + code + "）" + (detail.isEmpty() ? "" : "：" + detail));
        }

        JSONObject root = new JSONObject(respText);
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            throw new IllegalArgumentException("接口未返回 choices 内容，请确认模型兼容 OpenAI Chat Completions 格式。");
        }
        JSONObject message = choices.getJSONObject(0).optJSONObject("message");
        if (message == null) throw new IllegalArgumentException("接口返回格式缺少 message 字段。");
        Object content = message.opt("content");
        if (content instanceof String) return (String) content;
        if (content instanceof JSONArray) {
            StringBuilder sb = new StringBuilder();
            JSONArray arr = (JSONArray) content;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject part = arr.optJSONObject(i);
                if (part != null && part.has("text")) sb.append(part.optString("text"));
            }
            return sb.toString();
        }
        return "";
    }
}
