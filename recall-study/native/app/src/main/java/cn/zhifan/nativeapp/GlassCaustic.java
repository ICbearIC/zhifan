package cn.zhifan.nativeapp;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/** Silky Crystal-Clear Thick Acrylic / Ice Internal Lightguide optical engine.
 *
 * Models light entering a beveled acrylic/ice slab smoothly with zero jitter or harsh hotspots:
 *   1) Static analytical ray endpoints (E -> X) derived purely from source-to-slab geometry so
 *      the internal translucent light shaft glides monotonically through the glass with zero
 *      centroid jumping, spinning, or floating off edges;
 *   2) Smooth C-infinity wave + echo superposition (no sharp max() kinks, no high-frequency
 *      angular twitching);
 *   3) Soft, refined pearl-tinted cut-facet bevel mesh (never blinding chalk-white hotspots
 *      and never closed opaque colored borders; parallel side walls stay clean).
 *
 * Zero per-frame allocations. */
final class GlassCaustic {
    private static final int FLAT = 20, ARC = 10, SIDE = 16;
    private static final int N = 2 * (FLAT + ARC + SIDE + ARC); // 112
    private static final int STRIDE = N + 1;                    // 113
    private static final int ROWS = 8;
    private static final Bitmap WHITE = makeWhite();
    private static final PorterDuffXfermode SCREEN_MODE = new PorterDuffXfermode(PorterDuff.Mode.SCREEN);

    private static Bitmap makeWhite() {
        Bitmap b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        return b;
    }

    private final Paint meshPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint shaftPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix mat = new Matrix();
    private final Path slabPath = new Path();
    private final RectF slabRect = new RectF();

    private RadialGradient shaftGrad;
    private int cachedColor;
    private boolean cachedDark;

    private final float[] edgeX = new float[STRIDE];
    private final float[] edgeY = new float[STRIDE];
    private final float[] edgeNx = new float[STRIDE];
    private final float[] edgeNy = new float[STRIDE];
    private final float[] edgeCurv = new float[STRIDE];
    private final float[] vertices = new float[2 * ROWS * STRIDE];
    private final int[] colors = new int[ROWS * STRIDE];
    private int count;

    private static int mix(int a, int b, float p) {
        return Color.rgb(
                Math.round(Color.red(a) * (1f - p) + Color.red(b) * p),
                Math.round(Color.green(a) * (1f - p) + Color.green(b) * p),
                Math.round(Color.blue(a) * (1f - p) + Color.blue(b) * p));
    }

    private void ensureVolumeShader(int baseColor, boolean dark) {
        if (shaftGrad != null && cachedColor == baseColor && cachedDark == dark) return;
        cachedColor = baseColor;
        cachedDark = dark;

        if (dark) {
            int softCore = mix(Color.WHITE, baseColor, 0.34f);
            int midTint = mix(Color.WHITE, baseColor, 0.58f);
            int farTint = mix(Color.WHITE, baseColor, 0.78f);
            // Smooth luminous internal shaft inside dark crystal glass (SCREEN additive, zero white glare).
            shaftGrad = new RadialGradient(0f, 0f, 1f,
                    new int[]{Ui.alpha(softCore, 76), Ui.alpha(midTint, 48),
                              Ui.alpha(farTint, 18), 0x00ffffff},
                    new float[]{0f, 0.38f, 0.74f, 1f}, Shader.TileMode.CLAMP);
            shaftPaint.setXfermode(SCREEN_MODE);
        } else {
            // Ultra-sheer crystal-clear daylight internal light shaft (zero milky blob, zero harsh white spot).
            int sheerCore = mix(Color.WHITE, baseColor, 0.32f);
            int prismTint = mix(Color.WHITE, baseColor, 0.50f);
            int sheerTail = mix(Color.WHITE, baseColor, 0.62f);
            shaftGrad = new RadialGradient(0f, 0f, 1f,
                    new int[]{Ui.alpha(sheerCore, 66), Ui.alpha(prismTint, 44),
                              Ui.alpha(sheerTail, 16), 0x00ffffff},
                    new float[]{0f, 0.36f, 0.72f, 1f}, Shader.TileMode.CLAMP);
            shaftPaint.setXfermode(null);
        }
        shaftPaint.setShader(shaftGrad);
        shaftPaint.setDither(true);
    }

