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
            // Crystal-clear daylight internal light shaft with enough chroma to shine cleanly
            // over cool blue sky glass without neutralizing to gray.
            int sheerCore = mix(Color.WHITE, baseColor, 0.48f);
            int prismTint = mix(Color.WHITE, baseColor, 0.68f);
            int sheerTail = mix(Color.WHITE, baseColor, 0.80f);
            shaftGrad = new RadialGradient(0f, 0f, 1f,
                    new int[]{Ui.alpha(sheerCore, 88), Ui.alpha(prismTint, 58),
                              Ui.alpha(sheerTail, 22), 0x00ffffff},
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

    /** Steep physical near-field decay for point lights (flame, lit star, drag orb):
     *  vivid right beside the source, warm catch on adjacent card, clean crystal far away. */
    static float pointFalloff(float d, float range) {
        float u = Math.max(0f, d) / Math.max(1f, range);
        return (1f / (1f + u * u * (1.20f + 0.95f * u))) * (float) Math.exp(-0.32f * u);
    }

    /** Radial spreading attenuation for expanding flash waves:
     *  punchy near the origin (~1.18x), tapering steeply across screen distance (~0.20x far). */
    static float waveAtten(float d, float dp) {
        float u = Math.max(0f, d) / Math.max(1f, 235f * dp);
        return 0.16f + 1.02f / (1f + u * u * u * 1.35f);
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
        float proxRange = Math.max(44f * dp, sigma);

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
            if (baseEnergy * waveAtten(minDist, dp) * Math.min(1f, primaryGate + maxEcho) < 0.015f) return;
        } else {
            float maxProx = pointFalloff(minDist, proxRange);
            if (baseEnergy * maxProx < 0.014f) return;
        }

        float r = Math.min(Math.max(0f, cornerRadius), Math.min(w, h) * 0.495f);
        buildPerimeter(w, h, r);
        ensureVolumeShader(baseColor, dark);

        float alphaScale = alpha / 255f;
        float g = Math.max(0.55f, Math.min(1.42f, gain));
        float limit = Math.max(2f * dp, Math.min(r * 0.80f, Math.min(w, h) * 0.40f));

        // Refined crystal bevel palette: light-mode point lights carry richer chroma so warm
        // fire/gold clearly overcomes the cool sky-blue backdrop instead of cancelling to gray.
        boolean richDayPoint = !dark && !waveMode;
        int pearlLip = mix(Color.WHITE, baseColor, richDayPoint ? 0.52f : 0.24f);
        int iceCore = mix(Color.WHITE, baseColor, richDayPoint ? 0.68f : (dark ? 0.36f : 0.38f));
        int prismWall = mix(Color.WHITE, baseColor, richDayPoint ? 0.82f : (dark ? 0.48f : 0.48f));
        int innerCaustic = mix(Color.WHITE, baseColor, richDayPoint ? 0.74f : (dark ? 0.34f : 0.42f));
        int dispersionCol = mix(Color.WHITE, baseColor, richDayPoint ? 0.88f : (dark ? 0.54f : 0.56f));

        float aLip = Math.min(richDayPoint ? 0.94f : 0.84f, (richDayPoint ? 0.88f : 0.74f) * g) * alphaScale;
        float aCore = Math.min(richDayPoint ? 0.84f : 0.70f, (richDayPoint ? 0.74f : 0.58f) * g) * alphaScale;
        float aPrism = Math.min(richDayPoint ? 0.58f : 0.42f, (richDayPoint ? 0.46f : (dark ? 0.28f : 0.34f)) * g) * alphaScale;
        float aCaustic = Math.min(richDayPoint ? 0.72f : 0.60f, (richDayPoint ? 0.62f : (dark ? 0.46f : 0.48f)) * g) * alphaScale;
        float aDisp = Math.min(richDayPoint ? 0.44f : 0.32f, (richDayPoint ? 0.34f : 0.24f) * g) * alphaScale;
        float aScatter = Math.min(richDayPoint ? 0.16f : 0.11f, (richDayPoint ? 0.12f : 0.08f) * g) * alphaScale;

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
                // Smooth additive superposition with physical radial distance attenuation.
                float combined = Math.min(1f, wave + echoW * 0.55f);
                vEnergy = combined < 0.015f ? 0f : Liquid.clamp(baseEnergy * combined * waveAtten(d, dp));
            } else {
                float prox = pointFalloff(d, proxRange);
                vEnergy = prox < 0.014f ? 0f : Liquid.clamp(baseEnergy * prox * 1.12f);
            }
            if (vEnergy > peakEdgeEnergy) peakEdgeEnergy = vEnergy;

            float entryFacet = 0f, exitFacet = 0f;
            if (vEnergy > 0.008f) {
                float dot = edgeNx[i] * ux + edgeNy[i] * uy;
                float curv = edgeCurv[i];
                // Facing wall catches crisp near specular; opposite back wall catches softer exit focus.
                if (dot > 0.05f) {
                    float cIn = waveMode
                            ? (float) Math.pow(dot, 2.10) * (0.72f + 0.46f * curv)
                            : (float) Math.pow(dot, 2.00) * (0.76f + 0.48f * curv);
                    entryFacet = Liquid.clamp(vEnergy * cIn);
                } else if (dot < -0.05f) {
                    float cOut = waveMode
                            ? (float) Math.pow(-dot, 2.25) * (0.50f + 0.62f * curv)
                            : (float) Math.pow(-dot, 2.40) * (0.30f + 0.36f * curv);
                    exitFacet = Liquid.clamp(vEnergy * cOut);
                }
            }

            float spec = waveMode
                    ? Liquid.clamp(entryFacet * 1.06f + exitFacet * 0.94f)
                    : Liquid.clamp(entryFacet * 1.10f + exitFacet * 0.46f);
            float caustic = waveMode
                    ? Liquid.clamp(entryFacet * 0.96f + exitFacet * 1.04f)
                    : Liquid.clamp(entryFacet * 1.04f + exitFacet * 0.44f);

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
            midEnergy = Liquid.clamp(baseEnergy * Math.min(1f, mw + me * 0.55f) * waveAtten(midDist, dp));
        } else {
            midEnergy = Liquid.clamp(baseEnergy * pointFalloff(midDist, proxRange));
        }

        int saved = c.save();
        c.translate(left, top);
        slabRect.set(0f, 0f, w, h);
        slabPath.rewind();
        slabPath.addRoundRect(slabRect, r, r, Path.Direction.CW);
        c.clipPath(slabPath);

        // 1) Silky internal lightguide shaft:
        //    - waveMode: glides monotonically from entry E0 to exit X0 with distance attenuation;
        //    - point light (!waveMode): hugs the nearest entry corner/edge and decays smoothly
        //      within physical proxRange so far regions of large cards stay clean crystal glass.
        float bodyEnergy = waveMode
                ? Math.max(midEnergy, peakEdgeEnergy * 0.64f)
                : peakEdgeEnergy;
        float bodyGain = overlayMode ? (waveMode ? 0.14f : 0.38f) : 1.0f;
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
            float span = (float) Math.hypot(xx - ex, xy - ey);

            float bx, by, rx, ry, shaftScale;
            if (waveMode) {
                float dE = (float) Math.hypot(hostScreenX + ex - srcX, hostScreenY + ey - srcY);
                float dX = (float) Math.hypot(hostScreenX + xx - srcX, hostScreenY + xy - srcY);
                float transit = Liquid.clamp((waveR - dE) / Math.max(24f * dp, dX - dE));
                float smoothT = transit * transit * (3f - 2f * transit);
                bx = ex + (xx - ex) * (0.12f + 0.76f * smoothT);
                by = ey + (xy - ey) * (0.12f + 0.76f * smoothT);
                rx = Math.max(42f * dp, span * 0.62f);
                ry = Math.max(26f * dp, Math.min(w, h) * 0.54f);
                shaftScale = dark ? 0.90f : 0.88f;
            } else {
                float nearLocalX = cNearX - hostScreenX;
                float nearLocalY = cNearY - hostScreenY;
                float inDx = w * 0.5f - nearLocalX;
                float inDy = h * 0.5f - nearLocalY;
                float inLen = (float) Math.hypot(inDx, inDy);
                float nudge = Math.min(10f * dp, inLen * 0.22f);
                bx = inLen > 1f ? nearLocalX + (inDx / inLen) * nudge : nearLocalX;
                by = inLen > 1f ? nearLocalY + (inDy / inLen) * nudge : nearLocalY;
                rx = Math.min(Math.max(30f * dp, span * 0.44f), proxRange * 1.15f);
                ry = Math.min(Math.max(22f * dp, Math.min(w, h) * 0.44f), proxRange * 0.85f);
                shaftScale = dark ? 0.80f : 0.76f;
            }

            mat.setScale(rx, ry);
            mat.postRotate(rayDeg + skewDeg * 0.35f);
            mat.postTranslate(bx, by);
            shaftGrad.setLocalMatrix(mat);
            float shaftA = Liquid.clamp(bodyEnergy * bodyGain * alphaScale * g * shaftScale);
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
