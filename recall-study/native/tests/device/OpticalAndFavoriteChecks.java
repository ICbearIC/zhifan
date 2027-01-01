package cn.zhifan.nativeapp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;
import java.util.Collections;

/** Device unit checks for EdgeBeam.GOLD rendering and GlassLight reactive color field. */
final class OpticalAndFavoriteChecks {
    private OpticalAndFavoriteChecks() {}

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError("OpticalAndFavoriteChecks: " + msg);
    }

    private static boolean hasGoldPixel(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                int p = bmp.getPixel(x, y);
                if (Color.alpha(p) > 30 && Color.red(p) > 150 && Color.green(p) > 90 && Color.red(p) > Color.blue(p) + 40) {
                    return true;
                }
            }
        }
        return false;
    }

    static void check(Context c) {
        // 1) EdgeBeam.GOLD renders warm amber/gold pixels in both dark and light modes.
        for (boolean dark : new boolean[]{false, true}) {
            Ui ui = new Ui(c, dark ? Ui.DARK : Ui.LIGHT);
            ui.apply(dark ? Ui.DARK : Ui.LIGHT, true, dark);
            EdgeBeam beam = new EdgeBeam(ui).tone(EdgeBeam.GOLD);
            Bitmap bmp = Bitmap.createBitmap(180, 120, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(bmp);
                beam.draw(canvas, 180f, 0f, 120f, 20f, 20f, 20f, 0.45f, 0.9f, 0.7f, 0.9f);
                ok(hasGoldPixel(bmp), "EdgeBeam.GOLD draw produces gold pixels (dark=" + dark + ")");

                bmp.eraseColor(Color.TRANSPARENT);
                beam.screen(canvas, 180f, 120f, 1, 60f, 0.9f, 0.25f, true);
                ok(hasGoldPixel(bmp), "EdgeBeam.GOLD screen produces gold pixels (dark=" + dark + ")");

                // Perimeter-projected screenFrom with organic variation: lights bezel & keeps center clear.
                float[] crests = new float[8];
                bmp.eraseColor(Color.TRANSPARENT);
                beam.variation(1.35f, 0.7f, 0.5f);
                beam.screenFrom(canvas, 180f, 120f, 90f, 18f, 0.95f, 0.24f, true, crests);
                ok(hasGoldPixel(bmp), "EdgeBeam.GOLD screenFrom(top) produces gold pixels (dark=" + dark + ")");
                ok(maxAlphaInBox(bmp, 50, 0, 130, 12) > 80, "EdgeBeam.screenFrom(top) lights top bezel (dark=" + dark + ")");
                ok(Color.alpha(bmp.getPixel(90, 60)) == 0, "EdgeBeam.screenFrom leaves screen center crystal clear (dark=" + dark + ")");
                ok(Math.hypot(crests[0] - crests[4], crests[1] - crests[5]) > 20f, "EdgeBeam.screenFrom splits two crests (dark=" + dark + ")");
                beam.variation(0f, 0f, 0f);

                // Bottom-right origin lights bottom-right bezel cleanly.
                bmp.eraseColor(Color.TRANSPARENT);
                beam.screenFrom(canvas, 180f, 120f, 162f, 108f, 0.95f, 0.22f, true, crests);
                ok(maxAlphaInBox(bmp, 150, 90, 179, 119) > 80, "EdgeBeam.screenFrom(bottom-right) lights bottom-right bezel (dark=" + dark + ")");

                bmp.eraseColor(Color.TRANSPARENT);
                beam.drawCorner(canvas, 180f, 120f, 16f, 16f, 16f, 20f, 20f, 0.45f, 0.9f, 0.7f, 0.9f);
                ok(hasGoldPixel(bmp), "EdgeBeam.GOLD drawCorner produces gold pixels (dark=" + dark + ")");
            } finally {
                bmp.recycle();
            }
        }

        // 2) GlassLight reactive field: luminous specular tones, idle=0, pulses & star ambient.
        Ui glassUi = new Ui(c, Ui.DARK);
        glassUi.apply(Ui.DARK, true, true);
        GlassLight gl = glassUi.light;
        int goldCol = gl.reactiveToneColor(EdgeBeam.GOLD);
        ok(Color.red(goldCol) >= 250 && Color.green(goldCol) >= 200, "dark gold tone stays luminous");
        Ui lightUi = new Ui(c, Ui.LIGHT);
        lightUi.apply(Ui.LIGHT, true, false);
        int lightGold = lightUi.light.reactiveToneColor(EdgeBeam.GOLD);
        ok(Color.red(lightGold) >= 250 && Color.green(lightGold) >= 195, "light gold tone stays luminous, never brown");
        float[] out = new float[4];
        ok(gl.sampleReactive(null, out) == 0, "idle unstarred GlassLight returns 0");

        int[] tones = {EdgeBeam.GREEN, EdgeBeam.RED, EdgeBeam.GOLD};
        for (int tone : tones) {
            gl.pulseColor(tone, Float.NaN, Float.NaN, 0.85f);
            int col = gl.sampleReactive(null, out);
            ok(col == gl.reactiveToneColor(tone), "pulse tone color matches for tone=" + tone);
            ok(out[2] > 0.5f, "pulse intensity positive for tone=" + tone);
            ok(Math.round(out[3]) == tone, "pulse tone index matches for tone=" + tone);
        }

        // Clear pulse, enable persistent star light.
        gl.refresh();
        ok(gl.sampleReactive(null, out) == 0, "refresh clears transient pulse");
        gl.setStarLight(true, Float.NaN, Float.NaN, true);
        int starCol = gl.sampleReactive(null, out);
        ok(starCol == gl.reactiveToneColor(EdgeBeam.GOLD), "star burst emits gold color");
        ok(out[2] > 0.5f, "star burst intensity positive");
        gl.refresh();
        int persistCol = gl.sampleReactive(null, out);
        ok(persistCol == gl.reactiveToneColor(EdgeBeam.GOLD), "star ambient persists after refresh");
        ok(out[2] > 0.1f, "star ambient intensity positive");
        gl.setStarLight(false, Float.NaN, Float.NaN, false);
        ok(gl.sampleReactive(null, out) == 0, "clearing star light without anchor clears immediately without phantom bleed");
        gl.refresh();
        ok(gl.sampleReactive(null, out) == 0, "clearing star light stays 0 after refresh");

        // 3) Degradation paths: !ui.glass and !ui.glassGlow always return 0.
        Ui flatUi = new Ui(c, Ui.LIGHT);
        flatUi.apply(Ui.LIGHT, false, false);
        flatUi.light.pulseColor(EdgeBeam.GOLD, 100f, 100f, 0.9f);
        flatUi.light.setStarLight(true, 100f, 100f, true);
        flatUi.light.setLiveLight(EdgeBeam.GOLD, 100f, 100f, 0.9f);
        ok(flatUi.light.sampleReactive(null, out) == 0, "non-glass mode returns 0");

        Ui noGlowUi = new Ui(c, Ui.LIGHT);
        noGlowUi.apply(Ui.LIGHT, true, false);
        noGlowUi.glassGlow = false;
        noGlowUi.light.pulseColor(EdgeBeam.GOLD, 100f, 100f, 0.9f);
        noGlowUi.light.setStarLight(true, 100f, 100f, true);
        noGlowUi.light.setLiveLight(EdgeBeam.GOLD, 100f, 100f, 0.9f);
        ok(noGlowUi.light.sampleReactive(null, out) == 0, "glassGlow=false suppresses reactive light");

        // 3b) Live interactive point-light (pull-down drag): reports tone and clears cleanly.
        gl.refresh();
        gl.setLiveLight(EdgeBeam.GOLD, 450f, 180f, 0.85f);
        int liveCol = gl.sampleReactive(null, out);
        ok(liveCol == gl.reactiveToneColor(EdgeBeam.GOLD), "live point-light emits gold color");
        ok(out[2] > 0.2f, "live point-light intensity positive");
        gl.clearLiveLight();
        gl.refresh();
        ok(gl.sampleReactive(null, out) == 0, "clearLiveLight resets cleanly");

        // 4) Thick Acrylic / Ice Block Internal Lightguide physics:
        //    - early arrival (0.08): near entry facet bright white-core, far corner darker
        //    - internal transit (0.20): translucent internal volume shaft glides inside slab
        //    - exit focus (0.28): opposite far corner focuses pure-white + micro-tinted exit spot
        //    - different organic seeds produce distinct internal/bevel patterns
        //    - overlayMode keeps button center clean so text is never veiled
        //    - late exit clears cleanly
        GlassCaustic caustic = new GlassCaustic();
        for (boolean dark : new boolean[]{false, true}) {
            Bitmap bmp = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
            Bitmap bmpAlt = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(bmp);
                int gold = dark ? 0xffffd842 : 0xffffc618;
                caustic.draw(canvas, 0f, 0f, 320f, 180f, 24f,
                        0f, 0f, 340f, 200f,
                        true, 0.08f, 600f, 240f, 0.95f, gold, dark, 2f, 255, 1f, 0f, 0f, 0.5f, false);
                int brMax = maxAlphaInBox(bmp, 275, 135, 319, 179);
                int tlEarly = maxAlphaInBox(bmp, 0, 0, 45, 45);
                ok(brMax > 90, "Acrylic entry facet bright on arrival (dark=" + dark + ", max=" + brMax + ")");
                ok(tlEarly < brMax, "Acrylic far corner darker before internal transit (dark=" + dark + ", tl=" + tlEarly + ", br=" + brMax + ")");

                bmp.eraseColor(Color.TRANSPARENT);
                caustic.draw(canvas, 0f, 0f, 320f, 180f, 24f,
                        0f, 0f, 340f, 200f,
                        true, 0.20f, 600f, 240f, 0.95f, gold, dark, 2f, 255, 1f, 0.4f, 6f, 0.5f, false);
                int midCenter = Color.alpha(bmp.getPixel(160, 90));
                ok(midCenter > 10 && midCenter < 190,
                        "Acrylic internal lightguide transmits translucent volume through slab (dark=" + dark + ", centerA=" + midCenter + ")");

                bmp.eraseColor(Color.TRANSPARENT);
                caustic.draw(canvas, 0f, 0f, 320f, 180f, 24f,
                        0f, 0f, 340f, 200f,
                        true, 0.28f, 600f, 240f, 0.95f, gold, dark, 2f, 255, 1f, 0.6f, 10f, 0.5f, false);
                int tlExit = maxAlphaInBox(bmp, 0, 0, 45, 45);
                ok(tlExit > 70, "Acrylic opposite corner catches white-core exit focus (dark=" + dark + ", tl=" + tlExit + ")");

                Canvas canvasAlt = new Canvas(bmpAlt);
                caustic.draw(canvasAlt, 0f, 0f, 320f, 180f, 24f,
                        0f, 0f, 340f, 200f,
                        true, 0.28f, 600f, 240f, 0.95f, gold, dark, 2f, 255, 1f, 3.8f, -10f, 0.5f, false);
                int diffPx = 0;
                for (int y = 0; y < 180; y += 3) {
                    for (int x = 0; x < 320; x += 3) {
                        if (Math.abs(Color.alpha(bmp.getPixel(x, y)) - Color.alpha(bmpAlt.getPixel(x, y))) > 8) diffPx++;
                    }
                }
                ok(diffPx > 12, "Different organic wave seeds produce distinct internal patterns (dark=" + dark + ", diffPx=" + diffPx + ")");

                bmp.eraseColor(Color.TRANSPARENT);
                caustic.draw(canvas, 0f, 0f, 320f, 180f, 24f,
                        0f, 0f, 340f, 200f,
                        true, 0.20f, 600f, 240f, 0.95f, gold, dark, 2f, 255, 1f, 0f, 0f, 0.5f, true);
                int overlayCenter = Color.alpha(bmp.getPixel(160, 90));
                ok(overlayCenter < 35, "Overlay mode keeps button text center clean (dark=" + dark + ", centerA=" + overlayCenter + ")");

                bmp.eraseColor(Color.TRANSPARENT);
                caustic.draw(canvas, 0f, 0f, 320f, 180f, 24f,
                        0f, 0f, 340f, 200f,
                        true, 0.92f, 1400f, 240f, 0.95f, gold, dark, 2f, 255, 1f, 0f, 0f, 1.0f, false);
                int lateCenter = Color.alpha(bmp.getPixel(160, 90));
                int lateFar = maxAlphaInBox(bmp, 0, 0, 45, 45);
                ok(lateCenter < 10 && lateFar < 10, "Acrylic lightguide clears cleanly after phone-scale exit (dark=" + dark + ", lateFar=" + lateFar + ")");

                bmp.eraseColor(Color.TRANSPARENT);
                caustic.draw(canvas, 0f, 0f, 320f, 180f, 24f,
                        0f, 0f, 340f, 200f,
                        true, 0.96f, 600f, 240f, 0.03f, gold, dark, 2f, 255, 1f, 0f, 0f, 1.0f, false);
                int decayCenter = Color.alpha(bmp.getPixel(160, 90));
                int decayFar = maxAlphaInBox(bmp, 0, 0, 45, 45);
                ok(decayCenter < 10 && decayFar < 10, "Acrylic lightguide clears cleanly on late energy decay (dark=" + dark + ", decayFar=" + decayFar + ")");
            } finally {
                bmp.recycle();
                bmpAlt.recycle();
            }
        }

        // 5) GlassSelect liquid metaball geometry: overlap + stretching neck + upward flip.
        Path selPath = new Path();
        RectF scratch = new RectF();
        RectF bounds = new RectF();
        RectF trig = new RectF(40f, 120f, 360f, 212f);
        RectF overlapList = new RectF(40f, 150f, 360f, 310f);
        GlassSelect.buildConnectedPath(selPath, trig, 36f, overlapList, 44f, 0f, true, scratch);
        selPath.computeBounds(bounds, true);
        ok(!selPath.isEmpty() && bounds.top <= 121f && bounds.bottom >= 309f,
                "GlassSelect overlap silhouette unites trigger and swelling list");

        RectF belowList = new RectF(40f, 236f, 400f, 520f);
        for (float s : new float[]{0.05f, 0.35f, 0.72f, 0.96f}) {
            GlassSelect.buildConnectedPath(selPath, trig, 36f, belowList, 44f, s, true, scratch);
            selPath.computeBounds(bounds, true);
            ok(!selPath.isEmpty() && bounds.top <= 121f && bounds.bottom >= 519f,
                    "GlassSelect downward metaball neck valid at stretch=" + s);
        }

        RectF aboveList = new RectF(40f, 20f, 360f, 96f);
        for (float s : new float[]{0.15f, 0.60f, 0.95f}) {
            GlassSelect.buildConnectedPath(selPath, trig, 36f, aboveList, 44f, s, false, scratch);
            selPath.computeBounds(bounds, true);
            ok(!selPath.isEmpty() && bounds.top <= 21f && bounds.bottom >= 211f,
                    "GlassSelect upward metaball neck valid at stretch=" + s);
        }

        // 5b) GlassSelect C2 pre-snap travel curve is strictly monotonic with non-zero mid-flight velocity.
        float prevTravel = -1f;
        for (int step = 1; step <= 10; step++) {
            float p = GlassSelect.SNAP_P * step / 10f;
            float tr = GlassSelect.preSnapTravel(p);
            ok(tr > prevTravel + 0.01f, "GlassSelect preSnapTravel strictly increases with zero hitch at step=" + step);
            prevTravel = tr;
        }

        if (c instanceof MainActivity) {
            MainActivity ma = (MainActivity) c;
            GlassSelect gs = new GlassSelect(ma, "章节", true)
                    .setAllOption("", "全部")
                    .setOptions(Arrays.asList(
                            new GlassSelect.Option("1", "1 晶体学基础", "晶胞参数与对称操作", "12 题", "基础篇", false, false),
                            new GlassSelect.Option("2", "2 X射线衍射", "布拉格方程与衍射花样", "18 题", "进阶篇", false, false)));
            ok(gs.filterCount("") == 2, "GlassSelect empty query returns concrete options");
            ok(gs.filterCount("晶体") == 1, "GlassSelect label search narrows correctly");
            ok(gs.filterCount("布拉格") == 1, "GlassSelect subtitle search narrows correctly");
            ok(gs.filterCount("进阶") == 1, "GlassSelect group search narrows correctly");
            ok(gs.filterCount("不存在") == 0, "GlassSelect unmatched query returns 0");
            gs.setValues(Collections.singleton("2"));
            ok(gs.selectedValues().contains("2") && gs.selectedValues().size() == 1,
                    "GlassSelect multi-select stores selection cleanly");
        }

        // 6) Bold glyph strokes, rounded hex-nut gear, short-shaft arrows, wide veil glyphs, and dual-mode icon/text buttons.
        Ui btnUi = new Ui(c, Ui.LIGHT);
        btnUi.apply(Ui.LIGHT, true, false);
        for (String name : new String[]{"back", "arrowRight", "jumpCurrent", "gear"}) {
            View glyph = btnUi.icon(name, btnUi.ink, 24);
            int px = Math.max(24, btnUi.dp(24));
            glyph.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY));
            glyph.layout(0, 0, px, px);
            Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            try {
                glyph.draw(new Canvas(bmp));
                ok(maxAlphaInBox(bmp, 0, 0, px - 1, px - 1) > 120, "Glyph renders visibly: " + name);
            } finally {
                bmp.recycle();
            }
        }
        for (String wideName : new String[]{"veilHide", "veilShow"}) {
            View wg = btnUi.wideIcon(wideName, btnUi.blue, 56, 28);
            int pw = Math.max(48, btnUi.dp(56)), ph = Math.max(24, btnUi.dp(28));
            wg.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY));
            wg.layout(0, 0, pw, ph);
            Bitmap bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
            try {
                wg.draw(new Canvas(bmp));
                ok(maxAlphaInBox(bmp, 0, 0, pw / 2, ph - 1) > 60
                        && maxAlphaInBox(bmp, pw / 2, 0, pw - 1, ph - 1) > 120,
                        "Wide veil glyph renders both lines and eye cleanly: " + wideName);
            } finally {
                bmp.recycle();
            }
        }
        btnUi.iconButtons = true;
        View iconHint = Practice.hintPill(btnUi, false, () -> {});
        View iconNext = Practice.nextArrowButton(btnUi, false, "下一题", () -> {});
        View iconCover = Practice.coverButton(btnUi, "遮住答案", () -> {});
        View iconPhoto = Practice.photoPill(btnUi, null, "查看题图", () -> {});
        View iconNote = Practice.noteIconButton(btnUi, 0, false, "写助记", () -> {});
        GlassPress.Actions iconActs = new GlassPress.Actions(new FrameLayout(c), btnUi);
        LinearLayout iconReview = Practice.reviewFooterBar(btnUi, iconActs, true, () -> {}, () -> {});
        ok(iconHint instanceof FrameLayout && "提示".contentEquals(iconHint.getContentDescription()),
                "icon mode hintPill renders circle icon with desc");
        ok(iconNext instanceof FrameLayout && "下一题".contentEquals(iconNext.getContentDescription()),
                "icon mode nextArrowButton renders arrow capsule with desc");
        ok(iconCover instanceof FrameLayout && iconPhoto instanceof FrameLayout && iconNote instanceof FrameLayout,
                "icon mode card actions render circular icons");
        ok(iconReview.getChildCount() == 3 && iconReview.getChildAt(0) instanceof FrameLayout
                        && ((LinearLayout.LayoutParams) iconReview.getChildAt(0).getLayoutParams()).weight == 1f
                        && iconReview.getChildAt(2).getLayoutParams().width == btnUi.dp(50),
                "icon mode reviewFooterBar restores wide veil bar + 50dp right-edge circle");
        ok(Practice.coverParams(btnUi, 8).gravity == android.view.Gravity.END,
                "coverButton right-aligns in thumb zone");

        btnUi.iconButtons = false;
        View textHint = Practice.hintPill(btnUi, true, () -> {});
        View textNext = Practice.nextArrowButton(btnUi, false, "下一题", () -> {});
        View textCover = Practice.coverButton(btnUi, "全部遮住", () -> {});
        View textPhoto = Practice.photoPill(btnUi, null, "查看题图", () -> {});
        View textNote = Practice.noteIconButton(btnUi, btnUi.blue, true, "编辑助记", () -> {});
        GlassPress.Actions textActs = new GlassPress.Actions(new FrameLayout(c), btnUi);
        LinearLayout textReview = Practice.reviewFooterBar(btnUi, textActs, false, () -> {}, () -> {});
        ok(textHint instanceof LinearLayout && "收起提示".contentEquals(textHint.getContentDescription()),
                "text mode hintPill renders icon+text pill with desc");
        ok(textNext instanceof TextView && "下一题".contentEquals(((TextView) textNext).getText()),
                "text mode nextArrowButton renders labeled clearButton");
        ok(textCover instanceof LinearLayout && textPhoto instanceof LinearLayout && textNote instanceof LinearLayout,
                "text mode card actions render icon+text pills");
        ok(textReview.getChildCount() == 3 && textReview.getChildAt(0) instanceof TextView
                        && "查看答案".contentEquals(((TextView) textReview.getChildAt(0)).getText())
                        && textReview.getChildAt(2) instanceof TextView
                        && "回到当前".contentEquals(((TextView) textReview.getChildAt(2)).getText()),
                "text mode reviewFooterBar renders labeled capsules");

        // 7) Living StreakFlame (ClozeFlame mesh + dynamic size surge + rising embers) & display toggles.
        ok(btnUi.showStreak && btnUi.showHomeClock && btnUi.showExamCountdown && !btnUi.powerSaveMotion,
                "Display element toggles default true and powerSaveMotion defaults false");
        float minSurge = 1f, maxSurge = 0f;
        for (float t = 0f; t <= 4.0f; t += 0.1f) {
            float s = StreakFlame.flameSurge01(t);
            if (s < minSurge) minSurge = s;
            if (s > maxSurge) maxSurge = s;
        }
        ok(maxSurge - minSurge > 0.40f, "StreakFlame size surge varies organically across time");
        for (boolean dark : new boolean[]{false, true}) {
            Ui fu = new Ui(c, dark ? Ui.DARK : Ui.LIGHT);
            fu.apply(dark ? Ui.DARK : Ui.LIGHT, true, dark);
            StreakFlame sf = new StreakFlame(fu, 5);
            int fw = Math.max(52, fu.dp(26)), fh = Math.max(56, fu.dp(28));
            sf.measure(View.MeasureSpec.makeMeasureSpec(fw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(fh, View.MeasureSpec.EXACTLY));
            sf.layout(0, 0, fw, fh);
            Bitmap b0 = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888);
            Bitmap b1 = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888);
            try {
                sf.drawAt(new Canvas(b0), 0.1f);
                sf.drawAt(new Canvas(b1), 0.85f);
                ok(hasGoldPixel(b0), "StreakFlame renders vivid fiery pixels (dark=" + dark + ")");
                int diff = 0;
                for (int y = 0; y < fh; y += 2) {
                    for (int x = 0; x < fw; x += 2) {
                        if (Math.abs(Color.alpha(b0.getPixel(x, y)) - Color.alpha(b1.getPixel(x, y))) > 8) diff++;
                    }
                }
                ok(diff > 10, "StreakFlame animates organically across frames (dark=" + dark + ", diff=" + diff + ")");
            } finally {
                b0.recycle();
                b1.recycle();
            }

            // 8) LocalEmitter dynamic optical coupling into neighboring Liquid Glass button bevel.
            GlassCaustic neighborCaustic = new GlassCaustic();
            Bitmap lowBmp = Bitmap.createBitmap(260, 100, Bitmap.Config.ARGB_8888);
            Bitmap highBmp = Bitmap.createBitmap(260, 100, Bitmap.Config.ARGB_8888);
            try {
                int fireCol = dark ? 0xffff8e28 : 0xffff7a18;
                // Emitter sits just to the left of the neighboring glass button (x = -24px from button left).
                neighborCaustic.draw(new Canvas(lowBmp), 0f, 0f, 260f, 100f, 50f,
                        100f, 100f, 76f, 150f,
                        false, 0f, 900f, 104f * fu.density, 0.52f, fireCol,
                        dark, fu.density, 255, 1.24f, 0f, 0f, 0f, true);
                neighborCaustic.draw(new Canvas(highBmp), 0f, 0f, 260f, 100f, 50f,
                        100f, 100f, 76f, 142f,
                        false, 0f, 900f, 146f * fu.density, 1.0f, fireCol,
                        dark, fu.density, 255, 1.24f, 0f, 0f, 0f, true);
                int lowLeft = maxAlphaInBox(lowBmp, 0, 10, 48, 90);
                int highLeft = maxAlphaInBox(highBmp, 0, 10, 48, 90);
                ok(lowLeft > 25 && highLeft > lowLeft + 15,
                        "Dynamic flame emitter illuminates neighboring glass bevel proportionally to flame size (dark="
                                + dark + ", low=" + lowLeft + ", high=" + highLeft + ")");
                ok(hasGoldPixel(highBmp), "Neighboring glass bevel reflects warm fire hue (dark=" + dark + ")");
            } finally {
                lowBmp.recycle();
                highBmp.recycle();
            }

            // 8b) Physical near-strong / far-weak attenuation across both point lights and expanding waves.
            Bitmap falloffBmp = Bitmap.createBitmap(420, 140, Bitmap.Config.ARGB_8888);
            try {
                int fireCol = dark ? 0xffff8e28 : 0xffff7a18;
                float range = 82f * fu.density;
                ok(GlassCaustic.pointFalloff(15f * fu.density, range) > GlassCaustic.pointFalloff(140f * fu.density, range) * 8f,
                        "Point-light falloff exhibits steep near-strong far-weak contrast");
                ok(GlassCaustic.waveAtten(20f * fu.density, fu.density) > GlassCaustic.waveAtten(450f * fu.density, fu.density) * 2.5f,
                        "Wave attenuation cleanly weakens from near source to far edge");
                // Source sits right beside the top-right corner of a wide card.
                neighborCaustic.draw(new Canvas(falloffBmp), 0f, 0f, 420f, 140f, 24f,
                        0f, 0f, 432f, 16f,
                        false, 0f, 900f, range, 0.95f, fireCol,
                        dark, fu.density, 255, 1.24f, 0f, 0f, 0f, false);
                int nearCorner = maxAlphaInBox(falloffBmp, 370, 0, 419, 46);
                int farCorner = maxAlphaInBox(falloffBmp, 0, 88, 56, 139);
                ok(nearCorner > 90 && nearCorner > farCorner * 3 + 25,
                        "Wide glass slab glows strongly near emitter and stays clean at far corner (dark="
                                + dark + ", near=" + nearCorner + ", far=" + farCorner + ")");
            } finally {
                falloffBmp.recycle();
            }
        }
        // 8c) Cross-page and cross-tab LocalEmitter isolation (outgoing Home flame never bleeds onto Practice).
        if (c instanceof MainActivity) {
            MainActivity ma = (MainActivity) c;
            RevealHost rh = new RevealHost(ma, false);
            FrameLayout homePage = new FrameLayout(c);
            FrameLayout practicePage = new FrameLayout(c);
            View flameSrc = new View(c);
            View homeCard = new View(c);
            View practiceCard = new View(c);
            homePage.addView(flameSrc);
            homePage.addView(homeCard);
            practicePage.addView(practiceCard);
            rh.addView(practicePage);
            rh.addView(homePage);
            ok(GlassLight.sameLightPlane(flameSrc, homeCard), "Emitter illuminates glass on same RevealHost page");
            ok(!GlassLight.sameLightPlane(flameSrc, practiceCard), "Outgoing Home flame never bleeds onto entering Practice page");

            Motion.Content tabHost = new Motion.Content(ma);
            FrameLayout tabHome = new FrameLayout(c);
            FrameLayout tabMe = new FrameLayout(c);
            View tabFlame = new View(c);
            View tabHomeCard = new View(c);
            View tabMeCard = new View(c);
            tabHome.addView(tabFlame);
            tabHome.addView(tabHomeCard);
            tabMe.addView(tabMeCard);
            tabHost.addView(tabHome);
            tabHost.addView(tabMe);
            ok(GlassLight.sameLightPlane(tabFlame, tabHomeCard), "Emitter illuminates glass on same tab");
            ok(!GlassLight.sameLightPlane(tabFlame, tabMeCard), "Home flame never bleeds onto adjacent Me tab");
        }
        Ui flatFlameUi = new Ui(c, Ui.LIGHT);
        flatFlameUi.apply(Ui.LIGHT, false, false);
        StreakFlame flatSf = new StreakFlame(flatFlameUi, 3);
        int fw = Math.max(52, flatFlameUi.dp(26)), fh = Math.max(56, flatFlameUi.dp(28));
        flatSf.measure(View.MeasureSpec.makeMeasureSpec(fw, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(fh, View.MeasureSpec.EXACTLY));
        flatSf.layout(0, 0, fw, fh);
        Bitmap fb = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888);
        try {
            flatSf.drawAt(new Canvas(fb), 0.2f);
            ok(maxAlphaInBox(fb, 0, 0, fw - 1, fh - 1) > 120, "StreakFlame non-glass fallback renders cleanly");
        } finally {
            fb.recycle();
        }

        // 9) Restored original in-place ocean wave with smoothed flight curve & exact perimeter reunion.
        float prevFlight = -1f;
        for (int step = 0; step <= 20; step++) {
            float p = SwipeEdge.flightProgress(step / 20f);
            ok(p > prevFlight, "SwipeEdge flightProgress strictly monotonic at step=" + step);
            prevFlight = p;
        }
        ok(SwipeEdge.flightProgress(0.05f) > 0.015f, "SwipeEdge flight launches smoothly without initial stall");
        float pw = 1080f, ph = 2400f, pcy = 1080f;
        float[] pt = new float[4];
        for (boolean upper : new boolean[]{true, false}) {
            SwipeEdge.evalPerimeter(pw, ph, pcy, upper, pw + ph, pt, 0);
            ok(Math.abs(pt[0] - pw) < 1f && Math.abs(pt[1] - (ph - pcy)) < 1f,
                    "Perimeter arms reunite exactly opposite (upper=" + upper + ")");
        }
    }

    private static int maxAlphaInBox(Bitmap bmp, int x0, int y0, int x1, int y1) {
        int best = 0;
        for (int y = y0; y <= y1; y += 2) {
            for (int x = x0; x <= x1; x += 2) {
                int a = Color.alpha(bmp.getPixel(x, y));
                if (a > best) best = a;
            }
        }
        return best;
    }
}
