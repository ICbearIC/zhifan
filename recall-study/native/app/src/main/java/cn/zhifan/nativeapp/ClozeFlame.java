package cn.zhifan.nativeapp;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import static cn.zhifan.nativeapp.WindowWave.ramp;

/** A translucent curtain with a fast upward and downward impulse. Adjacent
 * rays share a mesh so the lobes bend together and never form hard bars. */
final class ClozeFlame {
    private static final int N = 88, STRIDE = N+1;
    private static final float[] LEVEL = {0,.12f,.25f,.42f,.59f,.71f,.80f,.90f,1,1.12f,1.28f};
    private static final Bitmap WHITE = solid();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float[] point = new float[2*STRIDE*LEVEL.length];
    private final int[] color = new int[STRIDE*LEVEL.length];
    private final Ui ui;

    private static Bitmap solid() {
        Bitmap b = Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        return b;
    }
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);

    ClozeFlame(Ui u) {
        ui = u;
        glow.setShader(new RadialGradient(0,0,1,
                new int[]{Color.WHITE,0xb1abedff,0x442f96ff,0x001873ff},
                new float[]{0,.24f,.58f,1}, Shader.TileMode.CLAMP));
    }

    private void light(Canvas c, float x, float y, float rx, float ry, float intensity) {
        if (intensity <= .005f) return;
        glow.setAlpha(Math.round(255*Liquid.clamp(intensity)));
        int save = c.save();
        c.translate(x,y);
        c.scale(rx,ry);
        c.drawCircle(0,0,1,glow);
        c.restoreToCount(save);
    }

    private static float wave(float angle) { return .5f + .5f*(float)Math.cos(angle); }
    private static float sq(float a) { return a*a; }

    void draw(Canvas c, float half, float reach, int slot, float t) {
        float power = (.39f+.61f*ramp(t,0,.055f))*(1-ramp(t,.22f,.87f));
        if (power > 0) {
            curtain(c, half, -reach, slot, t, power);
            curtain(c, half, reach*.53f, slot, t, power*.75f);
        }
        // The brief white-blue core leads a column of long streaks. Their
        // trailing ends catch up with the tips and leave little moving flecks.
        float core = 1-ramp(t,.055f,.207f);
        light(c, 0, -.12f*reach, half*1.16f, reach*(.24f+.68f*ramp(t,0,.10f)), core);
        light(c, 0, -.15f*reach, half*.74f, reach*.49f, core);
        streaks(c, half, -reach, slot, t);
        streaks(c, half, reach*.54f, slot+4, t);
    }

    private void streaks(Canvas c, float half, float reach, int slot, float t) {
        float d = ui.density;
        for (int i=0; i<27; i++) {
            int seed = i*23+slot*37;
            float p = (t-(seed%13)*.008f)/(.60f+(seed%7)*.046f);
            if (p<=0 || p>=1) continue;
            float x = (i-13)*.068f + .016f*(float)Math.sin(seed);
            // Vary the speed even for neighbouring glints: an evenly spaced
            // row of dots would read as another outline around the answer.
            float spread = wave(seed*1.41f+.79f*i*i);
            float limit = (1-.20f*x*x)*(.83f+.26f*spread);
            limit *= 1-ramp(p,.27f,.65f)*(.52f*wave(seed*3.71f));
            float front = limit*(.76f*(1-sq(1-Liquid.clamp(p/.26f)))+.24f*p);
            float len = front*(.98f-.92f*ramp(p,.275f,.55f));
            float amp = ramp(p,0,.106f)*(1-ramp(p,.39f,.96f))*(.48f+.52f*wave(seed+p*12));
            float radius = d*(.28f+.10f*(seed%5));
            float cx = half*(x+.014f*(float)Math.sin(8*p+seed)*p);
            float cy = reach*(front-len*.5f);
            float span = Math.abs(reach)*len*.57f;
            light(c, cx, cy, radius*3.45f, span+1.8f*d, amp*.72f);
            light(c, cx, cy, radius*1.58f, span+d, amp);
            if (p>.41f) {
                paint.setColor(Ui.alpha(ui.dark ? 0xffedffff : 0xff219cff, Math.round(236*amp*ramp(p,.41f,.55f))));
                c.drawOval(cx-radius,cy-radius*1.48f,cx+radius,cy+radius*1.48f,paint);
            }
        }
    }

    private void curtain(Canvas c, float half, float reach, int slot, float t, float power) {
        float phase = slot*2.4f + (reach < 0 ? 0 : 1.7f);
        float flow = 8*t + phase;
        float release = ramp(t,.095f,.39f);
        float surge = 1-sq(1-Liquid.clamp(t/.21f));
        int blue = ui.dark ? 0xff197bfa : 0xff1964de;
        int sky = ui.dark ? 0xff60ceff : 0xff139df4;
        int ice = ui.dark ? 0xffeaffff : 0xffa7f3ff;
        float swell = .30f + .39f*surge;
        for (int i=0; i<=N; i++) {
            float u = 2f*i/N-1;
            float flank = 1-u*u;
            float x = u*half;
            float curl = (float)Math.sin(u*6+flow);
            float tip = sq(wave(u*13.4f+1.20f*curl+.57f*flow));
            float ripple = sq(wave(u*23.8f-flow));
            float ray = sq(sq(wave(u*39.6f+.62f*flow+curl)));
            // Taller plumes surge ahead of the folds, then the tail lifts
            // away from the letters. No opaque outline on either edge.
            float length = reach*(.75f+.25f*flank)*(.72f+.24f*tip+.083f*ripple);
            float jet = .09f+.91f*(1-sq(1-Liquid.clamp((t-.025f*(1-tip))/.186f)));
            float sway = (curl*.032f + .014f*(float)Math.sin(12*u-flow))*half*surge;
            float gain = power * Liquid.clamp(flank*1.85f) * (.55f+.25f*tip+.10f*ripple+.21f*ray);
            float shine = Liquid.clamp(.11f + ray*.64f + tip*.19f + ripple*.16f);
            for (int j=0; j<LEVEL.length; j++) {
                float v = LEVEL[j];
                int k = j*STRIDE+i;
                float hot = GlassRail.lobe((v-swell)/.43f);
                float tail = 1-ramp(v,.50f,1.28f);
                float clear = 1-.88f*release*(1-ramp(v,.23f,.92f));
                float intensity = gain * clear * (.57f*tail+.42f*hot);
                int hue = ui.mix(blue,sky,.32f*tail+.65f*hot);
                int tint = ui.mix(hue,ice,shine*hot);
                point[2*k] = x + sway*v*v;
                point[2*k+1] = length*jet*v;
                color[k] = Ui.alpha(tint, Math.round(255*Liquid.clamp(intensity)));
            }
        }
        paint.setColor(Color.WHITE);
        c.drawBitmapMesh(WHITE,N,LEVEL.length-1,point,0,color,0,paint);
    }
}
