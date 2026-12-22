package cn.zhifan.nativeapp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;

import static cn.zhifan.nativeapp.WindowWave.ramp;

/** One non-interactive window overlay shared by real answers and settings previews. */
final class AnswerFeedback extends Drawable {
    enum Style {
        GLOW("辉光"), CONFETTI("礼花"), OFF("关闭");
        final String title;
        Style(String title) { this.title = title; }
    }

    static final String KEY = "answerEffect";
    private final MainActivity a;
    private final ValueAnimator timer = ValueAnimator.ofFloat(0, 1);
    private View window, mark;
    private Confetti paper;
    private Glow glow;
    private float progress;
    private final int[] pos = new int[2], offset = new int[2];

    AnswerFeedback(MainActivity activity) {
        a = activity;
        timer.setInterpolator(new LinearInterpolator());
        timer.addUpdateListener(v -> { progress = v.getAnimatedFraction(); invalidateSelf(); });
        timer.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                window.getOverlay().remove(AnswerFeedback.this);
                window = mark = null;
                paper = null;
                glow = null;
            }
        });
    }

    Style choice() {
        String saved = a.prefs.getString(KEY, null);
        for (Style s : Style.values()) if (s.name().equals(saved)) return s;
        // The old boolean enabled glow in 2.0.9, despite the "礼花" label.
        return a.prefs.getBoolean("confetti", true) ? Style.GLOW : Style.OFF;
    }

    Style activeStyle() {
        return ValueAnimator.areAnimatorsEnabled() ? choice() : Style.OFF;
    }

    void stop() { timer.cancel(); }

    void play(View check) {
        stop();
        Style style = activeStyle();
        if (style == Style.OFF) return;
        View host = a.findViewById(android.R.id.content);
        if (host == null || !host.isAttachedToWindow() || host.getWidth() == 0 || host.getHeight() == 0) return;
        window = host;
        if (style == Style.CONFETTI) {
            paper = new Confetti(a.u);
            timer.setDuration(1300);
        } else {
            mark = check;
            glow = new Glow(a.u);
            timer.setDuration(790);
        }
        progress = 0;
        setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(this);
        timer.start();
    }

    @Override public void draw(Canvas c) {
        float w = getBounds().width(), h = getBounds().height();
        if (paper != null) paper.draw(c, w, h, progress);
        if (glow == null) return;
        // The answer row is laid out after grading. Track it even during a scroll.
        float x = -1, y = h * .85f;
        if (mark != null && mark.isAttachedToWindow() && mark.getWidth() > 0 && mark.isShown()) {
            mark.getLocationInWindow(pos);
            window.getLocationInWindow(offset);
            x = pos[0] - offset[0] + mark.getWidth() * .5f;
            y = pos[1] - offset[1] + mark.getHeight() * .5f;
        }
        glow.draw(c, w, h, progress, x, y);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** The check lights first, then two reflections climb the bezel and dissolve into glints. */
    private static final class Glow {
        private final EdgeBeam beam;
        private final float dp;
        private final int mint, ice;
        private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RadialGradient fade;
        private final Matrix matrix = new Matrix();

        Glow(Ui u) {
            dp = u.density;
            mint = u.dark ? 0xff53edaf : 0xff0bb275;
            ice = u.dark ? 0xffdefff3 : 0xff26ce91;
            beam = new EdgeBeam(u).tone(EdgeBeam.GREEN);
            fade = new RadialGradient(0, 0, 1,
                    new int[]{u.dark ? 0xff9bffda : 0xff19e597, Ui.alpha(mint, 106), Ui.alpha(mint, 0)},
                    new float[]{0,.32f,1}, Shader.TileMode.CLAMP);
            halo.setShader(fade);
            ink.setStrokeCap(Paint.Cap.ROUND);
        }

        private void light(Canvas c, float x, float y, float rx, float ry, float strength) {
            if (strength <= .005f) return;
            matrix.setScale(rx, ry);
            matrix.postTranslate(x, y);
            fade.setLocalMatrix(matrix);
            halo.setAlpha(Math.round(255 * Liquid.clamp(strength)));
            c.drawRect(x-rx, y-ry, x+rx, y+ry, halo);
        }

        private void gleam(Canvas c, float x, float y, float r, float brightness) {
            ink.setColor(Ui.alpha(ice, Math.round(255 * brightness)));
            ink.setStrokeWidth(Math.max(1, r * .33f));
            c.drawLine(x, y-r, x, y+r, ink);
            c.drawLine(x-r*.71f, y, x+r*.71f, y, ink);
            ink.setColor(Ui.alpha(Color.WHITE, Math.round(250 * brightness)));
            c.drawCircle(x, y, r * .28f, ink);
        }

        void draw(Canvas c, float w, float h, float t, float cx, float cy) {
            float origin = Math.max(h * .13f, Math.min(h * .90f, cy));
            float ignite = ramp(t, 0, .085f);
            float pulse = ignite * (1 - ramp(t, .20f, .90f));
            beam.screen(c, w, h, 1, origin, .95f * ignite, t, true);
            // Keep the centre of the paper clear, including with large type.
            float reach = Math.min(102 * dp, w * .22f);
            light(c, w*.53f, h, w*.72f, h*.16f, .36f*pulse);
            for (int side = 0; side < 2; side++) {
                float rise = ramp(t, .055f*side, .78f);
                float start = side == 0 ? origin : Math.max(origin, h*.72f);
                float y = start * (1-rise);
                float x = side == 0 ? w : 0;
                light(c, x, y, reach, h*.38f, pulse*.64f);
                light(c, x, y, reach*.19f, h*.21f, pulse*.75f);
                for (int i = 0; i < 13; i++) {
                    float p = Liquid.clamp((t - ((i*7+side*5)%13)*.034f)/.54f);
                    float power = ramp(p,0,.20f) * (1-ramp(p,.32f,1));
                    if (power == 0) continue;
                    float d = (6 + (i*19+side*9)%33 + 10*p)*dp;
                    float py = h*(.99f-(i*5+side*3)%13*.061f) - dp*(25+3*i)*p;
                    float px = side == 0 ? w-d : d;
                    gleam(c, px, py, dp*(1.7f+i%4)*power, power);
                }
            }
            if (cx < 0 || t >= .68f) return;
            float spread = 1 - (float)Math.pow(1-t/.68f, 3);
            float alpha = ignite * (1-ramp(t, .17f, .68f));
            light(c, cx, cy, dp*54, dp*54, alpha*.55f);
            ink.setStyle(Paint.Style.STROKE);
            ink.setColor(Ui.alpha(mint, Math.round(205*alpha)));
            ink.setStrokeWidth(dp*(2.3f - 1.35f*spread));
            c.drawCircle(cx, cy, dp*(9 + 30*spread), ink);
            ink.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 9; i++) {
                double angle = i * Math.PI * 2 / 9;
                float radius = dp*(13 + (30+i%3*7)*spread);
                gleam(c, cx + radius*(float)Math.cos(angle), cy + radius*(float)Math.sin(angle),
                        dp*(2.3f+i%3)*alpha, alpha);
            }
        }
    }
}
