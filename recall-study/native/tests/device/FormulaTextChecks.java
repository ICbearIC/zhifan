package cn.zhifan.nativeapp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Spanned;
import android.text.TextPaint;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashSet;

/** Unit checks for FormulaText over-marks, sub/superscripts, ClozeText integration, and prompt rules. */
public final class FormulaTextChecks {
    private static int count;

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        count++;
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

    @SuppressWarnings("unchecked")
    private static <T> T[] spans(CharSequence cs, Class<T> cls) {
        if (!(cs instanceof Spanned)) return (T[]) java.lang.reflect.Array.newInstance(cls, 0);
        return ((Spanned) cs).getSpans(0, cs.length(), cls);
    }

    private static String spanText(CharSequence cs, Object span) {
        Spanned sp = (Spanned) cs;
        return cs.subSequence(sp.getSpanStart(span), sp.getSpanEnd(span)).toString();
    }

    private static boolean hasScript(CharSequence cs, boolean sup, String expected) {
        for (FormulaText.ScriptSpan s : spans(cs, FormulaText.ScriptSpan.class)) {
            if (s.superscript == sup && expected.equals(spanText(cs, s))) return true;
        }
        return false;
    }

    public static void check(Context c) throws Exception {
        count = 0;

        // 1. Fast path returns exact String reference.
        String plain = "材料现代测试技术 2026 年复习";
        check(FormulaText.format(plain) == plain, "纯文本走快速路径返回原 String");

        // 2. False-positive guards.
        for (String safe : new String[]{
                "测量试样物质与参比物的______随温度变化",
                "app_debug 包名 cn.zhifan.nativeapp",
                "参考图 slide_2.jpg 与 report_v1.png",
                "详见 https://example.com/a_b?c_d=1"
        }) {
            CharSequence out = FormulaText.format(safe);
            check(spans(out, FormulaText.ScriptSpan.class).length == 0, "不误伤非公式文本: " + safe);
        }

        // 3. Layer 1: OverMarkSpan detection & Unicode fidelity.
        String crystal = "(1\u030410)、(1\u03041\u03040)、[3\u030421]、a\u20D7、b\u20D7、c\u20D7、G\u20D7_hkl、a\u20D7₁、a\u20D7*";
        CharSequence fmtCrystal = FormulaText.format(crystal);
        check(fmtCrystal.toString().equals("(1\u030410)、(1\u03041\u03040)、[3\u030421]、a\u20D7、b\u20D7、c\u20D7、G\u20D7\u2060hkl、a\u20D7₁、a\u20D7*"),
                "组合符号原文保留且仅剥离下标符号 _ 并防断行");
        FormulaText.OverMarkSpan[] marks = spans(fmtCrystal, FormulaText.OverMarkSpan.class);
        check(marks.length == 10, "识别全部 10 处顶部组合符号，实际: " + marks.length);
        check(hasScript(fmtCrystal, false, "hkl"), "G⃗_hkl 复合下标生效");

        // 4. Verify OverMarkSpan metrics & vector pixels above digit (regular, bold, alpha).
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(48f);
        tp.setColor(Color.WHITE);
        for (boolean bold : new boolean[]{false, true}) {
            tp.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
            FormulaText.OverMarkSpan barSpan = new FormulaText.OverMarkSpan("1", '\u0304');
            Paint.FontMetricsInt baseFm = new Paint.FontMetricsInt();
            tp.getFontMetricsInt(baseFm);
            Paint.FontMetricsInt spanFm = new Paint.FontMetricsInt();
            int w = barSpan.getSize(tp, "1\u0304", 0, 2, spanFm);
            check(w > 0, "OverMarkSpan 宽度为正");
            check(spanFm.ascent <= baseFm.ascent, "OverMarkSpan 向上扩出顶边余量");

            Bitmap bmp = Bitmap.createBitmap(w + 20, 120, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.TRANSPARENT);
            Canvas canvas = new Canvas(bmp);
            int baseline = 88;
            android.graphics.Rect digitBounds = new android.graphics.Rect();
            tp.getTextBounds("1", 0, 1, digitBounds);
            tp.setAlpha(180);
            barSpan.draw(canvas, "1\u0304", 0, 2, 10f, 0, baseline, 120, tp);
            int digitTopY = baseline + digitBounds.top;
            boolean hasTopPixel = false;
            for (int py = 0; py < digitTopY - 1; py++) {
                for (int px = 0; px < bmp.getWidth(); px++) {
                    if (Color.alpha(bmp.getPixel(px, py)) > 20) {
                        hasTopPixel = true;
                        break;
                    }
                }
                if (hasTopPixel) break;
            }
            bmp.recycle();
            check(hasTopPixel, "上横线绘制在数字顶部以上 (bold=" + bold + ")");
            tp.setAlpha(255);
        }

        // 5. Layer 2: subscript / superscript formulas & baseline direction.
        TextPaint dirPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        dirPaint.setTextSize(40f);
        dirPaint.baselineShift = 0;
        new FormulaText.ScriptSpan(true).updateDrawState(dirPaint);
        check(dirPaint.baselineShift < 0, "上标 baselineShift 为负（向上抬升）");
        dirPaint.setTextSize(40f);
        dirPaint.baselineShift = 0;
        new FormulaText.ScriptSpan(false).updateDrawState(dirPaint);
        check(dirPaint.baselineShift > 0, "下标 baselineShift 为正（向下沉降）");

        check(hasScript(FormulaText.format("2d_hkl sinθ"), false, "hkl"), "2d_hkl 下标");
        check(hasScript(FormulaText.format("F*_HKL"), false, "HKL"), "F*_HKL 下标");
        check(hasScript(FormulaText.format("F²_HKL"), false, "HKL"), "F²_HKL 下标");
        check(hasScript(FormulaText.format("I′_A / I_S"), false, "A"), "I′_A 下标");
        CharSequence gBraced = FormulaText.format("g_{A→B}");
        check("gA→B".equals(gBraced.toString()) && hasScript(gBraced, false, "A→B"), "g_{A→B} 花括号下标");
        CharSequence gParen = FormulaText.format("g_(A→B)");
        check("gA→B".equals(gParen.toString()) && hasScript(gParen, false, "A→B"), "g_(A→B) 圆括号下标");
        CharSequence ksa = FormulaText.format("K_S^A");
        check("KSA".equals(ksa.toString()) && hasScript(ksa, false, "S") && hasScript(ksa, true, "A"), "K_S^A 同基上下标");
        CharSequence expNeg = FormulaText.format("e^(-μt)");
        check("e-μt".equals(expNeg.toString()) && hasScript(expNeg, true, "-μt"), "e^(-μt) 指数上标");
        CharSequence expNested = FormulaText.format("e^(iφ_j)");
        check("eiφj".equals(expNested.toString()) && hasScript(expNested, true, "iφj") && hasScript(expNested, false, "j"),
                "e^(iφ_j) 嵌套上下标");
        CharSequence intInf = FormulaText.format("∫₀^∞ U(r)dr");
        check(hasScript(intInf, true, "∞"), "∫₀^∞ 积分上限");
        CharSequence zTgt = FormulaText.format("Z_靶 − 1");
        check(hasScript(zTgt, false, "靶"), "Z_靶 短中文下标");
        CharSequence zSamp = FormulaText.format("Z_试样");
        check(hasScript(zSamp, false, "试样"), "Z_试样 两字中文下标");
        CharSequence muCu = FormulaText.format("μ_m(Cu)");
        check(hasScript(muCu, false, "m") && !hasScript(muCu, false, "Cu"), "μ_m(Cu) 不误伤括号参数");
        CharSequence iABiao = FormulaText.format("I_A表示电流");
        check(hasScript(iABiao, false, "A") && !hasScript(iABiao, false, "A表"), "I_A表示 只下标 A");

        // Chemical formulas & parenthesized subscripts.
        CharSequence h2o = FormulaText.format("H_2O");
        check("H2O".equals(h2o.toString()) && hasScript(h2o, false, "2") && !hasScript(h2o, false, "2O"), "H_2O 仅下标数字 2");
        CharSequence fe2o3 = FormulaText.format("Fe_2O_3");
        check("Fe2O3".equals(fe2o3.toString()) && hasScript(fe2o3, false, "2") && hasScript(fe2o3, false, "3"), "Fe_2O_3 双下标正确切分");
        CharSequence c6h12o6 = FormulaText.format("C_6H_12O_6");
        check("C6H12O6".equals(c6h12o6.toString()) && hasScript(c6h12o6, false, "6") && hasScript(c6h12o6, false, "12"), "C_6H_12O_6 连续下标");
        CharSequence lixcoo2 = FormulaText.format("Li_xCoO_2");
        check("LixCoO2".equals(lixcoo2.toString()) && hasScript(lixcoo2, false, "x") && hasScript(lixcoo2, false, "2"), "Li_xCoO_2 字母下标遇到大写元素截断");
        CharSequence kAlpha1 = FormulaText.format("K_α1");
        check(hasScript(kAlpha1, false, "α1"), "K_α1 希腊字母加数字下标");
        CharSequence caoh2 = FormulaText.format("Ca(OH)_2");
        check("Ca(OH)2".equals(caoh2.toString()) && hasScript(caoh2, false, "2"), "Ca(OH)_2 右括号下标");
        CharSequence nh42so4 = FormulaText.format("(NH_4)_2SO_4");
        check("(NH4)2SO4".equals(nh42so4.toString()) && hasScript(nh42so4, false, "4") && hasScript(nh42so4, false, "2"), "(NH_4)_2SO_4 复合括号下标");
        CharSequence dgT = FormulaText.format("(ΔG)_T");
        check("(ΔG)T".equals(dgT.toString()) && hasScript(dgT, false, "T"), "(ΔG)_T 右括号字母下标");

        // Surrogate-pair base with top combining mark.
        CharSequence mathVec = FormulaText.format("\uD835\uDC4E\u20D7");
        FormulaText.OverMarkSpan[] mathMarks = spans(mathVec, FormulaText.OverMarkSpan.class);
        check(mathMarks.length == 1 && "\uD835\uDC4E".equals(mathMarks[0].base), "数学代理对字母顶标不被拆断");

        // Superscript-nested overmark accounts for negative baselineShift.
        CharSequence supVec = FormulaText.format("x^{a\u20D7}");
        check(hasScript(supVec, true, "a\u20D7") && spans(supVec, FormulaText.OverMarkSpan.class).length == 1, "x^{a⃗} 上标嵌套顶标");
        TextPaint shiftPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        shiftPaint.setTextSize(40f);
        Paint.FontMetricsInt fmNoShift = new Paint.FontMetricsInt();
        Paint.FontMetricsInt fmShifted = new Paint.FontMetricsInt();
        FormulaText.OverMarkSpan vecSpan = new FormulaText.OverMarkSpan("a", '\u20D7');
        shiftPaint.baselineShift = 0;
        vecSpan.getSize(shiftPaint, "a\u20D7", 0, 2, fmNoShift);
        shiftPaint.baselineShift = -12;
        vecSpan.getSize(shiftPaint, "a\u20D7", 0, 2, fmShifted);
        check(fmShifted.ascent < fmNoShift.ascent, "OverMarkSpan 负 baselineShift 向上扩展 ascent");

        // 6. ClozeText integration with combining mark and subscript.
        Ui u = new Ui(c, Ui.LIGHT);
        ClozeText cloze = new ClozeText(u, "已知 {{b\u20D7、c\u20D7}} 与 {{1 / d_hkl}} 关系",
                true, new HashSet<>(Collections.emptySet()), slot -> {});
        check(cloze.slotCount() == 2, "ClozeText 挖空数量正确");
        CharSequence ct = cloze.getText();
        check(spans(ct, FormulaText.OverMarkSpan.class).length == 2, "ClozeText 应用 OverMarkSpan");
        check(hasScript(ct, false, "hkl"), "ClozeText 应用 ScriptSpan");

        // Draw ghost helper smoke test.
        Bitmap ghostBmp = Bitmap.createBitmap(240, 80, Bitmap.Config.ARGB_8888);
        Canvas ghostCanvas = new Canvas(ghostBmp);
        TextPaint gp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        gp.setTextSize(32f);
        gp.setColor(Color.BLUE);
        FormulaText.drawCentered(ghostCanvas, FormulaText.format("b\u20D7、c\u20D7"), 120f, 52f, gp, 180f, 1f);
        FormulaText.drawCentered(ghostCanvas, FormulaText.format("1 / d_hkl"), 120f, 52f, gp, 180f, 1f);
        ghostBmp.recycle();

        // 7. Prompt includes formula formatting rule.
        String prompt = asset(c, "prompt.txt");
        check(prompt.contains("禁止写 LaTeX") && prompt.contains("1̄") && prompt.contains("a⃗"),
                "prompt.txt 包含公式与组合符号规范");

        System.out.println("FormulaTextChecks: " + count + " passed");
    }
}
