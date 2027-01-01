package cn.zhifan.nativeapp;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Decorate the app window with two equal-speed electric-blue light points splitting
 * outward in opposite directions from the initial finger glowing point along the edges,
 * joined by an undulating ocean-like moire & dispersion ribbon until reuniting opposite.
 * The overlay never intercepts a touch or affects the layout. */
final class SwipeEdge extends Drawable {
    private static final int RIBBON_ROWS = 28;
    // Smooth balanced flight across the full sweep without start stall or abrupt tail stop.
    private static final PathInterpolator FLIGHT = new PathInterpolator(.26f, .05f, .32f, 1f);
    private final Ui ui;
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint moirePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix lens = new Matrix();
    private final Matrix gratingMatA = new Matrix();
    private final Matrix gratingMatB = new Matrix();
    private final Path ribbonPath = new Path();
    private final float[] ribbonMesh = new float[2 * (RIBBON_ROWS + 1) * 2];
    private final float[] ptA = new float[4];
    private final float[] ptB = new float[4];
    private final float[] wakeA = new float[4];
    private final float[] wakeB = new float[4];
    private final int[] here = new int[2], origin = new int[2];

    private RadialGradient haze, flare;
    private Bitmap tileA, tileB, waveMaskBmp, waveSheenBmp;
    private BitmapShader gratingA, gratingB;
    private boolean dark;
    private View window;
    private int side;
    private float center, pull, fade;
    private boolean committed;

    SwipeEdge(Ui ui) {
        this.ui = ui;
        maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    private void recycleBitmaps() {
        if (tileA != null && !tileA.isRecycled()) tileA.recycle();
        if (tileB != null && !tileB.isRecycled()) tileB.recycle();
        if (waveMaskBmp != null && !waveMaskBmp.isRecycled()) waveMaskBmp.recycle();
        if (waveSheenBmp != null && !waveSheenBmp.isRecycled()) waveSheenBmp.recycle();
        tileA = tileB = waveMaskBmp = waveSheenBmp = null;
        gratingA = gratingB = null;
    }

    private Bitmap makeGrating(int size, int rgb, int maxAlpha) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        int[] row = new int[size];
        for (int y = 0; y < size; y++) {
            double v = .5 * (1.0 + Math.cos(2.0 * Math.PI * y / size));
            int a = Math.max(0, Math.min(255, (int) Math.round(maxAlpha * v * v)));
            int px = (a << 24) | (rgb & 0xffffff);
            for (int x = 0; x < size; x++) row[x] = px;
            bmp.setPixels(row, 0, size, 0, y, size, 1);
        }
        return bmp;
    }

    private Bitmap makeWaveStrip(int width, int rgb, boolean pureMask) {
        Bitmap bmp = Bitmap.createBitmap(width, 1, Bitmap.Config.ARGB_8888);
        int[] px = new int[width];
        for (int i = 0; i < width; i++) {
            double s = Math.sin(Math.PI * i / (width - 1));
            int a = (i == 0 || i == width - 1) ? 0
                    : Math.max(0, Math.min(255, (int) Math.round(255 * s * s * (pureMask ? 1.0 : s))));
            px[i] = (a << 24) | (rgb & 0xffffff);
        }
        bmp.setPixels(px, 0, width, 0, 0, width, 1);
        return bmp;
    }

    private Bitmap makePrismStrip(int width) {
        Bitmap bmp = Bitmap.createBitmap(width, 1, Bitmap.Config.ARGB_8888);
        int[] px = new int[width];
        int[] stops = {0x2058ff, 0x28a4ff, 0xb8f8ff, 0x9c72ff, 0xff68b8};
        float[] pos = {0f, .25f, .5f, .75f, 1f};
        for (int i = 0; i < width; i++) {
            float t = i / (float) (width - 1);
            int rgb = stops[stops.length - 1];
            for (int s = 0; s < pos.length - 1; s++) {
                if (t >= pos[s] && t <= pos[s + 1]) {
                    float f = (t - pos[s]) / (pos[s + 1] - pos[s]);
                    int c0 = stops[s], c1 = stops[s + 1];
                    int r = Math.round(((c0 >> 16) & 255) * (1 - f) + ((c1 >> 16) & 255) * f);
                    int g = Math.round(((c0 >> 8) & 255) * (1 - f) + ((c1 >> 8) & 255) * f);
                    int b = Math.round((c0 & 255) * (1 - f) + (c1 & 255) * f);
                    rgb = (r << 16) | (g << 8) | b;
                    break;
                }
            }
            double s = Math.sin(Math.PI * t);
            int a = (i == 0 || i == width - 1) ? 0
                    : Math.max(0, Math.min(255, (int) Math.round(255 * s * s * s)));
            px[i] = (a << 24) | rgb;
        }
        bmp.setPixels(px, 0, width, 0, 0, width, 1);
        return bmp;
    }

