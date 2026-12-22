package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.List;

/** Cold-launch Liquid Glass emblem splash with layered flowing light.
 * Reuses EdgeBeam volumetric rim light and exact zhifan_mark.xml geometry. */
final class LaunchSplash extends View {
    private static final float LOGICAL = 304f;
    private static final float TILE_RADIUS_UNIT = 74f;
    private static final float MARK_OFFSET_X = 28f;
    private static final float MARK_OFFSET_Y = 24f;
    private static final int PLAY_MS = 900;
    private static final int EXIT_MS = 520;
    private static final int SKIP_MS = 240;
    private static final int SPARK_COUNT = 14;
    private static final int MAX_REVEAL_SECTIONS = 6;

    private final Ui ui;
    private final View revealTarget;
    private final Runnable onFinished;
    private final EdgeBeam screenBeam;
    private final EdgeBeam emblemBeam;

    private final Path tilePath = new Path();
    private final Path coverLeft = new Path();
    private final Path coverRight = new Path();
    private final Path upperPage = new Path();
    private final Path lowerPage = new Path();
    private final Path loopPath = new Path();
    private final Path arrowPath = new Path();
    private final Path segment = new Path();
    private final RectF strokeRect = new RectF();

    private final PathMeasure coverLeftMeasure;
    private final PathMeasure coverRightMeasure;
    private final PathMeasure loopMeasure;
    private final PathMeasure arrowMeasure;
    private final float[] tipPos = new float[2];
    private final float[] tipTan = new float[2];

    // Pre-sampled spark emitters along the return loop.
    private final float[] sparkT = new float[SPARK_COUNT];
    private final float[] sparkX = new float[SPARK_COUNT];
    private final float[] sparkY = new float[SPARK_COUNT];
    private final float[] sparkDx = new float[SPARK_COUNT];
    private final float[] sparkDy = new float[SPARK_COUNT];
    private final float[] sparkSize = new float[SPARK_COUNT];
    private final float[] sparkBorn = new float[SPARK_COUNT];

    private final Paint auroraA = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint auroraB = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crystalSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pageWipePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gleamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint prismSweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private RadialGradient auroraShaderA;
    private RadialGradient auroraShaderB;
    private LinearGradient prismSweepShader;
    private GradientDrawable backdrop;
    private final Matrix matA = new Matrix();
    private final Matrix matB = new Matrix();
    private final Matrix sweepMatrix = new Matrix();
    private final Matrix pageMatrix = new Matrix();
    private LinearGradient pageShader;

    private final PathInterpolator emblemReleaseCurve = new PathInterpolator(0.32f, 0f, 0.22f, 1f);
    private final PathInterpolator homeSettleCurve = new PathInterpolator(0.18f, 0.90f, 0.24f, 1f);

    private final List<View> revealSections = new ArrayList<>();
    private View revealDock;
    private View revealFallback;

    private int coreColor;
    private int midGlowColor;
    private int outerGlowColor;
    private int gleamCoreColor;
    private int gleamRayColor;
    private int lastW;
    private int lastH;

    private ValueAnimator playAnim;
    private ValueAnimator exitAnim;

    private boolean contentReady;
    private boolean playDone;
    private boolean skipRequested;
    private boolean exiting;
    private boolean finished;

    private float playT;
    private float exitP;

    LaunchSplash(MainActivity activity, Ui ui, View revealTarget, Runnable onFinished) {
        super(activity);
        this.ui = ui;
        this.revealTarget = revealTarget;
        this.onFinished = onFinished;
        this.screenBeam = new EdgeBeam(ui).tone(EdgeBeam.BLUE);
        this.emblemBeam = new EdgeBeam(ui).tone(EdgeBeam.BLUE);

        setClickable(true);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        tilePath.addRoundRect(0f, 0f, LOGICAL, LOGICAL, TILE_RADIUS_UNIT, TILE_RADIUS_UNIT, Path.Direction.CW);
        buildMarkPaths();
        coverLeftMeasure = new PathMeasure(coverLeft, false);
        coverRightMeasure = new PathMeasure(coverRight, false);
        loopMeasure = new PathMeasure(loopPath, false);
        arrowMeasure = new PathMeasure(arrowPath, false);
        sampleSparks();

        markStroke.setStyle(Paint.Style.STROKE);
        markStroke.setStrokeCap(Paint.Cap.ROUND);
        markStroke.setStrokeJoin(Paint.Join.ROUND);

        markFill.setStyle(Paint.Style.FILL);
        pageWipePaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        gleamPaint.setStrokeCap(Paint.Cap.ROUND);

        refreshTheme();
    }