    private void pt(float x, float y, float nx, float ny) {
        int i = count++;
        edgeX[i] = x;
        edgeY[i] = y;
        edgeNx[i] = nx;
        edgeNy[i] = ny;
        edgeCurv[i] = Math.abs(nx * ny) * 2f;
    }

    private void line(float x0, float y0, float x1, float y1, float nx, float ny, int segs) {
        for (int i = 1; i <= segs; i++) {
            float t = i / (float) segs;
            pt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, nx, ny);
        }
    }

    private void arc(float cx, float cy, float r, int quadrant, int segs) {
        for (int i = 1; i <= segs; i++) {
            double theta = (quadrant + i / (double) segs) * Math.PI * 0.5;
            float nx = (float) Math.cos(theta);
            float ny = (float) Math.sin(theta);
            pt(cx + r * nx, cy + r * ny, nx, ny);
        }
    }

    private void buildPerimeter(float w, float h, float r) {
        count = 0;
        pt(r, 0f, 0f, -1f);
        line(r, 0f, w - r, 0f, 0f, -1f, FLAT);
        arc(w - r, r, r, -1, ARC);
        line(w, r, w, h - r, 1f, 0f, SIDE);
        arc(w - r, h - r, r, 0, ARC);
        line(w - r, h, r, h, 0f, 1f, FLAT);
        arc(r, h - r, r, 1, ARC);
        line(0f, h - r, 0f, r, -1f, 0f, SIDE);
        for (int i = 1; i < ARC; i++) {
            double theta = (2 + i / (double) ARC) * Math.PI * 0.5;
            float nx = (float) Math.cos(theta);
            float ny = (float) Math.sin(theta);
            pt(r + r * nx, r + r * ny, nx, ny);
        }
        edgeX[N] = edgeX[0];
        edgeY[N] = edgeY[0];
        edgeNx[N] = edgeNx[0];
        edgeNy[N] = edgeNy[0];
        edgeCurv[N] = edgeCurv[0];
    }

    private void setRow(int i, int layer, float depth, float limit, int color, float opacity) {
        if (depth > 0f) {
            float threshold = limit * 0.52f;
            if (depth > threshold) {
                float excess = depth - threshold;
                float headroom = Math.max(0.5f, limit - threshold);
                depth = threshold + headroom * (excess / (excess + headroom));
            }
        }
        int k = i + layer * STRIDE;
        vertices[2 * k] = edgeX[i] - edgeNx[i] * depth;
        vertices[2 * k + 1] = edgeY[i] - edgeNy[i] * depth;
        colors[k] = Ui.alpha(color, Math.round(255f * Liquid.clamp(opacity)));
    }

    /** Smooth surge-deceleration wavefront radius with gentle organic per-trigger variation. */
    static float waveRadius(float wavePhase, float maxR, float dp) {
        return waveRadius(wavePhase, maxR, dp, 0f);
    }

    static float waveRadius(float wavePhase, float maxR, float dp, float waveSeed) {
        float p = Liquid.clamp(wavePhase);
        float surge = 1f - (float) Math.pow(1f - p, 2.25);
        float undulate = 0.022f * (float) Math.sin(p * Math.PI * 1.6 + waveSeed)
                * (float) Math.sin(p * Math.PI);
        float travel = Liquid.clamp(0.35f * p + 0.65f * surge + undulate);
        return Math.max(0f, -18f * dp + (maxR + 110f * dp) * travel);
    }

    void draw(Canvas c, float left, float top, float w, float h, float cornerRadius,
              float hostScreenX, float hostScreenY, float srcX, float srcY,
              boolean waveMode, float wavePhase, float maxR, float sigma,
              float baseEnergy, int baseColor, boolean dark, float dp, int alpha) {
        draw(c, left, top, w, h, cornerRadius, hostScreenX, hostScreenY, srcX, srcY,
                waveMode, wavePhase, maxR, sigma, baseEnergy, baseColor, dark, dp, alpha,
                1f, 0f, 0f, 0f, false);
    }

    void draw(Canvas c, float left, float top, float w, float h, float cornerRadius,
              float hostScreenX, float hostScreenY, float srcX, float srcY,
              boolean waveMode, float wavePhase, float maxR, float sigma,
              float baseEnergy, int baseColor, boolean dark, float dp, int alpha,
              float gain, float waveSeed, float skewDeg, float echoBoost) {
        draw(c, left, top, w, h, cornerRadius, hostScreenX, hostScreenY, srcX, srcY,
                waveMode, wavePhase, maxR, sigma, baseEnergy, baseColor, dark, dp, alpha,
                gain, waveSeed, skewDeg, echoBoost, false);
    }

    void draw(Canvas c, float left, float top, float w, float h, float cornerRadius,
              float hostScreenX, float hostScreenY, float srcX, float srcY,
              boolean waveMode, float wavePhase, float maxR, float sigma,
              float baseEnergy, int baseColor, boolean dark, float dp, int alpha,
              float gain, float waveSeed, float skewDeg, float echoBoost, boolean overlayMode) {
        if (alpha <= 0 || baseEnergy <= 0.008f || w < 2f || h < 2f) return;

        float cNearX = Math.max(hostScreenX, Math.min(hostScreenX + w, srcX));
        float cNearY = Math.max(hostScreenY, Math.min(hostScreenY + h, srcY));
        float minDist = (float) Math.hypot(srcX - cNearX, srcY - cNearY);
        float cFarX = Math.abs(srcX - hostScreenX) > Math.abs(srcX - (hostScreenX + w)) ? hostScreenX : hostScreenX + w;
        float cFarY = Math.abs(srcY - hostScreenY) > Math.abs(srcY - (hostScreenY + h)) ? hostScreenY : hostScreenY + h;
        float maxDist = (float) Math.hypot(srcX - cFarX, srcY - cFarY);

        float p = Liquid.clamp(wavePhase);
        float waveR = waveRadius(p, maxR, dp, waveSeed);
        float echoP = p - 0.24f;
        boolean hasEcho = waveMode && echoP > 0.01f && echoP < 0.96f;
        float echoR = hasEcho ? waveRadius(echoP, maxR, dp, waveSeed + 1.9f) : -1000f;
        float echoAmp = hasEcho
                ? (0.24f + 0.12f * Liquid.clamp(echoBoost))
                * WindowWave.ramp(echoP, 0f, 0.14f) * (1f - WindowWave.ramp(echoP, 0.56f, 0.96f))
                : 0f;

        // Smooth leading arrival + silky persistence tail (zero sudden pop-in or pop-out).
        float leadSigma = waveMode ? Math.min(Math.max(sigma, 68f * dp), 84f * dp) : sigma;
        float trailSigma = waveMode ? 175f * dp : sigma;
        float invLeadSig2 = 1f / Math.max(1f, leadSigma * leadSigma);
        float invTrailSig2 = 1f / Math.max(1f, trailSigma * trailSigma);
        float echoSigma = 105f * dp;
        float invEchoSig2 = 1f / Math.max(1f, echoSigma * echoSigma);
        float proxRange = Math.max(125f * dp, sigma);

        if (waveMode) {
            float leadGap = minDist > waveR ? minDist - waveR : 0f;
            float trailGap = maxDist < waveR ? waveR - maxDist : 0f;
            float primaryGate = leadGap > 0f
                    ? (float) Math.exp(-(leadGap * leadGap) * invLeadSig2)
                    : (trailGap > 0f ? (float) Math.exp(-(trailGap * trailGap) * invTrailSig2) : 1f);
            float gapEcho = hasEcho
                    ? ((echoR >= minDist && echoR <= maxDist)
                        ? 0f : Math.min(Math.abs(minDist - echoR), Math.abs(maxDist - echoR)))
                    : Float.MAX_VALUE;
            float maxEcho = hasEcho ? echoAmp * (float) Math.exp(-(gapEcho * gapEcho) * invEchoSig2) : 0f;
            if (baseEnergy * Math.min(1f, primaryGate + maxEcho) < 0.015f) return;
        } else {
            float maxProx = 1f / (1f + (float) Math.pow(minDist / proxRange, 2.2));
            if (baseEnergy * maxProx < 0.016f) return;
        }

        float r = Math.min(Math.max(0f, cornerRadius), Math.min(w, h) * 0.495f);
        buildPerimeter(w, h, r);
        ensureVolumeShader(baseColor, dark);

        float alphaScale = alpha / 255f;
        float g = Math.max(0.55f, Math.min(1.42f, gain));
        float limit = Math.max(2f * dp, Math.min(r * 0.80f, Math.min(w, h) * 0.40f));

        // Refined pearl-crystal bevel palette: luminous yet gentle (no harsh chalk-white glare,
        // no dark mud, no closed opaque marker border).
        int pearlLip = mix(Color.WHITE, baseColor, dark ? 0.24f : 0.24f);
        int iceCore = mix(Color.WHITE, baseColor, dark ? 0.36f : 0.34f);
        int prismWall = mix(Color.WHITE, baseColor, dark ? 0.48f : 0.44f);
        int innerCaustic = mix(Color.WHITE, baseColor, dark ? 0.34f : 0.38f);
        int dispersionCol = mix(Color.WHITE, baseColor, dark ? 0.54f : 0.52f);

        float aLip = Math.min(0.84f, (dark ? 0.74f : 0.74f) * g) * alphaScale;
        float aCore = Math.min(0.70f, (dark ? 0.58f : 0.58f) * g) * alphaScale;
        float aPrism = Math.min(0.42f, (dark ? 0.28f : 0.34f) * g) * alphaScale;
        float aCaustic = Math.min(0.60f, (dark ? 0.46f : 0.48f) * g) * alphaScale;
        float aDisp = Math.min(0.32f, (dark ? 0.24f : 0.24f) * g) * alphaScale;
        float aScatter = Math.min(0.11f, (dark ? 0.08f : 0.08f) * g) * alphaScale;

        float peakEdgeEnergy = 0f;

        for (int i = 0; i <= N; i++) {
            float vx = hostScreenX + edgeX[i];
            float vy = hostScreenY + edgeY[i];
            float lx = srcX - vx;
            float ly = srcY - vy;
            float d = (float) Math.hypot(lx, ly);
            float invD = d > 0.5f ? 1f / d : 0f;
            float ux = lx * invD;
            float uy = ly * invD;

            float vEnergy;
            if (waveMode) {
                float dW = d - waveR;
                float invS2 = dW >= 0f ? invLeadSig2 : invTrailSig2;
                float wave = (float) Math.exp(-(dW * dW) * invS2);
                float echoW = 0f;
                if (echoAmp > 0.015f) {
                    float dE = d - echoR;
                    echoW = echoAmp * (float) Math.exp(-(dE * dE) * invEchoSig2);
                }
                // Smooth additive superposition eliminates sharp kinks when echo meets primary tail.
                float combined = Math.min(1f, wave + echoW * 0.55f);
                vEnergy = combined < 0.015f ? 0f : baseEnergy * combined;
            } else {
                float prox = 1f / (1f + (float) Math.pow(d / proxRange, 2.25));
                vEnergy = prox < 0.018f ? 0f : baseEnergy * prox;
            }
            if (vEnergy > peakEdgeEnergy) peakEdgeEnergy = vEnergy;

            float entryFacet = 0f, exitFacet = 0f;
            if (vEnergy > 0.008f) {
                float dot = edgeNx[i] * ux + edgeNy[i] * uy;
                float curv = edgeCurv[i];
                // Smooth broad directional falloff along facing/opposite facets (parallel sides stay 0).
                if (dot > 0.05f) {
                    float cIn = (float) Math.pow(dot, 2.15) * (0.66f + 0.44f * curv);
                    entryFacet = Liquid.clamp(vEnergy * cIn);
                } else if (dot < -0.05f) {
                    float cOut = (float) Math.pow(-dot, 2.25) * (0.50f + 0.62f * curv);
                    exitFacet = Liquid.clamp(vEnergy * cOut);
                }
            }

            float spec = Liquid.clamp(entryFacet + exitFacet * 0.96f);
            float caustic = Liquid.clamp(entryFacet * 0.92f + exitFacet * 1.08f);

            // Smooth, gentle pearl-crystal cut-acrylic bevel (follows true perimeter continuously).
            setRow(i, 0, 0f, limit, pearlLip, 0f);
            setRow(i, 1, 0.10f * dp, limit, pearlLip, aLip * spec);
            setRow(i, 2, (0.75f + 0.50f * spec) * dp, limit, iceCore, aCore * spec);
            setRow(i, 3, (1.60f + 0.65f * spec) * dp, limit, prismWall, aPrism * spec);
            setRow(i, 4, (2.80f + 1.45f * caustic) * dp, limit, innerCaustic, aCaustic * caustic);
            setRow(i, 5, (4.90f + 2.50f * caustic) * dp, limit, dispersionCol, aDisp * caustic);
            setRow(i, 6, (7.80f + 3.80f * caustic) * dp, limit, dispersionCol, aScatter * caustic);
            setRow(i, 7, (11.20f + 4.80f * caustic) * dp, limit, dispersionCol, 0f);
        }

        // Static analytical ray endpoints (E0 -> X0) through slab center: 100% monotonic glide, zero jitter!
        float midX = hostScreenX + w * 0.5f;
        float midY = hostScreenY + h * 0.5f;
        float midDist = (float) Math.hypot(srcX - midX, srcY - midY);
        float midEnergy;
        if (waveMode) {
            float dMid = midDist - waveR;
            float invS2 = dMid >= 0f ? invLeadSig2 : invTrailSig2;
            float mw = (float) Math.exp(-(dMid * dMid) * invS2);
            float me = echoAmp > 0.015f
                    ? echoAmp * (float) Math.exp(-((midDist - echoR) * (midDist - echoR)) * invEchoSig2)
                    : 0f;
            midEnergy = baseEnergy * Math.min(1f, mw + me * 0.55f);
        } else {
            midEnergy = baseEnergy / (1f + (float) Math.pow(midDist / proxRange, 2.25));
        }

        int saved = c.save();
        c.translate(left, top);
        slabRect.set(0f, 0f, w, h);
        slabPath.rewind();
        slabPath.addRoundRect(slabRect, r, r, Path.Direction.CW);
        c.clipPath(slabPath);

        // 1) Silky monotonic internal lightguide shaft (strictly inside glass, zero floating white spot).
        float bodyEnergy = Math.max(midEnergy, peakEdgeEnergy * 0.65f);
        float bodyGain = overlayMode ? 0.14f : 1.0f;
        if (bodyEnergy > 0.015f && bodyGain > 0.01f) {
            float rayDx = midX - srcX;
            float rayDy = midY - srcY;
            float rayLen = (float) Math.hypot(rayDx, rayDy);
            if (rayLen < 1f) {
                rayDx = (float) Math.cos(waveSeed);
                rayDy = (float) Math.sin(waveSeed);
            } else {
                rayDx /= rayLen;
                rayDy /= rayLen;
            }
            float rayDeg = (float) Math.toDegrees(Math.atan2(rayDy, rayDx));
            float tx = (w * 0.5f) / Math.max(0.001f, Math.abs(rayDx));
            float ty = (h * 0.5f) / Math.max(0.001f, Math.abs(rayDy));
            float tBox = Math.min(tx, ty);
            float ex = w * 0.5f - rayDx * tBox;
            float ey = h * 0.5f - rayDy * tBox;
            float xx = w * 0.5f + rayDx * tBox;
            float xy = h * 0.5f + rayDy * tBox;

            float dE = (float) Math.hypot(hostScreenX + ex - srcX, hostScreenY + ey - srcY);
            float dX = (float) Math.hypot(hostScreenX + xx - srcX, hostScreenY + xy - srcY);
            float transit = waveMode
                    ? Liquid.clamp((waveR - dE) / Math.max(24f * dp, dX - dE))
                    : 0.18f;
            // Smoothstep eases the internal shaft monotonically from entry E0 to opposite exit X0.
            float smoothT = transit * transit * (3f - 2f * transit);
            float bx = ex + (xx - ex) * (0.12f + 0.76f * smoothT);
            float by = ey + (xy - ey) * (0.12f + 0.76f * smoothT);
            float span = (float) Math.hypot(xx - ex, xy - ey);
            float rx = Math.max(42f * dp, span * 0.62f);
            float ry = Math.max(26f * dp, Math.min(w, h) * 0.54f);

            mat.setScale(rx, ry);
            mat.postRotate(rayDeg + skewDeg * 0.35f);
            mat.postTranslate(bx, by);
            shaftGrad.setLocalMatrix(mat);
            float shaftA = Liquid.clamp(bodyEnergy * bodyGain * alphaScale * g * (dark ? 0.90f : 0.88f));
            shaftPaint.setAlpha(Math.round(255f * shaftA));
            c.drawRect(0f, 0f, w, h, shaftPaint);
        }

        // 2) Continuous silky crystal bevel refraction along the exact glass perimeter.
        meshPaint.setXfermode(dark ? SCREEN_MODE : null);
        meshPaint.setAlpha(255);
        c.drawBitmapMesh(WHITE, N, ROWS - 1, vertices, 0, colors, 0, meshPaint);

        c.restoreToCount(saved);
    }
}