    private void palette() {
        recycleBitmaps();
        dark = ui.dark;
        float dp = ui.density;
        int blue = dark ? 0xff195eff : 0xff0547d0;
        int sky = dark ? 0xff34bcff : 0xff007bff;
        int ice = dark ? 0xffedffff : 0xff9ceaff;
        haze = new RadialGradient(0, 0, 1, new int[]{
                sky, Ui.alpha(blue, 190), Ui.alpha(sky, 85), Ui.alpha(blue, 24), Ui.alpha(blue, 0)},
                new float[]{0, .12f, .36f, .68f, 1}, Shader.TileMode.CLAMP);
        flare = new RadialGradient(0, 0, 1, new int[]{
                ice, Ui.alpha(ice, 240), Ui.alpha(sky, 195), Ui.alpha(blue, 68), Ui.alpha(blue, 0)},
                new float[]{0, .15f, .33f, .65f, 1}, Shader.TileMode.CLAMP);

        int tileSize = Math.max(7, Math.round(dp * 2.2f));
        tileA = makeGrating(tileSize, 0x42d8ff, dark ? 180 : 170);
        tileB = makeGrating(tileSize, 0x8c68ff, dark ? 155 : 145);
        gratingA = new BitmapShader(tileA, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        gratingB = new BitmapShader(tileB, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);

        waveMaskBmp = makeWaveStrip(32, 0xffffff, true);
        waveSheenBmp = makePrismStrip(32);
    }

    void show(View source, int direction, float y, float amount, float progress, boolean accepted) {
        if (direction == 0 || amount <= 0 || progress >= 1) { clear(); return; }
        if (window == null) {
            if (haze == null || dark != ui.dark) palette();
            window = source.getRootView().findViewById(android.R.id.content);
            if (window == null) return;
            source.getLocationInWindow(here);
            window.getLocationInWindow(origin);
            setBounds(0, 0, window.getWidth(), window.getHeight());
            window.getOverlay().add(this);
        }
        side = direction;
        center = y + here[1] - origin[1];
        pull = amount;
        fade = progress;
        committed = accepted;
        invalidateSelf();
    }

    void clear() {
        if (window != null) window.getOverlay().remove(this);
        window = null;
        committed = false;
    }

    float progress() { return fade; }

    float bend() {
        if (!committed) return 0;
        return (.78f + .22f * pull) * WindowWave.ramp(fade, .01f, .14f)
                * (1 - WindowWave.ramp(fade, .68f, .96f));
    }

    static float flightProgress(float t) {
        return FLIGHT.getInterpolation(Liquid.clamp(t));
    }

    /** Both arms start at (0, cy) and travel identical arc length H = w + h
     * along the real screen perimeter to reunite at the opposite point (w, h - cy).
     * out[off..off+3] = {px, py, tx, ty} with unit movement tangent (tx, ty). */
    static void evalPerimeter(float w, float h, float cy, boolean upper,
                              float dist, float[] out, int off) {
        float total = w + h;
        float d = dist < 0f ? 0f : (dist > total ? total : dist);
        if (upper) {
            if (d <= cy) {
                out[off] = 0f;
                out[off + 1] = cy - d;
                out[off + 2] = 0f;
                out[off + 3] = -1f;
            } else if (d <= cy + w) {
                out[off] = d - cy;
                out[off + 1] = 0f;
                out[off + 2] = 1f;
                out[off + 3] = 0f;
            } else {
                out[off] = w;
                out[off + 1] = d - cy - w;
                out[off + 2] = 0f;
                out[off + 3] = 1f;
            }
        } else {
            float downLen = h - cy;
            if (d <= downLen) {
                out[off] = 0f;
                out[off + 1] = cy + d;
                out[off + 2] = 0f;
                out[off + 3] = 1f;
            } else if (d <= downLen + w) {
                out[off] = d - downLen;
                out[off + 1] = h;
                out[off + 2] = 1f;
                out[off + 3] = 0f;
            } else {
                out[off] = w;
                out[off + 1] = h - (d - downLen - w);
                out[off + 2] = 0f;
                out[off + 3] = -1f;
            }
        }
    }

    /** Shared undulating ocean-wave displacement normal to chord AB. */
    static float oceanOffset(float u, float chordLen, float fade, float dp) {
        float uc = u < 0f ? 0f : (u > 1f ? 1f : u);
        float ampScale = Math.min(1f, chordLen / (220f * dp));
        float env = (float) Math.sin(Math.PI * uc);
        float bow = 22f * dp * env;
        float swell1 = 26f * dp * (float) Math.sin(1.85 * Math.PI * uc - 3.4 * fade);
        float swell2 = 7f * dp * (float) Math.sin(3.1 * Math.PI * uc - 2.2 * fade + .8);
        return ampScale * env * (bow + swell1 + swell2);
    }

    /** Writes 8 floats in QuestionPager view coordinates:
     * [Ax, Ay, Bx, By, nSign, fade, edgeBias, power].
     * Hands cleanly back to native single-pass live rendering at fade >= 0.86 after
     * reveal reaches 1.0 everywhere and wavePower has smoothly decayed to 0. */
    boolean sampleChordWave(float vw, float vh, float[] out) {
        if (!committed || fade < 0f || fade >= .86f) return false;
        float w = getBounds().width(), h = getBounds().height();
        if (w < 2f || h < 2f) return false;
        float dp = ui.density;
        float cy = Math.max(0f, Math.min(h, center));
        float t = Liquid.clamp(fade / .92f);
        float dist = (w + h) * FLIGHT.getInterpolation(t);
        evalPerimeter(w, h, cy, true, dist, ptA, 0);
        evalPerimeter(w, h, cy, false, dist, ptB, 0);
        float ax = ptA[0], ay = ptA[1];
        float bx = ptB[0], by = ptB[1];
        float nSign = 1f;
        if (side > 0) {
            ax = w - ax;
            bx = w - bx;
            nSign = -1f;
        }
        float ox = here[0] - origin[0];
        float oy = here[1] - origin[1];
        float edgeBias = (-36f * dp) * (1f - WindowWave.ramp(fade, 0f, .12f))
                + (54f * dp) * WindowWave.ramp(fade, .68f, .84f);
        float decay = 1f - WindowWave.ramp(fade, .54f, .86f);
        float power = (.78f + .22f * pull) * WindowWave.ramp(fade, .01f, .10f) * decay * decay;
        out[0] = ax - ox;
        out[1] = ay - oy;
        out[2] = bx - ox;
        out[3] = by - oy;
        out[4] = nSign;
        out[5] = fade;
        out[6] = edgeBias;
        out[7] = power;
        return true;
    }

    private void pool(Canvas c, RadialGradient field, float x, float y,
                      float rx, float ry, float angleDeg, float amount) {
        if (amount < .004f || rx <= 0 || ry <= 0) return;
        lens.setScale(rx, ry);
        field.setLocalMatrix(lens);
        light.setShader(field);
        light.setAlpha(Math.round(255 * Liquid.clamp(amount)));
        c.save();
        c.translate(x, y);
        if (angleDeg != 0f) c.rotate(angleDeg);
        c.drawRect(-rx, -ry, rx, ry, light);
        c.restore();
    }

    private void focus(Canvas c, float x, float y, float extent, float charge, float tail) {
        float dp = ui.density;
        pool(c, haze, x, y, dp * (43 + 60 * charge), extent, 0f, .55f * charge);
        pool(c, haze, x, y, dp * (13 + 15 * charge), extent * .68f, 0f, .76f * charge);
        pool(c, flare, x, y, dp * (4 + 6 * charge), extent * .43f, 0f, charge);
        pool(c, flare, x, y, dp * 2.3f, extent * .78f, 0f, charge * (.42f + tail * .53f));
    }

    private void drawEdgePoint(Canvas c, float[] pt, float[] wake, boolean upper,
                               float speed, float pow, float dp) {
        float px = pt[0], py = pt[1], tx = pt[2], ty = pt[3];
        float angle = (float) Math.toDegrees(Math.atan2(ty, tx));
        float inSign = upper ? -1f : 1f;
        float inX = inSign * ty, inY = -inSign * tx;
        float wakeAngle = (float) Math.toDegrees(Math.atan2(wake[3], wake[2]));
        float wakeInX = inSign * wake[3], wakeInY = -inSign * wake[2];
        pool(c, haze, wake[0] + wakeInX * dp * 4f, wake[1] + wakeInY * dp * 4f,
                dp * (105f + 55f * speed), dp * 34f, wakeAngle, pow * (dark ? .52f : .44f));
        pool(c, haze, px + inX * dp * 6f, py + inY * dp * 6f,
                dp * (86f + 56f * speed), dp * 32f, angle, pow * (dark ? .82f : .70f));
        pool(c, flare, px, py,
                dp * (74f + 54f * speed), dp * (5.0f + 2.4f * pow), angle, pow * (dark ? .96f : .88f));
    }

    private void drawChordRibbon(Canvas c, float w, float h, float ax, float ay,
                                 float bx, float by, float edgeBias, float power) {
        if (gratingA == null || gratingB == null || waveMaskBmp == null || waveSheenBmp == null || power < .02f) return;
        float dx = bx - ax, dy = by - ay;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 2f) return;
        float tx = dx / len, ty = dy / len;
        // Local coords always have touched edge at x=0, so forward normal is (+ty, -tx).
        float nx = ty, ny = -tx;
        float dp = ui.density;
        float halfW = 52f * dp;
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        int k = 0;
        for (int j = 0; j <= RIBBON_ROWS; j++) {
            float u = j / (float) RIBBON_ROWS;
            float off = oceanOffset(u, len, fade, dp) + edgeBias;
            float cx = ax + dx * u + nx * off;
            float cy = ay + dy * u + ny * off;
            float xl = cx - nx * halfW, yl = cy - ny * halfW;
            float xr = cx + nx * halfW, yr = cy + ny * halfW;
            if (xl < minX) minX = xl;
            if (xr < minX) minX = xr;
            if (xl > maxX) maxX = xl;
            if (xr > maxX) maxX = xr;
            if (yl < minY) minY = yl;
            if (yr < minY) minY = yr;
            if (yl > maxY) maxY = yl;
            if (yr > maxY) maxY = yr;
            ribbonMesh[k++] = xl;
            ribbonMesh[k++] = yl;
            ribbonMesh[k++] = xr;
            ribbonMesh[k++] = yr;
        }

        // Build closed ribbon clip path matching the exact undulating chord mesh bounds
        ribbonPath.rewind();
        ribbonPath.moveTo(ribbonMesh[0], ribbonMesh[1]);
        for (int j = 1; j <= RIBBON_ROWS; j++) {
            ribbonPath.lineTo(ribbonMesh[j * 4], ribbonMesh[j * 4 + 1]);
        }
        for (int j = RIBBON_ROWS; j >= 0; j--) {
            ribbonPath.lineTo(ribbonMesh[j * 4 + 2], ribbonMesh[j * 4 + 3]);
        }
        ribbonPath.close();

        float clampL = Math.max(0f, minX);
        float clampR = Math.min(w, maxX);
        float clampT = Math.max(0f, minY);
        float clampB = Math.min(h, maxY);
        if (clampR <= clampL || clampB <= clampT) return;

        // 1. Subtle undulating optical moire interference ribbon connecting splitting points A & B
        int moireAlpha = Math.round((dark ? 26 : 18) * Liquid.clamp(power));
        if (moireAlpha > 1) {
            int saved = c.saveLayerAlpha(clampL, clampT, clampR, clampB, moireAlpha);
            c.clipPath(ribbonPath);

            float phaseA = 4.2f + 1.6f * (float) Math.sin(fade * 5.0f);
            float phaseB = -4.2f - 1.4f * (float) Math.cos(fade * 5.0f);
            float shift = fade * 20f * dp;

            gratingMatA.setTranslate(shift * .25f, shift);
            gratingMatA.postRotate(phaseA);
            gratingA.setLocalMatrix(gratingMatA);
            moirePaint.setShader(gratingA);
            moirePaint.setAlpha(255);
            c.drawRect(clampL, clampT, clampR, clampB, moirePaint);

            gratingMatB.setTranslate(-shift * .2f, -shift * .8f);
            gratingMatB.postRotate(phaseB);
            gratingB.setLocalMatrix(gratingMatB);
            moirePaint.setShader(gratingB);
            moirePaint.setAlpha(230);
            c.drawRect(clampL, clampT, clampR, clampB, moirePaint);

            maskPaint.setAlpha(255);
            c.drawBitmapMesh(waveMaskBmp, 1, RIBBON_ROWS, ribbonMesh, 0, null, 0, maskPaint);
            c.restoreToCount(saved);
        }

        // 2. Subtle prismatic spectral crest sheen along the undulating chord wave
        sheenPaint.setAlpha(Math.round((dark ? 30 : 22) * Liquid.clamp(power)));
        if (sheenPaint.getAlpha() > 0) {
            c.drawBitmapMesh(waveSheenBmp, 1, RIBBON_ROWS, ribbonMesh, 0, null, 0, sheenPaint);
        }
    }