    private void buildMarkPaths() {
        // Outer cover
        coverLeft.moveTo(57.667f, 55f);
        coverLeft.lineTo(16.02f, 179.94f);
        arcToSvg(coverLeft, 16.02f, 179.94f, 16f, false, false, 31.199f, 201f);
        coverLeft.lineTo(170f, 201f);

        // Inner spine
        coverRight.moveTo(195.856f, 45f);
        coverRight.lineTo(114.694f, 45f);
        arcToSvg(coverRight, 114.694f, 45f, 19f, false, false, 96.669f, 57.992f);
        coverRight.lineTo(64f, 156f);

        // Upper page fill
        upperPage.moveTo(114f, 58.5f);
        upperPage.lineTo(194.432f, 58.5f);
        arcToSvg(upperPage, 194.432f, 58.5f, 1.5f, false, true, 195.558f, 60.991f);
        upperPage.lineTo(189.03f, 68.409f);
        arcToSvg(upperPage, 189.03f, 68.409f, 15f, false, true, 177.769f, 73.5f);
        upperPage.lineTo(119.406f, 73.5f);
        upperPage.lineTo(99.81f, 132.288f);
        arcToSvg(upperPage, 99.81f, 132.288f, 15f, false, true, 91.419f, 141.361f);
        upperPage.lineTo(82.317f, 145.208f);
        arcToSvg(upperPage, 82.317f, 145.208f, 1.5f, false, true, 80.31f, 143.352f);
        upperPage.lineTo(106.885f, 63.628f);
        arcToSvg(upperPage, 106.885f, 63.628f, 7.5f, false, true, 114f, 58.5f);
        upperPage.close();

        // Lower page fill
        lowerPage.moveTo(36.667f, 185.5f);
        arcToSvg(lowerPage, 36.667f, 185.5f, 7.5f, false, true, 29.552f, 175.628f);
        lowerPage.lineTo(68.128f, 59.898f);
        arcToSvg(lowerPage, 68.128f, 59.898f, 1.5f, false, true, 70.848f, 59.617f);
        lowerPage.lineTo(75.821f, 68.156f);
        arcToSvg(lowerPage, 75.821f, 68.156f, 15f, false, true, 77.089f, 80.449f);
        lowerPage.lineTo(47.072f, 170.5f);
        lowerPage.lineTo(116f, 170.5f);
        lowerPage.lineTo(116f, 185.5f);
        lowerPage.close();

        // Return loop stroke
        loopPath.moveTo(106f, 178f);
        loopPath.lineTo(116f, 178f);
        loopPath.cubicTo(170f, 178f, 197f, 159f, 197f, 132f);
        arcToSvg(loopPath, 197f, 132f, 40f, true, false, 117f, 132f);
        loopPath.cubicTo(117f, 160f, 145f, 178f, 187f, 178f);
        loopPath.lineTo(230f, 178f);

        // Arrow head
        arrowPath.moveTo(222f, 134.5f);
        arrowPath.lineTo(236.5f, 178f);
        arrowPath.lineTo(214.5f, 197.5f);
    }

    private void sampleSparks() {
        float total = loopMeasure.getLength();
        for (int i = 0; i < SPARK_COUNT; i++) {
            float frac = 0.08f + (i / (float) (SPARK_COUNT - 1)) * 0.86f;
            sparkT[i] = frac;
            loopMeasure.getPosTan(total * frac, tipPos, tipTan);
            sparkX[i] = tipPos[0];
            sparkY[i] = tipPos[1];
            float side = (i % 2 == 0) ? 1f : -1f;
            float nx = -tipTan[1] * side;
            float ny = tipTan[0] * side;
            float speed = 18f + (i % 4) * 7f;
            sparkDx[i] = (tipTan[0] * 0.35f + nx * 0.92f) * speed;
            sparkDy[i] = (tipTan[1] * 0.35f + ny * 0.92f) * speed;
            sparkSize[i] = 5.0f + (i % 3) * 2.2f;
            sparkBorn[i] = -1f;
        }
    }

    /** SVG F.6.5 circular arc conversion (rx == ry). */
    private static void arcToSvg(Path p, float x0, float y0, float r, boolean largeArc, boolean sweep, float x1, float y1) {
        float dx = (x1 - x0) * 0.5f;
        float dy = (y1 - y0) * 0.5f;
        float d = (float) Math.hypot(dx, dy);
        if (d < 1e-4f) return;
        float radius = Math.max(r, d);
        float h = (float) Math.sqrt(Math.max(0.0, radius * radius - d * d));
        float sign = (largeArc == sweep) ? -1f : 1f;
        float cx = (x0 + x1) * 0.5f + sign * (-dy / d) * h;
        float cy = (y0 + y1) * 0.5f + sign * (dx / d) * h;
        float start = (float) Math.toDegrees(Math.atan2(y0 - cy, x0 - cx));
        float end = (float) Math.toDegrees(Math.atan2(y1 - cy, x1 - cx));
        float delta = end - start;
        if (sweep && delta <= 0f) delta += 360f;
        else if (!sweep && delta >= 0f) delta -= 360f;
        p.arcTo(cx - radius, cy - radius, cx + radius, cy + radius, start, delta, false);
    }

