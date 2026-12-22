package cn.zhifan.nativeapp;

import android.graphics.Canvas;
import android.graphics.Paint;
import java.util.Random;

/** A paired launch of coloured paper. The host owns timing and cancellation. */
final class Confetti {
    private static final int COUNT=138;
    private static final int[] DAY={
        0xff1485ff,0xffff595e,0xffffbb28,0xff1bc797,0xff9669ff,0xffff709b
    };
    private static final int[] NIGHT={
        0xff65b5ff,0xffff7b72,0xffffd465,0xff48e7b8,0xffb193ff,0xffff8cb9
    };
    private final Ui ui;
    private final Paint paper=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] delay=new float[COUNT], range=new float[COUNT], apex=new float[COUNT];
    private final float[] gravity=new float[COUNT], rise=new float[COUNT], spin=new float[COUNT];
    private final float[] width=new float[COUNT], length=new float[COUNT];

    Confetti(Ui ui){
        this.ui=ui;
        Random rng=new Random();
        for(int i=0;i<COUNT;i++){
            float depth=rng.nextFloat();
            delay[i]=rng.nextFloat()*.072f;
            range[i]=.13f+rng.nextFloat()*1.03f;
            float lift=.19f+.66f*rng.nextFloat();
            apex[i]=.79f-lift;
            gravity[i]=3.2f+.65f*depth;
            rise[i]=(float)Math.sqrt(lift/gravity[i]);
            spin[i]=(rng.nextBoolean()?1:-1)*(200+660*rng.nextFloat());
            width[i]=ui.density*(1.24f+1.17f*depth);
            length[i]=width[i]*(1.48f+.98f*rng.nextFloat());
        }
    }

    void draw(Canvas canvas,float w,float h,float t){
        if(t<=0||t>=1||w<=0||h<=0)return;
        int[] colors=ui.dark?NIGHT:DAY;
        float opacity=(ui.dark?222:239)*(1-Liquid.smooth((t-.69f)/.31f));
        for(int i=0;i<COUNT;i++){
            float age=t-delay[i];
            if(age<=0)continue;
            // Ballistic ascent, then air drag gently limits the descent.
            float fall=age-rise[i];
            float y=h*(apex[i]+gravity[i]*fall*fall/(1+.92f*Math.max(0,fall)));
            float len=length[i];
            if(y>h+len||y<-len)continue;
            float phase=i*2.39996f+age*spin[i]*.028f;
            float flutter=(float)Math.sin(phase);
            float distance=range[i]*age*(2-age)-.014f;
            float x=w*distance+flutter*age*width[i]*8;
            if((i&1)!=0)x=w-x;
            if(x<-len||x>w+len)continue;

            // Turn sheets edge-on as they tumble, retaining a tiny glint.
            float face=Math.abs((float)Math.cos(phase));
            float half=width[i]*(.15f+.85f*face);
            float margin=Liquid.smooth(Math.abs(x/w-.5f)*2);
            float alpha=opacity*(.71f+.29f*face)*(.79f+.21f*margin);
            // Offset each six-piece group to put all six hues on both sides.
            paper.setColor(Ui.alpha(colors[(i+i/colors.length)%colors.length],Math.round(alpha)));
            canvas.save();
            canvas.translate(x,y);
            canvas.rotate(i*31+spin[i]*age+flutter*11);
            float radius=half*.48f;
            canvas.drawRoundRect(-half,-len,half,len,radius,radius,paper);
            canvas.restore();
        }
    }
}