    @Override public void draw(Canvas c) {
        float w = getBounds().width(), h = getBounds().height(), dp = ui.density;
        if (w < 2 || h < 2) return;
        float cy = Math.max(0f, Math.min(h, center));
        c.save();
        // In local coordinates the touched edge is always x=0, wave travels toward x=w.
        if (side > 0) { c.translate(w, 0); c.scale(-1, 1); }

        if (!committed) {
            float u = 1f - Liquid.clamp(fade);
            float charge = pull * u * u * u;
            float span = dp * (62 + 124 * charge);
            focus(c, 0, cy, span, charge, 0f);
            c.restore();
            return;
        }

        // Release initial touch charge as the two equal-speed points split outward
        float release = (pull + (1 - pull) * WindowWave.ramp(fade, 0f, .08f))
                * (1 - WindowWave.ramp(fade, .08f, .34f));
        if (release > .01f) {
            focus(c, 0, cy, dp * (64 + 120 * release), release * .88f, WindowWave.ramp(fade, 0f, .10f));
        }

        float t = Liquid.clamp(fade / .92f);
        float b = FLIGHT.getInterpolation(t);
        float b0 = FLIGHT.getInterpolation(Math.max(0f, t - .01f));
        float b1 = FLIGHT.getInterpolation(Math.min(1f, t + .01f));
        float speed = Math.max(.40f, Math.min(1.65f, (b1 - b0) / .02f));
        float total = w + h;
        float dist = total * b;
        float wakeDist = Math.max(0f, dist - 95f * dp);
        evalPerimeter(w, h, cy, true, dist, ptA, 0);
        evalPerimeter(w, h, cy, false, dist, ptB, 0);
        evalPerimeter(w, h, cy, true, wakeDist, wakeA, 0);
        evalPerimeter(w, h, cy, false, wakeDist, wakeB, 0);

        float edgeBias = (-36f * dp) * (1f - WindowWave.ramp(fade, 0f, .12f))
                + (54f * dp) * WindowWave.ramp(fade, .68f, .84f);
        float waveDecay = 1f - WindowWave.ramp(fade, .54f, .86f);
        float wavePower = (.78f + .22f * pull) * WindowWave.ramp(fade, .01f, .10f) * waveDecay * waveDecay;

        // 1. Undulating ocean-wave moire ribbon & prismatic crest linking the splitting points
        if (wavePower > .01f) {
            drawChordRibbon(c, w, h, ptA[0], ptA[1], ptB[0], ptB[1], edgeBias, wavePower);
        }

        // 2. Two equal-speed electric-blue edge lights with a long velvety quadratic exhale
        float lightDecay = 1f - WindowWave.ramp(fade, .64f, .99f);
        float lightEnv = WindowWave.ramp(fade, 0f, .05f) * lightDecay * lightDecay;
        float lightPow = (.78f + .22f * pull) * lightEnv;
        if (lightPow > .006f) {
            drawEdgePoint(c, ptA, wakeA, true, speed, lightPow, dp);
            drawEdgePoint(c, ptB, wakeB, false, speed, lightPow, dp);
        }

        // 3. Gentle, kink-free reunion exhale at (w, h - cy) instead of a sharp flash-bulb cutoff
        float cIn = WindowWave.ramp(fade, .62f, .78f);
        float cOut = 1f - WindowWave.ramp(fade, .76f, 1.00f);
        float converge = cIn * cOut * cOut;
        if (converge > .008f) {
            focus(c, w, h - cy, h * (.28f + .14f * converge), converge * .46f, converge * .65f);
        }

        c.restore();
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter ignored) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