    void refreshTheme() {
        backdrop = MainActivity.backdropDrawable(ui);

        if (ui.glass) {
            if (ui.dark) {
                coreColor = 0xfff7f7f9;
                midGlowColor = 0xff8be6ff;
                outerGlowColor = 0xff419aff;
                gleamCoreColor = 0xfff7fdff;
                gleamRayColor = 0xffaaddff;
                facePaint.setShader(new LinearGradient(0f, 0f, LOGICAL, LOGICAL,
                        new int[]{0x1ce7f2ff, 0x0adbe9ff, 0x05162436, 0x12778fae},
                        new float[]{0f, 0.34f, 0.70f, 1f}, Shader.TileMode.CLAMP));
                crystalSheenPaint.setShader(new LinearGradient(0f, 0f, LOGICAL, LOGICAL,
                        new int[]{0x20ffffff, 0x05ffffff, 0x00ffffff, 0x14f7fdff, 0x00ffffff, 0x10dbe9ff},
                        new float[]{0f, 0.22f, 0.43f, 0.50f, 0.58f, 1f}, Shader.TileMode.CLAMP));
                auraPaint.setShader(new RadialGradient(LOGICAL * 0.5f, LOGICAL * 0.50f, 235f,
                        new int[]{0x20419aff, 0x0a247fff, 0x00247fff},
                        new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP));
                rimPaint.setShader(new LinearGradient(0f, 0f, LOGICAL, LOGICAL,
                        new int[]{0xc4e8f8ff, 0x4864adff, 0x2c419aff, 0x92d8f4ff},
                        new float[]{0f, 0.34f, 0.68f, 1f}, Shader.TileMode.CLAMP));
                pageShader = new LinearGradient(-60f, -180f, 60f, 180f,
                        new int[]{0x008be6ff, 0xd4aaddff, 0xfff7f7f9, 0xfff7f7f9},
                        new float[]{0f, 0.14f, 0.32f, 1f}, Shader.TileMode.CLAMP);
                auroraShaderA = new RadialGradient(0f, 0f, 1f,
                        new int[]{0xff419aff, 0x70247fff, 0x00247fff},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
                auroraShaderB = new RadialGradient(0f, 0f, 1f,
                        new int[]{0xff8be6ff, 0x58619dff, 0x00619dff},
                        new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP);
                tipGlow.setShader(new RadialGradient(0f, 0f, 26f,
                        new int[]{0xffffffff, 0xbc8be6ff, 0x48419aff, 0x00247fff},
                        new float[]{0f, 0.28f, 0.60f, 1f}, Shader.TileMode.CLAMP));
                prismSweepShader = new LinearGradient(-95f, 0f, 95f, 52f,
                        new int[]{0x00ffffff, 0x1c419aff, 0x4cedffff, 0x2064adff, 0x00ffffff},
                        new float[]{0f, 0.26f, 0.5f, 0.76f, 1f}, Shader.TileMode.CLAMP);
            } else {
                coreColor = ui.blue;
                midGlowColor = 0xff248dff;
                outerGlowColor = 0xff095fe7;
                gleamCoreColor = 0xffffffff;
                gleamRayColor = 0xff66cdff;
                facePaint.setShader(new LinearGradient(0f, 0f, LOGICAL, LOGICAL,
                        new int[]{0x62ffffff, 0x20fcffff, 0x12f5f9ff, 0x44f0f4fa},
                        new float[]{0f, 0.36f, 0.72f, 1f}, Shader.TileMode.CLAMP));
                crystalSheenPaint.setShader(new LinearGradient(0f, 0f, LOGICAL, LOGICAL,
                        new int[]{0x4cffffff, 0x12ffffff, 0x00ffffff, 0x26ffffff, 0x00ffffff, 0x1effffff},
                        new float[]{0f, 0.22f, 0.43f, 0.50f, 0.58f, 1f}, Shader.TileMode.CLAMP));
                auraPaint.setShader(new RadialGradient(LOGICAL * 0.5f, LOGICAL * 0.50f, 235f,
                        new int[]{0x16095fe7, 0x06007afb, 0x00007afb},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                rimPaint.setShader(new LinearGradient(0f, 0f, LOGICAL, LOGICAL,
                        new int[]{0xfaffffff, 0x5c68b4ff, 0x423482dc, 0xb8e6ffff},
                        new float[]{0f, 0.36f, 0.68f, 1f}, Shader.TileMode.CLAMP));
                pageShader = new LinearGradient(-60f, -180f, 60f, 180f,
                        new int[]{0x0066cdff, 0xc4248dff, ui.blue, ui.button},
                        new float[]{0f, 0.16f, 0.36f, 1f}, Shader.TileMode.CLAMP);
                auroraShaderA = new RadialGradient(0f, 0f, 1f,
                        new int[]{0xff248dff, 0x50095fe7, 0x00095fe7},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
                auroraShaderB = new RadialGradient(0f, 0f, 1f,
                        new int[]{0xff66cdff, 0x4064adff, 0x0064adff},
                        new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP);
                tipGlow.setShader(new RadialGradient(0f, 0f, 26f,
                        new int[]{0xffffffff, 0xb866cdff, 0x44248dff, 0x00095fe7},
                        new float[]{0f, 0.28f, 0.60f, 1f}, Shader.TileMode.CLAMP));
                prismSweepShader = new LinearGradient(-95f, 0f, 95f, 52f,
                        new int[]{0x00ffffff, 0x18248dff, 0x48f7fdff, 0x1c66cdff, 0x00ffffff},
                        new float[]{0f, 0.26f, 0.5f, 0.76f, 1f}, Shader.TileMode.CLAMP);
            }
            auroraA.setShader(auroraShaderA);
            auroraB.setShader(auroraShaderB);
            prismSweepPaint.setShader(prismSweepShader);
            pageWipePaint.setShader(pageShader);
            markFill.setColor(coreColor);
        } else {
            coreColor = Color.WHITE;
            midGlowColor = Color.TRANSPARENT;
            outerGlowColor = Color.TRANSPARENT;
            facePaint.setShader(null);
            facePaint.setColor(ui.button);
            crystalSheenPaint.setShader(null);
            auraPaint.setShader(null);
            rimPaint.setShader(null);
            auroraShaderA = null;
            auroraShaderB = null;
            auroraA.setShader(null);
            auroraB.setShader(null);
            prismSweepShader = null;
            prismSweepPaint.setShader(null);
            pageShader = null;
            pageWipePaint.setShader(null);
            markFill.setColor(Color.WHITE);
        }
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        lastW = w;
        lastH = h;
    }

    void start() {
        if (finished || playAnim != null) return;
        for (int i = 0; i < SPARK_COUNT; i++) sparkBorn[i] = -1f;
        playT = 0f;
        playAnim = ValueAnimator.ofFloat(0f, 1f);
        playAnim.setDuration(PLAY_MS);
        playAnim.setInterpolator(new LinearInterpolator());
        playAnim.addUpdateListener(a -> {
            playT = a.getAnimatedFraction();
            invalidate();
        });
        playAnim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override public void onAnimationEnd(Animator animation) {
                playAnim = null;
                if (!cancelled) {
                    playT = 1f;
                    playDone = true;
                    maybeExit();
                }
            }
        });
        playAnim.start();
    }

    void onContentReady() {
        if (finished) return;
        contentReady = true;
        maybeExit();
    }

    void requestSkip() {
        if (finished || exiting) return;
        skipRequested = true;
        if (contentReady) maybeExit();
    }

    private void maybeExit() {
        if (finished || exiting || !contentReady || (!playDone && !skipRequested)) return;
        startExit(skipRequested ? SKIP_MS : EXIT_MS);
    }

    private void startExit(int durationMs) {
        if (exiting || finished) return;
        exiting = true;
        if (playAnim != null) {
            ValueAnimator p = playAnim;
            playAnim = null;
            p.removeAllListeners();
            p.removeAllUpdateListeners();
            p.cancel();
        }
        exitP = 0f;
        collectRevealViews();
        applyExitFrame();
        exitAnim = ValueAnimator.ofFloat(0f, 1f);
        exitAnim.setDuration(durationMs);
        exitAnim.setInterpolator(new LinearInterpolator());
        exitAnim.addUpdateListener(a -> {
            exitP = a.getAnimatedFraction();
            applyExitFrame();
            invalidate();
        });
        exitAnim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                exitAnim = null;
                finishInternal();
            }
        });
        exitAnim.start();
    }

    private void collectRevealViews() {
        revealSections.clear();
        revealDock = null;
        revealFallback = null;
        if (!(revealTarget instanceof ViewGroup)) return;
        ViewGroup rootGroup = (ViewGroup) revealTarget;
        if (rootGroup.getChildCount() == 0) return;
        View first = rootGroup.getChildAt(0);
        if (!(first instanceof ViewGroup)) return;
        ViewGroup tabHost = (ViewGroup) first;
        for (int i = 0; i < tabHost.getChildCount(); i++) {
            View child = tabHost.getChildAt(i);
            if (child instanceof Motion.Dock) {
                revealDock = child;
            } else if (child instanceof ViewGroup && revealSections.isEmpty()) {
                ViewGroup content = (ViewGroup) child;
                for (int j = 0; j < content.getChildCount(); j++) {
                    View page = content.getChildAt(j);
                    if (page.getVisibility() == VISIBLE && page instanceof ScrollView) {
                        ScrollView sv = (ScrollView) page;
                        if (sv.getChildCount() > 0 && sv.getChildAt(0) instanceof ViewGroup) {
                            ViewGroup list = (ViewGroup) sv.getChildAt(0);
                            for (int k = 0; k < list.getChildCount() && revealSections.size() < MAX_REVEAL_SECTIONS; k++) {
                                View item = list.getChildAt(k);
                                if (item.getVisibility() != VISIBLE) continue;
                                ViewGroup.LayoutParams lp = item.getLayoutParams();
                                boolean isGap = item.getClass() == View.class && lp != null && lp.width == 1;
                                if (!isGap) revealSections.add(item);
                            }
                        }
                        break;
                    }
                }
            }
        }
        if (revealSections.isEmpty()) revealFallback = tabHost;
    }

    private void applyExitFrame() {
        float t = clamp(exitP);
        for (int i = 0; i < revealSections.size(); i++) {
            View v = revealSections.get(i);
            float secStart = 0.22f + Math.min(i, 5) * 0.055f;
            float p = clamp((t - secStart) / 0.52f);
            float e = homeSettleCurve.getInterpolation(p);
            v.setAlpha(Liquid.smooth(clamp(p / 0.62f)));
            float startDy = ui.glass ? ui.dp(18f + Math.min(i, 4) * 5f) : ui.dp(10f);
            v.setTranslationY(startDy * (1f - e));
            if (ui.glass) {
                float s = 0.986f + 0.014f * e;
                v.setScaleX(s);
                v.setScaleY(s);
            }
        }
        if (revealDock != null) {
            float dp = clamp((t - 0.34f) / 0.56f);
            float de = homeSettleCurve.getInterpolation(dp);
            revealDock.setAlpha(Liquid.smooth(clamp(dp / 0.55f)));
            revealDock.setTranslationY((ui.glass ? ui.dp(24f) : ui.dp(12f)) * (1f - de));
        }
        if (revealFallback != null) {
            float p = clamp((t - 0.18f) / 0.65f);
            float e = homeSettleCurve.getInterpolation(p);
            revealFallback.setAlpha(Liquid.smooth(clamp(p / 0.62f)));
            revealFallback.setTranslationY(ui.dp(14f) * (1f - e));
        }
    }

    void dismissImmediately() {
        if (finished) return;
        cancelAnimators();
        finishInternal();
    }

    private void cancelAnimators() {
        if (playAnim != null) {
            ValueAnimator p = playAnim;
            playAnim = null;
            p.removeAllListeners();
            p.removeAllUpdateListeners();
            p.cancel();
        }
        if (exitAnim != null) {
            ValueAnimator e = exitAnim;
            exitAnim = null;
            e.removeAllListeners();
            e.removeAllUpdateListeners();
            e.cancel();
        }
    }

    private void resetHostEffects() {
        for (int i = 0; i < revealSections.size(); i++) {
            View v = revealSections.get(i);
            v.setAlpha(1f);
            v.setTranslationY(0f);
            v.setScaleX(1f);
            v.setScaleY(1f);
        }
        revealSections.clear();
        if (revealDock != null) {
            revealDock.setAlpha(1f);
            revealDock.setTranslationY(0f);
            revealDock.setScaleX(1f);
            revealDock.setScaleY(1f);
            if (revealDock instanceof Motion.Dock) ((Motion.Dock) revealDock).dirt();
            revealDock = null;
        }
        if (revealFallback != null) {
            revealFallback.setAlpha(1f);
            revealFallback.setTranslationY(0f);
            revealFallback.setScaleX(1f);
            revealFallback.setScaleY(1f);
            revealFallback = null;
        }
        if (revealTarget != null) {
            revealTarget.setScaleX(1f);
            revealTarget.setScaleY(1f);
            revealTarget.setAlpha(1f);
        }
    }

    private void finishInternal() {
        if (finished) return;
        finished = true;
        resetHostEffects();
        if (onFinished != null) onFinished.run();
    }

    @Override protected void onDetachedFromWindow() {
        cancelAnimators();
        resetHostEffects();
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (exiting && exitP >= 0.56f) return false;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) return true;
        if (action == MotionEvent.ACTION_UP) {
            requestSkip();
            performClick();
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float t = playT;
        float eT = exiting ? clamp(exitP) : 0f;
        float drift = t + eT * 0.25f;

        // 0. Exact same backdrop gradient as MainActivity, dissolved separately from the emblem.
        float curtainAlpha = exiting ? (1f - Liquid.smooth((eT - 0.14f) / 0.42f)) : 1f;
        if (backdrop != null && curtainAlpha > 0.004f) {
            backdrop.setBounds(0, 0, w, h);
            backdrop.setAlpha(Math.round(255f * curtainAlpha));
            backdrop.draw(c);
        }

        // 1. Subtle localized glass glow centered around the emblem (no purple, no full-screen wash).
        if (ui.glass && auroraShaderA != null && auroraShaderB != null) {
            drawAurora(c, w, h, drift, eT);
        }

        // 2. Full-screen flowing edge light resonance bridging splash to home.
        if (ui.glass && (t >= 0.45f || exiting)) {
            float beamT = exiting ? Math.min(0.99f, 0.56f + clamp(eT / 0.72f) * 0.43f)
                    : clamp((t - 0.45f) / 0.55f) * 0.56f;
            float env = exiting ? (1f - Liquid.smooth(eT / 0.72f)) : clamp((t - 0.45f) / 0.16f);
            float pull = 0.36f * env;
            if (pull > 0.01f && beamT < 0.995f) {
                screenBeam.screen(c, w, h, 1, h * 0.5f, pull, beamT, true);
                screenBeam.screen(c, w, h, -1, h * 0.5f, pull, beamT, true);
            }
        }

        float tileAlpha = clamp(t / 0.16f);
        float emblemOut = exiting ? clamp(eT / 0.42f) : 0f;
        float emblemMove = exiting ? emblemReleaseCurve.getInterpolation(emblemOut) : 0f;
        float emblemAlpha = exiting ? tileAlpha * (1f - Liquid.smooth(emblemOut)) : tileAlpha;
        if (emblemAlpha <= 0.004f) return;

        float popP = easeOutCubic(clamp(t / 0.22f));
        float tileScale = 0.90f + 0.10f * popP;
        if (exiting) {
            tileScale *= 1f + (ui.glass ? 0.075f : 0.03f) * emblemMove;
        }
        float emblemLiftY = exiting ? -ui.dp(16f) * emblemMove : 0f;

        float tileSize = Math.min(ui.dp(104f), Math.min(w, h) * 0.28f);
        float tileRadius = tileSize * (TILE_RADIUS_UNIT / LOGICAL);
        float unit = tileSize / LOGICAL;

        // 3. Emblem tile transform (pixel space for EdgeBeam, logical 304 space for mark).
        c.save();
        c.translate(w * 0.5f, h * 0.5f + emblemLiftY);
        c.scale(tileScale, tileScale);
        c.translate(-tileSize * 0.5f, -tileSize * 0.5f);

        // Soft diffused shadow / aura behind the clear crystal tile.
        if (ui.glass && emblemAlpha > 0.01f) {
            c.save();
            c.scale(unit, unit);
            auraPaint.setAlpha(Math.round(255f * emblemAlpha * (0.70f + 0.30f * clamp(t / 0.6f))));
            c.drawCircle(LOGICAL * 0.5f, LOGICAL * 0.5f, 235f, auraPaint);
            if (!ui.dark) {
                drawShadowLayer(c, 0f, 14f, 8f, 0x10, 0x0d2147, emblemAlpha);
                drawShadowLayer(c, 0f, 5f, 1.5f, 0x0b, 0x0d2147, emblemAlpha);
            }
            c.restore();
        }

        // Clear crystal glass body & clipped interior effects.
        c.save();
        c.scale(unit, unit);
        c.clipPath(tilePath);

        facePaint.setAlpha(Math.round(255f * emblemAlpha));
        c.drawRect(0f, 0f, LOGICAL, LOGICAL, facePaint);

        if (ui.glass && emblemAlpha > 0.01f) {
            crystalSheenPaint.setAlpha(Math.round(255f * emblemAlpha));
            c.drawRect(0f, 0f, LOGICAL, LOGICAL, crystalSheenPaint);
        }

        // Mark group aligned with 图标/知返.svg (translate 28, 24)
        c.save();
        c.translate(MARK_OFFSET_X, MARK_OFFSET_Y);

        float coverP = easeOutCubic(clamp((t - 0.08f) / 0.30f));
        if (coverP > 0.005f) {
            drawFlowingStroke(c, coverLeft, coverLeftMeasure, coverP, 7f, 0.90f * emblemAlpha);
            drawFlowingStroke(c, coverRight, coverRightMeasure, coverP, 7f, 0.90f * emblemAlpha);
        }

        float pageP = easeOutCubic(clamp((t - 0.12f) / 0.30f));
        if (pageP > 0.005f) {
            if (ui.glass && pageShader != null) {
                float wipe = -180f + 420f * pageP;
                pageMatrix.setRotate(18f);
                pageMatrix.postTranslate(0f, wipe);
                pageShader.setLocalMatrix(pageMatrix);
                pageWipePaint.setAlpha(Math.round(255f * Math.min(1f, pageP * 1.4f) * emblemAlpha));
                c.drawPath(upperPage, pageWipePaint);
                c.drawPath(lowerPage, pageWipePaint);
            } else {
                markFill.setAlpha(Math.round(255f * pageP * emblemAlpha));
                c.drawPath(upperPage, markFill);
                c.drawPath(lowerPage, markFill);
            }
        }

        float loopP = easeInOutCubic(clamp((t - 0.22f) / 0.48f));
        if (loopP > 0.005f) {
            drawFlowingStroke(c, loopPath, loopMeasure, loopP, 15f, emblemAlpha);

            if (ui.glass && loopP > 0.02f && loopP < 0.99f) {
                float dist = loopMeasure.getLength() * loopP;
                if (loopMeasure.getPosTan(dist, tipPos, null)) {
                    float fade = Math.min(1f, Math.min(loopP / 0.10f, (1f - loopP) / 0.14f)) * emblemAlpha;
                    tipGlow.setAlpha(Math.round(235f * fade));
                    c.save();
                    c.translate(tipPos[0], tipPos[1]);
                    c.drawCircle(0f, 0f, 26f, tipGlow);
                    drawGleam(c, 0f, 0f, 15f * (0.7f + 0.3f * fade), fade);
                    c.restore();
                }
            }

            if (ui.glass) {
                drawLoopSparks(c, loopP, t, emblemAlpha);
            }
        }

        float arrowP = easeOutCubic(clamp((t - 0.58f) / 0.20f));
        if (arrowP > 0.005f) {
            drawFlowingStroke(c, arrowPath, arrowMeasure, arrowP, 14f, emblemAlpha);
            if (ui.glass && arrowP > 0.25f && arrowP < 0.98f) {
                float dist = arrowMeasure.getLength() * arrowP;
                if (arrowMeasure.getPosTan(dist, tipPos, null)) {
                    float fade = (float) Math.sin(arrowP * Math.PI) * emblemAlpha;
                    drawGleam(c, tipPos[0], tipPos[1], 13f * fade, fade);
                }
            }
        }

        c.restore();

        // Diagonal prism light sweep inside the glass body.
        if (ui.glass && t > 0.56f && t < 0.96f) {
            float sp = (t - 0.56f) / 0.40f;
            float cx = -150f + 604f * sp;
            sweepMatrix.setRotate(30f);
            sweepMatrix.postTranslate(cx, LOGICAL * 0.5f);
            prismSweepShader.setLocalMatrix(sweepMatrix);
            float sweepFade = (float) Math.sin(sp * Math.PI) * emblemAlpha;
            prismSweepPaint.setAlpha(Math.round(255f * sweepFade));
            c.drawRect(0f, 0f, LOGICAL, LOGICAL, prismSweepPaint);
        }

        c.restore(); // unclip tilePath

        // Crisp Fresnel rim (0.90dp) in logical 304 space so gradient corners match exactly.
        if (ui.glass && emblemAlpha > 0.01f) {
            c.save();
            c.scale(unit, unit);
            float rimWidth = Math.max(1f, ui.density * 0.90f) / Math.max(0.01f, unit);
            float inset = rimWidth * 0.5f;
            strokeRect.set(inset, inset, LOGICAL - inset, LOGICAL - inset);
            rimPaint.setStrokeWidth(rimWidth);
            rimPaint.setAlpha(Math.round(255f * emblemAlpha));
            c.drawRoundRect(strokeRect, Math.max(0f, TILE_RADIUS_UNIT - inset), Math.max(0f, TILE_RADIUS_UNIT - inset), rimPaint);
            c.restore();

            // Lighter volumetric EdgeBeam flowing around the crystal emblem (force=0 avoids inner clip seam).
            float edgePhase = 0.06f + 0.86f * clamp(t + eT * 0.14f);
            float edgePulse = emblemAlpha * (0.50f + 0.34f * (float) Math.sin(clamp(t) * Math.PI));
            emblemBeam.draw(c, tileSize, 0f, tileSize, tileRadius, tileRadius, tileRadius,
                    edgePhase, edgePulse, 0f, 0.80f);
        }

        c.restore();
    }

    private void drawAurora(Canvas c, int w, int h, float drift, float eT) {
        float envelope = clamp(playT / 0.18f) * (exiting ? (1f - Liquid.smooth(eT / 0.46f)) : 1f);
        if (envelope <= 0.004f) return;

        float cxA = w * (0.46f + 0.10f * (float) Math.sin(drift * Math.PI * 0.9f));
        float cyA = h * (0.45f + 0.05f * (float) Math.cos(drift * Math.PI));
        matA.setScale(w * 0.44f, h * 0.16f);
        matA.postRotate(-24f);
        matA.postTranslate(cxA, cyA);
        auroraShaderA.setLocalMatrix(matA);
        auroraA.setAlpha(Math.round(255f * (ui.dark ? 0.13f : 0.09f) * envelope));
        c.drawRect(0f, 0f, w, h, auroraA);

        float cxB = w * (0.54f - 0.10f * (float) Math.sin(drift * Math.PI * 0.85f));
        float cyB = h * (0.55f - 0.05f * (float) Math.cos(drift * Math.PI * 0.95f));
        matB.setScale(w * 0.40f, h * 0.14f);
        matB.postRotate(22f);
        matB.postTranslate(cxB, cyB);
        auroraShaderB.setLocalMatrix(matB);
        auroraB.setAlpha(Math.round(255f * (ui.dark ? 0.09f : 0.07f) * envelope));
        c.drawRect(0f, 0f, w, h, auroraB);
    }

    private void drawFlowingStroke(Canvas c, Path full, PathMeasure measure, float progress, float baseWidth, float alphaScale) {
        float env = Math.min(1f, progress * 1.8f) * alphaScale;
        if (ui.glass) {
            // Tight outer electric-blue halo (kept crisp, not hazy)
            markStroke.setStrokeWidth(baseWidth * 1.70f);
            markStroke.setColor(Ui.alpha(outerGlowColor, Math.round((ui.dark ? 50f : 30f) * env)));
            drawPartialPath(c, full, measure, progress, markStroke);

            // Clean middle cyan sheath
            markStroke.setStrokeWidth(baseWidth * 1.32f);
            markStroke.setColor(Ui.alpha(midGlowColor, Math.round((ui.dark ? 115f : 72f) * env)));
            drawPartialPath(c, full, measure, progress, markStroke);
        }
        // Crisp bright core
        markStroke.setStrokeWidth(baseWidth);
        markStroke.setColor(Ui.alpha(coreColor, Math.round(255f * env)));
        drawPartialPath(c, full, measure, progress, markStroke);
    }

    private void drawLoopSparks(Canvas c, float loopP, float t, float alphaScale) {
        for (int i = 0; i < SPARK_COUNT; i++) {
            float born = sparkT[i];
            if (loopP <= born) continue;
            if (sparkBorn[i] < 0f) sparkBorn[i] = t;
            float age = (t - sparkBorn[i]) / 0.32f;
            if (age <= 0f || age >= 1f) continue;
            float travel = easeOutCubic(age);
            float sx = sparkX[i] + sparkDx[i] * travel;
            float sy = sparkY[i] + sparkDy[i] * travel;
            float bright = (float) Math.sin(age * Math.PI);
            drawGleam(c, sx, sy, sparkSize[i] * (0.45f + 0.55f * bright), bright * 0.85f * alphaScale);
        }
    }

    private void drawGleam(Canvas c, float x, float y, float r, float brightness) {
        if (brightness <= 0.02f || r <= 0.3f) return;
        gleamPaint.setColor(Ui.alpha(gleamRayColor, Math.round(235f * brightness)));
        gleamPaint.setStrokeWidth(Math.max(1f, r * 0.24f));
        c.drawLine(x, y - r, x, y + r, gleamPaint);
        c.drawLine(x - r * 0.78f, y, x + r * 0.78f, y, gleamPaint);
        gleamPaint.setColor(Ui.alpha(gleamCoreColor, Math.round(255f * brightness)));
        c.drawCircle(x, y, r * 0.28f, gleamPaint);
    }

    private void drawShadowLayer(Canvas c, float dx, float dy, float expand, int maxAlpha, int rgb, float factor) {
        shadowPaint.setColor(Ui.alpha(rgb, Math.round(maxAlpha * factor)));
        strokeRect.set(-expand + dx, -expand + dy, LOGICAL + expand + dx, LOGICAL + expand + dy);
        c.drawRoundRect(strokeRect, TILE_RADIUS_UNIT + expand, TILE_RADIUS_UNIT + expand, shadowPaint);
    }

    private void drawPartialPath(Canvas c, Path full, PathMeasure measure, float progress, Paint paint) {
        if (progress >= 0.999f) {
            c.drawPath(full, paint);
            return;
        }
        segment.rewind();
        measure.getSegment(0f, measure.getLength() * progress, segment, true);
        c.drawPath(segment, paint);
    }

    private static float clamp(float v) {
        return v <= 0f ? 0f : v >= 1f ? 1f : v;
    }

    private static float easeOutCubic(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    private static float easeInOutCubic(float t) {
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3.0) * 0.5f;
    }
}
